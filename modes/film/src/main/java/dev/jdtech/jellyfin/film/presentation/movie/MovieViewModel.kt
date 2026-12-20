package dev.jdtech.jellyfin.film.presentation.movie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.catalog.port.ItemExtras
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.catalog.service.ReloadPolicy
import dev.jdtech.jellyfin.application.ratings.port.ExternalRatings
import dev.jdtech.jellyfin.application.settings.port.DetailPageSettings
import dev.jdtech.jellyfin.application.userdata.port.UserDataUpdates
import dev.jdtech.jellyfin.domain.catalog.model.ItemPerson
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.PersonKind
import dev.jdtech.jellyfin.domain.catalog.model.mergeDuplicateRoles
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.port.CurrentServerCapabilities
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.film.presentation.ExternalRatingsLoader
import dev.jdtech.jellyfin.film.presentation.PushesDuringLoad
import dev.jdtech.jellyfin.film.presentation.RelatedItems
import dev.jdtech.jellyfin.film.presentation.RelatedItemsRequest
import dev.jdtech.jellyfin.film.presentation.keeping
import dev.jdtech.jellyfin.film.presentation.launchRelatedItems
import dev.jdtech.jellyfin.film.presentation.ratingsLookup
import dev.jdtech.jellyfin.film.presentation.shownIn
import dev.jdtech.jellyfin.film.presentation.withPushed
import dev.jdtech.jellyfin.film.presentation.within
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltViewModel
class MovieViewModel
internal constructor(
    private val catalog: ItemCatalog,
    private val userData: UserDataUpdates,
    private val extras: ItemExtras,
    private val capabilities: CurrentServerCapabilities,
    private val detailSettings: DetailPageSettings,
    private val videoMetadataParser: VideoMetadataParser,
    dataChanges: DataChangeEvents = DataChangeEvents(),
    externalRatings: ExternalRatings = ExternalRatings.None,
    /**
     * CE (#809): where the cast and crew are sorted out; the tests run it on their own dispatcher,
     * so no load outlives its test.
     */
    private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        catalog: ItemCatalog,
        userData: UserDataUpdates,
        extras: ItemExtras,
        capabilities: CurrentServerCapabilities,
        detailSettings: DetailPageSettings,
        videoMetadataParser: VideoMetadataParser,
        dataChanges: DataChangeEvents = DataChangeEvents(),
        externalRatings: ExternalRatings = ExternalRatings.None,
    ) : this(
        catalog,
        userData,
        extras,
        capabilities,
        detailSettings,
        videoMetadataParser,
        dataChanges,
        externalRatings,
        Dispatchers.Default,
    )

    private val _state = MutableStateFlow(MovieState())
    val state = _state.asStateFlow()

    // CE (#331)
    private val ratingsLoader =
        ExternalRatingsLoader(externalRatings, viewModelScope) { ratings ->
            _state.update { it.copy(externalRatings = ratings) }
        }

    private var movieIdOrNull: ItemId? = null
    private val movieId: ItemId
        get() = checkNotNull(movieIdOrNull) { "movieId is read before it is loaded" }

    private val reloadPolicy = ReloadPolicy(dataChanges)
    private var loadJob: Job? = null
    private var relatedJob: Job? = null
    private var relatedFor: ItemId? = null
    private var relatedRequest: RelatedItemsRequest? = null
    private val pushes = PushesDuringLoad()

    init {
        // CE (#660): another device's marks and stops, shown in place.
        viewModelScope.launch { dataChanges.userDataPushed.collect(::onUserDataPushed) }
    }

    /**
     * CE (#660): copies the pushed values into the movie on screen. A push for other items, or with
     * the values the page already shows, changes nothing.
     */
    private fun onUserDataPushed(items: Map<ItemId, PushedUserData>) {
        pushes.keep(items)
        _state.update { state ->
            val movie = state.movie ?: return@update state
            val updated = movie.withPushed(items[movie.id].shownIn(detailSettings.sections))
            if (updated === movie) state else state.copy(movie = updated)
        }
    }

    /** Whether coming back to the screen needs a load (#251), see [ReloadPolicy]. */
    fun shouldReload(movieId: ItemId, stopEventFollows: Boolean = false): Boolean =
        movieIdOrNull == null ||
            this.movieId != movieId ||
            reloadPolicy.shouldReload(stopEventFollows)

    fun loadMovie(movieId: ItemId) {
        movieIdOrNull = movieId
        if (relatedFor != null && relatedFor != movieId) {
            relatedJob?.cancel()
            relatedFor = null
            _state.update { it.copy(related = RelatedItems()) }
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val token = reloadPolicy.begin()
            val load = pushes.begin()
            // #769: read on every load, as the server may have changed since.
            _state.emit(
                _state.value.copy(
                    error = null,
                    cappedDownloads = capabilities.get().cappedDownloadTranscode,
                ),
            )
            try {
                // The preference doesn't depend on the movie, so it is read while it loads.
                val (loaded, displayCastAndCrew) =
                    coroutineScope {
                        val movieAsync = async { catalog.getMovie(movieId) }
                        val castAsync = async { detailSettings.castAndCrew }
                        movieAsync.await() to castAsync.await()
                    }
                // CE (#660): the pushes that came while it loaded are newer than the movie read.
                val movie = loaded.withPushed(pushes.since(load)[movieId])
                val videoMetadata =
                    movie.sources.firstOrNull()?.let { videoMetadataParser.parse(it) }
                val actors = if (displayCastAndCrew) getActors(movie) else emptyList()
                // CE (#510): the director and the writers have a switch of their own, off by
                // default.
                val displayCredits = displayCastAndCrew && detailSettings.credits
                val director = if (displayCredits) getDirector(movie) else null
                val writers = if (displayCredits) getWriters(movie) else emptyList()
                val sections = detailSettings.sections
                _state.emit(
                    _state.value.copy(
                        // CE (#660): again, for the pushes that came during the work above.
                        movie = movie.withPushed(pushes.since(load)[movieId]).shownIn(sections),
                        videoMetadata = videoMetadata,
                        actors = actors,
                        director = director,
                        writers = writers,
                        externalRatings =
                            ratingsLoader.onItemLoaded(
                                movieId,
                                movie.ratingsLookup(),
                                _state.value.externalRatings,
                                rottenTomatoes =
                                    sections.criticRating && movie.criticRating == null,
                            ),
                    ),
                )
                // A reload of a page that has its rows: a switch may have changed since.
                if (relatedFor == movieId) loadRelated(movieId)
                reloadPolicy.complete(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            } finally {
                pushes.end(load)
            }
        }
    }

    /**
     * CE (#332): the extras, collections and "More like this" rows, each from its own request. The
     * page calls this once it has drawn the movie, so these requests never delay it; they are made
     * once per movie, not again on every return to the page.
     */
    fun loadRelated(movieId: ItemId) {
        val movie = _state.value.movie?.takeIf { it.id == movieId } ?: return
        val sections = detailSettings.sections
        // CE (#331): the external ratings, after the first frame like the rows.
        ratingsLoader.load(
            movieId,
            movie.ratingsLookup(),
            rottenTomatoes = sections.criticRating && movie.criticRating == null,
        )
        val request =
            RelatedItemsRequest.forItem(
                    localTrailerCount = movie.localTrailerCount,
                    specialFeatureCount = movie.specialFeatureCount,
                    collections = true,
                )
                .shownIn(sections)
                .within(capabilities.get())
        if (relatedFor == movieId && relatedRequest == request) return
        relatedFor = movieId
        relatedRequest = request
        relatedJob?.cancel()
        // A row whose switch was turned off since the last load goes away.
        _state.update { it.copy(related = it.related.keeping(request)) }
        relatedJob =
            viewModelScope.launchRelatedItems(
                extras = extras,
                itemId = movieId,
                request = request,
            ) { change ->
                _state.update { it.copy(related = change(it.related)) }
            }
    }

    private suspend fun getActors(item: Movie): List<ItemPerson> {
        return withContext(defaultDispatcher) {
            item.people.mergeDuplicateRoles().filter { it.type == PersonKind.ACTOR }
        }
    }

    private suspend fun getDirector(item: Movie): ItemPerson? {
        return withContext(defaultDispatcher) {
            item.people.mergeDuplicateRoles().firstOrNull { it.type == PersonKind.DIRECTOR }
        }
    }

    private suspend fun getWriters(item: Movie): List<ItemPerson> {
        return withContext(defaultDispatcher) {
            item.people.mergeDuplicateRoles().filter { it.type == PersonKind.WRITER }
        }
    }

    /** Marks the movie played or unplayed and updates the page in place (#252), no full load. */
    private fun setPlayed(played: Boolean) {
        viewModelScope.launch {
            try {
                if (played) userData.markAsPlayed(movieId) else userData.markAsUnplayed(movieId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(
                    e,
                    if (played) "Failed to mark as played" else "Failed to unmark as played",
                )
                return@launch
            }
            reloadPolicy.changedHere()
            _state.update { state -> state.copy(movie = state.movie?.copy(played = played)) }
        }
    }

    /** Marks the movie favourite or not and updates the page in place (#252), no full load. */
    private fun setFavorite(favorite: Boolean) {
        viewModelScope.launch {
            try {
                if (favorite) userData.markAsFavorite(movieId)
                else userData.unmarkAsFavorite(movieId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(
                    e,
                    if (favorite) "Failed to mark as favorite" else "Failed to unmark as favorite",
                )
                return@launch
            }
            reloadPolicy.changedHere()
            _state.update { state -> state.copy(movie = state.movie?.copy(favorite = favorite)) }
        }
    }

    fun onAction(action: MovieAction) {
        when (action) {
            is MovieAction.OnRetryClick -> loadMovie(movieId)
            is MovieAction.MarkAsPlayed -> setPlayed(true)
            is MovieAction.UnmarkAsPlayed -> setPlayed(false)
            is MovieAction.MarkAsFavorite -> setFavorite(true)
            is MovieAction.UnmarkAsFavorite -> setFavorite(false)
            else -> Unit
        }
    }
}
