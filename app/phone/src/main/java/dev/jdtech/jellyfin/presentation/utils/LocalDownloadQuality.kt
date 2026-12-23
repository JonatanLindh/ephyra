package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.runtime.staticCompositionLocalOf
import dev.jdtech.jellyfin.settings.domain.VideoQualities

/**
 * CE (#1241): reads the download quality setting (a rung of `VideoQualities`, or
 * [VideoQualities.ASK_FOR_DOWNLOAD]). Provided by MainActivity; the download quality dialog reads
 * it each time it opens, so a change in Settings counts at once.
 */
val LocalDownloadQuality =
    staticCompositionLocalOf<() -> Int> { { VideoQualities.ASK_FOR_DOWNLOAD } }

/**
 * CE (#1308): reads the "Convert Dolby Vision downloads" setting. Provided by MainActivity; the
 * download quality dialog reads it each time it opens, to say which versions the server converts.
 */
val LocalDownloadConvertsDolbyVision = staticCompositionLocalOf<() -> Boolean> { { false } }
