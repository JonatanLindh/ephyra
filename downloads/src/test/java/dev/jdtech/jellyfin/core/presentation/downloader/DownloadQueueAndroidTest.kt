package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import dev.jdtech.jellyfin.application.downloads.port.DownloadText
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.downloads.R as DownloadsR
import dev.jdtech.jellyfin.utils.download.TestDownloadTexts
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #970, ADR 0003 step 6: the Android side of the download queue. The queue's tests in `application`
 * check which failures get a notice and which text; these check what the notice and the text become
 * on Android, as the queue made them before it moved.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class DownloadQueueAndroidTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the notice of a failed episode names the show and the episode, one per item`() {
        val notice = DownloadFailureNotification(context, TestDownloadTexts)
        val first = episode(index = 1)

        notice.notifyFailed(first)
        notice.notifyFailed(episode(index = 12))
        notice.notifyFailed(first)

        val manager = context.getSystemService(NotificationManager::class.java)
        val shown =
            shadowOf(manager).allNotifications.map {
                it.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
            }
        assertEquals(listOf("Show · S01E01", "Show · S01E12"), shown.sorted())
        val channel = manager.getNotificationChannel("download_failures")
        assertEquals(
            context.getString(DownloadsR.string.download_failures_channel_name),
            channel.name.toString(),
        )
    }

    @Test
    fun `the text of a failure is the resource and its arguments, sizes formatted`() {
        val texts = DownloadQueueTextsImpl(context, TestDownloadTexts)

        val refused = texts.failureText(DownloadFailure.ServerRefused(403))
        assertEquals(
            DownloadText.Resource(DownloadsR.string.ce_download_error_server, 403),
            refused,
        )

        val storage =
            texts.failureText(
                DownloadFailure.NotEnoughStorage(neededBytes = 2_000_000, availableBytes = 1_000),
            )
        val resource = storage as DownloadText.Resource
        assertEquals(TestDownloadTexts.NOT_ENOUGH_STORAGE, resource.resId)
        assertEquals(
            listOf<Any>(
                android.text.format.Formatter.formatFileSize(context, 2_000_000),
                android.text.format.Formatter.formatFileSize(context, 1_000),
            ),
            resource.args.toList(),
        )
    }

    private fun episode(index: Int) =
        Episode(
            id = UUID.randomUUID().toString().toItemId(),
            name = "Episode $index",
            originalTitle = null,
            overview = "",
            indexNumber = index,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = true,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            seriesId = UUID.randomUUID().toString().toItemId(),
            seriesName = "Show",
            seasonId = UUID.randomUUID().toString().toItemId(),
            seasonName = "Season 1",
            communityRating = null,
            people = emptyList(),
            missing = false,
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )
}
