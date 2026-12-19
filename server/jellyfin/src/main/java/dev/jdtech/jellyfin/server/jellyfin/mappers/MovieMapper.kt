package dev.jdtech.jellyfin.server.jellyfin.mappers

import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.firstTagline
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.server.jellyfin.toItemId
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.PlayAccess

/** CE (#1068): the kinds that map to a [Movie] and may be downloaded. */
private val DOWNLOADABLE_KINDS =
    setOf(BaseItemKind.MOVIE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)

/**
 * For lists: [localSources] comes from one `getLocalSourcesForItems` call (in `data`) for all
 * items.
 */
internal suspend fun BaseItemDto.toMovie(
    context: MapperContext,
    localSources: Map<ItemId, List<ItemSource>>,
): Movie {
    val sources = mutableListOf<ItemSource>()
    sources.addAll(mediaSources?.map { it.toItemSource(context, id.toItemId()) } ?: emptyList())
    sources.addAll(localSources[id.toItemId()].orEmpty())
    return Movie(
        id = id.toItemId(),
        name = name.orEmpty(),
        originalTitle = originalTitle,
        originalLanguage = originalLanguage?.takeIf { it.isNotBlank() },
        overview = overview.orEmpty(),
        sources = sources,
        played = userData?.played == true,
        favorite = userData?.isFavorite == true,
        canPlay = playAccess != PlayAccess.NONE,
        // CE (#1068): a home video and a music video can be downloaded too. The download store
        // keeps them as movies, so for now they are listed with the downloaded movies. A trailer
        // (also mapped here, as an extra) stays out.
        canDownload = canDownload == true && type in DOWNLOADABLE_KINDS,
        runtimeTicks = runTimeTicks ?: 0,
        playbackPositionTicks = userData?.playbackPositionTicks ?: 0,
        premiereDate = premiereDate,
        communityRating = communityRating,
        genres = genres ?: emptyList(),
        people = people?.map { it.toPerson(context.baseUrl) } ?: emptyList(),
        officialRating = officialRating,
        status = status ?: "Ended",
        productionYear = productionYear,
        endDate = endDate,
        trailer = remoteTrailers?.getOrNull(0)?.url,
        lastPlayedDate = userData?.lastPlayedDate,
        trailers = remoteTrailers.toTrailers(),
        tagline = taglines.firstTagline(),
        criticRating = criticRating,
        studios = studioNames(),
        externalLinks = toExternalLinks(),
        playCount = userData?.playCount ?: 0,
        is3D = video3dFormat != null,
        localTrailerCount = localTrailerCount ?: 0,
        specialFeatureCount = specialFeatureCount,
        externalIds = providerIds.toExternalIds(),
        images = toItemImages(context.baseUrl),
        chapters = toChapters(),
        trickplayInfo = toItemTrickplayInfo(),
        kind = movieKind(type),
    )
}

/**
 * CE (#1076): a home video and a music video keep their kind; anything else that maps to a movie (a
 * movie, a trailer or other extra) is a movie.
 */
internal fun movieKind(type: BaseItemKind?): ItemKind =
    when (type) {
        BaseItemKind.VIDEO -> ItemKind.VIDEO
        BaseItemKind.MUSIC_VIDEO -> ItemKind.MUSIC_VIDEO
        else -> ItemKind.MOVIE
    }
