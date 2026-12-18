package dev.jdtech.jellyfin.di

import android.app.Application
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.application.catalog.port.StoredLibraryNames
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.server.port.KnownServerState
import dev.jdtech.jellyfin.application.server.port.ServerAvailability
import dev.jdtech.jellyfin.application.userdata.port.UserDataSyncRequester
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.reachability.ServerReachability
import dev.jdtech.jellyfin.domain.catalog.model.CollectionType
import dev.jdtech.jellyfin.domain.server.port.CurrentServerCapabilities
import dev.jdtech.jellyfin.domain.server.port.MediaServer
import dev.jdtech.jellyfin.work.UserDataSync
import javax.inject.Singleton

/**
 * The repository's surroundings. The repository itself and Room are in `data`'s own modules
 * (`MediaRepositoryModule`, `DatabaseModule`, #899); what they take from `core` is bound here.
 */
@Module
@InstallIn(SingletonComponent::class)
object RepositoryModule {

    @Singleton @Provides fun provideDataChangeEvents(): DataChangeEvents = DataChangeEvents()

    @Singleton
    @Provides
    fun providePlaybackEvents(dataChanges: DataChangeEvents): PlaybackEvents =
        PlaybackEvents(dataChanges)

    /**
     * CE (#769): what the server in use can do, for code without a repository (settings), over the
     * MediaServer of the server in use (#770: `ServerModule`).
     */
    @Provides
    fun provideCurrentServerCapabilities(server: MediaServer): CurrentServerCapabilities =
        CurrentServerCapabilities {
            server.capabilities
        }

    /** #899: the repository asks the user data sync to run through this. */
    @Provides
    fun provideUserDataSyncRequester(userDataSync: UserDataSync): UserDataSyncRequester =
        userDataSync

    /** #899: the repository reads whether the server is known to be away through this. */
    @Provides
    fun provideKnownServerState(serverReachability: ServerReachability): KnownServerState =
        serverReachability

    /** CE (#912): the download queue goes on when the server is found back, through this. */
    @Provides
    fun provideServerAvailability(serverReachability: ServerReachability): ServerAvailability =
        serverReachability

    /** CE (#775): the stored libraries get the names the app uses for these kinds. */
    @Provides
    fun provideStoredLibraryNames(application: Application): StoredLibraryNames =
        StoredLibraryNames { type ->
            application.getString(
                when (type) {
                    CollectionType.Movies -> CoreR.string.movies_label
                    // CE (#1076): the stored libraries of the other kinds of movie.
                    CollectionType.MusicVideos -> CoreR.string.ce_music_videos_label
                    CollectionType.HomeVideos -> CoreR.string.ce_home_videos_label
                    else -> CoreR.string.shows_label
                },
            )
        }
}
