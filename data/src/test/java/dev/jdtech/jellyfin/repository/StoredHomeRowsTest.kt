package dev.jdtech.jellyfin.repository

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.jdtech.jellyfin.application.catalog.port.ItemsResult
import dev.jdtech.jellyfin.application.catalog.service.MediaRepositoryImpl
import dev.jdtech.jellyfin.application.catalog.service.StoredLibraries
import dev.jdtech.jellyfin.application.server.port.KnownServerState
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadState
import dev.jdtech.jellyfin.domain.downloads.model.downloadState
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.models.EpisodeEntity
import dev.jdtech.jellyfin.models.ItemSourceEntity
import dev.jdtech.jellyfin.models.MovieEntity
import dev.jdtech.jellyfin.models.SeasonEntity
import dev.jdtech.jellyfin.models.ShowEntity
import dev.jdtech.jellyfin.models.UserDataEntity
import dev.jdtech.jellyfin.testing.FakeResumeThresholdsStore
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#1054): the rows of Home the repository answers from Room while the server is away, as the
 * old Offline Mode filled Home from the downloads: a random pick for the suggestions, what has a
 * resume position, each show's next episode, and the Latest rows of the stored libraries. Only
 * finished downloads of the current server, with the user data of the current user (#718). The
 * server here never answers unless a test says so (see [StoredListsFallbackTest] for the lists
 * of #775).
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class StoredHomeRowsTest {
    private val userId = "00000000-0000-0000-0000-000000000001".toUserId()
    private val otherUserId = "00000000-0000-0000-0000-000000000002".toUserId()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val room =
        Room.inMemoryDatabaseBuilder(context, ServerDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val database: ServerDatabaseDao = room.getServerDatabaseDao()
    private var currentServerId: ServerId? = SERVER_A.toServerId()

    private val knownServerState =
        object : KnownServerState {
            var unreachable = false
            var skipped = 0

            override fun isKnownUnreachable() = unreachable

            override fun onServerSkipped() {
                skipped++
            }
        }

    /** Requests go unanswered by default. */
    private val server = UnansweredServer(userId)

    private val repository: MediaRepositoryImpl by lazy {
        roomMediaRepository(
            context,
            server,
            database,
            currentServer = { currentServerId },
            nextUpMaxDays = { 0 },
            resumeThresholds = FakeResumeThresholdsStore(),
            knownServerState = knownServerState,
        )
    }

    @AfterEach
    fun close() {
        room.close()
    }

    private fun id(n: Int) = ("00000000-0000-0000-0000-0000000001%02d".format(n)).toItemId()

    /** Show [n]: its id; its one season is `showId(n) + 1`, and its specials `showId(n) + 2`. */
    private fun showId(n: Int) = ("00000000-0000-0000-0000-00000000%02d00".format(n)).toItemId()

    private fun seasonId(show: Int, season: Int) =
        ("00000000-0000-0000-0000-00000000%02d%02d".format(show, 90 + season)).toItemId()

    private fun episodeId(show: Int, season: Int, episode: Int) =
        ("00000000-0000-0000-0000-00000000%02d%d%d".format(show, season, episode)).toItemId()

    /** What the downloader leaves behind: the rows first, then the source, then the file. */
    enum class Download {
        FINISHED,
        WRITING,
    }

    private suspend fun storeSource(itemId: ItemId, download: Download, downloadedAt: Long?) {
        val finished = "/storage/downloads/${itemId.asString()}.mkv"
        database.insertSource(
            ItemSourceEntity(
                id = "source-${itemId.asString()}".toMediaSourceId(),
                itemId = itemId,
                name = "Original",
                type = ItemSourceType.LOCAL,
                path = if (download == Download.FINISHED) finished else "$finished.download",
                downloadedAt = downloadedAt.takeIf { download == Download.FINISHED },
            ),
        )
    }

    private suspend fun storeMovie(
        id: ItemId,
        name: String,
        serverId: String = SERVER_A,
        download: Download = Download.FINISHED,
        downloadedAt: Long? = null,
    ) {
        database.insertMovie(
            MovieEntity(
                id = id,
                serverId = serverId.toServerId(),
                name = name,
                originalTitle = null,
                overview = "",
                runtimeTicks = 72_000_000_000L,
                premiereDate = null,
                communityRating = null,
                officialRating = null,
                status = "",
                productionYear = null,
                endDate = null,
                chapters = null,
            ),
        )
        storeSource(id, download, downloadedAt)
    }

    private suspend fun storeShow(show: Int, name: String, serverId: String = SERVER_A) {
        database.insertShow(
            ShowEntity(
                id = showId(show),
                serverId = serverId.toServerId(),
                name = name,
                originalTitle = null,
                overview = "",
                runtimeTicks = 0L,
                communityRating = null,
                officialRating = null,
                status = "Continuing",
                productionYear = 2018,
                endDate = null,
            ),
        )
    }

    /** Episode [episode] of season [season] of show [show] (stored with [storeShow]). */
    private suspend fun storeEpisode(
        show: Int,
        showName: String,
        season: Int,
        episode: Int,
        serverId: String = SERVER_A,
        download: Download = Download.FINISHED,
        downloadedAt: Long? = null,
    ): ItemId {
        database.insertSeason(
            SeasonEntity(
                id = seasonId(show, season),
                seriesId = showId(show),
                name = if (season == 0) "Specials" else "Season $season",
                seriesName = showName,
                overview = "",
                indexNumber = season,
            ),
        )
        val id = episodeId(show, season, episode)
        database.insertEpisode(
            EpisodeEntity(
                id = id,
                serverId = serverId.toServerId(),
                seasonId = seasonId(show, season),
                seriesId = showId(show),
                name = "$showName S${season}E$episode",
                seriesName = showName,
                overview = "",
                indexNumber = episode,
                indexNumberEnd = null,
                parentIndexNumber = season,
                runtimeTicks = 72_000_000_000L,
                premiereDate = null,
                communityRating = null,
                chapters = null,
            ),
        )
        storeSource(id, download, downloadedAt)
        return id
    }

    private suspend fun userData(
        itemId: ItemId,
        user: UserId = userId,
        played: Boolean = false,
        position: Long = 0L,
        lastPlayed: Long? = null,
    ) =
        database.insertUserData(
            UserDataEntity(
                userId = user,
                itemId = itemId,
                played = played,
                favorite = false,
                playbackPositionTicks = position,
                lastPlayedDate = lastPlayed,
            ),
        )

    private suspend fun fails(get: suspend () -> Any?): Boolean = runCatching { get() }.isFailure

    private suspend fun names(get: suspend () -> ItemsResult<*>): List<String> =
        get().items.map { (it as Item).name }

    @Test
    fun `the suggestions are downloaded movies and shows of the current server`() = runBlocking {
        storeMovie(id(1), "Movie")
        storeMovie(id(2), "Still writing", download = Download.WRITING)
        storeMovie(id(3), "Another server's", serverId = SERVER_B)
        storeShow(1, "Show")
        storeEpisode(1, "Show", season = 1, episode = 1)
        storeShow(2, "Show still writing")
        storeEpisode(2, "Show still writing", season = 1, episode = 1, download = Download.WRITING)

        val result = repository.getSuggestions()

        assertTrue(result.fromStore)
        // Shows, not their episodes; in any order: the pick is random.
        assertEquals(setOf(id(1), showId(1)), result.items.map { it.id }.toSet())
    }

    @Test
    fun `the suggestions are at most ten, picked anew each time`() = runBlocking {
        (1..30).forEach { storeMovie(id(it), "Movie $it") }
        val all = (1..30).map { id(it) }.toSet()

        val picks = (1..5).map { repository.getSuggestions().items.map { it.id } }

        picks.forEach { pick ->
            assertEquals(10, pick.size)
            assertEquals(10, pick.toSet().size)
            assertTrue(all.containsAll(pick))
        }
        // Five times the same ten of thirty, in the same order, is not chance.
        assertTrue(picks.toSet().size > 1, "the same pick every time: ${picks.first()}")
    }

    @Test
    fun `continue watching is the downloads with a resume position, the last played first`() =
        runBlocking {
            storeMovie(id(1), "Started earlier")
            storeMovie(id(2), "Not started")
            storeMovie(id(3), "Finished")
            storeMovie(id(4), "Started, still writing", download = Download.WRITING)
            storeMovie(id(5), "Started on another server", serverId = SERVER_B)
            storeMovie(id(6), "Started by someone else")
            storeMovie(id(7), "Never touched")
            storeShow(1, "Show")
            val episode = storeEpisode(1, "Show", season = 1, episode = 2)
            userData(id(1), position = 500L, lastPlayed = 1_000L)
            userData(id(2))
            userData(id(3), played = true, lastPlayed = 9_000L)
            userData(id(4), position = 500L, lastPlayed = 8_000L)
            userData(id(5), position = 500L, lastPlayed = 7_000L)
            userData(id(6), user = otherUserId, position = 500L, lastPlayed = 6_000L)
            userData(episode, position = 700L, lastPlayed = 2_000L)

            val result = repository.getResumeItems()

            assertTrue(result.fromStore)
            assertEquals(listOf(episode, id(1)), result.items.map { it.id })
            // The items a card needs: where to resume, and a download that plays.
            val resumed = result.items.first() as Episode
            assertEquals(700L, resumed.playbackPositionTicks)
            assertEquals(DownloadState.FINISHED, resumed.sources.single().downloadState)
            assertEquals(500L, (result.items.last() as Movie).playbackPositionTicks)
        }

    @Test
    fun `marking an episode played offline removes it from continue watching`() = runBlocking {
        storeShow(1, "Show")
        val started = storeEpisode(1, "Show", season = 1, episode = 1)
        val following = storeEpisode(1, "Show", season = 1, episode = 2)
        userData(started, position = 500L, lastPlayed = 1_000L)
        knownServerState.unreachable = true
        assertEquals(listOf(started), repository.getResumeItems().items.map { it.id })

        repository.markAsPlayed(started)

        val resume = repository.getResumeItems()
        assertTrue(resume.fromStore)
        assertTrue(resume.items.isEmpty())
        assertEquals(listOf(following), repository.getNextUpItems().items.map { it.id })
    }

    @Test
    fun `next up is the downloaded episode after the last one played`() = runBlocking {
        storeShow(1, "Bluey")
        val e1 = storeEpisode(1, "Bluey", season = 1, episode = 1)
        val e2 = storeEpisode(1, "Bluey", season = 1, episode = 2)
        storeEpisode(1, "Bluey", season = 1, episode = 3)
        userData(e1, played = true, lastPlayed = 1_000L)

        val result = repository.getNextUpItems()

        assertTrue(result.fromStore)
        assertEquals(listOf(e2), result.items.map { it.id })
        assertEquals(DownloadState.FINISHED, result.items.single().sources.single().downloadState)
    }

    @Test
    fun `next up crosses seasons and skips what is not downloaded`() = runBlocking {
        storeShow(1, "Bluey")
        val s1e9 = storeEpisode(1, "Bluey", season = 1, episode = 9)
        // The first of season 2 is still being written: the next one that plays is its second.
        storeEpisode(1, "Bluey", season = 2, episode = 1, download = Download.WRITING)
        val s2e2 = storeEpisode(1, "Bluey", season = 2, episode = 2)
        userData(s1e9, played = true, lastPlayed = 1_000L)

        assertEquals(listOf(s2e2), repository.getNextUpItems().items.map { it.id })
    }

    @Test
    fun `next up follows the episodes of a show stored under two names`() = runBlocking {
        // The show was renamed on the server between two downloads: each episode keeps the name
        // of its day, and the newer name sorts first.
        storeShow(1, "Zeta")
        val e1 = storeEpisode(1, "Zeta", season = 1, episode = 1)
        val e2 = storeEpisode(1, "Alpha", season = 1, episode = 2)
        storeEpisode(1, "Zeta", season = 1, episode = 3)
        userData(e1, played = true, lastPlayed = 1_000L)

        assertEquals(listOf(e2), repository.getNextUpItems().items.map { it.id })

        // And a show never watched starts at its first episode, not at the first of a name.
        storeShow(2, "Yankee")
        storeEpisode(2, "Bravo", season = 1, episode = 2)
        val first = storeEpisode(2, "Yankee", season = 1, episode = 1)
        assertEquals(setOf(e2, first), repository.getNextUpItems().items.map { it.id }.toSet())
    }

    @Test
    fun `next up of a show never watched is its first downloaded episode, not a special`() =
        runBlocking {
            storeShow(1, "Bluey")
            storeEpisode(1, "Bluey", season = 0, episode = 1)
            val first = storeEpisode(1, "Bluey", season = 1, episode = 4)
            storeEpisode(1, "Bluey", season = 1, episode = 5)

            assertEquals(listOf(first), repository.getNextUpItems().items.map { it.id })
        }

    @Test
    fun `a show that is watched to its end or whose next episode was started has no next up`() =
        runBlocking {
            storeShow(1, "Finished")
            val last = storeEpisode(1, "Finished", season = 1, episode = 1)
            userData(last, played = true, lastPlayed = 1_000L)
            storeShow(2, "Halfway an episode")
            val seen = storeEpisode(2, "Halfway an episode", season = 1, episode = 1)
            val started = storeEpisode(2, "Halfway an episode", season = 1, episode = 2)
            userData(seen, played = true, lastPlayed = 2_000L)
            userData(started, position = 500L, lastPlayed = 3_000L)

            assertEquals(emptyList(), repository.getNextUpItems().items)
            // That episode is in Continue Watching instead.
            assertEquals(listOf(started), repository.getResumeItems().items.map { it.id })
        }

    @Test
    fun `next up is the current user's and the current server's`() = runBlocking {
        storeShow(1, "Bluey")
        val e1 = storeEpisode(1, "Bluey", season = 1, episode = 1)
        val e2 = storeEpisode(1, "Bluey", season = 1, episode = 2)
        storeShow(2, "Elsewhere", serverId = SERVER_B)
        storeEpisode(2, "Elsewhere", season = 1, episode = 1, serverId = SERVER_B)
        // The other user watched the first one; this user has not.
        userData(e1, user = otherUserId, played = true, lastPlayed = 1_000L)

        assertEquals(listOf(e1), repository.getNextUpItems().items.map { it.id })

        server.userId = otherUserId
        assertEquals(listOf(e2), repository.getNextUpItems().items.map { it.id })
    }

    @Test
    fun `the show watched last comes first in next up`() = runBlocking {
        storeShow(1, "Alpha")
        storeEpisode(1, "Alpha", season = 1, episode = 1)
        storeShow(2, "Beta")
        val beta1 = storeEpisode(2, "Beta", season = 1, episode = 1)
        storeEpisode(2, "Beta", season = 1, episode = 2)
        storeShow(3, "Gamma")
        val gamma1 = storeEpisode(3, "Gamma", season = 1, episode = 1)
        storeEpisode(3, "Gamma", season = 1, episode = 2)
        userData(beta1, played = true, lastPlayed = 1_000L)
        userData(gamma1, played = true, lastPlayed = 2_000L)

        assertEquals(
            listOf("Gamma S1E2", "Beta S1E2", "Alpha S1E1"),
            names { repository.getNextUpItems() },
        )
    }

    @Test
    fun `Home's libraries are the stored ones, and their Latest rows the newest downloads`() =
        runBlocking {
            storeMovie(id(1), "Old download", downloadedAt = 1_000L)
            storeMovie(id(2), "New download", downloadedAt = 3_000L)
            storeMovie(id(3), "Middle download", downloadedAt = 2_000L)
            storeMovie(id(4), "Still writing", download = Download.WRITING)
            storeMovie(id(5), "Another server's", serverId = SERVER_B, downloadedAt = 9_000L)
            storeShow(1, "Show")
            storeEpisode(1, "Show", season = 1, episode = 1, downloadedAt = 4_000L)

            val libraries = repository.getHomeLibraries()

            assertTrue(libraries.fromStore)
            assertEquals(
                listOf(StoredLibraries.MOVIES, StoredLibraries.SHOWS),
                libraries.items.map { it.id },
            )
            assertEquals(
                listOf("New download", "Middle download", "Old download"),
                repository.getLatestMedia(StoredLibraries.MOVIES).map { it.name },
            )
            assertEquals(
                listOf(showId(1)),
                repository.getLatestMedia(StoredLibraries.SHOWS).map { it.id },
            )
        }

    @Test
    fun `a server known to be away is not asked for the rows`() = runBlocking {
        storeMovie(id(1), "Movie")
        userData(id(1), position = 500L, lastPlayed = 1_000L)
        knownServerState.unreachable = true
        // Any request that did reach the server would fail the row.
        server.failure = { ServerException.HttpStatus(500) }

        assertTrue(repository.getSuggestions().fromStore)
        assertEquals(listOf(id(1)), repository.getResumeItems().items.map { it.id })
        assertTrue(repository.getNextUpItems().fromStore)
        assertTrue(repository.getHomeLibraries().fromStore)
        // Each skipped request asks whether the server is back.
        assertEquals(4, knownServerState.skipped)
    }

    @Test
    fun `with downloads but nothing to continue the rows are empty, not failed`() = runBlocking {
        storeMovie(id(1), "Not started")

        val resume = repository.getResumeItems()
        val nextUp = repository.getNextUpItems()

        assertTrue(resume.fromStore && nextUp.fromStore)
        assertEquals(emptyList(), resume.items)
        assertEquals(emptyList(), nextUp.items)
    }

    @Test
    fun `with nothing downloaded the server's error surfaces for every row`() = runBlocking {
        // TV, or a phone without downloads: Home's error page, as before.
        suspend fun allFail() =
            fails { repository.getSuggestions() } &&
                fails { repository.getResumeItems() } &&
                fails { repository.getNextUpItems() } &&
                fails { repository.getHomeLibraries() }
        assertTrue(allFail(), "nothing stored")

        knownServerState.unreachable = true
        assertTrue(allFail(), "known to be away")

        // Only an unfinished download, or another server's: nothing to play, so the same.
        storeMovie(id(1), "Writing", download = Download.WRITING)
        storeMovie(id(2), "Another server's", serverId = SERVER_B)
        userData(id(1), position = 500L, lastPlayed = 1_000L)
        userData(id(2), position = 500L, lastPlayed = 1_000L)
        assertTrue(allFail(), "nothing finished of this server")
        assertEquals(0, knownServerState.skipped)

        currentServerId = null
        assertTrue(allFail(), "no current server")
    }

    @Test
    fun `an error the server answered with surfaces, also with downloads`() = runBlocking {
        // The server is there and says no: an error to show, not a reason to show less.
        storeMovie(id(1), "Movie")
        userData(id(1), position = 500L, lastPlayed = 1_000L)
        server.failure = { ServerException.HttpStatus(500) }

        assertTrue(fails { repository.getSuggestions() })
        assertTrue(fails { repository.getResumeItems() })
        assertTrue(fails { repository.getNextUpItems() })
        assertTrue(fails { repository.getHomeLibraries() })
        assertFalse(fails { repository.getLatestMedia(StoredLibraries.MOVIES) })
    }

    private companion object {
        const val SERVER_A = "server-a"
        const val SERVER_B = "server-b"
    }
}
