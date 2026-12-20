package dev.jdtech.jellyfin.player.local.presentation

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.jdtech.jellyfin.application.log.port.AppLog
import dev.jdtech.jellyfin.application.playback.port.PlaybackReports
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.playback.service.PlaybackReporter
import dev.jdtech.jellyfin.application.playback.service.ReportedStream
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#853): a device subtitle file put in a real ExoPlayer by replacing its playlist (what the
 * view model's `swapInQueue` does through [PlaylistSwap]). ExoPlayer reports that as a transition
 * to the same item from inside `setMediaItems`; the listener here hands it to a real
 * [PlaybackReporter] the way `PlayerViewModel.onMediaItemTransition` does. The same streams with
 * another subtitle file send no report and keep the position; new streams of the item owe a start
 * (#870).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class PlaylistSwapTest {
    private val itemId = "00000000-0000-0000-0000-000000000001".toItemId()
    private val player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()

    @AfterEach
    fun release() {
        player.release()
    }

    private class Reports : PlaybackReports {
        val calls = mutableListOf<String>()

        override fun setPlaySession(
            itemId: ItemId,
            playSessionId: String?,
            transcodes: Boolean,
            mediaSourceId: MediaSourceId?,
        ) = Unit

        override suspend fun postPlaybackStart(
            itemId: ItemId,
            positionTicks: Long?,
            transcoded: Boolean,
        ) {
            calls += "start ${itemId.asString()} $transcoded"
        }

        override suspend fun postPlaybackProgress(
            itemId: ItemId,
            positionTicks: Long,
            isPaused: Boolean,
            transcoded: Boolean,
        ) {
            calls += "progress ${itemId.asString()}"
        }

        override suspend fun postPlaybackStop(
            itemId: ItemId,
            positionTicks: Long,
            playedPercentage: Int?,
        ) {
            calls += "stop ${itemId.asString()}"
        }
    }

    private class Setup(val scope: TestScope, val player: ExoPlayer) {
        val reports = Reports()
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val owner = CoroutineScope(SupervisorJob() + dispatcher)
        val reporter =
            PlaybackReporter(
                reports,
                PlaybackEvents(),
                CoroutineScope(SupervisorJob() + dispatcher),
                dispatcher,
                AppLog.NONE,
            )
        val swap = PlaylistSwap()
        var transitions = 0
        var stream: ReportedStream? = null

        private val reportedPlayer =
            object : PlaybackReporter.ReportedPlayer {
                override fun currentMediaId() = player.currentMediaItem?.mediaId

                override fun isTranscoded(itemId: ItemId) = stream?.transcoded == true

                override fun isPlaying() = true

                override fun currentPositionMs() = player.currentPosition
            }

        init {
            player.addListener(
                object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        transitions++
                        val newId = mediaItem?.mediaId?.toItemId()
                        val transition =
                            if (swap.reportsTransition()) reporter.onItemTransition(newId) else null
                        val item = stream ?: return
                        transition?.let {
                            owner.launch {
                                it.stopJob?.join()
                                reporter.onTransitionHandled(item, true, reportedPlayer, it)
                            }
                        }
                    }
                },
            )
        }

        /** A media item is made for [item] (`toMediaItem` queues its stream). */
        fun mediaItem(item: ReportedStream, uri: String, subtitlePath: String? = null): MediaItem {
            stream = item
            reporter.onStreamQueued(item)
            return MediaItem.Builder()
                .setMediaId(item.itemId.asString())
                .setUri(uri)
                .setSubtitleConfigurations(
                    listOfNotNull(
                        subtitlePath?.let {
                            MediaItem.SubtitleConfiguration.Builder(Uri.parse(it))
                                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                                .build()
                        },
                    ),
                )
                .build()
        }

        fun settle() = scope.runCurrent()
    }

    private fun stream(session: String, transcoded: Boolean = false) =
        ReportedStream(itemId, "source".toMediaSourceId(), session, transcoded, 0L)

    private fun TestScope.playing(): Setup {
        val s = Setup(this, player)
        player.setMediaItems(listOf(s.mediaItem(stream("1"), DIRECT)))
        s.settle()
        player.seekTo(83_000L)
        assertEquals(listOf("start ${itemId.asString()} false"), s.reports.calls)
        return s
    }

    @Test
    fun `a subtitle file on the same stream sends no report and keeps the position`() = runTest {
        val s = playing()
        val transitionsBefore = s.transitions

        s.swap.replace(
            player,
            listOf(s.mediaItem(stream("1"), DIRECT, "/cache/device-subtitles/0123~.srt")),
            sameStreams = true,
        )
        s.settle()

        // ExoPlayer did report a transition: the swap kept it from the reporter.
        assertEquals(transitionsBefore + 1, s.transitions)
        assertEquals(listOf("start ${itemId.asString()} false"), s.reports.calls)
        assertEquals(83_000L, player.currentPosition)
        assertEquals(1, player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
        assertEquals(true, s.swap.reportsTransition())
    }

    @Test
    fun `a new stream of the item owes a start`() = runTest {
        val s = playing()

        s.swap.replace(
            player,
            listOf(s.mediaItem(stream("2", transcoded = true), TRANSCODE)),
            sameStreams = false,
        )
        s.settle()

        assertEquals("start ${itemId.asString()} true", s.reports.calls.last())
        assertEquals(83_000L, player.currentPosition)
    }

    private companion object {
        const val DIRECT = "https://server/Videos/1/stream?static=true"
        const val TRANSCODE = "https://server/videos/1/master.m3u8?PlaySessionId=2"
    }
}
