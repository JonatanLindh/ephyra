package dev.jdtech.jellyfin.server.jellyfin.mappers

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo

internal suspend fun MediaSourceInfo.toItemSource(
    context: MapperContext,
    itemId: ItemId,
    includePath: Boolean = false,
): ItemSource {
    // When the server decided this source needs transcoding it returns a (relative)
    // transcodingUrl — an HLS manifest on the playback path, a progressive stream
    // on the download path. Honor it over the original file.
    val transcodeUrl = transcodingUrl
    val transcoded = !transcodeUrl.isNullOrBlank()
    val path =
        when {
            transcodeUrl != null && transcoded -> serverUrl(context.baseUrl, transcodeUrl)
            protocol == MediaProtocol.FILE -> {
                try {
                    if (includePath) context.streamUrl(itemId, id.orEmpty().toMediaSourceId())
                    else ""
                } catch (_: Exception) {
                    ""
                }
            }
            protocol == MediaProtocol.HTTP -> this.path.orEmpty()
            else -> ""
        }
    return ItemSource(
        id = id.orEmpty().toMediaSourceId(),
        name = name.orEmpty(),
        type = ItemSourceType.REMOTE,
        path = path,
        size = size ?: 0,
        mediaStreams = mediaStreams?.map { it.toMediaStream(context.baseUrl) } ?: emptyList(),
        transcoded = transcoded,
        container = container,
        bitrate = bitrate,
        defaultAudioStreamIndex = defaultAudioStreamIndex,
        defaultSubtitleStreamIndex = defaultSubtitleStreamIndex,
        transcodeBitrate = transcodeUrl?.takeIf { transcoded }?.let(::transcodeBitrateOf),
        runtimeTicks = runTimeTicks,
    )
}

/**
 * CE (#1016): the bitrate the server encodes a transcode with, from its [transcodingUrl]: the
 * `VideoBitrate` and `AudioBitrate` parameters together. Null without a video bitrate.
 */
internal fun transcodeBitrateOf(transcodingUrl: String): Int? {
    val query = transcodingUrl.substringAfter('?', "")
    if (query.isEmpty()) return null
    val params =
        query.split('&').associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
    val video = params["videobitrate"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
    val audio = params["audiobitrate"]?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
    return (video + audio).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
