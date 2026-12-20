package dev.jdtech.jellyfin.domain.server.model

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId

/**
 * A saved server (#899: the app's own model of a row of Room's `servers` table). It has no current
 * user until someone logs in: setup saves the server first.
 */
data class Server(
    val id: ServerId,
    val name: String,
    val currentServerAddressId: ServerAddressId?,
    val currentUserId: UserId?,
    /**
     * CE (#770): the kind of server, as [ServerType.value]. Every server saved before the type was
     * stored is a Jellyfin server. Read it through [serverType].
     */
    val type: String = ServerType.JELLYFIN.value,
    /**
     * CE (#1167): whether the app moves to another of the server's addresses by itself when the one
     * in use stops answering, and back to an earlier one in [ServerAddress.position] order after a
     * network change. On for every server, also those saved before it existed.
     */
    val autoSwitchAddress: Boolean = true,
)

/** CE (#770): the type of [Server], or null when this version does not know [Server.type]. */
val Server.serverType: ServerType?
    get() = ServerType.fromValue(type)

/**
 * A saved address of a [Server]; the app gives each one a random id. CE (#1167): [position] is its
 * place in the server's order, lowest first: the first is the preferred one. Two addresses may
 * share a position; then they keep the order they were read in.
 */
data class ServerAddress(
    val id: ServerAddressId,
    val serverId: ServerId,
    val address: String,
    val position: Int = 0,
)

/** CE (#1167): the addresses in the server's order, the preferred one first. */
fun List<ServerAddress>.inOrder(): List<ServerAddress> = sortedBy { it.position }

/**
 * A saved server with all its addresses and its current user. CE (#1167): the addresses are in the
 * server's order, the preferred one first.
 */
data class ServerWithAddresses(
    val server: Server,
    val addresses: List<ServerAddress>,
    val user: User?,
)

/**
 * CE (#984): the address the server uses, which the server lists show; the first one when none is
 * set as current. Null for a server without addresses.
 */
val ServerWithAddresses.currentAddress: ServerAddress?
    get() =
        addresses.firstOrNull { it.id == server.currentServerAddressId } ?: addresses.firstOrNull()

/** A saved server with its current address and its current user, either of which may be unset. */
data class ServerWithAddressAndUser(
    val server: Server,
    val address: ServerAddress?,
    val user: User?,
)
