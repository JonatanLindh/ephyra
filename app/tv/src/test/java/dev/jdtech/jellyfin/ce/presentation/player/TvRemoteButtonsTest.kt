package dev.jdtech.jellyfin.ce.presentation.player

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_BUTTON_A
import android.view.KeyEvent.KEYCODE_CAPTIONS
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import android.view.KeyEvent.KEYCODE_PROG_GREEN
import android.view.KeyEvent.KEYCODE_PROG_RED
import android.view.KeyEvent.KEYCODE_UNKNOWN
import android.view.KeyEvent.KEYCODE_VOLUME_DOWN
import android.view.KeyEvent.KEYCODE_VOLUME_MUTE
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class TvRemoteButtonsTest {
    @Test
    fun `a set button maps to its action and an unset one to nothing`() {
        val buttons =
            TvRemoteButtons.of(
                mapOf(
                    TvRemoteAction.NEXT_AUDIO to KEYCODE_PROG_RED,
                    TvRemoteAction.NEXT_SUBTITLE to 0,
                ),
            )

        assertEquals(TvRemoteAction.NEXT_AUDIO, buttons.actionFor(KEYCODE_PROG_RED))
        assertNull(buttons.actionFor(KEYCODE_PROG_GREEN))
        assertNull(buttons.actionFor(KEYCODE_UNKNOWN))
    }

    @Test
    fun `a reserved key in the preferences is ignored`() {
        val buttons =
            TvRemoteButtons.of(
                mapOf(
                    TvRemoteAction.NEXT_AUDIO to KEYCODE_DPAD_LEFT,
                    TvRemoteAction.AUDIO_MENU to KEYCODE_MEDIA_PLAY_PAUSE,
                ),
            )

        assertNull(buttons.actionFor(KEYCODE_DPAD_LEFT))
        assertNull(buttons.actionFor(KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test
    fun `a key stored for two actions keeps the first`() {
        val buttons =
            TvRemoteButtons.of(
                mapOf(
                    TvRemoteAction.SUBTITLE_MENU to KEYCODE_CHANNEL_UP,
                    TvRemoteAction.NEXT_SUBTITLE to KEYCODE_CHANNEL_UP,
                ),
            )

        assertEquals(TvRemoteAction.NEXT_SUBTITLE, buttons.actionFor(KEYCODE_CHANNEL_UP))
    }

    @Test
    fun `navigation, media and volume keys cannot be assigned, other buttons can`() {
        listOf(
                KEYCODE_DPAD_CENTER,
                KEYCODE_ENTER,
                KEYCODE_BACK,
                KEYCODE_MEDIA_PLAY_PAUSE,
                KEYCODE_VOLUME_UP,
                KEYCODE_VOLUME_DOWN,
                KEYCODE_VOLUME_MUTE,
                KEYCODE_BUTTON_A,
                0,
            )
            .forEach { assertFalse(TvRemoteButtons.isAssignable(it), "key $it") }
        listOf(KEYCODE_PROG_RED, KEYCODE_CHANNEL_UP, KEYCODE_CAPTIONS).forEach {
            assertTrue(TvRemoteButtons.isAssignable(it), "key $it")
        }
    }

    @Test
    fun `audio cycles through every track and wraps`() {
        assertEquals(1, TrackCycle.nextAudio(count = 3, selected = 0))
        assertEquals(2, TrackCycle.nextAudio(count = 3, selected = 1))
        assertEquals(0, TrackCycle.nextAudio(count = 3, selected = 2))
        assertEquals(0, TrackCycle.nextAudio(count = 1, selected = 0))
    }

    @Test
    fun `audio that is off starts at the first track, and no audio gives nothing`() {
        assertEquals(0, TrackCycle.nextAudio(count = 2, selected = -1))
        assertNull(TrackCycle.nextAudio(count = 0, selected = -1))
    }

    @Test
    fun `subtitles cycle through every track, then off, then the first again`() {
        var selected = -1
        val seen = mutableListOf<Int>()
        repeat(4) {
            selected = TrackCycle.nextSubtitle(count = 3, selected = selected)
            seen += selected
        }
        assertEquals(listOf(0, 1, 2, -1), seen)
        assertEquals(0, TrackCycle.nextSubtitle(count = 3, selected = -1))
    }

    @Test
    fun `without subtitles the cycle stays off`() {
        assertEquals(-1, TrackCycle.nextSubtitle(count = 0, selected = -1))
    }

    @Test
    fun `toggle turns a shown subtitle off`() {
        assertEquals(-1, TrackCycle.toggleSubtitles(listOf("English", "Dutch"), 1, null))
    }

    @Test
    fun `toggle turns the last shown subtitle back on, else the first`() {
        val names = listOf("English", "Dutch")
        assertEquals(1, TrackCycle.toggleSubtitles(names, -1, lastOn = "Dutch"))
        assertEquals(0, TrackCycle.toggleSubtitles(names, -1, lastOn = "German"))
        assertEquals(0, TrackCycle.toggleSubtitles(names, -1, lastOn = null))
        assertEquals(-1, TrackCycle.toggleSubtitles(emptyList(), -1, lastOn = "Dutch"))
    }
}
