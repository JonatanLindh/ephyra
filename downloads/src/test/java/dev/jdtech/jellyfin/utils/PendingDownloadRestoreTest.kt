package dev.jdtech.jellyfin.utils

import android.app.Application
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.application.downloads.port.QueuedDownloads
import dev.jdtech.jellyfin.application.downloads.port.StoredPendingDownload
import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.database.RoomDownloadStore
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.testing.FakeRoles
import dev.jdtech.jellyfin.testing.TestCurrentServerId
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import dev.jdtech.jellyfin.testing.asItemId
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import dev.jdtech.jellyfin.utils.download.MediaDownloadEngine
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Provider
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #970, ADR 0003, PR 1: row 31 of the download state machine's table, as `DownloaderImpl` does it
 * today. At a restart a pending row comes back only when its item resolves; one that does not stays
 * for the next start, until its last write is 30 days old. A row of any kind but a movie or an
 * episode is dropped at once, without asking the server.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class PendingDownloadRestoreTest {
    private val rows = FakeQueuedDownloads()
    private val asked = ConcurrentHashMap.newKeySet<ItemId>()
    private val resolves = episode()
    private val now = System.currentTimeMillis()

    @Test
    fun `a pending download comes back with the saved queue time, quality, mark and version`() =
        runBlocking {
            val downloader = downloader()
            val addedAt = now - HOUR
            // #1294: with the version that was named for it.
            val saved =
                Downloader.PendingDownload(
                    resolves,
                    addedAt,
                    2_000_000,
                    true,
                    "1080p".toMediaSourceId(),
                )
            downloader.savePendingDownload(saved)

            assertEquals(listOf(saved), downloader.getPendingDownloads())
            assertEquals(listOf(resolves.id), rows.ids())
            assertEquals(listOf("1080p".toMediaSourceId()), rows.versions())
        }

    @Test
    fun `a pending row whose item does not resolve is kept, but not queued`() {
        val movie = newId()
        val episode = newId()
        rows.add(row(movie, "MOVIE", now - HOUR))
        rows.add(row(episode, "EPISODE", now - 29 * DAY))

        val pending = runBlocking { downloader().getPendingDownloads() }

        assertEquals(emptyList(), pending)
        assertEquals(listOf(movie, episode), rows.ids())
        assertEquals(setOf(movie, episode), asked.toSet())
    }

    @Test
    fun `a recently saved pending download keeps an old queue time when the server is away`() =
        runBlocking {
            val downloader = downloader()
            val item = episode()
            val saved = Downloader.PendingDownload(item, now - 31 * DAY, null, false)
            downloader.savePendingDownload(saved)

            assertEquals(emptyList(), downloader.getPendingDownloads())
            assertEquals(listOf(item.id), rows.ids())
            assertEquals(saved.addedAt, rows.pendingDownloads().single().addedAt)
        }

    @Test
    fun `an unresolvable pending row last saved more than 30 days ago is dropped`() {
        val stale = newId()
        val recent = newId()
        rows.add(row(stale, "MOVIE", now - 31 * DAY))
        rows.add(row(recent, "EPISODE", now - HOUR))

        val pending = runBlocking { downloader().getPendingDownloads() }

        assertEquals(emptyList(), pending)
        assertEquals(listOf(recent), rows.ids())
    }

    @Test
    fun `a pending row of another kind is dropped at once, without asking the server`() {
        val season = newId()
        rows.add(row(season, "SEASON", now - HOUR))
        rows.add(row(resolves.id, "EPISODE", now - HOUR))

        val pending = runBlocking { downloader().getPendingDownloads() }

        assertEquals(listOf(resolves.id), pending.map { it.item.id })
        assertEquals(listOf(resolves.id), rows.ids())
        assertEquals(setOf(resolves.id), asked.toSet())
    }

    private fun row(
        id: ItemId,
        kind: String,
        addedAt: Long,
        maxBitrate: Int? = null,
        smart: Boolean = false,
    ) = StoredPendingDownload(id, kind, addedAt, savedAt = addedAt, maxBitrate, smart)

    private fun newId() = UUID.randomUUID().toString().toItemId()

    /** The queued rows in memory, oldest first as Room gives them. */
    private class FakeQueuedDownloads : QueuedDownloads {
        private val rows = mutableListOf<StoredPendingDownload>()

        fun add(row: StoredPendingDownload) = synchronized(rows) { rows.add(row) }

        fun ids() = synchronized(rows) { rows.map { it.itemId } }

        fun versions() = synchronized(rows) { rows.map { it.sourceId } }

        override suspend fun insertPendingDownload(pending: StoredPendingDownload) {
            synchronized(rows) {
                rows.removeAll { it.itemId == pending.itemId }
                rows.add(pending)
            }
        }

        override suspend fun deletePendingDownload(itemId: ItemId) {
            synchronized(rows) { rows.removeAll { it.itemId == itemId } }
        }

        override suspend fun pendingDownloads() =
            synchronized(rows) { rows.sortedBy { it.addedAt } }
    }

    private fun downloader(): DownloaderImpl {
        val context = RuntimeEnvironment.getApplication()
        val repository =
            FakeRoles(ItemCatalog::class, PlaybackMedia::class, CurrentAccount::class) {
                _,
                method,
                args ->
                when (method.kotlinName) {
                    "getMovie",
                    "getEpisode" -> {
                        val id = args!![0].asItemId()
                        asked.add(id)
                        if (id == resolves.id) resolves
                        else throw IllegalStateException("The server does not answer")
                    }
                    else ->
                        throw IllegalStateException(
                            "${method.declaringClass.simpleName}.${method.kotlinName}",
                        )
                }
            }
        val dao =
            fakeProxy(
                ServerDatabaseDao::class.java.classLoader,
                arrayOf(ServerDatabaseDao::class.java),
            ) { _, method, _ ->
                throw NotImplementedError("ServerDatabaseDao.${method.kotlinName}")
            }
                as ServerDatabaseDao
        val store = RoomDownloadStore(dao)
        return DownloaderImpl(
            context,
            store,
            store,
            store,
            store,
            store,
            store,
            rows,
            Provider { repository.role() },
            Provider { repository.role() },
            Provider { repository.role() },
            TestDownloadSettings(),
            TestCurrentServerId(),
            Provider { error("No WorkManager in this test") },
            MediaDownloadEngine(OkHttpClient(), Offline),
        )
    }

    private object Offline : NetworkConnectivity {
        override fun isOnline() = false

        override fun isMetered() = false

        override fun isRoaming() = false
    }

    private companion object {
        const val HOUR = 60L * 60 * 1000
        const val DAY = 24 * HOUR

        fun episode() =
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
    }
}
