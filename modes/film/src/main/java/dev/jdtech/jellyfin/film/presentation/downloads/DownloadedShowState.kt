package dev.jdtech.jellyfin.film.presentation.downloads

import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.common.model.ItemId

data class DownloadedSeason(val number: Int, val name: String?, val episodes: List<Episode>)

data class DownloadedShowState(
    val seasons: List<DownloadedSeason> = emptyList(),
    val itemSizes: Map<ItemId, Long> = emptyMap(),
    /** #1294: the version taken, per episode id. Absent for older downloads. */
    val versions: Map<ItemId, DownloadedVersion> = emptyMap(),
    val isLoading: Boolean = true,
)
