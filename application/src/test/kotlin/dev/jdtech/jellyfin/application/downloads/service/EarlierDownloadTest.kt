package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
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
    fun `a download that followed another is passed over, so the choice stays the reference`() {
        // The first episode's 1080p was picked; the second lacks it and took 2160p.
        val picked = source("1080p", "/d/e1.mkv", downloadedAt = 1L).copy(followed = false)
        val fellBack = source("2160p", "/d/e2.mkv.download", downloadId = 12L).copy(followed = true)

        assertEquals("1080p", listOf(picked, fellBack).nearestEarlier()?.name)
        // With the choice gone, what followed it is the best there is.
        assertEquals("2160p", listOf(fellBack).nearestEarlier()?.name)
        // A download from before this was kept counts as a choice.
        val legacy = source("720p", "/d/e0.mkv", downloadedAt = 5L)
        assertEquals("720p", listOf(picked, legacy, fellBack).nearestEarlier()?.name)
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
    fun `the version to repeat is the one most like a download that is about to go`() =
        runBlocking {
            val removed = source("720p", "/d/e1.mkv", downloadedAt = 1L).copy(height = 720)
            val offered = listOf(version("2160p", 2160), version("720p", 720))

            assertEquals("720p".toMediaSourceId(), versionToRepeat(removed) { offered })
            // Nothing earlier, or versions that cannot be read: the downloader's own rule decides.
            assertNull(versionToRepeat(null) { offered })
            assertNull(versionToRepeat(removed) { error("the server is away") })
        }

    private fun version(name: String, height: Int) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = ItemSourceType.REMOTE,
            path = "http://server.invalid/$name",
            size = 1L,
            mediaStreams = emptyList(),
        )
}
