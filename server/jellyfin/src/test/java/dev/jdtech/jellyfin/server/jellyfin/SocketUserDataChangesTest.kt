package dev.jdtech.jellyfin.server.jellyfin

import android.app.Application
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.server.model.ServerType
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.domain.userdata.port.ServerUserData
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import dev.jdtech.jellyfin.repository.StandInServer
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Collections
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionState
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#660): the server's `UserDataChanged` messages reach [JellyfinServerSession.userDataChanges]
 * in our types, an unreadable one is skipped without closing the socket, and the subscription comes
 * and goes without touching the socket [JellyfinServerSession.keepAlive] keeps. It follows a switch
 * of token on its own, and with both subscriptions a switch reconnects the socket once.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class SocketUserDataChangesTest {
    private val sockets = FakeSockets()
    private val active =
        ActiveServerHolder().apply {
            switchTo(
                ActiveServer(
                    type = ServerType.JELLYFIN.value,
                    serverId = "a".toServerId(),
                    baseUrl = "http://a.test",
                    accessToken = "token-a",
                    userId = USER.toUserId(),
                ),
            )
        }
    private val api =
        JellyfinApi(StandInServer.context(), activeServer = active, socketConnections = sockets)
    private val session = JellyfinServerSession(api)

    @Test
    fun `a pushed change arrives in our types`() = runBlocking {
        val keeper = launch(Dispatchers.IO) { session.keepAlive().collect {} }
        try {
            sockets.awaitConnects(1)
            val conn = sockets.made.single()
            val received = Collections.synchronizedList(mutableListOf<UserDataPush>())
            val collector =
                launch(Dispatchers.IO) { session.userDataChanges().collect { received += it } }
            try {
                delay(100)
                conn.receive(userDataChanged(ITEM_HEX, MESSAGE_1))
                withTimeout(2_000) { while (received.isEmpty()) delay(10) }

                val lastPlayed =
                    ZonedDateTime.parse(LAST_PLAYED)
                        .withZoneSameInstant(ZoneId.systemDefault())
                        .toLocalDateTime()
                assertEquals(
                    UserDataPush(
                        userId = USER.toUserId(),
                        items =
                            listOf(
                                PushedUserData(
                                    ServerUserData(
                                        itemId = ITEM.toItemId(),
                                        played = true,
                                        favorite = true,
                                        playbackPositionTicks = 12_345L,
                                        lastPlayedDate = lastPlayed,
                                    ),
                                    unplayedItemCount = 3,
                                    playCount = 2,
                                ),
                            ),
                    ),
                    received.single(),
                )
            } finally {
                collector.cancel()
            }
        } finally {
            keeper.cancel()
        }
    }

    @Test
    fun `an unreadable change is skipped and the next one still arrives`() = runBlocking {
        val keeper = launch(Dispatchers.IO) { session.keepAlive().collect {} }
        try {
            sockets.awaitConnects(1)
            val conn = sockets.made.single()
            val received = Collections.synchronizedList(mutableListOf<UserDataPush>())
            val collector =
                launch(Dispatchers.IO) { session.userDataChanges().collect { received += it } }
            try {
                delay(100)
                conn.receive(userDataChanged("not-a-uuid", MESSAGE_1))
                delay(50)
                assertEquals(0, conn.disconnects)

                conn.receive(userDataChanged(ITEM_HEX, MESSAGE_2))
                withTimeout(2_000) { while (received.isEmpty()) delay(10) }

                assertEquals(listOf(ITEM.toItemId()), received.single().items.map { it.itemId })
                assertEquals(0, conn.disconnects)
            } finally {
                collector.cancel()
            }
        } finally {
            keeper.cancel()
        }
    }

    @Test
    fun `ending the subscription leaves the kept socket connected`() = runBlocking {
        val keeper = launch(Dispatchers.IO) { session.keepAlive().collect {} }
        try {
            sockets.awaitConnects(1)
            val conn = sockets.made.single()
            val collector = launch(Dispatchers.IO) { session.userDataChanges().collect {} }
            delay(100)
            collector.cancel()
            // Long enough for a close or a reconnect to show.
            delay(SOCKET_LINGER_MS)

            assertEquals(0, conn.disconnects)
            assertEquals(1, sockets.connects.size)
        } finally {
            keeper.cancel()
        }
    }

    @Test
    fun `with only the user data subscription a new token reconnects the socket`() = runBlocking {
        val collector = launch(Dispatchers.IO) { session.userDataChanges().collect {} }
        try {
            sockets.awaitConnects(1)
            active.onSameServer {
                it.copy(accessToken = "token-b", userId = OTHER_USER.toUserId())
            }
            sockets.awaitConnects(2)

            assertEquals(1, sockets.made.size, "Another socket was made")
            assertEquals(listOf("token-a", "token-b"), sockets.tokens.toList())
            assertEquals(1, sockets.made.single().disconnects, "The old token stayed connected")
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `with both subscriptions a new token reconnects the socket once`() = runBlocking {
        val keeper = launch(Dispatchers.IO) { session.keepAlive().collect {} }
        val collector = launch(Dispatchers.IO) { session.userDataChanges().collect {} }
        try {
            sockets.awaitConnects(1)
            // Both watchers have seen the token of now.
            delay(100)
            active.onSameServer {
                it.copy(accessToken = "token-b", userId = OTHER_USER.toUserId())
            }
            sockets.awaitConnects(2)
            // Long enough for a second reconnect to show.
            delay(SOCKET_LINGER_MS)

            assertEquals(listOf("token-a", "token-b"), sockets.tokens.toList())
            assertEquals(1, sockets.made.single().disconnects)
        } finally {
            collector.cancel()
            keeper.cancel()
        }
    }

    private fun userDataChanged(itemId: String, messageId: String) =
        """{"MessageType":"UserDataChanged","MessageId":"$messageId","Data":{"UserId":"$USER_HEX",""" +
            """"UserDataList":[{"ItemId":"$itemId","Key":"key","PlayCount":2,"IsFavorite":true,""" +
            """"Played":true,"PlaybackPositionTicks":12345,"LastPlayedDate":"$LAST_PLAYED",""" +
            """"UnplayedItemCount":3}]}}"""

    private class FakeSockets : SocketConnectionFactory {
        val made: MutableList<Connection> = Collections.synchronizedList(mutableListOf())
        val connects: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val tokens: MutableList<String> = Collections.synchronizedList(mutableListOf())

        override fun create(
            clientOptions: HttpClientOptions,
            scope: CoroutineScope,
        ): SocketConnection = Connection().also { made += it }

        suspend fun awaitConnects(count: Int) =
            withTimeout(5_000) { while (connects.size < count) delay(10) }

        inner class Connection : SocketConnection {
            private val _state =
                MutableStateFlow<SocketConnectionState>(SocketConnectionState.Disconnected())
            override val state: StateFlow<SocketConnectionState> = _state

            @Volatile var disconnects = 0
            @Volatile private var open = false

            override suspend fun connect(
                url: String,
                clientName: String,
                clientVersion: String,
                deviceId: String,
                deviceName: String,
                accessToken: String,
                languages: List<String>,
            ): Boolean {
                if (open) disconnect()
                tokens += accessToken
                connects += url
                open = true
                _state.value = SocketConnectionState.Connecting
                return true
            }

            fun receive(raw: String) {
                _state.value = SocketConnectionState.Message(raw)
            }

            override suspend fun send(message: String): Boolean = true

            override suspend fun disconnect() {
                if (!open) return
                open = false
                disconnects++
                _state.value = SocketConnectionState.Disconnected()
            }
        }
    }

    private companion object {
        const val USER = "00000000-0000-0000-0000-000000000001"
        const val OTHER_USER = "00000000-0000-0000-0000-000000000002"
        const val USER_HEX = "00000000000000000000000000000001"
        const val ITEM = "0f8fad5b-d9cb-469f-a165-70867728950e"
        const val ITEM_HEX = "0f8fad5bd9cb469fa16570867728950e"
        const val MESSAGE_1 = "00000000000000000000000000000011"
        const val MESSAGE_2 = "00000000000000000000000000000012"
        const val LAST_PLAYED = "2026-12-20T10:15:30.0000000Z"
        const val SOCKET_LINGER_MS = 2_000L
    }
}
