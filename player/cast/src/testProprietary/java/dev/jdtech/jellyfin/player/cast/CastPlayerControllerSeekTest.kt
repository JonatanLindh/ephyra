package dev.jdtech.jellyfin.player.cast

import android.content.SharedPreferences
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.application.playback.port.PlaybackReports
import dev.jdtech.jellyfin.di.AppPreferencesMediaSegmentSettings
import dev.jdtech.jellyfin.di.AppPreferencesPlayerSettings
import dev.jdtech.jellyfin.domain.catalog.model.Segment
import dev.jdtech.jellyfin.domain.catalog.model.SegmentType.INTRO
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.cast.models.CastAvailability
import dev.jdtech.jellyfin.player.cast.models.CastConnectionState
import dev.jdtech.jellyfin.player.cast.models.CastMediaItem
import dev.jdtech.jellyfin.player.cast.models.CastPlaybackStatus
import dev.jdtech.jellyfin.player.cast.models.CastPlayerState
import dev.jdtech.jellyfin.player.cast.models.Device
import dev.jdtech.jellyfin.player.cast.presentation.CastSegmentSkipper
import dev.jdtech.jellyfin.player.cast.presentation.CastViewModel
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.player.local.AndroidPlayerDevice
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.testing.FakeMediaServer
import dev.jdtech.jellyfin.testing.fakeRole
import java.time.Duration
import javax.inject.Provider
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import org.robolectric.shadows.ShadowSystemClock

/**
 * #1026: verifies the order of `SEEK` requests sent by [CastPlayerControllerImpl.seekTo] when
 * [CastViewModel] reacts to the optimistic seek position and auto-skips a segment.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class CastPlayerControllerSeekTest {
    private val itemA = "0b0e4e6f1c8a4d1f9a3b2c1d0e9f8a7b".toItemId()
    private val intro = Segment(INTRO, startTicks = 0L, endTicks = 30_000L)
    private val duration = 720_000L

    private lateinit var controller: CastPlayerControllerImpl
    private lateinit var viewModel: CastViewModel
    private val sentSeeks = mutableListOf<Long>()
    private var queueRefills = 0
    private val mediaServer = FakeMediaServer()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val prefs = MemoryPreferences()
        prefs.edit().putString("pref_player_media_segments_intro_action", "SKIP").apply()
        val appPreferences = AppPreferences(prefs)
        controller =
            CastPlayerControllerImpl(
                context = RuntimeEnvironment.getApplication(),
                mediaServer = mediaServer,
                catalog = fakeRole<ItemCatalog> { _, _, _ -> null },
                playbackReports = fakeRole<PlaybackReports> { _, _, _ -> Unit },
                playbackReporter =
                    playbackReporterOver(fakeRole<PlaybackReports> { _, _, _ -> Unit }),
                sessionManager = FakeSession(),
                playlistManagers =
                    Provider<PlaylistManager> {
                        queueRefills++
                        error("No receiver playlist in this controller test")
                    },
                appPreferences = appPreferences,
                castAudio = CastAudioChoice { null },
            )
        controller.seekSender = { options, onResult ->
            sentSeeks += options.position
            onResult(true)
        }
        viewModel =
            CastViewModel(
                sessionManager = FakeSession(),
                playerController = controller,
                media =
                    fakeRole<PlaybackMedia> { _, method, _ ->
                        if (method.name.startsWith("getSegments")) listOf(intro) else null
                    },
                catalog = fakeRole<ItemCatalog> { _, _, _ -> null },
                segmentSettings = AppPreferencesMediaSegmentSettings(appPreferences),
                playerSettings = AppPreferencesPlayerSettings(appPreferences),
                device = AndroidPlayerDevice(RuntimeEnvironment.getApplication()),
            )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun setPlayback(positionMs: Long, status: CastPlaybackStatus) {
        val castItem =
            CastMediaItem(
                PlayerItem(
                    name = "Item",
                    itemId = itemA,
                    mediaSourceId = "source".toMediaSourceId(),
                    playbackPosition = 0L,
                ),
            )
        controller.setTestState(
            item = castItem,
            state =
                CastPlayerState(
                    status = status,
                    currentPosition = positionMs,
                    duration = duration,
                    positionItemId = itemA,
                    positionFromSeek = false,
                ),
        )
    }

    @Test
    fun `seeking back into a skip segment while playing sends user seek before skip`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)

        viewModel.seekTo(9_461L)

        assertEquals(listOf(9_461L, 30_000L), sentSeeks)
        assertEquals(30_000L, controller.playerState.value.currentPosition)

        // Receiver catches up past SETTLE_MS: no second skip.
        setPlayback(positionMs = 30_000L, status = CastPlaybackStatus.PLAYING)
        ShadowSystemClock.advanceBy(Duration.ofMillis(CastSegmentSkipper.SETTLE_MS))
        setPlayback(positionMs = 35_000L, status = CastPlaybackStatus.PLAYING)

        assertEquals(listOf(9_461L, 30_000L), sentSeeks)
    }

    @Test
    fun `seeking back into a skip segment while paused sends user seek before skip and updates position`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PAUSED)

        viewModel.seekTo(9_461L)

        assertEquals(listOf(9_461L, 30_000L), sentSeeks)
        assertEquals(30_000L, controller.playerState.value.currentPosition)
        assertEquals(30_000L, viewModel.state.value.player.currentPosition)
    }

    @Test
    fun `failed audio preparation restores item and preserves the receiver queue job`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)
        val current = controller.currentItem.value
        controller.ioDispatcher = UnconfinedTestDispatcher()
        val heldQueueJob = Job()
        controller.javaClass.getDeclaredField("queueJob").apply {
            isAccessible = true
            set(controller, heldQueueJob)
        }

        // The fake server has no playback source, so audio preparation fails before LOAD.
        controller.setAudioTrack(Track(1, null, null, null, false, true), itemA)

        assertSame(current, controller.currentItem.value)
        assertEquals(0, queueRefills)
        assertTrue(heldQueueJob.isActive)
        heldQueueJob.cancel()
    }

    @Test
    fun `cancelling owned audio preparation clears pending load and restores the item`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)
        controller.ioDispatcher = UnconfinedTestDispatcher()
        mediaServer.stall()
        val current = controller.currentItem.value
        controller.setAudioTrack(Track(1, null, null, null, false, true), itemA)
        val job = audioJob()
        assertNotNull(pendingLoad())

        job.cancel()

        assertTrue(job.isCancelled)
        assertNull(pendingLoad())
        assertSame(current, controller.currentItem.value)
        assertEquals(0, queueRefills)
    }

    @Test
    fun `a superseded audio preparation cannot undo the new optimistic selection`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)
        controller.ioDispatcher = UnconfinedTestDispatcher()
        mediaServer.stall()
        val tracks = (0..2).map { Track(it, null, null, null, it == 0, true) }
        val current = requireNotNull(controller.currentItem.value).copy(audioTracks = tracks)
        controller.setTestState(current, controller.playerState.value)
        controller.setAudioTrack(tracks[1], itemA)
        val superseded = audioJob()

        controller.setAudioTrack(tracks[2], itemA)
        val latest = audioJob()

        assertTrue(superseded.isCancelled)
        assertFalse(latest.isCompleted)
        assertNotNull(pendingLoad())
        assertEquals(2, controller.currentItem.value?.audioTracks?.single { it.selected }?.id)
        val newerSubtitle = Track(9, null, null, null, true, true)
        controller.setTestState(
            requireNotNull(controller.currentItem.value)
                .copy(subtitleTracks = listOf(newerSubtitle)),
            controller.playerState.value,
        )
        latest.cancel()
        assertEquals(listOf(newerSubtitle), controller.currentItem.value?.subtitleTracks)
        val cached =
            controller.javaClass.getDeclaredField("itemCache").let {
                it.isAccessible = true
                (it.get(controller) as Map<*, *>)[itemA]
            }
        assertEquals(controller.currentItem.value, cached)
        assertEquals(0, controller.currentItem.value?.audioTracks?.single { it.selected }?.id)
        assertNull(pendingLoad())
        // Track 1 must still be selectable: neither preparation reached the receiver.
        controller.setAudioTrack(tracks[1], itemA)
        assertFalse(audioJob().isCompleted)
        audioJob().cancel()
        assertEquals(0, controller.currentItem.value?.audioTracks?.single { it.selected }?.id)
    }

    @Test
    fun `failed preparation restarts only a proven replaced receiver visit`() {
        val otherItem = "11111111111111111111111111111111".toItemId()
        val scenarios =
            listOf(
                Triple(ReceiverQueueItem(7, itemA), ReceiverQueueItem(8, itemA), true),
                Triple(ReceiverQueueItem(7, itemA), ReceiverQueueItem(7, itemA), false),
                Triple(null, ReceiverQueueItem(8, itemA), false),
                Triple(ReceiverQueueItem(7, itemA), ReceiverQueueItem(0, itemA), false),
                Triple(ReceiverQueueItem(7, itemA), ReceiverQueueItem(9, otherItem), false),
            )
        controller.ioDispatcher = UnconfinedTestDispatcher()
        for ((initial, receiver, replaced) in scenarios) {
            setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)
            val visit = CastQueueVisit(itemA, initial, { receiver }, { true }, MutableStateFlow(0))
            val heldQueueJob = Job()
            controller.javaClass.getDeclaredField("queueVisit").apply {
                isAccessible = true
                set(controller, visit)
            }
            controller.javaClass.getDeclaredField("queueJob").apply {
                isAccessible = true
                set(controller, heldQueueJob)
            }
            val before = queueRefills

            controller.setAudioTrack(Track(1, null, null, null, false, true), itemA)

            assertEquals(before + if (replaced) 1 else 0, queueRefills)
            assertEquals(replaced, heldQueueJob.isCancelled)
            heldQueueJob.cancel()
        }
    }

    @Test
    fun `abandoning an owned preparation clears pending without restoring another item`() {
        setPlayback(positionMs = 45_000L, status = CastPlaybackStatus.PLAYING)
        controller.ioDispatcher = UnconfinedTestDispatcher()
        mediaServer.stall()
        controller.setAudioTrack(Track(1, null, null, null, false, true), itemA)
        val job = audioJob()
        val previous = requireNotNull(controller.currentItem.value)
        val replacement = previous.copy(item = previous.item.copy(itemId = "other".toItemId()))
        controller.setTestState(replacement, controller.playerState.value)

        job.cancel()

        assertNull(pendingLoad())
        assertSame(replacement, controller.currentItem.value)
        assertEquals(0, queueRefills)
        val tracks = (0..2).map { Track(it, null, null, null, it == 2, true) }
        controller.setTestState(previous.copy(audioTracks = tracks), controller.playerState.value)
        controller.setAudioTrack(tracks[1], itemA)
        audioJob().cancel()
        assertEquals(2, controller.currentItem.value?.audioTracks?.single { it.selected }?.id)
    }

    private fun audioJob(): Job =
        controller.javaClass.getDeclaredField("audioTrackJob").let {
            it.isAccessible = true
            it.get(controller) as Job
        }

    private fun pendingLoad(): Any? =
        controller.javaClass.getDeclaredField("pendingLoad").let {
            it.isAccessible = true
            it.get(controller)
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

    private class MemoryPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): Map<String, *> = values.toMap()

        override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?) =
            values[key] as? Set<String> ?: defValues

        override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean) =
            values[key] as? Boolean ?: defValue

        override fun contains(key: String) = key in values

        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {}

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {}

        private inner class Editor : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { values[key] = value }

            override fun putStringSet(key: String, values: Set<String>?) = apply {
                this@MemoryPreferences.values[key] = values
            }

            override fun putInt(key: String, value: Int) = apply { values[key] = value }

            override fun putLong(key: String, value: Long) = apply { values[key] = value }

            override fun putFloat(key: String, value: Float) = apply { values[key] = value }

            override fun putBoolean(key: String, value: Boolean) = apply { values[key] = value }

            override fun remove(key: String) = apply { values.remove(key) }

            override fun clear() = apply { values.clear() }

            override fun commit() = true

            override fun apply() {}
        }
    }
}
