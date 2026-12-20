package dev.jdtech.jellyfin.application.server.port

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.server.port.ActiveServer

/**
 * CE (#1167): makes an address the one its server uses, as a tap on the Addresses screen does: the
 * server's current address in Room, the copy of the session in preferences and the client move in
 * one step (#984). Implemented by setup (`SetupRepositoryImpl.setCurrentAddressIfStill`).
 */
fun interface AddressSelection {
    /**
     * Moves to [addressId] only while the server in use is still [from], checked under the same
     * lock as a tap: an address the user picked in the meantime is kept. The move ends once begun,
     * also when the caller is cancelled. True when it moved.
     */
    suspend fun selectAddress(addressId: ServerAddressId, from: ActiveServer): Boolean
}
