package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeName
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeOverview
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import kotlin.math.roundToInt

/** One episode of a season, in the row style of the Downloads screen. */
@Composable
fun EpisodeCard(
    episode: Episode,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    downloadProgress: DownloadProgress? = null,
    onPlayClick: (() -> Unit)? = null,
    onDownloadClick: (() -> Unit)? = null,
    onDownloadCancelClick: (() -> Unit)? = null,
    onDownloadRetryClick: (() -> Unit)? = null,
    onDownloadRemoveClick: (() -> Unit)? = null,
) {
    val meta = buildList {
        add(stringResource(CoreR.string.episode_number_short, episode.indexNumber))
        if (episode.runtimeTicks > 0) {
            add(
                stringResource(
                    CoreR.string.runtime_minutes,
                    Ticks.toMinutes(episode.runtimeTicks).toInt(),
                ),
            )
        }
    }
        .joinToString(" · ")

    // CE (#618): a hidden episode is "Episode 5" without its overview, until held.
    val spoilers = LocalSpoilers.current
    val hidden = spoilers.hides(episode)
    DownloadRow(
        item = episode,
        title = spoilerFreeName(episode, hidden),
        // The download control leaves little width; a smaller title keeps long words whole.
        titleStyle = MaterialTheme.typography.titleSmall,
        meta = meta,
        shape = shape,
        showPlaybackProgress = true,
        showPlayedBadge = true,
        onPlayClick = onPlayClick,
        onClick = onClick,
        onLongClick = if (hidden) ({ spoilers.reveal(episode) }) else null,
        onLongClickLabel = if (hidden) stringResource(CoreR.string.ce_spoiler_reveal) else null,
        footer = spoilerFreeOverview(episode.overview, hidden).takeIf { it.isNotBlank() },
        trailing = {
            EpisodeDownloadControl(
                downloadProgress = downloadProgress,
                onDownloadClick = onDownloadClick,
                onCancelClick = onDownloadCancelClick,
                onRetryClick = onDownloadRetryClick,
                onRemoveClick = onDownloadRemoveClick,
            )
        },
        modifier = modifier,
    )
}

/**
 * The Download action of an episode row, or null for no Download button: when the server does not
 * allow the episode to be downloaded (#373), or while a removal of it waits on its Undo snackbar (a
 * download started then would be stopped by it). Cancel, Retry and Remove don't depend on it.
 */
fun episodeRowDownloadClick(
    episode: Episode,
    removalPending: Boolean,
    onDownloadClick: () -> Unit,
): (() -> Unit)? = if (!episode.canDownload || removalPending) null else onDownloadClick

/** The download control at the end of an episode row, also used by the Season list-detail. */
@Composable
fun EpisodeDownloadControl(
    downloadProgress: DownloadProgress?,
    onDownloadClick: (() -> Unit)?,
    onCancelClick: (() -> Unit)?,
    onRetryClick: (() -> Unit)?,
    onRemoveClick: (() -> Unit)?,
) {
    val status = downloadProgress?.stage
    if (status == null) {
        if (onDownloadClick != null) {
            IconButton(onClick = onDownloadClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_download),
                    contentDescription = stringResource(CoreR.string.download_button_description),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            // Keeps the text from reflowing while a removal waits on its Undo snackbar.
            Spacer(Modifier.size(48.dp))
        }
        return
    }

    val animatedProgress by
        animateFloatAsState(
            targetValue = downloadProgress?.progress ?: 0f,
            animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        )
    val controlState =
        when (status) {
            // A season's list shows a download waiting for the network as queued.
            DownloadStageView.QUEUED,
            DownloadStageView.WAITING_FOR_NETWORK -> DownloadControlState.WAITING
            DownloadStageView.RUNNING -> DownloadControlState.DOWNLOADING
            DownloadStageView.PAUSED -> DownloadControlState.PAUSED
            DownloadStageView.FAILED -> DownloadControlState.FAILED
            DownloadStageView.FINISHED -> DownloadControlState.COMPLETED
        }
    DownloadProgressButton(
        state = controlState,
        progress = { animatedProgress },
        contentDescription =
            when (controlState) {
                DownloadControlState.FAILED -> stringResource(CoreR.string.retry_download)
                DownloadControlState.COMPLETED -> stringResource(CoreR.string.remove_download)
                else -> stringResource(CoreR.string.cancel_download)
            },
        stateDescription =
            // The target, not the animated value: reading that here recomposes every frame.
            if (controlState == DownloadControlState.DOWNLOADING) {
                "${((downloadProgress?.progress ?: 0f) * 100).roundToInt()}%"
            } else null,
        onClick =
            when (controlState) {
                DownloadControlState.FAILED -> onRetryClick
                DownloadControlState.COMPLETED -> onRemoveClick
                else -> onCancelClick
            },
    )
}

@Preview(showBackground = true)
@Composable
private fun EpisodeCardPreview() {
    FindroidTheme {
        EpisodeCard(
            episode = dummyEpisode,
            shape = groupedItemShape(0, 1),
            onClick = {},
            onDownloadClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EpisodeCardDownloadingPreview() {
    FindroidTheme {
        EpisodeCard(
            episode = dummyEpisode,
            shape = groupedItemShape(0, 1),
            onClick = {},
            downloadProgress = DownloadProgress(stage = DownloadStageView.RUNNING, progress = 0.4f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EpisodeCardDownloadedPreview() {
    FindroidTheme {
        EpisodeCard(
            episode = dummyEpisode,
            shape = groupedItemShape(0, 1),
            onClick = {},
            downloadProgress = DownloadProgress(stage = DownloadStageView.FINISHED, progress = 1f),
            onDownloadRemoveClick = {},
        )
    }
}
