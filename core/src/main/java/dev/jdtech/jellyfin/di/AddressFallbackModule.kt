package dev.jdtech.jellyfin.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.application.server.port.AddressSelection
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.server.service.AddressFallback
import dev.jdtech.jellyfin.core.server.ServerConnectors
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.utils.TimberAppLog
import javax.inject.Singleton

/**
 * CE (#1167): the move to another address of the server in use. An address counts when the
 * connector of the server's type finds that server at it, unwatched and without the token
 * (`ServerConnector.findAddress`), at that address and not at another candidate made from it.
 */
@Module
@InstallIn(SingletonComponent::class)
object AddressFallbackModule {
    @Provides
    @Singleton
    fun provideAddressFallback(
        active: ActiveServerHolder,
        storedServers: StoredServers,
        selection: AddressSelection,
        connectors: ServerConnectors,
        serverSession: ServerSession,
    ): AddressFallback =
        AddressFallback(
            active = active,
            serverWithAddresses = storedServers::serverWithAddresses,
            selection = selection,
            answersAs = { address, server ->
                val found =
                    connectors.ofStoredTypeOrNull(server.type)?.findAddress(address, server.id)
                AddressFallback.sameAddress(found, address)
            },
            checkTimeoutMs = serverSession.probeTimeoutMs,
            log = TimberAppLog("AddressFallback"),
        )
}
