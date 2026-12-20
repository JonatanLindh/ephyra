package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.application.catalog.port.ItemExtras
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.settings.port.DetailPageSettings
import dev.jdtech.jellyfin.application.settings.port.DetailSections
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeAction
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeViewModel
import dev.jdtech.jellyfin.film.presentation.movie.MovieViewModel
import dev.jdtech.jellyfin.film.presentation.season.SeasonAction
import dev.jdtech.jellyfin.film.presentation.season.SeasonViewModel
import dev.jdtech.jellyfin.film.presentation.show.ShowAction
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
    fun `with watch history off a pushed play count stays hidden`() =
        runTest(dispatcher) {
            val settings =
                object : DetailPageSettings by PlainDetailSettings {
                    override val sections = DetailSections(watchHistory = false)
                }
            val viewModel = movieViewModel(settings)
            viewModel.loadMovie(liveMovieId)
            advanceUntilIdle()
            val state = viewModel.state.value

            // Only the count differs from what the page shows: nothing changes.
            push(pushed(liveMovieId, playCount = 3))
            assertSame(state, viewModel.state.value)

            push(pushed(liveMovieId, played = true, playCount = 3))
            val movie = assertNotNull(viewModel.state.value.movie)
            assertEquals(true, movie.played)
            assertEquals(0, movie.playCount)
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
    fun `a push during the season's load is laid over its episodes and leaves it stale`() =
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
            // The load read the episode before the change: the season's own values may be old.
            assertTrue(viewModel.shouldReload(liveSeasonId))
        }

    @Test
    fun `the echo of an own change during the season's load leaves it fresh`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            // An own stop on the second episode: the server has it, and the page loads again.
            catalog.episodes =
                catalog.episodes.map {
                    if (it.id == episodeIds[1]) it.copy(playbackPositionTicks = 3_000_000_000L)
                    else it
                }
            viewModel.loadSeason(liveSeasonId)
            runCurrent()
            // The echo of the stop comes while that load runs.
            push(pushed(episodeIds[1], position = 3_000_000_000L))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(3_000_000_000L, viewModel.state.value.episodes[1].playbackPositionTicks)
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

    // Ephyra's own marks: the server's echo comes about 1.5 s later and costs no load on return.

    @Test
    fun `an own mark on the season page and its echo before the re-read lands load nothing`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val loads = catalog.count("getSeason")
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            catalog.episodes = catalog.episodes.map { it.copy(played = true) }

            viewModel.onAction(SeasonAction.MarkAsPlayed)
            runCurrent()
            // The re-read of the episodes is in flight when the echo comes.
            push(seasonEcho())
            gate.complete(Unit)
            advanceUntilIdle()

            assertTrue(viewModel.state.value.episodes.all { it.played })
            assertFalse(viewModel.shouldReload(liveSeasonId))
            assertEquals(loads, catalog.count("getSeason"))
        }

    @Test
    fun `an own mark on the season page and its echo after the re-read load nothing`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val loads = catalog.count("getSeason")
            catalog.episodes = catalog.episodes.map { it.copy(played = true) }

            viewModel.onAction(SeasonAction.MarkAsPlayed)
            advanceUntilIdle()
            push(seasonEcho())

            assertFalse(viewModel.shouldReload(liveSeasonId))
            assertEquals(loads, catalog.count("getSeason"))
        }

    @Test
    fun `a push from another device during the season page's re-read is kept and leaves it stale`() =
        runTest(dispatcher) {
            val viewModel = seasonViewModel()
            viewModel.loadSeason(liveSeasonId, seriesId = liveShowId)
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            catalog.episodes = catalog.episodes.map { it.copy(played = true) }

            viewModel.onAction(SeasonAction.MarkAsPlayed)
            runCurrent()
            // While the episodes are read again, another device stops the second one halfway.
            push(pushed(episodeIds[1], position = 3_000_000_000L, lastPlayed = liveToday))
            gate.complete(Unit)
            advanceUntilIdle()

            val second = viewModel.state.value.episodes[1]
            assertEquals(false, second.played)
            assertEquals(3_000_000_000L, second.playbackPositionTicks)
            assertTrue(viewModel.shouldReload(liveSeasonId))
        }

    @Test
    fun `a push from another device during the show page's re-read is kept and leaves it stale`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            markedOnServer()

            viewModel.onAction(ShowAction.MarkAsPlayed)
            runCurrent()
            // While Next Up and the seasons are read again, another device unmarks an episode.
            push(pushed(liveSeasonId, unplayed = 1))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.seasons.single().unplayedItemCount)
            assertTrue(viewModel.shouldReload(liveShowId))
        }

    @Test
    fun `an own mark on the show page and its echo before the re-read lands load nothing`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val loads = catalog.count("getShow")
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            markedOnServer()

            viewModel.onAction(ShowAction.MarkAsPlayed)
            runCurrent()
            // The re-read of Next Up and the seasons is in flight when the echo comes.
            push(showEcho())
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(null, viewModel.state.value.nextUp)
            assertEquals(0, viewModel.state.value.seasons.single().unplayedItemCount)
            assertFalse(viewModel.shouldReload(liveShowId))
            assertEquals(loads, catalog.count("getShow"))
        }

    @Test
    fun `an own mark on the show page and its echo after the re-read load nothing`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val loads = catalog.count("getShow")
            markedOnServer()

            viewModel.onAction(ShowAction.MarkAsPlayed)
            advanceUntilIdle()
            push(showEcho())

            // The echo's show values are shown in place.
            assertEquals(0, viewModel.state.value.show?.unplayedItemCount)
            assertFalse(viewModel.shouldReload(liveShowId))
            assertEquals(loads, catalog.count("getShow"))
        }

    @Test
    fun `a push while the show page loads again leaves it stale after the load`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate

            // Back on the page after the age limit, say: it loads again.
            viewModel.loadShow(liveShowId)
            runCurrent()
            // Another device finishes the Next Up episode; this load's Next Up is older.
            push(pushed(episodeIds[1], played = true), pushed(liveSeasonId, unplayed = 2))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(true, viewModel.state.value.nextUp?.played)
            assertTrue(viewModel.shouldReload(liveShowId))
        }

    @Test
    fun `the echo of an own stop during the show page's load leaves it fresh`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            // An own stop halfway through Next Up: the stop event loads the page again.
            val stopped =
                liveEpisode(episodeIds[1], index = 2).copy(playbackPositionTicks = 3_000_000_000L)
            catalog.nextUp = listOf(stopped)
            viewModel.loadShow(liveShowId)
            runCurrent()
            // The echo of the stop comes while that load runs.
            push(pushed(episodeIds[1], position = 3_000_000_000L))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(3_000_000_000L, viewModel.state.value.nextUp?.playbackPositionTicks)
            assertFalse(viewModel.shouldReload(liveShowId))
        }

    @Test
    fun `a push during playback leaves the show page's load to the stop event`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            val loads = catalog.count("getShow")
            // The player is open over the page and its stop is not reported yet.
            val playback = PlaybackEvents(events)
            playback.onPlaying(episodeIds[1])
            push(pushed(episodeIds[1], played = true), pushed(liveSeasonId, unplayed = 2))

            // Back on the page: the resume leaves it to the stop event, which loads once.
            assertFalse(viewModel.shouldReload(liveShowId, stopEventFollows = true))
            playback.onStopped(episodeIds[1])
            viewModel.loadShow(liveShowId)
            advanceUntilIdle()
            assertEquals(loads + 1, catalog.count("getShow"))
            assertFalse(viewModel.shouldReload(liveShowId, stopEventFollows = true))
        }

    @Test
    fun `a push during the show page's first load leaves it stale after the load`() =
        runTest(dispatcher) {
            catalog.nextUp = listOf(liveEpisode(episodeIds[1], index = 2))
            val gate = CompletableDeferred<Unit>()
            catalog.gate = gate
            val viewModel = showViewModel()
            viewModel.loadShow(liveShowId)
            runCurrent()

            push(pushed(episodeIds[1], played = true), pushed(liveSeasonId, unplayed = 2))
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(true, viewModel.state.value.nextUp?.played)
            assertTrue(viewModel.shouldReload(liveShowId))
        }

    /** The server's state after the show was marked played: no Next Up, every season played. */
    private fun markedOnServer() {
        catalog.show = liveShow(played = true, unplayed = 0)
        catalog.seasons = listOf(liveSeason(played = true, unplayed = 0))
        catalog.nextUp = emptyList()
        catalog.episodes = catalog.episodes.map { it.copy(played = true) }
    }

    /** The server's echo of marking the show played: the show, its season and its episodes. */
    private fun showEcho(): Map<ItemId, PushedUserData> =
        (listOf(pushed(liveShowId, played = true, unplayed = 0)) + seasonEcho().values)
            .associateBy { it.itemId }

    /** The server's echo of marking the season played: the season and its episodes. */
    private fun seasonEcho(): Map<ItemId, PushedUserData> =
        (listOf(pushed(liveSeasonId, played = true, unplayed = 0)) +
                catalog.episodes.map {
                    pushed(it.id, played = true, lastPlayed = it.lastPlayedDate)
                })
            .associateBy { it.itemId }

    private fun TestScope.push(vararg items: PushedUserData) = push(items.associateBy { it.itemId })

    private fun TestScope.push(items: Map<ItemId, PushedUserData>) {
        events.onUserDataPushed(items)
        advanceUntilIdle()
    }

    private fun movieViewModel(detailSettings: DetailPageSettings = PlainDetailSettings) =
        MovieViewModel(
            catalog = catalog,
            userData = userData,
            extras = unusedExtras(),
            capabilities = { ServerCapabilities.ALL },
            detailSettings = detailSettings,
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
