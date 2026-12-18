package dev.jdtech.jellyfin.presentation.film

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovies
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.film.presentation.collection.CollectionAction
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.film.presentation.collection.CollectionViewModel
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.film.components.CollectionGrid
import dev.jdtech.jellyfin.presentation.film.components.DownloadsOnlyLine
import dev.jdtech.jellyfin.presentation.film.components.EmptyState
import dev.jdtech.jellyfin.presentation.film.components.LoadingOrError
import dev.jdtech.jellyfin.presentation.film.components.ServerOffIndicator
import dev.jdtech.jellyfin.presentation.film.components.ServerOrErrorCard
import dev.jdtech.jellyfin.presentation.film.components.showsServerOrErrorCard
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.showsServerIndicator
import dev.jdtech.jellyfin.presentation.utils.topAndSideInsets

@Composable
fun CollectionScreen(
    collectionId: ItemId,
    collectionName: String,
    onItemClick: (item: Item) -> Unit,
    navigateBack: () -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.loadItems(collectionId) }

    CollectionScreenLayout(
        collectionName = collectionName,
        state = state,
        onAction = { action ->
            when (action) {
                is CollectionAction.OnItemClick -> onItemClick(action.item)
                is CollectionAction.OnRetryClick -> viewModel.loadItems(collectionId)
                is CollectionAction.OnBackClick -> navigateBack()
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreenLayout(
    collectionName: String,
    state: CollectionState,
    onAction: (CollectionAction) -> Unit,
    @DrawableRes emptyIcon: Int = CoreR.drawable.ic_film,
    emptyTitle: String = stringResource(CoreR.string.collection_no_media),
    emptyBody: String? = null,
    showNavigationIcon: Boolean = true,
    /**
     * CE (#281): a top-level screen (Favorites) shows the unreachable banner above its items. CE
     * (#775): and, while the server is away, that its list holds the downloads only.
     */
    serverBanner: Boolean = false,
    /**
     * CE (#775): the empty page of a list that holds the downloads only, when none are downloaded:
     * "no favourites" would not be true then.
     */
    downloadsOnlyEmptyTitle: String? = null,
    downloadsOnlyEmptyBody: String? = null,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    // CE (#281): what is on screen stays (the items, or "no favourites" from before the server
    // went away), with the unreachable banner above it. A failed load with nothing to show is the
    // error page, which says the same.
    val failedEmpty = state.sections.isEmpty() && state.error != null
    // CE (#775): the list on screen came from the downloads; a reload that failed keeps the list
    // from before and says nothing.
    val downloadsOnly = serverBanner && state.downloadsOnly && state.error == null
    // CE (#775): none downloaded. The page says it, so the line under the title does not.
    val noneDownloaded =
        downloadsOnly && state.sections.isEmpty() && downloadsOnlyEmptyTitle != null
    val shownEmptyTitle =
        if (noneDownloaded && downloadsOnlyEmptyTitle != null) downloadsOnlyEmptyTitle
        else emptyTitle
    val shownEmptyBody = if (noneDownloaded) downloadsOnlyEmptyBody else emptyBody

    Scaffold(
        modifier =
            Modifier.fillMaxSize()
                .recalculateWindowInsets()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    // CE (#775): under the title, so it holds for the whole list and the empty
                    // page alike.
                    Column {
                        Text(collectionName)
                        if (downloadsOnly && !noneDownloaded) DownloadsOnlyLine()
                    }
                },
                navigationIcon = {
                    if (showNavigationIcon) {
                        IconButton(onClick = { onAction(CollectionAction.OnBackClick) }) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = stringResource(CoreR.string.navigate_back),
                            )
                        }
                    }
                },
                actions = {
                    // CE (#775): the banner put away; not over the error page, which says it.
                    if (serverBanner && showsServerIndicator() && !failedEmpty) {
                        ServerOffIndicator()
                    }
                },
                windowInsets = topAndSideInsets,
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = topAndSideInsets,
    ) { innerPadding ->
        // CE (#775): also for the card of #571 while local network access keeps the server away.
        if (serverBanner && showsServerOrErrorCard(error = null) && !failedEmpty) {
            Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                ServerOrErrorCard(
                    error = null,
                    onShowStacktrace = {},
                    onRetryClick = { onAction(CollectionAction.OnRetryClick) },
                    modifier =
                        Modifier.padding(
                            start = MaterialTheme.spacings.default,
                            top = MaterialTheme.spacings.default,
                            end = MaterialTheme.spacings.default,
                        ),
                )
                CollectionContent(
                    state = state,
                    onAction = onAction,
                    innerPadding = PaddingValues(),
                    emptyIcon = emptyIcon,
                    emptyTitle = shownEmptyTitle,
                    emptyBody = shownEmptyBody,
                )
            }
        } else {
            CollectionContent(
                state = state,
                onAction = onAction,
                innerPadding = innerPadding,
                emptyIcon = emptyIcon,
                emptyTitle = shownEmptyTitle,
                emptyBody = shownEmptyBody,
            )
        }
    }
}

@Composable
private fun CollectionContent(
    state: CollectionState,
    onAction: (CollectionAction) -> Unit,
    innerPadding: PaddingValues,
    @DrawableRes emptyIcon: Int,
    emptyTitle: String,
    emptyBody: String?,
) {
    val contentModifier = Modifier.padding(innerPadding).fillMaxSize()
    when {
        state.sections.isNotEmpty() ->
            CollectionGrid(
                sections = state.sections,
                innerPadding = innerPadding,
                onAction = onAction,
            )
        state.isLoading || state.error != null ->
            Box(modifier = contentModifier) {
                LoadingOrError(
                    error = state.error,
                    onRetryClick = { onAction(CollectionAction.OnRetryClick) },
                )
            }
        else ->
            EmptyState(
                icon = emptyIcon,
                title = emptyTitle,
                body = emptyBody,
                modifier = contentModifier,
            )
    }
}

@PreviewScreenSizes
@Composable
private fun CollectionScreenLayoutPreview() {
    FindroidTheme {
        CollectionScreenLayout(
            collectionName = "Marvel",
            state =
                CollectionState(
                    sections =
                        listOf(
                            CollectionSection(
                                id = 0,
                                name = UiText.StringResource(CoreR.string.movies_label),
                                items = dummyMovies,
                            ),
                        ),
                ),
            onAction = {},
        )
    }
}
