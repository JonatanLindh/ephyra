package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.jdtech.jellyfin.core.R as CoreR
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

/** "Open → Back → same card focused" for the CE collection grid (#129, ADR 0003). */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class CollectionFocusRestoreTest {
    private val movies: List<Item> =
        (0 until 20).map {
            dummyMovie.copy(id = UUID(0, it.toLong()).toString().toItemId(), name = "Movie $it")
        }

    private var detailOpen by mutableStateOf(false)
    private var opened: Item? = null

    private fun ComposeUiTest.setUpCollection() {
        val sections =
            listOf(
                CollectionSection(
                    id = 0,
                    name = UiText.StringResource(CoreR.string.movies_label),
                    items = movies,
                ),
            )
        setContent {
            val stateHolder = rememberSaveableStateHolder()
            FindroidTheme {
                if (detailOpen) {
                    stateHolder.SaveableStateProvider("detail") { Box {} }
                } else {
                    stateHolder.SaveableStateProvider("collection") {
                        CollectionScreenLayout(
                            collectionName = "Marvel",
                            state = CollectionState(sections = sections, isLoading = false),
                            onItemClick = { item ->
                                opened = item
                                detailOpen = true
                            },
                        )
                    }
                }
            }
        }
    }

    private fun card(item: Item): SemanticsMatcher =
        hasAnyAncestor(hasTestTag(collectionCardTag(item.id))) and isFocusable()

    @Test
    fun firstVisitFocusesTheFirstCard() = runComposeUiTest {
        setUpCollection()
        waitForIdle()
        onNode(card(movies[0])).assertIsFocused()
    }

    @Test
    fun backFocusesTheCardThatWasOpened() = runComposeUiTest {
        setUpCollection()
        val target = movies[12]

        // Scroll down (header is grid item 0) and focus a card there.
        onNode(hasScrollToIndexAction()).performScrollToIndex(1 + 12)
        onNode(card(target)).requestFocus()
        onNode(card(target)).assertIsFocused()

        detailOpen = true
        waitForIdle()
        detailOpen = false
        waitForIdle()

        onNode(card(target)).assertIsFocused()
    }
}
