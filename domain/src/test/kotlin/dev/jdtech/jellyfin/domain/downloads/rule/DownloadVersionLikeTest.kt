package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/**
 * CE (#1294, ADR 0004 decision 4): the version of the next episode that is most like the one an
 * earlier download took, and the name of a height (decision 7).
 */
class DownloadVersionLikeTest {
    private fun version(
        name: String,
        height: Int? = null,
        bitrate: Int? = null,
        type: ItemSourceType = ItemSourceType.REMOTE,
        width: Int? = null,
    ) =
        ItemSource(
            id = "id-$name".toMediaSourceId(),
            name = name,
            type = type,
            path = "",
            size = 0L,
            mediaStreams =
                listOfNotNull(
                    (height ?: width)?.let {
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
                            height = height,
                            width = width,
                            videoDoViTitle = null,
                        )
                    },
                ),
            bitrate = bitrate,
        )

    private fun like(versions: List<ItemSource>, earlier: EarlierVersion) =
        versionLike(versions, earlier)?.name

    @Test
    fun `the only version is taken, whatever the earlier one was`() {
        assertEquals(
            "Episode 2",
            like(listOf(version("Episode 2", 720)), EarlierVersion("Episode 1", 2160)),
        )
    }

    @Test
    fun `the version with the same name is taken, also when another is closer in size`() {
        val versions =
            listOf(version("Extended", 1080, 9_000_000), version("Theatrical", 1080, 8_000_000))

        assertEquals("Extended", like(versions, EarlierVersion(" extended ", 1080, 8_000_000)))
    }

    @Test
    fun `without a name that matches, the same height is taken`() {
        val versions =
            listOf(version("S01E02 - 2160p", 2160, 40_000_000), version("S01E02 - 720p", 720))

        assertEquals("S01E02 - 720p", like(versions, EarlierVersion("S01E01 - 720p", 720)))
    }

    @Test
    fun `of two versions of the same height, the closest bitrate is taken`() {
        val versions =
            listOf(
                version("a", 1080, 20_000_000),
                version("b", 1080, 6_000_000),
                version("c", 2160, 8_000_000),
            )

        assertEquals("b", like(versions, EarlierVersion("x", 1080, 8_000_000)))
    }

    @Test
    fun `without the same height, the closest bitrate of all is taken`() {
        val versions = listOf(version("a", 2160, 40_000_000), version("b", 1080, 9_000_000))

        assertEquals("b", like(versions, EarlierVersion("x", 720, 4_000_000)))
    }

    @Test
    fun `an older download that kept only its name matches by name or not at all`() {
        val versions = listOf(version("2160p", 2160, 40_000_000), version("1080p", 1080))

        assertEquals("1080p", like(versions, EarlierVersion("1080p")))
        assertNull(like(versions, EarlierVersion("720p")))
    }

    @Test
    fun `a local source is not a version of the server`() {
        val versions =
            listOf(
                version("720p", 720, type = ItemSourceType.LOCAL),
                version("2160p", 2160),
                version("1080p", 1080),
            )

        assertNull(like(versions, EarlierVersion("720p")))
    }

    @Test
    fun `the download rule asks the earlier version first, and its own rule when nothing matches`() {
        val versions = listOf(version("2160p", 2160), version("1080p", 1080))

        assertEquals(
            "1080p",
            downloadSource(versions, capped = false, like = EarlierVersion("1080p"))?.name,
        )
        assertEquals(
            "2160p",
            downloadSource(versions, capped = false, like = EarlierVersion("720p"))?.name,
        )
    }

    @Test
    fun `two versions of the same name are told apart by height and bitrate`() {
        val low = version("HD", 720, 3_000_000).copy(id = "low".toMediaSourceId())
        val high = version("HD", 1080, 9_000_000).copy(id = "high".toMediaSourceId())
        val other = version("4K", 2160, 40_000_000)

        assertEquals(
            "high",
            versionLike(listOf(low, high, other), EarlierVersion("HD", 1080))?.id?.asString(),
        )
        assertEquals(
            "high",
            versionLike(listOf(low, high, other), EarlierVersion("HD", null, 8_000_000))
                ?.id
                ?.asString(),
        )
        // Nothing to tell them apart with: the first of that name, never another name.
        assertEquals(
            "low",
            versionLike(listOf(other, low, high), EarlierVersion("HD"))?.id?.asString(),
        )
    }

    @Test
    fun `a frame counts as the resolution it is named after`() {
        assertEquals(1080, resolutionOf(1920, 1080))
        assertEquals(1080, resolutionOf(1920, 800))
        assertEquals(720, resolutionOf(1280, 534))
        assertEquals(576, resolutionOf(720, 576))
        assertEquals(480, resolutionOf(720, 480))
        assertEquals(360, resolutionOf(640, 360))
        // Cinema frames are wider than 16:9 at the same resolution.
        assertEquals(2160, resolutionOf(4096, 1716))
        assertEquals(2160, resolutionOf(4096, 2160))
        assertEquals(1080, resolutionOf(2048, 858))
        // Without a width the height decides.
        assertEquals(1080, resolutionOf(0, 1080))
        assertEquals(120, resolutionOf(160, 120))
    }

    @Test
    fun `a portrait frame and a frame of known width only are named like any other`() {
        assertEquals(1080, version("portrait", height = 1920, width = 1080).videoHeight)
        assertEquals(1080, version("wide only", width = 1920).videoHeight)
        assertEquals(720, version("high only", height = 720).videoHeight)
        assertEquals(null, version("no sizes").videoHeight)
        // Below every class the height names it, or the height a 16:9 frame of that width has.
        assertEquals(180, version("small", width = 320).videoHeight)
    }

    @Test
    fun `a stored height is shown as its resolution`() {
        assertEquals("1080p", resolutionLabel(1080))
    }
}
