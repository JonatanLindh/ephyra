package dev.jdtech.jellyfin.domain.server.port

/**
 * CE (#281): how the app's requests to the server go, for whoever keeps track of whether the server
 * answers. The calls come on the request's own thread: return at once.
 */
interface RequestWatcher {
    /**
     * A request goes out. How it ends is told to the [WatchedRequest] this returns, so the watcher
     * knows which server the request was for when the app has switched since (#1289).
     */
    fun onStarted(): WatchedRequest
}

/** One request that is out. It ends with exactly one of these calls. */
interface WatchedRequest {
    /** The server answered, with whatever status below 500. */
    fun onAnswered()

    /** No answer (no route, refused, timed out), or a proxy answered with a server error. */
    fun onUnanswered()

    /** The app gave up on the request itself, which says nothing about the server. */
    fun onCancelled()
}
