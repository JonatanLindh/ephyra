package dev.jdtech.jellyfin.presentation.film.components

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.utils.useDockedSearch
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #439: on a tablet or an unfolded fold the open search stays docked: the field keeps the collapsed
 * bar's place and at most 720 dp (docs/tablet/4-design.md §3 and §5), the results use the whole
 * width beside it. A phone keeps the full-screen search in both orientations.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class SearchBarDockedTest {
    private val movies =
        List(8) { index ->
            dummyMovie.copy(
                id = UUID.randomUUID().toString().toItemId(),
                name = "Movie ${index + 1}",
            )
        }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `docked, the open field is capped and the results use the width`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(docked = true)

            val field = onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
            assertEquals(24f, field.left.value, absoluteTolerance = 1f)
            assertTrue(field.width <= 720.dp + 1.dp, message = "field is ${field.width} wide")

            // The sixth poster of a row of 180 dp cells lies well past the field's end.
            val sixth = onNodeWithText("Movie 6").getUnclippedBoundsInRoot()
            assertTrue(sixth.left > field.right, message = "sixth result starts at ${sixth.left}")
        }

    /** #1281: the results of a search that closed off screen are not shown under an empty field. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `an empty field shows no results`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(docked = true, query = "")

            onNodeWithText("Movie 1").assertDoesNotExist()
        }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port")
    fun `full screen, the open field spans the window`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(docked = false)

            val window = onRoot().getUnclippedBoundsInRoot()
            val field = onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
            assertEquals(window.width.value, field.width.value, absoluteTolerance = 1f)
        }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `a 10 inch tablet docks the search`() =
        runAndroidComposeUiTest<ComponentActivity> { assertDocked(true) }

    @Test
    @Config(qualifiers = "w640dp-h1024dp-port")
    fun `an 8 inch tablet in portrait docks the search`() =
        runAndroidComposeUiTest<ComponentActivity> { assertDocked(true) }

    @Test
    @Config(qualifiers = "w841dp-h701dp-land")
    fun `a fold docks the search`() =
        runAndroidComposeUiTest<ComponentActivity> { assertDocked(true) }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port")
    fun `a phone keeps the full-screen search`() =
        runAndroidComposeUiTest<ComponentActivity> { assertDocked(false) }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun `a phone in landscape keeps the full-screen search`() =
        runAndroidComposeUiTest<ComponentActivity> { assertDocked(false) }

    private fun AndroidComposeUiTest<ComponentActivity>.assertDocked(expected: Boolean) {
        var docked: Boolean? = null
        setContent { docked = useDockedSearch() }
        runOnIdle { if (expected) assertTrue(docked == true) else assertFalse(docked == true) }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.show(
        docked: Boolean,
        query: String = "movie",
    ) {
        setContent {
            FindroidTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    FilmSearchBar(
                        state = SearchState(items = movies),
                        expanded = true,
                        onExpand = {},
                        query = query,
                        onQueryChange = {},
                        onAction = {},
                        paddingStart = 24.dp,
                        paddingEnd = 24.dp,
                        docked = docked,
                    )
                }
            }
        }
        waitForIdle()
    }
}
