package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import dev.jdtech.jellyfin.film.presentation.movie.MovieAction
import dev.jdtech.jellyfin.film.presentation.movie.MovieState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** Resume, Restart and the time left on the TV movie page (#412). */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp")
class MovieResumeTest {
    private val actions = mutableListOf<MovieAction>()

    // 12 minutes, 4 watched.
    private val partlyWatched =
        dummyMovie.copy(
            trailer = null,
            runtimeTicks = 12 * Ticks.PER_MINUTE,
            playbackPositionTicks = 4 * Ticks.PER_MINUTE,
            played = false,
        )

    private fun ComposeUiTest.setMovie(movie: Movie) {
        setContent {
            FindroidTheme {
                MovieScreenLayout(state = MovieState(movie = movie), onAction = { actions += it })
            }
        }
        waitForIdle()
    }

    /** Focuses the button or list item with [text] and presses OK on the D-pad. */
    private fun ComposeUiTest.select(text: String) {
        onNodeWithText(text).requestFocus()
        // The dialog has a focused element of its own, so press on this node.
        onNodeWithText(text).performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.assertAbsent(text: String) =
        assertEquals(0, onAllNodesWithText(text).fetchSemanticsNodes().size)

    @Test
    fun `a partly watched movie offers Resume and Restart and says how much is left`() =
        runComposeUiTest {
            setMovie(partlyWatched)

            onNodeWithText("Resume").assertIsFocused()
            onNodeWithText("Restart")
            onNodeWithText("8 mins left")
            assertAbsent("Play")
        }

    @Test
    fun `Resume plays from the position and Restart from the beginning`() = runComposeUiTest {
        setMovie(partlyWatched)

        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        onNodeWithText("Restart").assertIsFocused()
        press(Key.DirectionCenter)

        assertEquals<List<MovieAction>>(
            listOf(
                MovieAction.Play(startFromBeginning = false),
                MovieAction.Play(startFromBeginning = true),
            ),
            actions,
        )
    }

    @Test
    fun `a movie not started has Play only`() = runComposeUiTest {
        setMovie(partlyWatched.copy(playbackPositionTicks = 0))

        onNodeWithText("Play").assertIsFocused()
        assertAbsent("Resume")
        assertAbsent("Restart")
        assertAbsent("8 mins left")
    }

    @Test
    fun `a movie watched to the end has Play only`() = runComposeUiTest {
        setMovie(partlyWatched.copy(played = true))

        onNodeWithText("Play")
        assertAbsent("Resume")
        assertAbsent("Restart")
    }

    @Test
    fun `the version dialog remembers that Restart opened it`() = runComposeUiTest {
        val first = partlyWatched.sources.first()
        setMovie(
            partlyWatched.copy(
                sources =
                    listOf(
                        first.copy(id = "a".toMediaSourceId(), name = "720p"),
                        first.copy(id = "b".toMediaSourceId(), name = "4K"),
                    ),
            ),
        )

        select("Restart")
        select("4K")
        select("Resume")
        select("720p")

        assertEquals<List<MovieAction>>(
            listOf(
                MovieAction.Play(startFromBeginning = true, mediaSourceId = "b".toMediaSourceId()),
                MovieAction.Play(startFromBeginning = false, mediaSourceId = "a".toMediaSourceId()),
            ),
            actions,
        )
    }
}
