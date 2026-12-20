package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.application.settings.port.DetailSections
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData

// CE (#332): an item as the detail pages show it, with the parts the settings turn off cleared.
// The switches themselves are DetailSections, read through DetailPageSettings (#969).

fun Movie.shownIn(sections: DetailSections) =
    copy(
        criticRating = criticRating.takeIf { sections.criticRating },
        tagline = tagline.takeIf { sections.tagline },
        studios = if (sections.studios) studios else emptyList(),
        playCount = if (sections.watchHistory) playCount else 0,
        externalLinks = if (sections.externalLinks) externalLinks else emptyList(),
    )

fun Show.shownIn(sections: DetailSections) =
    copy(
        criticRating = criticRating.takeIf { sections.criticRating },
        tagline = tagline.takeIf { sections.tagline },
        studios = if (sections.studios) studios else emptyList(),
        airDays = if (sections.airSchedule) airDays else emptyList(),
        airTime = airTime.takeIf { sections.airSchedule },
        externalLinks = if (sections.externalLinks) externalLinks else emptyList(),
    )

/**
 * CE (#660): a push as the detail pages show it. With watch history off the page keeps its play
 * count of 0, so the pushed count is left out.
 */
fun PushedUserData?.shownIn(sections: DetailSections): PushedUserData? =
    if (this == null || sections.watchHistory) this else copy(playCount = null)

fun Episode.shownIn(sections: DetailSections) =
    copy(
        playCount = if (sections.watchHistory) playCount else 0,
        externalLinks = if (sections.externalLinks) externalLinks else emptyList(),
    )

fun RelatedItemsRequest.shownIn(sections: DetailSections) =
    copy(
        localTrailers = localTrailers && sections.extras,
        specialFeatures = specialFeatures && sections.extras,
        collections = collections && sections.collections,
        similar = similar && sections.similar,
    )
