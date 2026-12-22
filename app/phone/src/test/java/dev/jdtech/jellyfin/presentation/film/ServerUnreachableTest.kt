package dev.jdtech.jellyfin.presentation.film

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import dev.jdtech.jellyfin.application.catalog.service.StoredLibraries
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.core.presentation.dummy.dummyCollections
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSection
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.core.presentation.localnetwork.LocalLocalNetworkBlock
import dev.jdtech.jellyfin.core.presentation.localnetwork.LocalNetworkBlock
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Trailer
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.film.presentation.collection.CollectionAction
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeState
import dev.jdtech.jellyfin.film.presentation.library.LibraryState
import dev.jdtech.jellyfin.film.presentation.media.MediaState
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.film.components.ErrorState
import dev.jdtech.jellyfin.presentation.film.components.ItemButtonsBar
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.utils.LocalServerStatus
import dev.jdtech.jellyfin.presentation.utils.ServerStatusUi
import dev.jdtech.jellyfin.setup.R as SetupR
import java.net.ConnectException
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.flowOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#281): while the server does not answer, the screens say so in a banner that leads to
 * Downloads, instead of "Error loading data" and no way on. Nothing is blocked by it.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h914dp")
class ServerUnreachableTest {
    private var status by mutableStateOf(ServerStatusUi())
    private var homeState by mutableStateOf(HomeState())
    private var error: Exception by mutableStateOf(ConnectException("Failed to connect"))
    private var localNetworkBlocked by mutableStateOf(false)
    private var downloadsOpened = 0
    private var checks = 0
    private var retries = 0

    private fun AndroidComposeUiTest<ComponentActivity>.string(id: Int) = activity!!.getString(id)

    private val AndroidComposeUiTest<ComponentActivity>.unreachableText
        get() = string(CoreR.string.download_error_server_unreachable)

    private val AndroidComposeUiTest<ComponentActivity>.downloadsLine
        get() = string(CoreR.string.ce_server_unreachable_downloads)

    private fun unreachable(confirmed: Boolean = true, hasDownloads: Boolean = true) =
        ServerStatusUi(
            unreachable = true,
            confirmedUnreachable = confirmed,
            hasDownloads = hasDownloads,
            check = { checks++ },
            openDownloads = { downloadsOpened++ },
        )

    private val loaded =
        HomeState(
            server = dummyServer.copy(name = "Stable Demo"),
            resumeSection = dummyHomeSection,
            isLoading = false,
        )

    private fun AndroidComposeUiTest<ComponentActivity>.setScreen(content: @Composable () -> Unit) {
        setContent {
            FindroidTheme {
                CompositionLocalProvider(
                    LocalServerStatus provides status,
                    LocalLocalNetworkBlock provides
                        LocalNetworkBlock(blocked = localNetworkBlocked, request = {}),
                ) {
                    content()
                }
            }
        }
        settle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.settle() {
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setHome(initial: HomeState) {
        homeState = initial
        setScreen {
            HomeScreenLayout(
                state = homeState,
                onAction = { if (it is HomeAction.OnRetryClick) retries++ },
            )
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setErrorState() = setScreen {
        ErrorState(error = error, onRetryClick = { retries++ })
    }

    private fun AndroidComposeUiTest<ComponentActivity>.assertAbsent(text: String) =
        onAllNodes(hasText(text)).assertCountEquals(0)

    // Home

    @Test
    fun homeShowsNoBannerWhileTheServerAnswers() =
        runAndroidComposeUiTest<ComponentActivity> {
            setHome(loaded)

            assertAbsent(unreachableText)
        }

    @Test
    fun homeShowsTheBannerWithoutAnyFailedLoad() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded)

            onNodeWithText(unreachableText).assertIsDisplayed()
            onNodeWithText(downloadsLine).assertIsDisplayed()
            // The rows stay: nothing is taken away.
            onNodeWithText("Stable Demo").assertIsDisplayed()
        }

    @Test
    fun theBannerLeadsToDownloadsAndRetries() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded)

            onNodeWithText(string(CoreR.string.title_download)).performClick()
            assertEquals(1, downloadsOpened)

            onNodeWithText(string(CoreR.string.retry)).performClick()
            // Retry asks the server again and loads the screen again.
            assertEquals(1, checks)
            assertEquals(1, retries)
        }

    @Test
    fun theBannerStandsInForTheRedCardWhenTheLoadFailedForThatReason() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded.copy(error = ConnectException("Failed to connect")))

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent(string(CoreR.string.error_loading_data))
        }

    @Test
    fun anAnswerWithAServerErrorKeepsTheRedCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            // HTTP 500 came from somewhere: that is an error to show, not "can't reach".
            status = unreachable()
            setHome(loaded.copy(error = ServerException.HttpStatus(500)))

            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            assertAbsent(unreachableText)
        }

    @Test
    fun withoutDownloadsTheBannerOnlySaysSoAndOffersRetry() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable(hasDownloads = false)
            setHome(loaded)

            onNodeWithText(unreachableText).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.retry)).assertIsDisplayed()
            assertAbsent(downloadsLine)
            assertAbsent(string(CoreR.string.title_download))
        }

    @Test
    fun theRowsStartUnderTheBanner() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded)

            val bannerBottom =
                onNodeWithText(string(CoreR.string.title_download)).getBoundsInRoot().bottom
            val rowTop = onNodeWithText("Continue watching").getBoundsInRoot().top
            assertTrue(
                rowTop > bannerBottom,
                message = "rows at $rowTop, banner ends at $bannerBottom",
            )
        }

    @Test
    fun theBannerGoesWhenTheServerAnswersAndHomeLoadsAgainOnce() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded.copy(error = ConnectException("Failed to connect")))
            assertEquals(0, retries)

            status = ServerStatusUi()
            settle()

            assertAbsent(unreachableText)
            assertEquals(1, retries)

            // The reload failed for another reason: that error shows, and nothing retries again.
            homeState = loaded.copy(error = ServerException.HttpStatus(500))
            settle()
            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            assertEquals(1, retries)
        }

    @Test
    fun aBannerWithNothingFailedReloadsNothingWhenTheServerReturns() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded)

            status = ServerStatusUi()
            settle()

            assertEquals(0, retries)
        }

    @Test
    fun anEmptyHomeThatFailedShowsOnePageNotTheBannerToo() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(
                HomeState(
                    server = dummyServer,
                    isLoading = false,
                    error = ConnectException("Failed to connect"),
                ),
            )

            // The Home cache is off or empty: the page says it once, with the way to Downloads.
            onAllNodes(hasText(unreachableText)).assertCountEquals(1)
            onNodeWithText(downloadsLine).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.title_download)).performClick()
            assertEquals(1, downloadsOpened)
        }

    @Test
    fun theLocalNetworkPermissionKeepsItsOwnCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Android 17 with local network access off (#571): that card names the permission.
            localNetworkBlocked = true
            status = unreachable()
            setHome(loaded.copy(error = ConnectException("Failed to connect")))

            onNodeWithText(string(SetupR.string.ce_local_network_off)).assertIsDisplayed()
            assertAbsent(unreachableText)
        }

    // Favorites

    private fun AndroidComposeUiTest<ComponentActivity>.setFavorites(state: CollectionState) =
        setScreen {
            CollectionScreenLayout(
                collectionName = "Favorites",
                state = state,
                onAction = { if (it is CollectionAction.OnRetryClick) retries++ },
                emptyTitle = "No favorites",
                showNavigationIcon = false,
                serverBanner = true,
                downloadsOnlyEmptyTitle = noneDownloadedText,
                downloadsOnlyEmptyBody = string(CoreR.string.ce_favorites_none_downloaded_body),
            )
        }

    private val AndroidComposeUiTest<ComponentActivity>.noneDownloadedText
        get() = string(CoreR.string.ce_favorites_none_downloaded)

    // Favorites with none of them downloaded (#775)

    @Test
    fun favoritesWithNoneDownloadedSaySoUnderTheBanner() =
        runAndroidComposeUiTest<ComponentActivity> {
            // The server is away and Room has no favourites: an answer, not a failed load.
            status = dismissible()
            setFavorites(CollectionState(isLoading = false, downloadsOnly = true))

            onNodeWithText(noneDownloadedText).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.ce_favorites_none_downloaded_body))
                .assertIsDisplayed()
            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent("No favorites")
            assertAbsent(string(CoreR.string.error_loading_data))
            // The page says it, so the line under the title does not too.
            assertAbsent(downloadsOnlyText)
        }

    @Test
    fun favoritesWithNoneDownloadedLetTheBannerBePutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setFavorites(CollectionState(isLoading = false, downloadsOnly = true))

            onNodeWithContentDescription(closeText).performClick()
            settle()

            assertAbsent(unreachableText)
            onNodeWithText(noneDownloadedText).assertIsDisplayed()
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()
        }

    @Test
    fun favoritesBackOnlineWithNoneShowTheUsualEmptyPage() =
        runAndroidComposeUiTest<ComponentActivity> {
            setFavorites(CollectionState(isLoading = false, downloadsOnly = false))

            onNodeWithText("No favorites").assertIsDisplayed()
            assertAbsent(noneDownloadedText)
        }

    @Test
    fun favoritesWithNothingInThemStillSayTheServerIsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setFavorites(CollectionState(isLoading = false))

            onNodeWithText(unreachableText).assertIsDisplayed()
            onNodeWithText("No favorites").assertIsDisplayed()
            onNodeWithText(string(CoreR.string.title_download)).performClick()
            assertEquals(1, downloadsOpened)
        }

    @Test
    fun favoritesThatFailedWithNothingToShowSayItOnce() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setFavorites(CollectionState(isLoading = false, error = ConnectException("Failed")))

            onAllNodes(hasText(unreachableText)).assertCountEquals(1)
        }

    // The error page of the other screens

    @Test
    fun theErrorPageLeadsToDownloadsWhileTheServerIsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setErrorState()

            onNodeWithText(unreachableText).assertIsDisplayed()
            onNodeWithText(downloadsLine).assertIsDisplayed()
            assertAbsent(string(CoreR.string.show_stacktrace))

            onNodeWithText(string(CoreR.string.title_download)).performClick()
            assertEquals(1, downloadsOpened)

            onNodeWithText(string(CoreR.string.retry)).performClick()
            assertEquals(1, checks)
            assertEquals(1, retries)
        }

    @Test
    fun theErrorPageWithoutDownloadsOffersRetryOnly() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable(hasDownloads = false)
            setErrorState()

            onNodeWithText(unreachableText).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.retry)).assertIsDisplayed()
            assertAbsent(string(CoreR.string.title_download))
            assertAbsent(downloadsLine)
        }

    @Test
    fun theErrorPageOnTheDownloadsTabDoesNotPointAtItself() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable().copy(openDownloads = null)
            setErrorState()

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent(string(CoreR.string.title_download))
        }

    @Test
    fun theErrorPageIsTheUsualOneWhileTheServerAnswers() =
        runAndroidComposeUiTest<ComponentActivity> {
            setErrorState()

            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.show_stacktrace)).assertIsDisplayed()
            assertAbsent(string(CoreR.string.title_download))
        }

    @Test
    fun anErrorTheServerSentKeepsTheUsualPageWhileTheBannerIsUp() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            error = ServerException.HttpStatus(500)
            setErrorState()

            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.show_stacktrace)).assertIsDisplayed()
        }

    @Test
    fun theErrorPageLoadsAgainOnceWhenTheServerReturns() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setErrorState()
            assertEquals(0, retries)

            status = ServerStatusUi()
            settle()
            assertEquals(1, retries)

            // Still failing, for whatever reason: the usual page, and no loop.
            settle()
            assertEquals(1, retries)
            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
        }

    // Dismissing the banner (#775)

    private var bannerShows = 0

    /** Unreachable, with dismiss and show acting on [status] as MainViewModel does. */
    private fun dismissible(hasDownloads: Boolean = true): ServerStatusUi =
        unreachable(hasDownloads = hasDownloads)
            .copy(
                dismissBanner = { status = status.copy(bannerDismissed = true) },
                showBanner = {
                    bannerShows++
                    status = status.copy(bannerDismissed = false)
                },
            )

    private val AndroidComposeUiTest<ComponentActivity>.closeText
        get() = string(CoreR.string.close)

    private val AndroidComposeUiTest<ComponentActivity>.indicatorText
        get() = string(CoreR.string.ce_server_banner_show)

    private val AndroidComposeUiTest<ComponentActivity>.downloadsOnlyText
        get() = string(CoreR.string.ce_downloads_only)

    private fun hasAnyCustomAction() = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)

    private fun AndroidComposeUiTest<ComponentActivity>.assertNoIndicator() =
        onAllNodes(hasContentDescription(indicatorText)).assertCountEquals(0)

    @Test
    fun closingTheBannerHidesItAndTheRowsMoveUp() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setHome(loaded)
            val rowTopWithBanner = onNodeWithText("Continue watching").getBoundsInRoot().top

            onNodeWithContentDescription(closeText).performClick()
            settle()

            assertAbsent(unreachableText)
            val rowTop = onNodeWithText("Continue watching").getBoundsInRoot().top
            assertTrue(
                rowTop < rowTopWithBanner,
                message = "rows at $rowTop, were at $rowTopWithBanner",
            )
        }

    @Test
    fun aSwipeSidewaysPutsTheBannerAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setHome(loaded)

            onNodeWithText(unreachableText).performTouchInput { swipeRight() }
            settle()

            assertAbsent(unreachableText)
            assertTrue(status.bannerDismissed)
        }

    @Test
    fun aShortDragLeavesTheBannerWhereItIs() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setHome(loaded)

            onNodeWithText(unreachableText).performTouchInput {
                swipe(start = centerLeft, end = centerLeft + Offset(width * 0.1f, 0f))
            }
            settle()

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertTrue(!status.bannerDismissed)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theScreenReaderCanPutTheBannerAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setHome(loaded)

            onNode(hasText(unreachableText, substring = true) and hasAnyCustomAction())
                .performCustomAccessibilityActionWithLabel(closeText)
            settle()

            assertAbsent(unreachableText)
        }

    @Test
    fun theBannerWithoutDownloadsCanBeClosedToo() =
        runAndroidComposeUiTest<ComponentActivity> {
            // The one-row layout: Retry and the close button.
            status = dismissible(hasDownloads = false)
            setHome(loaded)

            onNodeWithContentDescription(closeText).performClick()
            settle()

            assertAbsent(unreachableText)
        }

    @Test
    fun theIndicatorShowsOnlyWhileAwayAndPutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            setHome(loaded)
            assertNoIndicator()

            status = dismissible()
            settle()
            // The banner is up: no icon as well.
            assertNoIndicator()

            onNodeWithContentDescription(closeText).performClick()
            settle()
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()

            // The server answers: neither the banner nor the icon.
            status = status.copy(unreachable = false, confirmedUnreachable = false)
            settle()
            assertNoIndicator()
            assertAbsent(unreachableText)
        }

    @Test
    fun theIndicatorBringsTheBannerBack() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setHome(loaded)
            assertAbsent(unreachableText)

            onNodeWithContentDescription(indicatorText).performClick()
            settle()

            assertEquals(1, bannerShows)
            onNodeWithText(unreachableText).assertIsDisplayed()
            assertNoIndicator()
        }

    @Test
    fun theErrorPageCannotBePutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setErrorState()

            // Still the page that says the server is away, with no close button.
            onNodeWithText(unreachableText).assertIsDisplayed()
            onAllNodes(hasContentDescription(closeText)).assertCountEquals(0)
        }

    @Test
    fun anEmptyHomeThatFailedShowsNoIndicatorOverItsPage() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setHome(
                HomeState(
                    server = dummyServer,
                    isLoading = false,
                    error = ConnectException("Failed to connect"),
                ),
            )

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertNoIndicator()
        }

    @Test
    fun theRedCardForAnotherErrorHasNoCloseButton() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setHome(loaded.copy(error = ServerException.HttpStatus(500)))

            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            onAllNodes(hasContentDescription(closeText)).assertCountEquals(0)
        }

    @Test
    fun aConnectionErrorStaysQuietWithTheBannerPutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // The banner stood in for the red card; put away, nothing takes its place.
            status = dismissible().copy(bannerDismissed = true)
            setHome(loaded.copy(error = ConnectException("Failed to connect")))

            assertAbsent(unreachableText)
            assertAbsent(string(CoreR.string.error_loading_data))
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()
        }

    // "Showing downloads only" (#775)

    @Test
    fun homeDoesNotSayDownloadsOnly() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setHome(loaded)

            assertAbsent(downloadsOnlyText)
        }

    @Test
    fun favoritesLoadedWhileAwaySayTheyAreTheDownloadsOnly() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setFavorites(favorites(downloadsOnly = true))
            onNodeWithText(downloadsOnlyText).assertIsDisplayed()

            // Also with the banner put away, next to the icon that brings it back.
            onNodeWithContentDescription(closeText).performClick()
            settle()
            onNodeWithText(downloadsOnlyText).assertIsDisplayed()
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()
        }

    @Test
    fun favoritesFromTheServerSayNothingWhileItIsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Loaded while the server answered; the reload for the outage has not come back yet.
            status = unreachable()
            setFavorites(favorites(downloadsOnly = false))

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent(downloadsOnlyText)
        }

    @Test
    fun aStaleFavoritesListWithAnErrorSaysNothing() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Nothing downloaded: the reload failed and the full list from before stays.
            status = unreachable()
            setFavorites(favorites(downloadsOnly = false).copy(error = ConnectException("Failed")))

            onNodeWithText("Favorite movie").assertIsDisplayed()
            assertAbsent(downloadsOnlyText)
        }

    private fun favorites(downloadsOnly: Boolean) =
        CollectionState(
            sections =
                listOf(
                    CollectionSection(
                        id = 0,
                        name = UiText.StringResource(CoreR.string.movies_label),
                        items = listOf(dummyMovie.copy(name = "Favorite movie")),
                    ),
                ),
            isLoading = false,
            downloadsOnly = downloadsOnly,
        )

    // Media and a library: the stored libraries are the downloads, whatever the server does

    private val storedLibraries =
        listOf(
            dummyCollections[0].copy(id = StoredLibraries.MOVIES),
            dummyCollections[1].copy(id = StoredLibraries.SHOWS),
        )

    private fun AndroidComposeUiTest<ComponentActivity>.setMedia(state: MediaState) = setScreen {
        MediaScreenLayout(
            state = state,
            searchState = SearchState(),
            searchExpanded = false,
            onSearchExpand = {},
            searchQuery = "",
            onSearchQueryChange = {},
            onAction = {},
            onSearchAction = {},
        )
    }

    @Test
    fun mediaWithTheStoredLibrariesSaysDownloadsOnly() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable()
            setMedia(MediaState(libraries = storedLibraries))

            onNodeWithText(downloadsOnlyText).assertIsDisplayed()
        }

    @Test
    fun mediaWithTheRealLibrariesSaysNothingWhileTheServerIsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Loaded online; the quiet reload failed because nothing is downloaded.
            status = unreachable()
            setMedia(MediaState(libraries = dummyCollections))

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent(downloadsOnlyText)
        }

    private fun AndroidComposeUiTest<ComponentActivity>.setLibrary(
        downloadsOnly: Boolean,
        items: PagingData<Item> = PagingData.from(listOf<Item>(dummyMovie)),
    ) = setScreen {
        LibraryScreenLayout(
            libraryName = "Movies",
            state = LibraryState(items = flowOf(items)),
            onAction = {},
            downloadsOnly = downloadsOnly,
        )
    }

    /** A real library whose first load found the server away. */
    private val failedLibrary: PagingData<Item>
        get() =
            PagingData.from(
                emptyList(),
                sourceLoadStates =
                    LoadStates(
                        refresh = LoadState.Error(ConnectException("Failed to connect")),
                        prepend = LoadState.NotLoading(endOfPaginationReached = false),
                        append = LoadState.NotLoading(endOfPaginationReached = false),
                    ),
            )

    @Test
    fun aRealLibrarySaysNothingWhileTheServerIsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Its pages from the server stay in memory.
            status = unreachable()
            setLibrary(downloadsOnly = false)

            assertAbsent(downloadsOnlyText)
        }

    @Test
    fun aStoredLibrarySaysDownloadsOnlyAlsoWithTheServerBack() =
        runAndroidComposeUiTest<ComponentActivity> {
            setLibrary(downloadsOnly = true)

            onNodeWithText(downloadsOnlyText).assertIsDisplayed()
        }

    @Test
    fun favoritesThatFailedSayNeitherDownloadsOnlyNorShowTheIcon() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setFavorites(CollectionState(isLoading = false, error = ConnectException("Failed")))

            onNodeWithText(unreachableText).assertIsDisplayed()
            assertAbsent(downloadsOnlyText)
            assertNoIndicator()
        }

    @Test
    fun aCollectionIsNotTheDownloadsOnly() =
        runAndroidComposeUiTest<ComponentActivity> {
            // A collection screen (not Favorites) has no banner and no line.
            status = unreachable()
            setScreen {
                CollectionScreenLayout(
                    collectionName = "Marvel",
                    state = CollectionState(isLoading = false),
                    onAction = {},
                )
            }

            assertAbsent(downloadsOnlyText)
        }

    // Only over content can the banner be put away (#775)

    @Test
    fun mediaWithNothingOnScreenKeepsTheBannerEvenWhenItWasPutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // No downloads and nothing loaded before the server went away.
            status = dismissible().copy(bannerDismissed = true)
            setMedia(MediaState(error = ConnectException("Failed to connect")))

            onNodeWithText(unreachableText).assertIsDisplayed()
            onAllNodes(hasContentDescription(closeText)).assertCountEquals(0)
            onAllNodes(hasText(unreachableText) and hasAnyCustomAction()).assertCountEquals(0)
            assertNoIndicator()
        }

    @Test
    fun mediaWithLibrariesLetsTheBannerBePutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible()
            setMedia(MediaState(libraries = storedLibraries))

            onNodeWithContentDescription(closeText).performClick()
            settle()

            assertAbsent(unreachableText)
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()
        }

    @Test
    fun aLibraryWhoseFirstLoadFailedKeepsTheBanner() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setLibrary(downloadsOnly = false, items = failedLibrary)

            onNodeWithText(unreachableText).assertIsDisplayed()
            onAllNodes(hasContentDescription(closeText)).assertCountEquals(0)
            assertNoIndicator()
        }

    @Test
    fun aLibraryWithItemsLetsTheBannerBePutAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = dismissible().copy(bannerDismissed = true)
            setLibrary(downloadsOnly = false)

            assertAbsent(unreachableText)
            onNodeWithContentDescription(indicatorText).assertIsDisplayed()
        }

    // Local network access off while the downloads are on screen (#775, #571)

    private val AndroidComposeUiTest<ComponentActivity>.localNetworkOffText
        get() = string(SetupR.string.ce_local_network_off)

    @Test
    fun favoritesFromTheDownloadsStillOfferToAllowLocalNetworkAccess() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Room answered, so no load failed: the card of #571 says what keeps the server away.
            localNetworkBlocked = true
            status = dismissible()
            setFavorites(favorites(downloadsOnly = true))

            onNodeWithText(localNetworkOffText).assertIsDisplayed()
            assertAbsent(unreachableText)
            // Not something to put away, and no details of an error that is not there.
            onAllNodes(hasContentDescription(closeText)).assertCountEquals(0)
            onAllNodes(hasContentDescription(string(CoreR.string.show_stacktrace)))
                .assertCountEquals(0)
            assertNoIndicator()
        }

    @Test
    fun mediaMakesRoomForTheLocalNetworkCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            localNetworkBlocked = true
            status = dismissible().copy(bannerDismissed = true)
            setMedia(MediaState(libraries = storedLibraries))

            val cardBottom = onNodeWithText(localNetworkOffText).getBoundsInRoot().bottom
            val libraryTop = onNodeWithText(storedLibraries[0].name).getBoundsInRoot().top
            assertTrue(
                libraryTop > cardBottom,
                message = "library at $libraryTop, card ends at $cardBottom",
            )
        }

    @Test
    fun theLocalNetworkCardRetriesAndAsksTheServerAgain() =
        runAndroidComposeUiTest<ComponentActivity> {
            localNetworkBlocked = true
            status = dismissible()
            setFavorites(favorites(downloadsOnly = true))

            onNodeWithContentDescription(string(CoreR.string.retry)).performClick()

            assertEquals(1, checks)
            assertEquals(1, retries)
        }

    // Download and trailer buttons

    private fun AndroidComposeUiTest<ComponentActivity>.setButtons() = setScreen {
        ItemButtonsBar(
            item =
                dummyMovie.copy(
                    canDownload = true,
                    trailers = listOf(Trailer(name = null, url = "https://example.org/t")),
                ),
            onPlayClick = {},
            onMarkAsPlayedClick = {},
            onMarkAsFavoriteClick = {},
            onDownloadClick = {},
            onDownloadCancelClick = {},
            onDownloadDeleteClick = {},
            onTrailerClick = {},
            downloaderState = DownloaderState(),
            isDownloaded = false,
        )
    }

    private fun AndroidComposeUiTest<ComponentActivity>.assertButtons(shown: Boolean) {
        val count = if (shown) 1 else 0
        onAllNodes(hasContentDescription(string(CoreR.string.download_button_description)))
            .assertCountEquals(count)
        onAllNodes(hasContentDescription(string(CoreR.string.trailer_button_description)))
            .assertCountEquals(count)
    }

    @Test
    fun downloadAndTrailerShowWhileTheServerAnswers() =
        runAndroidComposeUiTest<ComponentActivity> {
            setButtons()

            assertButtons(shown = true)
        }

    @Test
    fun oneFailedProbeAloneDoesNotTakeTheButtonsAway() =
        runAndroidComposeUiTest<ComponentActivity> {
            // A slow server looks like this for a moment: the banner may show, the buttons stay.
            status = unreachable(confirmed = false)
            setButtons()

            assertButtons(shown = true)
        }

    @Test
    fun theButtonsGoOnceTheServerIsKnownToBeAwayAndComeBack() =
        runAndroidComposeUiTest<ComponentActivity> {
            status = unreachable(confirmed = true)
            setButtons()
            assertButtons(shown = false)
            // Play stays: a download plays without the server.
            onNodeWithContentDescription(string(CoreR.string.play_button_description))
                .assertExists()

            status = ServerStatusUi()
            settle()
            assertButtons(shown = true)
        }
}
