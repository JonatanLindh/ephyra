package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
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
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.ClearFinished
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EngineFailed
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EngineLost
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EnginePaused
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EngineProgress
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EngineRunning
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.EngineSucceeded
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Enqueue
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.FinalizeFailed
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Finalized
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.NetworkChanged
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Reattached
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Remove
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.RestoredPartial
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.RestoredPending
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Retry
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.ServerConfirmed
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.ServerConfirmedDuringPoll
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Start
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.StartFailed
import dev.jdtech.jellyfin.domain.downloads.model.DownloadEvent.Started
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * #970: the download state machine, one test per row of the table in ADR 0003 (named by its
 * number), and every pair the table does not name. The queue's own tests pin the same rows against
 * `DownloadQueue` (`DownloadQueueCharacterisationTest` and the others the table names).
 *
 * Rows 31 and 32 have no test here: no event reaches the machine for them. The downloader keeps the
 * pending row of an item that does not resolve (`PendingDownloadRestoreTest`) and finishes a
 * finalize cut off by the stop (`DownloadFinalizeFailureTest`), and the queue never sees either.
 */
class DownloadTransitionTest {
    private val item = "item".toItemId()
    private val facts =
        DownloadFacts(item, maxBitrate = null, smartQueued = false, addedAt = 1_000L)
    private val transfer = Transfer(DOWNLOAD_ID, startedAt = 2_000L, isTranscode = false)
    private val numbers =
        TransferProgress(
            percent = 40,
            bytesDownloaded = 400L,
            totalBytes = 1_000L,
            totalBytesEstimated = true,
            bytesPerSecond = 25L,
        )

    private val queued = Queued(facts)
    private val starting = Queued(facts, startAttemptId = ATTEMPT)
    private val running = Running(facts, transfer)
    private val paused = Paused(facts, transfer)
    private val finalizing = Finalizing(facts, transfer.copy(progress = TransferProgress(100)))
    private val finished = Finished(facts, finalizing.transfer)
    private val flagged = Failed(facts, null, resumesWhenServerReturns = true, transfer)
    private val refused =
        Failed(
            facts,
            DownloadFailure.ServerRefused(404),
            resumesWhenServerReturns = false,
            transfer,
        )

    /** What a fresh queue entry of [item] queued at [NOW] is. */
    private fun requeued(from: DownloadFacts, addedAt: Long = from.addedAt) =
        Transition(Queued(from.copy(addedAt = addedAt, retryCount = 0)), listOf(SavePendingRow))

    @Test
    fun `an enqueue that names its version keeps it in the facts`() {
        val version = "version-1080p".toMediaSourceId()
        val event =
            DownloadEvent.Enqueue(
                "00000000-0000-0000-0000-000000001294".toItemId(),
                maxBitrate = null,
                smartQueued = false,
                version,
            )

        val queued = (null as DownloadStage?).on(event, now = 5L).stage

        assertEquals(version, queued?.facts?.sourceId)
    }

    @Test
    fun `a restored pending row keeps the version it names`() {
        val version = "version-1080p".toMediaSourceId()
        val event =
            DownloadEvent.RestoredPending(
                "00000000-0000-0000-0000-000000001294".toItemId(),
                maxBitrate = null,
                smartQueued = false,
                addedAt = 1L,
                sourceId = version,
            )

        val queued = (null as DownloadStage?).on(event, now = 5L).stage

        assertEquals(version, queued?.facts?.sourceId)
    }

    @Test
    fun `row 1, an enqueue queues the download now and saves its pending row`() {
        assertEquals(
            Transition(
                Queued(DownloadFacts(item, 2_000_000, smartQueued = true, addedAt = NOW)),
                listOf(SavePendingRow),
            ),
            null.on(Enqueue(item, 2_000_000, smartQueued = true), NOW),
        )
        // enqueueAll: one event per item, the time one apart, so they keep their order.
        val second = "second".toItemId()
        val times =
            listOf(item, second).mapIndexed { index, id ->
                null.on(Enqueue(id, null, false), NOW + index).stage!!.facts.addedAt
            }
        assertEquals(listOf(NOW, NOW + 1), times)
    }

    @Test
    fun `row 2, an enqueue of a failed or finished download queues it afresh`() {
        val used = facts.copy(maxBitrate = 1_000_000, retryCount = 2)
        for (stage in listOf(refused.copy(facts = used), finished.copy(facts = used))) {
            assertEquals(
                Transition(
                    Queued(DownloadFacts(item, 3_000_000, smartQueued = false, addedAt = NOW)),
                    listOf(SavePendingRow),
                ),
                stage.on(Enqueue(item, 3_000_000, smartQueued = false), NOW),
            )
        }
    }

    @Test
    fun `row 3, a user enqueue of a live smart download makes it the user's`() {
        val smart = facts.copy(smartQueued = true, maxBitrate = 1_000_000)
        for (stage in
            listOf(
                Queued(smart),
                Running(smart, transfer),
                Paused(smart, transfer),
                // Not in the table, which predates the stage: still a live download today.
                Finalizing(smart, transfer),
            )) {
            val result = stage.on(Enqueue(item, 3_000_000, smartQueued = false), NOW)
            // Only the mark changes: the quality stays.
            assertEquals(listOf(ClearSmartQueued), result.effects)
            assertEquals(stage.facts.copy(smartQueued = false), result.stage!!.facts)
            assertEquals(stage::class, result.stage::class)
        }
    }

    @Test
    fun `row 4, another enqueue of a live download changes nothing`() {
        val smart = facts.copy(smartQueued = true)
        for ((stage, smartQueued) in
            listOf(
                queued to false,
                running to true,
                paused to false,
                starting to false,
                Running(smart, transfer) to true,
            )) {
            assertEquals(Transition(stage), stage.on(Enqueue(item, 3_000_000, smartQueued), NOW))
        }
    }

    @Test
    fun `row 5, a start of a queued download calls the downloader with its attempt`() {
        for (stage in
            listOf(queued, Queued(facts, retryAt = NOW), Queued(facts, retryAt = NOW - 1))) {
            assertEquals(
                Transition(stage.copy(startAttemptId = ATTEMPT), listOf(CallDownloader(ATTEMPT))),
                stage.on(Start(ATTEMPT), NOW),
            )
        }
        // Not before its retry, and not twice.
        assertFalse(Queued(facts, retryAt = NOW + 1).on(Start(ATTEMPT), NOW).legal)
        assertFalse(starting.on(Start(ATTEMPT + 1), NOW).legal)
    }

    @Test
    fun `row 6, a start that succeeds runs the download and drops its pending row`() {
        val stage = starting.copy(facts = facts.copy(retryCount = 2), waitingForNetwork = true)
        assertEquals(
            Transition(
                Running(stage.facts, Transfer(DOWNLOAD_ID, startedAt = NOW, isTranscode = true)),
                listOf(DeletePendingRow),
            ),
            stage.on(Started(ATTEMPT, DOWNLOAD_ID, isTranscode = true), NOW),
        )
    }

    @Test
    fun `row 7, a start that lands after a remove cancels its download`() {
        assertEquals(
            Transition(null, listOf(CancelDownload(DOWNLOAD_ID))),
            null.on(Started(ATTEMPT, DOWNLOAD_ID, isTranscode = false), NOW),
        )
    }

    @Test
    fun `row 8, an old start that lands on a download queued again cancels only its own`() {
        // #1003: removed and queued again while the old start ran; the new entry may have started
        // an attempt of its own meanwhile.
        for (stage in listOf(queued, Queued(facts, startAttemptId = ATTEMPT + 1))) {
            assertEquals(
                Transition(stage, listOf(CancelDownload(DOWNLOAD_ID))),
                stage.on(Started(ATTEMPT, DOWNLOAD_ID, isTranscode = false), NOW),
            )
        }
    }

    @Test
    fun `row 9, a start that fails offline waits for the network without counting a retry`() {
        val stage = starting.copy(facts = facts.copy(retryCount = 1), retryAt = 500L)
        assertEquals(
            Transition(
                stage.copy(waitingForNetwork = true, startAttemptId = null),
                listOf(SavePendingRow),
            ),
            stage.on(StartFailed(ATTEMPT, DownloadFailure.DownloadingError, online = false), NOW),
        )
    }

    @Test
    fun `row 10a, a version that is gone waits for the user, not for the server`() {
        // Also an item the server has no version of at all (#1304).
        for (reason in listOf(DownloadFailure.VersionGone, DownloadFailure.NoSources)) {
            val gone = starting.on(StartFailed(ATTEMPT, reason, online = true), NOW)

            assertEquals(
                Transition(
                    Failed(facts, reason, resumesWhenServerReturns = false),
                    listOf(DeletePendingRow),
                ),
                gone,
            )
            // The server answering again starts nothing.
            assertEquals(gone.stage, gone.stage.on(ServerConfirmed, NOW).stage)
        }
    }

    @Test
    fun `row 10, a start that fails online fails, to go on when the server is back`() {
        // Whatever the reason, also a local one, and also without one (#912).
        for (reason in
            listOf(
                DownloadFailure.NotEnoughStorage(neededBytes = 10L, availableBytes = 5L),
                DownloadFailure.DownloadingError,
                null,
            )) {
            assertEquals(
                Transition(Failed(facts, reason, resumesWhenServerReturns = true)),
                starting.on(StartFailed(ATTEMPT, reason, online = true), NOW),
            )
        }
    }

    @Test
    fun `row 11, a queued download follows the network`() {
        assertEquals(
            Transition(queued.copy(waitingForNetwork = true)),
            queued.on(NetworkChanged(online = false), NOW),
        )
        val waiting = starting.copy(waitingForNetwork = true)
        assertEquals(Transition(starting), waiting.on(NetworkChanged(online = true), NOW))
    }

    @Test
    fun `row 12, the engine pauses a running download`() {
        assertEquals(
            Transition(Paused(facts, transfer.copy(progress = numbers.copy(bytesPerSecond = 0L)))),
            running.on(EnginePaused(DOWNLOAD_ID, numbers), NOW),
        )
    }

    @Test
    fun `row 13, the engine goes on with a paused download`() {
        assertEquals(
            Transition(Running(facts, transfer.copy(progress = numbers.copy(bytesPerSecond = 0L)))),
            paused.on(EngineRunning(DOWNLOAD_ID, numbers), NOW),
        )
    }

    @Test
    fun `row 14, progress keeps the stage and takes the engine's numbers`() {
        val withNumbers = transfer.copy(progress = numbers)
        assertEquals(
            Transition(Running(facts, withNumbers)),
            running.on(EngineProgress(DOWNLOAD_ID, numbers), NOW),
        )
        assertEquals(
            Transition(Paused(facts, withNumbers)),
            paused.on(EngineProgress(DOWNLOAD_ID, numbers), NOW),
        )
        // A status the stage already has is a progress report too.
        assertEquals(
            Transition(Running(facts, withNumbers)),
            running.on(EngineRunning(DOWNLOAD_ID, numbers), NOW),
        )
        assertEquals(
            Transition(Paused(facts, withNumbers)),
            paused.on(EnginePaused(DOWNLOAD_ID, numbers), NOW),
        )
    }

    @Test
    fun `row 15, an engine with no task for the download fails it without a status`() {
        assertEquals(
            running.on(EngineFailed(DOWNLOAD_ID, null, TransferProgress()), NOW),
            running.on(EngineLost(DOWNLOAD_ID), NOW),
        )
        val usedUp = Paused(facts.copy(retryCount = MAX_AUTO_RETRIES), transfer)
        assertEquals(
            Transition(
                Failed(
                    usedUp.facts,
                    null,
                    resumesWhenServerReturns = true,
                    transfer.copy(progress = TransferProgress()),
                ),
                listOf(NotifyFailure),
            ),
            usedUp.on(EngineLost(DOWNLOAD_ID), NOW),
        )
    }

    @Test
    fun `row 16, the engine's success finalizes the download`() {
        for (stage in listOf(running, paused)) {
            assertEquals(
                Transition(
                    Finalizing(
                        facts,
                        transfer.copy(progress = numbers.copy(percent = 100, bytesPerSecond = 0L)),
                    ),
                    listOf(Finalize(DOWNLOAD_ID)),
                ),
                stage.on(EngineSucceeded(DOWNLOAD_ID, numbers), NOW),
            )
        }
    }

    @Test
    fun `row 17, a finalized download is finished and the screens hear of it`() {
        assertEquals(
            Transition(Finished(facts, finalizing.transfer), listOf(PublishDataChange)),
            finalizing.on(Finalized(DOWNLOAD_ID), NOW),
        )
        assertEquals(
            100,
            finalizing.on(Finalized(DOWNLOAD_ID), NOW).let {
                (it.stage as Finished).transfer.progress.percent
            },
        )
    }

    @Test
    fun `row 18, a finalize that failed fails for good and is not resumed`() {
        assertEquals(
            Transition(
                Failed(
                    facts,
                    DownloadFailure.DownloadingError,
                    resumesWhenServerReturns = false,
                    finalizing.transfer,
                ),
                listOf(NotifyFailure),
            ),
            finalizing.on(FinalizeFailed(DOWNLOAD_ID), NOW),
        )
    }

    @Test
    fun `row 19, an engine failure with retries left waits for the next one`() {
        val backoff = listOf(30_000L, 120_000L, 600_000L)
        // Not permanent: none, a 5xx, a timeout, too many requests.
        for (status in listOf(null, 500, 408, 429)) {
            for (retries in 0 until MAX_AUTO_RETRIES) {
                val stage = running.copy(facts = facts.copy(retryCount = retries))
                assertEquals(
                    Transition(
                        Queued(
                            facts.copy(retryCount = retries + 1),
                            retryAt = NOW + backoff[retries],
                        ),
                        listOf(SavePendingRow),
                    ),
                    stage.on(EngineFailed(DOWNLOAD_ID, status, numbers), NOW),
                )
            }
        }
    }

    @Test
    fun `row 20, a permanent refusal fails at once and is not resumed`() {
        for (status in listOf(400, 401, 403, 404, 499)) {
            assertEquals(
                Transition(
                    Failed(
                        facts,
                        DownloadFailure.ServerRefused(status),
                        resumesWhenServerReturns = false,
                        transfer.copy(progress = numbers.copy(bytesPerSecond = 0L)),
                    ),
                    listOf(NotifyFailure),
                ),
                paused.on(EngineFailed(DOWNLOAD_ID, status, numbers), NOW),
            )
        }
    }

    @Test
    fun `row 21, with the retries used up a download fails, flagged only without a status`() {
        val usedUp = running.copy(facts = facts.copy(retryCount = MAX_AUTO_RETRIES))
        val failedTransfer = transfer.copy(progress = numbers.copy(bytesPerSecond = 0L))
        assertEquals(
            Transition(
                Failed(
                    usedUp.facts,
                    DownloadFailure.ServerRefused(503),
                    resumesWhenServerReturns = false,
                    failedTransfer,
                ),
                listOf(NotifyFailure),
            ),
            usedUp.on(EngineFailed(DOWNLOAD_ID, 503, numbers), NOW),
        )
        // No pending row is saved, also not for the flagged one.
        assertEquals(
            Transition(
                Failed(usedUp.facts, null, resumesWhenServerReturns = true, failedTransfer),
                listOf(NotifyFailure),
            ),
            usedUp.on(EngineFailed(DOWNLOAD_ID, null, numbers), NOW),
        )
    }

    @Test
    fun `row 22, a server confirmed after the poll began requeues a flagged failure`() {
        assertEquals(
            requeued(flagged.facts),
            flagged.on(ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = 150L), NOW),
        )
        assertEquals(
            requeued(flagged.facts),
            flagged.on(ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = 100L), NOW),
        )
        // The monotonic clock may wrap: only the difference counts.
        assertEquals(
            requeued(flagged.facts),
            flagged.on(
                ServerConfirmedDuringPoll(polledAt = Long.MAX_VALUE, confirmedAt = Long.MIN_VALUE),
                NOW,
            ),
        )
        // Before the poll, never, or not flagged: unchanged.
        for ((stage, event) in
            listOf(
                flagged to ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = 50L),
                flagged to ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = null),
                refused to ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = 150L),
            )) {
            assertEquals(Transition(stage), stage.on(event, NOW))
        }
    }

    @Test
    fun `row 23, a retry queues a failed download afresh`() {
        for (stage in
            listOf(
                refused.copy(facts = facts.copy(retryCount = 3, maxBitrate = 1_000_000)),
                flagged,
                Failed(facts, DownloadFailure.NoSources, resumesWhenServerReturns = true),
            )) {
            assertEquals(requeued(stage.facts, addedAt = NOW), stage.on(Retry, NOW))
        }
    }

    @Test
    fun `row 24, the server's return requeues a flagged failure`() {
        val stage = flagged.copy(facts = facts.copy(retryCount = 3, smartQueued = true))
        assertEquals(requeued(stage.facts), stage.on(ServerConfirmed, NOW))
    }

    @Test
    fun `row 25, the server's return leaves a refused download failed`() {
        assertEquals(Transition(refused), refused.on(ServerConfirmed, NOW))
    }

    @Test
    fun `row 26, a remove drops the pending row and cancels what is unfinished`() {
        val failedToStart = Failed(facts, null, resumesWhenServerReturns = true)
        for ((stage, downloadId) in
            listOf(
                queued to null,
                starting to null,
                Queued(facts, retryAt = NOW + 1) to null,
                running to DOWNLOAD_ID,
                paused to DOWNLOAD_ID,
                refused to DOWNLOAD_ID,
                failedToStart to null,
            )) {
            assertEquals(
                Transition(null, listOf(DeletePendingRow, CancelUnfinished(downloadId))),
                stage.on(Remove, NOW),
            )
        }
    }

    @Test
    fun `row 27, a remove while finalizing cancels and drops the late result`() {
        assertEquals(
            Transition(null, listOf(DeletePendingRow, CancelUnfinished(DOWNLOAD_ID))),
            finalizing.on(Remove, NOW),
        )
        for (late in listOf(Finalized(DOWNLOAD_ID), FinalizeFailed(DOWNLOAD_ID))) {
            assertEquals(Transition(null, legal = false), null.on(late, NOW))
        }
    }

    @Test
    fun `row 28, a finished download leaves the list and its files stay`() {
        // The queue drops the pending row on every remove; a finished download has none.
        assertEquals(Transition(null, listOf(DeletePendingRow)), finished.on(Remove, NOW))
        assertEquals(Transition(null), finished.on(ClearFinished, NOW))
    }

    @Test
    fun `row 29, a restored partial download is queued at the supplied time`() {
        val addedAt = NOW - 60_001L
        val restored = null.on(RestoredPartial(item, 1_000_000, smartQueued = true, addedAt), NOW)
        assertEquals(
            Transition(Queued(DownloadFacts(item, 1_000_000, smartQueued = true, addedAt))),
            restored,
        )
        // Its own pending row, if any, is skipped.
        assertEquals(
            Transition(restored.stage),
            restored.stage.on(RestoredPending(item, null, false, NOW - 60_000L), NOW),
        )
    }

    @Test
    fun `row 30, a restored pending row is queued with the time it was added`() {
        assertEquals(
            Transition(Queued(DownloadFacts(item, 2_000_000, smartQueued = true, 1_234L))),
            null.on(RestoredPending(item, 2_000_000, smartQueued = true, addedAt = 1_234L), NOW),
        )
    }

    @Test
    fun `row 33, a reattached download runs with no engine task and fails over to row 15`() {
        for (stage in listOf(null, refused, finished)) {
            val result = stage.on(Reattached(item, 9L), NOW)
            val reattached =
                Running(
                    DownloadFacts(item, maxBitrate = null, smartQueued = false, addedAt = NOW),
                    Transfer(9L, startedAt = NOW, isTranscode = false),
                )
            assertEquals(Transition(reattached), result)
            assertEquals(
                Transition(
                    Queued(reattached.facts.copy(retryCount = 1), retryAt = NOW + 1 + 30_000L),
                    listOf(SavePendingRow),
                ),
                reattached.on(EngineLost(9L), NOW + 1),
            )
        }
        // A live download is left alone.
        for (stage in listOf(queued, running, paused, finalizing)) {
            assertEquals(Transition(stage), stage.on(Reattached(item, 9L), NOW))
        }
    }

    @Test
    fun `the pump has work while a download is queued, running, paused or finalizing`() {
        // As `hasDownloadWork` in the queue (#560), with finalizing counted as the running it is
        // today.
        for (stage in listOf(queued, starting, running, paused, finalizing)) {
            assertTrue(stage.isWork, "$stage")
        }
        for (stage in listOf(finished, flagged, refused)) {
            assertFalse(stage.isWork, "$stage")
        }
    }

    @Test
    fun `every pair the table does not name leaves the stage as it is, with no effects`() {
        val otherTask = Running(facts, transfer.copy(downloadId = DOWNLOAD_ID + 1))
        val stages: List<DownloadStage?> =
            listOf(
                null,
                queued,
                starting,
                Queued(facts, retryAt = NOW + 1),
                running,
                otherTask,
                paused,
                finalizing,
                finished,
                flagged,
                refused,
            )
        val events: List<DownloadEvent> =
            listOf(
                Enqueue(item, null, smartQueued = false),
                Enqueue(item, null, smartQueued = true),
                Start(ATTEMPT),
                Started(ATTEMPT, DOWNLOAD_ID, isTranscode = false),
                StartFailed(ATTEMPT, null, online = true),
                StartFailed(ATTEMPT, null, online = false),
                NetworkChanged(online = true),
                NetworkChanged(online = false),
                EnginePaused(DOWNLOAD_ID, numbers),
                EngineRunning(DOWNLOAD_ID, numbers),
                EngineProgress(DOWNLOAD_ID, numbers),
                EngineLost(DOWNLOAD_ID),
                EngineSucceeded(DOWNLOAD_ID, numbers),
                EngineFailed(DOWNLOAD_ID, 404, numbers),
                Finalized(DOWNLOAD_ID),
                FinalizeFailed(DOWNLOAD_ID),
                Retry,
                ServerConfirmed,
                ServerConfirmedDuringPoll(polledAt = 100L, confirmedAt = 150L),
                Remove,
                ClearFinished,
                RestoredPartial(item, null, smartQueued = false, addedAt = 1L),
                RestoredPending(item, null, smartQueued = false, addedAt = 1L),
                Reattached(item, 9L),
            )
        var legalPairs = 0
        for (stage in stages) {
            for (event in events) {
                val result = stage.on(event, NOW)
                if (inTable(stage, event)) {
                    assertTrue(result.legal, "$stage on $event is in the table")
                    legalPairs++
                } else {
                    assertEquals(
                        Transition(stage, legal = false),
                        result,
                        "$stage on $event is not in the table",
                    )
                }
            }
        }
        // The table names fewer than half of the pairs: the loop did check something.
        assertTrue(legalPairs in 1 until stages.size * events.size / 2)
    }

    /** Whether the table has a row for [event] at [stage], read from the rows' From and Event. */
    private fun inTable(stage: DownloadStage?, event: DownloadEvent): Boolean {
        val engineTask =
            (stage as? Running)?.transfer?.downloadId ?: (stage as? Paused)?.transfer?.downloadId
        return when (event) {
            is Enqueue,
            is Started,
            Remove,
            is RestoredPartial,
            is RestoredPending,
            is Reattached -> true
            is Start -> stage is Queued && !stage.starting && (stage.retryAt ?: 0L) <= NOW
            is StartFailed -> stage is Queued && stage.startAttemptId == event.attemptId
            is NetworkChanged -> stage is Queued
            is EnginePaused -> engineTask == event.downloadId
            is EngineRunning -> engineTask == event.downloadId
            is EngineProgress -> engineTask == event.downloadId
            is EngineLost -> engineTask == event.downloadId
            is EngineSucceeded -> engineTask == event.downloadId
            is EngineFailed -> engineTask == event.downloadId
            is Finalized,
            is FinalizeFailed -> stage is Finalizing
            Retry,
            ServerConfirmed,
            is ServerConfirmedDuringPoll -> stage is Failed
            ClearFinished -> stage is Finished
        }
    }

    private companion object {
        const val NOW = 50_000L
        const val ATTEMPT = 3L
        const val DOWNLOAD_ID = 7L
    }
}
