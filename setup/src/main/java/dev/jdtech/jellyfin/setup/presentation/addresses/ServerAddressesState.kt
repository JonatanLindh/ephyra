package dev.jdtech.jellyfin.setup.presentation.addresses

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.server.model.ServerAddress
import dev.jdtech.jellyfin.models.UiText

data class ServerAddressesState(
    val addresses: List<ServerAddress> = emptyList(),
    /** CE (#984): the address the server uses, which the screen marks. */
    val currentAddressId: ServerAddressId? = null,
    /** CE (#1167): whether the app moves between the addresses by itself. */
    val autoSwitch: Boolean = true,
    val error: Collection<UiText>? = null,
)
