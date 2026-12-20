package dev.jdtech.jellyfin.player.local.di

import android.app.Application
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.player.local.AndroidDeviceSubtitleFiles
import dev.jdtech.jellyfin.player.local.DeviceSubtitleFiles
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** CE (#853): the subtitle files picked on the device, with the dispatcher they are read on. */
@Module
@InstallIn(SingletonComponent::class)
object DeviceSubtitleFilesModule {
    @Provides
    @Singleton
    fun provideDeviceSubtitleFiles(
        application: Application,
        @ApplicationScope scope: CoroutineScope,
    ): DeviceSubtitleFiles = AndroidDeviceSubtitleFiles(application, Dispatchers.IO, scope)
}
