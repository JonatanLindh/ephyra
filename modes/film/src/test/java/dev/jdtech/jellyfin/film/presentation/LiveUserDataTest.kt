package dev.jdtech.jellyfin.film.presentation

import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** CE (#660): the copy of pushed user data into an item, and what a load keeps of the pushes. */
class LiveUserDataTest {
    @Test
    fun `a push copies the values into the movie`() {
        val movie = liveMovie(position = 100L, lastPlayed = liveLastWeek)

        val updated =
            movie.withPushed(
                pushed(liveMovieId, played = true, favorite = true, lastPlayed = liveToday),
            )

        assertEquals(true, updated.played)
        assertEquals(true, updated.favorite)
        assertEquals(0L, updated.playbackPositionTicks)
        assertEquals(liveToday, updated.lastPlayedDate)
        assertEquals(movie.runtimeTicks, updated.runtimeTicks)
    }

    @Test
    fun `a push copies the resume position into the episode`() {
        val id = liveId(100)
        val updated =
            liveEpisode(id)
                .withPushed(pushed(id, position = 6_000_000_000L, lastPlayed = liveToday))

        assertEquals(6_000_000_000L, updated.playbackPositionTicks)
        assertEquals(false, updated.played)
        assertEquals(liveToday, updated.lastPlayedDate)
    }

    @Test
    fun `the unplayed count is copied only when the push has one`() {
        val season = liveSeason(unplayed = 3)

        assertEquals(
            1,
            season.withPushed(pushed(liveSeasonId, unplayed = 1)).unplayedItemCount,
        )
        assertSame(season, season.withPushed(pushed(liveSeasonId, unplayed = null)))
        assertEquals(
            3,
            season.withPushed(pushed(liveSeasonId, favorite = true)).unplayedItemCount,
        )
    }

    @Test
    fun `the play count is copied only when the push has one`() {
        val movie = liveMovie(played = true, lastPlayed = liveToday)
        val pushedValues = pushed(liveMovieId, played = true, lastPlayed = liveToday)

        assertEquals(2, movie.withPushed(pushedValues.copy(playCount = 2)).playCount)
        assertSame(movie, movie.withPushed(pushedValues.copy(playCount = movie.playCount)))
        assertSame(movie, movie.withPushed(pushedValues.copy(playCount = null)))
    }

    @Test
    fun `the same values leave the very same item`() {
        val movie = liveMovie(played = true, lastPlayed = liveToday)
        val show = liveShow(unplayed = 0)

        assertSame(
            movie,
            movie.withPushed(pushed(liveMovieId, played = true, lastPlayed = liveToday)),
        )
        assertSame(show, show.withPushed(pushed(liveShowId, unplayed = 0)))
        assertSame(movie, movie.withPushed(null))
    }

    @Test
    fun `a push for another item is not copied`() {
        val movie = liveMovie()

        assertSame(movie, movie.withPushed(pushed(liveId(99), played = true)))
    }

    @Test
    fun `a list without a matching id stays the same list`() {
        val episodes = (1..30).map { liveEpisode(liveId(100 + it), index = it) }

        assertSame(episodes, episodes.withPushed(otherItems(500)))
        assertSame(episodes, episodes.withPushed(emptyMap()))
    }

    @Test
    fun `a list changes only the pushed items and keeps the order`() {
        val episodes = (1..5).map { liveEpisode(liveId(100 + it), index = it) }
        val pushes = otherItems(500) + (liveId(103) to pushed(liveId(103), played = true))

        val updated = episodes.withPushed(pushes)

        assertNotSame(episodes, updated)
        assertEquals(episodes.map { it.id }, updated.map { it.id })
        assertTrue(updated[2].played)
        for (index in listOf(0, 1, 3, 4)) assertSame(episodes[index], updated[index])
    }

    @Test
    fun `a list with the same values stays the same list`() {
        val episodes = (1..5).map { liveEpisode(liveId(100 + it), index = it, played = true) }
        val pushes = episodes.associate { it.id to pushed(it.id, played = true) }

        assertSame(episodes, episodes.withPushed(pushes))
    }

    @Test
    fun `a load keeps the pushes that arrive while it runs, the latest per id`() {
        val pushes = PushesDuringLoad()
        val load = pushes.begin()
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, position = 1L)))
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, position = 2L)))

        assertEquals(2L, pushes.since(load)[liveMovieId]?.data?.playbackPositionTicks)
        pushes.end(load)
        assertTrue(pushes.since(load).isEmpty())
    }

    @Test
    fun `a push before the load began is not kept`() {
        val pushes = PushesDuringLoad()
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, played = true)))
        val first = pushes.begin()
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, played = true)))
        pushes.end(first)
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, played = true)))

        val second = pushes.begin()

        assertTrue(pushes.since(second).isEmpty())
    }

    @Test
    fun `a replaced load gets nothing, and its end leaves the new load alone`() {
        val pushes = PushesDuringLoad()
        val first = pushes.begin()
        val second = pushes.begin()
        pushes.keep(mapOf(liveMovieId to pushed(liveMovieId, played = true)))

        assertTrue(pushes.since(first).isEmpty())
        pushes.end(first)
        assertEquals(setOf(liveMovieId), pushes.since(second).keys)
    }
}
