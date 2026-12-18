package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import dev.jdtech.jellyfin.application.downloads.port.DownloadFailureNotice
import dev.jdtech.jellyfin.application.downloads.port.DownloadPump
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueueLog
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueueTexts
import dev.jdtech.jellyfin.application.downloads.port.DownloadText
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFailure
import dev.jdtech.jellyfin.downloads.R as DownloadsR
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.utils.download.DownloadTexts
import dev.jdtech.jellyfin.utils.download.failureText
import timber.log.Timber

/*
 * #970, ADR 0003 step 6: the Android side of the download queue, which is a service of
 * `application` now. Each class here implements one of its ports with what the queue did itself
 * before the move; `DownloaderModule` passes them to it.
 */

/** Starts [DownloadPumpService], which keeps the app alive while the queue's pump runs (#560). */
class DownloadPumpStarter(private val context: Context) : DownloadPump {
    override fun start() = DownloadPumpService.start(context)
}

/**
 * The notification of a download that failed for good: one per item, in a channel of its own, with
 * the show and the episode's number or the item's name.
 */
class DownloadFailureNotification(
    private val context: Context,
    // CE (#901): the title and the icon are core's.
    private val texts: DownloadTexts,
) : DownloadFailureNotice {
    override fun notifyFailed(item: Item) {
        val nm = context.getSystemService<NotificationManager>() ?: return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                nm.getNotificationChannel(FAILURE_CHANNEL_ID) == null
        ) {
            nm.createNotificationChannel(
                NotificationChannel(
                    FAILURE_CHANNEL_ID,
                    context.getString(DownloadsR.string.download_failures_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val title =
            if (item is Episode) {
                "${item.seriesName} · S%02dE%02d".format(item.parentIndexNumber, item.indexNumber)
            } else {
                item.name
            }
        val notification =
            NotificationCompat.Builder(context, FAILURE_CHANNEL_ID)
                .setSmallIcon(texts.failedNotificationIcon)
                .setContentTitle(context.getString(texts.failedNotificationTitle))
                .setContentText(title)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
        // Use item hashCode as id so each failed item gets its own notification.
        nm.notify(item.id.hashCode(), notification)
    }

    private companion object {
        const val FAILURE_CHANNEL_ID = "download_failures"
    }
}

/**
 * The words for a failure, from core's resources and this module's ([DownloadTexts.failureText]),
 * with the sizes formatted for the user's locale.
 */
class DownloadQueueTextsImpl(private val context: Context, private val texts: DownloadTexts) :
    DownloadQueueTexts {
    override fun failureText(reason: DownloadFailure): DownloadText =
        texts
            .failureText(reason) { bytes -> Formatter.formatFileSize(context, bytes) }
            .toDownloadText()

    private fun UiText.toDownloadText(): DownloadText =
        when (this) {
            is UiText.DynamicString -> DownloadText.Dynamic(value)
            is UiText.StringResource -> DownloadText.Resource(resId, *args)
        }
}

/**
 * The queue's log, to Timber, at the levels and under the tag it wrote before the move (Timber
 * would otherwise name the tag after this object).
 */
object TimberDownloadQueueLog : DownloadQueueLog {
    private const val TAG = "DownloadQueue"

    override fun info(message: String) = Timber.tag(TAG).i(message)

    override fun warn(error: Throwable?, message: String) =
        Timber.tag(TAG).run { if (error == null) w(message) else w(error, message) }

    override fun error(error: Throwable?, message: String) =
        Timber.tag(TAG).run { if (error == null) e(message) else e(error, message) }
}
