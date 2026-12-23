package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadSettings
import dev.jdtech.jellyfin.application.downloads.port.DownloadSources
import dev.jdtech.jellyfin.application.downloads.port.DownloadUserData
import dev.jdtech.jellyfin.application.downloads.port.Downloader
import dev.jdtech.jellyfin.application.downloads.port.SmartDownloadChecker
import dev.jdtech.jellyfin.application.downloads.service.DownloadQueue
import dev.jdtech.jellyfin.application.downloads.service.nearestEarlier
import dev.jdtech.jellyfin.application.downloads.service.versionToRepeat
import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.application.server.port.CurrentServerId
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.EpisodeField
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFiles
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * Smart Downloads: keeps a few unwatched episodes of a series you are watching downloaded, and
 * removes the ones Smart Downloads queued itself once you have watched them. What to queue and
 * remove is decided by [planSmartDownloads]; this class gathers its input and carries it out.
 *
 * It runs after playback stops and after the sync that pushes offline progress, so episodes watched
 * offline or on another device are covered too.
 */
@Singleton
class SmartDownloads
@Inject
constructor(
    private val downloadQueue: DownloadQueue,
    private val downloader: Downloader,
    private val settings: DownloadSettings,
    private val currentServerId: CurrentServerId,
    private val downloadList: DownloadList,
    private val downloadSources: DownloadSources,
    private val downloadUserData: DownloadUserData,
    private val catalog: Provider<ItemCatalog>,
    private val account: Provider<CurrentAccount>,
    private val networkConnectivity: NetworkConnectivity,
    private val playbackEvents: PlaybackEvents,
) : SmartDownloadChecker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var started = false

    /** Starts reacting to playback stopping. Safe to call more than once. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            playbackEvents.stopped.collect { itemId ->
                try {
                    onPlaybackStopped(itemId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(
                        e,
                        "Smart Downloads: failed to handle the stop of ${itemId.asString()}",
                    )
                }
            }
        }
    }

    private suspend fun onPlaybackStopped(itemId: ItemId) {
        if (!isActive()) return
        val episode = catalog.get().getItem(itemId) as? Episode ?: return
        check(episode.seriesId, finishedRecently = episode.played)
    }

    /** Runs [check] for every series that has a completed download. */
    override suspend fun checkAll() {
        if (!isActive()) return
        // CE (#718): the current server's series; another server's downloads are not its to manage.
        val serverId = currentServerId.get() ?: return
        for (seriesId in downloadList.seriesIdsWithCompletedDownloads(serverId)) {
            check(seriesId, finishedRecently = false)
        }
    }

    /**
     * Tops up [seriesId] and removes what has been watched.
     *
     * @param finishedRecently whether an episode of the series was just finished, which is what
     *   makes a series count as being watched.
     */
    suspend fun check(seriesId: ItemId, finishedRecently: Boolean) {
        if (!isActive()) return
        mutex.withLock {
            try {
                run(seriesId, finishedRecently)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Smart Downloads: check failed for series ${seriesId.asString()}")
            }
        }
    }

    /** Smart Downloads needs the server to say what is watched, so it never runs offline. */
    private fun isActive(): Boolean = settings.smartDownloads && networkConnectivity.isOnline()

    private suspend fun run(seriesId: ItemId, finishedRecently: Boolean) {
        // Smart Downloads that was already on before the moment was recorded: only what is watched
        // from now on may be removed.
        var since = settings.smartDownloadsSince
        if (since == 0L) {
            since = System.currentTimeMillis()
            settings.smartDownloadsSince = since
        }

        val catalog = this.catalog.get()
        val userId = account.get().getUserId()
        val episodes =
            catalog.getSeasons(seriesId).flatMap { season ->
                // Without CanDownload every episode reads as not downloadable; Trickplay keeps
                // Smart Downloads from having to re-fetch each episode to get its trickplay layout.
                catalog.getEpisodes(
                    seriesId,
                    season.id,
                    fields = setOf(EpisodeField.CAN_DOWNLOAD, EpisodeField.TRICKPLAY),
                )
            }

        // The server decides what counts as watched, so wait until our own progress has reached
        // it. The sync that pushes it runs a check afterwards.
        if (episodes.any { downloadUserData.hasUserDataToBeSynced(userId, it.id) }) {
            Timber.d(
                "Smart Downloads: unsynced progress for series ${seriesId.asString()}, waiting",
            )
            return
        }

        // CE (#718): only this server's downloads count as downloaded here.
        val serverId = currentServerId.get() ?: return
        val sourcesByEpisode = episodes.associate { episode ->
            episode.id to
                downloadSources.sourcesOfServer(episode.id, serverId).filter {
                    it.type == ItemSourceType.LOCAL
                }
        }
        val completed =
            sourcesByEpisode
                .mapValues { (_, sources) -> sources.filter { !DownloadFiles.isPartial(it.path) } }
                .filterValues { it.isNotEmpty() }
        val downloads = completed.mapValues { (_, sources) ->
            SmartDownload(
                downloadedAt = sources.first().downloadedAt,
                smartQueued = sources.first().smartQueued,
            )
        }
        val inFlightIds =
            downloadQueue.entries.value.filter { it.stage.isWork }.map { it.id }.toSet()

        val plan =
            planSmartDownloads(
                episodes = episodes,
                downloads = downloads,
                inFlightIds = inFlightIds,
                keepReady = settings.smartDownloadsKeepReady.coerceAtLeast(1),
                since = since,
                finishedRecently = finishedRecently,
                playingItemId = playbackEvents.playingItemId.value,
                queuedDownloadIds = playbackEvents.queuedDownloadIds.value,
            )

        Timber.d(
            "Smart Downloads: series ${seriesId.asString()}, queue ${plan.toQueue.map { it.describe() }}, remove ${plan.toDelete.map { it.describe() }}",
        )

        val first = plan.toQueue.firstOrNull()
        val stored = sourcesByEpisode.values.flatten()
        val earlier = stored.nearestEarlier()
        val removing = plan.toDelete.map { it.id }.toSet()
        // #1294: the downloader has the next episode follow the series' downloads, and looks when
        // that download starts. When this pass removes every one of them, nothing is left to
        // follow: the first episode to queue then names the version most like the nearest, read
        // before anything is removed. When that cannot be read, the nearest download is kept for
        // this pass, so that the next episode can still follow it.
        var kept: ItemId? = null
        val named =
            if (first != null && earlier != null && stored.all { it.itemId in removing }) {
                try {
                    val versions = catalog.getEpisode(first.id).sources
                    versionToRepeat(earlier) { versions }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Smart Downloads: no versions of ${first.describe()}")
                    kept = earlier.itemId
                    null
                }
            } else {
                null
            }

        for (episode in plan.toDelete) {
            if (episode.id == kept) continue
            // The player may have opened or queued it since the plan was made.
            if (playbackEvents.holdsDownload(episode.id)) continue
            val source = completed[episode.id]?.firstOrNull() ?: continue
            val itemSource = downloadSources.itemSource(source)
            if (playbackEvents.holdsDownload(episode.id)) continue
            Timber.i("Smart Downloads: removing watched ${episode.describe()}")
            downloader.deleteItem(episode, itemSource)
        }

        val maxBitrate = earlier?.downloadMaxBitrate
        for (episode in plan.toQueue) {
            Timber.i("Smart Downloads: queueing ${episode.describe()}")
            val sourceId = named.takeIf { episode.id == first?.id }
            downloadQueue.enqueue(episode, maxBitrate, smartQueued = true, sourceId = sourceId)
        }
    }

    private fun Episode.describe() = "$seriesName S%02dE%02d".format(parentIndexNumber, indexNumber)
}
