package dev.jdtech.jellyfin.setup.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.application.server.port.AddressSelection
import dev.jdtech.jellyfin.application.server.port.ServerAddresses
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.server.port.StoredUsers
import dev.jdtech.jellyfin.core.server.ServerConnectors
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.setup.data.SetupRepositoryImpl
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SetupDataModule {
    @Singleton
    @Provides
    fun provideSetupRepository(
        connectors: ServerConnectors,
        storedServers: StoredServers,
        serverAddresses: ServerAddresses,
        storedUsers: StoredUsers,
        appPreferences: AppPreferences,
        active: ActiveServerHolder,
    ): SetupRepository {
        return SetupRepositoryImpl(
            connectors = connectors,
            storedServers = storedServers,
            serverAddresses = serverAddresses,
            storedUsers = storedUsers,
            appPreferences = appPreferences,
            active = active,
        )
    }

    /** CE (#1167): the automatic move to another address takes the path of a tap on the screen. */
    @Provides
    fun provideAddressSelection(setupRepository: SetupRepository): AddressSelection =
        AddressSelection { addressId, from ->
            setupRepository.setCurrentAddressIfStill(addressId, from)
        }
}
