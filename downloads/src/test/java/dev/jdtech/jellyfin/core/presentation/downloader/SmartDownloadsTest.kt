package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.DownloadFailureNotice
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadPump
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueueTexts
import dev.jdtech.jellyfin.application.downloads.port.DownloadSources
import dev.jdtech.jellyfin.application.downloads.port.DownloadStart
import dev.jdtech.jellyfin.application.downloads.port.DownloadText
import dev.jdtech.jellyfin.application.downloads.port.DownloadUserData
import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.application.downloads.service.DownloadQueue
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import dev.jdtech.jellyfin.testing.FakeDownloader
import dev.jdtech.jellyfin.testing.FakeRoles
import dev.jdtech.jellyfin.testing.TestCurrentServerId
import dev.jdtech.jellyfin.testing.TestDownloadSettings
import dev.jdtech.jellyfin.testing.kotlinName
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Provider
import kotlin.test.assertEquals
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

/**
 * One pass of Smart Downloads over a series (#1309): what it removes, what it queues, and what goes
 * with a queued episode. The plan itself is [SmartDownloadPlannerTest]'s.
 */
class SmartDownloadsTest {
    private val seriesId = UUID.randomUUID().toString().toItemId()
    private val seasonId = UUID.randomUUID().toString().toItemId()
    private val serverId = "server-a".toServerId()
    private val userId = UUID.randomUUID().toString().toUserId()

    private val downloader = FakeDownloader()
    private val settings =
        TestDownloadSettings(smartDownloads = true, smartDownloadsSince = 1L).apply {
            smartDownloadsKeepReady = 1
        }

    private var episodes: List<Episode> = emptyList()
    private var stored: Map<ItemId, List<StoredSource>> = emptyMap()
    private val catalogCalls = mutableListOf<String>()

    private val roles =
        FakeRoles(
            ItemCatalog::class,
            CurrentAccount::class,
            DownloadList::class,
            DownloadSources::class,
            DownloadUserData::class,
        ) { _, method, args ->
            when (method.kotlinName) {
                "getSeasons" -> listOf(season)
                "getEpisodes" -> episodes
                "getUserId" -> userId
                "hasUserDataToBeSynced" -> false
                "sourcesOfServer" -> stored[(args!![0] as String).toItemId()].orEmpty()
                "itemSource" -> (args!![0] as StoredSource).asItemSource()
                else -> {
                    catalogCalls += method.kotlinName
                    throw IllegalStateException(method.kotlinName)
                }
            }
        }

    // Offline for the queue, so that what Smart Downloads queued stays queued and can be read.
    private val queueNetwork = Network(online = false)

    private val queue =
        DownloadQueue(
            downloader = downloader,
            settings = settings,
            downloadSources = roles.role(),
            pump = DownloadPump {},
            failureNotice = DownloadFailureNotice {},
            texts = DownloadQueueTexts { DownloadText.Dynamic("") },
            connectivity = queueNetwork,
        )

    private val smart =
        SmartDownloads(
            queue,
            downloader,
            settings,
            TestCurrentServerId(serverId),
            roles.role(),
            roles.role(),
            roles.role(),
            Provider { roles.role() },
            Provider { roles.role() },
            Network(online = true),
            PlaybackEvents(),
        )

    @Test
    fun `the episode queued in place of a watched one takes the series' choice with it`(): Unit =
        runBlocking {
            // The third episode followed a choice of 360p, was watched, and is the series' only
            // download: this pass removes it. The fourth is next.
            val choice = EarlierVersion("360p", 360, 1_900_000)
            episodes =
                listOf(episode(1, played = true), episode(2, played = true), watched(3), episode(4))
            stored = mapOf(episodes[2].id to listOf(download(episodes[2], "360p", like = choice)))

            smart.check(seriesId, finishedRecently = true)

            assertEquals(listOf(episodes[2].id), downloader.deleted.map { it.first })
            val facts = queue.entries.value.single().stage.facts
            assertEquals(episodes[3].id, facts.itemId)
            assertEquals(true, facts.smartQueued)
            // No version is named: the downloader compares the choice with the episode's own
            // versions when the download starts, so nothing is read from the server here.
            assertEquals(null, facts.sourceId)
            assertEquals(choice, facts.like)
            assertEquals(emptyList(), catalogCalls)
        }

    @Test
    fun `a removed download that named its version hands down what it took`(): Unit = runBlocking {
        episodes = listOf(episode(1, played = true), watched(2), episode(3))
        stored = mapOf(episodes[1].id to listOf(download(episodes[1], "720p", like = null)))

        smart.check(seriesId, finishedRecently = true)

        val facts = queue.entries.value.single().stage.facts
        assertEquals(EarlierVersion("720p", 720, 4_000_000), facts.like)
        assertEquals(null, facts.maxBitrate)
    }

    @Test
    fun `with no download of the series nothing goes with a queued episode`(): Unit = runBlocking {
        episodes = listOf(episode(1, played = true), episode(2))

        smart.check(seriesId, finishedRecently = true)

        val facts = queue.entries.value.single().stage.facts
        assertEquals(episodes[1].id, facts.itemId)
        assertEquals(null, facts.like)
    }

    // #1326: the start of the queued episode failed, and the series' last download is gone since.
    // The next pass queues the episode again; the choice its failed entry holds is all there is.
    @Test
    fun `an episode queued again after a failed start keeps the series' choice`(): Unit =
        runBlocking {
            val choice = EarlierVersion("360p", 360, 1_900_000)
            episodes = listOf(episode(1, played = true), watched(2), episode(3))
            stored = mapOf(episodes[1].id to listOf(download(episodes[1], "360p", like = choice)))
            queueNetwork.online = true
            downloader.startResult = DownloadStart.Failed(DownloadFailure.NoSources)

            smart.check(seriesId, finishedRecently = true)
            withTimeout(2_000) {
                while (queue.entries.value.singleOrNull()?.stage !is DownloadStage.Failed) delay(5)
            }
            assertEquals(choice, queue.entries.value.single().stage.facts.like)

            // The watched download was removed by that pass.
            stored = emptyMap()
            queueNetwork.online = false
            smart.check(seriesId, finishedRecently = true)

            val facts = queue.entries.value.single().stage.facts
            assertEquals(episodes[2].id, facts.itemId)
            assertEquals(choice, facts.like)
        }

    /** Played after it was downloaded and after Smart Downloads was turned on. */
    private fun watched(number: Int) = episode(number, played = true, lastPlayedAt = 5_000L)

    private fun download(episode: Episode, name: String, like: EarlierVersion?) =
        StoredSource(
            id = "${episode.indexNumber}-$name".toMediaSourceId(),
            itemId = episode.id,
            name = name,
            type = ItemSourceType.LOCAL,
            path = "/downloads/Show/S01E0${episode.indexNumber}.mkv",
            downloadId = episode.indexNumber.toLong(),
            downloadedAt = 1_000L,
            smartQueued = true,
            height = name.removeSuffix("p").toInt(),
            bitrate = if (name == "720p") 4_000_000 else 1_900_000,
            transcoded = false,
            like = like,
        )

    private fun StoredSource.asItemSource() =
        ItemSource(
            id = id,
            name = name,
            type = type,
            path = path,
            size = 1L,
            mediaStreams = emptyList(),
        )

    private val season =
        Season(
            id = seasonId,
            name = "Season 1",
            seriesId = seriesId,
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

    private fun episode(number: Int, played: Boolean = false, lastPlayedAt: Long? = null) =
        Episode(
            id = UUID.randomUUID().toString().toItemId(),
            name = "Episode $number",
            originalTitle = null,
            overview = "",
            indexNumber = number,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = emptyList(),
            played = played,
            favorite = false,
            canPlay = true,
            canDownload = true,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            seriesId = seriesId,
            seriesName = "Show",
            seasonId = seasonId,
            seasonName = null,
            communityRating = null,
            people = emptyList(),
            missing = false,
            lastPlayedDate =
                lastPlayedAt?.let {
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())
                },
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    private class Network(@Volatile var online: Boolean) : NetworkConnectivity {
        override fun isOnline() = online

        override fun isMetered() = false

        override fun isRoaming() = false
    }
}
