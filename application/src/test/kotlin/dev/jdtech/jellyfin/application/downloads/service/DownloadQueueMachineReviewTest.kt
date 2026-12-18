package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.application.downloads.port.EngineStatus
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * #970, ADR 0003, step 3: where the queue first decided differently through the machine than it did
 * before (review of #1102), mostly with two entries for one item, as a restore can leave. Each
 * holds the code before step 3.
 */
class DownloadQueueMachineReviewTest {
    private val first = episode(1)
    private val second = episode(2)
    private val downloader = FakeDownloader()
    private val connectivity = FakeConnectivity()
    private val database = FakeDatabase()

    @Test
    fun `a user enqueue claims every restored entry of an item, the smart one first`() = runTest {
        restoreTwice(firstSmart = true)
    }

    @Test
    fun `a user enqueue claims every restored entry of an item, the smart one last`() = runTest {
        restoreTwice(firstSmart = false)
    }

    /**
     * A restore can bring back two partial rows of one item. A user's enqueue makes each live entry
     * theirs, keeps what each one holds, and clears the stored mark once.
     */
    private suspend fun TestScope.restoreTwice(firstSmart: Boolean) {
        connectivity.online = false
        downloader.active =
            listOf(
                Downloader.ActiveDownload(first, 1L, maxBitrate = 1_000_000, firstSmart),
                Downloader.ActiveDownload(first, 2L, maxBitrate = 2_000_000, !firstSmart),
            )
        val queue = queue()
        queue.restoreAll()
        assertEquals(2, queue.entries.value.size)

        queue.enqueueAll(listOf(first))

        val entries = queue.entries.value
        assertEquals(listOf(false, false), entries.map { it.smartQueued })
        assertEquals(setOf(1_000_000, 2_000_000), entries.map { it.maxBitrate }.toSet())
        assertEquals(listOf("clearSmartQueued"), database.cleared(first.id))
    }

    @Test
    fun `an auto-retry waits its backoff from after the finalize of the same poll`() = runTest {
        downloader.finalize = {
            delay(FINALIZE_MS)
            downloader.finalizedAt = wallClock()
            true
        }
        val queue = queue()
        queue.enqueueAll(listOf(first, second))
        await(queue) { entries ->
            entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
        }

        // One poll sees the first fail with a 503 and the second finish.
        downloader.progress =
            mapOf(
                downloader.idOf.getValue(first.id) to
                    Downloader.Progress(EngineStatus.FAILED, -1, 0L, -1L, httpStatus = 503),
                downloader.idOf.getValue(second.id) to
                    Downloader.Progress(EngineStatus.SUCCEEDED, 100, 10L, 10L),
            )
        await(queue) { entries -> entries.any { it.id == first.id && it.retryAt != null } }

        val retryAt = queue.entries.value.first { it.id == first.id }.retryAt!!
        assertTrue(
            retryAt >= downloader.finalizedAt + 30_000L,
            "The retry at $retryAt counts from before the finalize ended at " +
                "${downloader.finalizedAt}",
        )
    }

    @Test
    fun `a user enqueue clears the mark on an ended entry of an item it claims`() = runTest {
        connectivity.online = false
        val queue = queue()
        val failedSmart = failedEntry(first, smartQueued = true)
        val queued = queuedEntry(first)
        seed(queue, failedSmart, queued)

        queue.enqueueAll(listOf(first))

        assertEquals(2, queue.entries.value.size)
        assertEquals(listOf(false, false), queue.entries.value.map { it.smartQueued })
        assertEquals(listOf("clearSmartQueued"), database.cleared(first.id))
    }

    @Test
    fun `a user enqueue of an item takes over its live entry, not an ended one before it`() =
        runTest {
            connectivity.online = false
            val queue = queue()
            val failed = failedEntry(first)
            val queued = queuedEntry(first, smartQueued = true)
            seed(queue, failed, queued)

            queue.enqueue(first)

            assertEquals(
                listOf(failed, queued.withFacts { it.copy(smartQueued = false) }),
                queue.entries.value,
            )
            assertEquals(listOf("clearSmartQueued"), database.cleared(first.id))
        }

    @Test
    fun `two restored entries of one item both start, each with its own download`() = runTest {
        downloader.active =
            listOf(
                Downloader.ActiveDownload(first, 1L, maxBitrate = null, smartQueued = false),
                Downloader.ActiveDownload(first, 2L, maxBitrate = null, smartQueued = false),
            )
        val queue = queue()
        queue.restoreAll()

        val started =
            await(queue) { entries ->
                entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
            }
        assertEquals(downloader.starts.toSet(), started.mapNotNull { it.downloadId }.toSet())
        assertEquals(2, downloader.starts.size)
        assertEquals(emptyList(), downloader.cancelled.toList())
    }

    @Test
    fun `two restored entries of one item each resume their own partial`() = runTest {
        // #1109: a downloader that resumes the item's first partial unless the start names one.
        val resuming =
            dev.jdtech.jellyfin.testing.FakeDownloader().apply {
                resumesRestoredPartials = true
                active =
                    listOf(
                        Downloader.ActiveDownload(
                            first,
                            1L,
                            maxBitrate = null,
                            smartQueued = false,
                        ),
                        Downloader.ActiveDownload(
                            first,
                            2L,
                            maxBitrate = null,
                            smartQueued = false,
                        ),
                    )
            }
        val queue =
            queueInVirtualTime(
                downloader = resuming,
                settings = TestDownloadSettings(maxConcurrentDownloads = 2),
                downloadSources = database.sources,
                connectivity = connectivity,
            )
        queue.restoreAll()

        val started =
            await(queue) { entries ->
                entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
            }
        assertEquals(setOf(1L, 2L), resuming.starts.map { it.resumeDownloadId }.toSet())
        assertEquals(setOf(1L, 2L), started.mapNotNull { it.downloadId }.toSet())
    }

    @Test
    fun `a poll updates each restored entry of one item from its own download`() = runTest {
        downloader.active =
            listOf(
                Downloader.ActiveDownload(first, 1L, maxBitrate = null, smartQueued = false),
                Downloader.ActiveDownload(first, 2L, maxBitrate = null, smartQueued = false),
            )
        val queue = queue()
        queue.restoreAll()
        await(queue) { entries ->
            entries.size == 2 && entries.all { it.stage is DownloadStage.Running }
        }
        val (a, b) = downloader.starts

        // #1106: the poll applied its updates by item ID, so both entries took the last one.
        downloader.progress =
            mapOf(
                a to Downloader.Progress(EngineStatus.RUNNING, 10, 10L, 100L),
                b to Downloader.Progress(EngineStatus.RUNNING, 50, 50L, 100L),
            )
        val polled =
            await(queue) { entries ->
                entries.all { it.bytesDownloaded == 10L || it.bytesDownloaded == 50L }
            }

        assertEquals(
            mapOf(a to 10L, b to 50L),
            polled.associate { it.downloadId to it.bytesDownloaded },
        )
    }

    @Test
    fun `a start takes the entry the pump chose, not a sibling still in its backoff`() = runTest {
        val queue = queue()
        val backingOff = queuedEntry(first, retryCount = 1, retryAt = wallClock() + 60_000L)
        val ready = queuedEntry(first, addedAt = 1L)
        seed(queue, backingOff, ready)

        // Any enqueue starts the pump.
        queue.enqueueAll(listOf(second))

        // #1106: the start looked the entry up again by item ID, found the one in backoff, and
        // the machine refused to start it, so the ready one waited for that backoff.
        val started =
            await(queue) { entries ->
                entries.any { it.addedAt == 1L && it.stage is DownloadStage.Running }
            }
        val waiting = started.single { it.addedAt == 0L }
        assertIs<DownloadStage.Queued>(waiting.stage)
        assertEquals(backingOff.retryAt, waiting.retryAt)
    }

    /**
     * Puts [entries] in the queue's list as they are, in this order, as a restore can leave it. No
     * sequence of events reaches a failed and a queued entry of one item in a few steps, so this
     * one still writes the list by reflection.
     */
    @Suppress("UNCHECKED_CAST")
    private fun seed(queue: DownloadQueue, vararg entries: DownloadQueue.Entry) {
        val field = DownloadQueue::class.java.getDeclaredField("_entries")
        field.isAccessible = true
        (field.get(queue) as MutableStateFlow<List<DownloadQueue.Entry>>).value = entries.toList()
    }

    /**
     * Runs the queue's virtual time until the entries match, and returns them. Nothing runs between
     * the match and the return.
     */
    private fun TestScope.await(
        queue: DownloadQueue,
        matches: (List<DownloadQueue.Entry>) -> Boolean,
    ): List<DownloadQueue.Entry> {
        runQueueUntil({ "The queue never reached the state: ${queue.entries.value}" }, TIMEOUT_MS) {
            matches(queue.entries.value)
        }
        return queue.entries.value
    }

    private fun TestScope.queue(): DownloadQueue =
        queueInVirtualTime(
            downloader = downloader,
            settings = TestDownloadSettings(maxConcurrentDownloads = 2),
            downloadSources = database.sources,
            connectivity = connectivity,
        )

    /** The download store: no source rows, and a record of the Smart Downloads marks cleared. */
    private class FakeDatabase {
        private val calls = CopyOnWriteArrayList<Pair<String, ItemId>>()

        fun cleared(itemId: ItemId) = calls.filter { it.second == itemId }.map { it.first }

        val sources = queueSources(onClearSmartQueued = { calls.add("clearSmartQueued" to it) })
    }

    private class FakeConnectivity : NetworkConnectivity {
        @Volatile var online = true

        override fun isOnline() = online

        override fun isMetered() = false

        override fun isRoaming() = false
    }

    /**
     * Every start gets an id of its own, also a second start of one item ([idOf] keeps the last).
     * [progress] is swapped as a whole, so one poll sees every change at once; an id it does not
     * name is running.
     */
    private class FakeDownloader : Downloader {
        @Volatile var progress = emptyMap<Long, Downloader.Progress>()
        @Volatile var finalize: suspend () -> Boolean = { true }
        @Volatile var finalizedAt = 0L
        @Volatile var active = emptyList<Downloader.ActiveDownload>()
        val idOf = ConcurrentHashMap<ItemId, Long>()
        val starts = CopyOnWriteArrayList<Long>()
        val cancelled = CopyOnWriteArrayList<Long>()
        private val nextId = AtomicLong(100L)

        private fun start(item: Item): DownloadStart {
            val id = nextId.incrementAndGet()
            idOf[item.id] = id
            starts.add(id)
            return DownloadStart.Started(id)
        }

        override suspend fun downloadItem(
            item: Item,
            sourceId: MediaSourceId,
            storageIndex: Int,
            maxBitrate: Int?,
            smartQueued: Boolean,
            resumeDownloadId: Long?,
        ) = start(item)

        override suspend fun downloadItem(
            item: Item,
            storageIndex: Int,
            maxBitrate: Int?,
            smartQueued: Boolean,
            resumeDownloadId: Long?,
        ) = start(item)

        override suspend fun cancelDownload(item: Item, downloadId: Long) {
            cancelled.add(downloadId)
        }

        override suspend fun retryFailedMediaStreams(item: Item, downloadId: Long?) = Unit

        override suspend fun deleteItem(item: Item, source: ItemSource) = Unit

        override suspend fun getProgress(downloadId: Long?) = error("Not used by the queue")

        override suspend fun getProgress(downloadIds: List<Long>): Map<Long, Downloader.Progress> {
            val now = progress
            return downloadIds.associateWith {
                now[it] ?: Downloader.Progress(EngineStatus.RUNNING, 0, 0L, -1L)
            }
        }

        override suspend fun getActiveDownloads() = active

        override suspend fun savePendingDownload(pending: Downloader.PendingDownload) = Unit

        override suspend fun removePendingDownload(itemId: ItemId) = Unit

        override suspend fun getPendingDownloads() = emptyList<Downloader.PendingDownload>()

        override suspend fun sweepOrphans() = Unit

        override suspend fun finalizeFinishedMediaStreams() = Unit

        override suspend fun finalizeDownload(downloadId: Long): Boolean = finalize()
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L
        const val FINALIZE_MS = 1_500L

        fun episode(number: Int) =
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
    }
}
