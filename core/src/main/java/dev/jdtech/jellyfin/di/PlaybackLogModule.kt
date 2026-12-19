package dev.jdtech.jellyfin.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.log.service.PlaybackLog
import dev.jdtech.jellyfin.application.settings.port.PlayerSettings
import dev.jdtech.jellyfin.core.AppVariant
import javax.inject.Singleton

/**
 * #961: one [PlaybackLog] for the process: the player writes to it, About exports it. Each attempt
 * starts with the backend and the network, read when the player opens.
 */
@Module
@InstallIn(SingletonComponent::class)
object PlaybackLogModule {
    @Provides
    @Singleton
    fun providePlaybackLog(
        playerSettings: PlayerSettings,
        connectivity: NetworkConnectivity,
        appVariant: AppVariant,
    ): PlaybackLog =
        PlaybackLog(
            now = System::currentTimeMillis,
            attemptHeader = {
                listOf(
                    "Player: ${playerSettings.backend} on ${appVariant.name.lowercase()}",
                    "Network: " +
                        when {
                            !connectivity.isOnline() -> "offline"
                            connectivity.isMetered() -> "online, metered"
                            else -> "online, not metered"
                        },
                )
            },
        )
}
