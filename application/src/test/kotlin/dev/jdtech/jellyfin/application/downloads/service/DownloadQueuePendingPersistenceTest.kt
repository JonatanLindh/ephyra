package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import dev.jdtech.jellyfin.testing.FakeDownloader
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

/**
 * CE (#1002): a queued download whose start fails while online (e.g. server unreachable) has no
 * source row yet, so it must keep its pending row until the downloader writes a source row. That
 * way process death does not lose the queued download, and restoreAll() brings it back.
 */
class DownloadQueuePendingPersistenceTest {
    private val item = episode()
    private val downloader = StoringDownloader().apply { startResult = START_FAILED }

    @Test
    fun `start failing online keeps pending row so restoreAll recovers it after process death`() =
        runTest {
            downloader.startResult = START_FAILED

            val firstQueue = queue()
            firstQueue.enqueue(item, maxBitrate = 2_000_000, smartQueued = true)

            awaitEntry(firstQueue) { it.stage is DownloadStage.Failed }
            awaitPumpIdle(firstQueue)
            val failed = entry(firstQueue)
            assertTrue(failed.retryWhenServerReturns)
            assertTrue(
                downloader.rows.containsKey(item.id),
                "Pending row should stay persisted when start fails before writing a source row",
            )

            // Simulate process death and restart once the server is reachable again.
            downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)
            val restoredQueue = queue()
            restoredQueue.restoreAll()

            awaitEntry(restoredQueue) { it.stage is DownloadStage.Running }
            val active = entry(restoredQueue)
            assertEquals(DOWNLOAD_ID, active.downloadId)
            assertEquals(2_000_000, active.maxBitrate)
            assertTrue(active.smartQueued)
            awaitPendingRemoved()
        }

    @Test
    fun `the version a download asked for is started, also after a restart`() = runTest {
        // #1294: the choice made in the dialog is kept in the pending row.
        val version = "version-1080p".toMediaSourceId()
        downloader.startResult = START_FAILED

        val firstQueue = queue()
        firstQueue.enqueue(item, maxBitrate = 2_000_000, sourceId = version)
        awaitEntry(firstQueue) { it.stage is DownloadStage.Failed }
        awaitPumpIdle(firstQueue)
        assertEquals(version, downloader.starts.last().sourceId)
        assertEquals(version, downloader.rows[item.id]?.sourceId)

        downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)
        val restoredQueue = queue()
        restoredQueue.restoreAll()

        awaitEntry(restoredQueue) { it.stage is DownloadStage.Running }
        assertEquals(version, downloader.starts.last().sourceId)
        assertEquals(2_000_000, downloader.starts.last().maxBitrate)
        awaitPendingRemoved()
    }

    @Test
    fun `what a download should be like goes to the start, also after a restart`() = runTest {
        // #1309: what a caller says of a download that names no version is kept in the pending
        // row, and reaches the downloader at every start.
        val choice = EarlierVersion("720p", 720, 4_000_000)
        downloader.startResult = START_FAILED

        val firstQueue = queue()
        firstQueue.enqueue(item, smartQueued = true, like = choice)
        awaitEntry(firstQueue) { it.stage is DownloadStage.Failed }
        awaitPumpIdle(firstQueue)
        assertEquals(choice, downloader.starts.last().like)
        assertEquals(null, downloader.starts.last().sourceId)
        assertEquals(choice, downloader.rows[item.id]?.like)

        downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)
        val restoredQueue = queue()
        restoredQueue.restoreAll()

        awaitEntry(restoredQueue) { it.stage is DownloadStage.Running }
        assertEquals(choice, downloader.starts.last().like)
        awaitPendingRemoved()
    }

    @Test
    fun `a capped download of a version that fits is not shown as a conversion`() = runTest {
        // #1294: the downloader says what the version it took is; the cap alone does not.
        downloader.startResult = DownloadStart.Started(DOWNLOAD_ID, transcoded = false)

        val queue = queue()
        queue.enqueue(item, maxBitrate = 2_000_000)

        awaitEntry(queue) { it.stage is DownloadStage.Running }
        assertFalse(entry(queue).isTranscode)
    }

    @Test
    fun `start throwing online keeps pending row so restoreAll recovers it after process death`() =
        runTest {
            downloader.onStart = { throw IllegalStateException("server unreachable") }

            val firstQueue = queue()
            firstQueue.enqueue(item)

            awaitEntry(firstQueue) { it.stage is DownloadStage.Failed }
            awaitPumpIdle(firstQueue)
            assertTrue(downloader.rows.containsKey(item.id))

            downloader.onStart = null
            downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)
            val restoredQueue = queue()
            restoredQueue.restoreAll()

            awaitEntry(restoredQueue) { it.stage is DownloadStage.Running }
            awaitPendingRemoved()
        }

    @Test
    fun `removing a download whose start failed online drops its pending row`() = runTest {
        downloader.startResult = START_FAILED
        val queue = queue()
        queue.enqueue(item)
        awaitEntry(queue) { it.stage is DownloadStage.Failed }
        assertTrue(downloader.rows.containsKey(item.id))

        queue.remove(item.id)
        awaitAbsent(queue)
        awaitPendingRemoved()

        val restoredQueue = queue()
        restoredQueue.restoreAll()
        assertEquals(emptyList(), restoredQueue.entries.value)
    }

    // #1326: a partial whose version is gone by the time it is resumed has to pick again, and
    // then still compares with the series' choice its source row kept.
    @Test
    fun `a restored partial takes what it was meant to be like to its start`() = runTest {
        val choice = EarlierVersion("720p", 720, 4_000_000)
        downloader.active =
            listOf(
                Downloader.ActiveDownload(
                    item = item,
                    downloadId = OLD_DOWNLOAD_ID,
                    maxBitrate = null,
                    smartQueued = true,
                    like = choice,
                ),
            )
        downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)

        val queue = queue()
        queue.restoreAll()

        awaitEntry(queue) { it.stage is DownloadStage.Running }
        assertEquals(choice, queue.entries.value.single().stage.facts.like)
        assertEquals(choice, downloader.starts.last().like)
        assertEquals(OLD_DOWNLOAD_ID, downloader.starts.last().resumeDownloadId)
    }

    @Test
    fun `restoreAll skips leftover pending row when active source exists and drops it on resume`() =
        runTest {
            val now = wallClock()
            downloader.rows[item.id] =
                Downloader.PendingDownload(
                    item = item,
                    addedAt = now - 10_000L,
                    maxBitrate = 3_000_000,
                    smartQueued = true,
                )
            downloader.active =
                listOf(
                    Downloader.ActiveDownload(
                        item = item,
                        downloadId = OLD_DOWNLOAD_ID,
                        maxBitrate = 3_000_000,
                        smartQueued = true,
                    ),
                )
            downloader.startResult = DownloadStart.Started(DOWNLOAD_ID)

            val queue = queue()
            queue.restoreAll()

            awaitEntry(queue) { it.stage is DownloadStage.Running }
            assertEquals(1, queue.entries.value.size)
            assertEquals(DOWNLOAD_ID, queue.entries.value.single().downloadId)
            awaitPendingRemoved()
        }

    @Test
    fun `cancelling and re-enqueueing during a succeeding start preserves the new pending row`() =
        runTest {
            val firstStartEntered = CompletableDeferred<Unit>()
            val releaseFirstStart = CompletableDeferred<Unit>()
            val secondStartEntered = CompletableDeferred<Unit>()
            val releaseSecondStart = CompletableDeferred<Unit>()
            val calls = AtomicInteger(0)

            downloader.onStart = {
                when (calls.incrementAndGet()) {
                    1 -> {
                        firstStartEntered.complete(Unit)
                        releaseFirstStart.await()
                        DownloadStart.Started(OLD_DOWNLOAD_ID)
                    }
                    else -> {
                        secondStartEntered.complete(Unit)
                        releaseSecondStart.await()
                        DownloadStart.Started(DOWNLOAD_ID)
                    }
                }
            }

            val queue = queue()
            queue.enqueue(item, maxBitrate = 1_000_000)
            withTimeout(TIMEOUT_MS) { firstStartEntered.await() }

            queue.remove(item.id)
            awaitAbsent(queue)
            awaitPendingRemoved()

            queue.enqueue(item, maxBitrate = 2_000_000)
            releaseFirstStart.complete(Unit)

            withTimeout(TIMEOUT_MS) { secondStartEntered.await() }
            awaitCancelled(OLD_DOWNLOAD_ID)
            assertEquals(2_000_000, downloader.rows[item.id]?.maxBitrate)

            releaseSecondStart.complete(Unit)
            awaitEntry(queue) { it.stage is DownloadStage.Running }
            awaitPendingRemoved()
        }

    @Test
    fun `removing and re-enqueueing while a start drops its pending row preserves the new pending row`() =
        runTest {
            val removeEntered = CompletableDeferred<Unit>()
            val releaseRemove = CompletableDeferred<Unit>()
            val secondStartEntered = CompletableDeferred<Unit>()
            val releaseSecondStart = CompletableDeferred<Unit>()
            val startCalls = AtomicInteger(0)
            val removeCalls = AtomicInteger(0)

            downloader.onStart = {
                when (startCalls.incrementAndGet()) {
                    1 -> DownloadStart.Started(OLD_DOWNLOAD_ID)
                    else -> {
                        secondStartEntered.complete(Unit)
                        releaseSecondStart.await()
                        DownloadStart.Started(DOWNLOAD_ID)
                    }
                }
            }
            downloader.onRemovePendingDownload = {
                if (removeCalls.incrementAndGet() == 1) {
                    removeEntered.complete(Unit)
                    releaseRemove.await()
                }
            }

            val queue = queue()
            queue.enqueue(item, maxBitrate = 1_000_000)
            withTimeout(TIMEOUT_MS) { removeEntered.await() }

            queue.remove(item.id)
            awaitAbsent(queue)

            val reEnqueue = async { queue.enqueue(item, maxBitrate = 2_000_000) }
            awaitEntry(queue) { it.stage is DownloadStage.Queued && it.maxBitrate == 2_000_000 }

            releaseRemove.complete(Unit)
            withTimeout(TIMEOUT_MS) { reEnqueue.await() }
            withTimeout(TIMEOUT_MS) { secondStartEntered.await() }
            assertEquals(2_000_000, downloader.rows[item.id]?.maxBitrate)

            releaseSecondStart.complete(Unit)
            awaitEntry(queue) { it.stage is DownloadStage.Running }
            awaitPendingRemoved()
        }

    private fun entry(queue: DownloadQueue) = queue.entries.value.first { it.id == item.id }

    private fun TestScope.awaitEntry(
        queue: DownloadQueue,
        matches: (DownloadQueue.Entry) -> Boolean,
    ) {
        runQueueUntil({ "Entry never reached the state: ${queue.entries.value}" }, TIMEOUT_MS) {
            queue.entries.value.firstOrNull { it.id == item.id }?.let(matches) == true
        }
    }

    private fun TestScope.awaitAbsent(queue: DownloadQueue) {
        runQueueUntil({ "Entry was never removed: ${queue.entries.value}" }, TIMEOUT_MS) {
            queue.entries.value.none { it.id == item.id }
        }
    }

    private fun TestScope.awaitPumpIdle(queue: DownloadQueue) {
        runQueueUntil({ "Pump never went idle: ${queue.entries.value}" }, TIMEOUT_MS) {
            !queue.pumpActive.value
        }
    }

    private fun TestScope.awaitPendingRemoved() {
        runQueueWhile(TIMEOUT_MS) { downloader.rows.containsKey(item.id) }
        assertFalse(downloader.rows.containsKey(item.id))
    }

    private fun TestScope.awaitCancelled(downloadId: Long) {
        runQueueWhile(TIMEOUT_MS) { downloader.cancelled.isEmpty() }
        assertEquals(listOf(item.id to downloadId), downloader.cancelled.toList())
    }

    private fun TestScope.queue(): DownloadQueue =
        queueInVirtualTime(
            downloader = downloader,
            settings = TestDownloadSettings(maxConcurrentDownloads = 1),
            downloadSources = queueSources(),
        )

    /** Keeps the pending rows as the store does, so the next queue's restore reads them back. */
    private class StoringDownloader : FakeDownloader() {
        @Volatile var onRemovePendingDownload: (suspend () -> Unit)? = null
        val rows = ConcurrentHashMap<ItemId, Downloader.PendingDownload>()

        override suspend fun savePendingDownload(pending: Downloader.PendingDownload) {
            super.savePendingDownload(pending)
            rows[pending.item.id] = pending
        }

        override suspend fun removePendingDownload(itemId: ItemId) {
            onRemovePendingDownload?.invoke()
            super.removePendingDownload(itemId)
            rows.remove(itemId)
        }

        override suspend fun getPendingDownloads() = rows.values.toList()
    }

    private fun episode() =
        Episode(
            id = UUID.randomUUID().toString().toItemId(),
            name = "Episode 1",
            originalTitle = null,
            overview = "",
            indexNumber = 1,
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
        const val OLD_DOWNLOAD_ID = 7L
        const val DOWNLOAD_ID = 11L
        const val TIMEOUT_MS = 5_000L
    }
}
