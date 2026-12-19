package dev.jdtech.jellyfin.application.settings.port

import dev.jdtech.jellyfin.domain.playback.model.AutoPlayNextSetting
import dev.jdtech.jellyfin.domain.playback.model.QualityNetwork

/**
 * #969: what the player reads of the user's player settings, and the streaming cap its quality
 * picker stores. Every member is read again on each call; a caller that wants a value for a whole
 * player session reads it once and keeps it. `core` implements it over the saved preferences.
 */
interface PlayerSettings {
    /** The engine to play with: `exoplayer` or `mpv`. */
    val backend: String

    /** Whether playback goes on in the background, with a media notification. */
    val backgroundAudio: Boolean

    /** "Play next episode automatically". */
    val autoPlayNext: AutoPlayNextSetting

    /**
     * CE (#1222): whether the "Up next" card shows at the end of an episode. Off, the episode plays
     * to its end and [autoPlayNext] alone decides what comes after.
     */
    val upNextCard: Boolean

    /** Whether the player loads the trickplay images. */
    val trickplay: Boolean

    /** Whether the TV switches the display's refresh rate to the video's frame rate. */
    val matchRefreshRate: Boolean

    /** Whether ExoPlayer direct-plays the Dolby Vision profiles the device says it supports. */
    val directPlayDolbyVision: Boolean

    /**
     * CE (#834): the audio language the user prefers, as the settings store it ("nld"), or null.
     * Null too when the user prefers each item's original language ([preferOriginalAudioLanguage]).
     */
    val preferredAudioLanguage: String?

    /** CE (#1215): whether each item starts in its original language ("Original language"). */
    val preferOriginalAudioLanguage: Boolean

    /** CE (#837): the streaming cap stored for [network], in bits per second. 0 is the original. */
    fun maxBitrate(network: QualityNetwork): Int

    /** CE (#837): stores [bitrate] as the streaming cap for [network]. */
    fun setMaxBitrate(network: QualityNetwork, bitrate: Int)
}
