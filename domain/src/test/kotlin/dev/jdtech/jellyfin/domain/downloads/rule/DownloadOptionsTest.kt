package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.VideoRangeType
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** Unit tests for [downloadOptions] (#1294). */
class DownloadOptionsTest {

    private val twoHours = 120 * Ticks.PER_MINUTE
    private val caps = listOf(0, 20_000_000, 10_000_000, 4_000_000, 1_500_000)

    private fun source(
        name: String,
        bitrate: Int?,
        size: Long = 1L,
        runtimeTicks: Long? = twoHours,
        type: ItemSourceType = ItemSourceType.REMOTE,
    ) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = type,
            path = "",
            size = size,
            mediaStreams = emptyList(),
            bitrate = bitrate,
            runtimeTicks = runtimeTicks,
        )

    /** Each option as "version" or "version@cap". */
    private fun names(options: List<DownloadOption>) = options.map {
        it.source.name + (it.maxBitrate?.let { cap -> "@$cap" } ?: "")
    }

    @Test
    fun `every version as it is, then the caps below the smallest, converted from it`() {
        val options =
            downloadOptions(
                listOf(source("2160p", 60_000_000), source("1080p", 8_000_000)),
                caps,
                twoHours,
            )

        assertEquals(listOf("2160p", "1080p", "1080p@4000000", "1080p@1500000"), names(options))
    }

    @Test
    fun `one version gives the original and the caps below it`() {
        val options = downloadOptions(listOf(source("Original", 12_000_000)), caps, twoHours)

        assertEquals(
            listOf("Original", "Original@10000000", "Original@4000000", "Original@1500000"),
            names(options),
        )
    }

    @Test
    fun `a file has its own size, a conversion the estimate for its cap`() {
        val options =
            downloadOptions(listOf(source("1080p", 8_000_000, size = 7_000L)), caps, twoHours)

        assertEquals(7_000L, options.first().sizeBytes)
        assertEquals(false, options.first().converted)
        // 4 Mbps for two hours.
        assertEquals(3_600_000_000L, options[1].sizeBytes)
        assertEquals(true, options[1].converted)
    }

    @Test
    fun `a version without a runtime is estimated with the item's`() {
        val options =
            downloadOptions(
                listOf(source("1080p", 8_000_000, runtimeTicks = null)),
                caps,
                twoHours,
            )

        assertEquals(3_600_000_000L, options[1].sizeBytes)
    }

    private fun dolbyVision(
        name: String,
        bitrate: Int,
        size: Long,
        codec: String = "hevc",
        range: VideoRangeType? = VideoRangeType.DOVI_WITH_HDR10,
    ) =
        source(name, bitrate, size)
            .copy(
                mediaStreams =
                    listOf(
                        MediaStream(
                            title = "",
                            displayTitle = null,
                            language = "",
                            type = MediaStreamType.VIDEO,
                            codec = codec,
                            profile = null,
                            isExternal = false,
                            path = null,
                            channelLayout = null,
                            videoRangeType = range,
                            height = 2160,
                            width = 3840,
                            videoDoViTitle = "DV Profile 8.1",
                        ),
                    ),
            )

    @Test
    fun `a Dolby Vision file the server will convert says so and has no size`() {
        val versions =
            listOf(
                dolbyVision("2160p DV", 60_000_000, size = 900L),
                source("1080p", 8_000_000, 100L),
            )

        val converting =
            downloadOptions(versions, emptyList(), twoHours, convertsDolbyVision = true)
        // #1308: not the size of a file that is not what arrives.
        assertEquals(
            listOf(true to 0L, false to 100L),
            converting.map { it.converted to it.sizeBytes },
        )
        assertEquals(listOf(true, false), converting.map { it.dolbyVisionConverted })
        // It is still the row of that version, without a cap.
        assertEquals(listOf("2160p DV", "1080p"), names(converting))

        // With the setting off it is the file, with its size.
        val asFiles = downloadOptions(versions, emptyList(), twoHours)
        assertEquals(
            listOf(false to 900L, false to 100L),
            asFiles.map { it.converted to it.sizeBytes },
        )
    }

    @Test
    fun `Dolby Vision the download profile lets through is still a file`() {
        // The profile converts HEVC in a Dolby Vision range, nothing else: AV1 has no rule, and
        // an older server reports profile 7 as plain HDR10 though it names its Dolby Vision.
        val versions =
            listOf(
                dolbyVision("AV1 DV", 60_000_000, size = 900L, codec = "av1"),
                dolbyVision("P7", 60_000_000, size = 800L, range = VideoRangeType.HDR10),
            )

        val options = downloadOptions(versions, emptyList(), twoHours, convertsDolbyVision = true)

        assertEquals(
            listOf(false to 900L, false to 800L),
            options.map { it.converted to it.sizeBytes },
        )
    }

    @Test
    fun `a server that cannot convert offers the files only`() {
        val options =
            downloadOptions(
                listOf(source("2160p", 60_000_000), source("1080p", 8_000_000)),
                caps = listOf(0),
                twoHours,
            )

        assertEquals(listOf("2160p", "1080p"), names(options))
    }

    @Test
    fun `each cut gets the conversions of its own smallest version`() {
        val options =
            downloadOptions(
                listOf(
                    source("Extended 2160p", 60_000_000),
                    source("Extended 1080p", 12_000_000),
                    source(
                        "Theatrical 1080p",
                        8_000_000,
                        runtimeTicks = twoHours - 12 * Ticks.PER_MINUTE,
                    ),
                ),
                listOf(10_000_000, 4_000_000),
                twoHours,
            )

        assertEquals(
            listOf(
                "Extended 2160p",
                "Extended 1080p",
                "Theatrical 1080p",
                "Extended 1080p@10000000",
                "Extended 1080p@4000000",
                "Theatrical 1080p@4000000",
            ),
            names(options),
        )
    }

    @Test
    fun `a version without a bitrate is offered every cap`() {
        val options = downloadOptions(listOf(source("Original", null)), caps, twoHours)

        assertEquals(
            listOf(
                "Original",
                "Original@20000000",
                "Original@10000000",
                "Original@4000000",
                "Original@1500000",
            ),
            names(options),
        )
    }

    @Test
    fun `a download on the device and a version listed twice are not offered again`() {
        val options =
            downloadOptions(
                listOf(
                    source("1080p", 8_000_000),
                    source("1080p", 8_000_000),
                    source("stored", 8_000_000, type = ItemSourceType.LOCAL),
                ),
                caps = listOf(0),
                twoHours,
            )

        assertEquals(listOf("1080p"), names(options))
    }
}
