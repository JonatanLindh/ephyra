package dev.jdtech.jellyfin.player.cast

import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * Unit tests for [CastPlaylistOrder] and [queueInsertPosition]: which items the receiver's queue
 * gets around the current one, and where (#626).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CastPlaylistOrderTest {

    private val episode1 = item("Episode 1")
    private val episode2 = item("Episode 2")
    private val episode3 = item("Episode 3")
    private val movie = item("Movie")

    @Test
    fun `an item that was only added has no neighbours`() {
        val order = CastPlaylistOrder()
        order.add(episode1)

        assertNull(order.next(episode1.itemId))
        assertNull(order.previous(episode1.itemId))
        assertFalse(order.hasNext(episode1.itemId))
        assertFalse(order.hasPrevious(episode1.itemId))
    }

    @Test
    fun `the neighbours of an item are known in both directions`() {
        val order = CastPlaylistOrder()
        order.add(episode2)
        order.setNeighbours(episode2.itemId, next = episode3, previous = episode1)

        assertEquals(episode3, order.next(episode2.itemId))
        assertEquals(episode1, order.previous(episode2.itemId))
        assertTrue(order.hasNext(episode2.itemId))
        assertTrue(order.hasPrevious(episode2.itemId))
        // The receiver moves on to episode 3: its previous item needs no asking.
        assertEquals(episode2, order.previous(episode3.itemId))
        assertEquals(episode2, order.next(episode1.itemId))
        assertNull(order.next(episode3.itemId))
        assertNull(order.previous(episode1.itemId))
    }

    @Test
    fun `the first item of a playlist has a next item after the first load`() {
        // The first test on a real receiver: episode 1 played and nothing came after it.
        val order = CastPlaylistOrder()
        order.add(episode1)
        order.setNeighbours(episode1.itemId, next = episode2, previous = null)

        assertTrue(order.hasNext(episode1.itemId))
        assertFalse(order.hasPrevious(episode1.itemId))
        assertEquals(
            QueueInsert.AtEnd,
            queueInsertPosition(
                queue = listOf(ReceiverQueueItem(1, episode1.itemId)),
                currentQueueItemId = 1,
                current = episode1.itemId,
                itemId = episode2.itemId,
                before = false,
            ),
        )
    }

    @Test
    fun `a neighbour stays known when the playlist manager does not give it again`() {
        // The manager hands each item out once. After an audio switch replaced the receiver's
        // queue it is asked again and answers nothing, and the neighbours still have to be queued.
        val order = CastPlaylistOrder()
        order.add(episode2)
        order.setNeighbours(episode2.itemId, next = episode3, previous = episode1)
        order.setNeighbours(episode2.itemId, next = null, previous = null)

        assertEquals(episode3, order.next(episode2.itemId))
        assertEquals(episode1, order.previous(episode2.itemId))

        // The load left the receiver with the current item only, under a new queue item id.
        val queue = listOf(ReceiverQueueItem(7, episode2.itemId))
        assertEquals(
            QueueInsert.AtEnd,
            queueInsertPosition(queue, 7, episode2.itemId, episode3.itemId, before = false),
        )
        assertEquals(
            QueueInsert.Before(7),
            queueInsertPosition(queue, 7, episode2.itemId, episode1.itemId, before = true),
        )
    }

    @Test
    fun `a new playlist knows nothing of the last one`() {
        val order = CastPlaylistOrder()
        order.add(episode1)
        order.setNeighbours(episode1.itemId, next = episode2, previous = null)

        order.clear()
        order.add(movie)

        assertNull(order.next(episode1.itemId))
        assertNull(order.previous(episode2.itemId))
        assertFalse(order.hasNext(movie.itemId))
        assertFalse(order.hasPrevious(movie.itemId))
    }

    @Test
    fun `a restored session starts its playlist over`() {
        val order = CastPlaylistOrder()
        order.add(episode1)
        order.setNeighbours(episode1.itemId, next = episode2, previous = null)

        order.restart(episode2)

        assertNull(order.previous(episode2.itemId))
        assertNull(order.next(episode1.itemId))
        order.setNeighbours(episode2.itemId, next = episode3, previous = episode1)
        assertEquals(episode3, order.next(episode2.itemId))
    }

    @Test
    fun `the old show's next episode is not queued behind an item that was started since`() {
        // Episode 1 plays and the user starts a movie. Until the load reaches the receiver it
        // still plays episode 1; once it has, the queue is the movie alone.
        val stillTheEpisode = listOf(ReceiverQueueItem(1, episode1.itemId))
        val theMovie = listOf(ReceiverQueueItem(2, movie.itemId))

        // Asked for the movie's neighbours while the receiver is not on the movie yet.
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(stillTheEpisode, 1, movie.itemId, episode2.itemId, before = false),
        )
        // Asked for episode 1's neighbours when the receiver has left it.
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(theMovie, 2, episode1.itemId, episode2.itemId, before = false),
        )
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(theMovie, 2, episode1.itemId, episode2.itemId, before = true),
        )
    }

    @Test
    fun `the next item goes right after the current one`() {
        val queue =
            listOf(
                ReceiverQueueItem(1, episode1.itemId),
                ReceiverQueueItem(2, episode2.itemId),
                ReceiverQueueItem(3, movie.itemId),
            )

        // In front of the item that follows the current one.
        assertEquals(
            QueueInsert.Before(3),
            queueInsertPosition(queue, 2, episode2.itemId, episode3.itemId, before = false),
        )
        // The current item is the last: at the end.
        assertEquals(
            QueueInsert.AtEnd,
            queueInsertPosition(queue.take(2), 2, episode2.itemId, episode3.itemId, before = false),
        )
    }

    @Test
    fun `the previous item goes right before the current one`() {
        val queue =
            listOf(ReceiverQueueItem(4, episode2.itemId), ReceiverQueueItem(5, episode3.itemId))

        assertEquals(
            QueueInsert.Before(4),
            queueInsertPosition(queue, 4, episode2.itemId, episode1.itemId, before = true),
        )
        assertEquals(
            QueueInsert.Before(5),
            queueInsertPosition(queue, 5, episode3.itemId, movie.itemId, before = true),
        )
    }

    @Test
    fun `an item that is in the queue is not queued again`() {
        val queue =
            listOf(
                ReceiverQueueItem(1, episode1.itemId),
                ReceiverQueueItem(2, episode2.itemId),
                ReceiverQueueItem(3, episode3.itemId),
            )

        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(queue, 2, episode2.itemId, episode3.itemId, before = false),
        )
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(queue, 2, episode2.itemId, episode1.itemId, before = true),
        )
    }

    @Test
    fun `a load whose queue the receiver has not sent yet still gets its neighbours`() {
        // #922: right after a load the status names queue item 1 and carries its media, but lists
        // no queue items. The neighbours go around that one item.
        val queue = receiverQueue(emptyList(), 1, loadedItemId = episode2.itemId)

        assertEquals(listOf(ReceiverQueueItem(1, episode2.itemId)), queue)
        assertEquals(
            QueueInsert.AtEnd,
            queueInsertPosition(queue, 1, episode2.itemId, episode3.itemId, before = false),
        )
        assertEquals(
            QueueInsert.Before(1),
            queueInsertPosition(queue, 1, episode2.itemId, episode1.itemId, before = true),
        )
    }

    @Test
    fun `the queue the receiver sent is taken as it is`() {
        val items = listOf(ReceiverQueueItem(1, episode1.itemId), ReceiverQueueItem(2, null))

        assertEquals(items, receiverQueue(items, 2, loadedItemId = episode2.itemId))
        // Without a current queue item or media there is nothing to stand in for the queue.
        assertEquals(
            emptyList<ReceiverQueueItem>(),
            receiverQueue(emptyList(), NO_QUEUE_ITEM, episode1.itemId),
        )
        assertEquals(
            emptyList<ReceiverQueueItem>(),
            receiverQueue(emptyList(), 1, loadedItemId = null),
        )
    }

    @Test
    fun `a load of another item does not get the neighbours of this one`() {
        // The receiver already loaded something else when the neighbours of episode 2 came back.
        val queue = receiverQueue(emptyList(), 1, loadedItemId = movie.itemId)

        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(queue, 1, episode2.itemId, episode3.itemId, before = false),
        )
    }

    @Test
    fun `nothing is queued when the receiver's current item is not known`() {
        // No queue yet, a current id that is not in the queue, or an item of another sender.
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(emptyList(), 0, episode1.itemId, episode2.itemId, before = false),
        )
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(
                listOf(ReceiverQueueItem(1, episode1.itemId)),
                9,
                episode1.itemId,
                episode2.itemId,
                before = false,
            ),
        )
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(
                listOf(ReceiverQueueItem(1, null)),
                1,
                episode1.itemId,
                episode2.itemId,
                before = true,
            ),
        )
    }

    @Test
    fun `next is published before the second lookup can cancel`() = runBlocking {
        val order = CastPlaylistOrder()
        var nextHandedOut = false
        val next: suspend () -> PlayerItem? = {
            if (nextHandedOut) null else episode3.also { nextHandedOut = true }
        }
        val cancellation = CancellationException("previous lookup cancelled")
        val published = mutableListOf<PlayerItem?>()

        assertSame(
            cancellation,
            assertFailsWith<CancellationException> {
                order.loadNeighbours(
                    episode2.itemId,
                    next,
                    previous = {
                        assertEquals(listOf<PlayerItem?>(episode3), published)
                        throw cancellation
                    },
                    isCurrentPlaylist = { true },
                    onNextLoaded = { published += order.next(episode2.itemId) },
                )
            },
        )
        assertSame(episode3, order.next(episode2.itemId))
        assertNull(order.previous(episode2.itemId))

        order.loadNeighbours(episode2.itemId, next, { episode1 }, { true })
        assertSame(episode3, order.next(episode2.itemId))
        assertSame(episode1, order.previous(episode2.itemId))
    }

    @Test
    fun `a replaced playlist does not accept a late first lookup`() = runBlocking {
        val order = CastPlaylistOrder()
        var previousCalled = false

        assertFalse(
            order.loadNeighbours(
                episode2.itemId,
                next = {
                    order.restart(movie)
                    episode3
                },
                previous = {
                    previousCalled = true
                    episode1
                },
                isCurrentPlaylist = { false },
                onNextLoaded = { error("A stale next result must not be published") },
            ),
        )
        assertFalse(previousCalled)
        assertNull(order.next(episode2.itemId))
    }

    @Test
    fun `a replaced playlist does not accept a late second lookup`() = runBlocking {
        val order = CastPlaylistOrder()
        var current = true

        assertFalse(
            order.loadNeighbours(
                episode2.itemId,
                next = { episode3 },
                previous = {
                    order.restart(movie)
                    current = false
                    episode1
                },
                isCurrentPlaylist = { current },
            ),
        )
        assertNull(order.next(episode2.itemId))
        assertNull(order.previous(episode2.itemId))
    }

    @Test
    fun `publishing next does not repeat it when previous is inserted`() = runBlocking {
        val order = CastPlaylistOrder()
        order.add(episode2)
        val queue = mutableListOf(ReceiverQueueItem(7, episode2.itemId))
        val currentQueueItemId = 7
        order.loadNeighbours(
            episode2.itemId,
            next = { episode3 },
            previous = {
                // Next reached the receiver before Previous was requested.
                assertEquals(listOf(episode2.itemId, episode3.itemId), queue.map { it.itemId })
                episode1
            },
            isCurrentPlaylist = { true },
            onNextLoaded = {
                assertEquals(
                    QueueInsert.AtEnd,
                    queueInsertPosition(
                        queue,
                        currentQueueItemId,
                        episode2.itemId,
                        episode3.itemId,
                        false,
                    ),
                )
                queue += ReceiverQueueItem(8, episode3.itemId)
            },
        )
        assertEquals(
            QueueInsert.Before(currentQueueItemId),
            queueInsertPosition(queue, currentQueueItemId, episode2.itemId, episode1.itemId, true),
        )
        queue.add(0, ReceiverQueueItem(9, episode1.itemId))
        assertEquals(
            QueueInsert.Skip,
            queueInsertPosition(queue, currentQueueItemId, episode2.itemId, episode3.itemId, false),
        )
        assertEquals(
            listOf(episode1.itemId, episode2.itemId, episode3.itemId),
            queue.map { it.itemId },
        )
    }

    @Test
    fun `a playlist replaced while publishing next does not request previous`() = runBlocking {
        val order = CastPlaylistOrder()
        var current = true
        var previousCalled = false
        assertFalse(
            order.loadNeighbours(
                episode2.itemId,
                next = { episode3 },
                previous = {
                    previousCalled = true
                    episode1
                },
                isCurrentPlaylist = { current },
                onNextLoaded = {
                    order.restart(movie)
                    current = false
                },
            ),
        )
        assertFalse(previousCalled)
        assertNull(order.next(episode2.itemId))
    }

    @Test
    fun `previous is published while next receiver insertion is suspended`() = runTest {
        val order = CastPlaylistOrder()
        val receiverReady = CompletableDeferred<Unit>()
        var nextStarted = false
        var nextInserted = false
        var previousPublished = false
        val owner = launch {
            superviseCastQueue(onFailure = { throw AssertionError(it) }) { insert ->
                order.loadNeighbours(
                    episode2.itemId,
                    next = { episode3 },
                    previous = { episode1 },
                    isCurrentPlaylist = { true },
                    onNextLoaded = {
                        insert {
                            nextStarted = true
                            receiverReady.await()
                            nextInserted = true
                        }
                    },
                )
                previousPublished = order.previous(episode2.itemId) == episode1
            }
        }
        runCurrent()
        assertTrue(nextStarted)
        assertTrue(previousPublished)
        assertFalse(nextInserted)
        receiverReady.complete(Unit)
        owner.join()
        assertTrue(nextInserted)
    }

    @Test
    fun `lookup cancellation does not cancel an accepted next insertion`() = runTest {
        val order = CastPlaylistOrder()
        val receiverReady = CompletableDeferred<Unit>()
        val cancellation = CancellationException("previous lookup")
        var lookupFailure: Throwable? = null
        var inserted = 0
        val owner = launch {
            superviseCastQueue(onFailure = { throw AssertionError(it) }) { insert ->
                currentCoroutineContext()[Job]!!.invokeOnCompletion { lookupFailure = it }
                order.loadNeighbours(
                    episode2.itemId,
                    next = { episode3 },
                    previous = { throw cancellation },
                    isCurrentPlaylist = { true },
                    onNextLoaded = {
                        insert {
                            receiverReady.await()
                            inserted++
                        }
                    },
                )
            }
        }
        runCurrent()
        assertSame(cancellation, lookupFailure)
        assertSame(episode3, order.next(episode2.itemId))
        assertTrue(owner.isActive)
        receiverReady.complete(Unit)
        owner.join()
        assertEquals(1, inserted)
        assertFalse(owner.isCancelled)
    }

    @Test
    fun `superseding the visit cancels lookup and insertion children`() = runTest {
        val blocked = CompletableDeferred<Unit>()
        var lookup: Job? = null
        var insertion: Job? = null
        val owner = launch {
            superviseCastQueue(onFailure = { throw AssertionError(it) }) { insert ->
                lookup = currentCoroutineContext()[Job]
                insert {
                    insertion = currentCoroutineContext()[Job]
                    blocked.await()
                }
                blocked.await()
            }
        }
        runCurrent()
        owner.cancelAndJoin()
        assertTrue(lookup?.isCancelled == true)
        assertTrue(insertion?.isCancelled == true)
    }

    @Test
    fun `ordinary lookup and insertion failures reach the existing error boundary`() = runTest {
        val lookupFailure = IllegalStateException("lookup")
        val insertionFailure = IllegalArgumentException("receiver")
        val failures = mutableListOf<Exception>()
        superviseCastQueue(onFailure = { failures += it }) { insert ->
            insert { throw insertionFailure }
            throw lookupFailure
        }
        assertEquals(setOf(lookupFailure, insertionFailure), failures.toSet())
    }

    private fun item(name: String) =
        PlayerItem(
            name = name,
            itemId = UUID.randomUUID().toString().toItemId(),
            mediaSourceId = "source".toMediaSourceId(),
            playbackPosition = 0L,
        )
}
