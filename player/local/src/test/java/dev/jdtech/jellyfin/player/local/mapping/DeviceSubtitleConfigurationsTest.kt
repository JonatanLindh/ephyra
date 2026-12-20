package dev.jdtech.jellyfin.player.local.mapping

import androidx.core.net.toUri
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.core.domain.models.ExternalSubtitle
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitle
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleFormat
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#853): a subtitle file from the device is loaded after the item's own subtitles, on every
 * stream of the item: the quality and transcode audio switches rebuild the media item.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class DeviceSubtitleConfigurationsTest {
    private val item =
        PlayerItem(
            name = "Tracks Movie",
            itemId = "0f8fad5b-d9cb-469f-a165-70867728950e".toItemId(),
            mediaSourceId = "0f8fad5bd9cb469fa16570867728950e".toMediaSourceId(),
            playbackPosition = 0L,
            mediaSourceUri = "https://server/Videos/1/stream?static=true",
            externalSubtitles =
                listOf(
                    ExternalSubtitle(
                        title = "",
                        language = "eng",
                        uri = "https://server/Videos/1/Subtitles/3/Stream.srt".toUri(),
                        mimeType = MimeTypes.APPLICATION_SUBRIP,
                    ),
                ),
        )

    private val deviceFile =
        DeviceSubtitle(
            name = "Movie.nl.ass",
            path = "/data/cache/device-subtitles/0123456789abcdef~.ass",
            hash = "0123456789abcdef",
            format = DeviceSubtitleFormat.ASS,
        )

    @Test
    fun `a device file comes after the item's own subtitles, as a local path`() {
        val configurations = subtitleConfigurations(item, listOf(deviceFile), "External")

        assertEquals(listOf("External", "Movie.nl.ass"), configurations.map { it.label })
        val device = configurations.last()
        assertEquals(deviceFile.path, device.uri.toString())
        assertEquals(null, device.uri.scheme)
        assertEquals(MimeTypes.TEXT_SSA, device.mimeType)
        assertEquals("", device.language)
        assertEquals(0, device.selectionFlags)
    }

    @Test
    fun `another stream of the item, such as a transcode, gets the device file too`() {
        val transcoded =
            item.copy(
                mediaSourceUri = "https://server/videos/1/master.m3u8?PlaySessionId=2",
                isTranscoded = true,
            )

        val configurations = subtitleConfigurations(transcoded, listOf(deviceFile), "External")

        assertEquals(deviceFile.path, configurations.last().uri.toString())
        assertEquals(2, configurations.size)
    }

    @Test
    fun `each format has the MIME type of the server's files`() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, DeviceSubtitleFormat.SRT.mimeType)
        assertEquals(MimeTypes.TEXT_SSA, DeviceSubtitleFormat.ASS.mimeType)
        assertEquals(MimeTypes.TEXT_SSA, DeviceSubtitleFormat.SSA.mimeType)
        assertEquals(MimeTypes.TEXT_VTT, DeviceSubtitleFormat.VTT.mimeType)
    }
}
