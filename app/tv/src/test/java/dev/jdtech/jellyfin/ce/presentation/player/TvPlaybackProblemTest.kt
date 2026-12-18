package dev.jdtech.jellyfin.ce.presentation.player

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #463: when the connection dropped the TV player said "Can't play this video / Source error" with
 * only "Exit player", while the player was in fact waiting for the network. It now says the
 * connection was lost, and every problem with something to load again has "Try again".
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television")
class TvPlaybackProblemTest {
    @Test
    fun `no wait and no error is no problem`() = runComposeUiTest {
        assertNull(
            playbackProblem(waitingForNetwork = false, hasError = false, nothingLoaded = false),
        )
    }

    @Test
    fun `waiting for the network is not an error, whatever came before`() = runComposeUiTest {
        assertEquals(
            PlaybackProblem.WAITING_FOR_NETWORK,
            playbackProblem(waitingForNetwork = true, hasError = false, nothingLoaded = false),
        )
        assertEquals(
            PlaybackProblem.WAITING_FOR_NETWORK,
            playbackProblem(waitingForNetwork = true, hasError = true, nothingLoaded = false),
        )
    }

    @Test
    fun `an error on a loaded item can be tried again`() = runComposeUiTest {
        assertEquals(
            PlaybackProblem.ERROR,
            playbackProblem(waitingForNetwork = false, hasError = true, nothingLoaded = false),
        )
    }

    @Test
    fun `an error with nothing loaded starts over`() = runComposeUiTest {
        assertEquals(
            PlaybackProblem.START_FAILED,
            playbackProblem(waitingForNetwork = false, hasError = true, nothingLoaded = true),
        )
    }

    /** A [Player] that only knows its state and error, and records what it is asked to do. */
    private fun player(state: Int, error: PlaybackException?, calls: MutableList<String>): Player =
        fakeProxy(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.kotlinName) {
                "getPlaybackState" -> state
                "getPlayerError" -> error
                else -> {
                    calls += method.kotlinName
                    null
                }
            }
        }
            as Player

    private val error = PlaybackException("test", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    @Test
    fun `a player that stopped on an error loads again before it plays`() = runComposeUiTest {
        val calls = mutableListOf<String>()
        retryPlayback(player(Player.STATE_IDLE, error, calls))
        assertEquals(listOf("prepare", "play"), calls)
    }

    @Test
    fun `a paused player only plays`() = runComposeUiTest {
        val calls = mutableListOf<String>()
        retryPlayback(player(Player.STATE_READY, null, calls))
        assertEquals(listOf("play"), calls)
    }

    @Test
    fun `a player that is still starting is not prepared a second time`() = runComposeUiTest {
        val calls = mutableListOf<String>()
        retryPlayback(player(Player.STATE_IDLE, null, calls))
        assertEquals(listOf("play"), calls)
    }

    private fun ComposeUiTest.show(
        problem: PlaybackProblem,
        onRetry: () -> Unit = {},
        onExit: () -> Unit = {},
    ) {
        setContent {
            FindroidTheme {
                TvPlaybackProblemDialog(
                    problem = problem,
                    retrying = false,
                    onRetry = onRetry,
                    onExit = onExit,
                )
            }
        }
        waitForIdle()
    }

    @Test
    fun `a lost connection says so, with focus on Try again`() = runComposeUiTest {
        var retries = 0
        show(PlaybackProblem.WAITING_FOR_NETWORK, onRetry = { retries++ })

        onNodeWithText("Connection lost. Playback continues when the network is back.")
            .assertExists()
        onNodeWithText("Can't play this video").assertDoesNotExist()
        onNodeWithText("Exit player").assertExists()
        onNodeWithText("Try again").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionCenter)
        }
        waitForIdle()
        assertEquals(1, retries)
    }

    @Test
    fun `an error has Try again with focus, and Exit player next to it`() = runComposeUiTest {
        var retries = 0
        var exits = 0
        show(PlaybackProblem.ERROR, onRetry = { retries++ }, onExit = { exits++ })

        onNodeWithText("Can't play this video").assertExists()
        onNodeWithText("Try again").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionRight)
        }
        waitForIdle()
        onNodeWithText("Exit player").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionCenter)
        }
        waitForIdle()
        assertEquals(0, retries)
        assertEquals(1, exits)
    }

    @Test
    fun `a failed start has Try again too`() = runComposeUiTest {
        show(PlaybackProblem.START_FAILED)

        onNodeWithText("Can't play this video").assertExists()
        onNodeWithText("Try again").assertIsFocused()
    }
}
