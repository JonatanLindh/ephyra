package dev.jdtech.jellyfin

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.StateRestorationTester
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #394: Home's search button opens the search on the My media tab. Leaving that search returned to
 * My media instead of Home. The rules are the same with or without the rail beside a docked search
 * (#439); the rail only makes tab picks possible while the search is open.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class MediaSearchTest {
    private val expanded = mutableStateOf(false)
    private val query = mutableStateOf("")
    private val search = MediaSearch(expanded, mutableStateOf(false), query)

    private fun homeSearchButton() = search.openFromHome()

    /** #1281: the search that was closed came back with its last query still in the field. */
    @Test
    fun closingTheSearchForgetsItsQuery() =
        runAndroidComposeUiTest<ComponentActivity> {
            search.onTabClick(MediaRoute, current = MediaRoute)
            query.value = "dra"

            search.setExpanded(false)

            assertEquals("", query.value)
        }

    /** #1281: the bar is not on screen when another tab closes the search, so it can't forget. */
    @Test
    fun aSearchLeftForAnotherTabIsEmptyWhenHomeOpensItAgain() =
        runAndroidComposeUiTest<ComponentActivity> {
            search.onTabClick(MediaRoute, current = MediaRoute)
            query.value = "dra"

            search.onTopLevelRoute(HomeRoute)
            homeSearchButton()

            assertTrue(expanded.value)
            assertEquals("", query.value)
        }

    @Test
    fun anOpenSearchKeepsItsQuery() =
        runAndroidComposeUiTest<ComponentActivity> {
            search.onTabClick(MediaRoute, current = MediaRoute)
            query.value = "dra"

            // Coming back from a result: the tab is still My media and the search still open.
            search.onTopLevelRoute(MediaRoute)

            assertEquals("dra", query.value)
        }

    @Test
    fun closingASearchOpenedOnHomeGoesBackToHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeSearchButton()

            assertEquals(HomeRoute, search.setExpanded(false))
            assertFalse(expanded.value)
        }

    @Test
    fun closingASearchOpenedOnMyMediaStaysThere() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Bottom bar or rail: a second press on My media opens its search.
            search.onTabClick(MediaRoute, current = HomeRoute)
            search.onTabClick(MediaRoute, current = MediaRoute)
            assertTrue(expanded.value)

            assertNull(search.setExpanded(false))
        }

    @Test
    fun openingTheBarOnMyMediaStaysThere() =
        runAndroidComposeUiTest<ComponentActivity> {
            search.onTabClick(MediaRoute, current = HomeRoute)

            assertNull(search.setExpanded(true))
            assertNull(search.setExpanded(false))
        }

    @Test
    fun goingBackToHomeOnceForgetsWhereTheSearchCameFrom() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeSearchButton()
            assertEquals(HomeRoute, search.setExpanded(false))

            // Later, on the My media tab itself.
            search.onTabClick(MediaRoute, current = HomeRoute)
            search.setExpanded(true)
            assertNull(search.setExpanded(false))
        }

    @Test
    fun withTheRailPickingMyMediaMakesItAMyMediaSearch() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeSearchButton()

            // The rail stays beside a docked search, so My media can be picked while it is open.
            search.onTabClick(MediaRoute, current = MediaRoute)

            assertTrue(expanded.value)
            assertNull(search.setExpanded(false))
        }

    @Test
    fun withTheRailPickingAnotherTabClosesAndForgets() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeSearchButton()

            search.onTabClick(DownloadsRoute, current = MediaRoute)
            search.onTopLevelRoute(DownloadsRoute)
            assertFalse(expanded.value)

            search.onTabClick(MediaRoute, current = DownloadsRoute)
            search.setExpanded(true)
            assertNull(search.setExpanded(false))
        }

    @Test
    fun theOriginSurvivesRecreation() =
        runAndroidComposeUiTest<ComponentActivity> {
            val restorationTester = StateRestorationTester(this)
            lateinit var fromHome: MutableState<Boolean>
            lateinit var open: MutableState<Boolean>
            restorationTester.setContent {
                open = rememberSearchExpanded()
                fromHome = rememberSearchFromHome()
            }

            runOnIdle { MediaSearch(open, fromHome).openFromHome() }
            restorationTester.emulateSaveAndRestore()

            runOnIdle { assertEquals(HomeRoute, MediaSearch(open, fromHome).setExpanded(false)) }
        }
}
