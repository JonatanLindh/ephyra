package dev.jdtech.jellyfin.models

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId

/**
 * Persisted record of a queued download waiting for a free slot. When the app is killed while items
 * are still Pending (not yet picked up by the download pump), this table lets us recover them on
 * next launch. Rows are deleted once the item transitions to Downloading or is removed by the user.
 */
@Entity(tableName = "pending_downloads")
data class PendingDownloadDto(
    @PrimaryKey val itemId: ItemId,
    val itemKind: String,
    val addedAt: Long,
    /** Download-quality bitrate cap (bits/sec) chosen for this item; null = original. */
    val maxBitrate: Int? = null,
    /** True when Smart Downloads queued this item, so the download stays removable by it. */
    @ColumnInfo(defaultValue = "0") val smartQueued: Boolean = false,
    /** Null for rows written before queue order and expiry used separate timestamps. */
    @ColumnInfo(defaultValue = "NULL") val savedAt: Long? = null,
    /** CE (#1294): the version asked for; null when none was named, and for rows from before. */
    @ColumnInfo(defaultValue = "NULL") val sourceId: MediaSourceId? = null,
    /**
     * CE (#1309): what the version should be like when none is named, as on a source row
     * (`ItemSourceEntity.likeName`); null when the queue was told nothing, and for rows from
     * before.
     */
    @ColumnInfo(defaultValue = "NULL") val likeName: String? = null,
    @ColumnInfo(defaultValue = "NULL") val likeHeight: Int? = null,
    @ColumnInfo(defaultValue = "NULL") val likeBitrate: Int? = null,
)
