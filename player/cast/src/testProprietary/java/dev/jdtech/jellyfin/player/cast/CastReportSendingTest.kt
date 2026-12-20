package dev.jdtech.jellyfin.player.cast

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.playback.port.PlaybackReports
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.cast.models.CastAvailability
import dev.jdtech.jellyfin.player.cast.models.CastConnectionState
import dev.jdtech.jellyfin.player.cast.models.CastMediaItem
import dev.jdtech.jellyfin.player.cast.models.CastPlayerState
import dev.jdtech.jellyfin.player.cast.models.Device
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.testing.FakeMediaServer
import dev.jdtech.jellyfin.testing.fakeRole
import java.io.IOException
import javax.inject.Provider
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Step 14 of #970: what the server gets for each report [CastPlaybackReporter] decides, pinned
 * before the reports went through the shared reports service (`PlaybackReporter`), and unchanged
 * since. The start carries no position, the progress and the stop carry the receiver's position in
 * ticks, the stop the percentage the decider worked out, and each names whether the current item's
 * stream is a transcode. A report that fails is logged and the next one still goes out.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class CastReportSendingTest {
    private val itemA = "0b0e4e6f1c8a4d1f9a3b2c1d0e9f8a7b".toItemId()
    private val itemB = "1b0e4e6f1c8a4d1f9a3b2c1d0e9f8a7b".toItemId()

    private val calls = mutableListOf<String>()
    private var failing: String? = null
    private lateinit var controller: CastPlayerControllerImpl

    private val reports =
        object : PlaybackReports {
            override fun setPlaySession(
                itemId: ItemId,
                playSessionId: String?,
                transcodes: Boolean,
                mediaSourceId: MediaSourceId?,
            ) {
                calls += "session $itemId"
            }

            override suspend fun postPlaybackStart(
                itemId: ItemId,
                positionTicks: Long?,
                transcoded: Boolean,
            ) = record("start $itemId $positionTicks $transcoded")

            override suspend fun postPlaybackProgress(
                itemId: ItemId,
                positionTicks: Long,
                isPaused: Boolean,
                transcoded: Boolean,
            ) = record("progress $itemId $positionTicks paused=$isPaused $transcoded")

            override suspend fun postPlaybackStop(
                itemId: ItemId,
                positionTicks: Long,
                playedPercentage: Int?,
            ) = record("stop $itemId $positionTicks $playedPercentage")
        }

    private fun record(call: String) {
        if (failing != null && call.startsWith(failing!!)) throw IOException("no server")
        calls += call
    }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val application = RuntimeEnvironment.getApplication()
        controller =
            CastPlayerControllerImpl(
                context = application,
                mediaServer = FakeMediaServer(),
                catalog = fakeRole<ItemCatalog> { _, _, _ -> null },
                playbackReports = reports,
                playbackReporter = playbackReporterOver(reports),
                sessionManager = FakeSession(),
                playlistManagers = Provider<PlaylistManager> { error("unused") },
                appPreferences =
                    AppPreferences(application.getSharedPreferences("cast-reports", 0)),
                castAudio = CastAudioChoice { null },
            )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** [itemA] is the current item, its stream a transcode or not. */
    private fun currentA(transcoded: Boolean) {
        val source =
            ItemSource(
                id = "source".toMediaSourceId(),
                name = "Item",
                type = ItemSourceType.REMOTE,
                path = "https://jellyfin.example/videos/1/master.m3u8",
                size = 1,
                mediaStreams = emptyList(),
                transcoded = transcoded,
            )
        controller.setTestState(
            CastMediaItem(
                PlayerItem(
                    name = "Item",
                    itemId = itemA,
                    mediaSourceId = source.id,
                    playbackPosition = 0L,
                ),
                source = source,
            ),
            CastPlayerState(),
        )
    }

    @Test
    fun `a start names no position and whether the current stream is a transcode`() {
        currentA(transcoded = true)
        controller.send(listOf(CastReport.Start(itemA)))
        currentA(transcoded = false)
        controller.send(listOf(CastReport.Start(itemA)))

        assertEquals(listOf("start $itemA null true", "start $itemA null false"), calls)
    }

    @Test
    fun `a progress report carries the position in ticks and the pause`() {
        currentA(transcoded = true)
        controller.send(
            listOf(
                CastReport.Progress(itemA, positionMs = 4_000L, isPaused = true),
                CastReport.Progress(itemA, positionMs = 0L, isPaused = false),
            ),
        )

        assertEquals(
            listOf(
                "progress $itemA 40000000 paused=true true",
                "progress $itemA 0 paused=false true",
            ),
            calls,
        )
    }

    @Test
    fun `a stop carries the position in ticks and the decider's percentage`() {
        currentA(transcoded = true)
        controller.send(
            listOf(
                CastReport.Stop(itemA, positionMs = 1_190_000L, playedPercentage = 99),
                CastReport.Stop(itemA, positionMs = 30_000L, playedPercentage = null),
                CastReport.Stop(itemA, positionMs = 130_000L, playedPercentage = 100),
            ),
        )

        assertEquals(
            listOf(
                "stop $itemA 11900000000 99",
                "stop $itemA 300000000 null",
                "stop $itemA 1300000000 100",
            ),
            calls,
        )
    }

    @Test
    fun `the reports go out in the order the decider gave them`() {
        currentA(transcoded = false)
        controller.send(
            listOf(
                CastReport.Stop(itemB, positionMs = 600_000L, playedPercentage = 50),
                CastReport.Start(itemA),
            ),
        )

        assertEquals(listOf("stop $itemB 6000000000 50", "start $itemA null false"), calls)
    }

    @Test
    fun `an item that is neither current nor known is not a transcode`() {
        currentA(transcoded = true)
        controller.send(
            listOf(
                CastReport.Start(itemB),
                CastReport.Progress(itemB, positionMs = 1_000L, isPaused = false),
            ),
        )

        assertEquals(
            listOf("start $itemB null false", "progress $itemB 10000000 paused=false false"),
            calls,
        )
    }

    @Test
    fun `a report that fails does not keep the next one back`() {
        currentA(transcoded = false)
        failing = "stop"
        controller.send(listOf(CastReport.Stop(itemA, positionMs = 1_000L, playedPercentage = 1)))
        failing = "start"
        controller.send(listOf(CastReport.Start(itemA)))
        failing = "progress"
        controller.send(listOf(CastReport.Progress(itemA, 2_000L, isPaused = false)))
        failing = null
        controller.send(
            listOf(
                CastReport.Start(itemA),
                CastReport.Stop(itemA, positionMs = 2_000L, playedPercentage = 2),
            ),
        )

        assertEquals(listOf("start $itemA null false", "stop $itemA 20000000 2"), calls)
    }

    private class FakeSession : CastSessionManager {
        override val availability = CastAvailability.AVAILABLE
        override val connectionState = MutableStateFlow(CastConnectionState.CONNECTING)
        override val availableDevices = MutableStateFlow<List<Device>>(emptyList())
        override val connectedDevice = MutableStateFlow<Device?>(null)

        override fun init() {}

        override fun updateDiscovery(activeScan: Boolean) {}

        override fun connect(device: Device) {}

        override fun disconnect() {}

        override fun release() {}
    }
}
