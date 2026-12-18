package dev.jdtech.jellyfin.ce.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.jdtech.jellyfin.ce.presentation.film.FavoritesScreenLayout
import dev.jdtech.jellyfin.ce.presentation.film.favoritesCardTag
import dev.jdtech.jellyfin.core.Constants
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.net.SocketTimeoutException
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** The TV load error (#405): plain-words reason, Retry focused, Retry calls back. */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1920dp-h1080dp")
class TvLoadErrorTest {
    private val retry: SemanticsMatcher =
        (hasTestTag(TV_LOAD_ERROR_RETRY_TAG) or
            hasAnyAncestor(hasTestTag(TV_LOAD_ERROR_RETRY_TAG))) and isFocusable()

    private val unreachable =
        SocketTimeoutException("failed to connect to /10.0.2.2 (port 9) after 6000ms")

    @Test
    fun showsThePlainReasonAndFocusesRetry() = runComposeUiTest {
        var retries = 0
        setContent { FindroidTheme { TvLoadError(error = unreachable, onRetry = { retries++ }) } }
        waitForIdle()

        onNode(hasText("Can't reach the Jellyfin server", substring = true)).assertIsDisplayed()
        onNode(hasText("Check your connection and try again.", substring = true))
            .assertIsDisplayed()
        // Never the exception's own text.
        onNode(hasText("10.0.2.2", substring = true)).assertDoesNotExist()
        onNode(retry).assertIsFocused()

        // OK on the remote.
        onNode(retry).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(1, retries)
    }

    @Test
    fun focusesRetryAgainWhenTheErrorComesBack() = runComposeUiTest {
        var showError by mutableStateOf(true)
        setContent {
            FindroidTheme {
                if (showError) TvLoadError(error = unreachable, onRetry = {}) else Box {}
            }
        }
        waitForIdle()
        onNode(retry).assertIsFocused()

        // Retry: the page loads again (spinner), and that load fails too.
        showError = false
        waitForIdle()
        showError = true
        waitForIdle()

        onNode(retry).assertIsFocused()
    }

    @Test
    fun favoritesFocusesTheFirstCardAfterASuccessfulRetry() = runComposeUiTest {
        val movies =
            (0 until 3).map { dummyMovie.copy(id = UUID(0, it.toLong()).toString().toItemId()) }
        var state by mutableStateOf(CollectionState(isLoading = false, error = unreachable))
        setContent {
            FindroidTheme { FavoritesScreenLayout(state = state, onItemClick = {}, onRetry = {}) }
        }
        waitForIdle()
        onNodeWithTag(TV_LOAD_ERROR_TAG).assertIsDisplayed()
        onNode(retry).assertIsFocused()

        state = CollectionState(isLoading = true)
        waitForIdle()
        state =
            CollectionState(
                isLoading = false,
                sections =
                    listOf(
                        CollectionSection(
                            id = Constants.FAVORITE_TYPE_MOVIES,
                            name = UiText.StringResource(CoreR.string.movies_label),
                            items = movies,
                        ),
                    ),
            )
        waitForIdle()

        onNode(hasAnyAncestor(hasTestTag(favoritesCardTag(movies[0].id))) and isFocusable())
            .assertIsFocused()
    }
}
