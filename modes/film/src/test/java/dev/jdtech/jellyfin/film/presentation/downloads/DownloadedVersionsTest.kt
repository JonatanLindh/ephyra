package dev.jdtech.jellyfin.film.presentation.downloads

import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** CE (#1294, ADR 0004 decision 7): what the Downloads screen says a download took. */
class DownloadedVersionsTest {
    private fun source(
        item: String,
        path: String,
        height: Int?,
        transcoded: Boolean? = null,
    ) =
        StoredSource(
            id = "source-$item".toMediaSourceId(),
            itemId = item.toItemId(),
            name = item,
            type = ItemSourceType.LOCAL,
            path = path,
            height = height,
            transcoded = transcoded,
        )

    @Test
    fun `a finished download says its resolution and whether it was converted`() {
        val versions =
            listOf(
                    source("file", "/d/a.mkv", height = 1080, transcoded = false),
                    source("converted", "/d/b.ts", height = 2160, transcoded = true),
                    source("wide", "/d/c.mkv", height = 800),
                )
                .downloadedVersions()

        assertEquals(
            mapOf(
                "file".toItemId() to DownloadedVersion("1080p", converted = false),
                "converted".toItemId() to DownloadedVersion("2160p", converted = true),
                "wide".toItemId() to DownloadedVersion("1080p", converted = false),
            ),
            versions,
        )
    }

    @Test
    fun `an older download and one in progress say nothing`() {
        val versions =
            listOf(
                    source("older", "/d/a.mkv", height = null),
                    source("running", "/d/b.mkv.download", height = 1080),
                )
                .downloadedVersions()

        assertEquals(emptyMap(), versions)
    }
}
