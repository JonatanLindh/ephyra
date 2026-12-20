package dev.jdtech.jellyfin.presentation.utils

import dev.jdtech.jellyfin.settings.domain.VideoQualities
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/**
 * #769: the download quality dialog offers the whole ladder when the server can transcode a
 * download down to a cap (Jellyfin), and the original only when it cannot.
 */
class DownloadQualityChoicesTest {
    @Test
    fun `a server that caps downloads gets the whole ladder`() {
        assertEquals(VideoQualities.bitrates, VideoQualities.downloadChoices(capped = true))
    }

    @Test
    fun `a server that cannot gets the original only`() {
        assertEquals(listOf(0), VideoQualities.downloadChoices(capped = false))
    }

    @Test
    fun `#1241 ask each time, the default, opens the dialog`() {
        assertNull(VideoQualities.presetDownload(VideoQualities.ASK_FOR_DOWNLOAD, capped = true))
        assertNull(VideoQualities.presetDownload(12_345, capped = true))
    }

    @Test
    fun `#1241 a set quality starts the download without asking`() {
        assertEquals(0, VideoQualities.presetDownload(0, capped = true))
        assertEquals(20_000_000, VideoQualities.presetDownload(20_000_000, capped = true))
    }

    @Test
    fun `#1241 a cap the server cannot apply downloads the original`() {
        assertEquals(0, VideoQualities.presetDownload(20_000_000, capped = false))
        assertEquals(0, VideoQualities.presetDownload(0, capped = false))
    }
}
