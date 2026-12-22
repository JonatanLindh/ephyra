package dev.jdtech.jellyfin.api

import dev.jdtech.jellyfin.domain.common.model.ServerId

/**
 * Notices the server coming back from the app's own requests: after a request that did not reach
 * it, or that a proxy in front of it answered with a server error, the first answer from the server
 * itself. No request is made for this.
 *
 * Failures are remembered by server (#1291), so after a switch the first answer of the new server
 * is not taken for the return of the old one, and a late failure of the old one does not hide the
 * return of the new one. A server that failed when it was last asked has returned when it answers,
 * also after a switch away and back, and also at another address.
 */
class ServerReturnDetector {
    /** The servers whose last request failed. Null is a client set up without a server. */
    private val failing = mutableSetOf<ServerId?>()

    /**
     * A request to [server] ended with the status [code], or null for no answer (no route, refused,
     * timed out). True when this is the server coming back.
     */
    fun onRequestEnded(server: ServerId?, code: Int?): Boolean =
        synchronized(failing) {
            if (code == null || code >= HTTP_SERVER_ERROR) {
                failing += server
                false
            } else {
                failing.remove(server)
            }
        }

    private companion object {
        const val HTTP_SERVER_ERROR = 500
    }
}
