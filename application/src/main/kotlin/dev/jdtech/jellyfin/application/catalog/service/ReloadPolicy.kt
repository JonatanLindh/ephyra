package dev.jdtech.jellyfin.application.catalog.service

/**
 * When a screen that comes back into view (ON_RESUME) loads again (#251): only when it never
 * loaded, something changed since ([DataChangeEvents.version]), the screen marked itself stale
 * ([invalidate]) or the data is older than [maxAgeMs]. A plain back navigation therefore costs no
 * request.
 *
 * With stopEventFollows, a resume while the player's stop is still to be reported is left alone:
 * the stop event reloads, and doing both would load twice.
 */
class ReloadPolicy(
    private val events: DataChangeEvents,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var loadedAt: Long? = null
    private var loadedVersion = -1L

    // CE (#660): set by invalidate, apart from loadedAt, so that a resume while the player's stop
    // is still to be reported waits for the stop event's load instead of loading twice.
    private var stale = false

    // CE (#660): counts the calls to invalidate. A load remembers the count at begin, so an
    // invalidate that comes while it runs is not undone by its complete.
    private var invalidations = 0L
    private var invalidationsAtBegin = 0L

    /** Call when a load starts; hand the result to [complete] when it succeeds. */
    fun begin(): Long {
        invalidationsAtBegin = invalidations
        return events.version.value
    }

    /**
     * The load that [begin] returned [token] for succeeded. When [invalidate] was called after that
     * begin, the page stays stale: the load may have read the data before the change.
     */
    fun complete(token: Long) {
        stale = invalidations != invalidationsAtBegin
        loadedAt = clock()
        loadedVersion = token
    }

    /** The screen itself caused a change and already shows it: that is not "dirty" for itself. */
    fun changedHere() {
        events.onChanged()
        if (loadedAt != null) loadedVersion = events.version.value
    }

    /**
     * CE (#660): the screen has just read again what a push could have made stale, after a change
     * it made itself. The page is fresh at the current version and time, and an invalidate before
     * this no longer counts.
     */
    fun refreshedHere() {
        invalidationsAtBegin = invalidations
        stale = false
        loadedAt = clock()
        loadedVersion = events.version.value
    }

    /** The page is out of date: the next resume loads, also when a load is running now. */
    fun invalidate() {
        invalidations++
        stale = true
    }

    /**
     * [stopEventFollows]: the screen also reloads on the player's stop event (the phone does), so a
     * resume while that report is due is left alone.
     */
    fun shouldReload(stopEventFollows: Boolean = false): Boolean {
        val at = loadedAt ?: return true
        if (stopEventFollows && events.playbackPending) return false
        return stale || events.version.value != loadedVersion || clock() - at > maxAgeMs
    }

    companion object {
        const val DEFAULT_MAX_AGE_MS = 60_000L
    }
}
