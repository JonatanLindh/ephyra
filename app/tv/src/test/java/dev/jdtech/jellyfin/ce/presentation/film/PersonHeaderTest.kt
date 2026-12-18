package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.jdtech.jellyfin.ce.ui.TvSafeArea
import dev.jdtech.jellyfin.ce.ui.components.TV_TEXT_DIALOG_TAG
import dev.jdtech.jellyfin.ce.ui.components.TV_TEXT_DIALOG_TEXT_TAG
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummyPersonDetail
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.person.PersonState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.shadows.ShadowDialog

/**
 * The TV person page on a 1080p TV (540 dp): the whole first row fits under the header, and a cut
 * biography opens in full (#508).
 */
@ExtendWith(RobolectricExtension::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television")
class PersonHeaderTest {
    private val movies: List<Movie> =
        (0 until 6).map {
            dummyMovie.copy(id = UUID(0, it.toLong()).toString().toItemId(), name = "Movie $it")
        }

    private val longBiography = "A biography that goes on for many lines. ".repeat(60)

    private fun ComposeUiTest.setPerson(biography: String = longBiography, fontScale: Float = 1f) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                FindroidTheme {
                    PersonScreenLayout(
                        state =
                            PersonState(
                                person = dummyPersonDetail.copy(overview = biography),
                                starredInMovies = movies,
                                isLoading = false,
                            ),
                        onRetryClick = {},
                        onItemClick = {},
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun card(index: Int): SemanticsMatcher =
        hasAnyAncestor(hasTestTag(personMediaCardTag(movies[index].id))) and isFocusable()

    private val biography = hasTestTag(PERSON_BIOGRAPHY_TAG)

    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.assertFirstRowFits() {
        onNode(card(0)).assertIsFocused()
        // The card's node holds its poster, title and year.
        val bottom = onNodeWithTag(personMediaCardTag(movies[0].id)).getUnclippedBoundsInRoot()
        assertTrue(
            bottom.bottom <= 540.dp - TvSafeArea.vertical,
            message = "first row ends at ${bottom.bottom}, below the safe area",
        )
        val name = onNodeWithTag(PERSON_BIOGRAPHY_TAG).getUnclippedBoundsInRoot()
        assertTrue(name.top >= 0.dp, message = "header scrolled off: $name")
    }

    @Test
    fun `the first row fits under the header`() = runComposeUiTest {
        setPerson()
        assertFirstRowFits()
    }

    @Test
    fun `the first row fits under the header at font scale 1_3`() = runComposeUiTest {
        setPerson(fontScale = 1.3f)
        assertFirstRowFits()
    }

    @Test
    fun `focus starts on the first card`() = runComposeUiTest {
        setPerson()
        onNode(card(0)).assertIsFocused()
    }

    @Test
    fun `a cut biography takes focus and opens in full, and Back returns to it`() =
        runComposeUiTest {
            setPerson()

            press(Key.DirectionUp)
            onNode(biography).assertIsFocused()

            press(Key.DirectionCenter)
            onNodeWithTag(TV_TEXT_DIALOG_TEXT_TAG).assertIsFocused()
            val scrollBefore = scrollPosition()
            pressInDialog(Key.DirectionDown)
            assertTrue(scrollPosition() > scrollBefore, message = "Down didn't scroll the text")
            pressInDialog(Key.DirectionUp)
            assertEquals(scrollBefore, scrollPosition(), absoluteTolerance = 0.5f)

            // Back on the remote, as the dialog's window gets it.
            runOnUiThread { ShadowDialog.getLatestDialog().onBackPressed() }
            waitForIdle()

            onNodeWithTag(TV_TEXT_DIALOG_TEXT_TAG).assertDoesNotExist()
            onNode(biography).assertIsFocused()
        }

    /**
     * The dialog is centred, so a height within the screen less the safe area above and below keeps
     * all of it inside the safe area.
     */
    private fun ComposeUiTest.assertDialogFitsSafeArea(fontScale: Float) {
        setPerson(biography = longBiography.repeat(3), fontScale = fontScale)
        press(Key.DirectionUp)
        press(Key.DirectionCenter)

        val dialog = onNodeWithTag(TV_TEXT_DIALOG_TAG).getUnclippedBoundsInRoot()
        assertTrue(
            dialog.height <= 540.dp - TvSafeArea.vertical * 2,
            message = "dialog is ${dialog.height} tall at font scale $fontScale",
        )
        // The text still scrolls to the end inside it.
        onNodeWithTag(TV_TEXT_DIALOG_TEXT_TAG).assertIsFocused()
        val scrollBefore = scrollPosition()
        pressInDialog(Key.DirectionDown)
        assertTrue(scrollPosition() > scrollBefore, message = "Down didn't scroll the text")
    }

    @Test
    fun `the dialog fits inside the safe area`() = runComposeUiTest {
        assertDialogFitsSafeArea(fontScale = 1f)
    }

    @Test
    fun `the dialog fits inside the safe area at font scale 1_3`() = runComposeUiTest {
        assertDialogFitsSafeArea(fontScale = 1.3f)
    }

    @Test
    fun `a biography that fits doesn't take focus`() = runComposeUiTest {
        setPerson(biography = "Short.")

        onNode(biography and isFocusable()).assertDoesNotExist()
        press(Key.DirectionUp)
        onNode(card(0)).assertIsFocused()
    }

    // The page keeps its own focused node under the dialog, so press on the dialog's text.
    private fun ComposeUiTest.pressInDialog(key: Key) {
        onNodeWithTag(TV_TEXT_DIALOG_TEXT_TAG).performKeyInput { pressKey(key) }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    private fun ComposeUiTest.scrollPosition(): Float =
        onNodeWithTag(TV_TEXT_DIALOG_TEXT_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
}
