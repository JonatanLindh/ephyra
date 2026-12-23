package dev.jdtech.jellyfin.utils.download

import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.downloads.R as DownloadsR
import dev.jdtech.jellyfin.models.UiText
import java.io.IOException
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/**
 * #970, ADR 0003 step 5: the downloader gives a reason and the queue makes the words. Each reason
 * gets the text the downloader and the queue gave before.
 */
class DownloadFailureTextTest {
    private fun textOf(reason: DownloadFailure) =
        TestDownloadTexts.failureText(reason) { bytes -> "$bytes B" } as UiText.StringResource

    @Test
    fun `not enough storage names the size needed and the space free`() {
        val text = textOf(DownloadFailure.NotEnoughStorage(neededBytes = 300, availableBytes = 100))
        assertEquals(TestDownloadTexts.NOT_ENOUGH_STORAGE, text.resId)
        assertEquals(listOf<Any>("300 B", "100 B"), text.args.toList())
    }

    @Test
    fun `each other reason has its own text`() {
        val expected =
            mapOf(
                DownloadFailure.StorageUnavailable to TestDownloadTexts.STORAGE_UNAVAILABLE,
                DownloadFailure.NoSources to DownloadsR.string.download_error_no_sources,
                DownloadFailure.VersionGone to DownloadsR.string.ce_download_error_version_gone,
                DownloadFailure.StartError(IOException("x")) to TestDownloadTexts.START_ERROR,
                DownloadFailure.DownloadingError to TestDownloadTexts.DOWNLOADING_ERROR,
            )
        for ((reason, resId) in expected) {
            assertEquals(resId, textOf(reason).resId, "$reason")
        }
    }

    @Test
    fun `a refusal names the server's status`() {
        val text = textOf(DownloadFailure.ServerRefused(403))
        assertEquals(DownloadsR.string.ce_download_error_server, text.resId)
        assertEquals(listOf<Any>(403), text.args.toList())
    }
}
