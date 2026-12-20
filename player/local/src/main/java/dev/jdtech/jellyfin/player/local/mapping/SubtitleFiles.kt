package dev.jdtech.jellyfin.player.local.mapping

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.SubtitleDeliveryMethod
import dev.jdtech.jellyfin.player.core.domain.models.ExternalSubtitle
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitle
import dev.jdtech.jellyfin.player.local.domain.DeviceSubtitleFormat

/** The image subtitle formats: pictures, not text (PGS, VobSub, DVB). */
internal val IMAGE_SUBTITLE_TYPES =
    setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)

/** A subtitle the player loads as a file of its own, next to the stream. */
data class SubtitleFile(
    val title: String,
    val language: String,
    val path: String,
    val mimeType: String,
    /** True for a track that is inside the video file, which the server extracts (#597). */
    val embedded: Boolean,
    val forced: Boolean,
    val default: Boolean,
)

/**
 * The subtitles of [source] to load as files of their own, in the order the track dialog lists
 * them.
 *
 * For a stream that plays directly these are the external ones: the tracks inside the file come
 * with the stream. `isExternal` reflects the *server's* original file layout, which only matters
 * for a REMOTE source. A LOCAL (downloaded) source only ever has a mediastreams row for a subtitle
 * that was saved as its own sidecar file (downloadExternalMediaStreams never writes a row for a
 * track that stays muxed inside the downloaded video), so every row on a LOCAL source is a real
 * external file on disk, regardless of `isExternal`.
 *
 * CE (#597): a transcode does not carry the tracks inside the file. The server extracts the ones it
 * can and lists each with a delivery URL of its own, so the text tracks among those are loaded as
 * files too, before the external ones, which is the order of a stream that plays directly. Left out
 * is a track the server lists without a URL, or in a format no player reads from a file. The image
 * tracks (PGS, VobSub, DVB) are in since #613: ExoPlayer reads the files the server makes of them
 * with [ImageSubtitleParserFactory], and mpv reads them itself. Only for a transcode: for a stream
 * that plays directly the server can list the same URLs (it does for mpv's profile), and the track
 * would then be there twice.
 */
fun subtitleFiles(source: ItemSource): List<SubtitleFile> {
    val local = source.type == ItemSourceType.LOCAL
    val delivered =
        source.mediaStreams.filter {
            it.type == MediaStreamType.SUBTITLE && !it.path.isNullOrBlank()
        }
    val embedded =
        if (!local && source.transcoded) {
            delivered.filter {
                !it.isExternal &&
                    it.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL &&
                    subtitleMimeType(it.codec, it.path) in FILE_SUBTITLE_TYPES
            }
        } else {
            emptyList()
        }
    val external = delivered.filter { local || it.isExternal }
    return embedded.map { it.toSubtitleFile(embedded = true, local) } +
        external.map { it.toSubtitleFile(embedded = false, local) }
}

/** The subtitle formats a player can load from a file of their own. */
private val FILE_SUBTITLE_TYPES =
    setOf(
        MimeTypes.APPLICATION_SUBRIP,
        MimeTypes.TEXT_VTT,
        MimeTypes.TEXT_SSA,
        MimeTypes.APPLICATION_TTML,
    ) + IMAGE_SUBTITLE_TYPES

private fun MediaStream.toSubtitleFile(embedded: Boolean, local: Boolean) =
    SubtitleFile(
        title = title,
        language = language,
        path = path!!,
        // A downloaded file's name says nothing about its format.
        mimeType = subtitleMimeType(codec, path.takeUnless { local }),
        embedded = embedded,
        forced = isForced,
        default = isDefault,
    )

/**
 * The MIME type of a subtitle file. The format in the server's delivery [url]
 * (".../Stream.srt?...") comes first: the server converts a text track it cannot deliver as it is,
 * and the stream's [codec] is then that of the file's track, not of what is delivered. Without a
 * format in the URL the codec decides.
 */
fun subtitleMimeType(codec: String, url: String?): String {
    val format =
        url?.substringBefore('?')
            ?.substringBefore('#')
            ?.substringAfterLast('/')
            ?.substringAfterLast('.', "")
            ?.lowercase()
    return format?.let(::mimeTypeOfSubtitleFormat)
        ?: mimeTypeOfSubtitleFormat(codec.lowercase())
        ?: MimeTypes.TEXT_UNKNOWN
}

/** CE (#853): the MIME type of a subtitle file from the device. */
val DeviceSubtitleFormat.mimeType: String
    get() = mimeTypeOfSubtitleFormat(extension) ?: MimeTypes.TEXT_UNKNOWN

/** CE (#853): files from the device as the player's subtitle files: a title, no language. */
fun List<DeviceSubtitle>.asExternalSubtitles(): List<ExternalSubtitle> = map {
    ExternalSubtitle(
        title = it.name,
        language = "",
        uri = it.path.toUri(),
        mimeType = it.format.mimeType,
    )
}

/**
 * The subtitle files of [item]'s media item: its own, then CE (#853) the [deviceFiles] loaded from
 * the device for it, last, so the track list keeps its order. Every stream of the item, also a
 * reload (a quality or transcode audio switch), gets its media item from here, so a device file
 * stays with the item. A device file is a copy in the app's cache, a path without a scheme, as a
 * downloaded item's subtitle files: ExoPlayer and mpv both open it as a local file. [externalLabel]
 * names an external file that has no title.
 */
fun subtitleConfigurations(
    item: PlayerItem,
    deviceFiles: List<DeviceSubtitle>,
    externalLabel: String,
): List<MediaItem.SubtitleConfiguration> =
    (item.externalSubtitles + deviceFiles.asExternalSubtitles()).map {
        it.subtitleConfiguration(externalLabel)
    }

/** CE (#853): a device file as [subtitleConfigurations] lists it, for an engine to add as it is. */
fun deviceSubtitleConfiguration(file: DeviceSubtitle): MediaItem.SubtitleConfiguration =
    listOf(file).asExternalSubtitles().single().subtitleConfiguration(externalLabel = "")

private fun ExternalSubtitle.subtitleConfiguration(
    externalLabel: String,
): MediaItem.SubtitleConfiguration =
    MediaItem.SubtitleConfiguration.Builder(uri)
        .setId(uri.toString())
        .setLabel(
            // CE (#597): a track of the file itself that the server delivers apart (during a
            // transcode) is named as it is when the stream carries it.
            if (embedded) title.ifBlank { null } else title.ifBlank { externalLabel },
        )
        .setMimeType(mimeType)
        .setLanguage(language)
        .setSelectionFlags(
            if (embedded) {
                (if (default) C.SELECTION_FLAG_DEFAULT else 0) or
                    (if (forced) C.SELECTION_FLAG_FORCED else 0)
            } else {
                0
            },
        )
        .build()

private fun mimeTypeOfSubtitleFormat(format: String): String? =
    when (format) {
        "subrip",
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        "webvtt",
        "vtt" -> MimeTypes.TEXT_VTT
        "ass",
        "ssa" -> MimeTypes.TEXT_SSA
        "ttml" -> MimeTypes.APPLICATION_TTML
        // Image subtitle files: ImageSubtitleParserFactory reads the ones the server makes (#613).
        "pgssub",
        "sup" -> MimeTypes.APPLICATION_PGS
        "dvdsub",
        "idx" -> MimeTypes.APPLICATION_VOBSUB
        "dvbsub" -> MimeTypes.APPLICATION_DVBSUBS
        else -> null
    }
