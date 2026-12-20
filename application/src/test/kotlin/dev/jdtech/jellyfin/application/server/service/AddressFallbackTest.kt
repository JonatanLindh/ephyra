package dev.jdtech.jellyfin.application.server.service

import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.ServerAddress
import dev.jdtech.jellyfin.domain.server.model.ServerWithAddresses
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** CE (#1167): the move to another address of the server in use, and back. */
class AddressFallbackTest {
    private val serverId = ServerId("s1")
    private val home = address("home", "http://192.168.1.10:8096", 0)
    private val remote = address("remote", "https://jf.example.org", 1)
    private val third = address("third", "https://third.example.org", 2)

    private var autoSwitch = true
    private var addresses = listOf(home, remote, third)
    private val holder =
        ActiveServerHolder(
            ActiveServer(type = "jellyfin", serverId = serverId, baseUrl = home.address),
        )
    private val selected = mutableListOf<ServerAddressId>()
    private val answering = mutableSetOf<String>()
    private val hanging = mutableSetOf<String>()

    private val fallback =
        AddressFallback(
            active = holder,
            serverWithAddresses = ::saved,
            selection = { id, from ->
                if (holder.value != from) {
                    false
                } else {
                    selected += id
                    val moved = addresses.first { it.id == id }
                    holder.onSameServer { it.copy(baseUrl = moved.address) }
                    true
                }
            },
            answersAs = { address, server ->
                assertEquals(serverId, server.id)
                if (address in hanging) awaitCancellation()
                address in answering
            },
            checkTimeoutMs = 3_000,
        )

    @Test
    fun `the address in use answering moves nothing`() = runTest {
        assertEquals(true, fallback.probe { true })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `when the address in use fails, the first other one in order that answers is used`() =
        runTest {
            answering += remote.address
            answering += third.address
            assertEquals(true, fallback.probe { false })
            assertEquals(listOf(remote.id), selected)
            assertEquals(remote.address, holder.value.baseUrl)
        }

    @Test
    fun `an earlier address that hangs is waited for, then a later one that answers is used`() =
        runTest {
            holder.onSameServer { it.copy(baseUrl = third.address) }
            hanging += home.address
            answering += remote.address
            assertEquals(true, fallback.probe { false })
            assertEquals(listOf(remote.id), selected)
        }

    @Test
    fun `a hanging probe of the address in use counts as no answer`() = runTest {
        answering += remote.address
        assertEquals(true, fallback.probe { awaitCancellation() })
        assertEquals(listOf(remote.id), selected)
    }

    @Test
    fun `no address answering leaves the address in use and says unreachable`() = runTest {
        assertEquals(false, fallback.probe { false })
        assertTrue(selected.isEmpty())
        assertEquals(home.address, holder.value.baseUrl)
    }

    @Test
    fun `with the switch off nothing moves`() = runTest {
        autoSwitch = false
        answering += remote.address
        assertEquals(false, fallback.probe { false })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `a server with one address behaves as before`() = runTest {
        addresses = listOf(home)
        assertEquals(false, fallback.probe { false })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `no server set is passed on as it is`() = runTest {
        holder.switchTo(ActiveServer.NONE)
        assertNull(fallback.probe { null })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `after a network change an earlier address that answers wins, even with the later one fine`() =
        runTest {
            holder.onSameServer { it.copy(baseUrl = remote.address) }
            answering += home.address
            fallback.onNetworkChanged()
            assertEquals(true, fallback.probe { true })
            assertEquals(listOf(home.id), selected)
        }

    @Test
    fun `without a network change an answering earlier address is not taken back`() = runTest {
        holder.onSameServer { it.copy(baseUrl = remote.address) }
        answering += home.address
        assertEquals(true, fallback.probe { true })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `a network change looks back once, and only at earlier addresses`() = runTest {
        holder.onSameServer { it.copy(baseUrl = remote.address) }
        answering += third.address
        fallback.onNetworkChanged()
        assertEquals(true, fallback.probe { true })
        assertTrue(selected.isEmpty(), "a later address is no move back")

        answering += home.address
        assertEquals(true, fallback.probe { true })
        assertTrue(selected.isEmpty(), "the network change was used up")
    }

    @Test
    fun `another server put on while the addresses are asked is left alone`() = runTest {
        answering += remote.address
        val other = ActiveServer(type = "jellyfin", serverId = ServerId("s2"), baseUrl = "http://x")
        val switching =
            AddressFallback(
                active = holder,
                serverWithAddresses = ::saved,
                // As setup's: only while the server in use is still the one the move started from.
                selection = { id, from -> (holder.value == from).also { if (it) selected += id } },
                answersAs = { address, _ ->
                    holder.switchTo(other)
                    address in answering
                },
                checkTimeoutMs = 3_000,
            )
        assertEquals(false, switching.probe { false })
        assertTrue(selected.isEmpty())
        assertEquals(other, holder.value)
    }

    @Test
    fun `a trailing slash does not make another address`() {
        assertTrue(AddressFallback.sameAddress("http://a:8096/", "http://a:8096"))
        assertFalse(AddressFallback.sameAddress("http://a:8096", "http://b:8096"))
        assertFalse(AddressFallback.sameAddress(null, "http://a:8096"))
    }

    private fun address(id: String, url: String, position: Int) =
        ServerAddress(ServerAddressId(id), serverId, url, position)

    @Test
    fun `a network change whose first probe reaches nothing looks back again on the next one`() =
        runTest {
            holder.onSameServer { it.copy(baseUrl = remote.address) }
            fallback.onNetworkChanged()
            // The new network carries nothing yet.
            assertEquals(false, fallback.probe { false })
            assertTrue(selected.isEmpty())

            answering += home.address
            assertEquals(true, fallback.probe { true })
            assertEquals(listOf(home.id), selected)
        }

    @Test
    fun `a probe cut off during the look back looks back again on the next one`() = runTest {
        holder.onSameServer { it.copy(baseUrl = remote.address) }
        hanging += home.address
        fallback.onNetworkChanged()
        val probing = async { fallback.probe { true } }
        testScheduler.advanceTimeBy(1_000)
        probing.cancel()
        probing.join()
        assertTrue(selected.isEmpty())

        hanging.clear()
        answering += home.address
        assertEquals(true, fallback.probe { true })
        assertEquals(listOf(home.id), selected)
    }

    @Test
    fun `a server taken away while the address in use is probed is passed on as no server`() =
        runTest {
            answering += remote.address
            assertNull(fallback.probe { null })
            assertTrue(selected.isEmpty())
        }

    @Test
    fun `a network change whose address in use answers looks back only once`() = runTest {
        holder.onSameServer { it.copy(baseUrl = remote.address) }
        fallback.onNetworkChanged()
        assertEquals(true, fallback.probe { true })

        answering += home.address
        assertEquals(true, fallback.probe { true })
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `an address picked by hand while the others are asked is kept`() = runTest {
        holder.onSameServer { it.copy(baseUrl = third.address) }
        hanging += home.address
        answering += remote.address
        val probing = async { fallback.probe { false } }
        // The earlier home address keeps the answer waiting; meanwhile the user picks remote.
        testScheduler.advanceTimeBy(1_000)
        holder.onSameServer { it.copy(baseUrl = remote.address) }

        assertEquals(false, probing.await())
        assertTrue(selected.isEmpty())
        assertEquals(remote.address, holder.value.baseUrl)
    }

    @Test
    fun `an address picked by hand while the address in use is probed is kept`() = runTest {
        answering += third.address
        assertEquals(
            false,
            fallback.probe {
                // The user picks remote while the probe of home is still out.
                holder.onSameServer { it.copy(baseUrl = remote.address) }
                false
            },
        )
        assertTrue(selected.isEmpty())
        assertEquals(remote.address, holder.value.baseUrl)
    }

    @Test
    fun `a move to a later address after a network change uses the look back up`() = runTest {
        holder.onSameServer { it.copy(baseUrl = remote.address) }
        fallback.onNetworkChanged()
        answering += third.address
        assertEquals(true, fallback.probe { false })
        assertEquals(listOf(third.id), selected)

        // Home answers again, but without a new network change the app stays.
        answering += home.address
        assertEquals(true, fallback.probe { true })
        assertEquals(listOf(third.id), selected)
    }

    private fun saved(id: ServerId) =
        ServerWithAddresses(
            Server(id, "Server", addresses.first().id, null, autoSwitchAddress = autoSwitch),
            addresses,
            null,
        )
}
