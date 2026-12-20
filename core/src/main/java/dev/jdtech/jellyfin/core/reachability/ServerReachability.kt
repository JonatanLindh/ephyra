package dev.jdtech.jellyfin.core.reachability

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dev.jdtech.jellyfin.application.device.port.NetworkSignals
import dev.jdtech.jellyfin.application.server.port.KnownServerState
import dev.jdtech.jellyfin.application.server.port.ServerAvailability
import dev.jdtech.jellyfin.application.server.service.AddressFallback
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * CE (#281): whether the server in use answers, kept up to date while the app runs.
 *
 * This replaces the look at the device's internet at app start: a server that is down, a VPN that
 * is off or being away from home all leave the internet up. The screens show a banner with a way to
 * Downloads while [state] is unreachable; nothing is blocked and no screen waits for it.
 *
 * [start] hooks up the signs: the app's own requests ([ServerSession.requestWatcher]), the app
 * coming to the foreground, and the default network changing. Without [start] (Android TV, which
 * has no downloads to point at) the state stays unknown and nothing is probed.
 */
@Singleton
class ServerReachability
@Inject
constructor(
    private val network: NetworkSignals,
    private val serverSession: ServerSession,
    private val appPreferences: AppPreferences,
    // CE (#1167): another saved address of the server when the one in use does not answer.
    private val addressFallback: AddressFallback,
) : KnownServerState, ServerAvailability {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    private val monitor =
        ServerReachabilityMonitor(
            scope = scope,
            probe = { addressFallback.probe { serverSession.probe() } },
            hasNetwork = network::hasNetwork,
            now = SystemClock::elapsedRealtime,
            // The earlier addresses after a network change, the address in use, then the other
            // addresses (#1167): three checks one after another, each with the session's own probe
            // timeout, and room for the reads and the move itself.
            probeTimeoutMs = serverSession.probeTimeoutMs * 4,
        )

    val state: StateFlow<ServerReachabilityState> = monitor.state

    /** See [ServerReachabilityMonitor.serverConfirmed]: the user data sync starts over on it. */
    override val serverConfirmed: SharedFlow<Unit> = monitor.serverConfirmed

    /** Asks now, without waiting for the answer: the banner's Retry and a pull to refresh. */
    fun check() = monitor.check()

    // CE (#775): the lists Room can answer skip the server while this says it is away. Unknown
    // (also all of TV, where this is not started) never skips.
    override fun isKnownUnreachable(): Boolean = state.value.unreachable

    // While unreachable the app's failed requests start no probe, only an answered one would show
    // the server back sooner than the retry probes. The skipped request cannot, so a probe does.
    override fun onServerSkipped() = check()

    /**
     * Starts watching. Safe to call more than once, and cheap enough for `Application.onCreate`.
     */
    fun start() {
        if (started) return
        started = true

        serverSession.requestWatcher = monitor

        scope.launch { state.collect { Timber.d("Server reachability: %s", it) } }

        // Another server: what was known is about the old one.
        scope.launch {
            appPreferences.observeCurrentServerId().distinctUntilChanged().drop(1).collect {
                monitor.reset()
            }
        }

        scope.launch(Dispatchers.Main) {
            ProcessLifecycleOwner.get()
                .lifecycle
                .addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) = monitor.onForeground()

                        override fun onStop(owner: LifecycleOwner) = monitor.onBackground()
                    },
                )
        }

        // The device's own sign (#998: the callback is in `device`). If the system refuses to
        // register it, the flow ends and the other signs remain.
        scope.launch {
            network.defaultNetworkChanges().collect {
                addressFallback.onNetworkChanged()
                monitor.onNetworkChanged()
            }
        }
    }
}
