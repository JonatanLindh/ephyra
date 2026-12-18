package dev.jdtech.jellyfin.film.presentation.home

import android.content.SharedPreferences
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.catalog.port.ItemLists
import dev.jdtech.jellyfin.application.catalog.port.ItemsResult
import dev.jdtech.jellyfin.application.catalog.service.StoredLibraries
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.server.port.StoredUsers
import dev.jdtech.jellyfin.di.AppPreferencesCurrentServerId
import dev.jdtech.jellyfin.di.AppPreferencesHomeSettings
import dev.jdtech.jellyfin.domain.catalog.model.CollectionType
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.Library
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.model.ServerInfo
import dev.jdtech.jellyfin.domain.server.model.User
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowConfig
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowType
import dev.jdtech.jellyfin.film.domain.homerows.HomeRows
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowsStore
import dev.jdtech.jellyfin.film.presentation.ServerAwayReload
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.testing.FakeRoles
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.fakeRole
import dev.jdtech.jellyfin.testing.kotlinName
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * CE (#1054): while the server is away Home shows the downloads, as the old Offline Mode did: the
 * rows the repository answers from the store ([ItemsResult.fromStore]). With nothing downloaded it
 * keeps the error page of #1055, which `HomeViewModelOfflineRowsTest` pins.
 *
 * The fake repository stands for `MediaRepositoryImpl`: a row comes from the store at once while
 * the server is known to be away ([knownAway]) and something is downloaded, from the store too when
 * the request gets no answer, and from the server otherwise. Items are named for where they come
 * from, so a test reads off the screen which rows it holds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelDownloadsAwayTest {
    private val serverId = SERVER_ID.toServerId()
    private val alice = User("0f8fad5b-d9cb-469f-a165-70867728950e".toUserId(), "Alice", serverId)
    private val bob = User("7c9e6679-7425-40de-944b-e07fc1f90ae7".toUserId(), "Bob", serverId)
    private var server = Server(id = serverId, name = "Demo", null, alice.id)
    private val currentUser = MutableStateFlow<User?>(alice)

    /** The user the client sends requests for, and whose user data the store reads. */
    private var sessionUser = alice

    /** Whether a request to the server gets an answer. */
    private var serverAnswers = true

    /** What the repository knows from the server reachability: it then does not ask the server. */
    private var knownAway = false
    private var hasDownloads = true

    /** An error the server (or a proxy before it) answers every request with. */
    private var answeredError: Exception? = null

    /** Rows whose request gets no answer while the others do. */
    private val unanswered = mutableSetOf<String>()

    /** Requests to the server that wait until the test opens them. */
    private val serverGates = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Set to hold what the store answers until the test opens it. */
    private var storeGate: CompletableDeferred<Unit>? = null

    /** The requests for the avatar and the server's name, and a gate to hold them at. */
    private val refreshes = mutableListOf<String>()
    private var refreshGate: CompletableDeferred<Unit>? = null

    /** Every read of a row, and those of them that went to the server. */
    private val reads = mutableListOf<String>()
    private val asked = mutableListOf<String>()

    private val serverLibrary =
        Library(
            id = "11111111-1111-1111-1111-111111111111".toItemId(),
            name = "Films",
            type = CollectionType.Movies,
            images = ItemImages(),
        )
    private val storedLibraries =
        listOf(
            Library(
                id = StoredLibraries.MOVIES,
                name = "Movies",
                type = CollectionType.Movies,
                images = ItemImages(),
            ),
            Library(
                id = StoredLibraries.SHOWS,
                name = "Shows",
                type = CollectionType.TvShows,
                images = ItemImages(),
            ),
        )

    private val items = mutableMapOf<String, Item>()

    /** The row [row] as the server has it. */
    private fun ofServer(row: String) = item("server $row")

    /** The row [row] of the downloads, with the user data of the user the client acts for. */
    private fun download(row: String) = item("download $row of ${sessionUser.name}")

    /** What the next start would show first: the server's rows of an earlier load. */
    private val remembered =
        HomeCache.Rows(
            suggestions =
                HomeItem.Suggestions(
                    "31e47044-9b79-4bb0-99d0-0e477ed65420".toItemId(),
                    listOf(item("remembered suggestions")),
                ),
            resume = null,
            nextUp = null,
            views = emptyList(),
            rowOrder = emptyList(),
        )
    private var cacheReads = 0
    private val cacheWrites = mutableListOf<HomeState>()
    private val cache =
        object : HomeCache(File(".")) {
            override suspend fun read(serverId: ServerId, userId: UserId): Rows? {
                cacheReads++
                return remembered
            }

            override suspend fun write(serverId: ServerId, userId: UserId, state: HomeState) {
                cacheWrites += state
            }

            override suspend fun clear() = Unit
        }

    /** The legacy switches turned off, and the layout the user stored, if any. */
    private val turnedOff = mutableSetOf<String>()
    private var layout: String? = null

    private val dispatcher = StandardTestDispatcher()
    private lateinit var viewModel: HomeViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel =
            HomeViewModel(
                lists = Lists(),
                catalog = fakeRole<ItemCatalog> { _, method, _ -> notExpected(method.kotlinName) },
                account = account,
                homeSettings = AppPreferencesHomeSettings(AppPreferences(sharedPreferences())),
                currentServer = AppPreferencesCurrentServerId(AppPreferences(sharedPreferences())),
                homeRowsStore = HomeRowsStore(AppPreferences(sharedPreferences()), database.role()),
                storedServers = database.role(),
                storedUsers = database.role(),
                homeCache = cache,
                loadDispatcher = dispatcher,
            )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val state: HomeState
        get() = viewModel.state.value

    /** The items on screen, by name. */
    private fun HomeState.shown(): Set<String> = buildSet {
        suggestionsSection?.items?.let(::addAll)
        resumeSection?.homeSection?.items?.let(::addAll)
        nextUpSection?.homeSection?.items?.let(::addAll)
        views.forEach { addAll(it.view.items) }
    }
        .mapTo(mutableSetOf()) { it.toString() }

    private fun downloadsOf(user: User) =
        setOf(
            "download suggestions of ${user.name}",
            "download resume of ${user.name}",
            "download next up of ${user.name}",
            "download latest ${StoredLibraries.MOVIES.asString()} of ${user.name}",
            "download latest ${StoredLibraries.SHOWS.asString()} of ${user.name}",
        )

    private val serverRows =
        setOf("server suggestions", "server resume", "server next up", "server latest")

    private fun serverGoesAway() {
        serverAnswers = false
        knownAway = true
        viewModel.onServerAwayChanged(true)
    }

    private fun serverComesBack() {
        serverAnswers = true
        knownAway = false
        viewModel.onServerAwayChanged(false)
    }

    @Test
    fun `with the server known to be away Home shows the downloads without asking it`() =
        runTest(dispatcher) {
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(alice), state.shown())
            assertEquals(storedLibraries.map { it.id }, state.views.map { it.id })
            assertNull(state.error)
            assertFalse(state.isLoading)
            assertEquals(emptyList(), asked)
            // One load: the server is known to be away, so nothing waits to try it once more.
            assertEquals(1, reads.count { it == "suggestions" })
        }

    @Test
    fun `the downloads do not wait for the avatar and the server's name`() =
        runTest(dispatcher) {
            // Against a server that drops packets, each of the two requests hangs until its
            // connect timeout. Here they hang until the test lets them go.
            val gate = CompletableDeferred<Unit>()
            refreshGate = gate
            serverGoesAway()
            viewModel.loadData()
            runCurrent()

            // The downloads are on screen, and neither was asked: they could not be answered.
            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(alice), state.shown())
            assertFalse(state.isLoading)
            assertEquals(emptyList(), refreshes)

            // The load that follows the server's return asks both.
            gate.complete(Unit)
            serverComesBack()
            advanceUntilIdle()
            assertEquals(serverRows, state.shown())
            assertEquals(listOf("getServerInfo", "refreshCurrentUserImage"), refreshes.sorted())
        }

    @Test
    fun `away with nothing downloaded keeps the error page`() =
        runTest(dispatcher) {
            hasDownloads = false
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            assertTrue(state.isEmpty)
            assertFalse(state.downloadsOnly)
            assertNotNull(state.error)
            assertFalse(state.isLoading)
        }

    @Test
    fun `the server going away replaces its rows with the downloads`() =
        runTest(dispatcher) {
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()
            assertEquals(serverRows, state.shown())
            assertFalse(state.downloadsOnly)

            serverGoesAway()
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(alice), state.shown())
            assertNull(state.error)
            assertFalse(state.isLoading)
        }

    @Test
    fun `the server coming back brings its rows back by itself`() =
        runTest(dispatcher) {
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()
            assertTrue(state.downloadsOnly)

            serverComesBack()
            advanceUntilIdle()

            assertFalse(state.downloadsOnly)
            assertEquals(serverRows, state.shown())
            assertEquals(listOf(serverLibrary.id), state.views.map { it.id })
            assertNull(state.error)
        }

    @Test
    fun `the first row of the server takes the downloads off screen`() =
        runTest(dispatcher) {
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            // The server is back; only its suggestions have arrived.
            val gate = CompletableDeferred<Unit>()
            listOf("resume", "next up", "libraries").forEach { serverGates[it] = gate }
            serverComesBack()
            runCurrent()

            assertEquals(setOf("server suggestions"), state.shown())
            assertFalse(state.downloadsOnly)

            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(serverRows, state.shown())
        }

    @Test
    fun `nothing of the downloads is remembered for the next start`() =
        runTest(dispatcher) {
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()
            assertEquals(1, cacheWrites.size)

            serverGoesAway()
            advanceUntilIdle()
            assertTrue(state.downloadsOnly)
            assertEquals(1, cacheWrites.size)

            serverComesBack()
            advanceUntilIdle()
            assertEquals(2, cacheWrites.size)
            assertTrue(cacheWrites.none { it.downloadsOnly })
            assertTrue(cacheWrites.all { it.shown() == serverRows })
        }

    @Test
    fun `the remembered rows of a cold start make way for the downloads`() =
        runTest(dispatcher) {
            // Airplane mode at the start: nothing knows the server is away yet, so the remembered
            // rows show first. No request gets an answer, and the store answers each.
            serverAnswers = false
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            runCurrent()

            assertEquals(1, cacheReads)
            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(alice), state.shown())
            assertEquals(emptyList(), cacheWrites)
        }

    @Test
    fun `a load the server answered part of does not mix in the downloads`() =
        runTest(dispatcher) {
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()
            val before = state

            // One request is lost; the server answers the others.
            unanswered += "resume"
            viewModel.loadData(silent = true)
            runCurrent()

            assertFalse(state.downloadsOnly)
            assertEquals(serverRows, state.shown())
            assertEquals(before.resumeSection, state.resumeSection)
            assertNull(state.error)

            // The row the store answered gets one more try, which the server answers.
            unanswered.clear()
            val readsBefore = reads.count { it == "resume" }
            advanceTimeBy(ServerAwayReload.STORE_RETRY_DELAY_MS + 1)
            runCurrent()
            assertEquals(readsBefore + 1, reads.count { it == "resume" })
            assertEquals(serverRows, state.shown())
        }

    @Test
    fun `a Latest row the server answered keeps Home on the server's rows`() =
        runTest(dispatcher) {
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()
            assertEquals(serverRows, state.shown())

            // A warm load: the Latest rows start from the libraries known from before, and the
            // server answers them. Every other request is lost, the library list among them, and
            // the store answers those.
            unanswered += listOf("suggestions", "resume", "next up", "libraries")
            viewModel.loadData(silent = true)
            runCurrent()

            assertFalse(state.downloadsOnly)
            assertEquals(serverRows, state.shown())
            assertEquals(listOf(serverLibrary.id), state.views.map { it.id })
            assertNull(state.error)

            // The rows the store answered get their one more try.
            unanswered.clear()
            val readsBefore = reads.count { it == "suggestions" }
            advanceTimeBy(ServerAwayReload.STORE_RETRY_DELAY_MS + 1)
            runCurrent()
            assertEquals(readsBefore + 1, reads.count { it == "suggestions" })
            advanceUntilIdle()
            assertEquals(readsBefore + 1, reads.count { it == "suggestions" })
            assertEquals(serverRows, state.shown())
        }

    @Test
    fun `downloads shown before the server is known to be away get one more try`() =
        runTest(dispatcher) {
            // Every request is lost once, but the probe reaches the server: nothing reports it
            // away.
            serverAnswers = false
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            runCurrent()
            assertTrue(state.downloadsOnly)

            serverAnswers = true
            advanceTimeBy(ServerAwayReload.STORE_RETRY_DELAY_MS + 1)
            runCurrent()

            assertFalse(state.downloadsOnly)
            assertEquals(serverRows, state.shown())
        }

    @Test
    fun `the one more try is not repeated while the server stays silent`() =
        runTest(dispatcher) {
            serverAnswers = false
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertEquals(2, reads.count { it == "suggestions" })
        }

    @Test
    fun `an answered error gives way to the downloads once the server is known to be away`() =
        runTest(dispatcher) {
            // A proxy answers for a server that is down: an error to show, not a reason to fall
            // back. Then the probe finds the server away.
            answeredError = ServerException.HttpStatus(502)
            viewModel.onServerAwayChanged(false)
            viewModel.loadData()
            advanceUntilIdle()
            assertTrue(state.isEmpty)
            assertNotNull(state.error)

            knownAway = true
            viewModel.onServerAwayChanged(true)
            // Quietly: the error page stays until the downloads are there.
            assertFalse(state.isLoading)
            assertNotNull(state.error)
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(alice), state.shown())
            assertNull(state.error)
        }

    @Test
    fun `a user switch never shows the other user's downloads`() =
        runTest(dispatcher) {
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()
            assertEquals(downloadsOf(alice), state.shown())

            val gate = CompletableDeferred<Unit>()
            storeGate = gate
            switchTo(bob)
            runCurrent()

            // Bob's Home, with no rows until his own arrive.
            assertEquals(bob, state.user)
            assertTrue(state.isEmpty)
            assertFalse(state.downloadsOnly)

            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(bob, state.user)
            assertTrue(state.downloadsOnly)
            assertEquals(downloadsOf(bob), state.shown())
        }

    @Test
    fun `downloads read for the previous user do not land after a switch`() =
        runTest(dispatcher) {
            // Alice's rows are read from the store but not yet on screen when Bob takes over.
            val gate = CompletableDeferred<Unit>()
            storeGate = gate
            serverGoesAway()
            viewModel.loadData()
            runCurrent()
            assertTrue(state.isEmpty)

            switchTo(bob)
            runCurrent()
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(bob, state.user)
            assertEquals(downloadsOf(bob), state.shown())
        }

    @Test
    fun `rows the user turned off stay off among the downloads`() =
        runTest(dispatcher) {
            turnedOff += listOf("home_continue_watching", "home_latest")
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertEquals(
                setOf("download suggestions of Alice", "download next up of Alice"),
                state.shown(),
            )
            assertFalse("resume" in reads)
            assertFalse("libraries" in reads)
        }

    @Test
    fun `the downloads follow the order the user gave the rows`() =
        runTest(dispatcher) {
            // Latest first, Continue Watching hidden: the stored libraries go where Latest is.
            layout =
                HomeRows.encode(
                    listOf(
                        HomeRowConfig(HomeRowType.LATEST, serverLibrary.id),
                        HomeRowConfig(HomeRowType.NEXT_UP),
                        HomeRowConfig(HomeRowType.SUGGESTIONS),
                        HomeRowConfig(HomeRowType.CONTINUE_WATCHING, visible = false),
                    ),
                )
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    state.views[0],
                    state.views[1],
                    state.nextUpSection,
                    state.suggestionsSection,
                ),
                state.orderedRows(),
            )
            assertEquals(storedLibraries.map { it.id }, state.views.map { it.id })
            assertNull(state.resumeSection)
        }

    @Test
    fun `with every Latest row hidden the downloads have none either`() =
        runTest(dispatcher) {
            layout =
                HomeRows.encode(
                    listOf(
                        HomeRowConfig(HomeRowType.SUGGESTIONS),
                        HomeRowConfig(HomeRowType.CONTINUE_WATCHING),
                        HomeRowConfig(HomeRowType.NEXT_UP),
                        HomeRowConfig(HomeRowType.LATEST, serverLibrary.id, visible = false),
                    ),
                )
            serverGoesAway()
            viewModel.loadData()
            advanceUntilIdle()

            assertTrue(state.downloadsOnly)
            assertTrue(state.views.isEmpty())
            assertNotNull(state.suggestionsSection)
            assertNotNull(state.resumeSection)
            assertNotNull(state.nextUpSection)
        }

    /** What every way of changing the user does: Room first, then the client (#810). */
    private fun switchTo(user: User) {
        server = server.copy(currentUserId = user.id)
        currentUser.value = user
        sessionUser = user
    }

    private fun notExpected(name: String): Nothing =
        throw NotImplementedError("$name is not expected in this test")

    private inner class Lists :
        ItemLists by fakeRole<ItemLists>({ _, method, _ -> notExpected(method.kotlinName) }) {
        /**
         * One row, as `serverOrStoredItems` answers it. [stored] is read for the user of the call,
         * as the repository reads it.
         */
        private suspend fun <T> row(
            name: String,
            online: List<T>,
            stored: List<T>,
        ): ItemsResult<T> {
            reads += name
            if (hasDownloads && knownAway) return fromStore(stored)
            asked += name
            serverGates[name]?.await()
            answeredError?.let { throw it }
            if (serverAnswers && name !in unanswered) return ItemsResult(online)
            if (hasDownloads) return fromStore(stored)
            throw IOException("no answer: $name")
        }

        private suspend fun <T> fromStore(stored: List<T>): ItemsResult<T> {
            storeGate?.await()
            return ItemsResult(stored, fromStore = true)
        }

        override suspend fun getSuggestions() =
            row("suggestions", listOf(ofServer("suggestions")), listOf(download("suggestions")))

        override suspend fun getResumeItems() =
            row("resume", listOf(ofServer("resume")), listOf(download("resume")))

        // The rows only carry the episodes along; an Item stands in for one.
        @Suppress("UNCHECKED_CAST")
        override suspend fun getNextUpItems() =
            row("next up", listOf(ofServer("next up")), listOf(download("next up")))
                as ItemsResult<Episode>

        override suspend fun getHomeLibraries() =
            row("libraries", listOf(serverLibrary), storedLibraries)

        override suspend fun getLatestMedia(
            parentId: ItemId,
            includeItemTypes: List<ItemKind>?,
        ): List<Item> {
            if (StoredLibraries.isStored(parentId)) {
                return listOf(download("latest ${parentId.asString()}"))
            }
            asked += "latest"
            if (!serverAnswers) throw IOException("no answer: latest")
            return listOf(ofServer("latest"))
        }
    }

    private val account: CurrentAccount =
        object :
            CurrentAccount by fakeRole<CurrentAccount>({ _, method, _ ->
                when (method.kotlinName) {
                    "getUserId" -> sessionUser.id
                    else -> notExpected(method.kotlinName)
                }
            }) {
            override suspend fun refreshCurrentUserImage() {
                refreshes += "refreshCurrentUserImage"
                refreshGate?.await()
            }

            override suspend fun getServerInfo(): ServerInfo {
                refreshes += "getServerInfo"
                refreshGate?.await()
                throw IOException("the name is not needed here")
            }
        }

    private val database: FakeRoles =
        FakeRoles(StoredServers::class, StoredUsers::class) { _, method, _ ->
            when (method.kotlinName) {
                "server" -> server.copy()
                "currentUser" -> if (server.currentUserId == bob.id) bob else alice
                "observeCurrentUser" -> currentUser
                else -> notExpected(method.kotlinName)
            }
        }

    private fun sharedPreferences(): SharedPreferences =
        fakeProxy(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.kotlinName) {
                "getString" -> {
                    val key = args!![0] as String
                    when {
                        key == "pref_current_server" -> SERVER_ID
                        key.startsWith("pref_ce_home_rows_") -> layout
                        else -> args[1]
                    }
                }
                "getBoolean" -> if (args!![0] in turnedOff) false else args[1]
                "getInt",
                "getLong" -> args!![1]
                "registerOnSharedPreferenceChangeListener",
                "unregisterOnSharedPreferenceChangeListener" -> Unit
                else ->
                    throw UnsupportedOperationException("SharedPreferences.${method.kotlinName}")
            }
        }
            as SharedPreferences

    /** One item per name, so a row read twice holds the same item. */
    private fun item(name: String): Item =
        items.getOrPut(name) {
            fakeProxy(Item::class.java.classLoader, arrayOf(Item::class.java)) { proxy, method, args
                ->
                when (method.kotlinName) {
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> name
                    else -> throw NotImplementedError("Item.${method.kotlinName}")
                }
            }
                as Item
        }

    private companion object {
        const val SERVER_ID = "0123456789abcdef0123456789abcdef"
    }
}
