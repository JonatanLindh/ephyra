package dev.jdtech.jellyfin.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.about.AboutInfo
import dev.jdtech.jellyfin.about.AboutInfoSource
import dev.jdtech.jellyfin.about.AboutServer
import dev.jdtech.jellyfin.application.downloads.port.DownloadSettings
import dev.jdtech.jellyfin.application.log.service.PlaybackLog
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.application.server.port.CurrentServerId
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.settings.port.PlayerSettings
import dev.jdtech.jellyfin.core.AppVariant
import dev.jdtech.jellyfin.domain.playback.model.ProbedCodecs
import dev.jdtech.jellyfin.domain.playback.port.DeviceCodecs
import dev.jdtech.jellyfin.domain.playback.port.DeviceReportSource
import dev.jdtech.jellyfin.domain.playback.port.snapshot
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Backs the About screen's "Export device profile" action, and (CE #211) the install, server and
 * device info the TV About screen shows.
 *
 * Lives in `core`, where the About information is read ([AboutInfoSource]) next to the device
 * report (the [DeviceReportSource] of the server adapter) and the settings ports (#969). The
 * AboutScreen itself stays in `app/phone` and consumes this VM via `hiltViewModel()`.
 *
 * Report assembly + JSON encoding runs on [kotlinx.coroutines.Dispatchers.Default] (see
 * [DeviceReportSource.buildJson]) so the UI thread is never blocked while a few KB of
 * `kotlinx.serialization` output is produced. The resulting payload is delivered to the UI as a
 * one-shot event.
 */
@HiltViewModel
class AboutViewModel
@Inject
constructor(
    private val aboutInfo: AboutInfoSource,
    private val codecs: DeviceCodecs,
    private val deviceReport: DeviceReportSource,
    private val currentServer: CurrentServerId,
    private val playerSettings: PlayerSettings,
    private val downloadSettings: DownloadSettings,
    private val storedServers: StoredServers,
    // A Provider, so the repository is only made when the info loads.
    private val account: Provider<CurrentAccount>,
    /** CE (#961): the lines of the last playbacks, for "Export playback log". */
    private val playbackLog: PlaybackLog,
    val appVariant: AppVariant,
) : ViewModel() {

    private val _state = MutableStateFlow(AboutState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<AboutEvent>()
    val events = eventsChannel.receiveAsFlow()

    fun onAction(action: AboutAction) {
        when (action) {
            AboutAction.OnLoadInfo -> loadInfo()
            is AboutAction.OnExportDeviceProfile -> {
                exportDeviceProfile(
                    findroidVersion = action.findroidVersion,
                    findroidBuildType = action.findroidBuildType,
                    target = action.target,
                )
            }
            is AboutAction.OnExportPlaybackLog -> {
                exportPlaybackLog(
                    appVersion = action.appVersion,
                    buildType = action.buildType,
                    target = action.target,
                )
            }
        }
    }

    /**
     * CE (#961): the playback log with the app and the device above it. Nothing is kept on disk;
     * the screen shares, copies or saves the text, as the user picked.
     */
    private fun exportPlaybackLog(appVersion: String, buildType: String, target: LogTarget) {
        viewModelScope.launch {
            val text =
                withContext(Dispatchers.Default) {
                    if (playbackLog.isEmpty()) return@withContext null
                    val info = _state.value.info ?: aboutInfo.read()
                    playbackLog.export(
                        listOf(
                            "Ephyra $appVersion ($buildType, ${appVariant.name.lowercase()}, " +
                                "${info.abi}), from ${info.installSource}",
                            "Device: ${info.device}, Android ${info.androidVersion}",
                            "Player backend now: ${playerSettings.backend}",
                            "Tokens and query strings are left out, but the server's address is in it: " +
                                "read it before you post it.",
                        ),
                    )
                }
            eventsChannel.send(
                when {
                    text == null -> AboutEvent.NoPlaybackLog
                    target == LogTarget.Share -> AboutEvent.SharePlaybackLog(text)
                    target == LogTarget.Clipboard -> AboutEvent.CopyPlaybackLog(text)
                    else -> AboutEvent.SavePlaybackLog(text)
                },
            )
        }
    }

    private fun loadInfo() {
        if (_state.value.info != null) return
        viewModelScope.launch {
            val info = withContext(Dispatchers.Default) { aboutInfo.read() }
            _state.update { it.copy(info = info, codecs = codecs.probedCodecsSnapshot()) }

            val serverId = currentServer.get() ?: return@launch
            val data = storedServers.serverWithAddressAndUser(serverId) ?: return@launch
            _state.update {
                it.copy(
                    server =
                        AboutServer(
                            name = data.server.name,
                            address = data.address?.address,
                            userName = data.user?.name,
                            jellyfinVersion = null,
                        ),
                )
            }
            val version =
                try {
                    account.get().getServerInfo().version
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not read the server version")
                    null
                }
            _state.update { it.copy(server = it.server?.copy(jellyfinVersion = version)) }
        }
    }

    private fun exportDeviceProfile(
        findroidVersion: String,
        findroidBuildType: String,
        target: ExportTarget,
    ) {
        // Don't queue a second export while one is already running — the JSON
        // build is cheap but each tap also has UI side effects (chooser /
        // toast) we don't want to fire twice in a row.
        if (_state.value.isExporting) return
        viewModelScope.launch {
            _state.value = _state.value.copy(isExporting = true)
            try {
                val directPlayDolbyVision = playerSettings.directPlayDolbyVision
                val decoders =
                    withContext(Dispatchers.Default) {
                        codecs.snapshot(checkDisplayDolbyVision = directPlayDolbyVision)
                    }
                val json =
                    deviceReport.buildJson(
                        appVersion = findroidVersion,
                        buildType = findroidBuildType,
                        transcodeDolbyVision = downloadSettings.downloadTranscodeDolbyVision,
                        directPlayDolbyVision = directPlayDolbyVision,
                        decoders = decoders,
                    )
                eventsChannel.send(
                    when (target) {
                        ExportTarget.Share -> AboutEvent.ShareDeviceProfile(json)
                        ExportTarget.Clipboard -> AboutEvent.CopyDeviceProfile(json)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                eventsChannel.send(AboutEvent.ExportFailed(e))
            } finally {
                _state.value = _state.value.copy(isExporting = false)
            }
        }
    }
}

data class AboutState(
    val isExporting: Boolean = false,
    /** Null until [AboutAction.OnLoadInfo] has read it. */
    val info: AboutInfo? = null,
    val codecs: ProbedCodecs? = null,
    /** Null when there's no current server. */
    val server: AboutServer? = null,
)

sealed interface AboutAction {
    data object OnLoadInfo : AboutAction

    data class OnExportDeviceProfile(
        val findroidVersion: String,
        val findroidBuildType: String,
        val target: ExportTarget,
    ) : AboutAction

    /** CE (#961). */
    data class OnExportPlaybackLog(
        val appVersion: String,
        val buildType: String,
        val target: LogTarget,
    ) : AboutAction
}

/** CE (#961): where the playback log goes. The phone shares or copies it, the TV saves it. */
enum class LogTarget {
    Share,
    Clipboard,
    Save,
}

enum class ExportTarget {
    Share,
    Clipboard,
}

sealed interface AboutEvent {
    data class ShareDeviceProfile(val json: String) : AboutEvent

    data class CopyDeviceProfile(val json: String) : AboutEvent

    data class ExportFailed(val cause: Throwable) : AboutEvent

    data class SharePlaybackLog(val text: String) : AboutEvent

    data class CopyPlaybackLog(val text: String) : AboutEvent

    data class SavePlaybackLog(val text: String) : AboutEvent

    /** Nothing has played since the app started, so there is no log. */
    data object NoPlaybackLog : AboutEvent
}
