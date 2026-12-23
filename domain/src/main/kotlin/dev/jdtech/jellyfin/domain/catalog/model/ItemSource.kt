package dev.jdtech.jellyfin.domain.catalog.model

import dev.jdtech.jellyfin.domain.common.model.MediaSourceId

data class ItemSource(
    val id: MediaSourceId,
    val name: String,
    val type: ItemSourceType,
    val path: String,
    val size: Long,
    val mediaStreams: List<MediaStream>,
    val downloadId: Long? = null,
    /**
     * True when [path] points at a server-side transcode rather than the original file: an HLS
     * manifest on the playback path, or a progressive stream on the download path (Dolby Vision
     * conversion or a user-picked quality cap).
     */
    val transcoded: Boolean = false,
    /** CE (#510): for the media info sheet. A downloaded source has neither. */
    val container: String? = null,
    val bitrate: Int? = null,
    /** CE (#580): the audio stream the server plays, and puts in a transcode, for this source. */
    val defaultAudioStreamIndex: Int? = null,
    /**
     * CE (#728): the play session of a transcode on the playback path, which the playback reports
     * name once the player loads it. Null for anything else.
     */
    val playSessionId: String? = null,
    /** CE (#767): the subtitle stream the server picks for this user, -1 or null for none. */
    val defaultSubtitleStreamIndex: Int? = null,
    /**
     * CE (#1016): the most a [transcoded] source carries, in bits per second, as the server says it
     * (video and audio together). Null when the server does not say, and for the original file.
     */
    val transcodeBitrate: Int? = null,
    /**
     * CE (#1294): how long this version runs, as the server says it. Two versions of an item with
     * different runtimes are different cuts. Null when the server does not say, and for a download.
     */
    val runtimeTicks: Long? = null,
)

enum class ItemSourceType {
    REMOTE,
    LOCAL,
}
