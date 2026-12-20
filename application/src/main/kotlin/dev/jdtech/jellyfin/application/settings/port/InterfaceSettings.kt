package dev.jdtech.jellyfin.application.settings.port

import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import kotlinx.coroutines.flow.Flow

/**
 * #969: the interface settings the whole app follows. Each flow gives the current value when
 * collected, then every change.
 */
interface InterfaceSettings {
    /** Whether the colours follow the wallpaper. */
    val dynamicColors: Flow<Boolean>

    /** Whether the bottom bar has a Favorites tab (#188). */
    val showFavoritesTab: Flow<Boolean>

    /** Whether an unwatched episode hides its still, title and overview (#618). */
    val hideSpoilers: Flow<Boolean>

    /**
     * Whether an item page in a wide landscape window shows the backdrop beside the text (#622).
     */
    val sideBackdrop: Flow<Boolean>

    /** Whether the app opens on the user list when the server has more than one user (#245). */
    val askUserOnStart: Flow<Boolean>

    /** How large the posters on Home and in the library grids are (#1240). */
    val posterSize: Flow<PosterSize>
}
