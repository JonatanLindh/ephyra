package dev.jdtech.jellyfin.core.session

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.database.RoomPendingUserDataStore
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toServerAddressId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.server.model.AccountKey
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.domain.userdata.port.ServerUserData
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import dev.jdtech.jellyfin.models.MovieEntity
import dev.jdtech.jellyfin.models.ServerAddressEntity
import dev.jdtech.jellyfin.models.ServerEntity
import dev.jdtech.jellyfin.models.UserDataEntity
import dev.jdtech.jellyfin.models.UserEntity
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#660): what [UserDataPushListener] does with a push: only the current user's reach the pages,
 * nothing that fails stops the next push or touches the socket that keeps the session, publishing
 * never waits, and the rows of downloads take the server's values by the sync's own rule (#635).
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class UserDataPushListenerTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val room =
        Room.inMemoryDatabaseBuilder(context, ServerDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val database: ServerDatabaseDao = room.getServerDatabaseDao()
    private val session = FakeServerSession(ADDRESS, TOKEN, USER_ID)
    private val dataChanges = DataChangeEvents()
    private val playbackEvents = PlaybackEvents(dataChanges)
    private val listener =
        UserDataPushListener(
            session,
            { ServerCapabilities.ALL },
            session.active,
            dataChanges,
            playbackEvents,
            RoomPendingUserDataStore(database),
        )

    init {
        session.active.switchTo(
            ActiveServer(
                serverId = SERVER_ID,
                baseUrl = ADDRESS,
                accessToken = TOKEN,
                userId = USER_ID,
            ),
        )
    }

    @AfterEach
    fun close() {
        listener.close()
        room.close()
    }

    @Test
    fun `a push for the current user reaches the pages`() = runBlocking {
        val received = launchFirstPush()

        listener.onPush(push(USER_ID, MOVIE_A, position = 42L))

        val items = withTimeout(2_000) { received.await() }
        assertEquals(setOf(MOVIE_A), items.keys)
        assertEquals(42L, items.getValue(MOVIE_A).data.playbackPositionTicks)
    }

    @Test
    fun `a push for the user before a switch is dropped`() = runBlocking {
        val received = Collections.synchronizedList(mutableListOf<Map<ItemId, PushedUserData>>())
        val collector =
            launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                dataChanges.userDataPushed.collect { received += it }
            }
        try {
            session.use(ADDRESS, "token-b", OTHER_USER)

            listener.onPush(push(USER_ID, MOVIE_A))
            listener.onPush(push(OTHER_USER, MOVIE_B))

            withTimeout(2_000) { while (received.isEmpty()) delay(10) }
            delay(50)
            assertEquals(listOf(setOf(MOVIE_B)), received.map { it.keys })
        } finally {
            collector.cancel()
        }
    }

    // #1306: no trip to the background between the failure and the next push.
    @Test
    fun `a subscription that fails is taken again in the same round`() = runBlocking {
        listener.retryDelayMillis = { 10L }
        val calls = AtomicInteger()
        session.userDataFlow = {
            if (calls.getAndIncrement() == 0) flow { throw IllegalStateException("socket gone") }
            else session.userDataPushes
        }
        val received = launchFirstPush()
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        try {
            withTimeout(2_000) { session.userDataPushes.subscriptionCount.first { it > 0 } }
            session.userDataPushes.emit(push(USER_ID, MOVIE_A))

            assertEquals(setOf(MOVIE_A), withTimeout(2_000) { received.await() }.keys)
            assertEquals(2, calls.get())
            assertEquals(0, session.keepAliveCalls.get())
        } finally {
            round.cancel()
        }
    }

    @Test
    fun `a subscription that ends without failing is taken again too`() = runBlocking {
        listener.retryDelayMillis = { 10L }
        val calls = AtomicInteger()
        session.userDataFlow = {
            calls.incrementAndGet()
            flow {}
        }
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        try {
            withTimeout(2_000) { while (calls.get() < 3) delay(5) }
        } finally {
            round.cancel()
        }
    }

    @Test
    fun `leaving the foreground stops the retries`() = runBlocking {
        listener.retryDelayMillis = { 10L }
        val calls = AtomicInteger()
        session.userDataFlow = {
            calls.incrementAndGet()
            flow { throw IllegalStateException("socket gone") }
        }
        // The round is what repeatOnLifecycle cancels when the app goes to the background.
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        withTimeout(2_000) { while (calls.get() < 2) delay(5) }
        round.cancelAndJoin()

        val after = calls.get()
        delay(100)
        assertEquals(after, calls.get())
        assertEquals(0, session.keepAliveCalls.get())
    }

    @Test
    fun `every subscription is followed by a wait, counted from the last push`() = runBlocking {
        // Two that fail, one that delivers a push and ends, one that fails again.
        val waits = Collections.synchronizedList(mutableListOf<Int>())
        listener.retryDelayMillis = { emptyRounds ->
            waits += emptyRounds
            10L
        }
        val calls = AtomicInteger()
        session.userDataFlow = {
            if (calls.getAndIncrement() == 2) flow { emit(push(USER_ID, MOVIE_A)) }
            else flow { throw IllegalStateException("socket gone") }
        }
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        try {
            withTimeout(2_000) { while (waits.size < 4) delay(5) }
            assertEquals(listOf(0, 1, 0, 1), waits.take(4))
            // One wait per subscription: none is taken without the wait before it.
            assertTrue(calls.get() <= waits.size + 1, "${calls.get()} subscriptions, $waits")
        } finally {
            round.cancel()
        }
    }

    @Test
    fun `the wait is 5 s and doubles to a minute`() {
        val wait = listener.retryDelayMillis
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L), (0..5).map(wait))
        assertEquals(60_000L, wait(1_000))
    }

    // A switch to a server without the socket and back, with the app in the foreground all along.
    @Test
    fun `a server without the session socket is not subscribed to, until it has one`() =
        runBlocking {
            val socket = AtomicBoolean(false)
            val switching =
                UserDataPushListener(
                    session,
                    { ServerCapabilities.ALL.copy(sessionSocket = socket.get()) },
                    session.active,
                    dataChanges,
                    playbackEvents,
                    RoomPendingUserDataStore(database),
                )
            val waits = AtomicInteger()
            switching.retryDelayMillis = {
                waits.incrementAndGet()
                10L
            }
            val received = launchFirstPush()
            val round = launch(Dispatchers.Default) { switching.collectPushes() }
            try {
                withTimeout(2_000) { while (waits.get() < 3) delay(5) }
                assertEquals(0, session.userDataSubscriptions.get())

                socket.set(true)
                withTimeout(2_000) { session.userDataPushes.subscriptionCount.first { it > 0 } }
                session.userDataPushes.emit(push(USER_ID, MOVIE_A))
                assertEquals(setOf(MOVIE_A), withTimeout(2_000) { received.await() }.keys)
            } finally {
                round.cancel()
                switching.close()
            }
        }

    @Test
    fun `a push whose handling fails does not stop the next one`() = runBlocking {
        val received = Collections.synchronizedList(mutableListOf<Map<ItemId, PushedUserData>>())
        val collector =
            launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                dataChanges.userDataPushed.collect { received += it }
            }
        // The first push throws while it is read.
        val broken =
            object : List<PushedUserData> by emptyList() {
                override fun iterator(): Iterator<PushedUserData> = error("unreadable")
            }
        session.userDataFlow = {
            flow {
                emit(UserDataPush(USER_ID, broken))
                emit(push(USER_ID, MOVIE_A))
            }
        }
        // The flow ends after its two pushes; the round then waits before it subscribes again.
        listener.retryDelayMillis = { 60_000L }
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        try {
            withTimeout(2_000) { while (received.isEmpty()) delay(10) }
            assertEquals(listOf(setOf(MOVIE_A)), received.map { it.keys })
            assertEquals(0, session.keepAliveCalls.get())
        } finally {
            round.cancel()
            collector.cancel()
        }
    }

    @Test
    fun `publishing never waits for a page that does not keep up`() = runBlocking {
        val stuck =
            launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                dataChanges.userDataPushed.collect { awaitCancellation() }
            }
        try {
            withTimeout(2_000) {
                repeat(100) { i -> listener.onPush(push(USER_ID, MOVIE_A, position = i.toLong())) }
            }
        } finally {
            stuck.cancel()
        }
    }

    @Test
    fun `a downloaded item that has reached the server takes the pushed values`() = runBlocking {
        storeServer()
        storeMovie(MOVIE_A)
        storeRow(MOVIE_A, toBeSynced = false)

        val changed =
            listener.refreshDownloads(
                UserDataPushListener.DownloadRefresh(
                    ACCOUNT,
                    mapOf(MOVIE_A to pushed(MOVIE_A, position = SERVER_POSITION, played = true)),
                ),
            )

        assertEquals(1, changed)
        val row = assertNotNull(database.getUserData(MOVIE_A, USER_ID))
        assertEquals(SERVER_POSITION, row.playbackPositionTicks)
        assertTrue(row.played)
    }

    @Test
    fun `a pending row and the item in the player are left as they are`() = runBlocking {
        storeServer()
        storeMovie(MOVIE_A)
        storeMovie(MOVIE_B)
        storeRow(MOVIE_A, toBeSynced = true)
        storeRow(MOVIE_B, toBeSynced = false)
        playbackEvents.onPlaying(MOVIE_B)

        val changed =
            listener.refreshDownloads(
                UserDataPushListener.DownloadRefresh(
                    ACCOUNT,
                    mapOf(
                        MOVIE_A to pushed(MOVIE_A, position = SERVER_POSITION),
                        MOVIE_B to pushed(MOVIE_B, position = SERVER_POSITION),
                    ),
                ),
            )

        assertEquals(0, changed)
        val pending = assertNotNull(database.getUserData(MOVIE_A, USER_ID))
        assertEquals(LOCAL_POSITION, pending.playbackPositionTicks)
        assertTrue(pending.toBeSynced)
        val playing = assertNotNull(database.getUserData(MOVIE_B, USER_ID))
        assertEquals(LOCAL_POSITION, playing.playbackPositionTicks)
    }

    @Test
    fun `a push reaches the row of a download through the writer`() = runBlocking {
        storeServer()
        storeMovie(MOVIE_A)
        storeRow(MOVIE_A, toBeSynced = false)
        listener.writeDownloads()

        listener.onPush(push(USER_ID, MOVIE_A, position = SERVER_POSITION))

        withTimeout(2_000) {
            while (
                database.getUserData(MOVIE_A, USER_ID)?.playbackPositionTicks != SERVER_POSITION
            ) {
                delay(10)
            }
        }
        assertFalse(assertNotNull(database.getUserData(MOVIE_A, USER_ID)).toBeSynced)
    }

    @Test
    fun `the listener never asks for the session socket`() = runBlocking {
        val round = launch(Dispatchers.Default) { listener.collectPushes() }
        try {
            withTimeout(2_000) { session.userDataPushes.subscriptionCount.first { it > 0 } }
            assertEquals(0, session.keepAliveCalls.get())
        } finally {
            round.cancel()
        }
        assertEquals(0, session.keepAliveCalls.get())
    }

    /** The first map the pages get, from a collector that is listening before this returns. */
    private fun CoroutineScope.launchFirstPush() =
        CompletableDeferred<Map<ItemId, PushedUserData>>().also { result ->
            launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                result.complete(dataChanges.userDataPushed.first())
            }
        }

    private fun push(userId: UserId, itemId: ItemId, position: Long = 0L) =
        UserDataPush(userId, listOf(pushed(itemId, position)))

    private fun pushed(itemId: ItemId, position: Long, played: Boolean = false) =
        PushedUserData(
            ServerUserData(
                itemId = itemId,
                played = played,
                favorite = false,
                playbackPositionTicks = position,
                lastPlayedDate = null,
            ),
        )

    private suspend fun storeServer() {
        database.insertServer(
            ServerEntity(
                id = SERVER_ID,
                name = "Server",
                currentServerAddressId = ADDRESS_ID,
                currentUserId = USER_ID,
                type = "jellyfin",
            ),
        )
        database.insertServerAddress(ServerAddressEntity(ADDRESS_ID, SERVER_ID, ADDRESS))
        database.insertUser(
            UserEntity(id = USER_ID, name = "User", serverId = SERVER_ID, accessToken = TOKEN),
        )
    }

    private suspend fun storeMovie(id: ItemId) {
        database.insertMovie(
            MovieEntity(
                id = id,
                serverId = SERVER_ID,
                name = "Movie",
                originalTitle = null,
                overview = "",
                runtimeTicks = 6_000_000_000L,
                premiereDate = null,
                communityRating = null,
                officialRating = null,
                status = "",
                productionYear = null,
                endDate = null,
                chapters = null,
            ),
        )
    }

    private suspend fun storeRow(id: ItemId, toBeSynced: Boolean) {
        database.insertUserData(
            UserDataEntity(
                userId = USER_ID,
                itemId = id,
                played = false,
                favorite = false,
                playbackPositionTicks = LOCAL_POSITION,
                toBeSynced = toBeSynced,
            ),
        )
    }

    private companion object {
        const val ADDRESS = "http://jellyfin.test:8096"
        const val TOKEN = "token"
        val SERVER_ID: ServerId = "server".toServerId()
        val ADDRESS_ID = "00000000-0000-0000-0000-0000000000ad".toServerAddressId()
        val USER_ID: UserId = "00000000-0000-0000-0000-000000000001".toUserId()
        val OTHER_USER: UserId = "00000000-0000-0000-0000-000000000002".toUserId()
        val ACCOUNT = AccountKey(SERVER_ID, USER_ID)
        val MOVIE_A: ItemId = "00000000-0000-0000-0000-000000000040".toItemId()
        val MOVIE_B: ItemId = "00000000-0000-0000-0000-000000000041".toItemId()
        const val LOCAL_POSITION = 1_800_000_000L
        const val SERVER_POSITION = 3_600_000_000L
    }
}
