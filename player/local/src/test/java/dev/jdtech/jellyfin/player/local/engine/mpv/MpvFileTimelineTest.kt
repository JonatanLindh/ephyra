package dev.jdtech.jellyfin.player.local.engine.mpv

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.Clock
import androidx.media3.common.util.ListenerSet
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #1249: after an audio switch while paused, mpv reloaded the same item and knew its duration
 * again, but sent no timeline change, so the controls showed 00:00 and a disabled seek bar until
 * playback resumed.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class MpvFileTimelineTest {

    private val events = mutableListOf<String>()
    private val listeners =
        ListenerSet<Player.Listener>(Looper.getMainLooper(), Clock.DEFAULT) { _, _ -> }
    private val fileTimeline: MpvFileTimeline = MpvFileTimeline(listeners) { timeline }

    /** One window, read live from [fileTimeline], as MPVPlayer's timeline is. */
    private val timeline: Timeline =
        object : Timeline() {
            override fun getWindowCount() = 1

            override fun getWindow(index: Int, window: Window, projectionUs: Long) =
                window.set(
                    index,
                    MediaItem.EMPTY,
                    null,
                    C.TIME_UNSET,
                    C.TIME_UNSET,
                    C.TIME_UNSET,
                    fileTimeline.seekable,
                    false,
                    null,
                    0,
                    fileTimeline.durationMs?.times(1000) ?: C.TIME_UNSET,
                    index,
                    index,
                    0,
                )

            override fun getPeriodCount() = 1

            override fun getPeriod(index: Int, period: Period, setIds: Boolean) =
                period.set(index, index, index, C.TIME_UNSET, 0)

            override fun getIndexOfPeriod(uid: Any) = uid as? Int ?: C.INDEX_UNSET

            override fun getUidOfPeriod(index: Int): Any = index
        }

    init {
        listeners.add(
            object : Player.Listener {
                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    // What the controls read on this event.
                    val window = timeline.getWindow(0, Timeline.Window())
                    events +=
                        "timeline ${window.durationMs} ms, seekable ${window.isSeekable}, " +
                            "reason $reason"
                }
            },
        )
    }

    private fun send(block: MpvFileTimeline.() -> Unit) {
        fileTimeline.block()
        listeners.flushEvents()
    }

    private val sourceUpdate = "reason ${Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE}"

    @Test
    fun `a reload of the same file sends its duration again once mpv has loaded it`() {
        send { fileLoaded(durationMs = 120_023, seekable = true) }
        events.clear()

        // The audio switch: the same item, the same duration.
        send { reset() }
        assertNull(fileTimeline.durationMs)
        send { fileLoaded(durationMs = 120_023, seekable = true) }

        assertEquals(listOf("timeline 120023 ms, seekable true, $sourceUpdate"), events)
    }

    @Test
    fun `a reset alone sends nothing`() {
        send { fileLoaded(durationMs = 120_023, seekable = true) }
        events.clear()

        send { reset() }

        assertEquals(emptyList(), events)
        assertNull(fileTimeline.durationMs)
        assertEquals(false, fileTimeline.seekable)
    }

    @Test
    fun `the previous file's duration is dropped until the next file loads`() {
        send { fileLoaded(durationMs = 720_023, seekable = true) }
        send { reset() }
        events.clear()

        // mpv's observations of the file it still played when the load was asked for.
        send { durationChanged(720_030) }
        send { seekableChanged(true) }

        assertEquals(emptyList(), events)
        assertNull(fileTimeline.durationMs)

        send { fileLoaded(durationMs = 90_000, seekable = true) }

        assertEquals(listOf("timeline 90000 ms, seekable true, $sourceUpdate"), events)
    }

    @Test
    fun `a duration mpv corrects later is sent, an unchanged one is not`() {
        send { fileLoaded(durationMs = 120_023, seekable = true) }
        events.clear()

        send { durationChanged(120_023) }
        send { durationChanged(120_032) }

        assertEquals(listOf("timeline 120032 ms, seekable true, $sourceUpdate"), events)
    }

    @Test
    fun `a file that loads without a duration says so, and sends the duration when it comes`() {
        send { fileLoaded(durationMs = null, seekable = false) }
        send { durationChanged(60_000) }
        send { seekableChanged(true) }

        assertEquals(
            listOf(
                "timeline 60000 ms, seekable false, $sourceUpdate",
                "timeline 60000 ms, seekable true, $sourceUpdate",
            ),
            events,
        )
    }
}
