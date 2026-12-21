package dev.jdtech.jellyfin.player.local.engine.mpv

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.ListenerSet

/**
 * CE (#1249): the duration and seekability of the file mpv plays, which [MPVPlayer]'s timeline
 * shows, and the timeline change that tells listeners when they change.
 *
 * The timeline is a live view, but the controls (`PlayerControlView`) take the duration and whether
 * the seek bar is enabled from it on a timeline change, or when they are shown again. A reload of
 * the item that plays (an audio or quality switch) sends its timeline changes while the new file
 * loads, when the duration is unknown. Nothing was sent once mpv had loaded the file, so while
 * paused the controls kept showing 00:00 and a disabled seek bar, also after a seek, until they
 * were hidden and shown again.
 *
 * [reset] forgets the file without an event, as before: the state change to BUFFERING that follows
 * it has listeners read the player again. Until [fileLoaded], mpv's `duration` and `seekable`
 * observations are dropped: they can still be the previous file's. A FILE_LOADED of the previous
 * file that was already queued when the reset came is not told apart (mpv's events carry no load
 * id), so that one can still bring its duration until the next file loads, as before #1249.
 */
internal class MpvFileTimeline(
    private val listeners: ListenerSet<Player.Listener>,
    private val timeline: () -> Timeline,
) {
    var durationMs: Long? = null
        private set

    var seekable: Boolean = false
        private set

    private var loaded = false

    /** A new file is on its way: its duration and seekability are unknown until it loads. */
    fun reset() {
        durationMs = null
        seekable = false
        loaded = false
    }

    /** mpv loaded the file; [durationMs] and [seekable] as mpv says them now. */
    fun fileLoaded(durationMs: Long?, seekable: Boolean) {
        loaded = true
        update(durationMs, seekable)
    }

    /** mpv's `duration` observation. */
    fun durationChanged(durationMs: Long) {
        if (loaded) update(durationMs, seekable)
    }

    /** mpv's `seekable` observation. */
    fun seekableChanged(seekable: Boolean) {
        if (loaded) update(durationMs, seekable)
    }

    /** Queues a timeline change when something changed; the caller flushes it. */
    private fun update(durationMs: Long?, seekable: Boolean) {
        if (durationMs == this.durationMs && seekable == this.seekable) return
        this.durationMs = durationMs
        this.seekable = seekable
        val timeline = timeline()
        listeners.queueEvent(Player.EVENT_TIMELINE_CHANGED) { listener ->
            listener.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE)
        }
    }
}
