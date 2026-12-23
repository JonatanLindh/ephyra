package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId

sealed interface DownloaderAction {
    /**
     * [maxBitrate] = download quality cap in bits/sec, null for original quality. [sourceId] is the
     * version to download (#1294), null to leave the choice to the downloader.
     */
    data class Download(
        val item: Item,
        val maxBitrate: Int? = null,
        val sourceId: MediaSourceId? = null,
    ) : DownloaderAction

    data class DeleteDownload(val item: Item) : DownloaderAction

    data class CancelDownload(val item: Item) : DownloaderAction
}
