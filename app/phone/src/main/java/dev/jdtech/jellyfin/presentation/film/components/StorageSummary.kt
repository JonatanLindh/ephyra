package dev.jdtech.jellyfin.presentation.film.components

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.Constants
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme

private class StorageSegment(val label: String, val bytes: Long, val color: Color)

/**
 * One section of the downloads in the storage bar: its [CollectionSection] id, which picks the
 * colour, its name and the bytes it takes.
 */
class StoragePart(val sectionId: Int, val label: String, val bytes: Long)

/**
 * Storage card for the top of the Downloads screen: one segmented bar (a segment per section of
 * downloads, everything else, free space) and a single line saying how much downloads take.
 */
@Composable
fun StorageSummary(
    parts: List<StoragePart>,
    usedBytes: Long,
    freeBytes: Long,
    totalBytes: Long,
    isExternal: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    // Running low: turn the free space red so it is noticed before a download fails.
    val lowOnSpace = totalBytes > 0 && freeBytes < totalBytes / 10
    val colors = MaterialTheme.colorScheme
    // CE (#1076): music videos and home videos share one Videos segment: six colours that differ
    // in lightness as well as hue are more than the token table has.
    val videos = parts.filter { it.sectionId in VIDEO_SECTIONS }
    val videosLabel = stringResource(CoreR.string.ce_videos_label)
    val segments =
        parts
            .filter { it.sectionId !in VIDEO_SECTIONS }
            .map { StorageSegment(it.label, it.bytes, storageColor(it.sectionId)) } +
            listOfNotNull(
                videos
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                        StorageSegment(
                            videosLabel,
                            it.sumOf { p -> p.bytes },
                            colors.inversePrimary,
                        )
                    },
            ) +
            StorageSegment(
                stringResource(CoreR.string.storage_legend_other),
                (totalBytes - freeBytes - parts.sumOf { it.bytes }).coerceAtLeast(0L),
                colors.onSurfaceVariant,
            )

    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            if (totalBytes > 0) {
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clearAndSetSemantics {},
                ) {
                    segments.forEach { segment ->
                        if (segment.bytes > 0) {
                            // Keep tiny segments visible as at least a sliver.
                            val fraction =
                                (segment.bytes.toFloat() / totalBytes).coerceIn(0.01f, 1f)
                            Box(
                                modifier =
                                    Modifier.fillMaxHeight()
                                        .weight(fraction)
                                        .background(segment.color),
                            )
                        }
                    }
                    val freeFraction = freeBytes.toFloat() / totalBytes
                    if (freeFraction > 0f) Spacer(Modifier.weight(freeFraction))
                }
                Spacer(Modifier.height(12.dp))
            }
            val summary =
                stringResource(
                    CoreR.string.downloads_storage_summary,
                    Formatter.formatShortFileSize(context, usedBytes),
                    Formatter.formatShortFileSize(context, freeBytes),
                )
            Text(
                text =
                    if (isExternal) "$summary · ${stringResource(CoreR.string.storage_sd_card)}"
                    else summary,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color =
                    if (lowOnSpace) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
            )
            if (totalBytes > 0) {
                Spacer(Modifier.height(8.dp))
                // CE (#1076): up to six entries, so they wrap on a narrow phone.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    segments
                        .filter { it.bytes > 0 }
                        .forEach { LegendEntry(label = it.label, color = it.color) }
                    LegendEntry(
                        label = stringResource(CoreR.string.storage_legend_free),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }
        }
    }
}

/** CE (#1076): the sections that share the Videos segment. */
private val VIDEO_SECTIONS =
    setOf(Constants.FAVORITE_TYPE_MUSIC_VIDEOS, Constants.FAVORITE_TYPE_HOME_VIDEOS)

/**
 * The colour of a section's segment (docs/identity/VISION.md): movies `primary`, TV `tertiary`. The
 * Videos segment (#1076) is `inversePrimary`.
 */
@Composable
private fun storageColor(sectionId: Int): Color =
    when (sectionId) {
        Constants.FAVORITE_TYPE_MOVIES -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }

@Composable
private fun LegendEntry(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.size(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun StorageSummaryPreview() {
    FindroidTheme {
        StorageSummary(
            parts =
                listOf(
                    StoragePart(Constants.FAVORITE_TYPE_MOVIES, "Movies", 4_000_000_000L),
                    StoragePart(Constants.FAVORITE_TYPE_SHOWS, "TV Shows", 9_000_000_000L),
                    StoragePart(Constants.FAVORITE_TYPE_MUSIC_VIDEOS, "Music Videos", 800_000_000L),
                    StoragePart(Constants.FAVORITE_TYPE_HOME_VIDEOS, "Home Videos", 400_000_000L),
                ),
            usedBytes = 13_200_000_000L,
            freeBytes = 38_000_000_000L,
            totalBytes = 128_000_000_000L,
            isExternal = false,
        )
    }
}
