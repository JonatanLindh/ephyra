package dev.jdtech.jellyfin.server.jellyfin

import android.app.Application
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.repository.StandInServer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #1277: the URL of an item's file carries the access token, because neither player sends an
 * `Authorization` header with it and a server behind a proxy that wants one refuses the request.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class DirectPlayUrlTokenTest {
    private val itemId = "11111111-1111-1111-1111-111111111111".toItemId()
    private val sourceId = "22222222222222222222222222222222".toMediaSourceId()

    @Test
    fun `the token is added to a URL that has a query`() {
        assertEquals(
            "https://jf.example/Videos/1/stream?static=true&ApiKey=abc",
            withAccessToken("https://jf.example/Videos/1/stream?static=true", "abc"),
        )
    }

    @Test
    fun `the token starts the query of a URL without one`() {
        assertEquals(
            "https://jf.example/Audio/1/stream?ApiKey=abc",
            withAccessToken("https://jf.example/Audio/1/stream", "abc"),
        )
    }

    @Test
    fun `a token is encoded`() {
        assertEquals(
            "https://jf.example/a?ApiKey=a%26b%3Dc",
            withAccessToken("https://jf.example/a", "a&b=c"),
        )
    }

    @Test
    fun `no token and no URL leave the URL as it is`() {
        assertEquals("https://jf.example/a?b=c", withAccessToken("https://jf.example/a?b=c", null))
        assertEquals("https://jf.example/a?b=c", withAccessToken("https://jf.example/a?b=c", ""))
        assertEquals("", withAccessToken("", "abc"))
    }

    @Test
    fun `the file of an item is asked for with the token of the signed-in user`() = runBlocking {
        val api = JellyfinApi(StandInServer.context())
        JellyfinServerSession(api).use("https://jf.example", "tok123", USER)

        val url = api.mapperContext().streamUrl(itemId, sourceId)

        assertTrue(
            url.startsWith(
                "https://jf.example/Videos/11111111-1111-1111-1111-111111111111/stream?",
            ),
            url,
        )
        assertTrue("static=true" in url, url)
        assertTrue("mediaSourceId=22222222222222222222222222222222" in url, url)
        assertTrue(url.endsWith("&ApiKey=tok123"), url)
    }

    @Test
    fun `nobody signed in gives the URL without a token`() = runBlocking {
        val api = JellyfinApi(StandInServer.context())
        JellyfinServerSession(api).use("https://jf.example", null, null)

        assertFalse("ApiKey" in api.mapperContext().streamUrl(itemId, sourceId))
    }

    private companion object {
        val USER = "33333333-3333-3333-3333-333333333333".toUserId()
    }
}
