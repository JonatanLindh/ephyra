package dev.jdtech.jellyfin.models

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.ServerType

/** The Room row of a [Server] (#899: the entity was `Server` before the domain had the model). */
@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: ServerId,
    val name: String,
    val currentServerAddressId: ServerAddressId?,
    val currentUserId: UserId?,
    /**
     * CE (#770): the kind of server, as [ServerType.value]. Every server saved before the column
     * existed is a Jellyfin server, so the migration gives them `jellyfin`.
     */
    @ColumnInfo(defaultValue = "jellyfin") val type: String = ServerType.JELLYFIN.value,
    /** CE (#1167): see [Server.autoSwitchAddress]; on for the servers saved before it existed. */
    @ColumnInfo(defaultValue = "1") val autoSwitchAddress: Boolean = true,
)

fun ServerEntity.toServer(): Server =
    Server(
        id = id,
        name = name,
        currentServerAddressId = currentServerAddressId,
        currentUserId = currentUserId,
        type = type,
        autoSwitchAddress = autoSwitchAddress,
    )

fun Server.toServerEntity(): ServerEntity =
    ServerEntity(
        id = id,
        name = name,
        currentServerAddressId = currentServerAddressId,
        currentUserId = currentUserId,
        type = type,
        autoSwitchAddress = autoSwitchAddress,
    )
