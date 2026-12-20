package dev.jdtech.jellyfin.application.server.port

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId

/**
 * CE (#1167): makes an address the one its server uses, as a tap on the Addresses screen does: the
 * server's current address in Room, the copy of the session in preferences and the client move in
 * one step (#984). Implemented by setup (`SetupRepositoryImpl.setCurrentAddress`).
 */
fun interface AddressSelection {
    suspend fun selectAddress(addressId: ServerAddressId)
}
