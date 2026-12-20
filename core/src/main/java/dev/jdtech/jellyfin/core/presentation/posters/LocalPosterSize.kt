package dev.jdtech.jellyfin.core.presentation.posters

import androidx.compose.runtime.staticCompositionLocalOf
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize

/**
 * CE (#1240): the poster size the user picked, for the Home rows and the library grids. Provided by
 * the main activity; previews and tests get [PosterSize.MEDIUM].
 */
val LocalPosterSize = staticCompositionLocalOf { PosterSize.MEDIUM }
