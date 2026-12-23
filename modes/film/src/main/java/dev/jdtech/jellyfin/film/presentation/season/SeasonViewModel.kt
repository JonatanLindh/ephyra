package dev.jdtech.jellyfin.film.presentation.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.catalog.service.DataChangeEvents
import dev.jdtech.jellyfin.application.catalog.service.ReloadPolicy
import dev.jdtech.jellyfin.application.catalog.service.serverOrStoredList
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadEntry
import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.application.userdata.port.UserDataUpdates
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.EpisodeField
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.isDownloaded
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.domain.server.port.CurrentServerCapabilities
import dev.jdtech.jellyfin.domain.userdata.port.PushedUserData
import dev.jdtech.jellyfin.film.presentation.DownloadPrompt
import dev.jdtech.jellyfin.film.presentation.EpisodeDownloadPrompts
import dev.jdtech.jellyfin.film.presentation.PushesDuringLoad
import dev.jdtech.jellyfin.film.presentation.askQualityWith
import dev.jdtech.jellyfin.film.presentation.downloads.downloadDeletionScope
import dev.jdtech.jellyfin.film.presentation.enqueueAnswer
import dev.jdtech.jellyfin.film.presentation.inFlightIds
import dev.jdtech.jellyfin.film.presentation.selectEpisodesToDownload
import dev.jdtech.jellyfin.film.presentation.withPushed
import dev.jdtech.jellyfin.utils.TimberFallbackLog
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

internal val seasonEpisodeFields =
    setOf(EpisodeField.OVERVIEW, EpisodeField.CAN_DOWNLOAD, EpisodeField.TRICKPLAY)

@HiltViewModel
class SeasonViewModel
@Inject
constructor(
    private val catalog: ItemCatalog,
    private val userData: UserDataUpdates,
    private val capabilities: CurrentServerCapabilities,
    private val downloadDeleter: DownloadDeleter,
    private val downloadQueue: DownloadQueuePort,
    dataChanges: DataChangeEvents = DataChangeEvents(),
) : ViewModel() {
    private val _state = MutableStateFlow(SeasonState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<SeasonEvent>()
    val events = eventsChannel.receiveAsFlow()

    private var seasonIdOrNull: ItemId? = null
    private val seasonId: ItemId
        get() = checkNotNull(seasonIdOrNull) { "seasonId is read before it is loaded" }

    private var downloadsOnly: Boolean = false
    private var includeSeriesSeasons: Boolean = false

    private var wasBusy = false
    private val reloadPolicy = ReloadPolicy(dataChanges)
    private var loadJob: Job? = null
    private val pushes = PushesDuringLoad()
    // CE (#660): the pushes that come while the episodes are read again after an own mark.
    private val pushesDuringReread = PushesDuringLoad()

    /** Whether coming back to the page needs a load (#251), see [ReloadPolicy]. */
    fun shouldReload(
        seasonId: ItemId,
        downloadsOnly: Boolean = this.downloadsOnly,
        stopEventFollows: Boolean = false,
    ): Boolean =
        seasonIdOrNull == null ||
            this.seasonId != seasonId ||
            this.downloadsOnly != downloadsOnly ||
            reloadPolicy.shouldReload(stopEventFollows)

    init {
        // Observe queue entries and merge into per-episode progress map.
        viewModelScope.launch {
            downloadQueue.queueEntries
                // Only this season's entries matter, and only their id, state and progress:
                // the queue also re-emits for other downloads and for speed changes.
                .map { entries ->
                    val ids = _state.value.episodes.mapTo(HashSet()) { it.id }
                    entries.filter { it.id in ids }
                }
                .distinctUntilChanged { old, new ->
                    old.size == new.size &&
                        old.indices.all {
                            old[it].id == new[it].id &&
                                old[it].stage == new[it].stage &&
                                old[it].progress == new[it].progress
                        }
                }
                .collect { entries ->
                    val episodes = _state.value.episodes
                    if (episodes.isEmpty()) return@collect
                    val progressMap = episodeDownloadProgressOf(episodes, entries)
                    if (progressMap != _state.value.episodeDownloadProgress) {
                        _state.update { it.copy(episodeDownloadProgress = progressMap) }
                    }
                    // Refresh season data once all of this season's downloads have settled,
                    // so episode.sources gets the new LOCAL entry. Firing per-episode would
                    // cause N network roundtrips.
                    val episodeIds = episodes.map { it.id }.toSet()
                    val isBusy = entries.any {
                        it.id in episodeIds &&
                            (it.stage == DownloadStageView.RUNNING ||
                                it.stage == DownloadStageView.QUEUED ||
                                it.stage == DownloadStageView.WAITING_FOR_NETWORK)
                    }
                    if (isBusy) {
                        wasBusy = true
                    } else if (wasBusy && seasonIdOrNull != null) {
                        wasBusy = false
                        loadSeason(seasonId)
                    }
                }
        }
        // CE (#660): another device's marks and stops, shown in place.
        viewModelScope.launch { dataChanges.userDataPushed.collect(::onUserDataPushed) }
    }

    /**
     * CE (#660): copies the pushed values into the season, its episode cards and the series'
     * seasons, in place: same ids, same order. The server sends the season along with an episode
     * that changed. A changed card marks the page stale, as what the server counts for the season
     * may have changed with it; a push for other items, or with the values the page already shows,
     * changes nothing.
     */
    private fun onUserDataPushed(items: Map<ItemId, PushedUserData>) {
        pushes.keep(items)
        pushesDuringReread.keep(items)
        val state = _state.value
        val season = state.season?.let { it.withPushed(items[it.id]) }
        val episodes = state.episodes.withPushed(items)
        val seriesSeasons = state.seriesSeasons.withPushed(items)
        if (
            season === state.season &&
                episodes === state.episodes &&
                seriesSeasons === state.seriesSeasons
        ) {
            return
        }
        if (episodes !== state.episodes && !pushes.awaitingResult) reloadPolicy.invalidate()
        _state.value =
            state.copy(season = season, episodes = episodes, seriesSeasons = seriesSeasons)
    }

    /**
     * @param includeSeriesSeasons also load the other seasons of the series into
     *   [SeasonState.seriesSeasons], so TV can switch season on the same page.
     * @param seriesId the season's series, when the caller knows it. Then the season, its episodes
     *   and the series' seasons are all requested at once (#252). Without it, the series is taken
     *   from the season already on screen, or else from the season once it has loaded.
     * @return the load, so a caller can wait for it (the TV season page on wake, CE #660).
     */
    fun loadSeason(
        seasonId: ItemId,
        downloadsOnly: Boolean = this.downloadsOnly,
        includeSeriesSeasons: Boolean = this.includeSeriesSeasons,
        seriesId: ItemId? = null,
    ): Job {
        seasonIdOrNull = seasonId
        this.downloadsOnly = downloadsOnly
        this.includeSeriesSeasons = includeSeriesSeasons
        loadJob?.cancel()
        val job = viewModelScope.launch {
            val token = reloadPolicy.begin()
            val load = pushes.begin()
            val previous = _state.value
            // #769: read on every load, as the server may have changed since.
            _state.emit(
                previous.copy(
                    error = null,
                    isLoading = true,
                    cappedDownloads = capabilities.get().cappedDownloadTranscode,
                ),
            )
            // Another season of the same series (TV season chips) shares the series id.
            val knownSeriesId =
                seriesId
                    ?: previous.season?.takeIf { it.id == seasonId }?.seriesId
                    ?: previous.seriesSeasons.firstOrNull { it.id == seasonId }?.seriesId
            // While another season loads, the old one stays on screen with its episodes, so the
            // new season only shows early when nothing or the same season is on screen.
            val showSeasonEarly = previous.season == null || previous.season.id == seasonId
            try {
                // coroutineScope { } is required: without it a failure inside an async { }
                // child goes straight to viewModelScope and crashes the app, past this
                // try/catch (see HomeViewModel.loadData).
                coroutineScope {
                    val seasonAsync = async {
                        catalog.getSeason(seasonId).also { season ->
                            if (showSeasonEarly) {
                                val pushed = season.withPushed(pushes.since(load)[seasonId])
                                _state.update { it.copy(season = pushed) }
                            }
                        }
                    }
                    val resolvedSeriesId = knownSeriesId ?: seasonAsync.await().seriesId
                    // CE (#281): with downloads in this season, an unreachable server is no
                    // error: the page lists the downloaded episodes, as the Downloads tab does.
                    val episodesAsync = async {
                        val stored =
                            catalog.getEpisodes(
                                seriesId = resolvedSeriesId,
                                seasonId = seasonId,
                                offline = true,
                            )
                        val episodes =
                            if (downloadsOnly) stored
                            else
                                serverOrStoredList(stored, log = TimberFallbackLog) {
                                    catalog.getEpisodes(
                                        seriesId = resolvedSeriesId,
                                        seasonId = seasonId,
                                        fields = seasonEpisodeFields,
                                    )
                                }
                        // The fallback hands back the stored list itself.
                        episodes to (downloadsOnly || episodes === stored)
                    }
                    val seriesSeasonsAsync = async {
                        if (!includeSeriesSeasons) {
                            emptyList()
                        } else {
                            val stored = catalog.getSeasons(resolvedSeriesId, offline = true)
                            if (downloadsOnly) stored
                            else
                                serverOrStoredList(stored, log = TimberFallbackLog) {
                                    catalog.getSeasons(resolvedSeriesId)
                                }
                        }
                    }
                    val season = seasonAsync.await()
                    val (episodes, storedOnly) = episodesAsync.await()
                    val seriesSeasons = seriesSeasonsAsync.await()
                    // CE (#660): the pushes that came while it loaded are newer than these reads.
                    val pushed = pushes.since(load)
                    val shownEpisodes = episodes.withPushed(pushed)
                    pushes.shown(load)
                    // When they changed what this load read, the season's own values may be out
                    // of date: the page stays stale after this load. The echo of an own change
                    // matches the read and leaves it fresh.
                    if (shownEpisodes !== episodes) reloadPolicy.invalidate()
                    _state.emit(
                        _state.value.copy(
                            season = season.withPushed(pushed[seasonId]),
                            episodes = shownEpisodes,
                            storedOnly = storedOnly,
                            seriesSeasons = seriesSeasons.withPushed(pushed),
                            episodeDownloadProgress =
                                episodeDownloadProgressOf(
                                    episodes,
                                    downloadQueue.queueEntries.value,
                                ),
                            isLoading = false,
                        ),
                    )
                }
                reloadPolicy.complete(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e, isLoading = false))
            } finally {
                pushes.end(load)
            }
        }
        loadJob = job
        return job
    }

    /**
     * Marks the season played or unplayed and updates the season in place (#252) instead of loading
     * the page again. Only the episodes are fetched again: the server marks them too, so their
     * state has to come from the repository. CE (#660): that read is newer than the server's echo
     * of the mark, so the page is fresh after it and the echo costs no load on return.
     */
    private fun setPlayed(played: Boolean) {
        viewModelScope.launch {
            try {
                if (played) userData.markAsPlayed(seasonId) else userData.markAsUnplayed(seasonId)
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
            _state.update { state -> state.copy(season = state.season?.copy(played = played)) }
            val seriesId =
                _state.value.season?.takeIf { it.id == seasonId }?.seriesId ?: return@launch
            val reread = pushesDuringReread.begin()
            try {
                val read =
                    catalog.getEpisodes(
                        seriesId = seriesId,
                        seasonId = seasonId,
                        fields = seasonEpisodeFields,
                        offline = downloadsOnly,
                    )
                // CE (#660): a push that came during the read is newer than it. The page is fresh
                // only when the read already holds every such push (the echo of the mark does).
                val episodes = read.withPushed(pushesDuringReread.since(reread))
                _state.update { state ->
                    state.copy(
                        episodes = episodes,
                        episodeDownloadProgress =
                            episodeDownloadProgressOf(episodes, downloadQueue.queueEntries.value),
                    )
                }
                if (episodes === read) reloadPolicy.refreshedHere()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to refresh the season's episodes")
            } finally {
                pushesDuringReread.end(reread)
            }
        }
    }

    /** Marks the season favourite or not and updates the page in place (#252). */
    private fun setFavorite(favorite: Boolean) {
        viewModelScope.launch {
            try {
                if (favorite) userData.markAsFavorite(seasonId)
                else userData.unmarkAsFavorite(seasonId)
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
            _state.update { state -> state.copy(season = state.season?.copy(favorite = favorite)) }
        }
    }

    /** CE (#636): the questions of a download, see [EpisodeDownloadPrompts]. */
    private val downloadPrompts = EpisodeDownloadPrompts()

    /** CE (#636): the open question of a download (which episodes, then the quality), or null. */
    val downloadPrompt: StateFlow<DownloadPrompt?> = downloadPrompts.prompt

    /** CE (#636): the answer to [DownloadPrompt.Episodes]. */
    fun chooseEpisodes(unwatchedOnly: Boolean) {
        downloadPrompts.chooseEpisodes(unwatchedOnly)
        viewModelScope.launch(Dispatchers.IO) { downloadPrompts.askQualityWith(catalog) }
    }

    /** CE (#636): the answer to [DownloadPrompt.Quality], which starts the download. */
    fun chooseQuality(maxBitrate: Int?, sourceId: MediaSourceId? = null) {
        val answer = downloadPrompts.chooseQuality(maxBitrate, sourceId) ?: return
        viewModelScope.launch(Dispatchers.IO) { enqueue(answer) }
    }

    /** CE (#636): the open question was cancelled, so nothing is downloaded. */
    fun dismissDownloadPrompt() = downloadPrompts.dismiss()

    /**
     * CE (#636): asks the questions of a download of [episodes], or, when every one of them is
     * downloaded or in flight already, says so at once without asking anything.
     */
    private suspend fun startDownload(episodes: List<Episode>) {
        val inFlightIds = downloadQueue.inFlightIds()
        if (selectEpisodesToDownload(episodes, inFlightIds).toQueue.isEmpty()) {
            enqueue(EpisodeDownloadPrompts.Answer(episodes, null, unwatchedOnly = false))
        } else {
            // A tap while a question is open starts nothing, also no second read.
            if (downloadPrompts.start(episodes, inFlightIds)) {
                downloadPrompts.askQualityWith(catalog)
            }
        }
    }

    fun downloadSeason() {
        viewModelScope.launch(Dispatchers.IO) { startDownload(_state.value.episodes) }
    }

    private suspend fun enqueue(answer: EpisodeDownloadPrompts.Answer) {
        // An episode already enqueued (pending/downloading/paused) is "in progress" from the
        // user's perspective, so it counts as skipped rather than being enqueued again.
        val (toQueue, skipped) =
            selectEpisodesToDownload(
                answer.episodes,
                downloadQueue.inFlightIds(),
                answer.unwatchedOnly,
            )

        if (toQueue.isEmpty()) {
            eventsChannel.send(SeasonEvent.DownloadResult(0, skipped, 0))
            return
        }

        downloadQueue.enqueueAnswer(toQueue, answer) { catalog.getEpisode(it.id).sources }
        eventsChannel.send(
            SeasonEvent.DownloadResult(started = toQueue.size, skipped = skipped, failed = 0),
        )
    }

    fun deleteSeasonDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            for (episode in _state.value.episodes) {
                downloadQueue.remove(episode.id)
                val localSource = episode.sources.firstOrNull { it.type == ItemSourceType.LOCAL }
                if (localSource != null) {
                    downloadDeleter.deleteItem(item = episode, source = localSource)
                }
            }
            loadSeason(seasonId)
        }
    }

    fun onAction(action: SeasonAction) {
        when (action) {
            is SeasonAction.OnRetryClick -> loadSeason(seasonId)
            is SeasonAction.MarkAsPlayed -> setPlayed(true)
            is SeasonAction.UnmarkAsPlayed -> setPlayed(false)
            is SeasonAction.MarkAsFavorite -> setFavorite(true)
            is SeasonAction.UnmarkAsFavorite -> setFavorite(false)
            is SeasonAction.DownloadEpisode -> {
                viewModelScope.launch(Dispatchers.IO) {
                    val episode = action.episode
                    if (episode is Episode) {
                        downloadQueue.enqueue(episode, action.maxBitrate)
                    }
                }
            }
            is SeasonAction.DeleteEpisodeDownload -> {
                downloadDeletionScope.launch {
                    val item = action.episode
                    downloadQueue.remove(item.id)
                    val localSource = item.sources.firstOrNull { it.type == ItemSourceType.LOCAL }
                    if (localSource != null) {
                        downloadDeleter.deleteItem(item = item, source = localSource)
                    }
                    loadSeason(seasonId)
                }
            }
            is SeasonAction.RetryEpisodeDownload -> downloadQueue.retry(action.episode.id)
            else -> Unit
        }
    }

    override fun onCleared() {
        super.onCleared()
        eventsChannel.close()
    }
}

/**
 * What a season's episode list shows of each episode's download (#970, ADR 0003 step 7): the view
 * of its stage in the queue, or finished when it is downloaded and not in the queue. A queued
 * download shows no progress, nor does a failed one.
 */
internal fun episodeDownloadProgressOf(
    episodes: List<Episode>,
    entries: List<DownloadEntry>,
): Map<ItemId, DownloadProgress> {
    val byId = entries.associateBy { it.id }
    return episodes.associate { episode ->
        val entry = byId[episode.id]
        val progress =
            when (entry?.stage) {
                DownloadStageView.RUNNING,
                DownloadStageView.PAUSED ->
                    DownloadProgress(stage = entry.stage, progress = entry.progress / 100f)
                DownloadStageView.QUEUED,
                DownloadStageView.WAITING_FOR_NETWORK,
                DownloadStageView.FAILED -> DownloadProgress(stage = entry.stage)
                DownloadStageView.FINISHED ->
                    DownloadProgress(stage = DownloadStageView.FINISHED, progress = 1f)
                null ->
                    if (episode.isDownloaded())
                        DownloadProgress(stage = DownloadStageView.FINISHED, progress = 1f)
                    else DownloadProgress()
            }
        episode.id to progress
    }
}
