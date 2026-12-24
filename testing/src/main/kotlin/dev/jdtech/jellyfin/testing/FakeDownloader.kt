package dev.jdtech.jellyfin.testing

import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.application.downloads.port.EngineStatus
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A [Downloader] a test sets by hand, for the download queue's tests (#970, ADR 0003 step 5). It
 * writes no file and no row: it answers what the test put in its fields and records every call. The
 * fields are safe to set and read from another thread, as the queue's coroutines do.
 *
 * A start answers [onStart] when set, else [startResult]. The engine reports [progressOf] for an id
 * that has an entry there, else [progress]; with [engineKnowsStartedIdsOnly], an id that no start
 * returned has no task, as after a restart. With [resumesRestoredPartials], a start of an item in
 * [active] resumes one of its restored downloads, as `DownloaderImpl` does: the one the start
 * names, else the first. Override a function for anything else.
 */
open class FakeDownloader : Downloader {
    /** One call of [downloadItem]: [sourceId] is null for the call that picks the first source. */
    data class StartCall(
        val item: Item,
        val sourceId: MediaSourceId?,
        val storageIndex: Int,
        val maxBitrate: Int?,
        val smartQueued: Boolean,
        val resumeDownloadId: Long? = null,
        val like: EarlierVersion? = null,
    )

    /** One call of [savePendingDownload]. */
    data class SavedPending(
        val itemId: ItemId,
        val addedAt: Long,
        val maxBitrate: Int?,
        val smartQueued: Boolean,
    )

    @Volatile var startResult: DownloadStart = DownloadStart.Started(FIRST_DOWNLOAD_ID)
    @Volatile var onStart: (suspend (StartCall) -> DownloadStart)? = null
    @Volatile var resumesRestoredPartials = false
    val starts = CopyOnWriteArrayList<StartCall>()

    @Volatile var progress: Downloader.Progress = RUNNING
    val progressOf = ConcurrentHashMap<Long, Downloader.Progress>()
    @Volatile var engineKnowsStartedIdsOnly = false
    /** The ids a start returned. */
    val startedIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    /** Runs at the start of every batched poll. */
    @Volatile var onPoll: suspend () -> Unit = {}

    @Volatile var finalize: suspend (downloadId: Long) -> Boolean = { true }
    val finalized = CopyOnWriteArrayList<Long>()

    @Volatile var active: List<Downloader.ActiveDownload> = emptyList()
    @Volatile var pending: List<Downloader.PendingDownload> = emptyList()

    val cancelled = CopyOnWriteArrayList<Pair<ItemId, Long>>()
    val deleted = CopyOnWriteArrayList<Pair<ItemId, MediaSourceId>>()
    val mediaStreamRetries = CopyOnWriteArrayList<ItemId>()

    /** Runs before a pending row is recorded. */
    @Volatile var onSavePending: suspend () -> Unit = {}
    val savedPending = CopyOnWriteArrayList<SavedPending>()
    val removedPending = CopyOnWriteArrayList<ItemId>()
    /** The pending rows as a store would hold them: saved and not removed since. */
    val persistedPending = ConcurrentHashMap<ItemId, SavedPending>()

    override suspend fun downloadItem(
        item: Item,
        storageIndex: Int,
        maxBitrate: Int?,
        smartQueued: Boolean,
        resumeDownloadId: Long?,
        sourceId: MediaSourceId?,
        like: EarlierVersion?,
    ): DownloadStart =
        start(
            StartCall(
                item,
                sourceId,
                storageIndex,
                maxBitrate,
                smartQueued,
                resumeDownloadId,
                like,
            ),
        )

    /** Records [call] and answers it. */
    protected open suspend fun start(call: StartCall): DownloadStart {
        starts.add(call)
        val result = onStart?.invoke(call) ?: resumed(call) ?: startResult
        if (result is DownloadStart.Started) startedIds.add(result.downloadId)
        return result
    }

    /** The restored download [call] resumes, with [resumesRestoredPartials]. */
    private fun resumed(call: StartCall): DownloadStart? {
        if (!resumesRestoredPartials) return null
        val ids = active.filter { it.item.id == call.item.id }.map { it.downloadId }
        val id = ids.firstOrNull { it == call.resumeDownloadId } ?: ids.firstOrNull()
        return id?.let { DownloadStart.Started(it) }
    }

    override suspend fun cancelDownload(item: Item, downloadId: Long) {
        cancelled.add(item.id to downloadId)
    }

    override suspend fun retryFailedMediaStreams(item: Item, downloadId: Long?) {
        mediaStreamRetries.add(item.id)
    }

    override suspend fun deleteItem(item: Item, source: ItemSource) {
        deleted.add(item.id to source.id)
    }

    override suspend fun getProgress(downloadId: Long?): Downloader.Progress =
        downloadId?.let(::progressFor) ?: NO_TASK

    override suspend fun getProgress(downloadIds: List<Long>): Map<Long, Downloader.Progress> {
        onPoll()
        return downloadIds.associateWith { progressFor(it) ?: NO_TASK }
    }

    /** What the engine reports for [downloadId], or null when it has no task for it. */
    protected open fun progressFor(downloadId: Long): Downloader.Progress? =
        if (engineKnowsStartedIdsOnly && downloadId !in startedIds) null
        else progressOf[downloadId] ?: progress

    override suspend fun getActiveDownloads(): List<Downloader.ActiveDownload> = active

    override suspend fun savePendingDownload(pending: Downloader.PendingDownload) {
        onSavePending()
        val saved =
            SavedPending(pending.item.id, pending.addedAt, pending.maxBitrate, pending.smartQueued)
        savedPending.add(saved)
        persistedPending[pending.item.id] = saved
    }

    override suspend fun removePendingDownload(itemId: ItemId) {
        removedPending.add(itemId)
        persistedPending.remove(itemId)
    }

    override suspend fun getPendingDownloads(): List<Downloader.PendingDownload> = pending

    override suspend fun sweepOrphans() = Unit

    override suspend fun finalizeDownload(downloadId: Long): Boolean {
        finalized.add(downloadId)
        return finalize(downloadId)
    }

    override suspend fun finalizeFinishedMediaStreams() = Unit

    companion object {
        /** The id [startResult] starts with until a test sets another. */
        const val FIRST_DOWNLOAD_ID = 1L

        /** A transfer that runs, at 0 bytes of an unknown size. */
        val RUNNING = Downloader.Progress(EngineStatus.RUNNING, 0, 0L, -1L)

        /** A transfer that is done, 10 bytes of 10. */
        val SUCCEEDED = Downloader.Progress(EngineStatus.SUCCEEDED, 100, 10L, 10L)

        /** A transfer the engine gave up on, with the server's [httpStatus] if any. */
        fun failed(httpStatus: Int? = null) =
            Downloader.Progress(EngineStatus.FAILED, -1, 0L, -1L, httpStatus)

        /** What [getProgress] reports for an id the engine has no task for. */
        val NO_TASK = Downloader.Progress(EngineStatus.FAILED, 0, -1L, -1L)
    }
}
