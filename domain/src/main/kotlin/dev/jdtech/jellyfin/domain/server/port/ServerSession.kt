package dev.jdtech.jellyfin.domain.server.port

import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import kotlinx.coroutines.flow.Flow

/**
 * The server and user the app is talking to right now. More members arrive with later tasks.
 *
 * #899: [baseUrl], [userId] and [accessToken] are each read from the [ActiveServerHolder] when
 * asked; code that needs more than one of them reads [ActiveServerHolder.value] once instead. The
 * session does not change them: switching servers, users or addresses is a write to the holder.
 */
interface ServerSession {
    /** Null when no server is set. */
    val baseUrl: String?

    /** Null when nobody is signed in. */
    val userId: UserId?

    /** #763: the current user's token, null when nobody is signed in. */
    val accessToken: String?

    /** #763: tokens the server refused while they were the current one. */
    val unauthorized: Flow<String>

    /** #762: emits when a request of the app's reaches the server again after failed ones. */
    val serverReturned: Flow<Unit>

    /**
     * #763: told how each request of the app goes; the reachability banner follows it. Called on
     * the request's own thread, so it is read and written as a volatile field.
     */
    var requestWatcher: RequestWatcher?

    /** #763: how long [probe] waits at most; never more than [MAX_PROBE_TIMEOUT_MS]. */
    val probeTimeoutMs: Long

    /**
     * #763: asks the server whether it is there. True when it answered, false when it did not, null
     * when no server is set.
     */
    suspend fun probe(): Boolean?

    /**
     * #763: false when the server says the current token is not valid. Throws a
     * [dev.jdtech.jellyfin.domain.server.model.ServerException] when it cannot say: no answer, or
     * another error.
     */
    suspend fun isTokenValid(): Boolean

    /**
     * #763: keeps the server's session socket open while collected. Completes at once when the
     * server has none.
     */
    fun keepAlive(): Flow<Nothing>

    /**
     * CE (#660): the server's messages that the current user's watch data changed, while collected.
     * A subscription of its own on the same socket as [keepAlive], so a failure here cannot close
     * the socket that keeps the session. A message that cannot be read is skipped. Completes at
     * once when the server has no session socket.
     */
    fun userDataChanges(): Flow<UserDataPush>

    /** The URL of a user's profile picture, or null when no server is set. */
    fun userImageUrl(userId: UserId, tag: String): String?

    /** #757: the current user's next episode autoplay setting, null when the server gave none. */
    suspend fun autoPlayNextEpisode(): Boolean?

    /**
     * #757: the profile picture of the user the token sent is for, as the server has it now. The
     * user comes from the answer, not from [userId]: the user may be switched while the request
     * runs, and the answer is about the token that was sent.
     */
    suspend fun currentUserImage(): UserImage

    companion object {
        /**
         * #758: the longest [probeTimeoutMs] of any adapter, for code that waits for a probe to end
         * without a session at hand (`ServerAwayReload`).
         */
        const val MAX_PROBE_TIMEOUT_MS = 3_000L
    }
}

/** #757: a user and the tag of their profile picture, null when they have none. */
data class UserImage(val userId: UserId, val tag: String?)
