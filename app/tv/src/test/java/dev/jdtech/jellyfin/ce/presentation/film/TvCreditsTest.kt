package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.junit.jupiter.RobolectricExtension

/** The credits under the buttons of the TV movie and show pages (#413). */
@ExtendWith(RobolectricExtension::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp")
class TvCreditsTest {
    private val longWriters =
        "Charles Lederer, Ben Hecht, Howard Hawks, Clive Cussler, Thomas Dean Donnelly, " +
            "Joshua Oppenheimer, John C. Richards, James V. Hart"

    private fun ComposeUiTest.setCredits(columns: List<Pair<String, String>>) {
        setContent {
            FindroidTheme {
                // The page's width less its 48 dp margins.
                Box(modifier = Modifier.width(864.dp)) { TvCredits(columns) }
            }
        }
    }

    @Test
    fun `a long writers list leaves the studios column its full width`() = runComposeUiTest {
        setCredits(
            listOf(
                "Genres" to "Comedy, Romance, Crime",
                "Director" to "Howard Hawks",
                "Writers" to longWriters,
                "Studios" to "Columbia Pictures",
            ),
        )

        val studios = onNodeWithText("Columbia Pictures").assertIsDisplayed()
        val label = onNodeWithText("Studios").assertIsDisplayed()
        // One line, as wide as the text needs: not squeezed to a few letters per line.
        val bounds = studios.getBoundsInRoot()
        assertTrue(bounds.width > 100.dp, message = "studios is ${bounds.width} wide")
        assertTrue(bounds.right <= 864.dp)
        assertTrue(bounds.height < label.getBoundsInRoot().height * 1.5f)
        onNodeWithText(longWriters).assertIsDisplayed()
    }

    @Test
    fun `columns that fit stay on one line`() = runComposeUiTest {
        setCredits(
            listOf(
                "Genres" to "Action, Science Fiction",
                "Director" to "Lana Wachowski",
                "Writers" to "Lana Wachowski, Lilly Wachowski",
            ),
        )

        val genres = onNodeWithText("Action, Science Fiction").getBoundsInRoot()
        val writers = onNodeWithText("Lana Wachowski, Lilly Wachowski").getBoundsInRoot()
        assertEquals(genres.top, writers.top)
    }

    @Test
    fun `an empty value leaves out its column`() = runComposeUiTest {
        setCredits(listOf("Genres" to "", "Director" to "", "Studios" to "UFA"))

        assertEquals(0, onAllNodesWithText("Genres").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Director").fetchSemanticsNodes().size)
        onNodeWithText("UFA").assertIsDisplayed()
    }
}
