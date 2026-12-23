package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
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
    ) =
        ItemSource(
            id = "id-$name".toMediaSourceId(),
            name = name,
            type = type,
            path = "",
            size = 0L,
            mediaStreams =
                listOfNotNull(
                    height?.let {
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
                            height = it,
                            width = null,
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
    fun `a wide frame is as high as its resolution`() {
        fun height(width: Int?, height: Int) =
            version("v", height).let { source ->
                source
                    .copy(mediaStreams = source.mediaStreams.map { it.copy(width = width) })
                    .videoHeight
            }

        assertEquals(1080, height(1920, 800))
        assertEquals(720, height(1280, 534))
        assertEquals(576, height(720, 576))
        assertEquals(800, height(null, 800))
    }

    @Test
    fun `a height is named after the next common resolution`() {
        assertEquals("1080p", resolutionLabel(1080))
        assertEquals("1080p", resolutionLabel(800))
        assertEquals("720p", resolutionLabel(720))
        assertEquals("576p", resolutionLabel(576))
        assertEquals("2160p", resolutionLabel(2160))
        assertEquals("360p", resolutionLabel(360))
        assertEquals("5000p", resolutionLabel(5000))
    }
}
