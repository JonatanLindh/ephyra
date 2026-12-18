package dev.jdtech.jellyfin.presentation.film.components

import android.app.Application
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #608: the cards of Continue Watching and Next Up show the thumb, the wide art with the title on
 * it, of the movie or of the episode's series. Every other card keeps its artwork.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class ItemPosterSourcesTest {
    private val still = "https://server/still"
    private val poster = "https://server/poster"
    private val backdrop = "https://server/backdrop"
    private val thumb = "https://server/thumb"
    private val showBackdrop = "https://server/show-backdrop"
    private val showThumb = "https://server/show-thumb"

    private val episode =
        dummyEpisode.copy(
            images =
                ItemImages(primary = still, showBackdrop = showBackdrop, showThumb = showThumb),
        )
    private val movie =
        dummyMovie.copy(images = ItemImages(primary = poster, backdrop = backdrop, thumb = thumb))

    @Test
    fun `an episode that prefers the thumb tries the series art before its own frame`() {
        assertEquals(
            listOf(showThumb, showBackdrop, still),
            posterSources(episode, Direction.HORIZONTAL, preferThumb = true),
        )
    }

    @Test
    fun `a movie that prefers the thumb tries it before its backdrop`() {
        assertEquals(
            listOf(thumb, backdrop, poster),
            posterSources(movie, Direction.HORIZONTAL, preferThumb = true),
        )
    }

    @Test
    fun `other horizontal cards keep the episode's image first`() {
        assertEquals(listOf(still, showBackdrop), posterSources(episode, Direction.HORIZONTAL))
        assertEquals(listOf(backdrop, poster), posterSources(movie, Direction.HORIZONTAL))
    }

    @Test
    fun `a missing thumb leaves the next source in line`() {
        val noThumb = episode.copy(images = episode.images.copy(showThumb = null))
        assertEquals(
            listOf(showBackdrop, still),
            posterSources(noThumb, Direction.HORIZONTAL, preferThumb = true).filterNotNull(),
        )
    }

    @Test
    fun `a hidden episode that prefers the thumb leaves its own frame out`() {
        assertEquals(
            listOf(showThumb, showBackdrop),
            posterSources(episode, Direction.HORIZONTAL, preferThumb = true, hideStill = true),
        )
    }

    @Test
    fun `a hidden episode's header shows only its show's backdrop`() {
        assertEquals(
            listOf(ArtworkSource(showBackdrop)),
            artworkSources(episode, ArtworkPlacement.Header, hideStill = true),
        )
        assertEquals(
            listOf(ArtworkSource(showBackdrop)),
            artworkSources(episode, ArtworkPlacement.Hero, hideStill = true),
        )
    }
}
