package dev.jdtech.jellyfin.film.presentation.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemLists
import dev.jdtech.jellyfin.application.device.port.StorageVolumes
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadEntry
import dev.jdtech.jellyfin.application.downloads.port.DownloadList
import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.application.downloads.port.DownloadSettings
import dev.jdtech.jellyfin.application.downloads.port.DownloadSources
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.application.server.port.CurrentServerId
import dev.jdtech.jellyfin.core.Constants
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFiles
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.domain.downloads.model.isWork
import dev.jdtech.jellyfin.domain.server.model.AccountKey
import dev.jdtech.jellyfin.film.presentation.movieSection
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.utils.toUiText
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Deletes run here instead of in viewModelScope: an Undo snackbar commits its delete when the
 * screen goes away, which can be just as the ViewModel is cleared.
 */
internal val downloadDeletionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@HiltViewModel
class DownloadsViewModel
internal constructor(
    private val storage: StorageVolumes,
    private val lists: ItemLists,
    private val account: CurrentAccount,
    private val currentServer: CurrentServerId,
    private val downloadSettings: DownloadSettings,
    private val downloadQueue: DownloadQueuePort,
    private val downloadDeleter: DownloadDeleter,
    private val downloadList: DownloadList,
    private val downloadSources: DownloadSources,
    /**
     * CE (#921): where the reads, the sorting and the storage walk run; the tests run them on their
     * own dispatcher, so no load outlives its test.
     */
    private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    @Inject
    constructor(
        storage: StorageVolumes,
        lists: ItemLists,
        account: CurrentAccount,
        currentServer: CurrentServerId,
        downloadSettings: DownloadSettings,
        downloadQueue: DownloadQueuePort,
        downloadDeleter: DownloadDeleter,
        downloadList: DownloadList,
        downloadSources: DownloadSources,
    ) : this(
        storage,
        lists,
        account,
        currentServer,
        downloadSettings,
        downloadQueue,
        downloadDeleter,
        downloadList,
        downloadSources,
        Dispatchers.IO,
    )

    private val _state = MutableStateFlow(DownloadsState())
    val state = _state.asStateFlow()

    private var wasBusy = false

    /** The load in flight; a new load cancels it so two never run side by side. */
    private var loadJob: Job? = null

    /** Pending debounced reload requested by the queue. */
    private var reloadJob: Job? = null

    /** What the last load read, kept so a sort change can re-sort without reading again. */
    private var loaded: LoadedLibrary? = null

    /** Result of the last directory walk, reused until downloads change. */
    private var cachedWalk: StorageWalk? = null

    /** Set when a download finished or was deleted, so the next load walks the directories. */
    @Volatile private var storageDirty = true

    /** Completed queue entries already scheduled to move into the library. */
    private val handledCompletions = mutableSetOf<ItemId>()

    /** Exponential moving average of each active download's transfer rate. */
    private val speedAverages = mutableMapOf<ItemId, Double>()

    /** CE (#866): the user the last load started for. */
    private var loadingFor: UserId? = null

    /** CE (#866): the user the client acts for now. */
    private fun sessionUser(): UserId? = runCatching { account.getUserId() }.getOrNull()

    /** The screen's first ON_RESUME comes right after [init]'s load, so it doesn't load again. */
    private var skipNextResume = true

    /** Called on each ON_RESUME of the screen: refreshes the list when the user returns to it. */
    fun onScreenResumed() {
        if (skipNextResume) {
            skipNextResume = false
            return
        }
        loadItems()
    }

    init {
        // Load at once rather than on the screen's first ON_RESUME, which only comes after the
        // navigation transition (#256: ~200 ms later on a phone).
        loadItems()

        // Observe queue entries -> queueItems
        viewModelScope.launch {
            downloadQueue.queueEntries.collect { entries ->
                val items = entries.map { it.toActiveDownload() }
                // Rows only change when something they show changes, so an unchanged
                // list does not need to reach the screen.
                _state.update { if (it.queueItems == items) it else it.copy(queueItems = items) }

                // Finished downloads move into the library on their own: reload so they
                // show up there, and drop the queue entry once its row has had a moment
                // to show the check mark.
                handledCompletions.retainAll(entries.map { it.id }.toSet())
                val newlyCompleted = entries.filter {
                    it.stage == DownloadStageView.FINISHED && handledCompletions.add(it.id)
                }
                if (newlyCompleted.isNotEmpty()) {
                    storageDirty = true
                    scheduleReload()
                    viewModelScope.launch {
                        delay(COMPLETED_LINGER_MS)
                        newlyCompleted.forEach { downloadQueue.remove(it.id) }
                    }
                }
                // When downloads finish (busy -> not busy), reload sections so newly
                // completed items appear and removed shows disappear. The pump now
                // finalizes downloads (rename + DB update) before flipping to
                // Completed, so a single reload is enough — no race window.
                val isBusy = entries.any { it.stage.isWork }
                if (isBusy) {
                    wasBusy = true
                } else if (wasBusy) {
                    wasBusy = false
                    storageDirty = true
                    scheduleReload()
                }
            }
        }
    }

    /**
     * Reload requested by the queue. A completion and the busy-to-idle transition arrive together,
     * so wait a moment and run one load for both.
     */
    private fun scheduleReload() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            delay(RELOAD_DEBOUNCE_MS)
            loadItems()
        }
    }

    fun loadItems() {
        loadJob?.cancel()
        // CE (#866): the screen stays on its stack across a user switch. The items it shows carry
        // the previous user's played state and progress, so they go at once, and the new user's
        // load shows that it runs. What was read for the previous user is not sorted again.
        val user = sessionUser()
        if (user != null && loadingFor != null && user != loadingFor) {
            loaded = null
            _state.update {
                it.copy(sections = emptyList(), isLoading = true, error = null, userId = user)
            }
        }
        // A load while no one is signed in keeps the last user, or the next switch goes unseen.
        if (user != null) loadingFor = user
        loadJob = viewModelScope.launch {
            // Only the very first load shows the spinner; later ones refresh in place.
            _state.update { it.copy(isLoading = loaded == null, error = null) }
            try {
                reconcileStuckDownloads()
                val library = readLibrary()
                loaded = library
                val sections =
                    withContext(ioDispatcher) { buildSections(library, _state.value.sortOrder) }
                _state.update { it.withLibrary(library, sections).copy(userId = user) }

                // The directory walk is the slow part, so the list goes out first.
                val storageInfo = calculateStorageInfo(library.sizeSignature)
                _state.update {
                    it.copy(
                        storageUsedBytes = storageInfo.usedBytes,
                        storageFreeBytes = storageInfo.freeBytes,
                        storageTotalBytes = storageInfo.totalBytes,
                        storageIsExternal = storageInfo.isExternal,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, error = e) }
            }
        }
    }

    private fun DownloadsState.withLibrary(
        library: LoadedLibrary,
        sections: List<CollectionSection>,
    ): DownloadsState {
        fun sectionBytes(id: Int) =
            sections.firstOrNull { it.id == id }?.items?.sumOf { library.itemSizes[it.id] ?: 0L }
                ?: 0L
        return copy(
            isLoading = false,
            sections = sections,
            itemSizes = library.itemSizes,
            versions = library.versions,
            episodeCounts = library.episodeCounts,
            sectionBytes = sections.associate { it.id to sectionBytes(it.id) },
        )
    }

    /**
     * Self-heal pass: any source still tagged `.download` in the DB whose final file is already on
     * disk gets fixed up. This rescues items left stuck by older buggy builds, missed broadcasts,
     * or process death between rename and DB write — without it, those items would never appear in
     * the Library tab again, even after restart.
     */
    private suspend fun reconcileStuckDownloads() =
        withContext(ioDispatcher) {
            for (src in downloadSources.activeDownloadSources()) {
                val finalPath = DownloadFiles.finalPath(src.path)
                val finalFile = File(finalPath)
                if (finalFile.exists() && finalFile.length() > 0) {
                    downloadSources.setSourceDownloaded(
                        src.id,
                        finalPath,
                        System.currentTimeMillis(),
                    )
                    File(src.path).takeIf { it.exists() }?.delete()
                }
            }
        }

    fun cancelDownload(activeDownload: ActiveDownload) {
        downloadQueue.remove(activeDownload.item.id)
    }

    fun dismissCompletedDownload(activeDownload: ActiveDownload) {
        // Removing the queue entry emits a new queueItems list via the observer;
        // no need to reload completed sections (the completed item was already
        // present in sections once it finished downloading).
        downloadQueue.remove(activeDownload.item.id)
    }

    fun retryDownload(activeDownload: ActiveDownload) {
        downloadQueue.retry(activeDownload.item.id)
    }

    fun setSortOrder(order: DownloadSortOrder) {
        _state.update { it.copy(sortOrder = order) }
        val library = loaded
        if (library == null) {
            // Nothing read yet; the load in progress or the first one picks up the order.
            return
        }
        viewModelScope.launch {
            val sections = withContext(ioDispatcher) { buildSections(library, order) }
            // CE (#866): not when a switch or a newer load replaced what was sorted.
            _state.update { if (loaded === library) it.withLibrary(library, sections) else it }
        }
    }

    fun deleteDownloadedItem(item: Item) = deleteDownloadedItems(listOf(item))

    fun deleteDownloadedItems(items: List<Item>) {
        downloadDeletionScope.launch {
            for (item in items) {
                if (item is Show) {
                    val userId = account.getUserId()
                    // CE (#718): this server's episodes; another server's of the same show stay.
                    val serverId = currentServer.get() ?: continue
                    downloadList.episodesOfShow(AccountKey(serverId, userId), item.id).collect {
                        deleteLocalCopy(it)
                    }
                } else {
                    deleteLocalCopy(item)
                }
            }
            storageDirty = true
            loadItems()
        }
    }

    /** CE (#718): the stored episodes of [showId] that the current server downloaded. */
    private suspend fun storedEpisodes(showId: ItemId): List<ItemId> {
        val serverId = currentServer.get() ?: return emptyList()
        return downloadList.episodeIdsOfShow(showId, serverId)
    }

    private suspend fun deleteLocalCopy(item: Item) {
        downloadQueue.remove(item.id)
        val source = item.sources.firstOrNull { it.type == ItemSourceType.LOCAL } ?: return
        downloadDeleter.deleteItem(item, source)
    }

    private fun DownloadEntry.toActiveDownload(): ActiveDownload {
        // Smooth the measured rate so the time-left estimate settles instead of jumping
        // around with every poll.
        val smoothedBytesPerSecond =
            if (bytesPerSecond > 0) {
                val previous = speedAverages[id]
                val average =
                    if (previous == null) bytesPerSecond.toDouble()
                    else previous + SPEED_SMOOTHING * (bytesPerSecond - previous)
                speedAverages[id] = average
                average.toLong()
            } else {
                speedAverages.remove(id)
                0L
            }
        return toActiveDownload(smoothedBytesPerSecond)
    }

    /** Everything one load read, enough to build the sections for any sort order. */
    private class LoadedLibrary(
        val movies: List<Movie>,
        val shows: List<Show>,
        val episodesByShow: Map<ItemId, List<ItemId>>,
        val sourcesByItem: Map<ItemId, List<ItemSource>>,
        val itemSizes: Map<ItemId, Long>,
        val versions: Map<ItemId, DownloadedVersion>,
        val episodeCounts: Map<ItemId, Int>,
    ) {
        /** Changes when files were added or removed, whoever did it. */
        val sizeSignature: Long = itemSizes.values.sum() * 31 + itemSizes.size

        /** Newest file modification time per item, filled in when sorting by date. */
        val mtimes = java.util.concurrent.ConcurrentHashMap<ItemId, Long>()
    }

    private class StorageInfo(
        val usedBytes: Long,
        val freeBytes: Long,
        val totalBytes: Long,
        val isExternal: Boolean,
    )

    private class StorageWalk(val signature: Long, val usedBytes: Long)

    private suspend fun readLibrary(): LoadedLibrary =
        withContext(ioDispatcher) {
            val items = lists.getDownloads()
            val shows = items.filterIsInstance<Show>()
            val episodesByShow = shows.associate { it.id to storedEpisodes(it.id) }
            // One batched read for every movie and episode instead of a query per item
            // (and per pass).
            val sourcesByItem =
                downloadSources.localSourcesOfItems(
                    items.filter { it !is Show }.map { it.id } + episodesByShow.values.flatten(),
                )

            fun sizeOf(id: ItemId): Long =
                sourcesByItem[id].orEmpty().sumOf { src ->
                    val f = File(src.path)
                    if (f.exists()) f.length() else 0L
                }
            val itemSizes = mutableMapOf<ItemId, Long>()
            for (item in items) {
                val bytes =
                    if (item is Show) {
                        episodesByShow.getValue(item.id).sumOf { sizeOf(it) }
                    } else {
                        sizeOf(item.id)
                    }
                if (bytes > 0) itemSizes[item.id] = bytes
            }
            for (episodes in episodesByShow.values) {
                for (episodeId in episodes) {
                    val bytes = sizeOf(episodeId)
                    if (bytes > 0) itemSizes[episodeId] = bytes
                }
            }

            // #1294: what each finished download took.
            val versions = downloadSources.completedDownloadSources().downloadedVersions()

            fun hasCompletedSource(id: ItemId) =
                sourcesByItem[id].orEmpty().any { !DownloadFiles.isPartial(it.path) }
            // A movie/show with ONLY a .download source is still being downloaded
            // and belongs in the Queue tab, not the Library tab.
            val movies = items.filterIsInstance<Movie>().filter { hasCompletedSource(it.id) }
            val episodeCounts = shows.associate { show ->
                show.id to episodesByShow.getValue(show.id).count { hasCompletedSource(it) }
            }
            LoadedLibrary(
                movies = movies,
                shows = shows.filter { episodeCounts.getValue(it.id) > 0 },
                episodesByShow = episodesByShow,
                sourcesByItem = sourcesByItem,
                itemSizes = itemSizes,
                versions = versions,
                episodeCounts = episodeCounts,
            )
        }

    private fun buildSections(
        library: LoadedLibrary,
        sortOrder: DownloadSortOrder,
    ): List<CollectionSection> {
        val itemSizes = library.itemSizes

        fun mtimeOf(id: ItemId): Long =
            library.mtimes.getOrPut(id) {
                library.sourcesByItem[id].orEmpty().maxOfOrNull { File(it.path).lastModified() }
                    ?: 0L
            }
        val sortedMovies =
            when (sortOrder) {
                DownloadSortOrder.NAME -> library.movies.sortedBy { it.name.lowercase() }
                DownloadSortOrder.DATE -> library.movies.sortedByDescending { mtimeOf(it.id) }
                DownloadSortOrder.SIZE ->
                    library.movies.sortedByDescending { itemSizes[it.id] ?: 0L }
            }
        val sortedShows =
            when (sortOrder) {
                DownloadSortOrder.NAME -> library.shows.sortedBy { it.name.lowercase() }
                DownloadSortOrder.DATE ->
                    library.shows.sortedByDescending { show ->
                        library.episodesByShow.getValue(show.id).maxOfOrNull { mtimeOf(it) } ?: 0L
                    }
                DownloadSortOrder.SIZE ->
                    library.shows.sortedByDescending { show ->
                        library.episodesByShow.getValue(show.id).sumOf { itemSizes[it] ?: 0L }
                    }
            }
        val sections = mutableListOf<CollectionSection>()
        movieSection(ItemKind.MOVIE, sortedMovies)?.let(sections::add)
        CollectionSection(
                Constants.FAVORITE_TYPE_SHOWS,
                UiText.StringResource(CoreR.string.shows_label),
                sortedShows,
            )
            .let { if (it.items.isNotEmpty()) sections.add(it) }
        // CE (#1076): music videos and home videos after the shows.
        movieSection(ItemKind.MUSIC_VIDEO, sortedMovies)?.let(sections::add)
        movieSection(ItemKind.VIDEO, sortedMovies)?.let(sections::add)
        return sections
    }

    private suspend fun calculateStorageInfo(signature: Long): StorageInfo =
        withContext(ioDispatcher) {
            val storageIndex = downloadSettings.downloadStorageIndex?.toIntOrNull() ?: 0
            val volume =
                storage.downloadVolume(storageIndex)
                    ?: return@withContext StorageInfo(0L, 0L, 0L, false)
            val storageDir = volume.folder
            // Walking the directories (trickplay can be thousands of files) is only worth
            // repeating when a download finished, was deleted, or the files on disk changed.
            val walk = cachedWalk
            val usedBytes =
                if (!storageDirty && walk != null && walk.signature == signature) {
                    walk.usedBytes
                } else {
                    storageDirty = false
                    // Media files live in external storage, but trickplay tiles and
                    // cached images live under the app's internal filesDir. Count both
                    // so the reported usage matches what the user is actually storing.
                    val videoBytes = File(storageDir, "downloads").sizeBytesRecursive()
                    val trickplayBytes =
                        File(storage.internalFiles, "trickplay").sizeBytesRecursive()
                    val imagesBytes = File(storage.internalFiles, "images").sizeBytesRecursive()
                    (videoBytes + trickplayBytes + imagesBytes).also {
                        cachedWalk = StorageWalk(signature, it)
                    }
                }

            StorageInfo(usedBytes, volume.availableBytes, volume.totalBytes, volume.removable)
        }

    private fun File.sizeBytesRecursive(): Long {
        if (!exists()) return 0L
        if (isFile) return length()
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(this)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) stack.addLast(child) else total += child.length()
            }
        }
        return total
    }

    private companion object {
        /** How long a finished download stays in the queue showing its check mark. */
        const val COMPLETED_LINGER_MS = 1_500L

        /** Quiet time before a queue-triggered reload, so one completion loads once. */
        const val RELOAD_DEBOUNCE_MS = 300L

        /** Weight of the newest speed sample; lower is steadier but slower to react. */
        const val SPEED_SMOOTHING = 0.2
    }
}

/**
 * A row of the Downloads screen's queue for [this] entry (#970, ADR 0003 step 7), with the speed
 * the view model smoothed. The row decides what each stage looks like: a download waiting for the
 * network says so, as one the engine paused for it (#530).
 */
internal fun DownloadEntry.toActiveDownload(bytesPerSecond: Long): ActiveDownload =
    ActiveDownload(
        item = item,
        progress = DownloadProgress(stage = stage, progress = progress / 100f),
        downloadId = downloadId,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        totalBytesEstimated = totalBytesEstimated,
        isTranscode = isTranscode,
        bytesPerSecond = bytesPerSecond,
        errorText = failure?.toUiText(),
    )
