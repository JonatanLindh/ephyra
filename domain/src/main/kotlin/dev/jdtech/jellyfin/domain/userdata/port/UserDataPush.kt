package dev.jdtech.jellyfin.domain.userdata.port

import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.UserId

/**
 * CE (#660): the server's word that a user's watch data changed, pushed over the session socket
 * ([dev.jdtech.jellyfin.domain.server.port.ServerSession.userDataChanges]). Jellyfin sends it to
 * every session of the user when a device stops playing or something is marked played or favourite,
 * not for the progress reports during playback. One message can name hundreds of items (a whole
 * series marked played).
 */
data class UserDataPush(val userId: UserId, val items: List<PushedUserData>)

/**
 * One item of a [UserDataPush]: the user data as the server has it now, and, for a folder (a
 * season, a show), how many of its items are unplayed, and how often the item was played to the
 * end. Null where the server gave none.
 */
data class PushedUserData(
    val data: ServerUserData,
    val unplayedItemCount: Int? = null,
    val playCount: Int? = null,
) {
    val itemId: ItemId
        get() = data.itemId
}
