package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.player.local.DeviceSubtitleFiles
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitle
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleCopy
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleFailure
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleList
import dev.jdtech.jellyfin.player.local.domain.deviceSubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * CE (#853): the subtitle files the user loads from the device in the phone player, for the playing
 * item only. A new file is copied to the cache, the item is loaded again with it at the same
 * position ([reload]), and its track is selected once the player lists it (which changes the
 * tracks, so the sheets read them again). A device file is never remembered as the series' track
 * choice: the next episode has no such file.
 *
 * Not thread-safe: the view model uses it on the main thread.
 */
internal class DeviceSubtitleTracks(
    private val files: DeviceSubtitleFiles,
    private val player: Player,
    private val scope: CoroutineScope,
    /** The item the player is on. */
    private val currentItemId: () -> ItemId?,
    /** Loads the current item again at the same position, with its device files. */
    private val reload: () -> Unit,
    /** The file did not become a track. */
    private val failed: (DeviceSubtitleFailure) -> Unit,
) {
    private val list = DeviceSubtitleList()

    /** The file to select once the player lists it, and the item it belongs to. */
    private var pending: Pair<ItemId, DeviceSubtitle>? = null

    init {
        // Copies a player left behind when the process died.
        files.deleteAll()
    }

    /** The device files of [itemId], which its media item loads after its own subtitles. */
    fun of(itemId: ItemId): List<DeviceSubtitle> = list.of(itemId)

    /** Copies the document at [uri] and adds it to the playing item. */
    fun load(uri: String) {
        val itemId = currentItemId() ?: return
        scope.launch {
            when (val copy = files.copy(uri)) {
                is DeviceSubtitleCopy.Failed -> failed(copy.reason)
                is DeviceSubtitleCopy.Copied -> add(itemId, copy.subtitle)
            }
        }
    }

    private fun add(itemId: ItemId, subtitle: DeviceSubtitle) {
        // The player moved on while the file was read.
        if (currentItemId() != itemId) return files.delete(listOf(subtitle))
        when (val added = list.add(itemId, subtitle)) {
            DeviceSubtitleList.Added.New -> {
                pending = itemId to subtitle
                reload()
            }
            // The same content again: its track is there, so it is only selected.
            is DeviceSubtitleList.Added.Duplicate -> {
                if (added.existing.path != subtitle.path) files.delete(listOf(subtitle))
                pending = itemId to added.existing
                onTracks()
            }
        }
    }

    /** The player has another item: the files of any other are dropped and deleted. */
    fun keepOnly(itemId: ItemId?) {
        if (pending?.first != itemId) pending = null
        files.delete(list.keepOnly(itemId))
    }

    /** The player closes. */
    fun close() = keepOnly(null)

    /**
     * Before the playlist is loaded again (a quality switch): a device file that plays is selected
     * again once it is back, as the track choice of the item only covers its own tracks.
     */
    fun keepSelected() {
        if (pending != null) return
        val itemId = currentItemId() ?: return
        val selected = textGroups().indexOfFirst { it.isSelected }
        val position = positionOfTrack(itemId, selected) ?: return
        pending = itemId to list.of(itemId)[position]
    }

    /**
     * The tracks changed and the item's track choice is applied: selects the file waiting for its
     * track, once the player lists it.
     */
    fun onTracks() {
        val (itemId, subtitle) = pending ?: return
        if (currentItemId() != itemId) {
            pending = null
            return
        }
        val groups = textGroups()
        val names = list.of(itemId).map { it.name }
        val index = deviceSubtitleTrack(labels(groups), names, list.of(itemId).indexOf(subtitle))
        val group = index?.let { groups[it] } ?: return
        pending = null
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
    }

    /** Whether the track at [index] of [trackType] in the track list is a device file. */
    fun isDeviceTrack(trackType: @C.TrackType Int, index: Int): Boolean {
        if (trackType != C.TRACK_TYPE_TEXT || index < 0) return false
        val itemId = currentItemId() ?: return false
        return positionOfTrack(itemId, index) != null
    }

    /** Which device file of [itemId] the text track at [index] is, or null for none. */
    private fun positionOfTrack(itemId: ItemId, index: Int): Int? {
        if (index < 0) return null
        val files = list.of(itemId)
        val labels = labels(textGroups())
        val names = files.map { it.name }
        return files.indices.firstOrNull { deviceSubtitleTrack(labels, names, it) == index }
    }

    /** The text tracks as the track list counts them. */
    private fun textGroups(): List<Tracks.Group> =
        player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }

    private fun labels(groups: List<Tracks.Group>) = groups.map {
        it.mediaTrackGroup.getFormat(0).label
    }
}
