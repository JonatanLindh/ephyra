package dev.jdtech.jellyfin.models

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey
import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.server.model.ServerAddress

/** The Room row of a [ServerAddress] (#899). */
@Entity(
    tableName = "serverAddresses",
    foreignKeys =
        [
            ForeignKey(
                entity = ServerEntity::class,
                parentColumns = arrayOf("id"),
                childColumns = arrayOf("serverId"),
                onDelete = ForeignKey.CASCADE,
            ),
        ],
)
data class ServerAddressEntity(
    @PrimaryKey val id: ServerAddressId,
    @ColumnInfo(index = true) val serverId: ServerId,
    val address: String,
    /**
     * CE (#1167): the place in the server's order, lowest first. The migration to schema 25 puts
     * each server's current address first (0) and its other addresses after it (1).
     */
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
)

fun ServerAddressEntity.toServerAddress(): ServerAddress =
    ServerAddress(id = id, serverId = serverId, address = address, position = position)

fun ServerAddress.toServerAddressEntity(): ServerAddressEntity =
    ServerAddressEntity(id = id, serverId = serverId, address = address, position = position)
