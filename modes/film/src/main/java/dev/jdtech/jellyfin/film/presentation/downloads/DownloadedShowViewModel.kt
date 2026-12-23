package dev.jdtech.jellyfin.film.presentation.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.application.downloads.port.DownloadSources
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.application.server.port.CurrentServerId
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.server.model.AccountKey
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The downloaded episodes of one show, grouped by season, for managing them in one place. */
@HiltViewModel
class DownloadedShowViewModel
@Inject
constructor(
    private val account: CurrentAccount,
    private val downloadQueue: DownloadQueuePort,
    private val downloadDeleter: DownloadDeleter,
    private val downloadList: DownloadList,
    private val currentServer: CurrentServerId,
    private val downloadSources: DownloadSources,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloadedShowState())
    val state = _state.asStateFlow()

    fun loadEpisodes(showId: ItemId) {
        viewModelScope.launch {
            val (episodes, sizes, versions) =
                withContext(Dispatchers.IO) {
                    val userId = account.getUserId()
                    // Episodes with only a `.download` source are still in progress.
                    // CE (#718): the ones the current server downloaded.
                    val episodes =
                        (currentServer.get()?.let {
                                downloadList.downloadedEpisodesOfShow(
                                    AccountKey(it, userId),
                                    showId,
                                )
                            } ?: emptyList())
                            .sortedWith(compareBy({ it.parentIndexNumber }, { it.indexNumber }))
                    // An episode's sources are its local sources, read with it.
                    val sizes = episodes.associate { ep ->
                        ep.id to
                            ep.sources.sumOf { src ->
                                File(src.path).takeIf { it.exists() }?.length() ?: 0L
                            }
                    }
                    // #1294: the version each episode's download took.
                    val versions =
                        currentServer
                            .get()
                            ?.let { downloadSources.sourcesOfSeries(showId, it) }
                            .orEmpty()
                            .downloadedVersions()
                    Triple(episodes, sizes, versions)
                }
            val seasons =
                episodes
                    .groupBy { it.parentIndexNumber }
                    .map { (number, seasonEpisodes) ->
                        DownloadedSeason(
                            number = number,
                            name = seasonEpisodes.first().seasonName,
                            episodes = seasonEpisodes,
                        )
                    }
            _state.emit(
                DownloadedShowState(
                    seasons = seasons,
                    itemSizes = sizes,
                    versions = versions,
                    isLoading = false,
                ),
            )
        }
    }

    fun deleteEpisodes(showId: ItemId, episodes: List<Episode>) {
        downloadDeletionScope.launch {
            for (episode in episodes) {
                downloadQueue.remove(episode.id)
                val source =
                    episode.sources.firstOrNull { it.type == ItemSourceType.LOCAL } ?: continue
                downloadDeleter.deleteItem(episode, source)
            }
            loadEpisodes(showId)
        }
    }
}
