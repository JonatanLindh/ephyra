package dev.jdtech.jellyfin.application.downloads.port

import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure-Kotlin text carried by a failed [DownloadEntry] across the port boundary without pulling
 * Android or Compose `UiText` into `application` (rule R19).
 */
sealed interface DownloadText {
    data class Dynamic(val value: String) : DownloadText

    class Resource(val resId: Int, vararg val args: Any) : DownloadText {
        override fun equals(other: Any?): Boolean =
            this === other ||
                (other is Resource && resId == other.resId && args.contentEquals(other.args))

        override fun hashCode(): Int = 31 * resId + args.contentHashCode()
    }
}

/**
 * One download as the screens see it: the view of its stage (#970, ADR 0003 step 7) and the numbers
 * they show. The numbers are the engine's last report; a queued download keeps its byte counts from
 * before and shows no percentage or speed.
 */
data class DownloadEntry(
    val item: Item,
    val stage: DownloadStageView,
    /** The words for why a [DownloadStageView.FAILED] download failed, or null. */
    val failure: DownloadText? = null,
    /** The engine's id of the transfer, or null while queued or when it failed to start. */
    val downloadId: Long? = null,
    /** 0 to 100. */
    val progress: Int = 0,
    val bytesDownloaded: Long = -1L,
    val totalBytes: Long = -1L,
    val totalBytesEstimated: Boolean = false,
    val isTranscode: Boolean = false,
    val bytesPerSecond: Long = 0L,
) {
    val id: ItemId
        get() = item.id
}

/**
 * Port over the in-process download queue for shared ViewModels in `core` and `modes/film`.
 * Implemented by `DownloadQueue` in `downloads`; bound to [None] on TV where downloads do not exist
 * (TV ADR 0007).
 */
interface DownloadQueuePort {
    val queueEntries: StateFlow<List<DownloadEntry>>

    /**
     * [sourceId] is the version to download (#1294), or null to leave the choice to the rule.
     * [like] is what the version should be like when none is named (#1309): the queue keeps it with
     * the download, and the downloader compares it with the item's versions when it starts.
     */
    suspend fun enqueue(
        item: Item,
        maxBitrate: Int? = null,
        smartQueued: Boolean = false,
        sourceId: MediaSourceId? = null,
        like: EarlierVersion? = null,
    )

    suspend fun enqueueAll(items: List<Item>, maxBitrate: Int? = null)

    fun remove(id: ItemId)

    fun retry(id: ItemId)

    suspend fun restore(item: Item, downloadId: Long)

    object None : DownloadQueuePort {
        override val queueEntries: StateFlow<List<DownloadEntry>> = MutableStateFlow(emptyList())

        override suspend fun enqueue(
            item: Item,
            maxBitrate: Int?,
            smartQueued: Boolean,
            sourceId: MediaSourceId?,
            like: EarlierVersion?,
        ) = Unit

        override suspend fun enqueueAll(items: List<Item>, maxBitrate: Int?) = Unit

        override fun remove(id: ItemId) = Unit

        override fun retry(id: ItemId) = Unit

        override suspend fun restore(item: Item, downloadId: Long) = Unit
    }
}
