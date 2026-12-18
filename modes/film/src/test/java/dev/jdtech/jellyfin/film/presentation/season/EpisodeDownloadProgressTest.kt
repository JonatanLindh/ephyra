package dev.jdtech.jellyfin.film.presentation.season

import dev.jdtech.jellyfin.application.downloads.port.DownloadEntry
import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.application.downloads.port.DownloadText
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/**
 * #970, ADR 0003 step 7: what a season's list shows of each episode's download, as it did when the
 * view model read the queue's entry state.
 */
class EpisodeDownloadProgressTest {
    private val episode = dummyEpisode.copy(id = "33333333-3333-3333-3333-333333333333".toItemId())

    private fun progressOf(stage: DownloadStageView): DownloadProgress? {
        val entry =
            DownloadEntry(
                episode,
                stage,
                failure = DownloadText.Dynamic("No space"),
                downloadId = 7L,
                progress = 40,
            )
        return episodeDownloadProgressOf(listOf(episode), listOf(entry))[episode.id]
    }

    @Test
    fun `each stage reads as the season list showed it`() {
        val expected =
            mapOf(
                DownloadStageView.RUNNING to DownloadProgress(DownloadStageView.RUNNING, 0.4f),
                DownloadStageView.PAUSED to DownloadProgress(DownloadStageView.PAUSED, 0.4f),
                // Waiting and failed rows show no percentage.
                DownloadStageView.QUEUED to DownloadProgress(DownloadStageView.QUEUED),
                DownloadStageView.WAITING_FOR_NETWORK to
                    DownloadProgress(DownloadStageView.WAITING_FOR_NETWORK),
                DownloadStageView.FAILED to DownloadProgress(DownloadStageView.FAILED),
                DownloadStageView.FINISHED to DownloadProgress(DownloadStageView.FINISHED, 1f),
            )

        assertEquals(DownloadStageView.entries.toSet(), expected.keys)
        expected.forEach { (stage, progress) ->
            assertEquals(progress, progressOf(stage), "$stage")
        }
    }

    @Test
    fun `an episode the queue does not know is downloaded or has no download`() {
        val local =
            episode.copy(
                sources =
                    episode.sources.map { it.copy(type = ItemSourceType.LOCAL, path = "/x.mkv") },
            )

        assertEquals(
            DownloadProgress(DownloadStageView.FINISHED, 1f),
            episodeDownloadProgressOf(listOf(local), emptyList())[episode.id],
        )
        assertEquals(
            DownloadProgress(),
            episodeDownloadProgressOf(listOf(episode), emptyList())[episode.id],
        )
    }
}
