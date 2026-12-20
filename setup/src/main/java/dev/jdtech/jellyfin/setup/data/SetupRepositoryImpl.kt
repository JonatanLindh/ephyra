package dev.jdtech.jellyfin.setup.data

import dev.jdtech.jellyfin.application.server.port.ServerAddresses
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.server.port.StoredUsers
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.server.ServerConnectors
import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.server.model.DiscoveredServer
import dev.jdtech.jellyfin.domain.server.model.QuickConnectState
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.ServerAddress
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.server.model.ServerType
import dev.jdtech.jellyfin.domain.server.model.ServerWithAddresses
import dev.jdtech.jellyfin.domain.server.model.User
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.domain.server.port.AuthenticatedUser
import dev.jdtech.jellyfin.domain.server.port.QuickConnectApproval
import dev.jdtech.jellyfin.domain.server.port.ResolvedServer
import dev.jdtech.jellyfin.domain.server.port.ServerConnectException
import dev.jdtech.jellyfin.domain.server.port.ServerConnector
import dev.jdtech.jellyfin.domain.server.port.ServerIssue
import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.ExceptionUiTexts
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.domain.AddressRejected
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The saved servers, addresses and users in Room. Talking to a server goes through [connectors]
 * (#761), the one of the server's type (#770), and [active] is the server and user the app talks
 * to.
 *
 * #899: putting another server on (adding one, switching to one) writes its type, address, token
 * and user to [active] as one value. A login, a user or an address switch keeps the server, so its
 * type, and changes the value in one write too ([ActiveServerHolder.onSameServer]).
 */
class SetupRepositoryImpl(
    private val connectors: ServerConnectors,
    private val storedServers: StoredServers,
    private val serverAddresses: ServerAddresses,
    private val storedUsers: StoredUsers,
    private val appPreferences: AppPreferences,
    private val active: ActiveServerHolder,
) : SetupRepository {
    /** The login screens' server; none for a type this build has no adapter for. */
    override val capabilities: ServerCapabilities
        get() =
            connectors.ofStoredTypeOrNull(active.value.type)?.capabilities
                ?: ServerCapabilities.NONE

    override fun discoverServers(): Flow<DiscoveredServer> {
        return connectors.discover()
    }

    /**
     * #770: the connector of the server on the client, which the login screens are about. Throws
     * [dev.jdtech.jellyfin.domain.server.port.UnsupportedServerTypeException] for a type this build
     * has no adapter for, which the screens show as their error.
     */
    private fun clientConnector(): ServerConnector = connectors.ofStoredType(active.value.type)

    override suspend fun getServers(): List<ServerWithAddresses> {
        return storedServers.serversWithAddresses()
    }

    override suspend fun getCurrentServer(): Server? {
        return appPreferences.currentServerId()?.let { id -> storedServers.server(id) }
    }

    override suspend fun deleteServer(serverId: ServerId) {
        // CE (#334): the saved logins go with the server, so sign them out there too.
        coroutineScope {
            storedUsers
                .users(serverId)
                .map { user -> async { endSessionOnServer(user) } }
                .awaitAll()
        }
        storedServers.deleteServer(serverId)
    }

    /**
     * CE (#334): ends [user]'s session on their server and revokes the token. Removing a login used
     * to leave both behind: the token stayed valid and the server kept listing the session.
     */
    private suspend fun endSessionOnServer(user: User) {
        val token = user.accessToken ?: return
        val saved = storedServers.serverWithAddressAndUser(user.serverId) ?: return
        val address = saved.address ?: return
        // CE (#770): a server of a type this build cannot talk to is still removed, without this.
        val connector = connectors.ofStoredTypeOrNull(saved.server.type) ?: return
        connector.endSession(baseUrl = address.address, accessToken = token)
    }

    /**
     * #761: the address the client uses, which the login screens are about. CE (#984): it is the
     * server's current address in Room as well: re-adding a saved server by another address makes
     * that one current in both.
     */
    private fun clientAddress(): String = checkNotNull(active.value.baseUrl) { "No server is set" }

    override suspend fun getIsQuickConnectEnabled(): Boolean =
        withContext(Dispatchers.IO) { clientConnector().quickConnectEnabled(clientAddress()) }

    override suspend fun initiateQuickConnect(): QuickConnectState =
        withContext(Dispatchers.IO) { clientConnector().startQuickConnect(clientAddress()) }

    override suspend fun getQuickConnectState(secret: String): QuickConnectState =
        withContext(Dispatchers.IO) { clientConnector().quickConnectState(clientAddress(), secret) }

    /** #855: the address and the token of one value, so both are the same server's. */
    override suspend fun authorizeQuickConnect(code: String): QuickConnectApproval {
        val server = active.value
        val address = checkNotNull(server.baseUrl) { "No server is set" }
        val token = checkNotNull(server.accessToken) { "Nobody is signed in" }
        return withContext(Dispatchers.IO) {
            connectors.ofStoredType(server.type).authorizeQuickConnect(address, token, code)
        }
    }

    // CE (#984): under the address lock, so a selection on this server cannot land between the
    // read of its address and the switch, and leave the switch on the address it replaced.
    override suspend fun setCurrentServer(serverId: ServerId) = addressSelection.withLock {
        val serverWithAddressAndUser =
            storedServers.serverWithAddressAndUser(serverId) ?: return@withLock
        val serverAddress = serverWithAddressAndUser.address ?: return@withLock
        val user = serverWithAddressAndUser.user

        active.switchTo(
            ActiveServer(
                type = serverWithAddressAndUser.server.type,
                serverId = serverWithAddressAndUser.server.id,
                baseUrl = serverAddress.address,
                accessToken = user?.accessToken,
                userId = user?.id,
            ),
        )
    }

    override suspend fun addServer(address: String): Server {
        // Check if address is not blank
        if (address.isBlank()) {
            throw ExceptionUiText(
                UiText.StringResource(SetupR.string.add_server_error_empty_address),
            )
        }

        val (type, resolved) =
            try {
                connectors.resolve(address)
            } catch (e: ServerConnectException) {
                throw e.toUiTextException()
            }
        return saveServerInDatabase(type, resolved)
    }

    private fun ServerConnectException.toUiTextException(): Exception =
        when {
            issues.isEmpty() ->
                ExceptionUiText(UiText.StringResource(SetupR.string.add_server_error_not_found))
            issues.singleOrNull()?.kind == ServerIssue.Kind.NO_ID ->
                ExceptionUiText(UiText.StringResource(SetupR.string.add_server_error_no_id))
            else -> ExceptionUiTexts(createIssuesString(issues))
        }

    /**
     * CE (#984): taken by every write of a server's current address together with the client's, so
     * that Room and the client end on the same address when two of them meet.
     */
    private val addressSelection = Mutex()

    private suspend fun saveServerInDatabase(type: ServerType, resolved: ResolvedServer): Server =
        addressSelection.withLock {
            saveServerInDatabaseLocked(type, resolved)
        }

    private suspend fun saveServerInDatabaseLocked(
        type: ServerType,
        resolved: ResolvedServer,
    ): Server {
        val serverId = resolved.info.id
        val serverName = resolved.info.name

        Timber.d("Connecting to server: $serverName")

        val serverInDatabase = storedServers.server(serverId)
        // CE (#425): a server that was saved before keeps its signed-in user, so the client keeps
        // that user's token. Clearing it signed the app out until a restart. CE (#984): read before
        // the address is written, so no read separates that write from the switch below.
        val currentUser = serverInDatabase?.let { storedUsers.currentUser(it.id) }

        // Check if server is already in the database
        // If so only add a new address to that server if it's different
        val server =
            if (serverInDatabase != null) {
                val addresses = storedServers.serverWithAddresses(serverInDatabase.id).addresses
                // If address is not in database, add it
                val serverAddress =
                    addresses.firstOrNull { it.address == resolved.address }
                        ?: ServerAddress(
                                id = ServerAddressId.random(),
                                serverId = serverInDatabase.id,
                                address = resolved.address,
                            )
                            .also { serverAddresses.insertAddress(it) }
                // CE (#984): the client goes to this address below, so it becomes the server's
                // current address in Room too. Left as it was, the copy of the session in
                // preferences kept the old address, and a restart went back to it. #988: only that
                // column, so a write to the row since the read above (a sign-out) is kept.
                if (serverInDatabase.currentServerAddressId == serverAddress.id) {
                    serverInDatabase
                } else {
                    storedServers.setCurrentAddress(serverInDatabase.id, serverAddress.id)
                    serverInDatabase.copy(currentServerAddressId = serverAddress.id)
                }
            } else {
                val serverAddress =
                    ServerAddress(
                        id = ServerAddressId.random(),
                        serverId = serverId,
                        address = resolved.address,
                    )

                val server =
                    Server(
                        id = serverId,
                        name = serverName,
                        currentServerAddressId = serverAddress.id,
                        currentUserId = null,
                        type = type.value,
                    )

                storedServers.insertServer(server)
                serverAddresses.insertAddress(serverAddress)
                server
            }

        // CE (#770): a server saved before keeps the type it was saved with.
        active.switchTo(
            ActiveServer(
                type = server.type,
                serverId = server.id,
                baseUrl = resolved.address,
                accessToken = currentUser?.accessToken,
                userId = currentUser?.id,
            ),
        )

        return server
    }

    /**
     * Create a presentable string of issues with a server
     *
     * @param issues The issues of the server
     * @return A presentable string of issues separated with \n
     */
    private fun createIssuesString(issues: List<ServerIssue>): Collection<UiText> {
        return issues.map {
            when (it.kind) {
                ServerIssue.Kind.OUTDATED_VERSION -> {
                    UiText.StringResource(SetupR.string.add_server_error_outdated, it.detail ?: "")
                }
                ServerIssue.Kind.NOT_THIS_SERVER_TYPE -> {
                    UiText.StringResource(
                        SetupR.string.add_server_error_not_jellyfin,
                        it.detail ?: "",
                    )
                }
                ServerIssue.Kind.UNSUPPORTED_VERSION -> {
                    UiText.StringResource(SetupR.string.add_server_error_version, it.detail ?: "")
                }
                ServerIssue.Kind.SLOW_RESPONSE -> {
                    UiText.StringResource(SetupR.string.add_server_error_slow, it.detail ?: "")
                }
                ServerIssue.Kind.NO_ID,
                ServerIssue.Kind.UNKNOWN -> {
                    UiText.StringResource(CoreR.string.unknown_error)
                }
            }
        }
    }

    override suspend fun loadDisclaimer(): String? =
        withContext(Dispatchers.IO) { clientConnector().loginDisclaimer(clientAddress()) }

    override suspend fun login(username: String, password: String) {
        withContext(Dispatchers.IO) {
            val user = clientConnector().login(clientAddress(), username, password)

            saveAuthenticationResult(user)
        }
    }

    override suspend fun loginWithSecret(secret: String) {
        withContext(Dispatchers.IO) {
            val user = clientConnector().loginWithQuickConnect(clientAddress(), secret)

            saveAuthenticationResult(user)
        }
    }

    private suspend fun saveAuthenticationResult(authenticated: AuthenticatedUser) {
        val user =
            User(
                id = authenticated.id,
                name = authenticated.name,
                serverId = authenticated.serverId,
                accessToken = authenticated.accessToken,
                primaryImageTag = authenticated.primaryImageTag,
            )

        storedUsers.insertUser(user)
        storedUsers.setCurrentUser(authenticated.serverId, user.id)

        active.onSameServer {
            it.copy(accessToken = authenticated.accessToken, userId = authenticated.id)
        }
    }

    override suspend fun getUsers(serverId: ServerId): List<User> {
        return storedUsers.users(serverId)
    }

    override suspend fun getPublicUsers(serverId: ServerId): List<User> =
        withContext(Dispatchers.IO) {
            clientConnector().publicUsers(clientAddress()).map {
                User(
                    id = it.id,
                    name = it.name,
                    serverId = serverId,
                    primaryImageTag = it.primaryImageTag,
                )
            }
        }

    override suspend fun updateUserImageTag(userId: UserId, tag: String?) {
        storedUsers.setUserImageTag(userId, tag)
    }

    override suspend fun getCurrentUser(): User? {
        val currentServer = getCurrentServer() ?: return null
        return storedUsers.currentUser(currentServer.id)
    }

    override suspend fun deleteUser(userId: UserId) {
        // Let the user delete the current active user for now
        /*val currentUser = getCurrentUser() ?: return
        if (userId == currentUser.id) {
            Timber.e("You cannot delete the current user")
            return
        }*/
        val user = storedUsers.user(userId) ?: return
        endSessionOnServer(user)
        // CE (#334): its token no longer works, so it cannot stay the current user.
        val server = storedServers.server(user.serverId)
        if (server?.currentUserId == userId) {
            storedUsers.clearCurrentUser(server.id)
            active.onSameServer {
                if (it.userId == userId) it.copy(accessToken = null, userId = null) else it
            }
        }
        storedUsers.deleteUser(userId)
    }

    override suspend fun setCurrentUser(userId: UserId) {
        val server = getCurrentServer() ?: return
        val user = storedUsers.user(userId) ?: return
        // #988: only the user column, not the row as read above.
        storedUsers.setCurrentUser(server.id, user.id)

        active.onSameServer { it.copy(accessToken = user.accessToken, userId = user.id) }
    }

    override suspend fun clearCurrentUser() {
        val server = getCurrentServer() ?: return
        storedUsers.clearCurrentUser(server.id)
    }

    /**
     * Makes [addressId] the current address of its server. CE (#984): of any saved server, as the
     * Addresses screen opens for each; the client moves there only when that server is the one in
     * use.
     */
    override suspend fun setCurrentAddress(addressId: ServerAddressId) {
        select(addressId, from = null)
    }

    override suspend fun setCurrentAddressIfStill(
        addressId: ServerAddressId,
        from: ActiveServer,
    ): Boolean = select(addressId, from)

    /**
     * Two selections at once (two quick taps, or a tap and the automatic switch of #1167) must not
     * end with Room on one address and the client on the other: each writes both before the next
     * starts, and a selection once begun ends, also when its caller is cancelled (a reachability
     * probe that ran out of time). With [from], only while the server in use is still that one.
     */
    private suspend fun select(addressId: ServerAddressId, from: ActiveServer?): Boolean =
        addressSelection.withLock {
            withContext(NonCancellable) {
                if (from != null && active.value != from) return@withContext false
                val address = serverAddresses.address(addressId)
                val server = storedServers.server(address.serverId) ?: return@withContext false
                // An automatic move, not when the switch was turned off while it looked.
                if (from != null && !server.autoSwitchAddress) return@withContext false
                if (server.currentServerAddressId != address.id) {
                    // #988: only the address column, so a sign-out since the read is kept.
                    storedServers.setCurrentAddress(server.id, address.id)
                }
                // The server on the holder decides, in the same write: never another server's
                // address under this one's token, also while a switch has not reached the
                // preference yet.
                active.onSameServer {
                    if (it.serverId == server.id) it.copy(baseUrl = address.address) else it
                }
                true
            }
        }

    override suspend fun addAddress(serverId: ServerId, address: String): ServerAddress {
        // The connector normalises the input the same way addServer does, so a bare host or a
        // missing scheme resolves to a usable address. It does not touch the client's base URL,
        // and it runs unwatched: this server is not the one in use, so its answers (or silence)
        // must not reach the reachability banner or the return detector.
        // Only accept an address that actually points at the server being edited.
        // CE (#770): the connector of the server's type.
        val connector = connectors.ofStoredType(storedServers.server(serverId)?.type)
        val match =
            connector.findAddress(address, serverId)
                ?: throw AddressRejected(AddressRejected.Reason.NOT_FOUND)

        // CE (#1167): under the lock of the order, so a move never writes an order read before
        // this address was added.
        return addressSelection.withLock {
            val existing = storedServers.serverWithAddresses(serverId).addresses
            if (existing.any { it.address == match }) {
                throw AddressRejected(AddressRejected.Reason.ALREADY_SAVED)
            }

            val serverAddress = ServerAddress(ServerAddressId.random(), serverId, match)
            serverAddresses.insertAddress(serverAddress)
            serverAddress
        }
    }

    override suspend fun getAddresses(serverId: ServerId): List<ServerAddress> {
        return storedServers.serverWithAddresses(serverId).addresses
    }

    override suspend fun moveAddress(serverId: ServerId, addressId: ServerAddressId, up: Boolean) =
        // The order is read and written whole under the lock an added address takes too.
        addressSelection.withLock {
            val ids =
                storedServers.serverWithAddresses(serverId).addresses.map { it.id }.toMutableList()
            val from = ids.indexOf(addressId)
            val to = if (up) from - 1 else from + 1
            if (from < 0 || to !in ids.indices) return@withLock
            ids.add(to, ids.removeAt(from))
            // The whole order is written, so addresses that shared a place get one each.
            serverAddresses.setAddressOrder(serverId, ids)
        }

    override suspend fun getAutoSwitchAddress(serverId: ServerId): Boolean =
        storedServers.server(serverId)?.autoSwitchAddress ?: true

    override suspend fun setAutoSwitchAddress(serverId: ServerId, on: Boolean) =
        // Under the selection lock: an automatic move that waits for it reads the switch after.
        addressSelection.withLock { storedServers.setAutoSwitchAddress(serverId, on) }

    override suspend fun getCurrentAddress(serverId: ServerId): ServerAddress? {
        return serverAddresses.currentAddress(serverId)
    }

    override suspend fun deleteAddress(addressId: ServerAddressId): Boolean =
        // CE (#1167): checked and removed under the selection lock, so an automatic move cannot
        // make the address current between the check and the removal.
        addressSelection.withLock {
            val serverId = serverAddresses.address(addressId).serverId
            if (storedServers.server(serverId)?.currentServerAddressId == addressId) {
                return@withLock false
            }
            serverAddresses.deleteAddress(addressId)
            true
        }
}
