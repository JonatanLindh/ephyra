package dev.jdtech.jellyfin.application.playback.service

import dev.jdtech.jellyfin.domain.catalog.model.Chapter
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.testing.ContractLibrary
import dev.jdtech.jellyfin.testing.FakeLibrary
import dev.jdtech.jellyfin.testing.FakeMediaServer
import dev.jdtech.jellyfin.testing.FakeRepositoryStores
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/**
 * CE (#594): the episode a show's Play starts is the next-up one, which the server sends without
 * trickplay and chapters. The player gets the episode as its own page has it. Moved from
 * `PlaylistManagerNextUpTest` in `player/local` (#970, step 17).
 *
 * #771: over the real repository and a [FakeMediaServer], which sends next up the way Jellyfin
 * does, instead of a reflection fake of the repository. The contract library's next-up episode is
 * given chapters here; its trickplay is the library's.
 */
class PlayQueueNextUpTest {
    private val seriesId = ContractLibrary.series.id
    private val episodeId = ContractLibrary.nextUp.id

    private val library =
        object : FakeLibrary by ContractLibrary {
            override val items =
                ContractLibrary.items.map {
                    if (it.id == episodeId) {
                        (it as Episode).copy(
                            chapters = listOf(Chapter(0L, "Opening"), Chapter(60_000L, "Part One")),
                        )
                    } else it
                }
        }
    private val server = FakeMediaServer(library)

    @Test
    fun `the show's next-up episode starts with its trickplay and chapters`() {
        val queue = repository().let { playQueue(it, it) }

        val start = runBlocking { queue.startWith(seriesId, ItemKind.SERIES) }

        assertNotNull(start)
        val item = start.item as Episode
        assertEquals(episodeId, item.id)
        val source = assertNotNull(start.sources).single()
        assertEquals(320, item.trickplayInfo?.get(source.id)?.width)
        assertEquals(listOf("Opening", "Part One"), item.chapters.map { it.name })
        // The sources are asked for once, next to the episode, and handed on with it.
        assertEquals(1, server.calls.count { it == "sources" })
    }

    @Test
    fun `the next-up episode still plays when the full episode cannot be fetched`() {
        server.failWith(ServerException.HttpStatus(500), only = setOf("episode"))
        val queue = repository().let { playQueue(it, it) }

        val start = runBlocking { queue.startWith(seriesId, ItemKind.SERIES) }

        assertNotNull(start)
        val item = start.item as Episode
        assertEquals(episodeId, item.id)
        val source = assertNotNull(start.sources).single()
        assertNull(item.trickplayInfo?.get(source.id))
    }

    // #966: the repository over stores that hold nothing; every setting at its default (no current
    // server, no Next Up limit).
    private fun repository() = FakeRepositoryStores().repository(server)
}
