package dev.jdtech.jellyfin

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.core.presentation.database.DatabaseStartupError
import dev.jdtech.jellyfin.core.presentation.downloader.DownloadPumpService
import dev.jdtech.jellyfin.core.presentation.posters.LocalPosterSize
import dev.jdtech.jellyfin.core.presentation.session.LocalServerSession
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.Spoilers
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.utils.KeyboardShortcuts
import dev.jdtech.jellyfin.presentation.utils.LocalDownloadConvertsDolbyVision
import dev.jdtech.jellyfin.presentation.utils.LocalDownloadQuality
import dev.jdtech.jellyfin.presentation.utils.LocalNotificationPermissionRequest
import dev.jdtech.jellyfin.presentation.utils.LocalServerStatus
import dev.jdtech.jellyfin.presentation.utils.LocalSideBackdrop
import dev.jdtech.jellyfin.presentation.utils.ProvideLocalNetworkBlock
import dev.jdtech.jellyfin.presentation.utils.ServerStatusUi
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.LocalPlaybackStopped
import dev.jdtech.jellyfin.utils.shouldRequestNotificationPermission
import dev.jdtech.jellyfin.viewmodels.MainViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var playbackEvents: PlaybackEvents

    @Inject lateinit var dataChangeEvents: DataChangeEvents

    @Inject lateinit var serverSession: Lazy<ServerSession>

    @Inject lateinit var appPreferences: AppPreferences

    // CE (#372): registered here rather than in the download quality dialog, which closes on the
    // tap that asks. The download has already started; once allowed, its notification is posted
    // again, because the one posted before the answer was dropped.
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) DownloadPumpService.refreshNotification(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        lifecycleScope.launch {
            if ((application as BaseApplication).databaseReady.await()) {
                showMainContent()
            } else {
                setContent { FindroidTheme { DatabaseStartupError() } }
            }
        }
    }

    private fun showMainContent() {
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            // CE (#633): a sync that sent offline progress reloads the screen on display too.
            val stopped = remember { merge(playbackEvents.stopped.map {}, dataChangeEvents.synced) }
            // CE (#281): whether the server answers, for the banner and the error pages.
            val server by viewModel.serverStatus.collectAsStateWithLifecycle()
            val serverStatus =
                remember(server) {
                    ServerStatusUi(
                        unreachable = server.unreachable,
                        confirmedUnreachable = server.confirmedUnreachable,
                        hasDownloads = server.hasDownloads,
                        check = viewModel::checkServer,
                        bannerDismissed = server.bannerDismissed,
                        dismissBanner = viewModel::dismissServerBanner,
                        showBanner = viewModel::showServerBanner,
                    )
                }

            FindroidTheme(dynamicColor = state.isDynamicColors) {
                if (!state.isLoading) {
                    CompositionLocalProvider(
                        LocalSpoilers provides Spoilers(state.hideSpoilers),
                        LocalPosterSize provides state.posterSize,
                        LocalSideBackdrop provides state.sideBackdrop,
                        LocalServerStatus provides serverStatus,
                        LocalServerSession provides serverSession.get(),
                        LocalPlaybackStopped provides stopped,
                        LocalNotificationPermissionRequest provides ::requestNotificationPermission,
                        LocalDownloadQuality provides
                            {
                                appPreferences.getValue(appPreferences.downloadQuality)
                            },
                        LocalDownloadConvertsDolbyVision provides
                            {
                                appPreferences.getValue(
                                    appPreferences.downloadTranscodeDolbyVision,
                                )
                            },
                    ) {
                        // CE (#571): the error screens know when local network access is what
                        // keeps the server out of reach, and can ask for it.
                        ProvideLocalNetworkBlock {
                            NavigationRoot(
                                hasServers = state.hasServers,
                                hasCurrentServer = state.hasCurrentServer,
                                hasCurrentUser = state.hasCurrentUser,
                                showFavoritesTab = state.showFavoritesTab,
                                askUserOnStart = state.askUserOnStart,
                                profileLocked = state.profileLocked,
                            )
                        }
                    }
                }
            }
        }
    }

    /** CE (#372): asked when the user starts a download, never on start or recreation. */
    private fun requestNotificationPermission() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (shouldRequestNotificationPermission(Build.VERSION.SDK_INT, granted)) {
            notificationPermissionLauncher.launch(permission)
        }
    }

    // CE (R8): shortcuts such as Ctrl+F work whether or not anything has focus.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        KeyboardShortcuts.onKeyEvent(event) || super.dispatchKeyEvent(event)
}
