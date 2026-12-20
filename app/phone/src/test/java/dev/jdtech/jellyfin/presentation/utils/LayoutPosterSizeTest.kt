package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** CE (#1240): the card and grid sizes for each poster size. */
class LayoutPosterSizeTest {

    @Test
    fun `Medium keeps the sizes from before the setting`() {
        val before =
            mapOf(
                WidthClass.Compact to Triple(260.dp, 150.dp, 160.dp),
                WidthClass.Medium to Triple(300.dp, 170.dp, 170.dp),
                WidthClass.Expanded to Triple(320.dp, 180.dp, 180.dp),
            )
        for ((width, sizes) in before) {
            val (horizontal, vertical, minCell) = sizes
            assertEquals(horizontal, Layout.cardHorizontal(width, PosterSize.MEDIUM), "$width")
            assertEquals(vertical, Layout.cardVertical(width, PosterSize.MEDIUM), "$width")
            assertEquals(minCell, Layout.gridMinCell(width, PosterSize.MEDIUM), "$width")
            // The default is Medium.
            assertEquals(horizontal, Layout.cardHorizontal(width), "$width")
            assertEquals(vertical, Layout.cardVertical(width), "$width")
            assertEquals(minCell, Layout.gridMinCell(width), "$width")
        }
    }

    @Test
    fun `Small is smaller at every width`() {
        for (width in WidthClass.entries) {
            assertTrue(
                Layout.cardHorizontal(width, PosterSize.SMALL) <
                    Layout.cardHorizontal(width, PosterSize.MEDIUM),
                "$width",
            )
            assertTrue(
                Layout.cardVertical(width, PosterSize.SMALL) <
                    Layout.cardVertical(width, PosterSize.MEDIUM),
                "$width",
            )
            assertTrue(
                Layout.gridMinCell(width, PosterSize.SMALL) <
                    Layout.gridMinCell(width, PosterSize.MEDIUM),
                "$width",
            )
        }
    }

    @Test
    fun `a 360 dp phone fits three columns at Small and two at Medium`() {
        // The grids pad 16 dp on each side and leave 16 dp between cells.
        val available = 360.dp - 16.dp * 2
        val spacing = 16.dp
        assertEquals(
            3,
            columns(available, spacing, Layout.gridMinCell(WidthClass.Compact, PosterSize.SMALL)),
        )
        assertEquals(
            2,
            columns(available, spacing, Layout.gridMinCell(WidthClass.Compact, PosterSize.MEDIUM)),
        )
    }

    /** The column count of GridCellsAdaptiveWithMinColumns, in dp. */
    private fun columns(available: Dp, spacing: Dp, minSize: Dp): Int =
        maxOf(((available + spacing) / (minSize + spacing)).toInt(), 2)
}
