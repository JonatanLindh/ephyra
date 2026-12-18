package dev.jdtech.jellyfin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeName
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerImage
import dev.jdtech.jellyfin.domain.catalog.model.BoxSet
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Folder
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.presentation.theme.spacings

enum class Direction {
    HORIZONTAL,
    VERTICAL,
}

@Composable
fun ItemPoster(
    item: Item,
    direction: Direction,
    modifier: Modifier = Modifier,
    // CE (#608): see posterSources.
    preferThumb: Boolean = false,
) {
    // CE (#618): a hidden episode's still is blurred where it comes first, and left out where it
    // is only the last resort behind the show's art.
    val hidden = LocalSpoilers.current.hides(item)
    val sources =
        remember(item.images, direction, preferThumb, hidden) {
            posterSources(item, direction, preferThumb, hideStill = hidden)
        }

    // CE (#135): without artwork, or when none of it loads, the card shows the title and an icon
    // instead of an empty rectangle. A failed load moves on to the next source (#416).
    var index by remember(sources) { mutableIntStateOf(0) }
    val imageUri = sources.getOrNull(index)

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(if (direction == Direction.HORIZONTAL) 1.77f else 0.66f)
                .background(MaterialTheme.colorScheme.surface),
    ) {
        if (imageUri == null) {
            PosterPlaceholder(
                item = item,
                // A vertical episode poster is the show's, a horizontal one the episode's own,
                // unless the card prefers the show's thumb.
                title =
                    if (item is Episode && (direction == Direction.VERTICAL || preferThumb))
                        item.seriesName
                    else spoilerFreeName(item, hidden),
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = imageUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { index++ },
                modifier =
                    Modifier.fillMaxSize()
                        .spoilerImage(
                            hidden = hidden && imageUri == item.images.primary,
                            fallback = MaterialTheme.colorScheme.surfaceVariant,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
            )
        }
    }
}

/**
 * The artwork a card tries, in order: a horizontal movie its backdrop, a vertical episode its
 * show's poster, a vertical season its own poster and then its show's (#416), anything else its own
 * poster.
 *
 * With [preferThumb] (#608) a horizontal card starts with the thumb, the wide art with the title on
 * it, of the movie or of the episode's series, then the backdrop. An episode's own image, a frame
 * from the episode, comes last. The Continue Watching and Next Up rows ask for it.
 */
internal fun posterSources(
    item: Item,
    direction: Direction,
    preferThumb: Boolean = false,
    hideStill: Boolean = false,
): List<String> =
    when (direction) {
        Direction.HORIZONTAL ->
            when (item) {
                is Movie ->
                    if (preferThumb) listOf(item.images.thumb, item.images.backdrop)
                    else listOf(item.images.backdrop)
                is Episode ->
                    if (preferThumb && hideStill) {
                        listOf(item.images.showThumb, item.images.showBackdrop)
                    } else if (preferThumb) {
                        listOf(item.images.showThumb, item.images.showBackdrop, item.images.primary)
                    } else {
                        listOf(item.images.primary)
                    }
                else -> listOf(item.images.primary)
            }
        Direction.VERTICAL ->
            when (item) {
                is Episode -> listOf(item.images.showPrimary)
                is Season -> listOf(item.images.primary, item.images.showPrimary)
                else -> listOf(item.images.primary)
            }
    }.filterNotNull()

@Composable
private fun PosterPlaceholder(item: Item, title: String, modifier: Modifier = Modifier) {
    val icon =
        when (item) {
            is Show,
            is Season,
            is Episode -> CoreR.drawable.ic_tv
            is Folder,
            is BoxSet -> CoreR.drawable.ic_library
            else -> CoreR.drawable.ic_film
        }
    Column(
        modifier = modifier.padding(MaterialTheme.spacings.small),
        verticalArrangement =
            Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
