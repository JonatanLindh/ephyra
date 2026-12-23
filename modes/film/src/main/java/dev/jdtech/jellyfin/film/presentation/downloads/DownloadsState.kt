package dev.jdtech.jellyfin.film.presentation.downloads

import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFiles
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.domain.downloads.rule.resolutionLabel
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText

data class ActiveDownload(
    val item: Item,
    val progress: DownloadProgress,
    val downloadId: Long?,
    /** Bytes downloaded so far, or -1 if unknown. */
    val bytesDownloaded: Long = -1L,
    /** Total bytes for the download, or -1 if unknown. */
    val totalBytes: Long = -1L,
    /** True when [totalBytes] is an estimate (a transcode of unknown length). */
    val totalBytesEstimated: Boolean = false,
    /** True when the server is transcoding this download (e.g. Dolby Vision). */
    val isTranscode: Boolean = false,
    /** Transfer rate in bytes/sec, or 0 if not yet computed. */
    val bytesPerSecond: Long = 0L,
    /** User-facing failure reason, only set when progress.stage == FAILED. */
    val errorText: UiText? = null,
)

/**
 * CE (#546): what the Downloads header counts. [active] is everything still on its way (queued,
 * downloading, waiting for the network, or just finished), [failed] the downloads that wait for
 * Retry.
 */
data class QueueCounts(val active: Int, val failed: Int)

fun List<ActiveDownload>.queueCounts(): QueueCounts {
    val failed = count { it.progress.stage == DownloadStageView.FAILED }
    return QueueCounts(active = size - failed, failed = failed)
}

enum class DownloadSortOrder {
    NAME,
    DATE,
    SIZE,
}

/**
 * CE (#1294, ADR 0004 decision 7): which version a download took: its [resolution] ("1080p") and
 * whether the server [converted] it. A download can be picked without asking (Smart Downloads, a
 * season, a quality set in Settings), and this is where the pick is seen.
 */
data class DownloadedVersion(val resolution: String, val converted: Boolean)

/** #1294: the version each finished download among [this] took. Older rows say nothing. */
internal fun List<StoredSource>.downloadedVersions(): Map<ItemId, DownloadedVersion> = filter {
    !DownloadFiles.isPartial(it.path)
}
    .mapNotNull { source ->
        source.height?.let {
            source.itemId to DownloadedVersion(resolutionLabel(it), source.transcoded == true)
        }
    }
    .toMap()

data class DownloadsState(
    val queueItems: List<ActiveDownload> = emptyList(),
    val sortOrder: DownloadSortOrder = DownloadSortOrder.DATE,
    val sections: List<CollectionSection> = emptyList(),
    val itemSizes: Map<ItemId, Long> = emptyMap(),
    /** #1294: the version taken, per movie and episode id. Absent for older downloads. */
    val versions: Map<ItemId, DownloadedVersion> = emptyMap(),
    /** Number of downloaded episodes per show id. */
    val episodeCounts: Map<ItemId, Int> = emptyMap(),
    /**
     * Bytes taken by the downloads of each section ([CollectionSection.id]), for the storage bar
     * segments. CE (#1076): one per kind, music videos and home videos included.
     */
    val sectionBytes: Map<Int, Long> = emptyMap(),
    val storageUsedBytes: Long = 0L,
    val storageFreeBytes: Long = 0L,
    /** Size of the volume downloads are stored on, or 0 if unknown. */
    val storageTotalBytes: Long = 0L,
    val storageIsExternal: Boolean = false,
    val isLoading: Boolean = false,
    val error: Exception? = null,
    /**
     * CE (#866): the user whose played state and progress [sections] carry. The downloads are the
     * same for every user of the server, their user data is not. Null before the first load, or
     * when unknown.
     */
    val userId: UserId? = null,
) {
    /**
     * CE (#866): what the screen may show while [userId] is signed in: the queue and the storage,
     * which belong to no user, but none of the downloaded items with another user's played state
     * and progress, only a loading list until the new user's arrive. Null [userId] (no session at
     * hand, as in previews) shows everything.
     */
    fun shownTo(userId: UserId?): DownloadsState =
        if (userId == null || this.userId == null || this.userId == userId) {
            this
        } else {
            copy(sections = emptyList(), isLoading = true, error = null, userId = userId)
        }
}
