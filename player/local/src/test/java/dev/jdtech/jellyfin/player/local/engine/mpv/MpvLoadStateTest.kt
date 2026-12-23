package dev.jdtech.jellyfin.player.local.engine.mpv

import dev.jdtech.jellyfin.player.local.engine.mpv.MpvLoadState.End
import dev.jdtech.jellyfin.player.local.engine.mpv.MpvLoadState.Logged
import dev.jdtech.mpv.MPVLib.MpvEndFileReason
import dev.jdtech.mpv.MPVLib.MpvError
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * #446: a stream that failed to open left the mpv player black and BUFFERING without an error when
 * mpv delivered END_FILE before its error lines. Both orders were seen on the emulators with the
 * same refused connection (about one in five opens had END_FILE first).
 *
 * #576: one failed open was reported two to four times, because mpv goes on to the next playlist
 * entries before it is stopped.
 */
class MpvLoadStateTest {

    private val state = MpvLoadState().apply { startFile() }

    /** mpv is idle: it is on no playlist entry. */
    private val idle: () -> Int? = { -1 }

    private fun on(index: Int): () -> Int? = { index }

    @Test
    fun `END_FILE before the error line holds the failure for the line`() {
        assertEquals(End.HOLD, state.endFile(idle))

        assertEquals(
            Logged.COMPLETES_FAILURE,
            state.errorLogged("ffmpeg: tcp: Connection to tcp://demo.jellyfin.org:443 failed"),
        )
        assertEquals(
            "ffmpeg: tcp: Connection to tcp://demo.jellyfin.org:443 failed",
            state.failure.message,
        )
        // The lines after it are only logged, and the timer has nothing left to report.
        assertEquals(
            Logged.AFTER_FAILURE,
            state.errorLogged("stream: Failed to open https://demo.jellyfin.org/..."),
        )
        assertFalse(state.holdTimedOut())
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `a failure with only the open-failed line is held for the reason (#1314)`() {
        // The reason is FFmpeg's line, from another mpv instance on another thread: it came
        // after END_FILE on some starts, and the refused connection was then no network error.
        assertEquals(Logged.KEPT, state.errorLogged("stream: Failed to open http://10.0.2.2/..."))
        assertEquals(End.HOLD, state.endFile(idle))

        val reason = "ffmpeg: tcp: Connection to tcp://10.0.2.2:8096 failed: Connection refused"
        assertEquals(Logged.COMPLETES_FAILURE, state.errorLogged(reason))
        assertEquals(
            listOf("stream: Failed to open http://10.0.2.2/...", reason),
            state.failure.errors,
        )
        assertTrue(MpvErrorRecovery.isConnectionError(state.failure.errors.last()))
        assertFalse(state.holdTimedOut())
    }

    @Test
    fun `the open-failed line does not end the hold, the timer does (#1314)`() {
        assertEquals(End.HOLD, state.endFile(idle))

        // The second is the line of the entry mpv tried next, before it was stopped: the report
        // keeps the line of the file that failed.
        assertEquals(Logged.KEPT, state.errorLogged("stream: Failed to open episode 2"))
        assertEquals(Logged.KEPT, state.errorLogged("stream: Failed to open episode 3"))

        assertTrue(state.holdTimedOut())
        assertEquals("stream: Failed to open episode 2", state.failure.message)
        assertEquals(listOf("stream: Failed to open episode 2"), state.failure.errors)
        assertEquals(Logged.AFTER_FAILURE, state.errorLogged("ffmpeg: tcp: too late"))
    }

    @Test
    fun `the reason is kept however many lines came before it (#1314)`() {
        repeat(30) { state.errorLogged("ffmpeg: video: decoder noise $it") }
        state.startFile()
        repeat(30) { state.errorLogged("stream: Failed to open episode $it") }
        assertEquals(End.HOLD, state.endFile(idle))

        val reason = "ffmpeg: tcp: Connection to tcp://10.0.2.2:8096 failed: Connection refused"
        assertEquals(Logged.COMPLETES_FAILURE, state.errorLogged(reason))
        assertEquals(reason, state.failure.message)
        assertTrue(state.failure.errors.any(MpvErrorRecovery::isConnectionError))
    }

    @Test
    fun `a reason logged before END_FILE needs no hold (#1314)`() {
        state.errorLogged(
            "ffmpeg: tcp: Connection to tcp://10.0.2.2:8096 failed: Connection refused",
        )
        state.errorLogged("stream: Failed to open http://10.0.2.2/...")

        assertEquals(End.FAILED, state.endFile(idle))
    }

    @Test
    fun `a held failure without any error line is reported when the timer runs out`() {
        assertEquals(End.HOLD, state.endFile(idle))

        assertTrue(state.holdTimedOut())
        assertNull(state.failure.message)
        assertEquals(emptyList<String>(), state.failure.errors)
        // Once: a second timer, or a line that comes late after all, reports nothing.
        assertFalse(state.holdTimedOut())
        assertEquals(Logged.AFTER_FAILURE, state.errorLogged("stream: Failed to open ..."))
    }

    @Test
    fun `a new load during the hold drops the held failure`() {
        assertEquals(End.HOLD, state.endFile(idle))

        // Next, a new playlist, Play, or leaving the player (stop).
        state.newLoad(index = 1)

        assertFalse(state.holdTimedOut())
        // The old file's line belongs to nothing any more.
        assertEquals(Logged.KEPT, state.errorLogged("stream: Failed to open ..."))
        state.startFile()
        state.fileLoaded()
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `the error lines before END_FILE are the failure`() {
        assertEquals(
            Logged.KEPT,
            state.errorLogged("ffmpeg: tcp: Connection to tcp://10.0.2.2:8096 failed: refused"),
        )
        assertEquals(Logged.KEPT, state.errorLogged("stream: Failed to open http://10.0.2.2/..."))

        assertEquals(End.FAILED, state.endFile(idle))
        // The last line is the message; the earlier ones say why.
        assertEquals("stream: Failed to open http://10.0.2.2/...", state.failure.message)
        assertEquals(
            listOf(
                "ffmpeg: tcp: Connection to tcp://10.0.2.2:8096 failed: refused",
                "stream: Failed to open http://10.0.2.2/...",
            ),
            state.failure.errors,
        )
    }

    @Test
    fun `a file that loaded and then ended is no load failure`() {
        state.fileLoaded()
        state.errorLogged("ffmpeg: tcp: ffurl_read returned 0xffffff92")

        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `an END_FILE this player caused is no failure`() {
        // The #445 stop.
        state.expectEndFile()
        state.errorLogged("stream: Failed to open https://demo.jellyfin.org/...")

        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `the next file starts clean`() {
        state.fileLoaded()
        state.errorLogged("lavf: ...treating it as fatal error.")
        state.endFile(idle)
        state.startFile()

        // The line of the file before is gone: this one fails without a line of its own.
        assertEquals(End.HOLD, state.endFile(idle))
    }

    @Test
    fun `the entries mpv tries after a failed open are not reported (#576)`() {
        // Seen with the server gone and two more episodes queued: mpv had failed on all three
        // before the first END_FILE was handled, and each was reported.
        state.errorLogged("file: Cannot open file episode 2")
        assertEquals(End.FAILED, state.endFile(on(2)))

        state.startFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(on(3)))
        state.startFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
        // Their error lines came after, and do not replace the first failure's.
        assertEquals(
            Logged.AFTER_FAILURE,
            state.errorLogged("file: Cannot open file episode 3"),
        )
        assertEquals("file: Cannot open file episode 2", state.failure.message)
    }

    @Test
    fun `a following entry that does open does not undo the failure`() {
        state.errorLogged("lavf: avformat_open_input() failed")
        assertEquals(End.FAILED, state.endFile(on(1)))

        // mpv opened the next entry before the stop got there; the stop ends it.
        state.startFile()
        state.fileLoaded()
        state.expectEndFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
        assertEquals("lavf: avformat_open_input() failed", state.failure.message)
    }

    @Test
    fun `a failure held for its line is not reported again for the next entries`() {
        assertFalse(state.failed)
        assertEquals(End.HOLD, state.endFile(on(1)))
        // Failed from here on, not from the report: mpv moving to the next entry while the
        // report is held must not become the player's item (seen: Previous jumped back).
        assertTrue(state.failed)
        state.startFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))

        assertEquals(Logged.COMPLETES_FAILURE, state.errorLogged("ffmpeg: tcp: refused"))
        assertEquals(listOf("ffmpeg: tcp: refused"), state.failure.errors)
        assertTrue(state.failed)
        state.newLoad(index = 1)
        assertFalse(state.failed)
    }

    @Test
    fun `Play after a failure reports the next failure`() {
        state.errorLogged("file: Cannot open file episode 2")
        assertEquals(End.FAILED, state.endFile(idle))

        state.newLoad(index = 1)
        state.startFile()
        state.errorLogged("file: Cannot open file episode 2, again")

        assertEquals(End.FAILED, state.endFile(idle))
        assertEquals(
            listOf("file: Cannot open file episode 2, again"),
            state.failure.errors,
        )
    }

    @Test
    fun `ends that arrive after the retry while mpv is on the wanted entry are older files`() {
        // The retry after a failure can come before mpv's events for the entries it tried in
        // between: their START_FILE clears what the retry set, and their END_FILE is no failure
        // of the entry mpv is opening now.
        state.errorLogged("file: Cannot open file episode 2")
        assertEquals(End.FAILED, state.endFile(idle))

        state.newLoad(index = 1)
        state.startFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(on(1)))

        // The retry itself: it fails, and mpv has left the entry by the time its end is handled.
        state.startFile()
        assertEquals(End.HOLD, state.endFile(on(2)))
    }

    @Test
    fun `the first entry of a new playlist aborted for another entry is no failure`() {
        // prepare() loads the playlist, which makes mpv open entry 0, and then plays entry 1: the
        // START_FILE of entry 0 is handled after that and clears what prepare() set.
        state.newLoad(index = null)
        state.newLoad(index = 1)

        state.startFile()
        assertEquals(End.NOT_A_FAILURE, state.endFile(on(1)))

        state.startFile()
        state.fileLoaded()
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `without a wanted entry an end before FILE_LOADED is a failure wherever mpv is`() {
        state.newLoad(index = null)
        state.startFile()

        assertEquals(End.HOLD, state.endFile(on(0)))
    }

    @Test
    fun `an end mpv gives another reason than an error is no failure (#786)`() {
        // A URL that turns out to be a playlist ends with REDIRECT before FILE_LOADED.
        state.endFileReason(MpvEndFileReason.MPV_END_FILE_REASON_REDIRECT, 0)

        assertEquals(End.NOT_A_FAILURE, state.endFile { error("not needed") })
        assertFalse(state.failed)

        state.startFile()
        state.endFileReason(MpvEndFileReason.MPV_END_FILE_REASON_EOF, 0)
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `an end with an error is a failure that keeps mpv's error code (#786)`() {
        state.errorLogged("file: Cannot open file http://10.0.2.2/...")
        state.endFileReason(
            MpvEndFileReason.MPV_END_FILE_REASON_ERROR,
            MpvError.MPV_ERROR_LOADING_FAILED,
        )

        assertEquals(End.FAILED, state.endFile(idle))
        assertEquals(MpvError.MPV_ERROR_LOADING_FAILED, state.failure.mpvError)
        assertEquals(
            "file: Cannot open file http://10.0.2.2/...",
            state.failure.message,
        )

        // A new load starts without it.
        state.newLoad(index = 0)
        assertNull(state.failure.mpvError)
    }

    @Test
    fun `a held failure keeps mpv's error code for the report (#786)`() {
        state.endFileReason(
            MpvEndFileReason.MPV_END_FILE_REASON_ERROR,
            MpvError.MPV_ERROR_UNKNOWN_FORMAT,
        )

        assertEquals(End.HOLD, state.endFile(idle))
        assertTrue(state.holdTimedOut())
        assertNull(state.failure.message)
        assertEquals(MpvError.MPV_ERROR_UNKNOWN_FORMAT, state.failure.mpvError)
    }

    @Test
    fun `a reason belongs to the one END_FILE after it (#786)`() {
        state.endFileReason(MpvEndFileReason.MPV_END_FILE_REASON_REDIRECT, 0)
        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))

        // The next end comes without a reason: the rules decide alone again.
        state.startFile()
        assertEquals(End.HOLD, state.endFile(idle))
        assertNull(state.failure.mpvError)
    }

    @Test
    fun `an error reason does not turn the entries mpv tries after a failure into failures`() {
        // #576 still decides these: their ends carry an error too (#786).
        state.errorLogged("file: Cannot open file episode 2")
        state.endFileReason(
            MpvEndFileReason.MPV_END_FILE_REASON_ERROR,
            MpvError.MPV_ERROR_LOADING_FAILED,
        )
        assertEquals(End.FAILED, state.endFile(on(2)))

        state.startFile()
        state.endFileReason(
            MpvEndFileReason.MPV_END_FILE_REASON_ERROR,
            MpvError.MPV_ERROR_LOADING_FAILED,
        )
        assertEquals(End.NOT_A_FAILURE, state.endFile(on(3)))
    }

    @Test
    fun `an error reason after FILE_LOADED is still no load failure (#786)`() {
        state.fileLoaded()
        state.endFileReason(MpvEndFileReason.MPV_END_FILE_REASON_ERROR, MpvError.MPV_ERROR_GENERIC)

        assertEquals(End.NOT_A_FAILURE, state.endFile(idle))
    }

    @Test
    fun `mpv is not asked where it is when the end is no failure anyway`() {
        state.fileLoaded()

        assertEquals(End.NOT_A_FAILURE, state.endFile { error("not needed") })
    }
}
