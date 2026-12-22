package dev.jdtech.jellyfin.api

import dev.jdtech.jellyfin.domain.common.model.ServerId
import java.util.concurrent.atomic.AtomicReference

/**
 * Notices the server coming back from the app's own requests: after a request that did not reach
 * it, or that a proxy in front of it answered with a server error, the first answer from the server
 * itself. No request is made for this.
 *
 * A failure is remembered with its server (#1291), so after a switch the first answer of the new
 * server is not taken for the return of the old one. It is the server and not its address: one that
 * failed at one address and answers at another has returned.
 */
class ServerReturnDetector {
    /** The server is null for a client set up without one. */
    private class Failure(val server: ServerId?)

    private val failure = AtomicReference<Failure?>(null)

    /**
     * A request to [server] ended with the status [code], or null for no answer (no route, refused,
     * timed out). True when this is the server coming back.
     */
    fun onRequestEnded(server: ServerId?, code: Int?): Boolean {
        if (code == null || code >= HTTP_SERVER_ERROR) {
            failure.set(Failure(server))
            return false
        }
        val before = failure.getAndSet(null) ?: return false
        return before.server == server
    }

    private companion object {
        const val HTTP_SERVER_ERROR = 500
    }
}
