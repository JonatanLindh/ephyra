package dev.jdtech.jellyfin.domain.downloads.model

import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion

/**
 * What happens to one download: the user's actions, what the downloader and the engine report, the
 * network, the server and the restore at process start. The row numbers are those of the table in
 * ADR 0003.
 */
sealed interface DownloadEvent {
    /**
     * The download is asked for (rows 1 to 4). `enqueueAll` sends one per item, each with its own
     * time, so they keep their order. [sourceId] is the version asked for, null when none was named
     * (#1294). [like] is what the version should be like when none is named (#1309).
     */
    data class Enqueue(
        val itemId: ItemId,
        val maxBitrate: Int?,
        val smartQueued: Boolean,
        val sourceId: MediaSourceId? = null,
        val like: EarlierVersion? = null,
    ) : DownloadEvent

    /**
     * The queue picked it to start, as attempt [attemptId] (row 5). Whether the device is online
     * and a slot is free is the queue's choice, made before it sends this.
     */
    data class Start(val attemptId: Long) : DownloadEvent

    /** The downloader set attempt [attemptId] up as [downloadId] (rows 6 to 8). */
    data class Started(val attemptId: Long, val downloadId: Long, val isTranscode: Boolean) :
        DownloadEvent

    /**
     * The downloader could not set attempt [attemptId] up (rows 9 and 10). [online] is read after
     * the attempt. [reason] is the downloader's, or [DownloadFailure.DownloadingError] when it
     * threw; null when it gave none.
     */
    data class StartFailed(val attemptId: Long, val reason: DownloadFailure?, val online: Boolean) :
        DownloadEvent

    /** The device went on or off line (row 11). */
    data class NetworkChanged(val online: Boolean) : DownloadEvent

    /** The engine paused [downloadId] for a network the settings forbid (row 12). */
    data class EnginePaused(val downloadId: Long, val progress: TransferProgress) : DownloadEvent

    /** The engine runs [downloadId], or waits to (row 13). */
    data class EngineRunning(val downloadId: Long, val progress: TransferProgress) : DownloadEvent

    /** The engine's numbers for [downloadId], its status unchanged (row 14). */
    data class EngineProgress(val downloadId: Long, val progress: TransferProgress) : DownloadEvent

    /** The engine has no task for [downloadId] (row 15). */
    data class EngineLost(val downloadId: Long) : DownloadEvent

    /** The engine wrote all of [downloadId] (row 16). */
    data class EngineSucceeded(val downloadId: Long, val progress: TransferProgress) : DownloadEvent

    /**
     * The engine gave up on [downloadId], with the server's [httpStatus] if it had one (rows 19 to
     * 21).
     */
    data class EngineFailed(
        val downloadId: Long,
        val httpStatus: Int?,
        val progress: TransferProgress,
    ) : DownloadEvent

    /** The downloader renamed the file of [downloadId] and wrote its rows (row 17). */
    data class Finalized(val downloadId: Long) : DownloadEvent

    /** The finalize of [downloadId] returned false or threw (row 18). */
    data class FinalizeFailed(val downloadId: Long) : DownloadEvent

    /** The user pressed Retry (row 23). */
    data object Retry : DownloadEvent

    /** The server was found to answer again (rows 24 and 25, #912). */
    data object ServerConfirmed : DownloadEvent

    /**
     * Sent after a poll that left a download failed for good (row 22): the server was last
     * confirmed at [confirmedAt] (null if never), and the poll began at [polledAt], both on a
     * monotonic clock. A confirmation from after the poll began found the download still running,
     * so it counts now.
     */
    data class ServerConfirmedDuringPoll(val polledAt: Long, val confirmedAt: Long?) : DownloadEvent

    /** The user removed the download (rows 26 to 28). */
    data object Remove : DownloadEvent

    /** The user cleared the finished downloads from the list (row 28). */
    data object ClearFinished : DownloadEvent

    /**
     * At process start, a partial row with no engine task whose item was found (row 29). Rows 31
     * and 32 never reach the machine: the downloader keeps or repairs those rows. [addedAt] places
     * the partial ahead of the restored pending rows in the queue.
     */
    data class RestoredPartial(
        val itemId: ItemId,
        val maxBitrate: Int?,
        val smartQueued: Boolean,
        val addedAt: Long,
        /** What the partial was meant to be like, from its source row (#1326). */
        val like: EarlierVersion? = null,
    ) : DownloadEvent

    /** At process start, a pending row whose item resolves (row 30). */
    data class RestoredPending(
        val itemId: ItemId,
        val maxBitrate: Int?,
        val smartQueued: Boolean,
        /** From the row, in epoch milliseconds. */
        val addedAt: Long,
        val sourceId: MediaSourceId? = null,
        val like: EarlierVersion? = null,
    ) : DownloadEvent

    /** A detail screen found [downloadId] still downloading and hands it to the queue (row 33). */
    data class Reattached(val itemId: ItemId, val downloadId: Long) : DownloadEvent
}
