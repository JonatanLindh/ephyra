package dev.jdtech.jellyfin.ce.presentation.player

import android.view.KeyEvent

/** CE (#1216): what a remote button the user assigned does in the TV player. */
enum class TvRemoteAction {
    NEXT_AUDIO,
    NEXT_SUBTITLE,
    TOGGLE_SUBTITLES,
    AUDIO_MENU,
    SUBTITLE_MENU,
}

/**
 * CE (#1216): the remote buttons the user assigned to player actions, by key code. A key the player
 * needs for itself ([isAssignable]) is never looked up, so a stale or hand-edited preference can't
 * take the D-pad, OK, Back or a media key away.
 */
data class TvRemoteButtons(private val actions: Map<Int, TvRemoteAction> = emptyMap()) {
    fun actionFor(keyCode: Int): TvRemoteAction? =
        if (isAssignable(keyCode)) actions[keyCode] else null

    companion object {
        val NONE = TvRemoteButtons()

        /**
         * Builds the map from one key code per action, where 0 means "not set". A key given to two
         * actions keeps the first, in [TvRemoteAction] order; the settings never store that.
         */
        fun of(keyCodes: Map<TvRemoteAction, Int>): TvRemoteButtons =
            TvRemoteButtons(
                TvRemoteAction.entries
                    .mapNotNull { action ->
                        keyCodes[action]?.takeIf { isAssignable(it) }?.let { it to action }
                    }
                    .distinctBy { it.first }
                    .toMap(),
            )

        /**
         * Whether a button may be assigned to an action: not the keys the player and the navigation
         * use (D-pad, OK, Back, Home, the media keys), not the volume keys, which the TV itself
         * needs, and not an unknown key.
         */
        fun isAssignable(keyCode: Int): Boolean =
            keyCode > KeyEvent.KEYCODE_UNKNOWN && keyCode !in RESERVED

        private val RESERVED =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_DPAD_UP_LEFT,
                KeyEvent.KEYCODE_DPAD_UP_RIGHT,
                KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
                KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE,
                KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_HOME,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.KEYCODE_MUTE,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_STOP,
            )
    }
}

/**
 * CE (#1216): the next track for the cycle buttons, by position in the player's track list (the
 * same positions the audio and subtitle menus use, -1 for off).
 */
object TrackCycle {
    /** The audio track after [selected], back to the first after the last; null without audio. */
    fun nextAudio(count: Int, selected: Int): Int? =
        if (count <= 0) null else (selected.coerceAtLeast(-1) + 1) % count

    /** The subtitle after [selected]; after the last comes off (-1), and after off the first. */
    fun nextSubtitle(count: Int, selected: Int): Int =
        if (count <= 0 || selected + 1 >= count) -1 else (selected.coerceAtLeast(-1) + 1)

    /**
     * Subtitles on or off. On picks the track named [lastOn] (the one that was on before), else the
     * first; with no subtitles it stays off.
     */
    fun toggleSubtitles(names: List<String>, selected: Int, lastOn: String?): Int =
        when {
            selected >= 0 -> -1
            names.isEmpty() -> -1
            else -> names.indexOf(lastOn).takeIf { it >= 0 } ?: 0
        }
}
