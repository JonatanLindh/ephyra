package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.application.catalog.port.ItemExtras
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeAction
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeViewModel
import dev.jdtech.jellyfin.film.presentation.movie.MovieViewModel
import dev.jdtech.jellyfin.film.presentation.season.SeasonViewModel
import dev.jdtech.jellyfin.film.presentation.show.ShowViewModel
import dev.jdtech.jellyfin.testing.fakeRole
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * CE (#660): the movie, episode, season and show pages show the watch data the server pushes, in
 * place: no load, no change to [DataChangeEvents.version]. The season and show pages mark
 * themselves stale when a value they show changed, and a load in flight ends with the pushes that
 * came while it ran.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveUserDataPagesTest {
    private val dispatcher = StandardTestDispatcher()
    private val events = DataChangeEvents()
    private val catalog = LiveCatalog()
    private val userData = LiveUserDataUpdates()

    private val episodeIds = (1..3).map { liveId(100 + it) }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        catalog.movie = liveMovie()
        catalog.episode = liveEpisode(episodeIds[0], lastPlayed = liveLastWeek)
        catalog.season = liveSeason()
        catalog.seasons = listOf(liveSeason())
        catalog.show = liveShow()
        catalog.episodes = episodeIds.mapIndexed { index, id ->
            liveEpisode(id, index = index + 1, lastPlayed = liveLastWeek.takeIf { index == 0 })
        }
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // The movie page.

    @Test
    fun `a push for the movie on screen updates it in place, with no load`() =
        runTest(dispatcher) {
            val viewModel = movieViewModel()
            viewModel.loadMovie(liveMovieId)
            advanceUntilIdle()
            val version = events.version.value

            push(pushed(liveMovieId, position = 6_000_000_000L, lastPlayed = liveToday))

            val movie = assertNotNull(viewModel.state.value.movie)
            // What "mins left", Resume and "Ends at" are drawn from.
            assertEquals(6_000_000_000L, movie.playbackPositionTicks)
            assertEquals(false, movie.played)
            assertEquals(liveToday, movie.lastPlayedDate)
            assertEquals(version, events.version.value)
            assertFalse(viewModel.shouldReload(liveMovieId))
            assertEquals(1, catalog.count("getMovie"))
        }

    @Test
    fun `a movie page ignores a push of other items and one with the same values`() =
        runTest(dispatcher) {
            val viewModel = movieViewModel()
            viewModel.loadMovie(liveMovieId)
            advanceUntilIdle()
            val state = viewModel.state.value

            push(otherItems(500))
            assertSame(state, viewModel.state.value)

            push(pushed(liveMovieId))
            assertSame(state, viewModel.state.value)
        }

    @Test
    fun `a push during the movie's load is laid over its result`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            val viewModel = movieViewModel()
            viewModel.loadMovie(liveMovieId)
            runCurrent()

            push(pushed(liveMovieId, played = true, lastPlayed = liveToday))
            gate.complete(Unit)
            advanceUntilIdle()

            val movie = assertNotNull(viewModel.state.value.movie)
            assertTrue(movie.played)
            assertEquals(liveToday, movie.lastPlayedDate)
        }

    @Test
    fun `a push before the movie's load began is not laid over its result`() =
        runTest(dispatcher) {
            val viewModel = movieViewModel()
            viewModel.loadMovie(liveMovieId)
            advanceUntilIdle()
            push(pushed(liveMovieId, played = true))
            assertEquals(true, viewModel.state.value.movie?.played)

            // The server's newer read: unplayed again since.
            viewModel.loadMovie(liveMovieId)
            advanceUntilIdle()

            assertEquals(false, viewModel.state.value.movie?.played)
        }

    // The episode page.

    @Test
    fun `a push for the episode on screen updates it in place, with no load`() =
        runTest(dispatcher) {
            val viewModel = episodeViewModel()
            viewModel.loadEpisode(episodeIds[0])
            advanceUntilIdle()
            val version = events.version.value

            push(pushed(episodeIds[0], favorite = true, position = 1_000L, lastPlayed = liveToday))

            val episode = assertNotNull(viewModel.state.value.episode)
            assertEquals(1_000L, episode.playbackPositionTicks)
            assertTrue(episode.favorite)
            assertEquals(liveToday, episode.lastPlayedDate)
            assertEquals(version, events.version.value)
            assertFalse(viewModel.shouldReload(episodeIds[0]))
            assertEquals(1, catalog.count("getEpisode"))
        }

    @Test
    fun `an episode page ignores a push of other items and one with the same values`() =
        runTest(dispatcher) {
            val viewModel = episodeViewModel()
            viewModel.loadEpisode(episodeIds[0])
            advanceUntilIdle()
            val state = viewModel.state.value

            push(otherItems(500))
            assertSame(state, viewModel.state.value)

            push(pushed(episodeIds[0], lastPlayed = liveLastWeek))
            assertSame(state, viewModel.state.value)
        }

    @Test
    fun `a push during the episode's load is laid over its result`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            val viewModel = episodeViewModel()
            viewModel.loadEpisode(episodeIds[0])
            runCurrent()

            push(pushed(episodeIds[0], position = 2_000L, lastPlayed = liveToday))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(2_000L, viewModel.state.value.episode?.playbackPositionTicks)
        }

    @Test
    fun `an own mark and its echo load the season page under it once`() =
        runTest(dispatcher) {
            val season = seasonViewModel()
            season.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val episode = episodeViewModel()
            episode.loadEpisode(episodeIds[0])
            advanceUntilIdle()

            episode.onAction(EpisodeAction.MarkAsPlayed)
            advanceUntilIdle()
            val shown = episode.state.value
            // The server's echo of the mark, with the season it belongs to.
            push(
                pushed(episodeIds[0], played = true, lastPlayed = liveLastWeek),
                pushed(liveSeasonId, unplayed = 2),
            )

            assertSame(shown, episode.state.value)
            assertFalse(episode.shouldReload(episodeIds[0]))
            assertEquals(1, catalog.count("getEpisode"))
            // The season page, dirty from the mark, shows it already and loads once on return.
            assertEquals(true, season.state.value.episodes[0].played)
            val seasonLoads = catalog.count("getSeason")
            assertTrue(season.shouldReload(liveSeasonId))
            catalog.episodes =
                catalog.episodes.map {
                    if (it.id == episodeIds[0]) it.copy(played = true) else it
                }
            season.loadSeason(liveSeasonId)
            advanceUntilIdle()
            assertEquals(seasonLoads + 1, catalog.count("getSeason"))
            assertFalse(season.shouldReload(liveSeasonId))
        }

    // The season page.

    @Test
    fun `a push from another device updates the card in place and loads the season once`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val before = viewModel.state.value.episodes
            val version = events.version.value
            val loads = catalog.count("getSeason")
            assertFalse(viewModel.shouldReload(liveSeasonId))

            push(
                pushed(episodeIds[1], position = 6_000_000_000L, lastPlayed = liveToday),
                pushed(liveSeasonId, unplayed = 3),
            )

            val episodes = viewModel.state.value.episodes
            assertEquals(before.map { it.id }, episodes.map { it.id })
            assertEquals(6_000_000_000L, episodes[1].playbackPositionTicks)
            assertSame(before[0], episodes[0])
            assertSame(before[2], episodes[2])
            assertEquals(version, events.version.value)
            assertEquals(loads, catalog.count("getSeason"))
            // In the back stack: one load on return, then none.
            assertTrue(viewModel.shouldReload(liveSeasonId))
            viewModel.loadSeason(liveSeasonId)
            advanceUntilIdle()
            assertEquals(loads + 1, catalog.count("getSeason"))
            assertFalse(viewModel.shouldReload(liveSeasonId))
        }

    @Test
    fun `a season page ignores a push of other items and one with the same values`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val state = viewModel.state.value

            push(otherItems(500))
            assertSame(state, viewModel.state.value)
            assertSame(state.episodes, viewModel.state.value.episodes)

            push(
                pushed(episodeIds[0], lastPlayed = liveLastWeek),
                pushed(episodeIds[1]),
                pushed(liveSeasonId, unplayed = 3),
            )
            assertSame(state, viewModel.state.value)
            assertFalse(viewModel.shouldReload(liveSeasonId))
        }

    @Test
    fun `the pushed season entry is applied to the season`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val episodes = viewModel.state.value.episodes

            push(pushed(liveSeasonId, played = true, unplayed = 0))

            val season = assertNotNull(viewModel.state.value.season)
            assertTrue(season.played)
            assertEquals(0, season.unplayedItemCount)
            assertSame(episodes, viewModel.state.value.episodes)
        }

    @Test
    fun `a push during the season's load is laid over its episodes`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            runCurrent()

            push(pushed(episodeIds[2], played = true))
            gate.complete(Unit)
            advanceUntilIdle()

            val episodes = viewModel.state.value.episodes
            assertEquals(episodeIds, episodes.map { it.id })
            assertTrue(episodes[2].played)
            assertFalse(viewModel.shouldReload(liveSeasonId))
        }

    // The show page.

    @Test
    fun `a push for a season card updates it in place and marks the show stale`() =
        runTest(dispatcher) {
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val version = events.version.value
            val loads = catalog.count("getShow")

            push(pushed(liveSeasonId, unplayed = 1))

            assertEquals(1, viewModel.state.value.seasons.single().unplayedItemCount)
            assertEquals(version, events.version.value)
            assertTrue(viewModel.shouldReload(liveShowId))
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            assertEquals(loads + 1, catalog.count("getShow"))
            assertFalse(viewModel.shouldReload(liveShowId))
        }

    @Test
    fun `a push for Next Up or the show updates them and marks the show stale`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()

            push(pushed(episodeIds[1], played = true), pushed(liveShowId, favorite = true))

            assertEquals(true, viewModel.state.value.nextUp?.played)
            assertEquals(true, viewModel.state.value.show?.favorite)
            assertTrue(viewModel.shouldReload(liveShowId))
        }

    @Test
    fun `a show page ignores a push of other items and one with the same values`() =
        runTest(dispatcher) {
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val state = viewModel.state.value

            push(otherItems(500))
            push(pushed(liveShowId, unplayed = 3), pushed(liveSeasonId, unplayed = 3))

            assertSame(state, viewModel.state.value)
            assertFalse(viewModel.shouldReload(liveShowId))
        }

    private fun TestScope.push(vararg items: PushedUserData) = push(items.associateBy { it.itemId })

    private fun TestScope.push(items: Map<ItemId, PushedUserData>) {
        events.onUserDataPushed(items)
        advanceUntilIdle()
    }

    private fun movieViewModel() =
        MovieViewModel(
            catalog = catalog,
            userData = userData,
            extras = unusedExtras(),
            capabilities = { ServerCapabilities.ALL },
            detailSettings = PlainDetailSettings,
            videoMetadataParser = VideoMetadataParser,
            dataChanges = events,
            defaultDispatcher = dispatcher,
        )

    private fun episodeViewModel() =
        EpisodeViewModel(
            catalog = catalog,
            userData = userData,
            capabilities = { ServerCapabilities.ALL },
            detailSettings = PlainDetailSettings,
            homeSettings = PlainHomeSettings,
            videoMetadataParser = VideoMetadataParser,
            dataChanges = events,
            defaultDispatcher = dispatcher,
        )

    private fun seasonViewModel() =
        SeasonViewModel(
            catalog = catalog,
            userData = userData,
            capabilities = { ServerCapabilities.ALL },
            downloadDeleter = DownloadDeleter.None,
            downloadQueue = DownloadQueuePort.None,
            dataChanges = events,
        )

    private fun showViewModel() =
        ShowViewModel(
            catalog = catalog,
            userData = userData,
            extras = unusedExtras(),
            capabilities = { ServerCapabilities.ALL },
            detailSettings = PlainDetailSettings,
            // No server: no download counts are read.
            currentServer = { null },
            downloadDeleter = DownloadDeleter.None,
            downloadQueue = DownloadQueuePort.None,
            downloadList =
                fakeRole<DownloadList> { _, method, _ ->
                    throw NotImplementedError("DownloadList.${method.kotlinName}")
                },
            dataChanges = events,
            defaultDispatcher = dispatcher,
            ioDispatcher = dispatcher,
        )

    private fun unusedExtras(): ItemExtras = fakeRole { _, method, _ ->
        throw NotImplementedError("ItemExtras.${method.kotlinName}")
    }
}
