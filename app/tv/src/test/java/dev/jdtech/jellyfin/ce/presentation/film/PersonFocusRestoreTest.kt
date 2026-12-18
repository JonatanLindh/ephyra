package dev.jdtech.jellyfin.ce.presentation.film

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummyPersonDetail
import dev.jdtech.jellyfin.core.presentation.dummy.dummyShow
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.person.PersonState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.util.UUID
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** "Open → Back → same card focused" for the CE person screen (#136, ADR 0003). */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1920dp-h1080dp")
class PersonFocusRestoreTest {
    private val movies: List<dev.jdtech.jellyfin.domain.catalog.model.Movie> =
        (0 until 10).map {
            dummyMovie.copy(id = UUID(0, it.toLong()).toString().toItemId(), name = "Movie $it")
        }

    private val shows: List<dev.jdtech.jellyfin.domain.catalog.model.Show> =
        (0 until 10).map {
            dummyShow.copy(id = UUID(1, it.toLong()).toString().toItemId(), name = "Show $it")
        }

    private var detailOpen by mutableStateOf(false)
    private var opened: Item? = null

    private fun ComposeUiTest.setUpPerson(
        starredInShows: List<dev.jdtech.jellyfin.domain.catalog.model.Show> = emptyList(),
    ) {
        setContent {
            val stateHolder = rememberSaveableStateHolder()
            FindroidTheme {
                if (detailOpen) {
                    stateHolder.SaveableStateProvider("detail") { Box {} }
                } else {
                    stateHolder.SaveableStateProvider("person") {
                        PersonScreenLayout(
                            state =
                                PersonState(
                                    person = dummyPersonDetail,
                                    starredInMovies = movies,
                                    starredInShows = starredInShows,
                                    isLoading = false,
                                ),
                            onRetryClick = {},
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
        hasAnyAncestor(hasTestTag(personMediaCardTag(item.id))) and isFocusable()

    @Test
    fun firstVisitFocusesTheFirstCard() = runComposeUiTest {
        setUpPerson()
        waitForIdle()
        onNode(card(movies[0])).assertIsFocused()
    }

    @Test
    fun backFocusesTheCardThatWasOpened() = runComposeUiTest {
        setUpPerson()
        val target = movies[3]

        onNode(card(target)).requestFocus()
        onNode(card(target)).assertIsFocused()

        detailOpen = true
        waitForIdle()
        detailOpen = false
        waitForIdle()

        onNode(card(target)).assertIsFocused()
    }

    /**
     * Top of the person's name in the window; below 0 means it is scrolled off (or so far off that
     * the header is no longer composed).
     */
    private fun ComposeUiTest.nameTop(): Float =
        onAllNodesWithText(dummyPersonDetail.name)
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.positionInRoot
            ?.y ?: Float.NEGATIVE_INFINITY

    // #407: on a 1080p TV (540 dp) the header and the first row don't both fit.
    @Test
    @Config(qualifiers = "w960dp-h540dp")
    fun firstVisitKeepsTheNameOnScreen() = runComposeUiTest {
        setUpPerson()
        waitForIdle()
        onNode(card(movies[0])).assertIsFocused()
        assertTrue(nameTop() >= 0f, message = "name scrolled off: ${nameTop()}")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp")
    fun movingAlongTheFirstRowKeepsTheNameOnScreen() = runComposeUiTest {
        setUpPerson()
        waitForIdle()

        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()

        onNode(card(movies[1])).assertIsFocused()
        assertTrue(nameTop() >= 0f, message = "name scrolled off: ${nameTop()}")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp")
    fun upFromTheSecondSectionBringsTheNameBack() = runComposeUiTest {
        setUpPerson(starredInShows = shows)
        waitForIdle()

        onNode(card(movies[0])).assertIsFocused()

        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNode(card(shows[0])).assertIsFocused()
        assertTrue(nameTop() < 0f, message = "second section didn't scroll")

        onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        onNode(card(movies[0])).assertIsFocused()
        assertTrue(nameTop() >= 0f, message = "name scrolled off: ${nameTop()}")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp")
    fun backToTheFirstSectionKeepsTheNameOnScreen() = runComposeUiTest {
        setUpPerson()
        val target = movies[3]
        onNode(card(target)).requestFocus()

        detailOpen = true
        waitForIdle()
        detailOpen = false
        waitForIdle()

        onNode(card(target)).assertIsFocused()
        assertTrue(nameTop() >= 0f, message = "name scrolled off: ${nameTop()}")
    }
}
