package dev.jdtech.jellyfin.application.server.service

import dev.jdtech.jellyfin.application.log.port.AppLog
import dev.jdtech.jellyfin.application.server.port.AddressSelection
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.ServerAddress
import dev.jdtech.jellyfin.domain.server.model.ServerWithAddresses
import dev.jdtech.jellyfin.domain.server.port.ActiveServer
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CE (#1167): moves the app to another saved address of the server in use when the one in use stops
 * answering, and back to an earlier one in the server's order after a network change. It wraps the
 * reachability probe: [probe] is what `ServerReachability` asks.
 *
 * - The addresses are tried in the server's order ([ServerAddress.position]), all at once; the
 *   first in that order that answers as the same server wins.
 * - [answersAs] asks an address which server answers there, without the token, and is not a request
 *   of the server in use, so its silence never reaches the unreachable banner.
 * - A move back to an earlier address happens only on the first probe after a network change, never
 *   on an ordinary probe: two addresses that both answer badly do not take turns.
 * - Nothing moves when the server's switch is off ([Server.autoSwitchAddress]), when it has one
 *   address, or when another server was put on meanwhile.
 * - The move goes through [selection], the path of a tap on the Addresses screen, so Room, the
 *   saved session and the client name the same address.
 *
 * A stream or a download under way keeps the address it started with until it ends or fails.
 *
 * @param serverWithAddresses the saved server and its addresses in order (`StoredServers`)
 * @param checkTimeoutMs how long each address (the one in use, and each other one) gets to answer
 */
class AddressFallback(
    private val active: ActiveServerHolder,
    private val serverWithAddresses: suspend (ServerId) -> ServerWithAddresses,
    private val selection: AddressSelection,
    private val answersAs: suspend (address: String, server: Server) -> Boolean,
    private val checkTimeoutMs: Long,
    private val log: AppLog = AppLog.NONE,
) {
    private val networkChanged = AtomicBoolean(false)

    /** The default network changed: the next probe looks at the earlier addresses first. */
    fun onNetworkChanged() = networkChanged.set(true)

    /**
     * Asks [probeInUse] about the address in use, and moves to another address when that one does
     * not answer. True when the server answered (perhaps at another address now), false when no
     * address did, null when no server is set (as [probeInUse] says).
     */
    suspend fun probe(probeInUse: suspend () -> Boolean?): Boolean? {
        // The server and address this probe is about: a move is made from here or not at all, so
        // an address picked by hand while the probe ran is kept.
        val probed = active.value
        if (probed.serverId == null) return probeInUse()
        val lookBack = networkChanged.getAndSet(false)
        try {
            if (lookBack && move(probed, earlierOnly = true)) return true
            val answer =
                try {
                    withTimeoutOrNull(checkTimeoutMs) { Answer(probeInUse()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            // It answered, or no server is set any more (null, passed on as it is).
            if (answer != null && answer.reached != false) return answer.reached
            // Right after a network change the new network often carries nothing yet (#1168): no
            // address answers, the one in use neither. The look back waits for the next probe
            // then, or the app would stay on a fallback address until the network changes again.
            val moved = move(probed, earlierOnly = false)
            if (lookBack && !moved) networkChanged.set(true)
            return moved
        } catch (e: CancellationException) {
            // Cut off before it was done (the monitor's own timeout): the next probe looks back.
            if (lookBack) networkChanged.set(true)
            throw e
        }
    }

    /** Moves to the first other address that answers; with [earlierOnly] only to one before it. */
    private suspend fun move(inUse: ActiveServer, earlierOnly: Boolean): Boolean {
        val serverId = inUse.serverId ?: return false
        val saved =
            try {
                serverWithAddresses(serverId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return false
            }
        if (!saved.server.autoSwitchAddress || saved.addresses.size < 2) return false
        if (active.value != inUse) return false
        val addresses = saved.addresses
        val at = addresses.indexOfFirst { sameAddress(it.address, inUse.baseUrl) }
        val candidates =
            when {
                earlierOnly && at < 0 -> return false
                earlierOnly -> addresses.take(at)
                else -> addresses.filterIndexed { index, _ -> index != at }
            }
        if (candidates.isEmpty()) return false

        val chosen = firstAnswering(candidates, saved.server) ?: return false
        // Not when another server, or another address picked by hand, came in the meantime.
        val moved =
            try {
                selection.selectAddress(chosen.id, from = inUse)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The address was removed while it was asked, for one.
                false
            }
        if (!moved) return false
        log.debug("Address of ${serverId.value}: ${inUse.baseUrl} -> ${chosen.address}")
        return true
    }

    /** All at once; the first in [candidates] order that answers, waiting for those before it. */
    private suspend fun firstAnswering(
        candidates: List<ServerAddress>,
        server: Server,
    ): ServerAddress? = coroutineScope {
        val answers = candidates.map { address ->
            async {
                try {
                    withTimeoutOrNull(checkTimeoutMs) { answersAs(address.address, server) }
                        ?: false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
        }
        val index = answers.indexOfFirstAwaited()
        answers.forEach { it.cancel() }
        index?.let { candidates[it] }
    }

    private suspend fun List<Deferred<Boolean>>.indexOfFirstAwaited(): Int? {
        for ((index, answer) in withIndex()) if (answer.await()) return index
        return null
    }

    private class Answer(val reached: Boolean?)

    companion object {
        /** The same address, but for a trailing slash. */
        fun sameAddress(a: String?, b: String?): Boolean =
            a != null && b != null && a.trimEnd('/') == b.trimEnd('/')
    }
}
