package dev.jdtech.jellyfin.application.downloads.port

import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFacts
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion

/**
 * Stores the rows of a download, starts the engine, finalizes and deletes. `DownloadQueue` is its
 * main caller and `DownloaderImpl` implements it, both in `downloads` (#970, ADR 0003 step 5). It
 * answers in our own types: a start is a [DownloadStart], the engine's state an [EngineStatus]. The
 * caller makes the words for a failure.
 */
interface Downloader : DownloadDeleter {
    /**
     * [maxBitrate] (bits/sec) is the user-selected download quality cap — files above it get a
     * progressive server-side transcode down to the cap, files below it download as the original.
     * Null = original quality. When resuming an existing partial, the cap the partial was started
     * with (persisted on the source row) wins over this parameter. [smartQueued] marks the download
     * as queued by Smart Downloads, which lets it remove the download later; it is stored on the
     * new source row. [resumeDownloadId] names the partial download to resume when the item has
     * more than one (#1109); without it, or when no partial has that id, the item's first partial
     * on the current server is resumed. [sourceId] is the version to download (#1294); a start that
     * names one the server no longer has fails with `DownloadFailure.VersionGone`. Without it the
     * downloader picks: the default version, or under a cap one that fits (`downloadSource`).
     * [like] is what a download that names no version should be like (#1309): it is compared with
     * the item's versions here, at the start, and kept with the download. Without it an episode is
     * compared with the series' nearest earlier download. It says nothing when [sourceId] is given.
     */
    suspend fun downloadItem(
        item: Item,
        storageIndex: Int = 0,
        maxBitrate: Int? = null,
        smartQueued: Boolean = false,
        resumeDownloadId: Long? = null,
        sourceId: MediaSourceId? = null,
        like: EarlierVersion? = null,
    ): DownloadStart

    suspend fun cancelDownload(item: Item, downloadId: Long)

    /**
     * Restarts any still-incomplete external subtitle/media-stream downloads for [item]'s
     * in-progress source whose engine task has failed or gone missing. Unlike the main video
     * download, these sidecar downloads have no retry/backoff of their own — a transient failure
     * otherwise permanently drops that subtitle track with no recovery. Cheap no-op when there is
     * nothing incomplete, so safe to call periodically. With [downloadId], the partial of that
     * download, as an item can have two after a restore (#1118); without it, the item's first.
     */
    suspend fun retryFailedMediaStreams(item: Item, downloadId: Long? = null)

    override suspend fun deleteItem(item: Item, source: ItemSource)

    /** Snapshot from the OkHttp download engine for a single download id. */
    data class Progress(
        /** What the engine does with the download. */
        val status: EngineStatus,
        /** Progress percentage 0..100, or -1 if unknown. */
        val progress: Int,
        /** Bytes downloaded so far, or -1 if unknown. */
        val bytesDownloaded: Long,
        /** Total bytes for the download, or -1 if unknown. */
        val totalBytes: Long,
        /** The HTTP status the server failed the download with, or null (#383). */
        val httpStatus: Int? = null,
    )

    suspend fun getProgress(downloadId: Long?): Progress

    /**
     * Batched progress lookup from the OkHttp download engine. Missing ids are returned with a
     * FAILED status (the engine has no record for them).
     */
    suspend fun getProgress(downloadIds: List<Long>): Map<Long, Progress>

    /** An in-flight download restored from the DB after process death. */
    data class ActiveDownload(
        val item: Item,
        val downloadId: Long,
        /** Quality cap the download was started with; null = original quality. */
        val maxBitrate: Int?,
        /** True when Smart Downloads queued it, so it stays removable by Smart Downloads. */
        val smartQueued: Boolean,
        /**
         * What it was meant to be like, from its source row (#1326): a start that has to pick a
         * version again, because the partial's own is gone, then still compares with the choice.
         */
        val like: EarlierVersion? = null,
    )

    /** A persisted queued-but-not-started download. */
    data class PendingDownload(
        val item: Item,
        /** Timestamp the item was originally queued (ms since epoch). */
        val addedAt: Long,
        /** Quality cap chosen when the item was queued; null = original quality. */
        val maxBitrate: Int?,
        /** True when Smart Downloads queued it, so it stays removable by Smart Downloads. */
        val smartQueued: Boolean,
        /** The version asked for when it was queued (#1294); null when none was named. */
        val sourceId: MediaSourceId? = null,
        /** What the version should be like when none is named (#1309). */
        val like: EarlierVersion? = null,
    ) {
        /** The row of a queued download with [facts]. */
        constructor(
            item: Item,
            facts: DownloadFacts,
        ) : this(
            item,
            facts.addedAt,
            facts.maxBitrate,
            facts.smartQueued,
            facts.sourceId,
            facts.like,
        )

        /** What the queue is told when this row is found at process start (row 30). */
        fun restoredEvent() =
            DownloadEvent.RestoredPending(
                item.id,
                maxBitrate,
                smartQueued,
                addedAt,
                sourceId,
                like,
            )
    }

    /**
     * Returns every in-flight download known to the DB. Used on app startup to re-attach the queue
     * to partial downloads that survived process death. The engine (OkHttp) does not persist across
     * processes, so these entries are restored as Pending and resumed via Range request on the next
     * pump cycle. A download that was renamed to its final name when the app stopped, before its
     * row was updated, is finalized instead (#848) and not returned.
     */
    suspend fun getActiveDownloads(): List<ActiveDownload>

    /** Persists a pending entry with its queue timestamp for process restarts. */
    suspend fun savePendingDownload(pending: PendingDownload)

    /** Removes a persisted pending entry (on start/remove/retry). */
    suspend fun removePendingDownload(itemId: ItemId)

    /**
     * Returns previously queued but not-yet-started items with the timestamp they were originally
     * added and the quality they were queued at.
     *
     * If an item cannot be resolved (server unreachable, item deleted), the row is **kept** for
     * retry on the next app start. Rows are only deleted when their [itemKind] is unrecognized, or
     * when the row was last saved over 30 days ago and still cannot be resolved (indicating the
     * item was likely permanently deleted server-side).
     */
    suspend fun getPendingDownloads(): List<PendingDownload>

    /**
     * Drops DB rows and on-disk files whose state no longer matches reality:
     * - completed sources whose file has been deleted externally
     * - active .download sources whose engine task is gone and file is missing
     * - orphan .download files not referenced by any DB source row
     * - finished files, image and trickplay folders no row refers to, once they are a day old (a
     *   database reset, #379), and empty download folders
     *
     * Runs once a day (OrphanSweepWorker).
     */
    suspend fun sweepOrphans()

    /**
     * Promotes a finished download from `<path>.download` to `<path>` and updates the DB source
     * path so the Library tab can find it. Idempotent — safe to call from both the pump and the
     * broadcast receiver, in either order. Returns true if the source is in a finalized state after
     * the call (already finalized, or just finalized successfully). On false (#848) the finished
     * `.download` file and its row are kept, so a retry can finalize it again.
     */
    suspend fun finalizeDownload(downloadId: Long): Boolean

    /**
     * CE (#573): renames the external subtitles of finished downloads that still have their
     * `.download` name, and updates their rows. Builds before #573 never finalized them. A subtitle
     * whose transfer the engine still runs, or reports failed, is left alone. Runs at every start
     * (DownloadQueue.restoreAll) and before the orphan sweep.
     */
    suspend fun finalizeFinishedMediaStreams()
}
