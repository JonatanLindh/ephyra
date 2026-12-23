package dev.jdtech.jellyfin.utils.download

import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.downloads.R as DownloadsR
import dev.jdtech.jellyfin.models.UiText

/**
 * The words the queue shows for [reason] (#970, ADR 0003 step 5). The downloader gives a reason,
 * not a text, so the words are made here. [fileSize] formats a number of bytes for the user.
 */
fun DownloadTexts.failureText(reason: DownloadFailure, fileSize: (Long) -> String): UiText =
    when (reason) {
        is DownloadFailure.NotEnoughStorage ->
            notEnoughStorage(fileSize(reason.neededBytes), fileSize(reason.availableBytes))
        DownloadFailure.StorageUnavailable -> storageUnavailable()
        DownloadFailure.NoSources ->
            UiText.StringResource(DownloadsR.string.download_error_no_sources)
        DownloadFailure.VersionGone ->
            UiText.StringResource(DownloadsR.string.ce_download_error_version_gone)
        is DownloadFailure.StartError -> startError(reason.error)
        // #383: the server answered with an HTTP error.
        is DownloadFailure.ServerRefused ->
            UiText.StringResource(DownloadsR.string.ce_download_error_server, reason.httpStatus)
        DownloadFailure.DownloadingError -> downloadingError()
    }
