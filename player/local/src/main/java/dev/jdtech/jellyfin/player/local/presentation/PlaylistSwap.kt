package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Replaces the player's playlist with new media items of the same items, at the same item and
 * position (the view model's `swapInQueue`).
 *
 * CE (#853): ExoPlayer reports the new playlist as a transition to the same item, from inside
 * `setMediaItems`. For new streams that transition owes the server a start (#870). For the same
 * streams with another subtitle file it owes nothing: the stream plays on, so [reportsTransition]
 * is false while that playlist goes in.
 *
 * Main thread only, like the player.
 */
internal class PlaylistSwap {
    private var reloadingSameStreams = false

    /** Whether a transition the player reports now goes to the playback reporter. */
    fun reportsTransition(): Boolean = !reloadingSameStreams

    /**
     * Puts [mediaItems] in [player] at its current item and position. [sameStreams]: the items play
     * the streams they did, with other subtitle files.
     */
    fun replace(player: Player, mediaItems: List<MediaItem>, sameStreams: Boolean) {
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        reloadingSameStreams = sameStreams
        try {
            player.setMediaItems(mediaItems, index, position)
        } finally {
            reloadingSameStreams = false
        }
    }
}
