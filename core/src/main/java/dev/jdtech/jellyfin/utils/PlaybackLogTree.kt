package dev.jdtech.jellyfin.utils

import android.util.Log
import dev.jdtech.jellyfin.application.log.service.PlaybackLog
import timber.log.Timber

/**
 * CE (#961): hands the app's Timber lines to the [PlaybackLog] while a player is open, in every
 * build, so About can export them. Lines below debug are left out, and nothing is formatted while
 * no playback is recorded.
 */
class PlaybackLogTree(private val playbackLog: PlaybackLog) : Timber.Tree() {

    override fun isLoggable(tag: String?, priority: Int): Boolean =
        priority >= Log.DEBUG && playbackLog.isRecording

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        // Timber has added the error's whole stack trace to the message; the log keeps its causes.
        val own = if (t == null) message else message.substringBefore(t.toString()).trimEnd()
        playbackLog.record(level(priority), tag, own, t)
    }

    private fun level(priority: Int): Char =
        when (priority) {
            Log.DEBUG -> 'D'
            Log.INFO -> 'I'
            Log.WARN -> 'W'
            Log.ERROR -> 'E'
            Log.ASSERT -> 'A'
            else -> 'V'
        }
}
