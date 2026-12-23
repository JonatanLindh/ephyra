package dev.jdtech.jellyfin.application.downloads.port

import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure

/** What [Downloader.downloadItem] did: started the download, or why it could not. */
sealed interface DownloadStart {
    /**
     * The engine runs the download as [downloadId], a fresh one or a resumed partial. [transcoded]
     * is whether the server converts the version it took (#1294: a capped download of a version
     * that fits is the file itself); null when the downloader does not say, and the caller then
     * guesses from the cap.
     */
    data class Started(val downloadId: Long, val transcoded: Boolean? = null) : DownloadStart

    /**
     * The download did not start, for [reason]. The words for it are made outside `application`
     * (`DownloadTexts` in `downloads`).
     */
    data class Failed(val reason: DownloadFailure) : DownloadStart
}
