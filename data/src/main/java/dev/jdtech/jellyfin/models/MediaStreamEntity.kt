package dev.jdtech.jellyfin.models

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.VideoRangeType
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.MediaStreamId

@Entity(tableName = "mediastreams", indices = [Index("sourceId")])
data class MediaStreamEntity(
    @PrimaryKey val id: MediaStreamId,
    val sourceId: MediaSourceId,
    val title: String,
    val displayTitle: String?,
    val language: String,
    val type: MediaStreamType,
    val codec: String,
    val profile: String? = null,
    val isExternal: Boolean,
    val path: String,
    val channelLayout: String?,
    val videoRangeType: String?,
    val height: Int?,
    val width: Int?,
    val videoDoViTitle: String?,
    val downloadId: Long? = null,
    /** CE (#1215): [MediaStream.isOriginal], for the audio choice of a download. */
    @ColumnInfo(defaultValue = "0") val isOriginal: Boolean = false,
)

fun MediaStream.toMediaStreamEntity(
    id: MediaStreamId,
    sourceId: MediaSourceId,
    path: String,
): MediaStreamEntity {
    return MediaStreamEntity(
        id = id,
        sourceId = sourceId,
        title = title,
        displayTitle = displayTitle,
        language = language,
        type = type,
        codec = codec,
        profile = profile,
        isExternal = isExternal,
        path = path,
        channelLayout = channelLayout,
        videoRangeType = videoRangeType?.name,
        height = height,
        width = width,
        videoDoViTitle = videoDoViTitle,
        isOriginal = isOriginal,
    )
}

fun MediaStreamEntity.toMediaStream(): MediaStream {
    return MediaStream(
        title = title,
        displayTitle = displayTitle,
        language = language,
        type = type,
        codec = codec,
        profile = profile,
        isExternal = isExternal,
        path = path,
        channelLayout = channelLayout,
        videoRangeType = videoRangeType?.let(::storedVideoRangeType),
        height = height,
        width = width,
        videoDoViTitle = videoDoViTitle,
        isOriginal = isOriginal,
    )
}

/**
 * The stored column holds the constant name ([toMediaStreamEntity] writes `name`). It was read by
 * the server's serial name, so `DOVI_WITH_HDR10`, `HDR10_PLUS` and the other values whose two names
 * differ came back as null (#776). The serial name is accepted too, for a row written that way.
 */
internal fun storedVideoRangeType(value: String): VideoRangeType? =
    VideoRangeType.entries.firstOrNull { it.name == value }
        ?: VideoRangeType.entries.firstOrNull { it.serialName == value }
