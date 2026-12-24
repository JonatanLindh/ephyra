package dev.jdtech.jellyfin.api

import android.app.Application
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.server.model.ServerType
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.domain.server.port.RequestWatcher
import dev.jdtech.jellyfin.domain.server.port.WatchedRequest
import dev.jdtech.jellyfin.repository.StandInServer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#1291): what [JellyfinApi] tells the request watcher and [JellyfinApi.serverReturned] about
 * requests to a server that is not in use any more when they end. The SDK puts the address in the
 * request when it builds the call, and OkHttp starts the call later when five are out to that host.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class RequestsAcrossASwitchTest {
    /** While true, server A keeps its requests waiting for [letGo]. */
    @Volatile private var hold = true
    @Volatile private var statusOfA = 200
    private val letGo = CountDownLatch(1)

    /** Counted down when A keeps its first request waiting: [hold] can change then. */
    private val held = CountDownLatch(1)

    private val serverA =
        StandInServer(concurrent = true) {
            if (hold) {
                held.countDown()
                letGo.await(10, TimeUnit.SECONDS)
            }
            StandInServer.Response(statusOfA, body = "[]".toByteArray())
        }
    private val serverB =
        StandInServer(concurrent = true) { StandInServer.Response(200, body = "[]".toByteArray()) }

    private val active = ActiveServerHolder()
    private val api = JellyfinApi(StandInServer.context(), activeServer = active)

    /** Each request as the server in use when it started, and how it ended. */
    private val ends = Collections.synchronizedList(mutableListOf<String>())

    init {
        api.requestWatcher =
            object : RequestWatcher {
                override fun onStarted(): WatchedRequest {
                    val startedOn = active.value.serverId?.value
                    return object : WatchedRequest {
                        override fun onAnswered() {
                            ends += "$startedOn answered"
                        }

                        override fun onUnanswered() {
                            ends += "$startedOn unanswered"
                        }

                        override fun onCancelled() {
                            ends += "$startedOn cancelled"
                        }
                    }
                }
            }
    }

    @AfterEach
    fun stop() {
        letGo.countDown()
        serverA.close()
        serverB.close()
    }

    private fun use(baseUrl: String, id: String) =
        active.switchTo(
            ActiveServer(
                type = ServerType.JELLYFIN.value,
                serverId = id.toServerId(),
                baseUrl = baseUrl,
                accessToken = "token-$id",
            ),
        )

    private suspend fun request() = runCatching { api.userApi.getPublicUsers() }

    private fun CoroutineScope.requests(count: Int): List<Deferred<*>> =
        List(count) { async(Dispatchers.IO) { request() } }

    private suspend fun waitFor(condition: () -> Boolean) =
        withTimeout(10_000) { while (!condition()) delay(5) }

    /** Six requests to A, of which OkHttp starts the sixth only after the switch to B. */
    private fun sixAcrossASwitch() = runBlocking {
        use(serverA.baseUrl, "a")
        val requests = requests(6)
        waitFor {
            serverA.requests.size == 5 && api.httpClient.dispatcher.queuedCallsCount() == 1
        }
        use(serverB.baseUrl, "b")
        letGo.countDown()
        withTimeout(10_000) { requests.awaitAll() }
        assertEquals(6, serverA.requests.size, "the sixth went to A after the switch")
        assertEquals(0, serverB.requests.size)
    }

    @Test
    fun `a queued request that an old server answers after the switch says nothing`() {
        sixAcrossASwitch()

        assertEquals(List(5) { "a cancelled" } + "b cancelled", ends.sorted())
    }

    @Test
    fun `a queued request that fails on an old server after the switch says nothing`() {
        statusOfA = 503

        sixAcrossASwitch()

        assertEquals(List(5) { "a cancelled" } + "b cancelled", ends.sorted())
    }

    // #1293: two servers on one origin, one under the other's path. The address of a request to
    // the one at /b is also under the address of the one at the root.
    @Test
    fun `a late answer of a server under the path of the one in use says nothing`() = runBlocking {
        use("${serverA.baseUrl}/b", "b")
        val requests = requests(2)
        waitFor { serverA.requests.size == 2 }
        use(serverA.baseUrl, "a")
        letGo.countDown()
        withTimeout(10_000) { requests.awaitAll() }

        assertEquals(listOf("b cancelled", "b cancelled"), ends.sorted())
    }

    @Test
    fun `a late failure of a server under the path of the one in use is not its return`() {
        statusOfA = 503
        val returns = returnsDuring {
            use("${serverA.baseUrl}/b", "b")
            val failing = requests(1)
            waitFor { serverA.requests.size == 1 }
            use(serverA.baseUrl, "a")
            letGo.countDown()
            withTimeout(10_000) { failing.awaitAll() }
            // The server at the root answers: no failure of its own came before.
            hold = false
            statusOfA = 200
            request()
        }

        assertEquals(0, returns)
    }

    // The other way round: the server in use is the one under the path. Its address already tells
    // the two apart, and its own requests still count.
    @Test
    fun `a late answer of the server at the root says nothing for the one under its path`() =
        runBlocking {
            use(serverA.baseUrl, "a")
            val requests = requests(1)
            waitFor { serverA.requests.size == 1 }
            use("${serverA.baseUrl}/b", "b")
            letGo.countDown()
            withTimeout(10_000) { requests.awaitAll() }
            hold = false
            request()

            assertEquals(listOf("a cancelled", "b answered"), ends.toList())
        }

    // A new token on the same server (signed in again, or another user): what was sent with the
    // old one is not counted, and what is sent with the new one is.
    @Test
    fun `a request sent with the token before a new sign-in says nothing`() = runBlocking {
        use(serverA.baseUrl, "a")
        val requests = requests(1)
        waitFor { serverA.requests.size == 1 }
        active.onSameServer { it.copy(accessToken = "token-a2") }
        letGo.countDown()
        withTimeout(10_000) { requests.awaitAll() }
        hold = false
        request()

        assertEquals(listOf("a cancelled", "a answered"), ends.toList())
    }

    @Test
    fun `requests to the server in use count, also under a path and with a slash at the end`() =
        runBlocking {
            use("${serverB.baseUrl}/", "b")
            request()
            use("${serverB.baseUrl}/jellyfin/", "b")
            request()

            assertEquals(listOf("b answered", "b answered"), ends.toList())
            assertEquals("/jellyfin/Users/Public", serverB.requests.last().path)
        }

    @Test
    fun `after a move to another address only requests to the new address count`() = runBlocking {
        use(serverA.baseUrl, "a")
        val toOldAddress = requests(1)
        waitFor { serverA.requests.size == 1 }

        // The same server, at the address of serverB.
        active.onSameServer { it.copy(baseUrl = serverB.baseUrl) }
        letGo.countDown()
        toOldAddress.awaitAll()
        request()

        assertEquals(listOf("a cancelled", "a answered"), ends.toList())
    }

    /** How often [JellyfinApi.serverReturned] emits during [block]. */
    private fun returnsDuring(block: suspend CoroutineScope.() -> Unit): Int = runBlocking {
        var returns = 0
        val watching =
            launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
                api.serverReturned.collect { returns++ }
            }
        block()
        watching.cancel()
        returns
    }

    @Test
    fun `a late answer of the old server after a failure of it is not the new server's return`() {
        val returns = returnsDuring {
            use(serverA.baseUrl, "a")
            val late = requests(1)
            waitFor { held.count == 0L }
            hold = false
            statusOfA = 503
            request()

            use(serverB.baseUrl, "b")
            statusOfA = 200
            letGo.countDown()
            late.awaitAll()
        }

        assertEquals(0, returns)
    }

    @Test
    fun `the first answer of a new server is no return after a failure of the old one`() {
        hold = false
        statusOfA = 503

        val returns = returnsDuring {
            use(serverA.baseUrl, "a")
            request()
            use(serverB.baseUrl, "b")
            request()
        }

        assertEquals(0, returns)
    }

    @Test
    fun `a server that failed at one address and answers at another has returned`() {
        hold = false
        statusOfA = 503

        val returns = returnsDuring {
            use(serverA.baseUrl, "a")
            request()
            active.onSameServer { it.copy(baseUrl = serverB.baseUrl) }
            request()
        }

        assertEquals(1, returns)
    }
}
