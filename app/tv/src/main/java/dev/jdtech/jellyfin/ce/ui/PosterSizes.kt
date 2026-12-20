package dev.jdtech.jellyfin.ce.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.ui.components.Direction

/**
 * CE (#1240): the card widths and grid columns of the TV app for each [PosterSize]. Medium is the
 * size the app always had.
 *
 * On a 1080p TV (960×540 dp, an 80 dp rail and a 48 dp safe area on each side) Small fits about 7
 * to 8 posters in a Home row, and below the focused row it shows the next row's title and the top
 * of its posters. There is no Large: a row of Medium posters already just fits under the 200 dp
 * hero.
 */
object TvPosterSizes {
    /** The width of a card of [direction] at [size]. */
    fun cardWidth(direction: Direction, size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL ->
                when (direction) {
                    Direction.HORIZONTAL -> 180.dp
                    Direction.VERTICAL -> 100.dp
                }
            PosterSize.MEDIUM ->
                when (direction) {
                    Direction.HORIZONTAL -> 260.dp
                    Direction.VERTICAL -> 150.dp
                }
        }

    /** The number of columns of a library or collection grid at [size]. */
    fun gridColumns(size: PosterSize): Int =
        when (size) {
            PosterSize.SMALL -> 7
            PosterSize.MEDIUM -> 5
        }
}
