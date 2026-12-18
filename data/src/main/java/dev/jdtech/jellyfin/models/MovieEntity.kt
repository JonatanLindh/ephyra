package dev.jdtech.jellyfin.models

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.catalog.model.Chapter
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemTrickplayInfo
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.localImagePath
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.UserId
import java.time.LocalDateTime

@Entity(tableName = "movies")
data class MovieEntity(
    @PrimaryKey val id: ItemId,
    val serverId: ServerId?,
    val name: String,
    val originalTitle: String?,
    val overview: String,
    val runtimeTicks: Long,
    val premiereDate: LocalDateTime?,
    val communityRating: Float?,
    val officialRating: String?,
    val status: String,
    val productionYear: Int?,
    val endDate: LocalDateTime?,
    val chapters: List<Chapter>?,
    val genres: List<String>? = null,
    /**
     * CE (#1076): the [ItemKind.serialName] of [Movie.kind]. A row from before schema 22 is a
     * movie; `RoomDownloadStore.correctMovieKind` fixes it when the server says otherwise.
     */
    @ColumnInfo(defaultValue = "Movie") val kind: String = ItemKind.MOVIE.serialName,
    /** CE (#1215): [Movie.originalLanguage], for the audio choice of a download. */
    @ColumnInfo(defaultValue = "NULL") val originalLanguage: String? = null,
)

/** The [Movie.kind] this row holds; anything unknown is a movie. */
val MovieEntity.itemKind: ItemKind
    get() = Movie.MOVIE_KINDS.firstOrNull { it.serialName == kind } ?: ItemKind.MOVIE

fun Movie.toMovieEntity(serverId: ServerId? = null): MovieEntity {
    return MovieEntity(
        id = id,
        serverId = serverId,
        name = name,
        originalTitle = originalTitle,
        overview = overview,
        runtimeTicks = runtimeTicks,
        premiereDate = premiereDate,
        communityRating = communityRating,
        officialRating = officialRating,
        status = status,
        productionYear = productionYear,
        endDate = endDate,
        chapters = chapters,
        genres = genres,
        kind = kind.serialName,
        originalLanguage = originalLanguage,
    )
}

suspend fun MovieEntity.toMovie(database: ServerDatabaseDao, userId: UserId): Movie =
    toMovie(database, userId, database.getLocalSourcesForItems(listOf(id)))

/** For lists: [localSources] comes from one [getLocalSourcesForItems] call for all items. */
suspend fun MovieEntity.toMovie(
    database: ServerDatabaseDao,
    userId: UserId,
    localSources: Map<ItemId, List<ItemSource>>,
): Movie {
    val userData = database.getUserDataOrCreateNew(id, userId)
    val sources = localSources[id].orEmpty()
    val trickplayInfos = mutableMapOf<MediaSourceId, ItemTrickplayInfo>()
    for (source in sources) {
        database.getTrickplayInfo(source.id)?.toItemTrickplayInfo()?.let {
            trickplayInfos[source.id] = it
        }
    }
    return Movie(
        id = id,
        name = name,
        originalTitle = originalTitle,
        overview = overview,
        played = userData.played,
        favorite = userData.favorite,
        runtimeTicks = runtimeTicks,
        playbackPositionTicks = userData.playbackPositionTicks,
        premiereDate = premiereDate,
        genres = genres ?: emptyList(),
        people = emptyList(),
        communityRating = communityRating,
        officialRating = officialRating,
        status = status,
        productionYear = productionYear,
        endDate = endDate,
        canDownload = false,
        canPlay = true,
        sources = sources,
        trailer = null,
        images = toLocalItemImages(itemId = id),
        chapters = chapters ?: emptyList(),
        trickplayInfo = trickplayInfos,
        kind = itemKind,
        originalLanguage = originalLanguage,
    )
}

fun MovieEntity.toLocalItemImages(itemId: ItemId): ItemImages {
    return ItemImages(
        primary = localImagePath(itemId, "primary"),
        backdrop = localImagePath(itemId, "backdrop"),
    )
}
