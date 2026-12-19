package dev.jdtech.jellyfin.ce.presentation.settings.about

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.BuildConfig
import dev.jdtech.jellyfin.about.AboutInfo
import dev.jdtech.jellyfin.about.AboutServer
import dev.jdtech.jellyfin.about.BugReportLink
import dev.jdtech.jellyfin.about.InstallSource
import dev.jdtech.jellyfin.about.ReleaseChannel
import dev.jdtech.jellyfin.about.ScreenSummary
import dev.jdtech.jellyfin.about.buildText
import dev.jdtech.jellyfin.about.channelText
import dev.jdtech.jellyfin.about.decodersText
import dev.jdtech.jellyfin.about.hdrText
import dev.jdtech.jellyfin.about.installSourceText
import dev.jdtech.jellyfin.about.resolutionText
import dev.jdtech.jellyfin.ce.ui.QrCode
import dev.jdtech.jellyfin.ce.ui.TvSafeArea
import dev.jdtech.jellyfin.ce.ui.focus.ephyraButtonBorder
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import dev.jdtech.jellyfin.viewmodels.AboutAction
import dev.jdtech.jellyfin.viewmodels.AboutEvent
import dev.jdtech.jellyfin.viewmodels.AboutState
import dev.jdtech.jellyfin.viewmodels.AboutViewModel
import dev.jdtech.jellyfin.viewmodels.LogTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CE (#211): Settings → About on TV. One screen, no scrolling: the version and a QR code for a bug
 * report on the left, what you'd put in that report on the right, and buttons for the longer lists
 * (licenses, device profile). There's no link to open: most TVs have no browser, so the QR code is
 * the way to GitHub.
 */
@Composable
fun AboutScreen(
    navigateToLicenses: () -> Unit,
    navigateToDeviceProfile: () -> Unit,
    viewModel: AboutViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { viewModel.onAction(AboutAction.OnLoadInfo) }

    // CE (#961): most TVs have no share sheet, so the log is saved to a file.
    ObserveAsEvents(viewModel.events) { event ->
        val text =
            when (event) {
                is AboutEvent.SavePlaybackLog -> event.text
                is AboutEvent.SharePlaybackLog -> event.text
                is AboutEvent.CopyPlaybackLog -> event.text
                AboutEvent.NoPlaybackLog -> {
                    Toast.makeText(
                            context,
                            context.getString(SettingsR.string.ce_playback_log_empty),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                    return@ObserveAsEvents
                }
                else -> return@ObserveAsEvents
            }
        scope.launch {
            val where = withContext(Dispatchers.IO) { savePlaybackLog(context, text) }
            val message =
                if (where != null) {
                    context.getString(SettingsR.string.ce_playback_log_saved, where)
                } else {
                    context.getString(SettingsR.string.ce_playback_log_save_failed)
                }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    AboutScreenLayout(
        state = state,
        onLicensesClick = navigateToLicenses,
        onDeviceProfileClick = navigateToDeviceProfile,
        onSavePlaybackLog = {
            viewModel.onAction(
                AboutAction.OnExportPlaybackLog(
                    appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    buildType = BuildConfig.BUILD_TYPE,
                    target = LogTarget.Save,
                ),
            )
        },
    )
}

internal const val ABOUT_LICENSES_TAG = "ce_about_licenses"

/**
 * How far a focused pill button reaches past its bottom edge: tv-material's 1.1 focus scale of a 40
 * dp button (2 dp), and the ring 2 dp outside it, 3 dp wide, scaled too (#539).
 */
private val FOCUSED_BUTTON_OVERHANG = 8.dp

@Composable
internal fun AboutScreenLayout(
    state: AboutState,
    onLicensesClick: () -> Unit,
    onDeviceProfileClick: () -> Unit,
    onSavePlaybackLog: () -> Unit = {},
) {
    val firstButton = remember { FocusRequester() }

    Row(
        modifier = Modifier.fillMaxSize().padding(TvSafeArea.paddingValues),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.large),
    ) {
        Column(modifier = Modifier.width(260.dp).fillMaxHeight()) {
            Image(
                painter = painterResource(CoreR.drawable.ic_banner),
                contentDescription = null,
                modifier = Modifier.width(220.dp),
            )
            state.info?.let { info ->
                Text(
                    text = info.versionName,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                )
                Spacer(Modifier.weight(1f))
                QrCode(
                    text =
                        BugReportLink.build(
                            info = info,
                            jellyfinVersion = state.server?.jellyfinVersion,
                            isTv = true,
                        ),
                    size = 184.dp,
                )
                Text(
                    text = stringResource(SettingsR.string.about_report_problem),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = MaterialTheme.spacings.small),
                )
                Text(
                    text = stringResource(SettingsR.string.about_report_problem_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Text(
                text = stringResource(SettingsR.string.about),
                style = MaterialTheme.typography.displaySmall,
            )
            Spacer(Modifier.height(MaterialTheme.spacings.default))
            state.info?.let { info ->
                Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.large)) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
                    ) {
                        AppSection(info)
                        state.server?.let { ServerSection(it) }
                    }
                    DeviceSection(info = info, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.weight(1f))
            // CE (#961): what the playback log holds, before it is saved.
            Text(
                text = stringResource(SettingsR.string.ce_export_playback_log_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = MaterialTheme.spacings.small),
            )
            // #539: room below for the focused button's scale and ring, inside the safe area.
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                modifier = Modifier.padding(bottom = FOCUSED_BUTTON_OVERHANG),
            ) {
                Button(
                    onClick = onLicensesClick,
                    border = ephyraButtonBorder(),
                    modifier = Modifier.focusRequester(firstButton).testTag(ABOUT_LICENSES_TAG),
                ) {
                    Text(stringResource(SettingsR.string.about_licenses))
                }
                OutlinedButton(onClick = onDeviceProfileClick, border = ephyraButtonBorder()) {
                    Text(stringResource(SettingsR.string.about_device_profile))
                }
                OutlinedButton(onClick = onSavePlaybackLog, border = ephyraButtonBorder()) {
                    Text(stringResource(SettingsR.string.ce_save_playback_log))
                }
            }
        }
    }

    LaunchedEffect(Unit) { firstButton.requestFocus() }
}

@Composable
private fun AppSection(info: AboutInfo) {
    InfoSection(title = stringResource(SettingsR.string.about_section_app)) {
        InfoRow(
            label = stringResource(SettingsR.string.about_version),
            value = "${info.versionName} (${info.versionCode})",
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_channel),
            value = channelText(info.channel),
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_installed_from),
            value = installSourceText(info.installSource),
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_build),
            value = buildText(info, isTv = true),
        )
    }
}

@Composable
private fun ServerSection(server: AboutServer) {
    val unknown = stringResource(SettingsR.string.about_unknown)
    InfoSection(title = stringResource(SettingsR.string.about_section_server)) {
        InfoRow(label = stringResource(SettingsR.string.about_server_name), value = server.name)
        InfoRow(
            label = stringResource(SettingsR.string.about_server_address),
            value = server.address ?: unknown,
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_signed_in_as),
            value = server.userName ?: unknown,
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_jellyfin_version),
            value = server.jellyfinVersion ?: unknown,
        )
    }
}

@Composable
private fun DeviceSection(info: AboutInfo, modifier: Modifier = Modifier) {
    InfoSection(
        title = stringResource(SettingsR.string.about_section_device),
        modifier = modifier,
    ) {
        InfoRow(label = stringResource(SettingsR.string.about_device_model), value = info.device)
        InfoRow(
            label = stringResource(SettingsR.string.about_android_version),
            value = info.androidVersion,
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_screen),
            value = resolutionText(info.screen),
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_hdr),
            value = hdrText(info.screen.hdrTypes),
        )
        InfoRow(
            label = stringResource(SettingsR.string.about_video_decoders),
            value = decodersText(info),
        )
    }
}

internal val previewInfo =
    AboutInfo(
        versionName = "2.3.0",
        versionCode = 2030010,
        channel = ReleaseChannel.STABLE,
        installSource = InstallSource.Obtainium,
        abi = "armeabi-v7a",
        is64Bit = false,
        manufacturer = "Xiaomi",
        model = "MIBOX4",
        androidVersion = "9",
        screen =
            ScreenSummary(
                widthPx = 3840,
                heightPx = 2160,
                refreshRateHz = 60f,
                supportedRefreshRatesHz = listOf(23.976f, 24f, 50f, 59.94f, 60f),
                hdrTypes = listOf("DOLBY_VISION", "HDR10", "HLG"),
            ),
        videoDecoders = listOf("av1", "h264", "hevc", "vp9"),
        dolbyVisionProfiles = listOf(5, 8),
    )

@Preview(device = "id:tv_1080p")
@Composable
private fun AboutScreenLayoutPreview() {
    FindroidTheme {
        AboutScreenLayout(
            state =
                AboutState(
                    info = previewInfo,
                    server =
                        AboutServer(
                            name = "Home",
                            address = "https://jellyfin.example.com",
                            userName = "demo",
                            jellyfinVersion = "10.11.2",
                        ),
                ),
            onLicensesClick = {},
            onDeviceProfileClick = {},
        )
    }
}
