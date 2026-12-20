package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.settings.port.DetailPageSettings
import dev.jdtech.jellyfin.application.settings.port.DetailSections
import dev.jdtech.jellyfin.application.settings.port.HomeSettings
import dev.jdtech.jellyfin.application.userdata.port.UserDataUpdates
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.EpisodeField
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Person
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.domain.userdata.port.ServerUserData
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred

// CE (#660): the fakes of the live user data tests. A real class rather than a Proxy fake, so a
// read can be held in flight while a push comes in.

/**
 * The server's items, as plain fields the test changes, with a count of every read. A read waits
 * for [gate] while one is set, so a test can push while a load is in flight.
 */
internal class LiveCatalog : ItemCatalog {
    var movie: Movie? = null
    var episode: Episode? = null
    var show: Show? = null
    var season: Season? = null
    var seasons: List<Season> = emptyList()
    var episodes: List<Episode> = emptyList()
    var nextUp: List<Episode> = emptyList()

    /** While set, getMovie, getEpisode, getNextUp and the server's getEpisodes wait for it. */
    var gate: CompletableDeferred<Unit>? = null

    val calls = mutableListOf<String>()

    fun count(name: String) = calls.count { it == name }

    private suspend fun read(name: String) {
        calls += name
        gate?.await()
    }

    override suspend fun getItem(itemId: ItemId): Item? = error("getItem")

    override suspend fun getMovie(itemId: ItemId): Movie {
        read("getMovie")
        return checkNotNull(movie)
    }

    override suspend fun getShow(itemId: ItemId): Show {
        calls += "getShow"
        return checkNotNull(show)
    }

    override suspend fun getSeason(itemId: ItemId): Season {
        calls += "getSeason"
        return checkNotNull(season)
    }

    override suspend fun getEpisode(itemId: ItemId): Episode {
        read("getEpisode")
        return checkNotNull(episode)
    }

    override suspend fun getSeasons(seriesId: ItemId, offline: Boolean): List<Season> {
        calls += "getSeasons"
        return if (offline) emptyList() else seasons
    }

    override suspend fun getEpisodes(
        seriesId: ItemId,
        seasonId: ItemId?,
        fields: Set<EpisodeField>?,
        startItemId: ItemId?,
        limit: Int?,
        offline: Boolean,
    ): List<Episode> {
        if (offline) return emptyList()
        read("getEpisodes")
        return episodes
    }

    override suspend fun getNextUp(seriesId: ItemId?): List<Episode> {
        read("getNextUp")
        return nextUp
    }

    override suspend fun getPerson(personId: ItemId): Person = error("getPerson")

    override suspend fun getPersonItems(
        personIds: List<ItemId>,
        includeTypes: List<ItemKind>?,
        recursive: Boolean,
        limit: Int?,
    ): List<Item> = error("getPersonItems")

    override fun seasonBackdropUrl(seasonId: ItemId): String? = null
}

/** Marks that always reach the server, and are counted. */
internal class LiveUserDataUpdates : UserDataUpdates {
    val calls = mutableListOf<String>()

    override suspend fun markAsFavorite(itemId: ItemId) {
        calls += "markAsFavorite"
    }

    override suspend fun unmarkAsFavorite(itemId: ItemId) {
        calls += "unmarkAsFavorite"
    }

    override suspend fun markAsPlayed(itemId: ItemId) {
        calls += "markAsPlayed"
    }

    override suspend fun markAsUnplayed(itemId: ItemId) {
        calls += "markAsUnplayed"
    }
}

internal object PlainDetailSettings : DetailPageSettings {
    override val castAndCrew = false
    override val credits = false
    override val sections = DetailSections()
    override val themeMusic = false
}

internal object PlainHomeSettings : HomeSettings {
    override val episodeImages = false
    override val cacheRows = false
}

internal fun liveId(n: Int): ItemId = "00000000-0000-0000-0000-%012d".format(n).toItemId()

internal val liveShowId = liveId(1)
internal val liveSeasonId = liveId(2)
internal val liveMovieId = liveId(3)
internal val liveLastWeek: LocalDateTime = LocalDateTime.of(2026, 12, 13, 20, 0)
internal val liveToday: LocalDateTime = LocalDateTime.of(2026, 12, 20, 21, 30)

internal fun pushed(
    id: ItemId,
    played: Boolean = false,
    favorite: Boolean = false,
    position: Long = 0L,
    lastPlayed: LocalDateTime? = null,
    unplayed: Int? = null,
    playCount: Int? = null,
) = PushedUserData(ServerUserData(id, played, favorite, position, lastPlayed), unplayed, playCount)

/** [count] pushes for items no page of these tests shows. */
internal fun otherItems(count: Int): Map<ItemId, PushedUserData> =
    (1..count).associate { liveId(10_000 + it) to pushed(liveId(10_000 + it), played = true) }

internal fun liveMovie(
    played: Boolean = false,
    position: Long = 0L,
    lastPlayed: LocalDateTime? = null,
) =
    Movie(
        id = liveMovieId,
        name = "Movie",
        originalTitle = null,
        overview = "",
        sources = emptyList(),
        played = played,
        favorite = false,
        canPlay = true,
        canDownload = false,
        runtimeTicks = 60_000_000_000L,
        playbackPositionTicks = position,
        premiereDate = null,
        people = emptyList(),
        genres = emptyList(),
        communityRating = null,
        officialRating = null,
        status = "",
        productionYear = null,
        endDate = null,
        trailer = null,
        lastPlayedDate = lastPlayed,
        images = ItemImages(),
        chapters = emptyList(),
        trickplayInfo = null,
    )

internal fun liveEpisode(
    id: ItemId,
    index: Int = 1,
    played: Boolean = false,
    position: Long = 0L,
    lastPlayed: LocalDateTime? = null,
) =
    Episode(
        id = id,
        name = "Episode $index",
        originalTitle = null,
        overview = "",
        indexNumber = index,
        indexNumberEnd = null,
        parentIndexNumber = 1,
        sources = emptyList(),
        played = played,
        favorite = false,
        canPlay = true,
        canDownload = false,
        runtimeTicks = 13_200_000_000L,
        playbackPositionTicks = position,
        premiereDate = null,
        seriesId = liveShowId,
        seriesName = "Show",
        seasonId = liveSeasonId,
        seasonName = "Season 1",
        communityRating = null,
        people = emptyList(),
        lastPlayedDate = lastPlayed,
        images = ItemImages(),
        chapters = emptyList(),
        trickplayInfo = null,
    )

internal fun liveSeason(id: ItemId = liveSeasonId, played: Boolean = false, unplayed: Int? = 3) =
    Season(
        id = id,
        name = "Season 1",
        seriesId = liveShowId,
        seriesName = "Show",
        originalTitle = null,
        overview = "",
        sources = emptyList(),
        indexNumber = 1,
        episodes = emptyList(),
        played = played,
        favorite = false,
        canPlay = true,
        canDownload = false,
        unplayedItemCount = unplayed,
        images = ItemImages(),
    )

internal fun liveShow(played: Boolean = false, unplayed: Int? = 3) =
    Show(
        id = liveShowId,
        name = "Show",
        originalTitle = null,
        overview = "",
        sources = emptyList(),
        seasons = emptyList(),
        played = played,
        favorite = false,
        canPlay = true,
        canDownload = false,
        unplayedItemCount = unplayed,
        genres = emptyList(),
        people = emptyList(),
        runtimeTicks = 0L,
        communityRating = null,
        officialRating = null,
        status = "",
        productionYear = null,
        endDate = null,
        trailer = null,
        images = ItemImages(),
    )
