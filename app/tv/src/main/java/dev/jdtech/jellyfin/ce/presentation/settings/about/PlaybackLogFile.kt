package dev.jdtech.jellyfin.ce.presentation.settings.about

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import timber.log.Timber

/**
 * CE (#961): saves the playback log as a text file where a TV user can reach it. Most TVs have no
 * share sheet, so it goes to Downloads (a file manager, or an app that sends files off the TV, can
 * pick it up there). Android 9 has no Downloads collection without a permission: there it goes to
 * the app's own folder on the shared storage. Returns where it went, or null when it failed.
 */
internal fun savePlaybackLog(context: Context, text: String): String? {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    val name = "ephyra-playback-log-$stamp.txt"
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values =
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
            val resolver = context.contentResolver
            val uri =
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: return null
            "${Environment.DIRECTORY_DOWNLOADS}/$name"
        } else {
            val dir = context.getExternalFilesDir(null) ?: return null
            val file = File(dir, name)
            file.writeText(text)
            file.absolutePath
        }
    } catch (e: Exception) {
        Timber.e(e, "Could not save the playback log")
        null
    }
}
