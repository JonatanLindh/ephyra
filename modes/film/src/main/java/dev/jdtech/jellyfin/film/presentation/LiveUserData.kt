package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import java.time.LocalDateTime

// CE (#660): the user data the server pushed, copied into the items a page shows. These only copy
// the server's values; what a mark or a stop does to them is PlayState's (R14), on the server.

/**
 * This item with the values of [push] (played, favourite, resume position, the unplayed count when
 * the push has one, and the last played date and play count where the model has them). The item
 * itself when there is no push or it holds the same values, so a page can tell nothing changed by
 * identity.
 */
@Suppress("UNCHECKED_CAST")
internal fun <T : Item> T.withPushed(push: PushedUserData?): T {
    if (push == null || push.itemId != id) return this
    val data = push.data
    val unplayed = push.unplayedItemCount ?: unplayedItemCount
    return when (this) {
        is Movie ->
            if (holds(push, lastPlayedDate) && push.playCount.sameAs(playCount)) this
            else
                copy(
                    played = data.played,
                    favorite = data.favorite,
                    playbackPositionTicks = data.playbackPositionTicks,
                    unplayedItemCount = unplayed,
                    lastPlayedDate = data.lastPlayedDate,
                    playCount = push.playCount ?: playCount,
                )
        is Episode ->
            if (holds(push, lastPlayedDate) && push.playCount.sameAs(playCount)) this
            else
                copy(
                    played = data.played,
                    favorite = data.favorite,
                    playbackPositionTicks = data.playbackPositionTicks,
                    unplayedItemCount = unplayed,
                    lastPlayedDate = data.lastPlayedDate,
                    playCount = push.playCount ?: playCount,
                )
        is Season ->
            if (holds(push, data.lastPlayedDate)) this
            else
                copy(
                    played = data.played,
                    favorite = data.favorite,
                    playbackPositionTicks = data.playbackPositionTicks,
                    unplayedItemCount = unplayed,
                )
        is Show ->
            if (holds(push, data.lastPlayedDate)) this
            else
                copy(
                    played = data.played,
                    favorite = data.favorite,
                    playbackPositionTicks = data.playbackPositionTicks,
                    unplayedItemCount = unplayed,
                )
        else -> this
    }
        as T
}

/**
 * The items of this list with the values of [items] laid over them, by id, in the same order. The
 * list itself when none of them changed. Looks each item up in [items], which can be far longer.
 */
internal fun <T : Item> List<T>.withPushed(items: Map<ItemId, PushedUserData>): List<T> {
    if (items.isEmpty()) return this
    var changed: MutableList<T>? = null
    for (index in indices) {
        val item = this[index]
        val updated = item.withPushed(items[item.id])
        if (updated !== item) {
            val list = changed ?: toMutableList().also { changed = it }
            list[index] = updated
        }
    }
    return changed ?: this
}

/** A pushed count the server did not send (null) leaves the item's own. */
private fun Int?.sameAs(own: Int): Boolean = this == null || this == own

/** [lastPlayedDate] is the item's own, or the pushed one for a model that has none. */
private fun Item.holds(push: PushedUserData, lastPlayedDate: LocalDateTime?): Boolean {
    val data = push.data
    return played == data.played &&
        favorite == data.favorite &&
        playbackPositionTicks == data.playbackPositionTicks &&
        (push.unplayedItemCount == null || push.unplayedItemCount == unplayedItemCount) &&
        lastPlayedDate == data.lastPlayedDate
}

/**
 * CE (#660): the pushes that arrived while a page was loading. The load read the server before
 * them, so its result is laid under them when it lands ([since]); a new load starts with nothing
 * kept, as its own read is newer than any push before it. Only touched from the view model's own
 * scope, so it needs no lock.
 */
internal class PushesDuringLoad {
    private var current = 0
    private var running = false
    private var shown = false

    /**
     * A load is running and has not shown its result yet. A page that marks itself stale for a push
     * leaves that to the load meanwhile: the push is laid over the load's result, and only the load
     * can tell whether its own read already held the push (the echo of an own change).
     */
    val awaitingResult: Boolean
        get() = running && !shown

    private val kept = HashMap<ItemId, PushedUserData>()

    /** Call when a load starts; hand the result to [since] and [end]. */
    fun begin(): Int {
        current++
        running = true
        shown = false
        kept.clear()
        return current
    }

    /** Keeps [items] (the latest per id) for the load that is running, if any. */
    fun keep(items: Map<ItemId, PushedUserData>) {
        if (running) kept.putAll(items)
    }

    /**
     * What arrived since [load] began, to lay over its result; empty for a load that was replaced.
     */
    fun since(load: Int): Map<ItemId, PushedUserData> =
        if (load == current && kept.isNotEmpty()) HashMap(kept) else emptyMap()

    /** Call when [load] lays [since] over the result it shows. */
    fun shown(load: Int) {
        if (load == current) shown = true
    }

    /** Call when [load] ended, whether it succeeded or not. */
    fun end(load: Int) {
        if (load != current) return
        running = false
        kept.clear()
    }
}
