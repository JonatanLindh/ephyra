package dev.jdtech.jellyfin.server.jellyfin

import androidx.annotation.VisibleForTesting
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.port.RequestWatcher
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.domain.server.port.UserImage
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.UserDataChangeInfo
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import timber.log.Timber

/**
 * [ServerSession] over the Jellyfin client. Reads the client on every access: the address and the
 * user change when the user switches server or profile.
 *
 * #899: each of [baseUrl], [userId] and [accessToken] is one read of the holder's value
 * ([JellyfinApi.snapshot]).
 *
 * CE (#660): [socketContext] is where the socket subscriptions start and end. The SDK counts its
 * subscriptions in a plain field, so two that start or end at once on different threads can leave
 * the count wrong; the app passes one serial dispatcher. Tests leave it empty.
 */
class JellyfinServerSession(
    private val api: JellyfinApi,
    private val socketContext: CoroutineContext = EmptyCoroutineContext,
) : ServerSession {
    override val baseUrl: String?
        get() = api.snapshot().baseUrl

    override val userId: UserId?
        get() = api.snapshot().userId

    override val accessToken: String?
        get() = api.snapshot().accessToken

    override val unauthorized: Flow<String>
        get() = api.unauthorized

    override val serverReturned: Flow<Unit>
        get() = api.serverReturned

    /** The client's own field, which is volatile: OkHttp's threads read it. */
    override var requestWatcher: RequestWatcher?
        get() = api.requestWatcher
        set(value) {
            api.requestWatcher = value
        }

    override val probeTimeoutMs: Long
        get() = JellyfinApi.PROBE_TIMEOUT_MS

    /**
     * #763: talks to [baseUrl] as [userId] with [accessToken] from now on. #899: for the adapter's
     * tests only, in one write that keeps the server; the app writes the holder (rule R16).
     */
    @VisibleForTesting
    fun use(baseUrl: String?, accessToken: String?, userId: UserId?) {
        api.activeServer.onSameServer {
            it.copy(baseUrl = baseUrl, accessToken = accessToken, userId = userId)
        }
    }

    override suspend fun probe(): Boolean? = api.probeServer()

    /** `/Users/Me`: only a 401 to it says the token is gone. */
    override suspend fun isTokenValid(): Boolean =
        try {
            serverCall { api.userApi.getCurrentUser() }
            true
        } catch (e: ServerException.HttpStatus) {
            if (e.status == HTTP_UNAUTHORIZED) false else throw e
        }

    /**
     * Any subscription keeps the socket open; the SDK closes it a few seconds after the last one
     * ends. Play state messages need no start message, so nothing is streamed to us.
     *
     * #899: there is one socket, which reads the holder when it connects. When the address or the
     * token on the holder changes it closes and connects again with the new ones, as the SDK did on
     * `update` before: the server never has two sockets from the device.
     */
    override fun keepAlive(): Flow<Nothing> = flow {
        coroutineScope {
            watchSocketAddress()
            api.api.webSocket.subscribe<PlaystateMessage>().flowOn(socketContext).collect { message
                ->
                Timber.d("Ignoring play state command %s", message)
            }
        }
    }

    /**
     * CE (#660): a subscription of its own, next to [keepAlive]'s: it keeps the socket open while
     * collected, and its end or failure does not touch the other one. A message the SDK cannot read
     * never gets here (#1011); one that cannot be mapped is logged and skipped. It watches the
     * address and the token as [keepAlive] does, so a switch reconnects the socket also when it is
     * the only subscription left.
     */
    override fun userDataChanges(): Flow<UserDataPush> = flow {
        coroutineScope {
            watchSocketAddress()
            emitAll(
                api.api.webSocket
                    .subscribe<UserDataChangedMessage>()
                    .flowOn(socketContext)
                    .mapNotNull { message ->
                        try {
                            message.data?.toUserDataPush()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Skipping a user data message that could not be read")
                            null
                        }
                    },
            )
        }
    }

    /**
     * CE (#660): the address and the token the socket was last told about, shared by every
     * subscription's watcher. Null until the first watcher has seen one. Read and written only
     * under [socketToldLock].
     */
    private var socketTold: Pair<String?, String?>? = null
    private val socketToldLock = Any()

    /**
     * Reconnects the socket when the address or the token on the holder changes. Every subscription
     * runs this while it is collected, so the socket follows a switch as long as anything keeps it
     * open. CE (#660): when two watch, each compares the holder's value of now with [socketTold]
     * under one lock, so a change reconnects the socket once, and a watcher that runs late never
     * tells it an older value. The first value ever moves nothing.
     *
     * UNDISPATCHED: the value of now is taken before the socket connects, so every later change
     * reconnects it. Only the address and the token make a socket; a change of user alone keeps it.
     */
    private fun CoroutineScope.watchSocketAddress() {
        launch(start = CoroutineStart.UNDISPATCHED) {
            api.activeServer.flow
                .map { it.baseUrl to it.accessToken }
                .distinctUntilChanged()
                .collect {
                    synchronized(socketToldLock) {
                        val now = api.activeServer.flow.value.let { it.baseUrl to it.accessToken }
                        val before = socketTold
                        socketTold = now
                        if (before != null && before != now) api.socketMoved()
                    }
                }
        }
    }

    /** The server hands the picture out without authentication. */
    override fun userImageUrl(userId: UserId, tag: String): String? {
        val base = baseUrl?.trimEnd('/') ?: return null
        return "$base/Users/${userId.asString()}/Images/Primary?tag=$tag"
    }

    override suspend fun autoPlayNextEpisode(): Boolean? = call {
        val configuration = api.userApi.getCurrentUser().content.configuration
        if (configuration == null) Timber.w("The server gave no user configuration")
        configuration?.enableNextEpisodeAutoPlay
    }

    override suspend fun currentUserImage(): UserImage = call {
        val user = api.userApi.getCurrentUser().content
        UserImage(user.id.toUserId(), user.primaryImageTag)
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}

/** CE (#660): the server's pushed user data in our types. */
internal fun UserDataChangeInfo.toUserDataPush(): UserDataPush =
    UserDataPush(
        userId = userId.toUserId(),
        items =
            userDataList.map {
                PushedUserData(it.toServerUserData(), it.unplayedItemCount, it.playCount)
            },
    )
