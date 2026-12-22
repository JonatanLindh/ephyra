package dev.jdtech.jellyfin.core.reachability

import dev.jdtech.jellyfin.domain.server.port.WatchedRequest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * CE (#281): the probes behind the reachability banner. The risk named in the issue is a probe with
 * a bad timeout that makes the app wait, so the first tests are about time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerReachabilityMonitorTest {
    private var probes = 0
    private var probe: suspend () -> Boolean? = { true }
    private var network = true
    private var onNetworkAsked: () -> Unit = {}

    private fun TestScope.monitor() =
        ServerReachabilityMonitor(
            scope = backgroundScope,
            probe = {
                probes++
                probe()
            },
            hasNetwork = {
                onNetworkAsked()
                network
            },
            now = { testScheduler.currentTime },
            probeTimeoutMs = 3_000,
            settleMs = 250,
            slowRequestMs = 1_500,
            noNetworkGraceMs = 3_000,
            quickRetryMs = 1_000,
        )

    private val ServerReachabilityMonitor.reachability
        get() = state.value.reachability

    @Test
    fun `asking returns at once and a probe that never answers ends after three seconds`() =
        runTest {
            probe = { awaitCancellation() }
            val monitor = monitor()

            monitor.onForeground()
            // Nothing waited: the call is back and the state is what it was.
            assertEquals(Reachability.Unknown, monitor.reachability)

            advanceTimeBy(2_999)
            runCurrent()
            assertEquals(Reachability.Unknown, monitor.reachability)

            advanceTimeBy(2)
            runCurrent()
            assertEquals(Reachability.Unreachable, monitor.reachability)
            assertFalse(monitor.state.value.confirmed, message = "one slow probe does not confirm")
        }

    @Test
    fun `one probe runs at a time`() = runTest {
        probe = {
            delay(1_000)
            true
        }
        val monitor = monitor()

        monitor.check()
        monitor.check()
        monitor.onForeground()
        runCurrent()
        assertEquals(1, probes)

        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(1, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `without a network it is unreachable at once, and nothing is probed`() = runTest {
        network = false
        val monitor = monitor()

        monitor.onForeground()
        runCurrent()

        assertTrue(monitor.state.value.confirmedUnreachable)
        assertEquals(0, probes)
    }

    @Test
    fun `the network coming back clears it without a restart`() = runTest {
        network = false
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertTrue(monitor.state.value.unreachable)

        network = true
        monitor.onNetworkChanged()
        // A change of network comes in bursts: it settles first.
        runCurrent()
        assertEquals(0, probes)
        advanceTimeBy(251)
        runCurrent()

        assertEquals(1, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `a network change during a probe probes again over the new network`() = runTest {
        var reached = false
        probe = {
            delay(1_000)
            reached
        }
        val monitor = monitor()
        monitor.check()
        runCurrent()

        reached = true
        monitor.onNetworkChanged()
        advanceTimeBy(1_001 + 250 + 1_001)
        runCurrent()

        assertEquals(2, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `a failed request asks the server, and the answer confirms at once`() = runTest {
        probe = { false }
        val monitor = monitor()

        monitor.onStarted().onUnanswered()
        runCurrent()

        assertEquals(1, probes)
        assertTrue(monitor.state.value.confirmedUnreachable)

        // Screens that keep failing do not keep asking.
        repeat(5) {
            monitor.onStarted().onUnanswered()
        }
        runCurrent()
        assertEquals(1, probes)
    }

    @Test
    fun `an answered request clears the banner without a probe`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.check()
        runCurrent()
        assertTrue(monitor.state.value.unreachable)
        val probesSoFar = probes

        monitor.onStarted().onAnswered()

        assertEquals(Reachability.Reachable, monitor.reachability)
        assertEquals(probesSoFar, probes)
    }

    @Test
    fun `a request that stays unanswered gets a probe after a second and a half`() = runTest {
        probe = { false }
        val monitor = monitor()

        val request = monitor.onStarted()
        advanceTimeBy(1_499)
        runCurrent()
        assertEquals(0, probes)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, probes)
        assertTrue(monitor.state.value.unreachable)
        assertFalse(
            monitor.state.value.confirmed,
            message = "the request itself has not failed yet",
        )

        // The request gives up after its own timeout: that confirms.
        request.onUnanswered()
        assertTrue(monitor.state.value.confirmedUnreachable)
    }

    @Test
    fun `requests that are answered in time are never probed`() = runTest {
        val monitor = monitor()

        repeat(10) {
            val request = monitor.onStarted()
            advanceTimeBy(400)
            request.onAnswered()
        }
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(0, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `while unreachable in the foreground it asks again at 5, 10 and 20 seconds`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertEquals(1, probes)

        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(2, probes)

        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(3, probes)

        advanceTimeBy(19_000)
        runCurrent()
        assertEquals(3, probes)

        // The server is back: the next retry finds it and the retries stop.
        probe = { true }
        advanceTimeBy(1_002)
        runCurrent()
        assertEquals(4, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)

        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(4, probes)
    }

    @Test
    fun `in the background nothing is asked, and coming back asks at once`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertEquals(1, probes)

        monitor.onBackground()
        advanceTimeBy(300_000)
        runCurrent()
        assertEquals(1, probes)

        monitor.onForeground()
        runCurrent()
        assertEquals(2, probes)
    }

    @Test
    fun `the sync is told when a probe reaches the server, not when it fails`() = runTest {
        probe = { false }
        val monitor = monitor()
        var confirmed = 0
        backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
        runCurrent()

        monitor.onForeground()
        runCurrent()
        assertEquals(0, confirmed)

        probe = { true }
        monitor.onNetworkChanged()
        advanceTimeBy(300)
        runCurrent()
        assertEquals(1, confirmed)

        // In front again right after an answer: no probe, and the sync is told all the same.
        val probesSoFar = probes
        monitor.onBackground()
        monitor.onForeground()
        runCurrent()
        assertEquals(probesSoFar, probes)
        assertEquals(2, confirmed)
    }

    @Test
    fun `a request answered while the server counts as unreachable confirms it too (#912)`() =
        runTest {
            probe = { false }
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            monitor.check()
            runCurrent()
            assertTrue(monitor.state.value.unreachable)

            monitor.onStarted().onAnswered()
            runCurrent()
            assertEquals(1, confirmed)

            // Answers from a server that is there already say nothing new.
            monitor.onStarted().onAnswered()
            runCurrent()
            assertEquals(1, confirmed)
        }

    @Test
    fun `an answer about the old server is dropped and the new one is asked`() = runTest {
        var reached = false
        probe = {
            delay(1_000)
            reached
        }
        val monitor = monitor()
        monitor.check()
        runCurrent()
        assertEquals(1, probes)

        // The user switches server while the probe to the old, dead one is out.
        reached = true
        monitor.reset()
        advanceTimeBy(1_001)
        runCurrent()
        assertFalse(monitor.state.value.unreachable, message = "the old server's answer")

        advanceTimeBy(250 + 1_001)
        runCurrent()
        assertEquals(2, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `a probe that throws counts as not reached and the next one still runs`() = runTest {
        probe = { throw IllegalStateException("boom") }
        val monitor = monitor()
        monitor.check()
        runCurrent()
        assertTrue(monitor.state.value.unreachable)

        probe = { true }
        monitor.check()
        runCurrent()
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `without a server nothing is known`() = runTest {
        probe = { null }
        val monitor = monitor()

        monitor.onForeground()
        runCurrent()

        assertEquals(Reachability.Unknown, monitor.reachability)
    }

    @Test
    fun `another server is asked about from nothing`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.check()
        runCurrent()
        assertTrue(monitor.state.value.unreachable)

        probe = { true }
        monitor.reset()
        assertEquals(Reachability.Unknown, monitor.reachability)
        runCurrent()

        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `a gap in a handoff shorter than the grace period shows nothing (#1168)`() = runTest {
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertEquals(Reachability.Reachable, monitor.reachability)

        // Wi-Fi goes, mobile data comes 2 s later.
        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(Reachability.Reachable, monitor.reachability)

        network = true
        monitor.onNetworkChanged()
        advanceTimeBy(251)
        runCurrent()
        assertEquals(2, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)

        // The grace period of the first change ends with nothing to say.
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `no network for longer than the grace period is unreachable when it ends (#1168)`() =
        runTest {
            val monitor = monitor()
            monitor.onForeground()
            runCurrent()

            network = false
            monitor.onNetworkChanged()
            advanceTimeBy(2_999)
            runCurrent()
            assertEquals(Reachability.Reachable, monitor.reachability)

            advanceTimeBy(2)
            runCurrent()
            assertTrue(monitor.state.value.confirmedUnreachable)
            assertEquals(1, probes, message = "nothing is probed without a network")
        }

    @Test
    fun `a network change during the grace period starts it again (#1168)`() = runTest {
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()

        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(2_000)
        runCurrent()

        // Another change, still without a network: the grace period counts from this one.
        monitor.onNetworkChanged()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(Reachability.Reachable, monitor.reachability)

        advanceTimeBy(1_001)
        runCurrent()
        assertTrue(monitor.state.value.confirmedUnreachable)
    }

    @Test
    fun `the grace period does not hide a server that was unreachable already (#1168)`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertTrue(monitor.state.value.unreachable)

        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(monitor.state.value.unreachable)

        advanceTimeBy(2_001)
        runCurrent()
        assertTrue(monitor.state.value.confirmedUnreachable)
    }

    @Test
    fun `a failed first probe on a new network is asked again after a second (#1168)`() = runTest {
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertEquals(1, probes)

        // The first probe over the new network gets nowhere.
        probe = { false }
        monitor.onNetworkChanged()
        advanceTimeBy(251)
        runCurrent()
        assertEquals(2, probes)
        assertTrue(monitor.state.value.unreachable)

        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(3, probes)

        // After that the usual steps: 5 s, then 10 s.
        advanceTimeBy(4_997)
        runCurrent()
        assertEquals(3, probes)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(4, probes)

        advanceTimeBy(9_998)
        runCurrent()
        assertEquals(4, probes)
        probe = { true }
        advanceTimeBy(2)
        runCurrent()
        assertEquals(5, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `the quick retry replaces a long retry that was already planned (#1168)`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        advanceTimeBy(5_001 + 10_001)
        runCurrent()
        assertEquals(3, probes)
        // The next retry would come 20 s from now.

        monitor.onNetworkChanged()
        advanceTimeBy(251)
        runCurrent()
        assertEquals(4, probes)

        // The quick retry fails too: the usual steps follow from the first, 5 s and then 10 s.
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(5, probes)
        advanceTimeBy(4_997)
        runCurrent()
        assertEquals(5, probes)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(6, probes)
        advanceTimeBy(9_998)
        runCurrent()
        assertEquals(6, probes)

        probe = { true }
        advanceTimeBy(2)
        runCurrent()
        assertEquals(7, probes)
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `an answer after a gap the grace period hid is passed on once (#1168)`() = runTest {
        val monitor = monitor()
        var confirmed = 0
        backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
        monitor.onForeground()
        runCurrent()
        assertEquals(1, confirmed)

        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(1_000)
        runCurrent()

        // The first probe on the new network hangs, and a request of the app is answered meanwhile.
        probe = { awaitCancellation() }
        network = true
        monitor.onNetworkChanged()
        advanceTimeBy(251)
        runCurrent()
        monitor.onStarted().onAnswered()
        runCurrent()
        assertEquals(2, confirmed, message = "the sync starts over as it did when the gap showed")

        // The probe times out and is dropped; later answers say nothing new.
        advanceTimeBy(3_000)
        monitor.onStarted().onAnswered()
        runCurrent()
        assertEquals(Reachability.Reachable, monitor.reachability)
        assertEquals(2, confirmed)
    }

    @Test
    fun `only the first probe on a new network is retried quickly (#1168)`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onForeground()
        runCurrent()
        assertEquals(1, probes)

        // No network change: the first retry comes after 5 s, not 1 s.
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(1, probes)
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals(2, probes)
    }

    @Test
    fun `a gap hidden for the old server is not passed on after a switch (#1168)`() = runTest {
        val monitor = monitor()
        var confirmed = 0
        backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
        monitor.onForeground()
        runCurrent()
        assertEquals(1, confirmed)

        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(1_000)
        runCurrent()

        // The network is back, and the first probe on it hangs.
        probe = { awaitCancellation() }
        network = true
        monitor.onNetworkChanged()
        advanceTimeBy(251)
        runCurrent()

        // The user switches server, and the new one answers a request.
        monitor.reset()
        monitor.onStarted().onAnswered()
        runCurrent()
        assertEquals(1, confirmed)
    }

    @Test
    fun `back in the app inside a hidden gap it probes instead of confirming (#1168)`() = runTest {
        val monitor = monitor()
        var confirmed = 0
        backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
        monitor.onForeground()
        runCurrent()
        assertEquals(1, confirmed)
        monitor.onBackground()

        network = false
        monitor.onNetworkChanged()
        advanceTimeBy(1_000)
        runCurrent()

        // The server answered a second ago, but the network has gone since.
        monitor.onForeground()
        runCurrent()
        assertEquals(1, confirmed)
        assertEquals(1, probes, message = "nothing is probed without a network")

        advanceTimeBy(2_001)
        runCurrent()
        assertTrue(monitor.state.value.confirmedUnreachable)
        assertEquals(1, confirmed)
    }

    @Test
    fun `back in the app before a lost network has settled it confirms nothing (#1168)`() =
        runTest {
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            monitor.onForeground()
            runCurrent()
            assertEquals(1, confirmed)
            monitor.onBackground()

            // The network goes, and the app is back before the settle delay of 250 ms ends.
            network = false
            monitor.onNetworkChanged()
            advanceTimeBy(100)
            monitor.onForeground()
            runCurrent()
            assertEquals(1, confirmed)

            // The probe after the change finds no network and leaves it to the grace period.
            advanceTimeBy(2_899)
            runCurrent()
            assertEquals(Reachability.Reachable, monitor.reachability)
            advanceTimeBy(2)
            runCurrent()
            assertTrue(monitor.state.value.confirmedUnreachable)
            assertEquals(1, probes, message = "nothing is probed without a network")
            assertEquals(1, confirmed)
        }

    @Test
    fun `back in the app before a lost network is reported it waits out the grace period (#1168)`() =
        runTest {
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            monitor.onForeground()
            runCurrent()
            monitor.onBackground()

            // The network is gone, but the app is back before the change is reported.
            network = false
            monitor.onForeground()
            runCurrent()
            assertEquals(1, confirmed)
            assertEquals(Reachability.Reachable, monitor.reachability)

            monitor.onNetworkChanged()
            advanceTimeBy(2_999)
            runCurrent()
            assertEquals(Reachability.Reachable, monitor.reachability)
            advanceTimeBy(2)
            runCurrent()
            assertTrue(monitor.state.value.confirmedUnreachable)
            assertEquals(1, confirmed)
        }

    @Test
    fun `an answer to a request from before a server switch says nothing about the new one (#1289)`() =
        runTest {
            probe = { awaitCancellation() }
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            val request = monitor.onStarted()
            monitor.reset()
            advanceTimeBy(1_000)
            runCurrent()

            request.onAnswered()
            assertEquals(Reachability.Unknown, monitor.reachability)

            // The probe of the new server started before that answer, and its failure still counts.
            advanceTimeBy(2_001)
            runCurrent()
            assertEquals(Reachability.Unreachable, monitor.reachability)
            assertEquals(0, confirmed)
        }

    @Test
    fun `an answer from the old server does not clear that the new one is unreachable (#1289)`() =
        runTest {
            probe = { false }
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            val request = monitor.onStarted()
            monitor.reset()
            runCurrent()
            assertTrue(monitor.state.value.unreachable)

            request.onAnswered()
            runCurrent()

            assertTrue(monitor.state.value.unreachable)
            assertEquals(0, confirmed)
        }

    @Test
    fun `back in the app after an answer from the old server the new one is probed (#1289)`() =
        runTest {
            probe = { null }
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            val request = monitor.onStarted()
            monitor.reset()
            runCurrent()
            assertEquals(1, probes)
            request.onAnswered()

            monitor.onForeground()
            runCurrent()

            assertEquals(2, probes)
            assertEquals(0, confirmed)
        }

    @Test
    fun `a request to the old server that fails does not count against the new one (#1289)`() =
        runTest {
            probe = {
                delay(1_000)
                false
            }
            val monitor = monitor()
            val request = monitor.onStarted()
            val later = monitor.onStarted()
            monitor.reset()
            runCurrent()

            request.onUnanswered()
            advanceTimeBy(1_001)
            runCurrent()
            assertTrue(monitor.state.value.unreachable)
            assertFalse(monitor.state.value.confirmed, message = "one failed probe is all there is")

            // While the new server is reachable, such a failure asks for no probe either.
            monitor.onStarted().onAnswered()
            later.onUnanswered()
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(1, probes)
            assertEquals(Reachability.Reachable, monitor.reachability)
        }

    @Test
    fun `requests from before a server switch still end in the count (#1289)`() {
        val ends =
            listOf<WatchedRequest.() -> Unit>(
                WatchedRequest::onAnswered,
                WatchedRequest::onUnanswered,
                WatchedRequest::onCancelled,
            )
        for (end in ends) runTest {
            probes = 0
            val monitor = monitor()
            val old = monitor.onStarted()
            monitor.reset()
            runCurrent()
            assertEquals(1, probes)

            // One to the new server goes out, and the old one ends while it waits.
            val request = monitor.onStarted()
            advanceTimeBy(1_000)
            old.end()
            advanceTimeBy(499)
            runCurrent()
            assertEquals(1, probes)
            advanceTimeBy(2)
            runCurrent()
            assertEquals(2, probes, message = "the wait is counted from the new request's start")

            // With both ended nothing is waited for any more.
            request.onAnswered()
            monitor.onStarted().onAnswered()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(2, probes)
        }
    }

    @Test
    fun `a request started after a server switch counts for the new one (#1289)`() = runTest {
        probe = { false }
        val monitor = monitor()
        monitor.onStarted()
        monitor.reset()
        runCurrent()
        assertFalse(monitor.state.value.confirmed)

        monitor.onStarted().onUnanswered()
        assertTrue(monitor.state.value.confirmedUnreachable)

        monitor.onStarted().onAnswered()
        assertEquals(Reachability.Reachable, monitor.reachability)
    }

    @Test
    fun `a server switch while the app comes back confirms nothing for the new server (#1291)`() =
        runTest {
            val monitor = monitor()
            var confirmed = 0
            backgroundScope.launch { monitor.serverConfirmed.collect { confirmed++ } }
            monitor.onForeground()
            runCurrent()
            assertEquals(1, confirmed)
            monitor.onBackground()

            // The old server answered a moment ago, and the switch comes while the network is
            // looked at.
            probe = { false }
            onNetworkAsked = {
                onNetworkAsked = {}
                monitor.reset()
            }
            monitor.onForeground()
            runCurrent()

            assertTrue(monitor.state.value.unreachable, message = "the new server was probed")
            assertEquals(1, confirmed)
        }
}
