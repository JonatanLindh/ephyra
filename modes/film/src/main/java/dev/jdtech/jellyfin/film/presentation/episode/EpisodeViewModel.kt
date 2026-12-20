package dev.jdtech.jellyfin.film.presentation.episode

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.catalog.service.ReloadPolicy
import dev.jdtech.jellyfin.application.settings.port.DetailPageSettings
import dev.jdtech.jellyfin.application.settings.port.HomeSettings
import dev.jdtech.jellyfin.application.userdata.port.UserDataUpdates
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemPerson
import dev.jdtech.jellyfin.domain.catalog.model.PersonKind
import dev.jdtech.jellyfin.domain.catalog.model.mergeDuplicateRoles
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.port.CurrentServerCapabilities
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.film.presentation.PushesDuringLoad
import dev.jdtech.jellyfin.film.presentation.shownIn
import dev.jdtech.jellyfin.film.presentation.withPushed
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
class EpisodeViewModel
internal constructor(
    private val catalog: ItemCatalog,
    private val userData: UserDataUpdates,
    private val capabilities: CurrentServerCapabilities,
    private val detailSettings: DetailPageSettings,
    private val homeSettings: HomeSettings,
    private val videoMetadataParser: VideoMetadataParser,
    dataChanges: DataChangeEvents = DataChangeEvents(),
    /** CE (#809): where the actors are sorted out; the tests run it on their own dispatcher. */
    private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        catalog: ItemCatalog,
        userData: UserDataUpdates,
        capabilities: CurrentServerCapabilities,
        detailSettings: DetailPageSettings,
        homeSettings: HomeSettings,
        videoMetadataParser: VideoMetadataParser,
        dataChanges: DataChangeEvents = DataChangeEvents(),
    ) : this(
        catalog,
        userData,
        capabilities,
        detailSettings,
        homeSettings,
        videoMetadataParser,
        dataChanges,
        Dispatchers.Default,
    )

    private val _state = MutableStateFlow(EpisodeState())
    val state = _state.asStateFlow()

    private var episodeIdOrNull: ItemId? = null
    private val episodeId: ItemId
        get() = checkNotNull(episodeIdOrNull) { "episodeId is read before it is loaded" }

    private val reloadPolicy = ReloadPolicy(dataChanges)
    private var loadJob: Job? = null
    private val pushes = PushesDuringLoad()

    init {
        // CE (#660): another device's marks and stops, shown in place.
        viewModelScope.launch { dataChanges.userDataPushed.collect(::onUserDataPushed) }
    }

    /**
     * CE (#660): copies the pushed values into the episode on screen. A push for other items, or
     * with the values the page already shows, changes nothing.
     */
    private fun onUserDataPushed(items: Map<ItemId, PushedUserData>) {
        pushes.keep(items)
        _state.update { state ->
            val episode = state.episode ?: return@update state
            val updated = episode.withPushed(items[episode.id].shownIn(detailSettings.sections))
            if (updated === episode) state else state.copy(episode = updated)
        }
    }

    /** Whether coming back to the screen needs a load (#251), see [ReloadPolicy]. */
    fun shouldReload(episodeId: ItemId, stopEventFollows: Boolean = false): Boolean =
        episodeIdOrNull == null ||
            this.episodeId != episodeId ||
            reloadPolicy.shouldReload(stopEventFollows)

    fun loadEpisode(episodeId: ItemId) {
        episodeIdOrNull = episodeId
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
                // The preference doesn't depend on the episode, so it is read while it loads.
                val (loaded, displayCastAndCrew, useEpisodeImages) =
                    coroutineScope {
                        val episodeAsync = async { catalog.getEpisode(episodeId) }
                        val castAsync = async { detailSettings.castAndCrew }
                        val imagesAsync = async { homeSettings.episodeImages }
                        Triple(episodeAsync.await(), castAsync.await(), imagesAsync.await())
                    }
                // CE (#660): the pushes that came while it loaded are newer than the episode read.
                val episode = loaded.withPushed(pushes.since(load)[episodeId])
                val videoMetadata =
                    episode.sources.firstOrNull()?.let { videoMetadataParser.parse(it) }
                val actors = if (displayCastAndCrew) getActors(episode) else emptyList()
                _state.emit(
                    _state.value.copy(
                        // CE (#660): again, for the pushes that came during the work above.
                        episode =
                            episode
                                .withPushed(pushes.since(load)[episodeId])
                                .shownIn(detailSettings.sections),
                        videoMetadata = videoMetadata,
                        actors = actors,
                        useEpisodeImages = useEpisodeImages,
                    ),
                )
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

    private suspend fun getActors(item: Episode): List<ItemPerson> {
        return withContext(defaultDispatcher) {
            item.people.mergeDuplicateRoles().filter { it.type == PersonKind.ACTOR }
        }
    }

    /** Marks the episode played or unplayed and updates the page in place (#252), no full load. */
    private fun setPlayed(played: Boolean) {
        viewModelScope.launch {
            try {
                if (played) userData.markAsPlayed(episodeId) else userData.markAsUnplayed(episodeId)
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
            _state.update { state -> state.copy(episode = state.episode?.copy(played = played)) }
        }
    }

    /** Marks the episode favourite or not and updates the page in place (#252), no full load. */
    private fun setFavorite(favorite: Boolean) {
        viewModelScope.launch {
            try {
                if (favorite) userData.markAsFavorite(episodeId)
                else userData.unmarkAsFavorite(episodeId)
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
            _state.update { state ->
                state.copy(episode = state.episode?.copy(favorite = favorite))
            }
        }
    }

    fun onAction(action: EpisodeAction) {
        when (action) {
            is EpisodeAction.OnRetryClick -> loadEpisode(episodeId)
            is EpisodeAction.MarkAsPlayed -> setPlayed(true)
            is EpisodeAction.UnmarkAsPlayed -> setPlayed(false)
            is EpisodeAction.MarkAsFavorite -> setFavorite(true)
            is EpisodeAction.UnmarkAsFavorite -> setFavorite(false)
            else -> Unit
        }
    }
}
