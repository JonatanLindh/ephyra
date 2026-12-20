package dev.jdtech.jellyfin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.ce.ui.TvPosterSizes
import dev.jdtech.jellyfin.ce.ui.focus.EphyraFocusScale
import dev.jdtech.jellyfin.ce.ui.focus.ephyraFocusedBorder
import dev.jdtech.jellyfin.ce.ui.focus.ephyraFocusedGlow
import dev.jdtech.jellyfin.core.R
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

@Composable
fun ItemCard(
    item: Item,
    direction: Direction,
    onClick: (Item) -> Unit,
    modifier: Modifier = Modifier,
    showSeriesName: Boolean = false,
    showYear: Boolean = false,
    // CE (#423): lines of the title on a vertical card. Home uses 1, so its rows fit above the
    // bottom safe area; the hero shows the focused card's full title.
    titleMaxLines: Int = 2,
    // CE (#608): see posterSources.
    preferThumb: Boolean = false,
    // CE (#1240): Small makes the card and its text smaller.
    size: PosterSize = PosterSize.MEDIUM,
) {
    val width = TvPosterSizes.cardWidth(direction, size)
    // CE (#618): holding OK on a hidden episode reveals it.
    val spoilers = LocalSpoilers.current
    val hidden = spoilers.hides(item)
    Column(modifier = modifier.width(width).focusGroup()) {
        Surface(
            onClick = { onClick(item) },
            onLongClick = if (hidden) ({ spoilers.reveal(item) }) else null,
            shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.small),
            border = ClickableSurfaceDefaults.border(focusedBorder = ephyraFocusedBorder()),
            glow = ClickableSurfaceDefaults.glow(focusedGlow = ephyraFocusedGlow()),
            scale = ClickableSurfaceDefaults.scale(focusedScale = EphyraFocusScale),
        ) {
            Box {
                ItemPoster(item = item, direction = direction, preferThumb = preferThumb)
                ProgressBadge(
                    item = item,
                    modifier =
                        Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
                )
                if (direction == Direction.HORIZONTAL) {
                    Column(
                        modifier =
                            Modifier.align(Alignment.BottomStart)
                                .padding(MaterialTheme.spacings.small),
                    ) {
                        val progress =
                            if (item.runtimeTicks > 0) {
                                (item.playbackPositionTicks.toFloat() / item.runtimeTicks.toFloat())
                                    .coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        Box(
                            modifier =
                                Modifier.height(4.dp)
                                    .width((width - 16.dp) * progress)
                                    .clip(MaterialTheme.shapes.extraSmall)
                                    .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
        val title =
            when (item) {
                is Episode -> item.seriesName
                is Season -> if (showSeriesName) item.seriesName else item.name
                else -> item.name
            }
        val subtitle =
            when (item) {
                is Episode ->
                    if (hidden) {
                        stringResource(
                            id = R.string.season_episode_number,
                            item.parentIndexNumber,
                            item.indexNumber,
                        )
                    } else {
                        stringResource(
                            id = R.string.episode_name_extended,
                            item.parentIndexNumber,
                            item.indexNumber,
                            item.name,
                        )
                    }
                is Season -> if (showSeriesName) item.name else null
                // CE (#135): the year below the title, a range for a show.
                is Movie -> if (showYear) item.productionYear?.toString() else null
                is Show -> if (showYear) showYears(item) else null
                else -> null
            }
        Text(
            text = title,
            style =
                if (size == PosterSize.SMALL) MaterialTheme.typography.titleSmall
                else MaterialTheme.typography.titleMedium,
            maxLines = if (direction == Direction.HORIZONTAL) 1 else titleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style =
                    if (size == PosterSize.SMALL) MaterialTheme.typography.bodySmall
                    else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** `2019`, `2019 – 2023`, or `2019 – present` while the show is still running. */
@Composable
private fun showYears(show: Show): String? {
    val start = show.productionYear ?: return null
    val end = show.endDate?.year
    return when {
        show.status == "Continuing" -> stringResource(R.string.year_range_continuing, start)
        end != null && end != start -> "$start – $end"
        else -> start.toString()
    }
}

@Preview
@Composable
private fun ItemCardPreviewMovie() {
    FindroidTheme { ItemCard(item = dummyMovie, direction = Direction.HORIZONTAL, onClick = {}) }
}

@Preview
@Composable
private fun ItemCardPreviewMovieVertical() {
    FindroidTheme { ItemCard(item = dummyMovie, direction = Direction.VERTICAL, onClick = {}) }
}

@Preview
@Composable
private fun ItemCardPreviewEpisode() {
    FindroidTheme { ItemCard(item = dummyEpisode, direction = Direction.HORIZONTAL, onClick = {}) }
}
