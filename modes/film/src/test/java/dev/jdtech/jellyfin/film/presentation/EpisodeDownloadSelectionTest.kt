package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import java.util.UUID
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/**
 * #373: a season or show download queues only the episodes the server allows to be downloaded,
 * besides leaving out what is downloaded or in flight already. CE (#636): and, when the user asks,
 * only the unwatched ones.
 */
class EpisodeDownloadSelectionTest {

    @Test
    fun `all allowed queues everything not downloaded or in flight`() {
        val downloaded = episode(canDownload = true, downloaded = true)
        val inFlight = episode(canDownload = true)
        val new = List(3) { episode(canDownload = true) }

        val selection =
            selectEpisodesToDownload(listOf(downloaded, inFlight) + new, setOf(inFlight.id))

        assertEquals(new, selection.toQueue)
        assertEquals(2, selection.skipped)
    }

    @Test
    fun `none allowed queues nothing`() {
        val episodes = List(3) { episode(canDownload = false) }

        val selection = selectEpisodesToDownload(episodes, emptySet())

        assertEquals(emptyList<Episode>(), selection.toQueue)
        assertEquals(0, selection.skipped)
    }

    @Test
    fun `mixed queues only the allowed ones`() {
        val allowed = episode(canDownload = true)
        val notAllowed = episode(canDownload = false)
        val downloadedNotAllowed = episode(canDownload = false, downloaded = true)

        val selection =
            selectEpisodesToDownload(listOf(notAllowed, allowed, downloadedNotAllowed), emptySet())

        assertEquals(listOf(allowed), selection.toQueue)
        assertEquals(1, selection.skipped)
    }

    @Test
    fun `unwatched only leaves out watched episodes without counting them as skipped`() {
        val watched = episode(canDownload = true, played = true)
        val unwatched = episode(canDownload = true)
        val halfWatched = episode(canDownload = true, positionTicks = 6_000_000_000L)
        val downloadedWatched = episode(canDownload = true, downloaded = true, played = true)

        val selection =
            selectEpisodesToDownload(
                listOf(watched, unwatched, halfWatched, downloadedWatched),
                emptySet(),
                unwatchedOnly = true,
            )

        assertEquals(listOf(unwatched, halfWatched), selection.toQueue)
        assertEquals(1, selection.skipped)
    }

    @Test
    fun `without unwatched only, watched episodes are queued too`() {
        val watched = episode(canDownload = true, played = true)
        val unwatched = episode(canDownload = true)

        val selection = selectEpisodesToDownload(listOf(watched, unwatched), emptySet())

        assertEquals(listOf(watched, unwatched), selection.toQueue)
    }

    @Test
    fun `a choice is offered when some episodes to queue are watched`() {
        val episodes =
            List(3) { episode(canDownload = true, played = true) } +
                List(7) { episode(canDownload = true) }

        assertEquals(
            EpisodeDownloadChoice(allCount = 10, unwatchedCount = 7),
            downloadChoiceFor(episodes, emptySet()),
        )
    }

    @Test
    fun `a choice is offered when every episode to queue is watched`() {
        val episodes = List(4) { episode(canDownload = true, played = true) }

        assertEquals(
            EpisodeDownloadChoice(allCount = 4, unwatchedCount = 0),
            downloadChoiceFor(episodes, emptySet()),
        )
    }

    @Test
    fun `no choice when nothing to queue is watched`() {
        val unwatched = List(3) { episode(canDownload = true) }
        val halfWatched = episode(canDownload = true, positionTicks = 6_000_000_000L)
        // Watched, but nothing to ask about: downloaded already, in flight, or not allowed.
        val downloadedWatched = episode(canDownload = true, downloaded = true, played = true)
        val inFlightWatched = episode(canDownload = true, played = true)
        val notAllowedWatched = episode(canDownload = false, played = true)

        val choice =
            downloadChoiceFor(
                unwatched + halfWatched + downloadedWatched + inFlightWatched + notAllowedWatched,
                setOf(inFlightWatched.id),
            )

        assertEquals(null, choice)
    }

    @Test
    fun `prompts ask which episodes first, then the quality`() {
        val watched = episode(canDownload = true, played = true)
        val unwatched = episode(canDownload = true)
        val prompts = EpisodeDownloadPrompts()

        prompts.start(listOf(watched, unwatched), emptySet())
        assertEquals(
            DownloadPrompt.Episodes(EpisodeDownloadChoice(allCount = 2, unwatchedCount = 1)),
            prompts.prompt.value,
        )
        // The quality cannot be answered before the episodes are.
        assertEquals(null, prompts.chooseQuality(maxBitrate = 1))

        prompts.chooseEpisodes(unwatchedOnly = true)
        // #1294: the first episode it will queue is read before the quality is asked.
        assertEquals(DownloadPrompt.Loading, prompts.prompt.value)
        assertEquals(unwatched, prompts.firstToQueue)
        assertEquals(null, prompts.chooseQuality(maxBitrate = 1))
        prompts.askQuality(prompts.pendingRead, null)
        assertEquals(DownloadPrompt.Quality(), prompts.prompt.value)

        val answer = prompts.chooseQuality(maxBitrate = 4_000_000)
        assertEquals(
            EpisodeDownloadPrompts.Answer(listOf(watched, unwatched), 4_000_000, true),
            answer,
        )
        assertEquals(null, prompts.prompt.value)
    }

    @Test
    fun `prompts go straight to the quality when nothing is watched`() {
        val episodes = List(2) { episode(canDownload = true) }
        val prompts = EpisodeDownloadPrompts()

        prompts.start(episodes, emptySet())
        assertEquals(DownloadPrompt.Loading, prompts.prompt.value)
        prompts.askQuality(prompts.pendingRead, null)
        assertEquals(DownloadPrompt.Quality(), prompts.prompt.value)
        assertEquals(
            EpisodeDownloadPrompts.Answer(episodes, null, false),
            prompts.chooseQuality(maxBitrate = null),
        )
    }

    @Test
    fun `a second download while a question is open leaves it as it is`() {
        val first = List(2) { episode(canDownload = true) }
        val second = List(3) { episode(canDownload = true, played = true) } + episode(true)
        val prompts = EpisodeDownloadPrompts()

        prompts.start(first, emptySet())
        prompts.start(second, emptySet())
        prompts.askQuality(prompts.pendingRead, null)

        assertEquals(DownloadPrompt.Quality(), prompts.prompt.value)
        assertEquals(
            EpisodeDownloadPrompts.Answer(first, null, false),
            prompts.chooseQuality(maxBitrate = null),
        )
    }

    @Test
    fun `the version picked for the first episode is part of the answer`() {
        val episodes = List(3) { episode(canDownload = true) }
        val version = "1080p".toMediaSourceId()
        val prompts = EpisodeDownloadPrompts()

        prompts.start(episodes, inFlightIds = setOf(episodes[0].id))
        // The first one is in flight already, so the second is the first to queue.
        assertEquals(episodes[1], prompts.firstToQueue)
        prompts.askQuality(prompts.pendingRead, episodes[1])
        assertEquals(null, prompts.firstToQueue)

        assertEquals(
            EpisodeDownloadPrompts.Answer(episodes, 4_000_000, false, episodes[1].id, version),
            prompts.chooseQuality(maxBitrate = 4_000_000, sourceId = version),
        )
    }

    @Test
    fun `the first episode names the version picked for it, the others name none`() = runBlocking {
        val episodes = List(3) { episode(canDownload = true) }
        val version = "1080p".toMediaSourceId()
        val calls = mutableListOf<String>()
        val queue =
            object : DownloadQueuePort by DownloadQueuePort.None {
                override suspend fun enqueue(
                    item: Item,
                    maxBitrate: Int?,
                    smartQueued: Boolean,
                    sourceId: MediaSourceId?,
                ) {
                    calls += "one:${episodes.indexOf(item)}:$maxBitrate:${sourceId?.asString()}"
                }

                override suspend fun enqueueAll(items: List<Item>, maxBitrate: Int?) {
                    calls += "all:${items.map { episodes.indexOf(it) }}:$maxBitrate"
                }
            }

        val answer =
            EpisodeDownloadPrompts.Answer(episodes, 4_000_000, false, episodes[0].id, version)
        val none: suspend (Episode) -> List<ItemSource> = { emptyList() }
        queue.enqueueAnswer(episodes, answer, none)
        // The episode the question listed is no longer the first, and nothing says what the
        // pick was like: nothing names a version.
        queue.enqueueAnswer(episodes.drop(1), answer, none)
        // A cap only.
        queue.enqueueAnswer(episodes, EpisodeDownloadPrompts.Answer(episodes, null, false), none)
        // No longer the first, but the pick is known: the new first names its version like it.
        val known = answer.copy(like = EarlierVersion("1080p"))
        queue.enqueueAnswer(episodes.drop(1), known) {
            listOf(source("2160p"), source("1080p"))
        }
        // Its versions cannot be read: everything is queued, without a version.
        queue.enqueueAnswer(episodes.drop(1), known) { error("the server is away") }

        assertEquals(
            listOf(
                "one:0:4000000:1080p",
                "all:[1, 2]:4000000",
                "all:[1, 2]:4000000",
                "all:[0, 1, 2]:null",
                "one:1:4000000:1080p",
                "all:[2]:4000000",
                "all:[1, 2]:4000000",
            ),
            calls,
        )
    }

    @Test
    fun `an answer for the first episode of a closed question is dropped`() {
        val watched = episode(canDownload = true, played = true)
        val unwatched = episode(canDownload = true)
        val prompts = EpisodeDownloadPrompts()

        // All episodes: the read of the watched one begins, and the question is closed.
        prompts.start(listOf(watched, unwatched), emptySet())
        prompts.chooseEpisodes(unwatchedOnly = false)
        val stale = prompts.pendingRead
        assertEquals(watched, stale?.first)
        prompts.dismiss()

        // Asked again, now for the unwatched ones only. The old read answers first.
        prompts.start(listOf(watched, unwatched), emptySet())
        prompts.chooseEpisodes(unwatchedOnly = true)
        prompts.askQuality(stale, watched)
        assertEquals(DownloadPrompt.Loading, prompts.prompt.value)

        prompts.askQuality(prompts.pendingRead, unwatched)
        assertEquals(DownloadPrompt.Quality(unwatched), prompts.prompt.value)
    }

    @Test
    fun `a failed read of a closed question does not answer the same episode asked again`() {
        val episodes = List(2) { episode(canDownload = true) }
        val prompts = EpisodeDownloadPrompts()

        prompts.start(episodes, emptySet())
        val old = prompts.pendingRead
        prompts.dismiss()

        // Asked again, for the same first episode. The old read fails only now.
        assertEquals(true, prompts.start(episodes, emptySet()))
        prompts.askQuality(old, null)
        assertEquals(DownloadPrompt.Loading, prompts.prompt.value)

        prompts.askQuality(prompts.pendingRead, episodes[0])
        assertEquals(DownloadPrompt.Quality(episodes[0]), prompts.prompt.value)
        // A tap while the question is open starts nothing.
        assertEquals(false, prompts.start(episodes, emptySet()))
    }

    @Test
    fun `dismissing the prompts downloads nothing`() {
        val prompts = EpisodeDownloadPrompts()
        prompts.start(listOf(episode(canDownload = true, played = true)), emptySet())

        prompts.dismiss()

        assertEquals(null, prompts.prompt.value)
        assertEquals(null, prompts.chooseQuality(maxBitrate = null))
    }

    private fun episode(
        canDownload: Boolean,
        downloaded: Boolean = false,
        played: Boolean = false,
        positionTicks: Long = 0L,
    ) =
        Episode(
            id = UUID.randomUUID().toString().toItemId(),
            name = "Episode",
            originalTitle = null,
            overview = "",
            indexNumber = 1,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources =
                if (downloaded) {
                    listOf(
                        ItemSource(
                            id = "local".toMediaSourceId(),
                            name = "",
                            type = ItemSourceType.LOCAL,
                            path = "/downloads/Episode.mkv",
                            size = 0L,
                            mediaStreams = emptyList(),
                        ),
                    )
                } else emptyList(),
            played = played,
            favorite = false,
            canPlay = true,
            canDownload = canDownload,
            runtimeTicks = 0L,
            playbackPositionTicks = positionTicks,
            premiereDate = null,
            seriesId = UUID.randomUUID().toString().toItemId(),
            seriesName = "Show",
            seasonId = UUID.randomUUID().toString().toItemId(),
            seasonName = null,
            communityRating = null,
            people = emptyList(),
            missing = false,
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    private fun source(name: String) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = ItemSourceType.REMOTE,
            path = "",
            size = 0L,
            mediaStreams = emptyList(),
        )
}
