package dev.jdtech.jellyfin.domain.downloads.model

import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion

/**
 * Where one download stands in the queue (#970, ADR 0003). The stages and their transitions are the
 * table "The download state machine" in
 * `docs/architecture/adr/0003-playback-and-download-use-cases.md`;
 * [dev.jdtech.jellyfin.domain.downloads.rule.on] applies it. A download that is not in the queue
 * has no stage (null).
 *
 * The stage does not decide [dev.jdtech.jellyfin.domain.downloads.model.DownloadState], which is
 * read from the rows: a Queued download may be `NONE` or `DOWNLOADING`, and so may a Failed one.
 */
sealed interface DownloadStage {
    /** What the download itself is, carried through every stage. */
    val facts: DownloadFacts

    /** Whether the queue still has work to do for it, which keeps the pump running. */
    val isWork: Boolean
        get() = this is Queued || this is Running || this is Paused || this is Finalizing

    /**
     * Waits for a slot, for its auto-retry at [retryAt] or for the network. While the downloader
     * sets it up, [startAttemptId] names that start (#1003), so a start that lands after the
     * download was removed and queued again is told apart.
     */
    data class Queued(
        override val facts: DownloadFacts,
        /** Epoch milliseconds before which it does not start, or null. */
        val retryAt: Long? = null,
        /** Held back because the device has no network (#530). */
        val waitingForNetwork: Boolean = false,
        val startAttemptId: Long? = null,
    ) : DownloadStage {
        val starting: Boolean
            get() = startAttemptId != null
    }

    /** The engine transfers. */
    data class Running(override val facts: DownloadFacts, val transfer: Transfer) : DownloadStage

    /** The engine stopped for a network the settings forbid. It keeps its slot. */
    data class Paused(override val facts: DownloadFacts, val transfer: Transfer) : DownloadStage

    /**
     * The engine finished and the downloader renames the file and writes the rows. No screen sees
     * this stage today: it lasts until the poll that saw the engine succeed publishes.
     */
    data class Finalizing(override val facts: DownloadFacts, val transfer: Transfer) : DownloadStage

    /**
     * Finished in this process. A download finished in an earlier one is not in the queue at all.
     */
    data class Finished(override val facts: DownloadFacts, val transfer: Transfer) : DownloadStage

    /**
     * Waits for the user's Retry or, when [resumesWhenServerReturns], for the server to answer
     * again (#912). The flag is decided where the download failed, not derived from [reason].
     */
    data class Failed(
        override val facts: DownloadFacts,
        /** Why, for the screens; null when there is nothing to say (an engine failure). */
        val reason: DownloadFailure?,
        val resumesWhenServerReturns: Boolean,
        /** The transfer it failed in, or null when it failed to start. */
        val transfer: Transfer? = null,
    ) : DownloadStage
}

/** The facts of one download, the same in every stage. */
data class DownloadFacts(
    val itemId: ItemId,
    /** The quality asked for, in bits per second, or null for the original. */
    val maxBitrate: Int?,
    /** Queued by Smart Downloads, which may then remove it once the episode is played. */
    val smartQueued: Boolean,
    /** When it was queued, in epoch milliseconds. The queue sorts by it. */
    val addedAt: Long,
    /** How many auto-retries it has had since it was queued. */
    val retryCount: Int = 0,
    /** The version asked for (#1294), or null when none was named and the downloader picks one. */
    val sourceId: MediaSourceId? = null,
    /**
     * What the version should be like when none is named (#1309): the choice of the series, handed
     * to the queue by a caller that knows it. Null leaves it to the downloader, which looks up the
     * series' nearest earlier download when this one starts.
     */
    val like: EarlierVersion? = null,
)

/** One run of the engine for a download. */
data class Transfer(
    val downloadId: Long,
    /** When the engine started it, in epoch milliseconds. */
    val startedAt: Long,
    /** The server transcodes it, so its size is not known up front. */
    val isTranscode: Boolean,
    val progress: TransferProgress = TransferProgress(),
)

/** What the engine reported last, as the screens show it. */
data class TransferProgress(
    /** 0 to 100. */
    val percent: Int = 0,
    /** -1 when unknown. */
    val bytesDownloaded: Long = -1L,
    /** -1 when unknown. */
    val totalBytes: Long = -1L,
    /** [totalBytes] is an estimate, for a transcode. */
    val totalBytesEstimated: Boolean = false,
    /** A moving average, 0 when not known yet. */
    val bytesPerSecond: Long = 0L,
)
