package dev.jdtech.jellyfin.setup.presentation.addresses

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId

sealed interface ServerAddressesAction {
    data class OnServerClick(val addressId: ServerAddressId) : ServerAddressesAction

    data class AddAddress(val address: String) : ServerAddressesAction

    data class DeleteAddress(val addressId: ServerAddressId) : ServerAddressesAction

    /** CE (#1167): one place earlier ([up]) or later in the order. */
    data class MoveAddress(val addressId: ServerAddressId, val up: Boolean) : ServerAddressesAction

    data class SetAutoSwitch(val on: Boolean) : ServerAddressesAction

    data object OnBackClick : ServerAddressesAction
}
