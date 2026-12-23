package dev.jdtech.jellyfin.presentation.film

import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.PlayerActivity
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.core.presentation.dummy.dummySeason
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.isDownloaded
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.domain.downloads.model.isWork
import dev.jdtech.jellyfin.film.presentation.DownloadPrompt
import dev.jdtech.jellyfin.film.presentation.season.SeasonAction
import dev.jdtech.jellyfin.film.presentation.season.SeasonEvent
import dev.jdtech.jellyfin.film.presentation.season.SeasonState
import dev.jdtech.jellyfin.film.presentation.season.SeasonViewModel
import dev.jdtech.jellyfin.presentation.cast.LocalCastPlayback
import dev.jdtech.jellyfin.presentation.film.components.ArtworkPlacement
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.DownloadQualityDialog
import dev.jdtech.jellyfin.presentation.film.components.DownloadUnwatchedDialog
import dev.jdtech.jellyfin.presentation.film.components.EpisodeCard
import dev.jdtech.jellyfin.presentation.film.components.ItemButtonsBar
import dev.jdtech.jellyfin.presentation.film.components.ItemHeader
import dev.jdtech.jellyfin.presentation.film.components.ItemPoster
import dev.jdtech.jellyfin.presentation.film.components.ItemTopBar
import dev.jdtech.jellyfin.presentation.film.components.LoadingOrError
import dev.jdtech.jellyfin.presentation.film.components.episodeRowDownloadClick
import dev.jdtech.jellyfin.presentation.film.components.groupedItemShape
import dev.jdtech.jellyfin.presentation.film.components.playDownloadedItem
import dev.jdtech.jellyfin.presentation.film.components.rememberArtworkState
import dev.jdtech.jellyfin.presentation.film.components.rememberTopBarBackgroundAlpha
import dev.jdtech.jellyfin.presentation.film.components.rememberUndoController
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.Layout
import dev.jdtech.jellyfin.presentation.utils.LightStatusBarOverArtwork
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.presentation.utils.useSeasonListDetail
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import dev.jdtech.jellyfin.utils.ReloadOnResume
import dev.jdtech.jellyfin.utils.copyOnLongClick

@Composable
fun SeasonScreen(
    seasonId: ItemId,
    navigateBack: () -> Unit,
    navigateHome: () -> Unit,
    navigateToItem: (item: Item) -> Unit,
    navigateToSeries: (seriesId: ItemId) -> Unit,
    seriesId: ItemId? = null,
    downloadsOnly: Boolean = false,
    initialEpisodeId: ItemId? = null,
    navigateToPerson: (personId: ItemId) -> Unit = {},
    viewModel: SeasonViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val castPlayback = LocalCastPlayback.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    // CE: the episode selected in the expanded list-detail. Kept here, above the width branch, so
    // a rotation to the single-column page and back keeps it (docs/tablet/4-design.md §7).
    var selectedEpisodeId by rememberSaveable { mutableStateOf(initialEpisodeId) }
    // CE (#435): one episode list position for both layouts, kept here for the same reason.
    val episodeListState = rememberSeasonListState()

    ReloadOnResume(
        shouldReload = { viewModel.shouldReload(seasonId, downloadsOnly, stopEventFollows = true) },
    ) {
        viewModel.loadSeason(
            seasonId = seasonId,
            downloadsOnly = downloadsOnly,
            seriesId = seriesId,
        )
    }

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is SeasonEvent.DownloadResult -> {
                val message =
                    when {
                        event.started == 0 && event.skipped > 0 ->
                            context.getString(CoreR.string.download_all_already_downloaded)
                        event.failed > 0 ->
                            context.getString(
                                CoreR.string.download_started_with_errors,
                                event.started,
                                event.failed,
                            )
                        event.skipped > 0 ->
                            context.getString(
                                CoreR.string.download_started_with_skipped,
                                event.started,
                                event.skipped,
                            )
                        else -> context.getString(CoreR.string.download_started, event.started)
                    }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    val onAction: (SeasonAction) -> Unit = { action ->
        when (action) {
            is SeasonAction.Play -> {
                // CE (#626): on the Cast receiver when one is connected.
                if (!castPlayback.play(seasonId, ItemKind.SEASON, false, null, shuffle = false)) {
                    val intent = Intent(context, PlayerActivity::class.java)
                    intent.putExtra("itemId", seasonId.asString())
                    intent.putExtra("itemKind", ItemKind.SEASON.serialName)
                    context.startActivity(intent)
                }
            }
            // CE (#638): this season's episodes in random order.
            is SeasonAction.Shuffle -> {
                // On the Cast receiver when one is connected, as Play does (#626).
                if (!castPlayback.play(seasonId, ItemKind.SEASON, false, null, shuffle = true)) {
                    val intent = Intent(context, PlayerActivity::class.java)
                    intent.putExtra("itemId", seasonId.asString())
                    intent.putExtra("itemKind", ItemKind.SEASON.serialName)
                    intent.putExtra("shuffle", true)
                    context.startActivity(intent)
                }
            }
            is SeasonAction.OnBackClick -> navigateBack()
            is SeasonAction.OnHomeClick -> navigateHome()
            is SeasonAction.NavigateToItem -> navigateToItem(action.item)
            is SeasonAction.NavigateToSeries -> navigateToSeries(action.seriesId)
            else -> Unit
        }
        viewModel.onAction(action)
    }

    // CE (#636): the questions of a season download, shared by the phone and wide layouts: which
    // episodes (only when some are watched), then the quality.
    val downloadPrompt by viewModel.downloadPrompt.collectAsStateWithLifecycle()
    when (val prompt = downloadPrompt) {
        is DownloadPrompt.Episodes ->
            DownloadUnwatchedDialog(
                choice = prompt.choice,
                onSelect = { unwatchedOnly -> viewModel.chooseEpisodes(unwatchedOnly) },
                onDismiss = { viewModel.dismissDownloadPrompt() },
            )
        // #1294: the versions of the first episode it queues; the others follow the pick.
        is DownloadPrompt.Quality ->
            DownloadQualityDialog(
                capped = state.cappedDownloads,
                onSelect = { maxBitrate -> viewModel.chooseQuality(maxBitrate) },
                onDismiss = { viewModel.dismissDownloadPrompt() },
                item = prompt.first,
                onSelectVersion = { maxBitrate, sourceId ->
                    viewModel.chooseQuality(maxBitrate, sourceId)
                },
                firstOfSeveral = true,
            )
        DownloadPrompt.Loading,
        null -> Unit
    }

    // CE: expanded windows show the season as list-detail (docs/tablet/4-design.md §7).
    if (useSeasonListDetail()) {
        SeasonListDetail(
            state = state,
            selectedEpisodeId = selectedEpisodeId,
            onSelectEpisode = { selectedEpisodeId = it },
            lazyListState = episodeListState,
            onAction = onAction,
            onDownloadSeason = { viewModel.downloadSeason() },
            onDeleteSeasonDownloads = { viewModel.deleteSeasonDownloads() },
            onReloadSeason = {
                viewModel.loadSeason(
                    seasonId = seasonId,
                    downloadsOnly = downloadsOnly,
                    seriesId = seriesId,
                )
            },
            navigateToPerson = navigateToPerson,
        )
        return
    }

    SeasonScreenLayout(
        state = state,
        onAction = onAction,
        onDownloadSeason = { viewModel.downloadSeason() },
        onDeleteSeasonDownloads = { viewModel.deleteSeasonDownloads() },
        lazyListState = episodeListState,
    )
}

@Composable
private fun SeasonScreenLayout(
    state: SeasonState,
    onAction: (SeasonAction) -> Unit,
    onDownloadSeason: () -> Unit,
    onDeleteSeasonDownloads: () -> Unit,
    lazyListState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val castPlayback = LocalCastPlayback.current
    val safePadding = rememberSafePadding()

    val paddingStart = safePadding.start + MaterialTheme.spacings.default
    val paddingEnd = safePadding.end + MaterialTheme.spacings.default
    val paddingBottom = safePadding.bottom + MaterialTheme.spacings.default

    var episodeQualityTarget by remember { mutableStateOf<Episode?>(null) }

    // Removing a download is deferred behind an Undo snackbar. Until it resolves the episode
    // already shows as not downloaded. Ids stay in the list afterwards, so they are released
    // once the download itself is gone.
    val snackbarHostState = remember { SnackbarHostState() }
    val undo = rememberUndoController(snackbarHostState)
    LaunchedEffect(state.episodeDownloadProgress) {
        undo.retainHidden(state.episodeDownloadProgress.filterValues { it.stage != null }.keys)
    }
    val hiddenIds = undo.hiddenIds
    val episodeProgress =
        remember(state.episodeDownloadProgress, hiddenIds) {
            state.episodeDownloadProgress - hiddenIds
        }
    // These only depend on the episode list, so a progress tick must not redo them.
    // CE (#281): a list of stored episodes drops a removed one at once, as the Downloads tab
    // does; it would leave the list once the removal is done. A list from the server keeps it, as
    // not downloaded.
    val episodes =
        remember(state.episodes, state.storedOnly, hiddenIds) {
            if (state.storedOnly) state.episodes.filterNot { it.id in hiddenIds }
            else state.episodes
        }
    val hasDownloads =
        remember(episodes, hiddenIds) { episodes.any { it.isDownloaded() && it.id !in hiddenIds } }
    val anyCanDownload = remember(episodes) { episodes.any { it.canDownload } }
    fun removeDownload(episode: Episode, @StringRes message: Int) {
        undo.run(ids = setOf(episode.id), message = context.getString(message, episode.name)) {
            onAction(SeasonAction.DeleteEpisodeDownload(episode))
        }
    }
    // CE (#437): the artwork under the top bar, if any; shared by the header and the bar.
    val artwork = rememberArtworkState(state.season, ArtworkPlacement.Header)

    Box(modifier = Modifier.fillMaxSize()) {
        state.season?.let { season ->
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = lazyListState,
                contentPadding = PaddingValues(bottom = paddingBottom),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    ItemHeader(
                        item = season,
                        lazyListState = lazyListState,
                        artwork = artwork,
                        content = {
                            Row(
                                modifier =
                                    Modifier.align(Alignment.BottomStart)
                                        .padding(start = paddingStart, end = paddingEnd),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                ItemPoster(
                                    item = season,
                                    direction = Direction.VERTICAL,
                                    modifier =
                                        Modifier.width(120.dp).clip(MaterialTheme.shapes.small),
                                )
                                Spacer(Modifier.width(MaterialTheme.spacings.medium))
                                Column(modifier = Modifier) {
                                    Text(
                                        text = season.seriesName,
                                        modifier = Modifier.copyOnLongClick(season.seriesName),
                                        overflow = TextOverflow.Ellipsis,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = season.name,
                                        modifier = Modifier.copyOnLongClick(season.name),
                                        overflow = TextOverflow.Ellipsis,
                                        maxLines = 3,
                                        style = MaterialTheme.typography.headlineMedium,
                                    )
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(MaterialTheme.spacings.default.div(2)))
                    ItemButtonsBar(
                        item = season,
                        downloaderState = if (episodes.isNotEmpty()) DownloaderState() else null,
                        onPlayClick = { startFromBeginning ->
                            onAction(SeasonAction.Play(startFromBeginning = startFromBeginning))
                        },
                        onShuffleClick = { onAction(SeasonAction.Shuffle) },
                        onMarkAsPlayedClick = {
                            when (season.played) {
                                true -> onAction(SeasonAction.UnmarkAsPlayed)
                                false -> onAction(SeasonAction.MarkAsPlayed)
                            }
                        },
                        onMarkAsFavoriteClick = {
                            when (season.favorite) {
                                true -> onAction(SeasonAction.UnmarkAsFavorite)
                                false -> onAction(SeasonAction.MarkAsFavorite)
                            }
                        },
                        onTrailerClick = {},
                        onDownloadClick = onDownloadSeason,
                        onDownloadCancelClick = {},
                        onDownloadDeleteClick = onDeleteSeasonDownloads,
                        modifier =
                            Modifier.padding(start = paddingStart, end = paddingEnd).fillMaxWidth(),
                        canPlay = episodes.isNotEmpty(),
                        canDownload = anyCanDownload,
                        isDownloaded = hasDownloads,
                        hasMoreToDownload =
                            episodes.any {
                                it.canDownload && episodeProgress[it.id]?.stage == null
                            },
                    )
                    Spacer(Modifier.height(MaterialTheme.spacings.default))
                }
                // Download summary. Counts episodes behind an Undo snackbar too, so the list
                // doesn't jump when the only download is being removed.
                val downloadedCount =
                    state.episodeDownloadProgress.values.count {
                        it.stage == DownloadStageView.FINISHED
                    }
                val downloadingCount =
                    state.episodeDownloadProgress.values.count { it.stage?.isWork == true }
                // Counts an episode behind the Undo snackbar, as the downloaded count does.
                val totalCount = state.episodes.size

                if (downloadedCount > 0 || downloadingCount > 0) {
                    item {
                        val summaryText =
                            if (downloadingCount > 0) {
                                stringResource(
                                    dev.jdtech.jellyfin.core.R.string.download_summary_downloading,
                                    downloadedCount + downloadingCount,
                                    totalCount,
                                )
                            } else {
                                stringResource(
                                    dev.jdtech.jellyfin.core.R.string.download_summary_downloaded,
                                    downloadedCount,
                                    totalCount,
                                )
                            }
                        Text(
                            text = summaryText,
                            modifier =
                                Modifier.padding(
                                        start = paddingStart,
                                        end = paddingEnd,
                                        bottom = MaterialTheme.spacings.default,
                                    )
                                    .alpha(0.7f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                itemsIndexed(items = episodes, key = { _, episode -> episode.id }) { index, episode
                    ->
                    EpisodeCard(
                        episode = episode,
                        shape = groupedItemShape(index, episodes.size),
                        onClick = { onAction(SeasonAction.NavigateToItem(episode)) },
                        modifier =
                            Modifier.widthIn(max = Layout.textMaxWidth)
                                .padding(start = paddingStart, end = paddingEnd),
                        downloadProgress = episodeProgress[episode.id],
                        onPlayClick =
                            if (episode.canPlay) {
                                {
                                    // CE (#1145): cast when a receiver is connected.
                                    if (
                                        !castPlayback.play(
                                            episode.id,
                                            ItemKind.EPISODE,
                                            false,
                                            null,
                                            shuffle = false,
                                        )
                                    ) {
                                        context.playDownloadedItem(episode)
                                    }
                                }
                            } else null,
                        onDownloadClick =
                            episodeRowDownloadClick(
                                episode = episode,
                                removalPending = episode.id in undo.hiddenIds,
                            ) {
                                episodeQualityTarget = episode
                            },
                        onDownloadCancelClick = {
                            removeDownload(episode, CoreR.string.download_cancelled)
                        },
                        onDownloadRetryClick = {
                            onAction(SeasonAction.RetryEpisodeDownload(episode))
                        },
                        onDownloadRemoveClick = {
                            removeDownload(episode, CoreR.string.download_removed)
                        },
                    )
                }
            }
        }
            ?: run {
                LoadingOrError(
                    error = state.error,
                    onRetryClick = { onAction(SeasonAction.OnRetryClick) },
                )
            }

        LightStatusBarOverArtwork(artwork.hasArtwork, rememberTopBarBackgroundAlpha(lazyListState))
        ItemTopBar(
            hasBackButton = true,
            hasHomeButton = true,
            backgroundAlpha = rememberTopBarBackgroundAlpha(lazyListState),
            overArtwork = artwork.hasArtwork,
            onBackClick = { onAction(SeasonAction.OnBackClick) },
            onHomeClick = { onAction(SeasonAction.OnHomeClick) },
        ) {
            Spacer(modifier = Modifier.width(MaterialTheme.spacings.extraSmall))
            state.season?.let { season ->
                Button(
                    onClick = { onAction(SeasonAction.NavigateToSeries(season.seriesId)) },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = Color.Black.copy(alpha = 0.5f),
                            contentColor = Color.White,
                        ),
                ) {
                    Text(text = season.seriesName, overflow = TextOverflow.Ellipsis, maxLines = 1)
                }
            }
        }

        episodeQualityTarget?.let { episode ->
            DownloadQualityDialog(
                capped = state.cappedDownloads,
                onSelect = { maxBitrate ->
                    onAction(SeasonAction.DownloadEpisode(episode, maxBitrate))
                    episodeQualityTarget = null
                },
                onDismiss = { episodeQualityTarget = null },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = safePadding.bottom),
        )
    }
}

@PreviewScreenSizes
@Composable
private fun SeasonScreenLayoutPreview() {
    FindroidTheme {
        SeasonScreenLayout(
            state = SeasonState(season = dummySeason),
            onAction = {},
            onDownloadSeason = {},
            onDeleteSeasonDownloads = {},
        )
    }
}
