package dev.jdtech.jellyfin.ce.presentation.film

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.transitionFactory
import dev.jdtech.jellyfin.ce.ui.TvHomeSizes
import dev.jdtech.jellyfin.ce.ui.TvSafeArea
import dev.jdtech.jellyfin.ce.ui.components.TvLoadError
import dev.jdtech.jellyfin.ce.ui.focus.FocusPosition
import dev.jdtech.jellyfin.ce.ui.focus.RestoreFocus
import dev.jdtech.jellyfin.ce.ui.focus.focusPosition
import dev.jdtech.jellyfin.ce.ui.focus.rememberFocusPosition
import dev.jdtech.jellyfin.ce.ui.itemInfoLine
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSection
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSuggestions
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeView
import dev.jdtech.jellyfin.core.presentation.ephyra.EphyraMotion
import dev.jdtech.jellyfin.core.presentation.ephyra.backdropCrossfadeMillis
import dev.jdtech.jellyfin.core.presentation.posters.LocalPosterSize
import dev.jdtech.jellyfin.core.presentation.rows.animateRowItem
import dev.jdtech.jellyfin.core.presentation.rows.rememberLazyListStateAtStart
import dev.jdtech.jellyfin.core.presentation.session.LocalServerSession
import dev.jdtech.jellyfin.core.presentation.spoiler.LocalSpoilers
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeName
import dev.jdtech.jellyfin.core.presentation.spoiler.spoilerFreeOverview
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeState
import dev.jdtech.jellyfin.film.presentation.home.HomeViewModel
import dev.jdtech.jellyfin.film.presentation.home.orderedRows
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.ui.components.Direction
import dev.jdtech.jellyfin.ui.components.ItemCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * CE Home (G13): a hero area for the focused card above the rows.
 *
 * - The hero follows focus with a short delay, so scrolling fast doesn't load every backdrop. Focus
 *   changes only recompose the hero: cards write the focused item into [HeroFocus], which nothing
 *   but the hero reads.
 * - On a return the rows refresh in the background and stay on screen until the new ones are in.
 *   Focus then goes back to the same item by ID, wherever it moved (ADR 0003).
 * - The suggestions carousel is gone: the hero shows the focused card, so suggestions are a row of
 *   their own. The rows follow the order and visibility set in Settings (#142).
 * - OK on an episode opens its season (#130). Movies and shows open their page.
 * - [onRetry] runs with Retry after a failed load, for what else the start missed (#513).
 */
@Composable
fun HomeScreen(
    navigateToItem: (item: Item) -> Unit,
    onRetry: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // CE (#810): never a frame of the previous user's rows after a switch.
    val userId = LocalServerSession.current.userId

    var initialLoad by rememberSaveable { mutableStateOf(true) }
    // Not saveable on purpose: false again on every return, until that refresh is done.
    var refreshed by remember { mutableStateOf(false) }

    LaunchedEffect(true) {
        val job = viewModel.loadDataIfNeeded(silent = !initialLoad)
        if (initialLoad) {
            initialLoad = false
            job.join()
        } else {
            // On a slow server, focus goes back to the rows that are there.
            withTimeoutOrNull(REFRESH_WAIT_MS) { job.join() }
        }
        refreshed = true
    }

    HomeScreenLayout(
        state = state.shownTo(userId),
        refreshed = refreshed,
        onAction = { action ->
            when (action) {
                is HomeAction.OnItemClick -> navigateToItem(action.item)
                is HomeAction.OnRetryClick -> onRetry()
                else -> Unit
            }
            viewModel.onAction(action)
        },
        seasonBackdropUrl = viewModel::seasonBackdropUrl,
    )
}

/** The focused card. Written on focus changes and read only by the hero and its prefetch. */
@Stable
private class HeroFocus(initialRow: List<Item> = emptyList(), initialColumn: Int = 0) {
    var item by mutableStateOf<Item?>(initialRow.getOrNull(initialColumn))
        private set

    /** The focused card's row and place in it, for the prefetch. Plain fields: no recomposition. */
    var row: List<Item> = initialRow
        private set

    var column = initialColumn
        private set

    fun focus(row: List<Item>, column: Int) {
        this.row = row
        this.column = column
        item = row.getOrNull(column)
    }
}

private class HomeRow(
    val key: ItemId,
    val title: UiText,
    val items: List<Item>,
    val direction: Direction,
    // #608: Continue Watching and Next Up show the thumb, unless the user chose episode images.
    val preferThumb: Boolean = false,
)

/**
 * The rows in the order the user chose (#142). Keyed on the row, so focus restore follows a move.
 */
private fun HomeState.rows(): List<HomeRow> =
    orderedRows().mapNotNull {
        when (it) {
            is HomeItem.Section ->
                HomeRow(
                    it.id,
                    it.homeSection.name,
                    it.homeSection.items,
                    Direction.HORIZONTAL,
                    preferThumb = !useEpisodeImages,
                )
            is HomeItem.ViewItem ->
                HomeRow(
                    it.id,
                    UiText.StringResource(FilmR.string.latest_library, it.view.name),
                    it.view.items,
                    Direction.VERTICAL,
                )
            is HomeItem.Suggestions ->
                HomeRow(
                    it.id,
                    UiText.StringResource(FilmR.string.home_suggestions_title),
                    it.items,
                    Direction.VERTICAL,
                )
            HomeItem.OfflineCard -> null
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreenLayout(
    state: HomeState,
    refreshed: Boolean,
    onAction: (HomeAction) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    focusPosition: FocusPosition = rememberFocusPosition(),
    seasonBackdropUrl: (ItemId) -> String? = { null },
) {
    val rows = remember(state) { state.rows() }
    val hero =
        remember(rows.isNotEmpty()) {
            val savedKey = focusPosition.key
            val match =
                if (savedKey != null) {
                    findCard(rows, focusPosition.row, savedKey)?.let { (r, c) ->
                        rows[r].items to c
                    }
                } else null
            val (row, col) =
                match
                    ?: if (rows.isNotEmpty() && rows.first().items.isNotEmpty()) {
                        rows.first().items to 0
                    } else {
                        emptyList<Item>() to 0
                    }
            HeroFocus(row, col)
        }
    // The row states, so a return can scroll the saved card into view before focusing it.
    val rowStates = remember { mutableMapOf<ItemId, LazyListState>() }
    val rowSpec = LocalBringIntoViewSpec.current
    // CE (#1240): Small makes the hero, the row titles and the cards smaller.
    val posterSize = LocalPosterSize.current
    val titleSpacePx =
        with(LocalDensity.current) {
            (TvHomeSizes.rowTitleHeight(posterSize) + MaterialTheme.spacings.small).toPx()
        }
    val rowAtTop = remember(titleSpacePx) { rowAtTopSpec(titleSpacePx) }
    val images = rememberHeroImages(seasonBackdropUrl)

    // Loads the backdrops and logos around the focused card, once focus rests for a moment, so
    // moving one card along shows the hero straight from the memory cache (#155).
    LaunchedEffect(hero, images) {
        snapshotFlow { hero.item }
            .collectLatest { focused ->
                if (focused == null) return@collectLatest
                delay(PREFETCH_DELAY_MS)
                val row = hero.row
                images.prefetch(
                    focused,
                    neighbourIndices(hero.column, row.size, PREFETCH_NEIGHBOURS).map { row[it] },
                )
            }
    }
    DisposableEffect(images) { onDispose { images.cancel() } }

    Box(modifier = Modifier.fillMaxSize()) {
        if (rows.isEmpty()) {
            val error = state.error
            if (state.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (error != null) {
                // #405: nothing remembered and the server failed, so say so instead of a blank
                // page.
                TvLoadError(
                    error = error,
                    onRetry = { onAction(HomeAction.OnRetryClick) },
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            return@Box
        }

        HomeHero(hero = hero, images = images, size = posterSize)

        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(modifier = Modifier.height(TvHomeSizes.heroHeight(posterSize)))
            // The focused row moves up to just below the hero. The rows inside keep the default.
            CompositionLocalProvider(LocalBringIntoViewSpec provides rowAtTop) {
                // #423: the list ends at the safe area instead of padding its content, so the row
                // below the focused one doesn't show its title in the bottom margin.
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    modifier =
                        Modifier.fillMaxSize()
                            .padding(bottom = TvSafeArea.vertical)
                            .testTag("ce_home_rows"),
                ) {
                    rows.forEachIndexed { rowIndex, row ->
                        item(key = row.key) {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                HomeRowContent(
                                    row = row,
                                    rowIndex = rowIndex,
                                    focusPosition = focusPosition,
                                    hero = hero,
                                    rowStates = rowStates,
                                    posterSize = posterSize,
                                    onAction = onAction,
                                    modifier = animateRowItem(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // The card that had focus when Home was left, read once. While Home waits for the refresh,
    // the drawer moves focus into the rows, and that card must not overwrite it.
    val left = remember { Triple(focusPosition.row, focusPosition.column, focusPosition.key) }
    // Not while a Retry (#405) is loading: its rows come in one by one, and a row that arrives
    // above the focused one would push the card focus went to out of view.
    RestoreFocus(
        position = focusPosition,
        ready = refreshed && rows.isNotEmpty() && !state.isLoading,
    ) { position ->
        // The saved card may have moved, even to another row (Next up to Continue watching).
        val (leftRow, leftColumn, key) = left
        val found = key?.let { findCard(rows, leftRow, it) }
        if (found != null) {
            position.save(found.first, found.second, key)
        } else {
            val r = leftRow.coerceIn(0, rows.lastIndex)
            position.save(r, leftColumn.coerceIn(0, rows[r].items.lastIndex))
        }
        listState.scrollIntoView(position.row)
        withFrameNanos {}
        rowStates[rows[position.row].key]?.scrollIntoView(position.column)
    }
}

@Composable
private fun HomeRowContent(
    row: HomeRow,
    rowIndex: Int,
    focusPosition: FocusPosition,
    hero: HeroFocus,
    rowStates: MutableMap<ItemId, LazyListState>,
    posterSize: PosterSize,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // #393: a card that lands in front of a row at its start shows, instead of sitting out of view.
    val rowState = rememberLazyListStateAtStart(firstKey = row.items.firstOrNull()?.id)
    DisposableEffect(row.key, rowState) {
        rowStates[row.key] = rowState
        onDispose { if (rowStates[row.key] === rowState) rowStates.remove(row.key) }
    }
    val rowFocus = remember { RowFocus() }
    val cardRequesters = remember { mutableMapOf<ItemId, FocusRequester>() }
    val currentItems by rememberUpdatedState(row.items)
    // #688: when the row changes under the focused card, focus follows the card, not the place it
    // was in. The row scrolls to keep it in view while the cards slide, and the saved position and
    // the hero point at its new place. A focused card that leaves the row hands focus to the card
    // that takes its place, so focus is not lost with it.
    LaunchedEffect(row.items) {
        if (row.items.isEmpty()) return@LaunchedEffect
        val handover = rowFocus.takeHandover()
        val key = rowFocus.key
        val column =
            when {
                handover != null -> handover.coerceIn(0, row.items.lastIndex)
                key != null && rowFocus.hasFocus ->
                    row.items.indexOfFirst { it.id == key }.takeIf { it >= 0 }
                        ?: rowFocus.column.coerceIn(0, row.items.lastIndex)
                else -> return@LaunchedEffect
            }
        val item = row.items[column]
        val refocus = handover != null || item.id != key
        rowFocus.focus(item.id, column)
        focusPosition.save(rowIndex, column, item.id.asString())
        hero.focus(row.items, column)
        // The new order is laid out on the next frame.
        withFrameNanos {}
        if (!rowState.isFullyVisible(column)) rowState.animateScrollToItem(column)
        if (refocus) {
            withFrameNanos {}
            try {
                cardRequesters[item.id]?.requestFocus()
            } catch (_: IllegalStateException) {
                // Not laid out after all: focusRestorer() picks a card when the row is entered.
            }
        }
    }
    Column(modifier = modifier) {
        Text(
            text = row.title.asString(),
            style =
                if (posterSize == PosterSize.SMALL) MaterialTheme.typography.titleMedium
                else MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier.height(TvHomeSizes.rowTitleHeight(posterSize))
                    .padding(horizontal = TvSafeArea.horizontal),
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
        LazyRow(
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
            contentPadding = PaddingValues(horizontal = TvSafeArea.horizontal),
            modifier = Modifier.focusRestorer().onFocusChanged { rowFocus.hasFocus = it.hasFocus },
        ) {
            itemsIndexed(row.items, key = { _, item -> item.id }) { column, item ->
                val requester = remember { FocusRequester() }
                DisposableEffect(item.id, requester) {
                    cardRequesters[item.id] = requester
                    onDispose {
                        if (cardRequesters[item.id] === requester) cardRequesters.remove(item.id)
                    }
                }
                ItemCard(
                    item = item,
                    direction = row.direction,
                    preferThumb = row.preferThumb,
                    showSeriesName = row.direction == Direction.VERTICAL,
                    // #423: a row of posters with two title lines runs into the bottom safe area.
                    titleMaxLines = 1,
                    size = posterSize,
                    onClick = { onAction(HomeAction.OnItemClick(it)) },
                    // #688: cards fade in where they land and slide over, like on the phone (#640).
                    modifier =
                        animateRowItem()
                            .focusPosition(focusPosition, rowIndex, column, item.id.asString())
                            .focusRequester(requester)
                            .onFocusChanged { state ->
                                if (state.hasFocus) {
                                    rowFocus.focus(item.id, column)
                                    hero.focus(row.items, column)
                                } else if (
                                    rowFocus.key == item.id &&
                                        currentItems.none { it.id == item.id }
                                ) {
                                    // Removed while focused: focus went with it.
                                    rowFocus.handOver(column)
                                }
                            }
                            .testTag(homeCardTag(item.id)),
                )
            }
        }
    }
}

internal fun homeCardTag(id: ItemId) = "ce_home_card_${id.asString()}"

/**
 * Backdrop, logo (or title), info line and overview of the focused card. A card whose images are in
 * the memory cache shows straight away. Otherwise the hero waits for a prefetch that is still
 * loading, or [HERO_DELAY_MS] for focus to rest, so moving fast along a row only loads the backdrop
 * of the card it stops on.
 */
@Composable
private fun HomeHero(hero: HeroFocus, images: HeroImages, size: PosterSize) {
    val item by
        produceState<Item?>(initialValue = hero.item, hero, images) {
            snapshotFlow { hero.item }
                .collectLatest { focused ->
                    // The first card shows straight away.
                    if (value != null && focused != null && !images.isCached(focused)) {
                        if (!images.awaitPrefetch(focused)) delay(HERO_DELAY_MS)
                    }
                    value = focused
                }
        }
    val shown = item ?: return

    HeroBackdrop(item = shown, images = images)

    Column(
        verticalArrangement = Arrangement.Bottom,
        modifier =
            Modifier.fillMaxWidth(HERO_TEXT_WIDTH)
                .height(TvHomeSizes.heroHeight(size))
                .padding(
                    start = TvSafeArea.horizontal,
                    top = TvSafeArea.vertical,
                    bottom = TvHomeSizes.heroBottomPadding(size),
                )
                .testTag("ce_home_hero"),
    ) {
        HeroTitle(item = shown, images = images, size = size)
        // CE (#618): a hidden episode is "Episode 5", without its overview.
        val hidden = LocalSpoilers.current.hides(shown)
        if (shown is Episode) {
            Text(
                text = spoilerFreeName(shown, hidden),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
        Text(
            text = itemInfoLine(shown),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = .7f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (TvHomeSizes.heroShowsOverview(size) && shown.overview.isNotBlank()) {
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
            Text(
                text = spoilerFreeOverview(shown.overview, hidden),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = .8f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(HERO_OVERVIEW_WIDTH),
            )
        }
    }
}

/**
 * The backdrop at the size it's shown, top right behind the hero and the first row. It's asked from
 * the server at that width, not as the original, and decoded at that size: on a weak TV box a full
 * 4K backdrop per focus change is what makes Home stutter. The previous backdrop stays as the
 * placeholder, so the switch crossfades over [EphyraMotion.DURATION_LONG] instead of flashing the
 * background.
 */
@Composable
private fun HeroBackdrop(item: Item, images: HeroImages) {
    val previous = remember { PreviousImage() }
    val crossfadeMillis = backdropCrossfadeMillis()
    val hideStill = LocalSpoilers.current.hides(item)
    // Counts the candidates that turned out to be missing, so the next one is asked for.
    var missing by remember(item) { mutableIntStateOf(0) }
    val request =
        remember(item, images, crossfadeMillis, missing, hideStill) {
            images
                .backdrop(item, hideStill)
                ?.newBuilder()
                ?.placeholderMemoryCacheKey(previous.key)
                ?.transitionFactory(heroCrossfade(crossfadeMillis))
                ?.build()
        } ?: return
    // Faded out to the left and bottom, so it blends into the background instead of ending at an
    // edge. The background is the theme's flat surface (FindroidTheme), so the fades are gradients
    // in that colour drawn over the image: the same pixels as an alpha mask, without the offscreen
    // layer the mask needed, which the GPU redrew on every frame of the crossfade (#257).
    val background = MaterialTheme.colorScheme.surface
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { previous.key = it.result.memoryCacheKey },
            // Only when the failure moved the hero on to another candidate: any other error would
            // ask for the same image again, for ever.
            onError = { if (images.backdrop(item, hideStill)?.data != request.data) missing++ },
            modifier =
                Modifier.fillMaxWidth(HERO_BACKDROP_WIDTH).aspectRatio(16f / 9f).drawWithCache {
                    val fadeLeft = backdropFadeLeft(background)
                    val fadeBottom = backdropFadeBottom(background)
                    onDrawWithContent {
                        drawContent()
                        drawRect(fadeLeft)
                        drawRect(fadeBottom)
                    }
                },
        )
    }
}

/** The background over the backdrop's left edge, clear from 45 % of its width. */
private fun backdropFadeLeft(background: Color) =
    Brush.horizontalGradient(0f to background, .45f to background.copy(alpha = 0f))

/** The background over the backdrop's bottom half, clear at its middle. */
private fun backdropFadeBottom(background: Color) =
    Brush.verticalGradient(.5f to background.copy(alpha = 0f), 1f to background)

/** The memory cache key of the backdrop on screen. Plain field: nothing recomposes on it. */
private class PreviousImage {
    var key: MemoryCache.Key? = null
}

/** The logo, at the size it's shown, or the title while there's no logo. */
@Composable
private fun HeroTitle(item: Item, images: HeroImages, size: PosterSize) {
    val title = if (item is Episode) item.seriesName else item.name
    val logo = remember(item, images) { images.logo(item) }
    var logoFailed by remember(logo) { mutableStateOf(logo == null) }
    if (logoFailed) {
        // A title that doesn't fit on one line at the hero size shrinks until it does, or until it
        // fits on two lines within the height a logo gets, whichever leaves it larger. Only then
        // is it cut off. The line height follows the size.
        // CE (#1240): at Small, one line in a lower hero.
        val style =
            if (size == PosterSize.SMALL) MaterialTheme.typography.displaySmall
            else MaterialTheme.typography.displayMedium
        BasicText(
            text = title,
            style =
                style.copy(color = LocalContentColor.current, lineHeight = HERO_TITLE_LINE_HEIGHT),
            maxLines = TvHomeSizes.heroTitleMaxLines(size),
            overflow = TextOverflow.Ellipsis,
            autoSize =
                TextAutoSize.StepBased(
                    minFontSize = HERO_TITLE_MIN_SIZE,
                    maxFontSize = style.fontSize,
                    stepSize = 2.sp,
                ),
            modifier = Modifier.heightIn(max = TvHomeSizes.heroTitleMaxHeight(size)),
        )
    } else {
        AsyncImage(
            model = logo,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { logoFailed = true },
            modifier =
                Modifier.widthIn(max = HERO_LOGO_MAX_WIDTH)
                    .heightIn(max = TvHomeSizes.heroTitleMaxHeight(size)),
        )
    }
}

/**
 * Puts the focused row at the top of the list, just below the hero. The card asks to be shown, so
 * [titleSpace] keeps the row title above it in view.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun rowAtTopSpec(titleSpace: Float) =
    object : BringIntoViewSpec {
        override fun calculateScrollDistance(
            offset: Float,
            size: Float,
            containerSize: Float,
        ): Float = offset - titleSpace
    }

/**
 * The card of a row that has or last had focus. Plain fields, written on focus changes and read
 * only when the row's items change: nothing recomposes on focus.
 */
private class RowFocus {
    var hasFocus = false
    var key: ItemId? = null
        private set

    var column = 0
        private set

    /**
     * The column of a focused card that was removed, so the card that takes its place gets focus.
     */
    private var handover: Int? = null

    fun focus(key: ItemId, column: Int) {
        this.key = key
        this.column = column
    }

    fun handOver(column: Int) {
        handover = column
    }

    fun takeHandover(): Int? = handover.also { handover = null }
}

/** True when the item at [index] is laid out whole between the content padding. */
private fun LazyListState.isFullyVisible(index: Int): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= 0 &&
        item.offset + item.size <= info.viewportEndOffset - info.afterContentPadding
}

/**
 * The `(row, column)` of the card with [key]: in [preferredRow] if it's there, since the same item
 * can be in two rows (#688: a movie in Continue Watching that the refresh also put in Suggestions),
 * otherwise in the first row that has it.
 */
private fun findCard(rows: List<HomeRow>, preferredRow: Int, key: String): Pair<Int, Int>? {
    fun columnIn(r: Int) = rows[r].items.indexOfFirst { it.id.asString() == key }.takeIf { it >= 0 }
    val order = listOf(preferredRow).filter { it in rows.indices } + rows.indices
    return order.firstNotNullOfOrNull { r -> columnIn(r)?.let { r to it } }
}

/** Scrolls only when [index] isn't on screen, so a return keeps the old scroll position. */
private suspend fun LazyListState.scrollIntoView(index: Int) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
}

// The title and the info line may run on over the faded left part of the backdrop; the overview is
// a block of text and stays clear of the picture.
private const val HERO_TEXT_WIDTH = .75f
private const val HERO_OVERVIEW_WIDTH = .73f
private val HERO_TITLE_MIN_SIZE = 28.sp
private val HERO_TITLE_LINE_HEIGHT = 1.05.em
private const val HERO_DELAY_MS = 300L
private const val PREFETCH_DELAY_MS = 150L
private const val PREFETCH_NEIGHBOURS = 3
private const val REFRESH_WAIT_MS = 1_500L

@Preview(device = "id:tv_1080p")
@Composable
private fun HomeScreenLayoutPreview() {
    FindroidTheme {
        HomeScreenLayout(
            state =
                HomeState(
                    suggestionsSection = dummyHomeSuggestions,
                    resumeSection = dummyHomeSection,
                    views = listOf(dummyHomeView),
                    isLoading = false,
                ),
            refreshed = true,
            onAction = {},
        )
    }
}
