package dev.jdtech.jellyfin.ce.presentation.settings

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_STOP
import android.view.KeyEvent.KEYCODE_PROG_GREEN
import android.view.KeyEvent.KEYCODE_PROG_RED
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import dev.jdtech.jellyfin.ce.presentation.settings.RemoteButtonCapture.Outcome
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** CE (#1216): picking a remote button by pressing it. */
class RemoteButtonCaptureTest {
    private val nextAudio = 1
    private val capture = RemoteButtonCapture { if (it == KEYCODE_PROG_RED) nextAudio else null }

    @Test
    fun `a free button is assigned at once`() {
        assertEquals(Outcome.Assign(KEYCODE_PROG_GREEN), capture.onKeyDown(KEYCODE_PROG_GREEN))
    }

    @Test
    fun `the dialog keeps the keys it moves and closes with`() {
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_CENTER, KEYCODE_BACK).forEach {
            assertEquals(Outcome.PassThrough, capture.onKeyDown(it), "key $it")
        }
    }

    @Test
    fun `a media key is refused`() {
        assertEquals(Outcome.Reserved, capture.onKeyDown(KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(Outcome.Reserved, capture.onKeyDown(KEYCODE_MEDIA_STOP))
    }

    @Test
    fun `a button another action has is moved on the second press`() {
        assertEquals(
            Outcome.AlreadyTaken(KEYCODE_PROG_RED, nextAudio),
            capture.onKeyDown(KEYCODE_PROG_RED),
        )
        assertEquals(Outcome.Assign(KEYCODE_PROG_RED), capture.onKeyDown(KEYCODE_PROG_RED))
    }

    @Test
    fun `holding a button another action has does not move it`() {
        capture.onKeyDown(KEYCODE_PROG_RED)
        repeat(3) { assertEquals(Outcome.Held, capture.onKeyDown(KEYCODE_PROG_RED, it + 1)) }
        assertEquals(Outcome.Assign(KEYCODE_PROG_RED), capture.onKeyDown(KEYCODE_PROG_RED))
    }

    @Test
    fun `volume keys are refused`() {
        assertEquals(Outcome.Reserved, capture.onKeyDown(KEYCODE_VOLUME_UP))
    }

    @Test
    fun `another button in between asks again`() {
        capture.onKeyDown(KEYCODE_PROG_RED)
        assertEquals(Outcome.Assign(KEYCODE_CHANNEL_UP), capture.onKeyDown(KEYCODE_CHANNEL_UP))
    }

    @Test
    fun `key names read as words, digits and unknown keys get none`() {
        assertEquals("Info", keyNameLabel("KEYCODE_INFO"))
        assertEquals("Tv input", keyNameLabel("KEYCODE_TV_INPUT"))
        assertNull(keyNameLabel("KEYCODE_1"))
        assertNull(keyNameLabel("1234"))
    }
}
