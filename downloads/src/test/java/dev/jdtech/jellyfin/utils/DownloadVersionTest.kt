package dev.jdtech.jellyfin.utils

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.service.asEarlierVersion
import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.database.RoomDownloadStore
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import dev.jdtech.jellyfin.domain.downloads.rule.estimateCappedDownloadSize
import dev.jdtech.jellyfin.models.EpisodeEntity
import dev.jdtech.jellyfin.models.ItemSourceEntity
import dev.jdtech.jellyfin.models.MovieEntity
import dev.jdtech.jellyfin.models.SeasonEntity
import dev.jdtech.jellyfin.models.ShowEntity
import dev.jdtech.jellyfin.models.toEpisode
import dev.jdtech.jellyfin.models.toMovie
import dev.jdtech.jellyfin.testing.FakeRoles
import dev.jdtech.jellyfin.testing.TestCurrentServerId
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import dev.jdtech.jellyfin.testing.kotlinName
import dev.jdtech.jellyfin.utils.download.MediaDownloadEngine
import javax.inject.Provider
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowStatFs

/**
 * CE (#1294): a download with a quality cap takes a version that fits under it before the server
 * transcodes the default one. Each version here is too large for the storage, so the refusal names
 * the size of the version the downloader chose.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class DownloadVersionTest {
    private val movieId = "00000000-0000-0000-0000-000000000040".toItemId()
    private val userId = "00000000-0000-0000-0000-0000000000a1".toUserId()
    private val serverId = "server-a".toServerId()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val room =
        Room.inMemoryDatabaseBuilder(context, ServerDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val database: ServerDatabaseDao = room.getServerDatabaseDao()

    /** What the server answers with for the movie's sources. */
    private var serverSources: List<ItemSource> = emptyList()

    private val downloader: DownloaderImpl by lazy {
        val repository =
            FakeRoles(ItemCatalog::class, PlaybackMedia::class, CurrentAccount::class) {
                _,
                method,
                _ ->
                when (method.kotlinName) {
                    "getMediaSources" -> serverSources
                    "getServerSegments" -> emptyList<Any>()
                    "getShow" -> show
                    "getSeason" -> season
                    "getUserId" -> userId
                    else -> throw IllegalStateException(method.kotlinName)
                }
            }
        val store = RoomDownloadStore(database)
        DownloaderImpl(
            context,
            store,
            store,
            store,
            store,
            store,
            store,
            store,
            Provider { repository.role() },
            Provider { repository.role() },
            Provider { repository.role() },
            TestDownloadSettings(),
            TestCurrentServerId(serverId),
            Provider { WorkManager.getInstance(context) },
            MediaDownloadEngine(OkHttpClient(), Online),
        )
    }

    @BeforeEach
    fun mountStorage() {
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED)
        for (external in context.getExternalFilesDirs(null)) {
            ShadowEnvironment.setExternalStorageState(external, Environment.MEDIA_MOUNTED)
        }
    }

    @AfterEach
    fun close() {
        room.close()
    }

    private suspend fun movie(): Movie {
        database.insertMovie(
            MovieEntity(
                id = movieId,
                serverId = serverId,
                name = "Movie",
                originalTitle = null,
                overview = "",
                runtimeTicks = 0L,
                premiereDate = null,
                communityRating = null,
                officialRating = null,
                status = "",
                productionYear = null,
                endDate = null,
                chapters = null,
            ),
        )
        return database.getMovie(movieId).toMovie(database, userId)
    }

    private fun version(name: String, size: Long, bitrate: Int, transcoded: Boolean) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = ItemSourceType.REMOTE,
            path = "http://server.invalid/Videos/$name/stream",
            size = size,
            mediaStreams = emptyList(),
            transcoded = transcoded,
            bitrate = bitrate,
            runtimeTicks = 120 * Ticks.PER_MINUTE,
        )

    /** Free space and a WorkManager, so that a start gets past the storage check and stores. */
    private fun roomOnTheDevice() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        for (external in context.getExternalFilesDirs(null)) {
            ShadowStatFs.registerStats(external.path, 1024, 1024, 1024)
        }
    }

    private fun refusedSize(start: DownloadStart): Long {
        val failed = assertIs<DownloadStart.Failed>(start)
        return assertIs<DownloadFailure.NotEnoughStorage>(failed.reason).neededBytes
    }

    @Test
    fun `under a cap the version that fits is downloaded, not the default transcoded`(): Unit =
        runBlocking {
            serverSources =
                listOf(
                    version("2160p", LARGE, 60_000_000, transcoded = true),
                    version("1080p", SMALL, 8_000_000, transcoded = false),
                )

            val start = downloader.downloadItem(movie(), maxBitrate = 10_000_000)

            assertEquals(SMALL, refusedSize(start))
        }

    @Test
    fun `without a cap the default version is downloaded`(): Unit = runBlocking {
        serverSources =
            listOf(
                version("2160p", LARGE, 60_000_000, transcoded = false),
                version("1080p", SMALL, 8_000_000, transcoded = false),
            )

        val start = downloader.downloadItem(movie(), maxBitrate = null)

        assertEquals(LARGE, refusedSize(start))
    }

    @Test
    fun `a named version is downloaded, also when another one fits under the cap`(): Unit =
        runBlocking {
            serverSources =
                listOf(
                    version("2160p", LARGE, 60_000_000, transcoded = false),
                    version("1080p", SMALL, 8_000_000, transcoded = false),
                )

            // Without a name the cap takes 1080p, which fits; the name asks for the larger file.
            val start =
                downloader.downloadItem(
                    movie(),
                    maxBitrate = 10_000_000,
                    sourceId = "2160p".toMediaSourceId(),
                )

            assertEquals(LARGE, refusedSize(start))
        }

    @Test
    fun `the space a conversion needs goes by the runtime of the version taken`(): Unit =
        runBlocking {
            // A cut far longer than the item says, so that its conversion cannot fit.
            val runtime = 100_000_000_000L * Ticks.PER_SECOND
            serverSources =
                listOf(
                    version("theatrical", SMALL, 8_000_000, transcoded = false),
                    version("extended", SMALL, 60_000_000, transcoded = true)
                        .copy(runtimeTicks = runtime),
                )

            val start =
                downloader.downloadItem(
                    movie(),
                    maxBitrate = 1_000_000,
                    sourceId = "extended".toMediaSourceId(),
                )

            assertEquals(estimateCappedDownloadSize(runtime, 1_000_000), refusedSize(start))
        }

    @Test
    fun `a named version the server no longer has fails, and no other is taken`(): Unit =
        runBlocking {
            serverSources = listOf(version("2160p", LARGE, 60_000_000, transcoded = false))

            val start = downloader.downloadItem(movie(), sourceId = "1080p".toMediaSourceId())

            val failed = assertIs<DownloadStart.Failed>(start)
            assertEquals(DownloadFailure.VersionGone, failed.reason)
        }

    private val showId = "00000000-0000-0000-0000-000000000050".toItemId()
    private val seasonId = "00000000-0000-0000-0000-000000000051".toItemId()

    private val show =
        Show(
            id = showId,
            name = "Show",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            seasons = emptyList(),
            genres = emptyList(),
            people = emptyList(),
            runtimeTicks = 0L,
            unplayedItemCount = null,
            communityRating = null,
            officialRating = null,
            status = "Continuing",
            productionYear = 2024,
            endDate = null,
            trailer = null,
            canDownload = true,
            canPlay = true,
            played = false,
            favorite = false,
            images = ItemImages(),
        )

    private val season =
        Season(
            id = seasonId,
            name = "Season 1",
            seriesId = showId,
            seriesName = "Show",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            indexNumber = 1,
            episodes = emptyList(),
            unplayedItemCount = null,
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = true,
            images = ItemImages(),
        )

    private suspend fun episode(index: Int): Episode {
        val id = "00000000-0000-0000-0000-00000000006$index".toItemId()
        database.insertShow(
            ShowEntity(
                id = showId,
                serverId = serverId,
                name = "Show",
                originalTitle = null,
                overview = "",
                runtimeTicks = 0L,
                communityRating = null,
                officialRating = null,
                status = "Continuing",
                productionYear = 2024,
                endDate = null,
            ),
        )
        database.insertSeason(
            SeasonEntity(
                id = seasonId,
                seriesId = showId,
                name = "Season 1",
                seriesName = "Show",
                overview = "",
                indexNumber = 1,
            ),
        )
        database.insertEpisode(
            EpisodeEntity(
                id = id,
                serverId = serverId,
                seasonId = seasonId,
                seriesId = showId,
                name = "Episode $index",
                seriesName = "Show",
                overview = "",
                indexNumber = index,
                indexNumberEnd = null,
                parentIndexNumber = 1,
                runtimeTicks = 0L,
                premiereDate = null,
                communityRating = null,
                chapters = null,
            ),
        )
        return database.getEpisode(id).toEpisode(database, userId)
    }

    /** The first episode is downloaded as its 720p version, asked with [cap]. */
    private suspend fun firstEpisodeTook720p(cap: Int?) {
        val first = episode(1)
        database.insertSource(
            ItemSourceEntity(
                id = "e1-720p".toMediaSourceId(),
                itemId = first.id,
                name = "720p",
                type = ItemSourceType.LOCAL,
                path = "/downloads/Show/S01E01.mkv",
                downloadMaxBitrate = cap,
                downloadedAt = 1_000L,
                videoHeight = 720,
                bitrate = 4_000_000,
                transcoded = false,
            ),
        )
    }

    @Test
    fun `the next episode takes the version the series' earlier download took`(): Unit =
        runBlocking {
            firstEpisodeTook720p(cap = null)
            serverSources =
                listOf(
                    version("2160p", LARGE, 60_000_000, transcoded = false),
                    version("720p", SMALL, 4_000_000, transcoded = false),
                )

            val start = downloader.downloadItem(episode(2))

            assertEquals(SMALL, refusedSize(start))
        }

    @Test
    fun `another cap than the earlier download's is a new choice`(): Unit = runBlocking {
        firstEpisodeTook720p(cap = 2_000_000)
        serverSources =
            listOf(
                version("2160p", LARGE, 60_000_000, transcoded = false),
                version("720p", SMALL, 4_000_000, transcoded = false),
            )

        val start = downloader.downloadItem(episode(2))

        assertEquals(LARGE, refusedSize(start))
    }

    @Test
    fun `a movie has no series to follow`(): Unit = runBlocking {
        firstEpisodeTook720p(cap = null)
        serverSources =
            listOf(
                version("2160p", LARGE, 60_000_000, transcoded = false),
                version("720p", SMALL, 4_000_000, transcoded = false),
            )

        val start = downloader.downloadItem(movie())

        assertEquals(LARGE, refusedSize(start))
    }

    @Test
    fun `what the queue was told the download should be like decides, with nothing earlier`():
        Unit = runBlocking {
        serverSources =
            listOf(
                version("2160p", LARGE, 60_000_000, transcoded = false),
                version("720p", SMALL, 4_000_000, transcoded = false),
            )

        val start =
            downloader.downloadItem(episode(2), like = EarlierVersion("720p", 720, 4_000_000))

        assertEquals(SMALL, refusedSize(start))
    }

    @Test
    fun `what the queue was told goes before what the series' nearest download says`(): Unit =
        runBlocking {
            firstEpisodeTook720p(cap = null)
            serverSources =
                listOf(
                    version("2160p", LARGE, 60_000_000, transcoded = false),
                    version("720p", SMALL, 4_000_000, transcoded = false),
                )

            val start = downloader.downloadItem(episode(2), like = EarlierVersion("2160p"))

            assertEquals(LARGE, refusedSize(start))
        }

    @Test
    fun `a named version is taken whatever the download should be like`(): Unit = runBlocking {
        serverSources =
            listOf(
                version("2160p", LARGE, 60_000_000, transcoded = false),
                version("720p", SMALL, 4_000_000, transcoded = false),
            )

        val start =
            downloader.downloadItem(
                episode(2),
                sourceId = "2160p".toMediaSourceId(),
                like = EarlierVersion("720p", 720, 4_000_000),
            )

        assertEquals(LARGE, refusedSize(start))
    }

    // #1309: the episode lacks the version the series takes. It takes its closest and keeps the
    // choice, so the episode after it is compared with the choice and not with what this one took.
    @Test
    fun `a started download keeps what it was meant to be like, also when it took another`(): Unit =
        runBlocking {
            val second = episode(2)
            serverSources = listOf(version("2160p", 1_000L, 60_000_000, transcoded = false))
            val choice = EarlierVersion("720p", 720, 4_000_000)

            roomOnTheDevice()

            assertIs<DownloadStart.Started>(downloader.downloadItem(second, like = choice))

            val stored = RoomDownloadStore(database).sources(second.id).single()
            assertEquals("2160p", stored.name)
            assertEquals(choice, stored.like)
            assertEquals(choice, stored.asEarlierVersion())
        }

    @Test
    fun `a named download keeps nothing it was meant to be like`(): Unit = runBlocking {
        val second = episode(2)
        serverSources = listOf(version("2160p", 1_000L, 60_000_000, transcoded = false))

        roomOnTheDevice()
        assertIs<DownloadStart.Started>(
            downloader.downloadItem(second, sourceId = "2160p".toMediaSourceId()),
        )

        val stored = RoomDownloadStore(database).sources(second.id).single()
        assertEquals(null, stored.like)
        assertEquals(EarlierVersion("2160p", null, 60_000_000), stored.asEarlierVersion())
    }

    @Test
    fun `a stored download keeps the height, the bitrate and whether it was converted`(): Unit =
        runBlocking {
            val store = RoomDownloadStore(database)
            val video =
                MediaStream(
                    title = "",
                    displayTitle = null,
                    language = "",
                    type = MediaStreamType.VIDEO,
                    codec = "h264",
                    profile = null,
                    isExternal = false,
                    path = null,
                    channelLayout = null,
                    videoRangeType = null,
                    height = 1080,
                    width = 1920,
                    videoDoViTitle = null,
                )
            val taken =
                version("1080p", SMALL, 8_000_000, transcoded = true)
                    .copy(mediaStreams = listOf(video))

            store.insertSource(movieId, taken, "/downloads/Movie.ts.download", 7L, 4_000_000, false)

            val stored = store.sources(movieId).single()
            assertEquals(1080, stored.height)
            assertEquals(8_000_000, stored.bitrate)
            assertEquals(true, stored.transcoded)
        }

    private object Online : NetworkConnectivity {
        override fun isOnline() = true

        override fun isMetered() = false

        override fun isRoaming() = false
    }

    private companion object {
        const val LARGE = Long.MAX_VALUE / 4
        const val SMALL = Long.MAX_VALUE / 8
    }
}
