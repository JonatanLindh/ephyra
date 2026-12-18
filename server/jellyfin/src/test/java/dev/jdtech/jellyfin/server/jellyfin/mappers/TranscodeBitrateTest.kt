package dev.jdtech.jellyfin.server.jellyfin.mappers

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** CE (#1016): the bitrate the player's quality dialog names for a transcode. */
class TranscodeBitrateTest {
    @Test
    fun `video and audio bitrate together`() {
        // As the test server answers a 12 Mbps file asked for at 4 Mbps.
        assertEquals(
            4_000_000,
            transcodeBitrateOf(
                "/videos/eab70ed9/master.m3u8?DeviceId=x&VideoCodec=h264&AudioCodec=aac" +
                    "&VideoBitrate=3871997&AudioBitrate=128003&MaxFramerate=24" +
                    "&TranscodeReasons=ContainerBitrateExceedsLimit",
            ),
        )
    }

    @Test
    fun `a video bitrate alone`() {
        assertEquals(3_000_000, transcodeBitrateOf("/videos/x/master.m3u8?videoBitrate=3000000"))
    }

    @Test
    fun `no video bitrate says nothing`() {
        assertNull(transcodeBitrateOf("/videos/x/master.m3u8?AudioBitrate=128000"))
        assertNull(transcodeBitrateOf("/videos/x/master.m3u8?VideoBitrate=&AudioBitrate=1"))
        assertNull(transcodeBitrateOf("/videos/x/master.m3u8"))
    }

    @Test
    fun `a bitrate beyond an Int is held at its maximum`() {
        assertEquals(Int.MAX_VALUE, transcodeBitrateOf("/x?VideoBitrate=9999999999&AudioBitrate=1"))
    }
}
