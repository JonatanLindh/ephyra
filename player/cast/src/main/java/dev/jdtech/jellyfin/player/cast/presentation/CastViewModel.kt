package dev.jdtech.jellyfin.player.cast.presentation

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.application.settings.port.MediaSegmentSettings
import dev.jdtech.jellyfin.application.settings.port.PlayerSettings
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.SegmentType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.player.cast.CastPlayerController
import dev.jdtech.jellyfin.player.cast.CastSessionManager
import dev.jdtech.jellyfin.player.cast.models.CastConnectionState
import dev.jdtech.jellyfin.player.cast.models.CastPlaybackStatus
import dev.jdtech.jellyfin.player.cast.models.CastPlayerState
import dev.jdtech.jellyfin.player.cast.models.Device
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.player.local.PlayerDevice
import dev.jdtech.jellyfin.player.local.R as PlayerLocalR
import dev.jdtech.jellyfin.player.local.domain.segmentTrackerFrom
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * CE (#626): the state of every Cast surface: the top bar button, the device sheet, the mini player
 * and the player. One instance per activity, so they all show the same thing.
 */
@HiltViewModel
class CastViewModel
@Inject
constructor(
    private val sessionManager: CastSessionManager,
    private val playerController: CastPlayerController,
    private val media: PlaybackMedia,
    catalog: ItemCatalog,
    private val segmentSettings: MediaSegmentSettings,
    playerSettings: PlayerSettings,
    private val device: PlayerDevice,
) : ViewModel() {

    private class PlayRequest(
        val itemId: ItemId,
        val kind: ItemKind,
        val mediaSourceId: MediaSourceId?,
        val shuffle: Boolean = false,
    )

    private val _state =
        MutableStateFlow(
            CastUiState(
                availability = sessionManager.availability,
                connectionState = sessionManager.connectionState.value,
                devices = sessionManager.availableDevices.value,
                device = sessionManager.connectedDevice.value,
                player = playerController.playerState.value,
            ),
        )
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    private val scrubbing =
        CastScrubbing(
            viewModelScope,
            sessionManager,
            playerController,
            media,
            catalog,
            playerSettings,
            _state,
        )

    private val _events = Channel<CastEvent>(Channel.BUFFERED)
    val events: Flow<CastEvent> = _events.receiveAsFlow()

    /**
     * CE (#851): the local player's segment rule for the positions the receiver reports for the
     * current item. A new one, built from the settings, for each item; null without an item.
     */
    private var segmentSkipper: CastSegmentSkipper? = null
    /** The receiver's [CastPlayerState.load] the skipper knows of. */
    private var segmentLoad = 0
    /** The item the segments belong to, or are being loaded for. */
    private var segmentsItemId: ItemId? = null
    private var segmentsJob: Job? = null
    private var discoveryJob: Job? = null
    private var lastRequest: PlayRequest? = null
    /** What played last, for the failure that takes the item away before it is reported. */
    private var lastPlaying: CastNowPlaying? = null
    /** The receiver the user picked, until it is connected or the attempt failed. */
    private var connectingTo: String? = null
    private var wasConnected = false
    private var lastDeviceName: String? = null
    private var userDisconnected = false

    init {
        // Registers the session listeners; without them no connection is ever seen. It does
        // nothing a second time, and nothing at all in a build without Cast.
        sessionManager.init()

        sessionManager.connectionState.onEach(::onConnectionState).launchIn(viewModelScope)

        sessionManager.availableDevices
            .onEach { devices -> _state.update { it.copy(devices = devices) } }
            .launchIn(viewModelScope)

        sessionManager.connectedDevice
            .onEach { device ->
                if (device != null) lastDeviceName = device.name
                _state.update { it.copy(device = device) }
                scrubbing.updateSeekTarget()
            }
            .launchIn(viewModelScope)

        playerController.playerState
            .onEach { player ->
                _state.update {
                    it.copy(
                        player = player,
                        playbackFailed =
                            it.playbackFailed && player.status != CastPlaybackStatus.PLAYING,
                        failedItem =
                            it.failedItem.takeIf { player.status != CastPlaybackStatus.PLAYING },
                    )
                }
                scrubbing.updateSeekTarget()
                updateSegment(player)
            }
            .launchIn(viewModelScope)

        playerController.currentItem
            .onEach { item ->
                scrubbing.updateSeekTarget()
                _state.update {
                    it.copy(
                        subtitleTracks = item?.subtitleTracks.orEmpty(),
                        audioTracks = item?.audioTracks.orEmpty(),
                    )
                }
                if (item != null) onItem(item.item) else onNoItem()
            }
            .launchIn(viewModelScope)

        playerController.errors
            .onEach {
                _state.update {
                    it.copy(
                        playbackFailed = true,
                        failedItem = it.nowPlaying ?: it.startingItem ?: lastPlaying,
                        isStarting = false,
                        startingItem = null,
                        canRetry = canRetry(),
                    )
                }
                scrubbing.updateSeekTarget()
            }
            .launchIn(viewModelScope)
    }

    private fun onConnectionState(connection: CastConnectionState) {
        scrubbing.updateSeekTarget()
        when (connection) {
            CastConnectionState.CONNECTED -> {
                wasConnected = true
                connectingTo = null
                userDisconnected = false
                _state.update { it.copy(connectionState = connection, connectFailedDevice = null) }
            }
            CastConnectionState.CONNECTING ->
                _state.update { it.copy(connectionState = connection) }
            CastConnectionState.DISCONNECTED -> {
                val failed = connectingTo.takeIf { !wasConnected }
                if (wasConnected && !userDisconnected) {
                    lastDeviceName?.let { _events.trySend(CastEvent.Disconnected(it)) }
                }
                wasConnected = false
                connectingTo = null
                userDisconnected = false
                lastRequest = null
                onNoItem()
                _state.update {
                    it.copy(
                        connectionState = connection,
                        connectFailedDevice = failed ?: it.connectFailedDevice,
                        finished = null,
                        playbackFailed = false,
                        failedItem = null,
                        canRetry = false,
                        isStarting = false,
                        startingItem = null,
                    )
                }
            }
        }
    }

    private fun onItem(item: PlayerItem) {
        Timber.d("Cast item: ${item.itemId.asString()}")
        lastPlaying = item.toNowPlaying()
        _state.update {
            it.copy(
                nowPlaying = item.toNowPlaying(),
                finished = null,
                isStarting = false,
                startingItem = null,
                chapters = item.chapters.withImages(item.itemId),
            )
        }

        if (item.itemId == segmentsItemId) return
        segmentsItemId = item.itemId
        // The settings may have changed since the last item. Until its segments load, the new
        // item's skipper has none, and no position of the previous item reaches it.
        val skipper = newSegmentSkipper(item)
        segmentSkipper = skipper
        segmentLoad = playerController.playerState.value.load
        _state.update { it.copy(segment = null, segments = emptyList()) }
        segmentsJob?.cancel()
        segmentsJob = viewModelScope.launch {
            val loaded =
                try {
                    // Debuggable builds can fake segments for testing (#271, #681).
                    device.debugSegments() ?: media.getSegments(item.itemId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to load segments for item ${item.itemId.asString()}")
                    emptyList()
                }
            // Another item took over, or the session ended, while these were loading.
            if (segmentSkipper === skipper) {
                skipper.setSegments(loaded)
                // CE (#681): the seek bar shows them unless the setting is off.
                if (segmentSettings.onSeekBar) {
                    _state.update { it.copy(segments = loaded) }
                }
            }
        }
    }

    private fun onNoItem() {
        segmentsJob?.cancel()
        segmentsItemId = null
        segmentSkipper = null
        // The receiver finished its last item: that is what "play again" offers.
        val ended = playerController.playerState.value.status == CastPlaybackStatus.ENDED
        _state.update {
            it.copy(
                nowPlaying = null,
                finished = if (ended) it.nowPlaying ?: it.finished else it.finished,
                chapters = emptyList(),
                segment = null,
                segments = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                canRetry = canRetry(),
            )
        }
    }

    private fun PlayerItem.toNowPlaying(): CastNowPlaying {
        val season = parentIndexNumber
        val episode = indexNumber
        val code =
            if (season != null && episode != null) {
                val start = "S${season.pad()}E${episode.pad()}"
                indexNumberEnd?.let { "$start-E${it.pad()}" } ?: start
            } else {
                null
            }
        return CastNowPlaying(
            itemId = itemId,
            kind = if (seriesName != null) ItemKind.EPISODE else ItemKind.MOVIE,
            title = name,
            seriesName = seriesName,
            episodeCode = code,
            artwork = artworkUri,
        )
    }

    private fun Int.pad(): String = toString().padStart(2, '0')

    /** The chapters with the URL of their thumbnail, where the server made one. */
    private fun List<PlayerChapter>.withImages(itemId: ItemId): List<PlayerChapter> {
        return mapIndexed { index, chapter ->
            val tag = chapter.imageTag ?: return@mapIndexed chapter
            val url = media.chapterImageUrl(itemId, index, tag) ?: return@mapIndexed chapter
            chapter.copy(imageUri = url)
        }
    }

    private fun newSegmentSkipper(item: PlayerItem) =
        CastSegmentSkipper(
            itemId = item.itemId,
            tracker = segmentTrackerFrom(segmentSettings),
            now = SystemClock::elapsedRealtime,
            resumePositionMs = item.playbackPosition,
        )

    /**
     * CE (#851): the same rule as the local player. A segment set to skip is skipped on the
     * receiver, one set to ask shows the button, an ignored one nothing. Only a position the
     * receiver reported for the current item counts ([CastSegmentSkipper]).
     */
    private fun updateSegment(player: CastPlayerState) {
        val skipper = segmentSkipper
        val step =
            if (
                skipper == null ||
                    (player.positionItemId != null && player.positionItemId != skipper.itemId)
            ) {
                // This load belongs to another item; don't let it reset the old skipper or leak
                // into the old item's later reports before currentItem catches up (#1027).
                if (skipper != null && player.load != segmentLoad) {
                    segmentLoad = player.load
                }
                CastSegmentStep.None
            } else {
                // Another load of the item, or a start the controller learned of: wait for its
                // position.
                if (player.load != segmentLoad) {
                    segmentLoad = player.load
                    skipper.expectLoad(player.loadPositionMs)
                }
                skipper.update(
                    player.positionItemId,
                    player.currentPosition,
                    player.duration,
                    fromSeek = player.positionFromSeek,
                )
            }
        val active =
            when (step) {
                CastSegmentStep.None -> null
                is CastSegmentStep.ShowButton -> step.segment
                is CastSegmentStep.SeekTo -> {
                    Timber.d("Cast: skipping %s to %d ms", step.segment, step.positionMs)
                    // Not seekTo(): this seek is not the user's.
                    playerController.seekTo(step.positionMs)
                    null
                }
            }
        if (active == _state.value.segment) return
        _state.update {
            it.copy(
                segment = active,
                skipSegmentLabel =
                    when (active?.type) {
                        SegmentType.OUTRO -> PlayerLocalR.string.player_controls_skip_outro
                        SegmentType.RECAP -> PlayerLocalR.string.player_controls_skip_recap
                        SegmentType.PREVIEW -> PlayerLocalR.string.player_controls_skip_preview
                        SegmentType.COMMERCIAL ->
                            PlayerLocalR.string.player_controls_skip_commercial
                        SegmentType.INTRO -> PlayerLocalR.string.player_controls_skip_intro
                        else -> PlayerLocalR.string.player_controls_skip_unknown
                    },
            )
        }
    }

    private fun canRetry(): Boolean =
        lastRequest != null || _state.value.nowPlaying != null || lastPlaying != null

    /** The settings or the server may have changed since the state was last shown. */
    fun refreshAvailability() {
        val availability = sessionManager.availability
        if (availability != _state.value.availability) {
            _state.update { it.copy(availability = availability) }
        }
    }

    /** The device sheet is on screen: look for receivers, for a while. */
    fun startDiscovery() {
        refreshAvailability()
        if (!sessionManager.isSupported) return
        sessionManager.updateDiscovery(activeScan = true)
        _state.update { it.copy(discovery = CastDiscovery.SEARCHING) }
        discoveryJob?.cancel()
        discoveryJob = viewModelScope.launch {
            delay(SEARCH_MILLIS)
            _state.update { it.copy(discovery = CastDiscovery.DONE) }
        }
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        if (sessionManager.isSupported) sessionManager.updateDiscovery(activeScan = false)
        _state.update { it.copy(discovery = CastDiscovery.IDLE, connectFailedDevice = null) }
    }

    fun connect(device: Device) {
        connectingTo = device.name
        lastDeviceName = device.name
        _state.update { it.copy(connectFailedDevice = null) }
        sessionManager.connect(device)
    }

    fun disconnect() {
        userDisconnected = true
        sessionManager.disconnect()
    }

    /**
     * Plays the item on the connected receiver, with the rest of its playlist behind it. Returns
     * `false` when there is no receiver, and the caller plays the item on the device.
     */
    fun playItem(
        itemId: ItemId,
        kind: ItemKind,
        startFromBeginning: Boolean,
        mediaSourceId: MediaSourceId?,
        shuffle: Boolean = false,
    ): Boolean =
        play(itemId, kind, startFromBeginning, mediaSourceId, known = null, shuffle = shuffle)

    private fun play(
        itemId: ItemId,
        kind: ItemKind,
        startFromBeginning: Boolean,
        mediaSourceId: MediaSourceId?,
        known: CastNowPlaying?,
        shuffle: Boolean = false,
    ): Boolean {
        if (sessionManager.connectionState.value != CastConnectionState.CONNECTED) return false
        lastRequest = PlayRequest(itemId, kind, mediaSourceId, shuffle)
        lastPlaying = null
        _state.update {
            it.copy(
                playbackFailed = false,
                failedItem = null,
                finished = null,
                isStarting = true,
                startingItem = known,
            )
        }
        playerController.playItem(
            itemId,
            kind.serialName,
            startFromBeginning,
            mediaSourceId,
            shuffle,
        )
        return true
    }

    /** After a failure: the item that failed, from where the server has it. */
    fun retry() {
        val current = _state.value.nowPlaying ?: _state.value.failedItem
        val request = lastRequest
        when {
            current != null ->
                play(
                    current.itemId,
                    current.kind,
                    startFromBeginning = false,
                    mediaSourceId =
                        request?.mediaSourceId?.takeIf { request.itemId == current.itemId },
                    known = current,
                )
            request != null ->
                playItem(
                    request.itemId,
                    request.kind,
                    startFromBeginning = false,
                    mediaSourceId = request.mediaSourceId,
                    shuffle = request.shuffle,
                )
        }
    }

    fun playAgain() {
        val finished = _state.value.finished ?: return
        play(
            finished.itemId,
            finished.kind,
            startFromBeginning = true,
            mediaSourceId = null,
            known = finished,
        )
    }

    fun dismissFinished() {
        _state.update { it.copy(finished = null) }
    }

    fun togglePlayPause() {
        if (_state.value.player.status == CastPlaybackStatus.PLAYING) {
            playerController.pause()
        } else {
            playerController.play()
        }
    }

    fun seekTo(positionMs: Long) {
        segmentSkipper?.onUserSeek(positionMs)
        playerController.seekTo(positionMs)
    }

    fun scrubTo(target: CastSeekTarget, positionMs: Long) = scrubbing.scrubTo(target, positionMs)

    fun finishScrub(target: CastSeekTarget) = scrubbing.finishScrub(target, ::seekTo)

    fun cancelScrub(target: CastSeekTarget) = scrubbing.cancelScrub(target)

    override fun onCleared() {
        scrubbing.release()
        super.onCleared()
    }

    fun seekBy(deltaMs: Long) {
        val player = _state.value.player
        val target = player.currentPosition + deltaMs
        seekTo(if (player.duration > 0L) target.coerceIn(0L, player.duration) else target)
    }

    fun next() {
        playerController.seekToNext()
    }

    /** Back to the start of the item, or to the previous one from within its first seconds. */
    fun previous() {
        val player = _state.value.player
        if (player.currentPosition > RESTART_THRESHOLD_MILLIS || !player.hasPreviousItem) {
            seekTo(0L)
        } else {
            playerController.seekToPrevious()
        }
    }

    fun skipSegment() {
        _state.value.segment?.let { seekTo(it.endTicks) }
    }

    fun setVolume(volume: Float) {
        playerController.setVolume(volume)
    }

    fun setAudioTrack(track: Track) {
        playerController.setAudioTrack(track, _state.value.nowPlaying?.itemId)
    }

    fun setSubtitleTrack(track: Track?) {
        playerController.setSubtitleTrack(track)
    }

    companion object {
        /** How long the device sheet says it is searching before it says what it found. */
        const val SEARCH_MILLIS = 10_000L

        /** Previous restarts the item when it is further in than this. */
        const val RESTART_THRESHOLD_MILLIS = 5_000L
    }
}
