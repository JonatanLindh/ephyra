package dev.jdtech.jellyfin.utils

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.database.RoomDownloadStore
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.domain.downloads.rule.estimateCappedDownloadSize
import dev.jdtech.jellyfin.models.MovieEntity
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
            Provider { error("No WorkManager in this test") },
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
