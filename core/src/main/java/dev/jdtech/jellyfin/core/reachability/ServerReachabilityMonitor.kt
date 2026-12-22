package dev.jdtech.jellyfin.core.reachability

import dev.jdtech.jellyfin.domain.server.port.RequestWatcher
import dev.jdtech.jellyfin.domain.server.port.WatchedRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CE (#281): runs the probes that [ServerReachabilityTracker] asks for and publishes the state.
 *
 * Nothing waits for a probe: every entry point returns at once and the answer arrives in [state].
 * One probe runs at a time, and it ends after [probeTimeoutMs] whatever the network does.
 *
 * @param probe true when the server answered, false when it did not, null when no server is set
 * @param hasNetwork whether the device has a network at all
 */
class ServerReachabilityMonitor(
    private val scope: CoroutineScope,
    private val probe: suspend () -> Boolean?,
    private val hasNetwork: () -> Boolean,
    private val now: () -> Long,
    private val probeTimeoutMs: Long,
    private val settleMs: Long = NETWORK_SETTLE_MS,
    private val noNetworkGraceMs: Long = NO_NETWORK_GRACE_MS,
    private val quickRetryMs: Long = QUICK_RETRY_MS,
    private val slowRequestMs: Long = ServerReachabilityTracker.SLOW_REQUEST_MS,
) : RequestWatcher {
    private val tracker = ServerReachabilityTracker(now)
    private val lock = Any()

    private val _state = MutableStateFlow(ServerReachabilityState())
    val state: StateFlow<ServerReachabilityState> = _state.asStateFlow()

    private val _serverConfirmed =
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /**
     * Emits when it is worth sending the server what is waiting for it: a probe reached it, a
     * request of the app was answered while the server counted as unreachable, or the app came to
     * the foreground and the server answered a moment ago. (The server answering a request again
     * after failed ones is `ServerSession.serverReturned`.)
     */
    val serverConfirmed: SharedFlow<Unit> = _serverConfirmed.asSharedFlow()

    private var probing = false

    /** Counts the servers asked about: an answer only counts for the one that was asked. */
    private var server = 0
    private var retryJob: Job? = null
    private var slowRequestJob: Job? = null
    private var probeAgain = false
    private var foreground = false

    /** When the default network last changed, or null when it has not since the start. */
    private var networkChangedAt: Long? = null

    /** Counts the network changes: a probe's failure is only quick-retried for the one it saw. */
    private var networkChanges = 0

    /** True until the first probe after a network change has run. */
    private var quickRetryArmed = false
    private var graceJob: Job? = null

    /**
     * The grace period hid a moment without a network. Until the server answers again, the next
     * answer is passed on in [serverConfirmed] as if the server had counted as unreachable.
     */
    private var noNetworkHidden = false

    override fun onStarted(): WatchedRequest =
        synchronized(lock) {
            tracker.onRequestStarted()
            if (slowRequestJob?.isActive != true) {
                slowRequestJob = scope.launch { watchSlowRequest() }
            }
            RequestTo(server)
        }

    /**
     * A request to the server that was number [askedServer] in [server]. After a switch its end is
     * still counted, but says nothing about the server in use now (#1289).
     */
    private inner class RequestTo(private val askedServer: Int) : WatchedRequest {
        override fun onAnswered() {
            synchronized(lock) {
                if (endedForOldServer()) return
                val returned = tracker.state.unreachable || noNetworkHidden
                noNetworkHidden = false
                tracker.onRequestAnswered()
                publish()
                // CE (#912): a request of the app that finds the server back says so too, not only
                // a probe. Under the lock, so a switch cannot come between (#1291).
                if (returned) _serverConfirmed.tryEmit(Unit)
            }
        }

        override fun onUnanswered() {
            val wantsProbe =
                synchronized(lock) {
                    if (endedForOldServer()) return
                    val wanted = tracker.onRequestFailed()
                    publish()
                    wanted
                }
            if (wantsProbe) requestProbe()
        }

        override fun onCancelled() {
            synchronized(lock) { tracker.onRequestCancelled() }
        }

        /** Call with [lock] held. True, with the request ended, when the server has changed. */
        private fun endedForOldServer(): Boolean {
            if (askedServer == server) return false
            tracker.onRequestCancelled()
            return true
        }
    }

    /**
     * A request that stays unanswered gets one probe beside it: the probe gives up after
     * [probeTimeoutMs], the request only after its own, longer timeouts.
     */
    private suspend fun watchSlowRequest() {
        while (true) {
            val wait =
                synchronized(lock) {
                    val since = tracker.waitingSince() ?: return
                    val left = since + slowRequestMs - now()
                    if (left <= 0) tracker.onWaitProbed()
                    left
                }
            if (wait <= 0) break
            delay(wait)
        }
        requestProbe()
    }

    fun onForeground() {
        val askedServer: Int
        val wantsProbe =
            synchronized(lock) {
                foreground = true
                askedServer = server
                // A recent answer says nothing while the grace period hides a moment without a
                // network.
                tracker.wantsProbe() || noNetworkHidden
            }
        // Without a probe (the server answered a moment ago) the sign itself is passed on. With the
        // network just gone neither happens: a probe now could call the server unreachable at once,
        // and onNetworkChanged starts one with a grace period.
        if (wantsProbe) {
            requestProbe()
        } else if (hasNetwork()) {
            synchronized(lock) {
                // The recent answer was the old server's when a switch came meanwhile (#1291).
                if (askedServer == server) _serverConfirmed.tryEmit(Unit)
            }
        }
    }

    fun onBackground() {
        synchronized(lock) {
            foreground = false
            retryJob?.cancel()
        }
    }

    /**
     * The default network changed or went away. Waits a moment, as such changes come in bursts.
     *
     * A handoff can leave the device with no network for a moment (#1168). Without a network the
     * server only counts as unreachable [noNetworkGraceMs] after the change, and the first probe
     * that fails on the new network is followed by another after [quickRetryMs].
     */
    fun onNetworkChanged() {
        synchronized(lock) {
            networkChangedAt = now()
            networkChanges++
            quickRetryArmed = true
            // The new network is looked at afresh, with a grace period of its own.
            graceJob?.cancel()
            graceJob = null
        }
        requestProbe(settle = true)
    }

    /** The user asked (Retry, pull to refresh). */
    fun check() = requestProbe()

    /** Another server or user: what was known is about the old one. */
    fun reset() {
        synchronized(lock) {
            server++
            tracker.reset()
            // A gap hidden for the old server is not passed on for the new one.
            noNetworkHidden = false
            publish()
        }
        // A probe under way asked the old server: ask again after it.
        requestProbe(again = true)
    }

    /**
     * Starts a probe unless one is running. With [again] a running probe is followed by another: it
     * may have gone out over the old network, or to the old server.
     */
    private fun requestProbe(settle: Boolean = false, again: Boolean = settle) {
        synchronized(lock) {
            if (probing) {
                if (again) probeAgain = true
                return
            }
            probing = true
        }
        scope.launch {
            var wait = settle
            while (true) {
                if (wait) delay(settleMs)
                runProbe()
                wait = true
                // Decided under the lock, so a request that arrives now is either seen here or
                // starts a probe of its own.
                val more =
                    synchronized(lock) {
                        if (probeAgain) {
                            probeAgain = false
                            true
                        } else {
                            probing = false
                            false
                        }
                    }
                if (!more) break
            }
        }
    }

    private suspend fun runProbe() {
        if (!hasNetwork()) {
            synchronized(lock) {
                val graceLeft = networkChangedAt?.let { it + noNetworkGraceMs - now() } ?: 0
                if (graceLeft > 0) {
                    noNetworkHidden = true
                    // Maybe a gap in a handoff: look again when the grace period ends. The state
                    // stays what it was until then, unreachable included.
                    if (graceJob?.isActive != true) {
                        graceJob = scope.launch {
                            delay(graceLeft)
                            requestProbe(again = true)
                        }
                    }
                    return
                }
                // Unreachable now: the next answer is passed on for that.
                noNetworkHidden = false
                tracker.onNoNetwork()
                publish()
            }
            return
        }
        val startedAt = now()
        val (askedServer, change, fresh) =
            synchronized(lock) { Triple(server, networkChanges, quickRetryArmed) }
        // Boxed, so "no server set" (null) is told apart from the timeout.
        val result =
            try {
                withTimeoutOrNull(probeTimeoutMs) { ProbeResult(probe()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Whatever went wrong, the server was not reached.
                null
            }
        val reached = if (result == null) false else result.reached
        synchronized(lock) {
            // The server changed meanwhile: this answer is about the old one.
            if (askedServer != server) return
            // The first probe over the network as it is now. One that failed there may have gone
            // out before the new network carried anything: it is asked again soon (#1168).
            val firstOnNewNetwork = fresh && change == networkChanges
            if (firstOnNewNetwork) quickRetryArmed = false
            if (reached == null) {
                tracker.reset()
            } else {
                tracker.onProbe(reached, startedAt)
                if (reached) {
                    noNetworkHidden = false
                    _serverConfirmed.tryEmit(Unit)
                }
            }
            publish(quickRetry = firstOnNewNetwork && reached == false)
        }
    }

    /**
     * Call with [lock] held. With [quickRetry] the next probe comes after [quickRetryMs] in place
     * of any retry already planned, and the steps of the usual retries start after it.
     */
    private fun publish(quickRetry: Boolean = false) {
        val state = tracker.state
        _state.value = state
        if (!state.unreachable) {
            retryJob?.cancel()
            retryJob = null
        } else if (foreground && (quickRetry || retryJob?.isActive != true)) {
            val delayMs =
                if (quickRetry) {
                    // The usual steps start again after the quick retry, from the first one.
                    tracker.resetRetrySteps()
                    quickRetryMs
                } else {
                    tracker.nextRetryDelayMs()
                }
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(delayMs)
                // A retry replaced by another while it waited for the lock does not probe.
                val current =
                    synchronized(lock) {
                        (retryJob === coroutineContext.job).also { if (it) retryJob = null }
                    }
                if (current) requestProbe()
            }
        }
    }

    private class ProbeResult(val reached: Boolean?)

    companion object {
        const val NETWORK_SETTLE_MS = 250L

        /** How long after a network change no network at all may still be a gap in a handoff. */
        const val NO_NETWORK_GRACE_MS = 3_000L

        /** The wait before asking again when the first probe on a new network failed. */
        const val QUICK_RETRY_MS = 1_000L
    }
}
