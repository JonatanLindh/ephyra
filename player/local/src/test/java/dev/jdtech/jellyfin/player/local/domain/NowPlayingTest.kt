package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/**
 * CE (#1016): the line in the player's quality dialog. The bitrates are those of the test server's
 * `q837` clips: 1080p files of about 1.2, 5 and 12 Mbps.
 */
class NowPlayingTest {
    private val words =
        object : NowPlaying.Words {
            override val original = "Playing the original"
            override val converted = "Converted by the server"
            override val download = "Playing the download"

            override fun upTo(bitrate: String) = "up to $bitrate"
        }

    private fun item(
        transcoded: Boolean = false,
        cap: Int? = 0,
        sourceBitrate: Int? = null,
        transcodeBitrate: Int? = null,
    ) =
        PlayerItem(
            name = "q837 High Movie",
            itemId = "eab70ed9-9f4c-4d1e-fd7a-5fd49235c443".toItemId(),
            mediaSourceId = "eab70ed99f4c4d1efd7a5fd49235c443".toMediaSourceId(),
            playbackPosition = 0,
            isTranscoded = transcoded,
            streamCap = cap,
            sourceBitrate = sourceBitrate,
            transcodeBitrate = transcodeBitrate,
        )

    private fun line(item: PlayerItem, width: Int = 1920, height: Int = 1080) =
        NowPlaying.of(item, width, height).text(words)

    @Test
    fun `a file under the cap plays as it is`() {
        assertEquals(
            "Playing the original · 1080p · 1.2 Mbps",
            line(item(cap = 4_000_000, sourceBitrate = 1_202_425)),
        )
    }

    @Test
    fun `the original quality plays the file`() {
        assertEquals(
            "Playing the original · 1080p · 12 Mbps",
            line(item(cap = 0, sourceBitrate = 12_042_147)),
        )
    }

    @Test
    fun `a transcode names the size it decodes to and the most it carries`() {
        assertEquals(
            "Converted by the server · 720p · up to 4 Mbps",
            line(
                item(
                    transcoded = true,
                    cap = 4_000_000,
                    sourceBitrate = 12_042_147,
                    transcodeBitrate = 4_000_000,
                ),
                width = 1280,
                height = 720,
            ),
        )
    }

    @Test
    fun `a transcode takes the lower of the server's bitrate and the cap`() {
        // The server's own limit for the user can be lower than the cap the app asked for.
        assertEquals(
            "Converted by the server · 540p · up to 3 Mbps",
            line(
                item(
                    transcoded = true,
                    cap = 8_000_000,
                    sourceBitrate = 12_042_147,
                    transcodeBitrate = 3_000_000,
                ),
                width = 960,
                height = 540,
            ),
        )
        assertEquals(
            "Converted by the server · 720p · up to 4 Mbps",
            line(
                item(transcoded = true, cap = 4_000_000, sourceBitrate = 12_042_147),
                width = 1280,
                height = 720,
            ),
            "without the server's bitrate, the cap",
        )
    }

    @Test
    fun `a transcode without a lower limit than the file says no bitrate`() {
        // A transcode for the codec only: the server's limit is 1 Gbps and there is no cap.
        assertEquals(
            "Converted by the server · 1080p",
            line(
                item(
                    transcoded = true,
                    cap = 0,
                    sourceBitrate = 3_105_229,
                    transcodeBitrate = 1_000_000_000,
                ),
            ),
        )
        assertEquals(
            "Converted by the server · 1080p",
            line(item(transcoded = true, cap = 0)),
            "nothing known",
        )
    }

    @Test
    fun `an unknown size and bitrate are left out`() {
        assertEquals("Playing the original", line(item(), width = 0, height = 0))
        assertEquals(
            "Playing the original · 5 Mbps",
            line(item(sourceBitrate = 5_016_764), width = 0, height = 0),
        )
    }

    @Test
    fun `a download says it is the download, with its size`() {
        val download = NowPlaying.of(item(cap = null, sourceBitrate = null), 1920, 1080)

        assertEquals(NowPlaying.Kind.DOWNLOAD, download.kind)
        assertNull(download.bitrate)
        assertEquals("Playing the download · 1080p", download.text(words))
    }

    @Test
    fun `resolution names`() {
        assertEquals("1080p", NowPlaying.resolutionName(1920, 1080))
        assertEquals("720p", NowPlaying.resolutionName(1280, 720))
        assertEquals("540p", NowPlaying.resolutionName(960, 540))
        assertEquals("1080p", NowPlaying.resolutionName(1920, 800), "a wide film")
        assertEquals("1080p", NowPlaying.resolutionName(1440, 1080), "4:3")
        assertEquals("576p", NowPlaying.resolutionName(720, 576))
        assertEquals("2160p", NowPlaying.resolutionName(3840, 2160))
        assertEquals("1080p", NowPlaying.resolutionName(1080, 1920), "portrait")
        assertNull(NowPlaying.resolutionName(0, 0))
        assertNull(NowPlaying.resolutionName(1920, 0))
    }

    @Test
    fun `bitrate names`() {
        assertEquals("5 Mbps", NowPlaying.bitrateName(5_016_764))
        assertEquals("1.2 Mbps", NowPlaying.bitrateName(1_202_425))
        assertEquals("12 Mbps", NowPlaying.bitrateName(12_042_147))
        assertEquals("1.5 Mbps", NowPlaying.bitrateName(1_500_000))
        assertEquals("720 kbps", NowPlaying.bitrateName(720_000))
        assertEquals("1 Mbps", NowPlaying.bitrateName(999_600))
        assertEquals("120 Mbps", NowPlaying.bitrateName(120_000_000))
    }
}
