package dev.jdtech.jellyfin.film.domain.homerows

import android.content.SharedPreferences
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowType.CONTINUE_WATCHING
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowType.LATEST
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowType.NEXT_UP
import dev.jdtech.jellyfin.film.domain.homerows.HomeRowType.SUGGESTIONS
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.testing.fakeRole
import dev.jdtech.jellyfin.testing.kotlinName
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class HomeRowsTest {
    private val movies = UUID.randomUUID().toString().toItemId()
    private val shows = UUID.randomUUID().toString().toItemId()
    private val legacy = LegacyHomeSwitches()

    private fun keys(rows: List<HomeRowConfig>) = rows.map { it.key }

    private fun visibleKeys(rows: List<HomeRowConfig>) = keys(rows.filter { it.visible })

    @Test
    fun `without a stored layout Home keeps its old order`() {
        val rows = HomeRows.resolve(null, listOf(movies, shows), legacy)

        assertEquals(
            listOf(
                "suggestions",
                "continue_watching",
                "next_up",
                "latest:$movies",
                "latest:$shows",
            ),
            keys(rows),
        )
        assertEquals(keys(rows), visibleKeys(rows))
    }

    @Test
    fun `the old switches carry over`() {
        val old =
            LegacyHomeSwitches(
                suggestions = false,
                continueWatching = true,
                nextUp = false,
                latest = false,
            )

        val rows = HomeRows.resolve(null, listOf(movies), old)

        assertEquals(listOf("continue_watching"), visibleKeys(rows))
        assertEquals(false, HomeRows.needsLibraries(null, old))
        assertEquals(true, HomeRows.needsLibraries(null, legacy))
    }

    @Test
    fun `a stored layout wins over the old switches`() {
        val stored = HomeRows.defaults(legacy, listOf(movies))
        val old = LegacyHomeSwitches(false, false, false, false)

        val rows = HomeRows.resolve(stored, listOf(movies), old)

        assertEquals(visibleKeys(stored), visibleKeys(rows))
        assertEquals(true, HomeRows.needsLibraries(stored, old))
    }

    @Test
    fun `moving and hiding change only that row`() {
        var rows = HomeRows.defaults(legacy, listOf(movies))

        rows = HomeRows.move(rows, "next_up", -1)
        rows = HomeRows.setVisible(rows, "next_up", false)
        rows = HomeRows.setVisible(rows, "suggestions", false)
        rows = HomeRows.move(rows, "latest:$movies", -10)

        assertEquals(
            listOf("latest:$movies", "suggestions", "next_up", "continue_watching"),
            keys(rows),
        )
        assertEquals(listOf("latest:$movies", "continue_watching"), visibleKeys(rows))
        // The first row can't move up, the last can't move down.
        assertEquals(rows, HomeRows.move(rows, "latest:$movies", -1))
        assertEquals(rows, HomeRows.move(rows, "continue_watching", 1))
    }

    @Test
    fun `a new library is added at the end, visible, and a removed one is left out`() {
        val stored =
            listOf(
                HomeRowConfig(LATEST, movies, visible = false),
                HomeRowConfig(NEXT_UP),
                HomeRowConfig(SUGGESTIONS, visible = false),
                HomeRowConfig(CONTINUE_WATCHING),
            )
        val anime = UUID.randomUUID().toString().toItemId()

        val rows = HomeRows.resolve(stored, listOf(shows, anime), legacy)

        assertEquals(
            listOf("next_up", "suggestions", "continue_watching", "latest:$shows", "latest:$anime"),
            keys(rows),
        )
        assertEquals(true, rows.last().visible)
        assertEquals(false, rows.first { it.type == SUGGESTIONS }.visible)
    }

    @Test
    fun `with the libraries unknown the stored Latest rows stay`() {
        val stored = listOf(HomeRowConfig(LATEST, movies, visible = false), HomeRowConfig(NEXT_UP))

        val rows = HomeRows.resolve(stored, null, legacy)

        assertEquals("latest:$movies", rows.first().key)
        assertEquals(false, rows.first().visible)
        // Row types missing from what's stored are added.
        assertEquals(
            setOf("latest:$movies", "next_up", "suggestions", "continue_watching"),
            keys(rows).toSet(),
        )
    }

    @Test
    fun `encoding round-trips and skips what it can't read`() {
        val rows =
            HomeRows.setVisible(HomeRows.defaults(legacy, listOf(movies, shows)), "next_up", false)

        assertEquals(rows, HomeRows.decode(HomeRows.encode(rows)))
        assertNull(HomeRows.decode(null))
        assertEquals(
            listOf(HomeRowConfig(NEXT_UP, visible = false)),
            HomeRows.decode(
                "next_up,,0;favorites,,1;genres,,1;latest,,1;latest,not-a-uuid,1;broken",
            ),
        )
    }

    @Test
    fun `each user on each server has their own layout`() = runBlocking {
        val prefs = AppPreferences(MemorySharedPreferences())
        val alice = UUID.randomUUID().toString().toUserId()
        val bob = UUID.randomUUID().toString().toUserId()
        val servers =
            mutableMapOf(
                "server1" to Server("server1".toServerId(), "One", null, alice),
                "server2" to Server("server2".toServerId(), "Two", null, alice),
            )
        val store = HomeRowsStore(prefs, dao(servers))

        prefs.setValue(prefs.currentServer, "server1")
        val aliceOnOne = store.currentProfile()!!
        val layout = HomeRows.move(HomeRows.defaults(legacy, listOf(movies)), "next_up", -2)
        store.write(aliceOnOne, layout)

        assertEquals(layout, store.read(store.currentProfile()))

        // Bob on the same server, and Alice on another server, start from the defaults.
        servers["server1"] = Server("server1".toServerId(), "One", null, bob)
        assertNull(store.read(store.currentProfile()))
        prefs.setValue(prefs.currentServer, "server2")
        assertNull(store.read(store.currentProfile()))

        // Back to Alice on server 1.
        servers["server1"] = Server("server1".toServerId(), "One", null, alice)
        prefs.setValue(prefs.currentServer, "server1")
        assertEquals(layout, store.read(store.currentProfile()))
    }

    @Test
    fun `no server or user means no profile`() = runBlocking {
        val prefs = AppPreferences(MemorySharedPreferences())
        val store =
            HomeRowsStore(
                prefs,
                dao(mutableMapOf("s" to Server("s".toServerId(), "S", null, null))),
            )

        assertNull(store.currentProfile())
        prefs.setValue(prefs.currentServer, "s")
        assertNull(store.currentProfile())
        assertNull(store.read(null))
    }

    @Test
    fun `the old switches are read from the preferences`() {
        val prefs = AppPreferences(MemorySharedPreferences())
        prefs.setValue(prefs.homeSuggestions, false)
        prefs.setValue(prefs.homeLatest, false)

        val old = HomeRowsStore(prefs, dao(mutableMapOf())).legacy()

        assertEquals(LegacyHomeSwitches(false, true, true, false), old)
    }

    private fun dao(servers: Map<String, Server>): StoredServers = fakeRole { _, method, args ->
        when (method.kotlinName) {
            "server" -> servers[args!![0]]
            else ->
                throw NotImplementedError(
                    "${method.declaringClass.simpleName}.${method.kotlinName}",
                )
        }
    }
}

/** Just enough SharedPreferences for AppPreferences. */
internal class MemorySharedPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): Map<String, *> = values

    override fun getString(key: String, defValue: String?) =
        if (key in values) values[key] as String? else defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?) =
        if (key in values) values[key] as Set<String>? else defValues

    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue

    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue

    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue

    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue

    override fun contains(key: String) = key in values

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { values[key] = value }

        override fun putStringSet(key: String, values: Set<String>?) = apply {
            this@MemorySharedPreferences.values[key] = values
        }

        override fun putInt(key: String, value: Int) = apply { values[key] = value }

        override fun putLong(key: String, value: Long) = apply { values[key] = value }

        override fun putFloat(key: String, value: Float) = apply { values[key] = value }

        override fun putBoolean(key: String, value: Boolean) = apply { values[key] = value }

        override fun remove(key: String) = apply { values.remove(key) }

        override fun clear() = apply { values.clear() }

        override fun commit() = true

        override fun apply() = Unit
    }

    @Test
    fun `the Latest rows of the downloads follow the old switch while nothing is stored`() {
        // CE (#1054)
        assertTrue(HomeRows.showsStoredLatest(null, LegacyHomeSwitches()))
        assertFalse(HomeRows.showsStoredLatest(null, LegacyHomeSwitches(latest = false)))
    }

    @Test
    fun `the Latest rows of the downloads are hidden when every Latest row is`() {
        val library = "11111111-1111-1111-1111-111111111111".toItemId()
        val other = "22222222-2222-2222-2222-222222222222".toItemId()
        val rest =
            listOf(HomeRowConfig(HomeRowType.SUGGESTIONS), HomeRowConfig(HomeRowType.NEXT_UP))
        fun latest(id: ItemId, visible: Boolean) = HomeRowConfig(HomeRowType.LATEST, id, visible)
        // The stored switch no longer counts once a layout is stored.
        val legacy = LegacyHomeSwitches(latest = false)

        assertTrue(
            HomeRows.showsStoredLatest(rest + latest(library, false) + latest(other, true), legacy),
        )
        assertFalse(
            HomeRows.showsStoredLatest(
                rest + latest(library, false) + latest(other, false),
                legacy,
            ),
        )
        // A layout stored before any library was known hid none.
        assertTrue(HomeRows.showsStoredLatest(rest, legacy))
    }
}
