package dev.jdtech.jellyfin.application.catalog.service

import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Counts changes to what the screens show that happen outside the screen itself: an item marked
 * played or favourite on a child screen, a finished or deleted download, a reported playback stop.
 * A screen that was loaded at an older [version] is out of date (#251), see [ReloadPolicy].
 */
class DataChangeEvents {
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    /**
     * True from the moment the player opens an item until its stop has been reported, or until it
     * is left without one owed (CE #846, [PlaybackEvents.onLeftWithoutStop]).
     */
    @Volatile
    var playbackPending: Boolean = false
        internal set

    fun onChanged() {
        _version.update { it + 1 }
    }

    private val _synced =
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /**
     * CE (#633): emits when the sync has sent progress watched offline to the server. What the
     * server shows (Continue Watching, Next Up, positions) changed without this screen knowing, so
     * the screen on display reloads, as it does after a playback stop. CE (#635): also when the
     * server's progress replaced the progress stored here, which offline screens show.
     */
    val synced: SharedFlow<Unit> = _synced.asSharedFlow()

    fun onSynced() {
        onChanged()
        _synced.tryEmit(Unit)
    }

    private val _userDataPushed =
        MutableSharedFlow<Map<ItemId, PushedUserData>>(
            extraBufferCapacity = PUSH_BUFFER,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /**
     * CE (#660): the current user's watch data the server pushed, by item. A page that shows one of
     * these items copies the values into it in place. A push does not change [version]: Ephyra's
     * own marks and stops come back as the same message, and counting them again would reload the
     * pages a second time. A page whose parent values (a season's badge, the show's Next Up) depend
     * on a pushed child marks itself stale instead.
     */
    val userDataPushed: SharedFlow<Map<ItemId, PushedUserData>> = _userDataPushed.asSharedFlow()

    /**
     * CE (#660): publishes a push without waiting: the socket that delivers it is never held up.
     * When more than [PUSH_BUFFER] pushes come before a page collects them, the oldest are dropped.
     * The page does not reload for them: it shows them at its next load, on return once its data is
     * older than [ReloadPolicy]'s age limit, or sooner when something else made it stale. With no
     * page listening, the push is dropped.
     */
    fun onUserDataPushed(items: Map<ItemId, PushedUserData>) {
        if (items.isNotEmpty()) _userDataPushed.tryEmit(items)
    }

    private companion object {
        const val PUSH_BUFFER = 4
    }
}
