package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/** CE (#1294, ADR 0004 decision 4): which of a series' downloads the next one repeats. */
class EarlierDownloadTest {
    private fun source(
        name: String,
        path: String,
        downloadedAt: Long? = null,
        downloadId: Long? = null,
    ) =
        StoredSource(
            id = name.toMediaSourceId(),
            itemId = "item-$name".toItemId(),
            name = name,
            type = ItemSourceType.LOCAL,
            path = path,
            downloadedAt = downloadedAt,
            downloadId = downloadId,
        )

    @Test
    fun `a download in progress is the most recent choice`() {
        val sources =
            listOf(
                source("finished", "/d/e1.mkv", downloadedAt = 2_000L),
                source("running", "/d/e2.mkv.download"),
            )

        assertEquals("running", sources.nearestEarlier()?.name)
    }

    @Test
    fun `of two downloads in progress, the one started last`() {
        val sources =
            listOf(
                source("second", "/d/e2.mkv.download", downloadId = 12L),
                source("third", "/d/e3.mkv.download", downloadId = 13L),
                source("first", "/d/e1.mkv.download", downloadId = 11L),
            )

        assertEquals("third", sources.nearestEarlier()?.name)
    }

    @Test
    fun `a download that followed another hands down what it was meant to be like`() {
        // The first episode's 1080p was picked; the second lacks it and took 2160p.
        val wanted = EarlierVersion("1080p", 1080, 8_000_000)
        val fellBack =
            source("2160p", "/d/e2.mkv.download", downloadId = 12L)
                .copy(height = 2160, bitrate = 60_000_000, like = wanted)

        // The third episode follows the newest download, and is compared with the choice.
        assertEquals(wanted, listOf(fellBack).nearestEarlier()?.asEarlierVersion())
        // A download that followed nothing is compared with what it took.
        val picked = source("720p", "/d/e1.mkv", downloadedAt = 1L).copy(height = 720)
        assertEquals(EarlierVersion("720p", 720, null), picked.asEarlierVersion())
    }

    @Test
    fun `otherwise the one that finished last`() {
        val sources =
            listOf(
                source("old", "/d/e1.mkv", downloadedAt = 1_000L),
                source("new", "/d/e2.mkv", downloadedAt = 2_000L),
                source("undated", "/d/e3.mkv"),
            )

        assertEquals("new", sources.nearestEarlier()?.name)
    }

    @Test
    fun `rows without a date still give a choice, and no rows give none`() {
        assertEquals("undated", listOf(source("undated", "/d/e3.mkv")).nearestEarlier()?.name)
        assertNull(emptyList<StoredSource>().nearestEarlier())
    }

    @Test
    fun `the version to repeat is the one named like a download that is about to go`() =
        runBlocking {
            val removed = source("720p", "/d/e1.mkv", downloadedAt = 1L).copy(height = 720)
            val offered = listOf(version("2160p"), version("720p"))

            assertEquals("720p".toMediaSourceId(), versionToRepeat(removed) { offered })
            // One that itself followed a choice is matched by that choice.
            val follower = removed.copy(like = EarlierVersion("2160p"))
            assertEquals("2160p".toMediaSourceId(), versionToRepeat(follower) { offered })
            // Nothing earlier, or versions that cannot be read: the downloader's own rule decides.
            assertNull(versionToRepeat(null) { offered })
            assertNull(versionToRepeat(removed) { error("the server is away") })
        }

    private fun version(name: String) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = ItemSourceType.REMOTE,
            path = "http://server.invalid/$name",
            size = 1L,
            mediaStreams = emptyList(),
        )
}
