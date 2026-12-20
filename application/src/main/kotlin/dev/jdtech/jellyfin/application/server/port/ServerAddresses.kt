package dev.jdtech.jellyfin.application.server.port

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.server.model.ServerAddress

/**
 * #967: the addresses of the saved servers, each keyed by its own random id.
 *
 * Saved in the database (#899): each method is one query. Which server, address and user the client
 * uses is not decided here: callers switch the client themselves, after writing. One of the roles
 * the server store was split into (#967); `RoomServerStore` in `data` implements them all.
 */
interface ServerAddresses {
    /**
     * Saves [address], replacing a saved address with its id. CE (#1167): a new address goes at the
     * end of its server's order, a saved one keeps its place ([ServerAddress.position] is not
     * read).
     */
    suspend fun insertAddress(address: ServerAddress)

    /**
     * CE (#1167): puts the addresses [ids] of [serverId] in that order, the preferred one first.
     */
    suspend fun setAddressOrder(serverId: ServerId, ids: List<ServerAddressId>)

    /** The address [id]. Throws when it is not saved. */
    suspend fun address(id: ServerAddressId): ServerAddress

    /** The address the server [serverId] uses, or null when it has none. */
    suspend fun currentAddress(serverId: ServerId): ServerAddress?

    suspend fun deleteAddress(id: ServerAddressId)
}
