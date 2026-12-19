package dev.jdtech.jellyfin

import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.domain.catalog.model.BoxSet
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Show

/**
 * The page an item opens when it is picked from a row or a grid of a TV screen. The screens all go
 * through this one function, so none can forget a kind of item: a season in Home's "Latest" rows
 * did nothing on TV before (#1220). Watch Next builds its own routes (`watchNextRoutes`). An
 * episode opens on its season page (#130). A folder needs its library's type, so `LibraryScreen`
 * opens it itself; any other item opens nothing.
 */
internal fun itemRoute(item: Item): NavKey? =
    when (item) {
        is Movie -> MovieRoute(item.id)
        is Show -> ShowRoute(item.id)
        is Season -> SeasonRoute(seasonId = item.id, seriesId = item.seriesId)
        is Episode -> EpisodeRoute(episodeId = item.id)
        is BoxSet -> CollectionRoute(collectionId = item.id, collectionName = item.name)
        else -> null
    }
