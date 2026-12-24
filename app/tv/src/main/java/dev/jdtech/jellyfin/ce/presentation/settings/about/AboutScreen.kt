package dev.jdtech.jellyfin.ce.presentation.settings.about

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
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
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * CE (#211): Settings → About on TV. One screen: the version and a QR code for a bug report on the
 * left, what you'd put in that report on the right, and buttons for the longer lists (licenses,
 * device profile) and the playback log. Only the sections scroll, and only when they don't fit
 * (#1303). There's no link to open: most TVs have no browser, so the QR code is the way to GitHub.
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
internal const val ABOUT_DEVICE_PROFILE_TAG = "ce_about_device_profile"
internal const val ABOUT_SAVE_LOG_TAG = "ce_about_save_log"
internal const val ABOUT_INFO_TAG = "ce_about_info"

private val INFO_SCROLL_STEP = 96.dp
// A press scrolls at least this far, or it is no scroll: a shorter one looks like a dead press.
private val INFO_SCROLL_SHORT = 24.dp
private val INFO_BAR_GAP = 12.dp
private val INFO_BAR_WIDTH = 4.dp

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
            // #1303: the sections take what the summary and the buttons leave, and scroll when
            // that is too little, so the buttons are always on screen.
            AboutInfoArea(below = firstButton, modifier = Modifier.weight(1f).fillMaxWidth()) {
                state.info?.let { info ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.large),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.default),
                        ) {
                            AppSection(info)
                            state.server?.let { ServerSection(it) }
                        }
                        DeviceSection(info = info, modifier = Modifier.weight(1f))
                    }
                }
            }
            // CE (#961): what the playback log holds, before it is saved.
            Text(
                text = stringResource(SettingsR.string.ce_export_playback_log_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = MaterialTheme.spacings.small),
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
                OutlinedButton(
                    onClick = onDeviceProfileClick,
                    border = ephyraButtonBorder(),
                    modifier = Modifier.testTag(ABOUT_DEVICE_PROFILE_TAG),
                ) {
                    Text(stringResource(SettingsR.string.about_device_profile))
                }
                OutlinedButton(
                    onClick = onSavePlaybackLog,
                    border = ephyraButtonBorder(),
                    modifier = Modifier.testTag(ABOUT_SAVE_LOG_TAG),
                ) {
                    Text(stringResource(SettingsR.string.ce_save_playback_log))
                }
            }
        }
    }

    LaunchedEffect(Unit) { firstButton.requestFocus() }
}

/** Where a press of Up or Down takes the sections, and whether it counts as a scroll. */
internal data class AboutScroll(val target: Int, val isScroll: Boolean)

/**
 * A press scrolls one [step] towards the end ([max], or 0 going up) and takes a rest shorter than
 * [short] with it, so the next press goes on to the buttons instead of moving the sections a few
 * pixels (#1312). With less than [short] left at the start, the press shows that rest and is not a
 * scroll: the focus moves on in the same press. [from] may lie past [max], when the sections got
 * shorter while a scroll to the old end was on its way: it counts as the end.
 */
internal fun aboutScroll(from: Int, max: Int, step: Int, short: Int, down: Boolean): AboutScroll {
    val start = from.coerceIn(0, max)
    val end = if (down) max else 0
    val left = abs(end - start)
    if (left < short) return AboutScroll(end, isScroll = false)
    val takesTheRest = left - step < short
    val target = if (takesTheRest) end else if (down) start + step else start - step
    return AboutScroll(target, isScroll = true)
}

/**
 * The left edge of the position bar: in the margin on the outer side of the sections, which is
 * their right in a left-to-right layout and their left in a right-to-left one (#1312).
 */
internal fun aboutBarLeft(width: Float, gap: Float, bar: Float, rtl: Boolean): Float =
    if (rtl) -gap - bar else width + gap

/**
 * The sections of the About screen (#1303). They fit on most TVs. Where they don't (a long server
 * address, a long decoder list, a language with longer words), the area scrolls: it then takes
 * focus above the buttons, Up and Down scroll it, and a bar in the margin shows where you are.
 */
@Composable
private fun AboutInfoArea(
    below: FocusRequester,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { INFO_SCROLL_STEP.roundToPx() }
    val short = with(LocalDensity.current) { INFO_SCROLL_SHORT.roundToPx() }
    val overflows = scrollState.maxValue > 0
    var focused by remember { mutableStateOf(false) }
    var target by remember { mutableIntStateOf(0) }
    var scrolling by remember { mutableStateOf<Job?>(null) }
    val barColor =
        if (focused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)

    Box(
        modifier =
            modifier
                .testTag(ABOUT_INFO_TAG)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val down = event.key == Key.DirectionDown
                    if (
                        event.type != KeyEventType.KeyDown ||
                            !(down || event.key == Key.DirectionUp)
                    ) {
                        return@onPreviewKeyEvent false
                    }
                    // A new scroll cancels the one in progress, so a repeated key adds its
                    // step to where that one was going, not to where it had got to.
                    val from = if (scrolling?.isActive == true) target else scrollState.value
                    val press = aboutScroll(from, scrollState.maxValue, step, short, down)
                    if (press.target != from) {
                        target = press.target
                        scrolling = scope.launch { scrollState.animateScrollTo(target) }
                    }
                    press.isScroll
                }
                // Down at the end goes to the first button, whichever is nearest.
                .focusProperties { down = below }
                .focusable(enabled = overflows)
                .drawWithContent {
                    drawContent()
                    val hidden = scrollState.maxValue
                    if (hidden > 0) {
                        // In the safe-area margin, so it covers no text.
                        val thumb = size.height * size.height / (size.height + hidden)
                        val top = (size.height - thumb) * scrollState.value / hidden
                        drawRoundRect(
                            color = barColor,
                            topLeft =
                                Offset(
                                    aboutBarLeft(
                                        width = size.width,
                                        gap = INFO_BAR_GAP.toPx(),
                                        bar = INFO_BAR_WIDTH.toPx(),
                                        rtl = layoutDirection == LayoutDirection.Rtl,
                                    ),
                                    top,
                                ),
                            size = Size(INFO_BAR_WIDTH.toPx(), thumb),
                            cornerRadius = CornerRadius(INFO_BAR_WIDTH.toPx() / 2),
                        )
                    }
                }
                .verticalScroll(scrollState),
    ) {
        content()
    }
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
