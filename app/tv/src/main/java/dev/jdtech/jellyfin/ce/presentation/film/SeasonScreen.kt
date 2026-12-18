package dev.jdtech.jellyfin.ce.presentation.film

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.ce.ui.TvSafeArea
import dev.jdtech.jellyfin.ce.ui.components.TvLoadError
import dev.jdtech.jellyfin.ce.ui.components.TvOverviewText
import dev.jdtech.jellyfin.ce.ui.focus.EphyraFocusScale
import dev.jdtech.jellyfin.ce.ui.focus.FocusPosition
import dev.jdtech.jellyfin.ce.ui.focus.HandOffFocusWhenGone
import dev.jdtech.jellyfin.ce.ui.focus.RestoreFocus
import dev.jdtech.jellyfin.ce.ui.focus.ephyraButtonBorder
import dev.jdtech.jellyfin.ce.ui.focus.ephyraFocusedBorder
import dev.jdtech.jellyfin.ce.ui.focus.ephyraFocusedGlow
import dev.jdtech.jellyfin.ce.ui.focus.focusPosition
import dev.jdtech.jellyfin.ce.ui.focus.handsOffFocus
import dev.jdtech.jellyfin.ce.ui.focus.rememberFocusHandOff
import dev.jdtech.jellyfin.ce.ui.focus.rememberFocusPosition
import dev.jdtech.jellyfin.ce.ui.itemInfoLine
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisodes
import dev.jdtech.jellyfin.core.presentation.dummy.dummySeason
import dev.jdtech.jellyfin.core.presentation.dummy.dummyVideoMetadata
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeName
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeOverview
import dev.jdtech.jellyfin.domain.catalog.model.DisplayProfile
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.VideoMetadata
import dev.jdtech.jellyfin.domain.catalog.model.getVersions
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeAction
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeState
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeViewModel
import dev.jdtech.jellyfin.film.presentation.season.SeasonAction
import dev.jdtech.jellyfin.film.presentation.season.SeasonState
import dev.jdtech.jellyfin.film.presentation.season.SeasonViewModel
import dev.jdtech.jellyfin.presentation.film.components.VersionDialog
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.ui.components.Direction
import dev.jdtech.jellyfin.ui.components.ItemPoster
import dev.jdtech.jellyfin.ui.components.ProgressBadge
import dev.jdtech.jellyfin.utils.ReloadOnResume
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * CE replacement of the upstream TV season page (ADR 0001, #130).
 *
 * Above the episode row it shows the focused episode: its details, technical chips and buttons
 * (Play/Resume, Restart, Watched, Favourite, versions). The seasons of the series are chips at the
 * top, so you can switch season on the same page.
 *
 * Opened with [episodeId] (an episode on Home or in search), the page finds the season of that
 * episode and focuses it. Back from the player focuses the episode that was played (ADR 0003).
 */
@Composable
fun SeasonScreen(
    seasonId: ItemId?,
    episodeId: ItemId?,
    navigateToPlayer:
        (itemId: ItemId, mediaSourceId: MediaSourceId?, startFromBeginning: Boolean) -> Unit,
    seriesId: ItemId? = null,
    seasonViewModel: SeasonViewModel = hiltViewModel(),
    episodeViewModel: EpisodeViewModel = hiltViewModel(),
) {
    val seasonState = seasonViewModel.state.collectAsStateWithLifecycle()
    // Kept as a State and read only by the details panel and the effects below, so loading an
    // episode doesn't recompose the whole page (#257).
    val episodeState = episodeViewModel.state.collectAsStateWithLifecycle()
    val state = seasonState.value

    // The season on screen, which changes with the season chips. Null until the season of
    // [episodeId] is known.
    var currentSeasonId by rememberSaveable { mutableStateOf(seasonId?.asString()) }
    val selection =
        rememberSaveable(saver = EpisodeSelection.Saver) { EpisodeSelection(episodeId?.asString()) }

    LaunchedEffect(true) {
        if (currentSeasonId == null && episodeId != null) episodeViewModel.loadEpisode(episodeId)
    }
    LaunchedEffect(Unit) {
        snapshotFlow { episodeState.value.episode }
            .collect { episode ->
                if (currentSeasonId == null) currentSeasonId = episode?.seasonId?.asString()
            }
    }
    // Every season chip is of the same series, so [seriesId] holds for all of them.
    fun loadSeason(id: ItemId) =
        seasonViewModel.loadSeason(
            id,
            includeSeriesSeasons = true,
            // Read from the flow, not the composable state: this runs outside composition.
            seriesId = seriesId ?: episodeViewModel.state.value.episode?.seriesId,
        )
    // Runs again on each return to the screen, so watch progress is up to date.
    LaunchedEffect(currentSeasonId) {
        currentSeasonId?.let {
            if (!seasonViewModel.shouldReload(it.toItemId())) return@let
            loadSeason(it.toItemId())
        }
    }

    // The full episode (media streams, versions) loads when focus rests on a card for a moment.
    // Read in a snapshotFlow, so a focus change doesn't recompose this screen.
    LaunchedEffect(Unit) {
        snapshotFlow { selection.selected(seasonState.value.episodes)?.id }
            .collectLatest { id ->
                if (id == null) return@collectLatest
                if (episodeState.value.episode?.id != id) delay(DETAILS_DELAY_MS)
                episodeViewModel.loadEpisode(id)
            }
    }
    // Watched and Favourite change the full episode. Reload the season so its card follows.
    LaunchedEffect(Unit) {
        snapshotFlow { episodeState.value.episode }
            .collect { full ->
                if (full == null) return@collect
                val card =
                    seasonState.value.episodes.firstOrNull { it.id == full.id } ?: return@collect
                if (card.played != full.played || card.favorite != full.favorite) {
                    seasonViewModel.loadSeason(card.seasonId)
                }
            }
    }

    // CE (#660): the TV woke from standby or the screensaver with the page still open. The effects
    // above load on entry and on each return to the page, which composes it again; a wake composes
    // nothing, so this reloads what is out of date. The season first and the details panel after
    // it: with the card already up to date, a played mark that the panel brings doesn't make the
    // effect above load the season a second time. Read from the flows: this runs outside
    // composition.
    fun staleSeasonId(): ItemId? =
        currentSeasonId?.toItemId()?.takeIf { seasonViewModel.shouldReload(it) }
    // A panel still waiting for focus to rest is loaded by the effect above.
    fun stalePanelId(): ItemId? =
        episodeViewModel.state.value.episode?.id?.takeIf { id ->
            id == selection.selected(seasonViewModel.state.value.episodes)?.id &&
                episodeViewModel.shouldReload(id)
        }
    val scope = rememberCoroutineScope()
    // A later wake replaces a reload still running: its season load replaces the earlier one, and
    // only the latest wake goes on to the panel, after its own season load.
    var wakeReload by remember { mutableStateOf<Job?>(null) }
    ReloadOnResume(
        shouldReload = { staleSeasonId() != null || stalePanelId() != null },
        loadOnEntry = false,
    ) {
        wakeReload?.cancel()
        wakeReload = scope.launch {
            staleSeasonId()?.let { id ->
                loadSeason(id).join()
                // Another season picked meanwhile: its own load replaced this one, and the panel
                // follows focus there. The cards of this season are still on screen until then,
                // so a panel loaded now would be one of them.
                if (currentSeasonId != id.asString()) return@launch
            }
            stalePanelId()?.let { episodeViewModel.loadEpisode(it) }
        }
    }

    // #405: opened from an episode, the season is only known once that episode has loaded, so
    // until then the episode's load is the one that can fail. Derived, so an episode load that
    // works doesn't recompose the page (#257).
    val episodeError by remember { derivedStateOf { episodeState.value.error } }
    val loadError = state.error ?: episodeError?.takeIf { currentSeasonId == null }

    SeasonScreenLayout(
        state = state,
        loadError = loadError,
        onRetry = {
            if (currentSeasonId == null) {
                episodeViewModel.onAction(EpisodeAction.OnRetryClick)
            } else {
                seasonViewModel.onAction(SeasonAction.OnRetryClick)
            }
        },
        // While another season loads, the old one stays on screen, so focus stays on its chip.
        episodes = state.episodes,
        selection = selection,
        episodeState = { episodeState.value },
        onSelectSeason = { season ->
            if (season.id.asString() != currentSeasonId) {
                currentSeasonId = season.id.asString()
                selection.id = null
            }
        },
        onPlay = { episode, mediaSourceId, startFromBeginning ->
            navigateToPlayer(episode.id, mediaSourceId, startFromBeginning)
        },
        onAction = episodeViewModel::onAction,
    )
}

/**
 * The focused episode (#257). Episode cards write it on focus; only the details panel and each
 * card's own focus target read it, so a step along the row doesn't recompose the backdrop, the
 * season chips or the other cards. Saved, so a restored page focuses the same episode.
 */
@Stable
internal class EpisodeSelection(initialId: String?) {
    /** The focused episode's ID, or null for [nextUp]. */
    var id by mutableStateOf(initialId)

    fun selected(episodes: List<Episode>): Episode? =
        episodes.firstOrNull { it.id.asString() == id } ?: nextUp(episodes)

    companion object {
        val Saver: Saver<EpisodeSelection, String> =
            Saver(save = { it.id.orEmpty() }, restore = { EpisodeSelection(it.ifEmpty { null }) })
    }
}

/** The episode to focus first: the one in progress, else the first unwatched one. */
private fun nextUp(episodes: List<Episode>): Episode? =
    episodes.firstOrNull { it.playbackPositionTicks > 0 && !it.played }
        ?: episodes.firstOrNull { !it.played }
        ?: episodes.firstOrNull()

@Composable
@OptIn(ExperimentalTvMaterial3Api::class)
internal fun SeasonScreenLayout(
    state: SeasonState,
    loadError: Throwable?,
    onRetry: () -> Unit,
    episodes: List<Episode>,
    selection: EpisodeSelection,
    episodeState: () -> EpisodeState,
    onSelectSeason: (Season) -> Unit,
    onPlay: (episode: Episode, mediaSourceId: MediaSourceId?, startFromBeginning: Boolean) -> Unit,
    onAction: (EpisodeAction) -> Unit,
) {
    // Default focus: the selected episode. After Back from the player: the element that was used.
    val focusPosition = rememberFocusPosition(row = ROW_EPISODES)
    val episodesState = rememberLazyListState()
    val seasonsState = rememberLazyListState()

    // Where focus lands the first time it enters each row: the current season, Play, and the
    // selected episode, instead of the nearest item.
    val seasonRequester = remember { FocusRequester() }
    val playRequester = remember { FocusRequester() }
    val episodeRequester = remember { FocusRequester() }

    // Not read here: only the details panel and the cards' focus targets follow the selection.
    val selected = remember(selection, episodes) { derivedStateOf { selection.selected(episodes) } }

    Box(modifier = Modifier.fillMaxSize()) {
        val season = state.season
        // No episodes is the only case without a selected one. CE (#505): a season that has
        // loaded without episodes shows the page, with a line where the episodes would be.
        val emptyLoaded = episodes.isEmpty() && !state.isLoading && loadError == null
        if (season == null || (episodes.isEmpty() && !emptyLoaded)) {
            if (loadError != null) {
                TvLoadError(
                    error = loadError,
                    onRetry = onRetry,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
            return@Box
        }

        SeasonBackdrop(season = season)

        Column(modifier = Modifier.fillMaxSize().padding(vertical = TvSafeArea.vertical)) {
            Column(modifier = Modifier.padding(horizontal = TvSafeArea.horizontal)) {
                Text(
                    text = season.seriesName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = .7f),
                )
                Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
            }
            LazyRow(
                state = seasonsState,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                contentPadding = PaddingValues(horizontal = TvSafeArea.horizontal),
                modifier = Modifier.focusRestorer(seasonRequester),
            ) {
                val seasons = state.seriesSeasons.ifEmpty { listOf(season) }
                itemsIndexed(seasons, key = { _, item -> item.id }) { index, item ->
                    FilterChip(
                        selected = item.id == season.id,
                        onClick = { onSelectSeason(item) },
                        shape = FilterChipDefaults.shape(shape = CircleShape),
                        // FilterChipDefaults.border()'s own colours and widths (tv-material 1.1.0),
                        // with the Ephyra focus ring when focused.
                        border =
                            FilterChipDefaults.border(
                                border = pillBorder(1.dp, MaterialTheme.colorScheme.border),
                                focusedBorder = ephyraFocusedBorder(CircleShape),
                                selectedBorder =
                                    pillBorder(1.dp, MaterialTheme.colorScheme.secondary),
                                disabledBorder =
                                    pillBorder(1.dp, MaterialTheme.colorScheme.surfaceVariant),
                                focusedSelectedBorder = ephyraFocusedBorder(CircleShape),
                            ),
                        modifier =
                            Modifier.focusRequesterIf(item.id == season.id, seasonRequester)
                                .focusPosition(
                                    focusPosition,
                                    ROW_SEASONS,
                                    index,
                                    item.id.asString(),
                                ),
                    ) {
                        Text(text = item.name)
                    }
                }
            }

            if (emptyLoaded) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag(SEASON_EMPTY_TAG),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(CoreR.string.nothing_here_yet),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
            EpisodeDetails(
                selected = selected,
                episodeState = episodeState,
                focusPosition = focusPosition,
                playRequester = playRequester,
                onPlay = onPlay,
                onAction = onAction,
                modifier =
                    Modifier.weight(1f)
                        .padding(horizontal = TvSafeArea.horizontal)
                        .padding(top = MaterialTheme.spacings.medium),
            )

            Spacer(modifier = Modifier.height(MaterialTheme.spacings.medium))
            LazyRow(
                state = episodesState,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                contentPadding = PaddingValues(horizontal = TvSafeArea.horizontal),
                modifier = Modifier.focusRestorer(episodeRequester),
            ) {
                itemsIndexed(episodes, key = { _, item -> item.id }) { index, item ->
                    // Only the card that gains or loses the selection recomposes.
                    val isSelected by
                        remember(selected, item.id) {
                            derivedStateOf { selected.value?.id == item.id }
                        }
                    EpisodeRowCard(
                        episode = item,
                        onClick = { onPlay(item, null, false) },
                        onFocus = { selection.id = item.id.asString() },
                        modifier =
                            Modifier.focusRequesterIf(isSelected, episodeRequester)
                                .focusPosition(
                                    focusPosition,
                                    ROW_EPISODES,
                                    index,
                                    item.id.asString(),
                                ),
                    )
                }
            }
        }

        RestoreFocus(position = focusPosition, ready = episodes.isNotEmpty() || emptyLoaded) {
            position ->
            // CE (#505): without episodes, the season's own chip is what can take focus.
            if (episodes.isEmpty()) {
                val seasons = state.seriesSeasons.ifEmpty { listOf(season) }
                val index = seasons.indexOfFirst { it.id == season.id }.coerceAtLeast(0)
                position.save(ROW_SEASONS, index, season.id.asString())
            }
            // First visit: no episode was focused yet, so point the default at the selected one.
            if (position.row == ROW_EPISODES && position.key == null) {
                selected.value?.let { position.save(ROW_EPISODES, 0, it.id.asString()) }
            }
            position.resolve(ROW_EPISODES, episodes.size) { i -> episodes[i].id.asString() }
            position.resolve(ROW_SEASONS, state.seriesSeasons.size) { i ->
                state.seriesSeasons[i].id.asString()
            }
            if (position.row == ROW_EPISODES) episodesState.scrollIntoView(position.column)
            if (position.row == ROW_SEASONS) seasonsState.scrollIntoView(position.column)
        }
        // After a season switch, show the episode that the row will focus.
        LaunchedEffect(season.id) {
            episodes
                .indexOf(selected.value)
                .takeIf { it >= 0 }
                ?.let { episodesState.scrollIntoView(it) }
        }
    }
}

/**
 * The season's backdrop under its two scrims. It doesn't read the selected episode, so focus moving
 * along the episodes leaves it alone (#257).
 */
@Composable
private fun SeasonBackdrop(season: Season) {
    AsyncImage(
        model = rememberDetailBackdrop(season.images.backdrop ?: season.images.showBackdrop),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            Color.Black.copy(alpha = .85f),
                            Color.Transparent,
                        ),
                    ),
                ),
    )
    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.5f to Color.Transparent,
                        1f to Color.Black.copy(alpha = .9f),
                    ),
                ),
    )
}

/**
 * The selected episode's details, technical chips and buttons. The only part of the page that
 * recomposes when focus moves along the episodes, or when the full episode loads (#257).
 */
@Composable
private fun EpisodeDetails(
    selected: State<Episode?>,
    episodeState: () -> EpisodeState,
    focusPosition: FocusPosition,
    playRequester: FocusRequester,
    onPlay: (episode: Episode, mediaSourceId: MediaSourceId?, startFromBeginning: Boolean) -> Unit,
    onAction: (EpisodeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val card = selected.value ?: return
    val loaded = episodeState().takeIf { it.episode?.id == card.id }
    // The full episode, once loaded, has the streams and versions; the card has the rest.
    val episode = loaded?.episode ?: card
    val versions = remember(episode.sources) { episode.getVersions() }
    var versionDialogOpen by remember { mutableStateOf(false) }

    // CE (#618): a hidden episode is "Episode 5", without its overview, until OK is held on it.
    val hidden = LocalSpoilers.current.hides(episode)
    Column(modifier = modifier) {
        Text(
            text = spoilerFreeName(episode, hidden),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
        Text(
            text = itemInfoLine(episode),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = .8f),
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
        if (hidden) {
            Text(
                text = spoilerFreeOverview(episode.overview, hidden = true),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = .7f),
                fontStyle = FontStyle.Italic,
                maxLines = 3,
                modifier = Modifier.width(640.dp),
            )
        } else {
            // CE (#545): a cut overview takes focus and opens in full on OK.
            TvOverviewText(
                title = episode.name,
                text = episode.overview,
                maxLines = 3,
                modifier = Modifier.width(640.dp),
            )
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
        // Reserve the chips' height, so the buttons don't jump when they load.
        Box(modifier = Modifier.height(24.dp)) {
            loaded?.let { TechnicalChips(chips = technicalChips(it.episode, it.videoMetadata)) }
        }
        Spacer(modifier = Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            verticalAlignment = Alignment.CenterVertically,
            // A plain Row needs focusGroup() for focusRestorer() to work. The first time
            // focus enters the row, it lands on Play instead of the nearest button.
            modifier = Modifier.focusRestorer(playRequester).focusGroup(),
        ) {
            val inProgress = episode.playbackPositionTicks > 0 && !episode.played
            Button(
                border = ephyraButtonBorder(),
                onClick = { onPlay(episode, null, false) },
                modifier =
                    Modifier.focusRequester(playRequester)
                        .focusPosition(focusPosition, ROW_BUTTONS, 0),
            ) {
                Icon(
                    painter = painterResource(id = CoreR.drawable.ic_play),
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text =
                        stringResource(
                            id = if (inProgress) CoreR.string.resume else CoreR.string.play,
                        ),
                )
            }
            // CE (#660): a reload on wake can end the progress under Restart.
            val restartFocus = rememberFocusHandOff()
            HandOffFocusWhenGone(restartFocus, shown = inProgress) {
                focusPosition.save(ROW_BUTTONS, 0)
                focusPosition.requestFocus()
            }
            if (inProgress) {
                Button(
                    border = ephyraButtonBorder(),
                    onClick = { onPlay(episode, null, true) },
                    modifier =
                        Modifier.focusPosition(focusPosition, ROW_BUTTONS, 1)
                            .handsOffFocus(restartFocus),
                ) {
                    Icon(
                        painter = painterResource(id = CoreR.drawable.ic_rotate_ccw),
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(id = CoreR.string.restart))
                }
            }
            IconButton(
                border = ephyraButtonBorder(),
                onClick = {
                    onAction(
                        if (episode.played) EpisodeAction.UnmarkAsPlayed
                        else EpisodeAction.MarkAsPlayed,
                    )
                },
                // Watched and Favourite act on the full episode: wait until it's there.
                enabled = loaded != null,
                modifier = Modifier.focusPosition(focusPosition, ROW_BUTTONS, 2),
            ) {
                Icon(
                    painter = painterResource(id = CoreR.drawable.ic_check),
                    contentDescription =
                        stringResource(
                            id =
                                if (episode.played) CoreR.string.unmark_as_played
                                else CoreR.string.mark_as_played,
                        ),
                    tint =
                        if (episode.played) MaterialTheme.colorScheme.tertiary
                        else LocalContentColor.current,
                )
            }
            IconButton(
                border = ephyraButtonBorder(),
                onClick = {
                    onAction(
                        if (episode.favorite) EpisodeAction.UnmarkAsFavorite
                        else EpisodeAction.MarkAsFavorite,
                    )
                },
                enabled = loaded != null,
                modifier = Modifier.focusPosition(focusPosition, ROW_BUTTONS, 3),
            ) {
                Icon(
                    painter =
                        painterResource(
                            id =
                                if (episode.favorite) CoreR.drawable.ic_heart_filled
                                else CoreR.drawable.ic_heart,
                        ),
                    contentDescription =
                        stringResource(
                            id =
                                if (episode.favorite) CoreR.string.remove_from_favorites
                                else CoreR.string.add_to_favorites,
                        ),
                    tint =
                        if (episode.favorite) MaterialTheme.colorScheme.tertiary
                        else LocalContentColor.current,
                )
            }
            if (versions.size > 1) {
                IconButton(
                    border = ephyraButtonBorder(),
                    onClick = { versionDialogOpen = true },
                    modifier = Modifier.focusPosition(focusPosition, ROW_BUTTONS, 4),
                ) {
                    Icon(
                        painter = painterResource(id = CoreR.drawable.ic_list),
                        contentDescription =
                            stringResource(id = CoreR.string.select_video_version_title),
                    )
                }
            }
        }
    }

    if (versionDialogOpen) {
        VersionDialog(
            versions = versions,
            onSelect = { mediaSourceId ->
                versionDialogOpen = false
                onPlay(episode, mediaSourceId, false)
            },
            onDismiss = { versionDialogOpen = false },
        )
    }
}

/**
 * Resolution, video codec, every HDR format (Dolby Vision and its HDR10+ fallback are separate
 * chips), and the language and format of the first audio track, with its spatial audio format (e.g.
 * "English Dolby TrueHD Atmos 7.1").
 */
private fun technicalChips(episode: Episode?, metadata: VideoMetadata?): List<String> {
    val source = episode?.sources?.firstOrNull() ?: return emptyList()
    val video = source.mediaStreams.firstOrNull { it.type == MediaStreamType.VIDEO }
    val audio = source.mediaStreams.firstOrNull { it.type == MediaStreamType.AUDIO }
    return buildList {
        video?.height?.let { add(resolutionName(it)) }
        metadata?.videoCodecs?.firstOrNull()?.let { add(it.raw) }
        metadata?.displayProfiles?.filter { it != DisplayProfile.SDR }?.forEach { add(it.raw) }
        audio?.let { stream ->
            val language = audioLanguageName(stream.language)
            val format =
                listOfNotNull(
                        audioCodecName(stream.codec),
                        metadata?.spatialAudio?.firstOrNull()?.raw,
                        metadata?.audioChannels?.firstOrNull()?.raw,
                    )
                    .joinToString(" ")
            add(listOfNotNull(language, format.ifBlank { null }).joinToString(" "))
        }
    }
}

private fun resolutionName(height: Int): String =
    when {
        height >= 2000 -> "4K"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        else -> "${height}p"
    }

/**
 * The name of an audio track's language in the app's language, or null when the track has none: no
 * code, "und" (undetermined, #415) or a code without a name. The server sends three-letter codes
 * ("nld"), which [Locale] only names by their two-letter form ("nl").
 */
internal fun audioLanguageName(code: String, locale: Locale = Locale.getDefault()): String? {
    val tag = code.trim().lowercase()
    if (tag.isEmpty() || tag == "und") return null
    val language = twoLetterLanguages[tag] ?: tag
    return Locale.forLanguageTag(language).getDisplayLanguage(locale).ifBlank { null }
}

/** ISO 639-2 codes to their ISO 639-1 form, e.g. "nld" to "nl". */
private val twoLetterLanguages: Map<String, String> by lazy {
    Locale.getISOLanguages().associateBy { Locale.forLanguageTag(it).isO3Language }
}

private fun audioCodecName(codec: String): String? =
    when (codec.lowercase()) {
        "" -> null
        "ac3" -> "Dolby Digital"
        "eac3" -> "Dolby Digital+"
        "truehd" -> "Dolby TrueHD"
        "dts" -> "DTS"
        else -> codec.uppercase()
    }

/** A chip border on the pill, where the library's default borders keep their own 8 dp shape. */
private fun pillBorder(width: Dp, color: Color) =
    Border(BorderStroke(width, color), shape = CircleShape)

@Composable
private fun TechnicalChips(chips: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        chips.forEach { chip ->
            Text(
                text = chip,
                style = MaterialTheme.typography.labelMedium,
                modifier =
                    Modifier.clip(CircleShape)
                        .background(Color.White.copy(alpha = .15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: Episode,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spoilers = LocalSpoilers.current
    val hidden = spoilers.hides(episode)
    Column(modifier = modifier.width(EPISODE_CARD_WIDTH)) {
        Surface(
            onClick = onClick,
            // CE (#618): holding OK on a hidden episode reveals it.
            onLongClick = if (hidden) ({ spoilers.reveal(episode) }) else null,
            shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.small),
            border = ClickableSurfaceDefaults.border(focusedBorder = ephyraFocusedBorder()),
            glow = ClickableSurfaceDefaults.glow(focusedGlow = ephyraFocusedGlow()),
            scale = ClickableSurfaceDefaults.scale(focusedScale = EphyraFocusScale),
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onFocus() },
        ) {
            Box {
                ItemPoster(item = episode, direction = Direction.HORIZONTAL)
                ProgressBadge(
                    item = episode,
                    modifier =
                        Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
                )
                if (
                    episode.playbackPositionTicks > 0 && episode.runtimeTicks > 0 && !episode.played
                ) {
                    val progress =
                        (episode.playbackPositionTicks.toFloat() / episode.runtimeTicks).coerceIn(
                            0f,
                            1f,
                        )
                    Box(
                        modifier =
                            Modifier.align(Alignment.BottomStart)
                                .padding(MaterialTheme.spacings.small)
                                .height(4.dp)
                                .width((EPISODE_CARD_WIDTH - 16.dp) * progress)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
        Text(
            text =
                if (hidden) {
                    spoilerFreeName(episode, hidden = true)
                } else {
                    stringResource(
                        id = CoreR.string.episode_name,
                        episode.indexNumber,
                        episode.name,
                    )
                },
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.focusRequesterIf(condition: Boolean, requester: FocusRequester): Modifier =
    if (condition) focusRequester(requester) else this

/** Scrolls only when [index] isn't on screen, so a return keeps the old scroll position. */
private suspend fun LazyListState.scrollIntoView(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
}

internal const val SEASON_EMPTY_TAG = "ce_season_empty"

private const val ROW_SEASONS = 0
private const val ROW_BUTTONS = 1
private const val ROW_EPISODES = 2

private const val DETAILS_DELAY_MS = 300L
private val EPISODE_CARD_WIDTH = 208.dp

@Preview(device = "id:tv_1080p")
@Composable
private fun SeasonScreenLayoutPreview() {
    FindroidTheme {
        SeasonScreenLayout(
            state = SeasonState(season = dummySeason, episodes = dummyEpisodes),
            loadError = null,
            onRetry = {},
            episodes = dummyEpisodes,
            selection = remember { EpisodeSelection(dummyEpisodes.first().id.asString()) },
            episodeState = {
                EpisodeState(episode = dummyEpisodes.first(), videoMetadata = dummyVideoMetadata)
            },
            onSelectSeason = {},
            onPlay = { _, _, _ -> },
            onAction = {},
        )
    }
}
