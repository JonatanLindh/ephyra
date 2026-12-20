package dev.jdtech.jellyfin.ce.ui

import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.ui.components.Direction
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** CE (#1240): Medium keeps the sizes the TV app always had; Small fits more. */
class TvPosterSizesTest {

    @Test
    fun `Medium keeps the card widths and columns from before the setting`() {
        assertEquals(260.dp, TvPosterSizes.cardWidth(Direction.HORIZONTAL, PosterSize.MEDIUM))
        assertEquals(150.dp, TvPosterSizes.cardWidth(Direction.VERTICAL, PosterSize.MEDIUM))
        assertEquals(5, TvPosterSizes.gridColumns(PosterSize.MEDIUM))
    }

    @Test
    fun `Small cards are narrower and its grids have more columns`() {
        for (direction in Direction.entries) {
            assertTrue(
                TvPosterSizes.cardWidth(direction, PosterSize.SMALL) <
                    TvPosterSizes.cardWidth(direction, PosterSize.MEDIUM),
                message = "$direction",
            )
        }
        assertTrue(
            TvPosterSizes.gridColumns(PosterSize.SMALL) >
                TvPosterSizes.gridColumns(PosterSize.MEDIUM),
        )
    }

    @Test
    fun `Medium keeps the Home hero and row titles from before the setting`() {
        assertEquals(200.dp, TvHomeSizes.heroHeight(PosterSize.MEDIUM))
        assertEquals(16.dp, TvHomeSizes.heroBottomPadding(PosterSize.MEDIUM))
        assertEquals(80.dp, TvHomeSizes.heroTitleMaxHeight(PosterSize.MEDIUM))
        assertEquals(2, TvHomeSizes.heroTitleMaxLines(PosterSize.MEDIUM))
        assertTrue(TvHomeSizes.heroShowsOverview(PosterSize.MEDIUM))
        assertEquals(36.dp, TvHomeSizes.rowTitleHeight(PosterSize.MEDIUM))
    }

    @Test
    fun `at Small the posters of the next row fit under the focused row on a 1080p TV`() {
        val size = PosterSize.SMALL
        val poster = TvPosterSizes.cardWidth(Direction.VERTICAL, size) * 1.5f
        val used = TvHomeSizes.heroHeight(size) + TvHomeSizes.rowTitleHeight(size) * 2 + poster * 2
        assertTrue(used <= TvHomeSizes.SMALL_HOME_FITS.dp, message = "$used")
        assertFalse(TvHomeSizes.heroShowsOverview(size))
    }
}
