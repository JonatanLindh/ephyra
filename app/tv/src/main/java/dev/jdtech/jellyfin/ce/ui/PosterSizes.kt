package dev.jdtech.jellyfin.ce.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.ui.components.Direction

/**
 * CE (#1240): the card widths and grid columns of the TV app for each [PosterSize]. Medium is the
 * size the app always had.
 *
 * On a 1080p TV (960×540 dp, an 80 dp rail and a 48 dp safe area on each side) Small fits about 8
 * posters in a Home row, and Home's hero and row titles get smaller too ([TvHomeSizes]), so the
 * posters of the row below the focused one are in view as well. There is no Large: a row of Medium
 * posters already just fits under the 200 dp hero.
 */
object TvPosterSizes {
    /** The width of a card of [direction] at [size]. */
    fun cardWidth(direction: Direction, size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL ->
                when (direction) {
                    Direction.HORIZONTAL -> 160.dp
                    Direction.VERTICAL -> 90.dp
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

/**
 * CE (#1240): the hero and row title sizes of TV Home for each [PosterSize]. Medium is the Home the
 * app always had.
 *
 * At Small, the focused row and the posters of the row below it fit between the hero and the bottom
 * safe area of a 1080p TV (540 dp high, 27 dp safe area at the bottom). From the hero down, that
 * takes the hero, two row titles with their 8 dp gap, the focused row (a 1.5× poster, 8 dp, one
 * title line of about 22 dp), the 16 dp between rows and the next row's poster: [SMALL_HOME_FITS]
 * checks the sum. The hero drops its overview and shows the title on one line.
 */
object TvHomeSizes {
    /** The height of the hero at the top of Home; the rows start below it. */
    fun heroHeight(size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL -> 120.dp
            PosterSize.MEDIUM -> 200.dp
        }

    /** The space under the hero's text, above the first row. */
    fun heroBottomPadding(size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL -> 8.dp
            PosterSize.MEDIUM -> 16.dp
        }

    /** The height the hero's logo or title may take. */
    fun heroTitleMaxHeight(size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL -> 36.dp
            PosterSize.MEDIUM -> 80.dp
        }

    /** The lines the hero's title may take when there's no logo. */
    fun heroTitleMaxLines(size: PosterSize): Int =
        when (size) {
            PosterSize.SMALL -> 1
            PosterSize.MEDIUM -> 2
        }

    /** Whether the hero shows the overview of the focused item. */
    fun heroShowsOverview(size: PosterSize): Boolean = size == PosterSize.MEDIUM

    /** The height of a row's title. */
    fun rowTitleHeight(size: PosterSize): Dp =
        when (size) {
            PosterSize.SMALL -> 28.dp
            PosterSize.MEDIUM -> 36.dp
        }

    /**
     * The room from the hero down at Small, in dp: 540 high, less the 27 dp bottom safe area, the
     * gaps (8 dp under each row title, 16 dp between rows) and the title line under a poster (8 dp
     * and about 22 dp).
     */
    internal const val SMALL_HOME_FITS = 540 - 27 - 8 - 8 - 16 - 8 - 22
}
