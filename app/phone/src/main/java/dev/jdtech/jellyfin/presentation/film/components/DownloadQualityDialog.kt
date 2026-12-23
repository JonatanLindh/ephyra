package dev.jdtech.jellyfin.presentation.film.components

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.downloads.rule.DownloadOption
import dev.jdtech.jellyfin.domain.downloads.rule.downloadOptions
import dev.jdtech.jellyfin.presentation.components.BaseDialog
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalDownloadConvertsDolbyVision
import dev.jdtech.jellyfin.presentation.utils.LocalDownloadQuality
import dev.jdtech.jellyfin.presentation.utils.LocalNotificationPermissionRequest
import dev.jdtech.jellyfin.settings.domain.VideoQualities

/**
 * Quality picker shown when starting a download. Tapping an option starts the download immediately:
 * [onSelect] receives the bitrate cap in bits/sec, or null for original quality. Files under the
 * cap still download as the original; files over it are transcoded down to it by the server.
 *
 * CE (#372): every download the user starts passes here, so this is where the notification
 * permission is asked for, right after the download has started. The download never waits for the
 * answer.
 *
 * #769: [capped] is whether the server can transcode a download down to a cap; without it the only
 * choice is the original.
 *
 * #1241: with a quality set in Settings (Downloads), the dialog does not show: the download starts
 * at that quality as soon as it opens.
 *
 * #1294 (ADR 0004): for an [item] whose versions are known the dialog lists what can end up on the
 * device ([downloadOptions]): each version as the file it is, then the conversions, each with its
 * size and the version it is made from. #1308: a Dolby Vision version the server will convert
 * because of the setting says so in place of "File on the server", and shows no size. A tap gives
 * [onSelectVersion] the cap and that version. Without an item it lists the caps as before. A season
 * or a show gives the first episode it queues as [item] and says so with [firstOfSeveral]: the
 * dialog then notes that the sizes are that episode's and that the others follow its version.
 */
@Composable
fun DownloadQualityDialog(
    capped: Boolean,
    onSelect: (maxBitrate: Int?) -> Unit,
    onDismiss: () -> Unit,
    item: Item? = null,
    onSelectVersion: (maxBitrate: Int?, sourceId: MediaSourceId) -> Unit = { maxBitrate, _ ->
        onSelect(maxBitrate)
    },
    firstOfSeveral: Boolean = false,
) {
    val lazyListState = rememberLazyListState()
    val requestNotificationPermission = LocalNotificationPermissionRequest.current
    val readSetting = LocalDownloadQuality.current
    val preset = remember { VideoQualities.presetDownload(readSetting(), capped) }

    if (preset != null) {
        LaunchedEffect(Unit) {
            onSelect(preset.takeIf { it > 0 })
            requestNotificationPermission()
        }
        return
    }

    // #1308: read when the dialog opens, like the quality above. A server type that cannot
    // convert sends the file whatever the setting says. What this user may do on the server is
    // not known here: one who may not convert gets the file, as with the capped rows.
    val convertsDolbyVision = LocalDownloadConvertsDolbyVision.current
    val options =
        remember(item, capped) {
            item
                ?.let {
                    downloadOptions(
                        it.sources,
                        VideoQualities.downloadChoices(capped),
                        it.runtimeTicks,
                        convertsDolbyVision = capped && convertsDolbyVision(),
                    )
                }
                .orEmpty()
        }

    BaseDialog(title = stringResource(CoreR.string.download_quality), onDismiss = onDismiss) {
        if (firstOfSeveral && options.isNotEmpty()) {
            Text(
                text = stringResource(CoreR.string.ce_download_option_first_episode),
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            horizontal = MaterialTheme.spacings.default,
                            vertical = MaterialTheme.spacings.small,
                        ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (lazyListState.canScrollBackward) {
            HorizontalDivider()
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            state = lazyListState,
        ) {
            if (options.isNotEmpty()) {
                val oneVersion = options.count { it.maxBitrate == null } == 1
                items(
                    items = options,
                    key = { "${it.source.id.asString()}@${it.maxBitrate ?: 0}" },
                ) { option ->
                    DownloadOptionRow(
                        option = option,
                        oneVersion = oneVersion,
                        onClick = {
                            onSelectVersion(option.maxBitrate, option.source.id)
                            requestNotificationPermission()
                        },
                    )
                }
            } else {
                items(items = VideoQualities.downloadChoices(capped), key = { it }) { bitrate ->
                    Text(
                        text =
                            VideoQualities.label(bitrate)
                                ?: stringResource(CoreR.string.download_quality_original),
                        modifier =
                            Modifier.fillMaxWidth()
                                .clickable {
                                    onSelect(bitrate.takeIf { it > 0 })
                                    requestNotificationPermission()
                                }
                                .padding(
                                    horizontal = MaterialTheme.spacings.default,
                                    vertical = MaterialTheme.spacings.medium,
                                ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (lazyListState.canScrollForward) {
            HorizontalDivider()
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.default))
    }
}

/**
 * #1294: one outcome. The title is the version's name (the original's label when the item has
 * [oneVersion]) or the cap; under it where it comes from, and at the end its size, an estimate
 * (`~`) for a conversion.
 */
@Composable
private fun DownloadOptionRow(option: DownloadOption, oneVersion: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val cap = option.maxBitrate?.let { VideoQualities.label(it) }
    val title =
        cap
            ?: option.source.name.takeIf { !oneVersion && it.isNotBlank() }
            ?: stringResource(CoreR.string.download_quality_original)
    val origin =
        when {
            // #1308: converted because of the setting, not a cap: the row says why.
            option.dolbyVisionConverted ->
                stringResource(CoreR.string.ce_download_option_dolby_vision) +
                    " · " +
                    stringResource(CoreR.string.ce_download_option_converted_single)
            !option.converted -> stringResource(CoreR.string.ce_download_option_file)
            oneVersion || option.source.name.isBlank() ->
                stringResource(CoreR.string.ce_download_option_converted_single)
            else -> stringResource(CoreR.string.ce_download_option_converted, option.source.name)
        }
    val size =
        option.sizeBytes
            .takeIf { it > 0 }
            ?.let { Formatter.formatShortFileSize(context, it) }
            ?.let { if (option.converted) "~$it" else it }
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(
                    horizontal = MaterialTheme.spacings.default,
                    vertical = MaterialTheme.spacings.small,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = origin,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (size != null) {
            Text(
                text = size,
                modifier = Modifier.padding(start = MaterialTheme.spacings.default),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview
@Composable
private fun DownloadQualityDialogPreview() {
    FindroidTheme { DownloadQualityDialog(capped = true, onSelect = {}, onDismiss = {}) }
}
