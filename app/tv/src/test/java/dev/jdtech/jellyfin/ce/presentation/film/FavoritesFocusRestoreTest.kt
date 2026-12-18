package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.jdtech.jellyfin.core.Constants
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.util.UUID
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** Focus tests and empty state verification for the CE Favorites screen (#137, ADR 0003). */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1920dp-h1080dp")
class FavoritesFocusRestoreTest {
    private val movies: List<Item> =
        (0 until 5).map {
            dummyMovie.copy(id = UUID(0, it.toLong()).toString().toItemId(), name = "Movie $it")
        }
    private val episodes: List<Item> =
        (0 until 3).map {
            dummyEpisode.copy(id = UUID(1, it.toLong()).toString().toItemId(), name = "Episode $it")
        }

    private var detailOpen by mutableStateOf(false)
    private var opened: Item? = null

    private fun ComposeUiTest.setUpFavorites(state: CollectionState) {
        setContent {
            val stateHolder = rememberSaveableStateHolder()
            FindroidTheme {
                if (detailOpen) {
                    stateHolder.SaveableStateProvider("detail") { Box {} }
                } else {
                    stateHolder.SaveableStateProvider("favorites") {
                        FavoritesScreenLayout(
                            state = state,
                            onItemClick = { item ->
                                opened = item
                                detailOpen = true
                            },
                            onRetry = {},
                        )
                    }
                }
            }
        }
    }

    private fun card(item: Item): SemanticsMatcher =
        hasAnyAncestor(hasTestTag(favoritesCardTag(item.id))) and isFocusable()

    @Test
    fun firstVisitFocusesTheFirstCard() = runComposeUiTest {
        val state =
            CollectionState(
                sections =
                    listOf(
                        CollectionSection(
                            id = Constants.FAVORITE_TYPE_MOVIES,
                            name = UiText.StringResource(CoreR.string.movies_label),
                            items = movies,
                        ),
                        CollectionSection(
                            id = Constants.FAVORITE_TYPE_EPISODES,
                            name = UiText.StringResource(CoreR.string.episodes_label),
                            items = episodes,
                        ),
                    ),
            )
        setUpFavorites(state)
        waitForIdle()

        onNode(card(movies[0])).assertIsFocused()
    }

    @Test
    fun backFocusesTheCardThatWasOpened() = runComposeUiTest {
        val state =
            CollectionState(
                sections =
                    listOf(
                        CollectionSection(
                            id = Constants.FAVORITE_TYPE_MOVIES,
                            name = UiText.StringResource(CoreR.string.movies_label),
                            items = movies,
                        ),
                        CollectionSection(
                            id = Constants.FAVORITE_TYPE_EPISODES,
                            name = UiText.StringResource(CoreR.string.episodes_label),
                            items = episodes,
                        ),
                    ),
            )
        setUpFavorites(state)
        waitForIdle()

        val target = movies[2]
        onNode(card(target)).requestFocus()
        onNode(card(target)).assertIsFocused()

        detailOpen = true
        waitForIdle()
        detailOpen = false
        waitForIdle()

        onNode(card(target)).assertIsFocused()
    }

    @Test
    fun emptyStateDisplaysExplanationAndIsFocused() = runComposeUiTest {
        val state = CollectionState(isLoading = false, sections = emptyList())
        setUpFavorites(state)
        waitForIdle()

        onNodeWithTag(FAVORITES_EMPTY_TAG).assertIsDisplayed()
        onNodeWithTag(FAVORITES_EMPTY_TAG).assertIsFocused()
        onNode(hasText("You have no favorites")).assertIsDisplayed()
        onNode(
                hasText(
                    "Select the heart icon on any movie, show, or episode to add it to your favorites.",
                ),
            )
            .assertIsDisplayed()
    }
}
