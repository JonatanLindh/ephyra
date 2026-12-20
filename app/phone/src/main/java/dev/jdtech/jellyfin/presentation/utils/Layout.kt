package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize

/**
 * Window width class, the only thing layout decisions key on. See docs/tablet/4-design.md §1: never
 * device type, never `smallestScreenWidthDp`.
 *
 * Compact is below 600 dp (phones in portrait), Medium is 600–839 dp (tablets in portrait, phones
 * in landscape, split-screen halves), Expanded is 840 dp and up (tablets in landscape, desktop).
 */
enum class WidthClass {
    Compact,
    Medium,
    Expanded,
}

@Composable
fun currentWidthClass(): WidthClass {
    val sizeClass = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            WidthClass.Expanded
        sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            WidthClass.Medium
        else -> WidthClass.Compact
    }
}

/**
 * True below 480 dp of height: a phone in landscape. Such a window is Medium wide, but a tall hero
 * or a two-pane layout would eat the whole screen, so screens fall back to the Compact layout.
 */
@Composable
fun isCompactHeight(): Boolean =
    !currentWindowAdaptiveInfo()
        .windowSizeClass
        .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)

/**
 * Layout tokens per width class (docs/tablet/4-design.md §2). Values that don't depend on the class
 * are plain properties; the rest take the class so a caller can't forget it.
 */
object Layout {
    /** Any column of running text: about 75 characters of bodyMedium. */
    val textMaxWidth: Dp = 720.dp

    /** Setup and login forms. */
    val formMaxWidth: Dp = 480.dp

    /** Settings lists. */
    val settingsMaxWidth: Dp = 640.dp

    /** Outer margin of a screen's content, outside the navigation rail. */
    fun margin(width: WidthClass): Dp =
        when (width) {
            WidthClass.Compact -> 16.dp
            WidthClass.Medium -> 24.dp
            WidthClass.Expanded -> 24.dp
        }

    /** Space between grid cells and between cards in a row. */
    fun gutter(width: WidthClass): Dp =
        when (width) {
            WidthClass.Compact -> 12.dp
            WidthClass.Medium -> 16.dp
            WidthClass.Expanded -> 16.dp
        }

    /**
     * Width of a 16:9 card in a horizontal row. CE (#1240): [size] is the user's poster size;
     * Medium is the size the app always had.
     */
    fun cardHorizontal(width: WidthClass, size: PosterSize = PosterSize.MEDIUM): Dp =
        when (size) {
            PosterSize.SMALL ->
                when (width) {
                    WidthClass.Compact -> 200.dp
                    WidthClass.Medium -> 230.dp
                    WidthClass.Expanded -> 240.dp
                }
            PosterSize.MEDIUM ->
                when (width) {
                    WidthClass.Compact -> 260.dp
                    WidthClass.Medium -> 300.dp
                    WidthClass.Expanded -> 320.dp
                }
        }

    /** Width of a 2:3 poster card in a horizontal row, at poster [size] (#1240). */
    fun cardVertical(width: WidthClass, size: PosterSize = PosterSize.MEDIUM): Dp =
        when (size) {
            PosterSize.SMALL ->
                when (width) {
                    WidthClass.Compact -> 96.dp
                    WidthClass.Medium -> 120.dp
                    WidthClass.Expanded -> 128.dp
                }
            PosterSize.MEDIUM ->
                when (width) {
                    WidthClass.Compact -> 150.dp
                    WidthClass.Medium -> 170.dp
                    WidthClass.Expanded -> 180.dp
                }
        }

    /**
     * Minimum cell size of a poster grid; the grid keeps at least two columns. At Small (#1240) a
     * 360 dp phone fits three: 3 × 96 dp and two 16 dp gaps fill 320 of its 328 dp.
     */
    fun gridMinCell(width: WidthClass, size: PosterSize = PosterSize.MEDIUM): Dp =
        when (size) {
            PosterSize.SMALL ->
                when (width) {
                    WidthClass.Compact -> 96.dp
                    WidthClass.Medium -> 120.dp
                    WidthClass.Expanded -> 128.dp
                }
            PosterSize.MEDIUM ->
                when (width) {
                    WidthClass.Compact -> 160.dp
                    WidthClass.Medium -> 170.dp
                    WidthClass.Expanded -> 180.dp
                }
        }

    /** Width of the poster beside the text in a detail page hero; 0 means no poster (Compact). */
    fun posterInHeader(width: WidthClass): Dp =
        when (width) {
            WidthClass.Compact -> 0.dp
            WidthClass.Medium -> 160.dp
            WidthClass.Expanded -> 200.dp
        }

    /** Height of an item page's top bar below the status bar: 8 dp + 48 dp buttons + 8 dp. */
    val topBarHeight: Dp = 64.dp

    /**
     * Height of the backdrop hero on item pages at Medium and Expanded width (4-design.md §6): as
     * close to 16:9 as the window allows, never more than 45 % of its height, never below 320 dp,
     * so the poster, title and Play button below it fit on the first screen.
     */
    fun heroHeight(width: Dp, windowHeight: Dp): Dp =
        maxOf(320.dp, minOf(width * 9f / 16f, windowHeight * 0.45f))

    /**
     * CE (#622): width of the backdrop in a hero [width] wide and [heroHeight] high. A landscape
     * window crops a full-width backdrop to a strip; with [beside] (the "Backdrop beside the text"
     * setting), when a 16:9 picture of the hero's height covers less than [SideBackdropMaxShare] of
     * the width, the backdrop keeps 16:9 at the end side of the hero instead. Portrait windows and
     * panes keep the full width either way.
     */
    fun heroBackdropWidth(width: Dp, heroHeight: Dp, beside: Boolean): Dp {
        if (!beside) return width
        val picture = heroHeight * 16f / 9f
        return if (picture < width * SideBackdropMaxShare) picture else width
    }

    /** Above this share of the hero's width a 16:9 backdrop spans the full width instead. */
    const val SideBackdropMaxShare: Float = 0.8f
}

/**
 * True when an item page (Movie, Show, Episode) should use its wide hero layout: Medium or Expanded
 * width with room in height. A phone in landscape keeps the compact layout.
 */
@Composable
fun useWideItemLayout(): Boolean = currentWidthClass() != WidthClass.Compact && !isCompactHeight()

/**
 * True when the open search on My media stays docked in the top area (docs/tablet/4-design.md §3
 * and §5, #439): the rail stays, the field keeps the collapsed bar's place and is capped at
 * [Layout.textMaxWidth], and the results fill the content area beside the rail. Medium and Expanded
 * windows with room in height; a phone, in either orientation, keeps the full-screen search.
 */
@Composable
fun useDockedSearch(): Boolean = currentWidthClass() != WidthClass.Compact && !isCompactHeight()

/**
 * True when the Season page (and an episode opened on its own) should be the list-detail of
 * docs/tablet/4-design.md §7: Expanded width with room in height. Medium windows and phones in
 * landscape keep the single-column page.
 */
@Composable
fun useSeasonListDetail(): Boolean =
    currentWidthClass() == WidthClass.Expanded && !isCompactHeight()
