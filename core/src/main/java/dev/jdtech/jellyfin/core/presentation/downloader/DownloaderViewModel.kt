package dev.jdtech.jellyfin.core.presentation.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.downloads.port.DownloadDeleter
import dev.jdtech.jellyfin.application.downloads.port.DownloadEntry
import dev.jdtech.jellyfin.application.downloads.port.DownloadQueuePort
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.isDownloading
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.utils.toUiText
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@HiltViewModel
class DownloaderViewModel
@Inject
constructor(
    private val downloadDeleter: DownloadDeleter,
    private val downloadQueue: DownloadQueuePort,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloaderState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloaderEvent>()
    val events = eventsChannel.receiveAsFlow()

    private var trackedItemId: ItemId? = null
    private var observerJob: Job? = null
    private var wasCompleted = false
    private var wasFailed = false

    fun update(item: Item) {
        if (trackedItemId == item.id && observerJob?.isActive == true) return
        trackedItemId = item.id
        wasCompleted = false
        wasFailed = false

        // Restore if in-flight from a previous session
        if (item.isDownloading()) {
            val localSource = item.sources.firstOrNull { it.type == ItemSourceType.LOCAL }
            val dlId = localSource?.downloadId
            if (dlId != null) {
                viewModelScope.launch { downloadQueue.restore(item, dlId) }
            }
        }

        startObserving(item.id)
    }

    private fun startObserving(itemId: ItemId) {
        observerJob?.cancel()
        observerJob = viewModelScope.launch {
            downloadQueue.queueEntries.collect { entries ->
                val newState = entries.firstOrNull { it.id == itemId }.toDownloaderState()
                if (newState.stage == DownloadStageView.FINISHED && !wasCompleted) {
                    wasCompleted = true
                    eventsChannel.trySend(DownloaderEvent.Successful)
                }
                // Only fire the Failed event on an actual transition — otherwise
                // revisiting a screen with an already-failed item would re-toast
                // every time.
                // Running or queued, as before step 7: not a download waiting for the network.
                val previous = _state.value.stage
                val wasInFlight =
                    previous == DownloadStageView.RUNNING || previous == DownloadStageView.QUEUED
                if (newState.stage == DownloadStageView.FAILED && !wasFailed && wasInFlight) {
                    wasFailed = true
                    eventsChannel.trySend(DownloaderEvent.Failed(newState.errorText))
                }
                _state.emit(newState)
            }
        }
    }

    private fun download(item: Item, maxBitrate: Int?, sourceId: MediaSourceId?) {
        trackedItemId = item.id
        wasCompleted = false
        wasFailed = false
        viewModelScope.launch { downloadQueue.enqueue(item, maxBitrate, sourceId = sourceId) }
        startObserving(item.id)
    }

    private fun cancelDownload(item: Item) {
        downloadQueue.remove(item.id)
    }

    private fun deleteDownload(item: Item) {
        viewModelScope.launch {
            // Ensure it's not tracked as an active download anymore
            downloadQueue.remove(item.id)
            val source =
                item.sources.firstOrNull { it.type == ItemSourceType.LOCAL } ?: return@launch
            downloadDeleter.deleteItem(item = item, source = source)
            eventsChannel.send(DownloaderEvent.Deleted)
        }
    }

    fun onAction(action: DownloaderAction) {
        when (action) {
            is DownloaderAction.Download ->
                download(action.item, action.maxBitrate, action.sourceId)
            is DownloaderAction.DeleteDownload -> deleteDownload(action.item)
            is DownloaderAction.CancelDownload -> cancelDownload(action.item)
        }
    }

    override fun onCleared() {
        super.onCleared()
        observerJob?.cancel()
        eventsChannel.close()
    }
}

/**
 * What the item page shows of the queue's [DownloadEntry] for its item, or of none (#970, ADR 0003
 * step 7). A queued or waiting download shows no progress, a failed one its words but no progress,
 * a finished one all of it.
 */
internal fun DownloadEntry?.toDownloaderState(): DownloaderState =
    when (this?.stage) {
        null -> DownloaderState()
        DownloadStageView.QUEUED,
        DownloadStageView.WAITING_FOR_NETWORK -> DownloaderState(stage = stage)
        DownloadStageView.RUNNING,
        DownloadStageView.PAUSED -> DownloaderState(stage = stage, progress = progress / 100f)
        DownloadStageView.FINISHED -> DownloaderState(stage = stage, progress = 1f)
        DownloadStageView.FAILED -> DownloaderState(stage = stage, errorText = failure?.toUiText())
    }
