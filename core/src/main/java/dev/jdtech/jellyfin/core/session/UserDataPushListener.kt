package dev.jdtech.jellyfin.core.session

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.userdata.port.PendingUserDataStore
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.model.AccountKey
import dev.jdtech.jellyfin.domain.server.port.ActiveServerHolder
import dev.jdtech.jellyfin.domain.server.port.CurrentServerCapabilities
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import dev.jdtech.jellyfin.domain.userdata.rule.refreshedFromServer
import dev.jdtech.jellyfin.work.toPlayState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * CE (#660): passes on what the server pushes about the current user's watch data, so an open page
 * shows a change made on another device without a reload.
 *
 * While the app is in the foreground it collects [ServerSession.userDataChanges], a subscription of
 * its own next to the one [ServerSessionKeeper] keeps: nothing that goes wrong here closes the
 * socket that keeps the session. A push for another user (the one before a switch) is dropped. The
 * rest goes to the pages through [DataChangeEvents.onUserDataPushed], which never waits, and to the
 * rows of downloads, written in a coroutine of their own so the socket is never held up by Room.
 */
@Singleton
class UserDataPushListener
@Inject
constructor(
    private val serverSession: ServerSession,
    private val capabilities: CurrentServerCapabilities,
    private val active: ActiveServerHolder,
    private val dataChanges: DataChangeEvents,
    private val playbackEvents: PlaybackEvents,
    private val store: PendingUserDataStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    /**
     * How long to wait before subscribing again, by how many subscriptions before this one ended
     * without a push: 5 s, then twice as long each time, up to a minute. A test sets its own.
     */
    internal var retryDelayMillis: (emptyRounds: Int) -> Long = { emptyRounds ->
        (RETRY_FIRST_MS shl emptyRounds.coerceIn(0, RETRY_DOUBLINGS)).coerceAtMost(RETRY_MAX_MS)
    }

    /** A push for the rows of downloads, with the account it was received for. */
    internal data class DownloadRefresh(
        val account: AccountKey,
        val items: Map<ItemId, PushedUserData>,
    )

    /**
     * Pushes waiting for [writeDownloads]. A slow write loses the oldest ones; the next sync's
     * refresh catches up.
     */
    private val downloadRefreshes =
        Channel<DownloadRefresh>(DOWNLOAD_BUFFER, BufferOverflow.DROP_OLDEST)

    /** Starts listening. Safe to call more than once. */
    fun start() {
        if (started) return
        started = true
        writeDownloads()
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        scope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { collectPushes() }
        }
    }

    /**
     * One round in the foreground: collects the pushes until the app goes to the background. A
     * subscription that fails or ends is taken again after a wait (#1306), so the pages go on
     * hearing of changes without a trip to the background; the wait grows while nothing arrives
     * ([retryDelayMillis]). Leaving the foreground cancels the round, the wait included. Asks for
     * the capability before every subscription, as the server may have changed: for a server
     * without the socket it only waits, so a switch back to one that has it is heard again.
     */
    internal suspend fun collectPushes() {
        var emptyRounds = 0
        while (true) {
            var delivered = false
            if (capabilities.get().sessionSocket) {
                serverSession
                    .userDataChanges()
                    .catch { e -> Timber.w(e, "Pushed user data failed") }
                    .collect { push ->
                        delivered = true
                        onPush(push)
                    }
            }
            if (delivered) emptyRounds = 0
            delay(retryDelayMillis(emptyRounds))
            emptyRounds++
        }
    }

    /** Handles one push without waiting on anything. Never throws. */
    internal fun onPush(push: UserDataPush) {
        try {
            val current = active.value
            if (current.userId == null || push.userId != current.userId) {
                Timber.d("Dropping pushed user data of another user")
                return
            }
            val items = push.items.associateBy { it.itemId }
            if (items.isEmpty()) return
            dataChanges.onUserDataPushed(items)
            // The account of the push, taken now: the user may switch before the write.
            current.account?.let { downloadRefreshes.trySend(DownloadRefresh(it, items)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not handle pushed user data")
        }
    }

    /** Writes the queued pushes into the rows of downloads, one after the other. */
    internal fun writeDownloads() {
        scope.launch {
            for (refresh in downloadRefreshes) refreshDownloads(refresh)
        }
    }

    /**
     * The sync's own refresh (#635) for the pushed items that are downloaded: rows marked to be
     * sent are left as they are, and so is the item open in the player. Returns how many rows
     * changed. Pages are not told: the push already reached them.
     */
    internal suspend fun refreshDownloads(refresh: DownloadRefresh): Int =
        try {
            val synced = store.syncedItemIds(refresh.account).toSet()
            val onServer =
                refresh.items
                    .filterKeys { it in synced }
                    .mapValues { (_, pushed) -> pushed.data.toPlayState() }
            val toStore = refreshedFromServer(onServer, playbackEvents.playingItemId.value)
            var changed = 0
            for ((itemId, state) in toStore) {
                changed += store.refreshFromServer(refresh.account, itemId, state)
            }
            changed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not write pushed user data to downloads")
            0
        }

    /** Stops everything, for the tests. */
    internal fun close() {
        scope.cancel()
    }

    private companion object {
        const val DOWNLOAD_BUFFER = 16
        const val RETRY_FIRST_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
        const val RETRY_DOUBLINGS = 4
    }
}
