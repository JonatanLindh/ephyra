package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.revealOnLongClick
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.isDownloaded
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.Layout
import dev.jdtech.jellyfin.presentation.utils.currentWidthClass
import dev.jdtech.jellyfin.presentation.utils.keyboardFocusRing
import dev.jdtech.jellyfin.utils.copyOnLongClick

@Composable
fun ItemCard(
    item: Item,
    direction: Direction,
    onClick: (Item) -> Unit,
    modifier: Modifier = Modifier,
    showSeriesName: Boolean = false,
    // CE (#608): see ItemPoster.
    preferThumb: Boolean = false,
    // CE (#1240): Small makes the card and its text smaller.
    size: PosterSize = PosterSize.MEDIUM,
) {
    val widthClass = currentWidthClass()
    val width =
        when (direction) {
            Direction.HORIZONTAL -> Layout.cardHorizontal(widthClass, size)
            Direction.VERTICAL -> Layout.cardVertical(widthClass, size)
        }
    // CE (#618): a hidden episode's press and hold reveals it, instead of copying its name.
    val spoilers = LocalSpoilers.current
    val hidden = spoilers.hides(item)
    Column(
        modifier =
            modifier
                .width(width)
                .keyboardFocusRing(MaterialTheme.shapes.small)
                .clip(MaterialTheme.shapes.small)
                .then(
                    if (hidden) {
                        Modifier.revealOnLongClick(item, onClick = { onClick(item) })
                    } else {
                        Modifier.copyOnLongClick(item.name, onClick = { onClick(item) })
                    },
                ),
    ) {
        Surface(shape = MaterialTheme.shapes.small) {
            Box {
                ItemPoster(item = item, direction = direction, preferThumb = preferThumb)
                Row(
                    modifier =
                        Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                ) {
                    if (item.isDownloaded()) DownloadedBadge()
                    if (item.played) PlayedBadge()
                    item.unplayedItemCount?.takeIf { it > 0 }?.let { ItemCountBadge(it) }
                }
                if (direction == Direction.HORIZONTAL) {
                    ProgressBar(
                        item = item,
                        width = width,
                        modifier =
                            Modifier.align(Alignment.BottomStart)
                                .padding(MaterialTheme.spacings.small),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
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
                else -> null
            }
        Text(
            text = title,
            style =
                if (size == PosterSize.SMALL) MaterialTheme.typography.bodySmall
                else MaterialTheme.typography.bodyMedium,
            maxLines = if (subtitle == null) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style =
                    if (size == PosterSize.SMALL) MaterialTheme.typography.labelSmall
                    else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Preview(showBackground = true)
@Composable
private fun ItemCardPreviewMovie() {
    FindroidTheme { ItemCard(item = dummyMovie, direction = Direction.HORIZONTAL, onClick = {}) }
}

@Preview(showBackground = true)
@Composable
private fun ItemCardPreviewMovieVertical() {
    FindroidTheme { ItemCard(item = dummyMovie, direction = Direction.VERTICAL, onClick = {}) }
}

@Preview(showBackground = true)
@Composable
private fun ItemCardPreviewEpisode() {
    FindroidTheme { ItemCard(item = dummyEpisode, direction = Direction.HORIZONTAL, onClick = {}) }
}

@Preview(showBackground = true)
@Composable
private fun ItemCardPreviewEpisodeVertical() {
    FindroidTheme { ItemCard(item = dummyEpisode, direction = Direction.VERTICAL, onClick = {}) }
}
