package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** Unit tests for [downloadSource] (#1294). */
class DownloadSourceTest {

    private val twoHours = 120 * Ticks.PER_MINUTE

    private fun source(
        name: String,
        bitrate: Int?,
        transcoded: Boolean,
        runtimeTicks: Long? = twoHours,
        type: ItemSourceType = ItemSourceType.REMOTE,
    ) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = type,
            path = "",
            size = 0L,
            mediaStreams = emptyList(),
            transcoded = transcoded,
            bitrate = bitrate,
            runtimeTicks = runtimeTicks,
        )

    private fun chosen(vararg sources: ItemSource) =
        downloadSource(sources.toList(), capped = true)?.name

    @Test
    fun `no sources gives none`() {
        assertNull(downloadSource(emptyList(), capped = true))
    }

    @Test
    fun `without a cap the default version is taken, whatever the server says of it`() {
        val sources =
            listOf(
                source("2160p", 60_000_000, transcoded = true),
                source("1080p", 8_000_000, transcoded = false),
            )
        assertEquals("2160p", downloadSource(sources, capped = false)?.name)
    }

    @Test
    fun `the default version that fits is taken, also next to a larger one that fits`() {
        assertEquals(
            "1080p",
            chosen(
                source("1080p", 8_000_000, transcoded = false),
                source("2160p", 15_000_000, transcoded = false),
            ),
        )
    }

    @Test
    fun `a version that fits is taken before the default is transcoded`() {
        assertEquals(
            "1080p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("1080p", 8_000_000, transcoded = false),
            ),
        )
    }

    @Test
    fun `of the versions that fit, the largest is taken`() {
        assertEquals(
            "1080p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("480p", 1_500_000, transcoded = false),
                source("1080p", 8_000_000, transcoded = false),
            ),
        )
    }

    @Test
    fun `when none fits the smallest is converted`() {
        assertEquals(
            "1080p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("1080p", 8_000_000, transcoded = true),
            ),
        )
    }

    @Test
    fun `when none fits and the default is the smallest it stays`() {
        assertEquals(
            "1080p",
            chosen(
                source("1080p", 8_000_000, transcoded = true),
                source("2160p", 60_000_000, transcoded = true),
            ),
        )
    }

    @Test
    fun `a version with another runtime is another cut and is not taken`() {
        assertEquals(
            "Extended 2160p",
            chosen(
                source("Extended 2160p", 60_000_000, transcoded = true),
                source(
                    "Theatrical 1080p",
                    8_000_000,
                    transcoded = false,
                    runtimeTicks = twoHours - 12 * Ticks.PER_MINUTE,
                ),
            ),
        )
    }

    @Test
    fun `runtimes a few seconds apart are the same cut`() {
        assertEquals(
            "1080p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source(
                    "1080p",
                    8_000_000,
                    transcoded = false,
                    runtimeTicks = twoHours + 2 * Ticks.PER_SECOND,
                ),
            ),
        )
    }

    @Test
    fun `a version without a runtime is not taken in the default's place`() {
        assertEquals(
            "2160p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("1080p", 8_000_000, transcoded = false, runtimeTicks = null),
            ),
        )
    }

    @Test
    fun `a version without a bitrate is not preferred`() {
        assertEquals(
            "2160p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("unknown", null, transcoded = false),
            ),
        )
        assertEquals(
            "2160p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("unknown", null, transcoded = true),
            ),
        )
    }

    @Test
    fun `a download already on the device is not a version to take`() {
        assertEquals(
            "2160p",
            chosen(
                source("2160p", 60_000_000, transcoded = true),
                source("stored", 8_000_000, transcoded = false, type = ItemSourceType.LOCAL),
            ),
        )
    }

    @Test
    fun `a named version is taken, capped or not, whatever fits`() {
        val sources =
            listOf(
                source("2160p", 60_000_000, transcoded = true),
                source("1080p", 8_000_000, transcoded = false),
            )
        val named = "2160p".toMediaSourceId()
        assertEquals("2160p", downloadSource(sources, capped = true, named = named)?.name)
        assertEquals("2160p", downloadSource(sources, capped = false, named = named)?.name)
    }

    @Test
    fun `a named version the server no longer has gives none`() {
        val sources = listOf(source("2160p", 60_000_000, transcoded = false))
        assertNull(downloadSource(sources, capped = false, named = "1080p".toMediaSourceId()))
    }
}
