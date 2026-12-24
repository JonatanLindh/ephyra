package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.CallDownloader
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.CancelDownload
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.CancelUnfinished
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.ClearSmartQueued
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.DeletePendingRow
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.Finalize
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.NotifyFailure
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.PublishDataChange
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEffect.SavePendingRow
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFacts
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Failed
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Finalizing
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Finished
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Paused
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Queued
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage.Running
import dev.jdtech.jellyfin.domain.downloads.model.Transfer
import dev.jdtech.jellyfin.domain.downloads.model.TransferProgress

/**
 * The outcome of one event: the new [stage] (null when the download leaves the queue) and the
 * [effects] to carry out, in order. A pair of stage and event that is not in the table is not
 * [legal]: the stage stays as it was and there are no effects, and the caller logs it.
 */
data class Transition(
    val stage: DownloadStage?,
    val effects: List<DownloadEffect> = emptyList(),
    val legal: Boolean = true,
)

/** How many times a download the engine failed is retried by itself (#560). */
const val MAX_AUTO_RETRIES = 3

/** The wait before auto-retry number `retryCount + 1`: 30 s, 2 min, then 10 min. */
fun retryBackoffMs(retryCount: Int): Long =
    RETRY_BACKOFF_MS[retryCount.coerceIn(0, RETRY_BACKOFF_MS.lastIndex)]

private val RETRY_BACKOFF_MS = longArrayOf(30_000L, 120_000L, 600_000L)

/**
 * An HTTP error that asking again won't change (#383): a 4xx, except 408 (timeout) and 429 (too
 * many requests). Those two and every 5xx are worth retrying later.
 */
fun isPermanentHttpFailure(httpStatus: Int): Boolean =
    httpStatus in 400..499 && httpStatus != 408 && httpStatus != 429

/**
 * The download state machine of ADR 0003 (#970): what [event] does to a download at this stage, one
 * branch per row of the table. [now] is the wall time in epoch milliseconds; it is compared with
 * stored times (`addedAt`, `retryAt`). Nothing here reads a clock or does I/O.
 */
fun DownloadStage?.on(event: DownloadEvent, now: Long): Transition =
    when (event) {
        is DownloadEvent.Enqueue -> enqueue(event, now)
        is DownloadEvent.Start -> start(event, now)
        is DownloadEvent.Started -> started(event, now)
        is DownloadEvent.StartFailed -> startFailed(event)
        is DownloadEvent.NetworkChanged ->
            // Row 11.
            if (this is Queued) Transition(copy(waitingForNetwork = !event.online)) else ignored()
        is DownloadEvent.EnginePaused -> enginePaused(event)
        is DownloadEvent.EngineRunning -> engineRunning(event)
        is DownloadEvent.EngineProgress -> engineProgress(event)
        // Row 15: as an engine failure without a status, with the numbers of no task.
        is DownloadEvent.EngineLost ->
            on(DownloadEvent.EngineFailed(event.downloadId, null, TransferProgress()), now)
        is DownloadEvent.EngineSucceeded -> engineSucceeded(event)
        is DownloadEvent.EngineFailed -> engineFailed(event, now)
        is DownloadEvent.Finalized -> finalized(event)
        is DownloadEvent.FinalizeFailed -> finalizeFailed(event)
        DownloadEvent.Retry ->
            // Row 23.
            if (this is Failed) requeued(now) else ignored()
        DownloadEvent.ServerConfirmed -> serverConfirmed()
        is DownloadEvent.ServerConfirmedDuringPoll -> serverConfirmedDuringPoll(event)
        DownloadEvent.Remove -> remove()
        DownloadEvent.ClearFinished ->
            // Row 28.
            if (this is Finished) Transition(null) else ignored()
        is DownloadEvent.RestoredPartial ->
            // Row 29.
            restored(
                DownloadFacts(
                    event.itemId,
                    event.maxBitrate,
                    event.smartQueued,
                    event.addedAt,
                    like = event.like,
                ),
            )
        is DownloadEvent.RestoredPending ->
            // Row 30.
            restored(
                DownloadFacts(
                    event.itemId,
                    event.maxBitrate,
                    event.smartQueued,
                    event.addedAt,
                    sourceId = event.sourceId,
                    like = event.like,
                ),
            )
        is DownloadEvent.Reattached -> reattached(event, now)
    }

private fun DownloadStage?.ignored() = Transition(this, legal = false)

/** A download that is Queued, Running, Paused or Finalizing: not ended. */
private val DownloadStage?.isLive: Boolean
    get() = this != null && this !is Failed && this !is Finished

/**
 * This stage with other [facts]: a claim by the user takes the Smart Downloads mark off (row 3).
 */
fun DownloadStage.withFacts(facts: DownloadFacts): DownloadStage =
    when (this) {
        is Queued -> copy(facts = facts)
        is Running -> copy(facts = facts)
        is Paused -> copy(facts = facts)
        is Finalizing -> copy(facts = facts)
        is Finished -> copy(facts = facts)
        is Failed -> copy(facts = facts)
    }

private fun DownloadStage?.enqueue(event: DownloadEvent.Enqueue, now: Long): Transition {
    // Rows 1 and 2: new, or afresh after a failure or a finish.
    if (this == null || this is Failed || this is Finished) {
        return Transition(
            Queued(
                DownloadFacts(
                    event.itemId,
                    event.maxBitrate,
                    event.smartQueued,
                    now,
                    sourceId = event.sourceId,
                    like = event.like,
                ),
            ),
            listOf(SavePendingRow),
        )
    }
    // Row 3: the user takes over a download Smart Downloads queued.
    if (facts.smartQueued && !event.smartQueued) {
        return Transition(withFacts(facts.copy(smartQueued = false)), listOf(ClearSmartQueued))
    }
    // Row 4.
    return Transition(this)
}

/** Row 5. */
private fun DownloadStage?.start(event: DownloadEvent.Start, now: Long): Transition =
    if (this is Queued && !starting && (retryAt == null || retryAt <= now)) {
        Transition(copy(startAttemptId = event.attemptId), listOf(CallDownloader(event.attemptId)))
    } else {
        ignored()
    }

private fun DownloadStage?.started(event: DownloadEvent.Started, now: Long): Transition =
    if (this is Queued && startAttemptId == event.attemptId) {
        // Row 6. The pending row goes only now that the downloader wrote a source row (#1002).
        Transition(
            Running(facts, Transfer(event.downloadId, startedAt = now, event.isTranscode)),
            listOf(DeletePendingRow),
        )
    } else {
        // Rows 7 and 8: the attempt is gone, removed and maybe queued again (#1003). Its download
        // belongs to no one, whatever the stage now.
        Transition(this, listOf(CancelDownload(event.downloadId)))
    }

private fun DownloadStage?.startFailed(event: DownloadEvent.StartFailed): Transition =
    when {
        this !is Queued || startAttemptId != event.attemptId -> ignored()
        // Row 9: no network, so not a failure of the download (#530); retries are not counted.
        !event.online ->
            Transition(
                copy(waitingForNetwork = true, startAttemptId = null),
                listOf(SavePendingRow),
            )
        // Row 10a (#1294, #1304): the server answered, and no longer has the version that was
        // named, or has no version of the item at all. Its return cures neither, so the download
        // waits for the user, and no pending row brings it back.
        event.reason == DownloadFailure.VersionGone || event.reason == DownloadFailure.NoSources ->
            Transition(
                Failed(facts, event.reason, resumesWhenServerReturns = false),
                listOf(DeletePendingRow),
            )
        // Row 10: most likely the server did not answer, so it goes on when the server is back
        // (#912), whatever the reason. The pending row was never deleted.
        else -> Transition(Failed(facts, event.reason, resumesWhenServerReturns = true))
    }

/** The transfer of a Running or Paused download whose engine task is [downloadId], or null. */
private fun DownloadStage?.activeTransfer(downloadId: Long): Transfer? =
    when (this) {
        is Running -> transfer
        is Paused -> transfer
        else -> null
    }?.takeIf { it.downloadId == downloadId }

/** The numbers of a stage change: the speed is cleared, as it would be stale. */
private fun TransferProgress.stopped() = copy(bytesPerSecond = 0L)

private fun DownloadStage?.enginePaused(event: DownloadEvent.EnginePaused): Transition {
    val transfer = activeTransfer(event.downloadId) ?: return ignored()
    return when (this) {
        // Row 12.
        is Running -> Transition(Paused(facts, transfer.copy(progress = event.progress.stopped())))
        // Still paused: a progress report, row 14.
        else -> engineProgress(DownloadEvent.EngineProgress(event.downloadId, event.progress))
    }
}

private fun DownloadStage?.engineRunning(event: DownloadEvent.EngineRunning): Transition {
    val transfer = activeTransfer(event.downloadId) ?: return ignored()
    return when (this) {
        // Row 13.
        is Paused -> Transition(Running(facts, transfer.copy(progress = event.progress.stopped())))
        // Still running: a progress report, row 14.
        else -> engineProgress(DownloadEvent.EngineProgress(event.downloadId, event.progress))
    }
}

/** Row 14. */
private fun DownloadStage?.engineProgress(event: DownloadEvent.EngineProgress): Transition {
    val transfer =
        activeTransfer(event.downloadId)?.copy(progress = event.progress) ?: return ignored()
    return when (this) {
        is Running -> Transition(copy(transfer = transfer))
        is Paused -> Transition(copy(transfer = transfer))
        else -> ignored()
    }
}

/** Row 16. */
private fun DownloadStage?.engineSucceeded(event: DownloadEvent.EngineSucceeded): Transition {
    val transfer = activeTransfer(event.downloadId) ?: return ignored()
    val done = event.progress.stopped().copy(percent = 100)
    return Transition(
        Finalizing(this!!.facts, transfer.copy(progress = done)),
        listOf(Finalize(event.downloadId)),
    )
}

/** Rows 19 to 21. */
private fun DownloadStage?.engineFailed(event: DownloadEvent.EngineFailed, now: Long): Transition {
    val transfer = activeTransfer(event.downloadId) ?: return ignored()
    val facts = this!!.facts
    val permanent = event.httpStatus?.let(::isPermanentHttpFailure) == true
    if (!permanent && facts.retryCount < MAX_AUTO_RETRIES) {
        // Row 19: waits for its retry, never shown as Failed in between (#560).
        return Transition(
            Queued(
                facts.copy(retryCount = facts.retryCount + 1),
                retryAt = now + retryBackoffMs(facts.retryCount),
            ),
            listOf(SavePendingRow),
        )
    }
    // Rows 20 and 21. Only a failure with nothing to say is taken for a server that did not answer
    // (#912). No pending row is saved here, also not for the flagged one.
    val reason = event.httpStatus?.let { DownloadFailure.ServerRefused(it) }
    return Transition(
        Failed(
            facts,
            reason,
            resumesWhenServerReturns = !permanent && reason == null,
            transfer.copy(progress = event.progress.stopped()),
        ),
        listOf(NotifyFailure),
    )
}

/** Row 17. */
private fun DownloadStage?.finalized(event: DownloadEvent.Finalized): Transition =
    if (this is Finalizing && transfer.downloadId == event.downloadId) {
        Transition(Finished(facts, transfer), listOf(PublishDataChange))
    } else {
        ignored()
    }

/**
 * Row 18 (#848): the transfer is done but the file is not where the item plays from. A local
 * failure such as a full disk does not go away by itself, so no auto-retry and no resume when the
 * server returns. The partial file and its row stay, for Retry.
 */
private fun DownloadStage?.finalizeFailed(event: DownloadEvent.FinalizeFailed): Transition =
    if (this is Finalizing && transfer.downloadId == event.downloadId) {
        Transition(
            Failed(
                facts,
                DownloadFailure.DownloadingError,
                resumesWhenServerReturns = false,
                transfer,
            ),
            listOf(NotifyFailure),
        )
    } else {
        ignored()
    }

/** Rows 23 and 24: manual Retry uses the current time; server recovery keeps the queue time. */
private fun Failed.requeued(addedAt: Long): Transition =
    Transition(Queued(facts.copy(addedAt = addedAt, retryCount = 0)), listOf(SavePendingRow))

private fun DownloadStage?.serverConfirmed(): Transition =
    when {
        // Row 24.
        this is Failed && resumesWhenServerReturns -> requeued(facts.addedAt)
        // Row 25.
        this is Failed -> Transition(this)
        else -> ignored()
    }

/** Row 22: a confirmation from after the poll began, applied as row 24. */
private fun DownloadStage?.serverConfirmedDuringPoll(
    event: DownloadEvent.ServerConfirmedDuringPoll,
): Transition {
    val confirmedAt = event.confirmedAt
    // A difference, as the clock is monotonic and may wrap.
    val afterPoll = confirmedAt != null && confirmedAt - event.polledAt >= 0
    return when {
        afterPoll -> serverConfirmed()
        this is Failed -> Transition(this)
        else -> ignored()
    }
}

/**
 * Rows 26 to 28. The queue drops the pending row on every remove, also of a finished download or of
 * one it does not hold. A remove while finalizing cancels too (row 27): the finalize's late result
 * finds no stage and is dropped.
 */
private fun DownloadStage?.remove(): Transition =
    when (this) {
        null,
        is Finished -> Transition(null, listOf(DeletePendingRow))
        else -> Transition(null, listOf(DeletePendingRow, CancelUnfinished(downloadId)))
    }

/** The engine task of this download, if it has one. */
private val DownloadStage.downloadId: Long?
    get() =
        when (this) {
            is Running -> transfer.downloadId
            is Paused -> transfer.downloadId
            is Finalizing -> transfer.downloadId
            is Finished -> transfer.downloadId
            is Failed -> transfer?.downloadId
            is Queued -> null
        }

/** Rows 29 and 30. An item the queue already holds is skipped, as its pending row is in row 29. */
private fun DownloadStage?.restored(facts: DownloadFacts): Transition =
    if (this == null) Transition(Queued(facts)) else Transition(this)

/**
 * Row 33: the detail screen of an item still downloading. It runs with no engine task, so the next
 * poll goes on by row 15. A live download is left alone.
 */
private fun DownloadStage?.reattached(event: DownloadEvent.Reattached, now: Long): Transition =
    if (isLive) {
        Transition(this)
    } else {
        Transition(
            Running(
                DownloadFacts(event.itemId, maxBitrate = null, smartQueued = false, addedAt = now),
                Transfer(event.downloadId, startedAt = now, isTranscode = false),
            ),
        )
    }
