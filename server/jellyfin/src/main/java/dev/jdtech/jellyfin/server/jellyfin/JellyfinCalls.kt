package dev.jdtech.jellyfin.server.jellyfin

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.server.jellyfin.mappers.MapperContext
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * #756: on the IO dispatcher, with the SDK's failures translated to [ServerException] (see
 * [asServerException]); anything else leaves as it is. The block runs in a scope of its own, so a
 * failing child (search, extras) reaches the translation instead of failing the dispatcher's scope
 * with the SDK's exception.
 */
internal suspend fun <T> call(block: suspend CoroutineScope.() -> T): T =
    withContext(Dispatchers.IO) {
        try {
            coroutineScope(block)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw e.asServerException() ?: e
        }
    }

/**
 * #899: [call] with [pin] as the client's value for the whole call ([JellyfinApi.pinnedTo]): the
 * ports of a server `CurrentMediaServer` handed a value
 * ([dev.jdtech.jellyfin.domain.server.port.MediaServer.at]) run each call this way.
 */
internal suspend fun <T> JellyfinApi.pinnedCall(
    pin: ActiveServer?,
    block: suspend CoroutineScope.() -> T,
): T = pinnedTo(pin) { call(block) }

/** The user the client is signed in as; an [IllegalStateException] when nobody is. */
internal val JellyfinApi.currentUserId: UUID
    get() =
        userId
            ?: throw IllegalStateException(
                "No authenticated user. userId is null — session may have expired.",
            )

/** The base URL of the current server, empty when none is set. */
internal fun JellyfinApi.baseUrl(): String = api.baseUrl.orEmpty()

/**
 * [url] with the access token as `ApiKey`, the query parameter Jellyfin's web client sends (#1277).
 *
 * For the URLs a player or the download fetches itself, the file of an item and a theme song: mpv
 * sends no `Authorization` header and ExoPlayer's requests carry none either. Jellyfin serves a
 * file without a token, but a server or proxy in front of it that wants to know the user refuses
 * the request. The server's own transcode URLs already have the token.
 */
internal fun withAccessToken(url: String, accessToken: String?): String {
    if (url.isEmpty() || accessToken.isNullOrEmpty()) return url
    val separator = if ('?' in url) '&' else '?'
    return url + separator + "ApiKey=" + URLEncoder.encode(accessToken, "UTF-8")
}

/**
 * What the mappers need from the current server. Built at each mapping, never kept: the base URL
 * changes when the user switches server.
 */
internal fun JellyfinApi.mapperContext() =
    MapperContext(
        baseUrl = baseUrl(),
        streamUrl = { id, source ->
            try {
                withAccessToken(
                    videoApi.getVideoStreamUrl(
                        id.toUuid(),
                        static = true,
                        mediaSourceId = source.asString(),
                    ),
                    api.accessToken,
                )
            } catch (e: Exception) {
                Timber.e(e)
                ""
            }
        },
    )
