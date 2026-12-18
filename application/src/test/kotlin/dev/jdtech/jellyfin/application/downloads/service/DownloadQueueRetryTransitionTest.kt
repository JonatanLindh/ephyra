package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.application.downloads.port.EngineStatus
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.domain.downloads.model.Transfer
import dev.jdtech.jellyfin.domain.downloads.model.TransferProgress
import dev.jdtech.jellyfin.testing.FakeDownloader
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/**
 * CE (#560): a download that fails and will be retried goes straight to waiting for its retry. The
 * queue used to publish it as Failed first; with nothing else in flight the download service saw an
 * empty queue in between and stopped, while the retry still had to run. The service now follows the
 * pump, which is active for as long as the queue has work.
 */
class DownloadQueueRetryTransitionTest {
    private val first = episode(1)
    private val second = episode(2)
    private val downloader = PerItemDownloader()
    private val observer = CoroutineScope(Dispatchers.Unconfined)

    @AfterEach
    fun tearDown() {
        observer.cancel()
    }

    @Test
    fun `downloads that fail into a retry are never published as failed`() = runTest {
        val queue = queue(maxConcurrent = 2)
        val published = CopyOnWriteArrayList<List<DownloadQueue.Entry>>()
        queue.entries.onEach { published.add(it) }.launchIn(observer)

        queue.enqueueAll(listOf(first, second))
        await(queue) { entries ->
            entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
        }
        // The connection drops under both transfers: the engine fails them without a status.
        downloader.progress = Downloader.Progress(EngineStatus.FAILED, -1, 0L, -1L)
        await(queue) { entries ->
            entries.all { it.stage is DownloadStage.Queued && it.retryCount == 1 }
        }

        val failed = published.filter { entries ->
            entries.any { it.stage is DownloadStage.Failed }
        }
        assertEquals(0, failed.size, message = "Published as failed before the retry: $failed")
        assertTrue(queue.entries.value.all { it.retryAt != null })
    }

    @Test
    fun `the pump stays active while downloads wait for their retry`() = runTest {
        val queue = queue(maxConcurrent = 2)
        val idle = CopyOnWriteArrayList<List<DownloadQueue.Entry>>()
        queue.enqueueAll(listOf(first, second))
        assertTrue(queue.pumpActive.value)
        // From here on the pump is active: record every moment it is not.
        queue.pumpActive.onEach { if (!it) idle.add(queue.entries.value) }.launchIn(observer)
        await(queue) { entries ->
            entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
        }

        downloader.progress = Downloader.Progress(EngineStatus.FAILED, -1, 0L, -1L)
        await(queue) { entries ->
            entries.all { it.stage is DownloadStage.Queued && it.retryCount == 1 }
        }
        letQueueRun(300)

        assertTrue(hasDownloadWork(queue.entries.value))
        assertTrue(queue.pumpActive.value)
        assertEquals(0, idle.size, message = "The pump went idle with retries waiting: $idle")
    }

    @Test
    fun `the pump goes idle once every download has failed for good or finished`() = runTest {
        val queue = queue(maxConcurrent = 2)
        queue.enqueueAll(listOf(first, second))
        await(queue) { entries ->
            entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
        }

        // The server refuses one for good (#383) and the other finishes.
        downloader.progressOf[downloader.idOf.getValue(first.id)] =
            Downloader.Progress(EngineStatus.FAILED, -1, 0L, -1L, 404)
        downloader.progressOf[downloader.idOf.getValue(second.id)] = FakeDownloader.SUCCEEDED

        awaitIdle(queue)
        val stages = queue.entries.value.associate { it.id to it.stage }
        assertIs<DownloadStage.Failed>(stages.getValue(first.id))
        assertIs<DownloadStage.Finished>(stages.getValue(second.id))
        assertFalse(hasDownloadWork(queue.entries.value))
    }

    @Test
    fun `a download queued as the last one finishes finds the pump active`() = runTest {
        // The pump decides to stop and a new download arrives at the same moment: whichever comes
        // first, the pump is active once enqueue returns and stays so until that download is done.
        repeat(6) { round ->
            val queue = queue(maxConcurrent = 1)
            val earlier = episode(100 + round)
            val later = episode(200 + round)
            val idle = CopyOnWriteArrayList<List<DownloadQueue.Entry>>()
            queue.enqueue(earlier)
            await(queue) { it.single().stage is DownloadStage.Running }

            downloader.progressOf[downloader.idOf.getValue(earlier.id)] = FakeDownloader.SUCCEEDED
            // Spread the enqueue around the moment the pump sees the completion and exits.
            await(queue) { it.single().stage is DownloadStage.Finished }
            letQueueRun(round % 3L)
            queue.enqueue(later)
            assertTrue(
                queue.pumpActive.value,
                message = "Round $round: no pump for the new download",
            )
            val watch =
                queue.pumpActive
                    .onEach { if (!it) idle.add(queue.entries.value) }
                    .launchIn(observer)
            await(queue) { entries ->
                entries.any { it.id == later.id && it.stage is DownloadStage.Running }
            }
            assertEquals(
                0,
                idle.size,
                message = "Round $round: the pump went idle with work: $idle",
            )
            watch.cancel()

            downloader.progressOf[downloader.idOf.getValue(later.id)] = FakeDownloader.SUCCEEDED
            awaitIdle(queue)
        }
    }

    @Test
    fun `work is anything running, paused or waiting`() {
        assertFalse(hasDownloadWork(emptyList()))
        assertFalse(hasDownloadWork(listOf(failedEntry(first))))
        assertFalse(hasDownloadWork(listOf(finishedEntry(first))))
        assertTrue(hasDownloadWork(listOf(runningEntry(first))))
        assertTrue(hasDownloadWork(listOf(pausedEntry(first))))
        assertTrue(hasDownloadWork(listOf(queuedEntry(first))))
        // Waiting for a retry and waiting for the network are work too: this is #560.
        assertTrue(hasDownloadWork(listOf(queuedEntry(first, retryAt = 30_000L))))
        assertTrue(hasDownloadWork(listOf(queuedEntry(first, waitingForNetwork = true))))
        assertTrue(
            hasDownloadWork(
                listOf(
                    failedEntry(first),
                    finishedEntry(first),
                    queuedEntry(first, retryAt = 30_000L),
                ),
            ),
        )
    }

    @Test
    fun `a failed download waits for a retry until its retries are used up`() {
        val failed =
            failedEntry(
                    first,
                    transfer =
                        Transfer(
                            7L,
                            startedAt = 5L,
                            isTranscode = false,
                            progress = TransferProgress(percent = 40),
                        ),
                )
                .copy(progress = 40)

        val firstRetry = DownloadQueue.afterFailure(failed, permanent = false, now = 1_000L)
        assertIs<DownloadStage.Queued>(firstRetry.stage)
        assertEquals(1, firstRetry.retryCount)
        assertEquals(31_000L, firstRetry.retryAt)
        assertNull(firstRetry.downloadId)

        val thirdRetry =
            DownloadQueue.afterFailure(
                failed.withFacts { it.copy(retryCount = 2) },
                permanent = false,
                now = 1_000L,
            )
        assertIs<DownloadStage.Queued>(thirdRetry.stage)
        assertEquals(3, thirdRetry.retryCount)
        assertEquals(601_000L, thirdRetry.retryAt)

        // No retries left: it ends as failed, as it was, and goes on when the server is back
        // (#912): the server gave no reason, it did not answer.
        val usedUp = failed.withFacts { it.copy(retryCount = 3) }
        assertEquals(
            usedUp.copy(
                stage =
                    (usedUp.stage as DownloadStage.Failed).copy(resumesWhenServerReturns = true),
            ),
            DownloadQueue.afterFailure(usedUp, permanent = false, now = 1_000L),
        )
        // Refused by the server for good (#383): failed at once, whatever retries are left, and
        // the server coming back changes nothing.
        assertEquals(failed, DownloadQueue.afterFailure(failed, permanent = true, now = 1_000L))
    }

    @Test
    fun `the notification says what the queue is doing`() {
        val downloading = runningEntry(first)
        val queued = queuedEntry(first)
        val retrying = queuedEntry(first, retryCount = 1, retryAt = 30_000L)
        val offline = queuedEntry(first, waitingForNetwork = true)
        val paused = pausedEntry(first)
        val failed = failedEntry(first)
        val done = finishedEntry(first)

        // Nothing to do: the notification keeps what it says until the service stops.
        assertNull(downloadPumpNotice(emptyList()))
        assertNull(downloadPumpNotice(listOf(failed, done)))
        assertEquals(
            DownloadPumpNotice.Downloading(2),
            downloadPumpNotice(listOf(downloading, queued, failed, done)),
        )
        // A download about to start counts as downloading, so a new one does not say "Waiting".
        assertEquals(DownloadPumpNotice.Downloading(1), downloadPumpNotice(listOf(queued)))
        assertEquals(
            DownloadPumpNotice.Downloading(3),
            downloadPumpNotice(listOf(downloading, retrying, offline)),
        )
        assertEquals(DownloadPumpNotice.Waiting, downloadPumpNotice(listOf(retrying, retrying)))
        assertEquals(DownloadPumpNotice.WaitingForNetwork, downloadPumpNotice(listOf(offline)))
        assertEquals(DownloadPumpNotice.WaitingForNetwork, downloadPumpNotice(listOf(paused)))
        assertEquals(
            DownloadPumpNotice.WaitingForNetwork,
            downloadPumpNotice(listOf(retrying, offline)),
        )
        // A retry that has started again is a download.
        assertEquals(
            DownloadPumpNotice.Downloading(1),
            downloadPumpNotice(listOf(runningEntry(first, retryCount = 1))),
        )
    }

    private fun TestScope.awaitIdle(queue: DownloadQueue) {
        runQueueUntil({ "The pump never went idle: ${queue.entries.value}" }, TIMEOUT_MS) {
            !queue.pumpActive.value
        }
    }

    private fun TestScope.await(
        queue: DownloadQueue,
        matches: (List<DownloadQueue.Entry>) -> Boolean,
    ) {
        runQueueUntil({ "The queue never reached the state: ${queue.entries.value}" }, TIMEOUT_MS) {
            matches(queue.entries.value)
        }
    }

    private fun TestScope.queue(maxConcurrent: Int): DownloadQueue =
        queueInVirtualTime(
            downloader = downloader,
            settings = TestDownloadSettings(maxConcurrentDownloads = maxConcurrent),
            downloadSources = unusedSources(),
        )

    /** Every item gets its own download id; [progress] is what the engine reports for all. */
    private class PerItemDownloader : FakeDownloader() {
        val idOf = ConcurrentHashMap<ItemId, Long>()

        init {
            onStart = { call ->
                DownloadStart.Started(idOf.getOrPut(call.item.id) { idOf.size + 1L })
            }
        }
    }

    private fun episode(number: Int) =
        Episode(
            id = UUID.randomUUID().toString().toItemId(),
            name = "Episode $number",
            originalTitle = null,
            overview = "",
            indexNumber = number,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = true,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            seriesId = UUID.randomUUID().toString().toItemId(),
            seriesName = "Show",
            seasonId = UUID.randomUUID().toString().toItemId(),
            seasonName = "Season 1",
            communityRating = null,
            people = emptyList(),
            missing = false,
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    private companion object {
        const val TIMEOUT_MS = 8_000L
    }
}
