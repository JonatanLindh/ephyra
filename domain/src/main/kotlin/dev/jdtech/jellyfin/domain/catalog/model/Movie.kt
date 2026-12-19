package dev.jdtech.jellyfin.domain.catalog.model

import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import java.time.LocalDateTime

data class Movie(
    override val id: ItemId,
    override val name: String,
    override val originalTitle: String?,
    override val overview: String,
    override val sources: List<ItemSource>,
    override val played: Boolean,
    override val favorite: Boolean,
    override val canPlay: Boolean,
    override val canDownload: Boolean,
    override val runtimeTicks: Long,
    override val playbackPositionTicks: Long,
    val premiereDate: LocalDateTime?,
    val people: List<ItemPerson>,
    val genres: List<String>,
    val communityRating: Float?,
    val officialRating: String?,
    val status: String,
    val productionYear: Int?,
    val endDate: LocalDateTime?,
    val trailer: String?,
    override val unplayedItemCount: Int? = null,
    /** When the server last saw this movie played; null if never, or when read offline. */
    val lastPlayedDate: LocalDateTime? = null,
    // CE (#332): what the item response already carries. Not stored offline, so empty there.
    /** Every remote trailer; [trailer] is the first. */
    val trailers: List<Trailer> = emptyList(),
    val tagline: String? = null,
    /** The Rotten Tomatoes score (0–100) from the server's OMDb provider. */
    val criticRating: Float? = null,
    val studios: List<String> = emptyList(),
    val externalLinks: List<ExternalLink> = emptyList(),
    /** How often the server saw this movie played to the end. */
    val playCount: Int = 0,
    val is3D: Boolean = false,
    val localTrailerCount: Int = 0,
    /** Null when the server didn't say, which is no reason not to ask for the extras. */
    val specialFeatureCount: Int? = null,
    /** CE (#331): the ids at outside sites, for the external ratings. Empty for a download. */
    val externalIds: ExternalIds = ExternalIds(),
    /**
     * CE (#1215): the language the item was made in, as the server's metadata has it (Jellyfin 12.0
     * and later): mostly a two-letter code such as "en", from TMDB, or language names such as
     * "English, Spanish", from OMDb. Null when the server does not know it.
     */
    val originalLanguage: String? = null,
    override val images: ItemImages,
    override val chapters: List<Chapter>,
    override val trickplayInfo: Map<MediaSourceId, ItemTrickplayInfo>?,
    /**
     * CE (#1076): what the server calls it: [ItemKind.MOVIE], or a home video ([ItemKind.VIDEO]) or
     * a music video ([ItemKind.MUSIC_VIDEO]), which open and play as a movie. Kept with a download,
     * so the downloads of each kind are listed apart.
     */
    val kind: ItemKind = ItemKind.MOVIE,
) : Item, Playable {
    init {
        require(kind in MOVIE_KINDS) { "Not a kind of movie: $kind" }
    }

    companion object {
        /** The kinds a [Movie] can be. */
        val MOVIE_KINDS = setOf(ItemKind.MOVIE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO)
    }
}
