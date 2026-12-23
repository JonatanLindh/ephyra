package dev.jdtech.jellyfin.domain.downloads.model

/**
 * Why a download failed, as the queue shows it today. The words are made outside `domain`, from
 * this value. A failure with nothing to say (an engine failure without an HTTP status) has no
 * reason at all: [DownloadStage.Failed.reason] is null.
 */
sealed interface DownloadFailure {
    /** The download does not fit on the storage. */
    data class NotEnoughStorage(val neededBytes: Long, val availableBytes: Long) : DownloadFailure

    /** No storage to download to is mounted. */
    data object StorageUnavailable : DownloadFailure

    /** The item has no source to download. */
    data object NoSources : DownloadFailure

    /** The version asked for is no longer on the server (#1294). */
    data object VersionGone : DownloadFailure

    /** The download could not start because of [error]. Its own message is never shown. */
    data class StartError(val error: Throwable) : DownloadFailure

    /** The server answered with an HTTP error (#383). */
    data class ServerRefused(val httpStatus: Int) : DownloadFailure

    /** A failure the user cannot act on: a finalize that failed, a start that threw. */
    data object DownloadingError : DownloadFailure
}
