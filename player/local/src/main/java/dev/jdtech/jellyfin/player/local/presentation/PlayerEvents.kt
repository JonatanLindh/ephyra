package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleFailure

/** What the player screens hear of [PlayerViewModel] once ([PlayerViewModel.eventsChannelFlow]). */
sealed interface PlayerEvents {
    data object NavigateBack : PlayerEvents

    data class IsPlayingChanged(val isPlaying: Boolean) : PlayerEvents

    /**
     * Playback failed. [nothingLoaded] is true when the player has no item at all, so nothing will
     * ever play: the phone player closes then (#374). With an item loaded, Play retries.
     * [waitingForNetwork]: the connection was lost and the player loads again by itself when it is
     * back (#450); the phone player shows that from [PlayerViewModel.UiState.waitingForNetwork]
     * instead of an error.
     */
    data class PlayerError(
        val error: PlaybackException,
        val nothingLoaded: Boolean,
        val waitingForNetwork: Boolean = false,
    ) : PlayerEvents {
        companion object {
            /** The item to start with could not be loaded ([failure] is null without an item). */
            fun startFailed(failure: Exception?) =
                PlayerError(
                    PlaybackException(
                        failure?.localizedMessage,
                        failure,
                        PlaybackException.ERROR_CODE_UNSPECIFIED,
                    ),
                    nothingLoaded = true,
                )

            /** The player reported [error] while on [currentMediaItem]. */
            fun fromPlayer(error: PlaybackException, currentMediaItem: MediaItem?) =
                PlayerError(error, nothingLoaded = currentMediaItem == null)
        }
    }

    /** CE (#298): the sleep timer paused playback. */
    data object SleepTimerFired : PlayerEvents

    /** CE (#853): a file picked on the device did not become a subtitle track, for [reason]. */
    data class DeviceSubtitleFailed(val reason: DeviceSubtitleFailure) : PlayerEvents
}
