package dev.jdtech.jellyfin.film.presentation.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.catalog.port.ItemLists
import dev.jdtech.jellyfin.application.settings.port.LibrarySettings
import dev.jdtech.jellyfin.domain.catalog.model.CollectionType
import dev.jdtech.jellyfin.domain.catalog.model.ItemFilter
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.SortBy
import dev.jdtech.jellyfin.domain.catalog.model.SortOrder
import dev.jdtech.jellyfin.domain.common.model.ItemId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class LibraryViewModel
@Inject
constructor(private val lists: ItemLists, private val librarySettings: LibrarySettings) :
    ViewModel() {
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()

    private var parentIdOrNull: ItemId? = null
    private val parentId: ItemId
        get() = checkNotNull(parentIdOrNull) { "parentId is read before it is loaded" }

    private lateinit var libraryType: CollectionType

    private lateinit var sortBy: SortBy
    private lateinit var sortOrder: SortOrder
    private var filterWatched: Boolean = false

    private var indexed = false
    private var letterIndexJob: Job? = null

    /** Built indexes, so switching sort or filter back doesn't ask the server again. */
    private data class LetterIndexKey(val unplayedOnly: Boolean, val ascending: Boolean)

    private val letterIndexCache = mutableMapOf<LetterIndexKey, LetterIndex>()

    /**
     * @param indexed CE (#135): load the grid with placeholders, so it knows its length and can
     *   jump, and build a [LetterIndex] when sorting by name. TV and phone (#672) both use it.
     */
    fun setup(parentId: ItemId, libraryType: CollectionType, indexed: Boolean = false) {
        parentIdOrNull = parentId
        this.libraryType = libraryType
        this.indexed = indexed
    }

    /** CE (#371): what the first load was for, so a surviving ViewModel doesn't load again. */
    private data class LoadKey(
        val parentId: ItemId,
        val libraryType: CollectionType,
        val indexed: Boolean,
    )

    private var loadedFor: LoadKey? = null

    /**
     * CE (#371): the screen's first load. Loads once per ViewModel, so going back to the grid keeps
     * it, and a new ViewModel after process death loads. A saved flag in the screen would skip
     * that. A sort or filter change still calls [loadItems].
     */
    fun loadItemsIfNeeded() {
        val key = LoadKey(parentId, libraryType, indexed)
        if (loadedFor == key) return
        loadedFor = key
        loadItems()
    }

    fun loadItems() {
        val itemType =
            when (libraryType) {
                CollectionType.Movies -> listOf(ItemKind.MOVIE)
                CollectionType.TvShows -> listOf(ItemKind.SERIES)
                CollectionType.BoxSets -> listOf(ItemKind.BOX_SET)
                // CE (#671): every type here has to map to an item, or the indexed pager's
                // positions shift. Photos don't, so they stay out.
                CollectionType.MusicVideos -> listOf(ItemKind.MUSIC_VIDEO)
                CollectionType.HomeVideos,
                CollectionType.Mixed,
                CollectionType.Folders ->
                    listOf(
                        ItemKind.FOLDER,
                        ItemKind.PHOTO_ALBUM,
                        ItemKind.MOVIE,
                        ItemKind.SERIES,
                        ItemKind.VIDEO,
                        ItemKind.MUSIC_VIDEO,
                    )
                else -> null
            }

        val recursive = itemType == null || !itemType.contains(ItemKind.FOLDER)

        viewModelScope.launch {
            _state.emit(_state.value.copy(isLoading = true, error = null))

            initSorting()

            val filters = if (filterWatched) setOf(ItemFilter.IS_UNPLAYED) else emptySet()
            if (indexed) resetLetterIndex()
            // Captured now: a late first page of a superseded grid must not index the new sort.
            val indexKey = letterIndexKey()
            val nameSort = sortBy == SortBy.NAME

            try {
                val items =
                    if (indexed) {
                            lists.indexedItemsPager(
                                parentId = parentId,
                                includeTypes = itemType,
                                recursive = recursive,
                                sortBy = serverSortBy(),
                                sortOrder = sortOrder,
                                filters = filters,
                                // The 26 letter counts compete with the grid's own requests,
                                // so they wait for the first page and reuse its total.
                                onFirstPage = { total ->
                                    if (nameSort) {
                                        loadLetterIndex(
                                            indexKey,
                                            total,
                                            itemType,
                                            recursive,
                                            filters,
                                        )
                                    }
                                },
                            )
                        } else {
                            lists.itemsPager(
                                parentId = parentId,
                                includeTypes = itemType,
                                recursive = recursive,
                                sortBy = serverSortBy(),
                                sortOrder = sortOrder,
                                filters = filters,
                            )
                        }
                        .cachedIn(viewModelScope)
                _state.emit(_state.value.copy(items = items, isLoading = false))
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e, isLoading = false))
            }
        }
    }

    // Jellyfin uses a different enum for sorting series by date played
    private fun serverSortBy(): SortBy =
        if (libraryType == CollectionType.TvShows && sortBy == SortBy.DATE_PLAYED)
            SortBy.SERIES_DATE_PLAYED
        else sortBy

    private fun letterIndexKey() =
        LetterIndexKey(unplayedOnly = filterWatched, ascending = sortOrder == SortOrder.ASCENDING)

    /** Clears the bar, or shows the cached index for this sort and filter right away. */
    private fun resetLetterIndex() {
        letterIndexJob?.cancel()
        val cached = if (sortBy == SortBy.NAME) letterIndexCache[letterIndexKey()] else null
        _state.update { it.copy(letterIndex = cached) }
    }

    /**
     * Asks the server where each letter starts. Each is a count without items, so this stays cheap
     * in a large library. The bar is hidden until all counts are in, and for any other sort. Runs
     * after the grid's first page, with that page's [total].
     */
    private fun loadLetterIndex(
        key: LetterIndexKey,
        total: Int,
        itemType: List<ItemKind>?,
        recursive: Boolean,
        filters: Set<ItemFilter>,
    ) {
        // A late first page of a name-sorted grid the user has already left (#672).
        if (sortBy != SortBy.NAME) return
        val cached = letterIndexCache[key]
        if (cached != null) {
            if (cached.total == total) return
            // The library changed since the index was built: its positions no longer hold.
            letterIndexCache.remove(key)
            if (key == letterIndexKey()) _state.update { it.copy(letterIndex = null) }
        }
        val ascending = key.ascending
        letterIndexJob?.cancel()
        letterIndexJob = viewModelScope.launch {
            val index =
                try {
                    coroutineScope {
                        val before =
                            LetterIndex.BOUNDARIES.map { boundary ->
                                async {
                                    lists.getItemCount(
                                        parentId = parentId,
                                        includeTypes = itemType,
                                        recursive = recursive,
                                        filters = filters,
                                        nameLessThan = boundary,
                                    )
                                }
                            }
                        LetterIndex.build(before.awaitAll(), total, ascending)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Couldn't load the letter index")
                    null
                }
            if (index != null) letterIndexCache[key] = index
            if (key == letterIndexKey() && sortBy == SortBy.NAME) {
                _state.update { it.copy(letterIndex = index) }
            }
        }
    }

    private suspend fun initSorting() {
        if (!::sortBy.isInitialized || !::sortOrder.isInitialized) {
            sortBy = SortBy.fromString(librarySettings.sortBy)
            sortOrder = SortOrder.fromString(librarySettings.sortOrder)
            filterWatched = librarySettings.filterWatched
            _state.emit(
                _state.value.copy(
                    sortBy = sortBy,
                    sortOrder = sortOrder,
                    filterWatched = filterWatched,
                ),
            )
        }
    }

    private fun setSorting(sortBy: SortBy, sortOrder: SortOrder) {
        this.sortBy = sortBy
        this.sortOrder = sortOrder
        viewModelScope.launch {
            _state.emit(_state.value.copy(sortBy = sortBy, sortOrder = sortOrder))
            librarySettings.sortBy = sortBy.toString()
            librarySettings.sortOrder = sortOrder.toString()
        }
    }

    private fun toggleWatchedFilter(enabled: Boolean) {
        this.filterWatched = enabled
        viewModelScope.launch {
            _state.emit(_state.value.copy(filterWatched = enabled))
            librarySettings.filterWatched = enabled
            loadItems()
        }
    }

    fun onAction(action: LibraryAction) {
        when (action) {
            is LibraryAction.ChangeSorting -> {
                if (action.sortBy != this.sortBy || action.sortOrder != this.sortOrder) {
                    setSorting(sortBy = action.sortBy, sortOrder = action.sortOrder)
                    loadItems()
                }
            }
            is LibraryAction.ToggleWatchedFilter -> toggleWatchedFilter(action.enabled)
            else -> Unit
        }
    }
}
