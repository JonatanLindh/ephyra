package dev.jdtech.jellyfin.player.local.mapping

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem

/**
 * The metadata of the item's `MediaItem`: what the media session shows (with [artworkUri]), and the
 * item's [PlayerItem.originalAudioLanguage] for [startAudioLanguage].
 */
fun PlayerItem.mediaMetadata(artworkUri: Uri?): MediaMetadata =
    MediaMetadata.Builder()
        .setTitle(name)
        .setArtist(seriesName)
        .setArtworkUri(artworkUri)
        .setExtras(
            originalAudioLanguage?.let { Bundle().apply { putString(START_AUDIO_LANGUAGE, it) } },
        )
        .build()

/**
 * CE (#1215): the audio language the item starts in when it is the item's own, with "Original
 * language" as the preferred audio language. mpv picks a forced subtitle file in that language, as
 * it does in the preferred language (#1134): the track selection parameters hold no language then.
 */
fun MediaItem.startAudioLanguage(): String? = mediaMetadata.extras?.getString(START_AUDIO_LANGUAGE)

private const val START_AUDIO_LANGUAGE = "ce.startAudioLanguage"
