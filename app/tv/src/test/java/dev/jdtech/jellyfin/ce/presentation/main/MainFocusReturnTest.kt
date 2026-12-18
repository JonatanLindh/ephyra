package dev.jdtech.jellyfin.ce.presentation.main

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.ce.ui.focus.RestoreFocus
import dev.jdtech.jellyfin.ce.ui.focus.focusPosition
import dev.jdtech.jellyfin.ce.ui.focus.rememberFocusPosition
import dev.jdtech.jellyfin.core.presentation.dummy.dummyCollections
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.core.presentation.dummy.dummyUser
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #533: Back from Settings (or the profile) puts focus on the drawer item that opened it, also when
 * the content restores its own focus later, as Home does once its refresh is done. A
 * SaveableStateHolder takes Main out of the composition and back, the way Navigation 3 does.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp")
class MainFocusReturnTest {
    private var mainShown by mutableStateOf(true)
    private var homeReady by mutableStateOf(true)
    private var homeError by mutableStateOf(false)
    private var libraryReady by mutableStateOf(true)
    private var settingsOpened = false
    private var usersOpened = false

    /** Two cards that restore their focus with the real helper once [ready]. */
    @Composable
    private fun Cards(prefix: String, ready: Boolean) {
        val position = rememberFocusPosition()
        Row(Modifier.fillMaxSize()) {
            if (ready) {
                repeat(2) { column ->
                    Box(
                        Modifier.size(100.dp)
                            .focusPosition(position, 0, column)
                            .testTag("${prefix}_$column")
                            .focusable(),
                    )
                }
            }
        }
        RestoreFocus(position = position, ready = ready)
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setUp() {
        setContent {
            val stateHolder = rememberSaveableStateHolder()
            FindroidTheme {
                if (mainShown) {
                    stateHolder.SaveableStateProvider("main") {
                        MainScreenLayout(
                            user = dummyUser,
                            server = dummyServer,
                            libraries = dummyCollections,
                            navigateToSettings = { settingsOpened = true },
                            navigateToUsers = { usersOpened = true },
                            homeContent = {
                                if (homeError) {
                                    Box(Modifier.size(100.dp).testTag("home_retry").focusable())
                                } else {
                                    Cards("home", homeReady)
                                }
                            },
                            searchContent = { Cards("search", true) },
                            favoritesContent = { Cards("favorites", true) },
                            libraryContent = { Cards("library", libraryReady) },
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.press(tag: String, key: Key) {
        onNodeWithTag(tag).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** Opens a route over Main from [drawerItem] and comes back while Home is still refreshing. */
    private fun AndroidComposeUiTest<ComponentActivity>.openAndComeBack(drawerItem: String) {
        onNodeWithTag(drawerItem).requestFocus()
        press(drawerItem, Key.DirectionCenter)
        mainShown = false
        homeReady = false
        waitForIdle()
        mainShown = true
        waitForIdle()
        onNodeWithTag(drawerItem).assertIsFocused()
        // Home's refresh is done: its restore must leave the drawer item alone.
        homeReady = true
        waitForIdle()
    }

    @Test
    fun backFromSettingsKeepsFocusOnSettings() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            onNodeWithTag("home_1").requestFocus()

            openAndComeBack("drawer_item_settings")

            assertTrue(settingsOpened)
            onNodeWithTag("drawer_item_settings").assertIsFocused()
        }

    @Test
    fun backFromTheProfileKeepsFocusOnTheProfile() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            onNodeWithTag("home_1").requestFocus()

            openAndComeBack("drawer_item_profile")

            assertTrue(usersOpened)
            onNodeWithTag("drawer_item_profile").assertIsFocused()
        }

    // A skipped restore is once per visit: the next return to Main, from a card, restores again.
    @Test
    fun aLaterReturnFromACardStillRestoresTheCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            openAndComeBack("drawer_item_settings")
            onNodeWithTag("drawer_item_settings").assertIsFocused()

            // Into the content and onto the second card, which "opens a movie".
            onNodeWithTag("home_1").requestFocus()
            mainShown = false
            waitForIdle()
            mainShown = true
            waitForIdle()

            onNodeWithTag("home_1").assertIsFocused()
        }

    @Test
    fun aReturnFromACardRestoresTheCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            onNodeWithTag("home_1").requestFocus()

            mainShown = false
            homeReady = false
            waitForIdle()
            mainShown = true
            waitForIdle()
            homeReady = true
            waitForIdle()

            onNodeWithTag("home_1").assertIsFocused()
        }

    @Test
    fun movingInTheDrawerWhileHomeLoadsKeepsFocusThere() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeReady = false
            setUp()
            onNodeWithTag("drawer_item_search").requestFocus()
            press("drawer_item_search", Key.DirectionDown)
            onNodeWithTag("drawer_item_home").assertIsFocused()

            homeReady = true
            waitForIdle()

            onNodeWithTag("drawer_item_home").assertIsFocused()
        }

    // Retry leaves the composition while Home reloads, and focus lands in the drawer without the
    // user moving there: Home takes it back once its rows are in.
    @Test
    fun focusThatOnlyFellIntoTheDrawerGoesBackToHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeError = true
            setUp()
            onNodeWithTag("home_retry").requestFocus()
            onNodeWithTag("home_retry").assertIsFocused()

            homeError = false
            homeReady = false
            waitForIdle()
            // Where Android puts focus when the focused node goes away.
            onNodeWithTag("drawer_item_profile").requestFocus()
            homeReady = true
            waitForIdle()

            onNodeWithTag("home_0").assertIsFocused()
        }

    @Test
    fun firstVisitFocusesHomesFirstCard() =
        runAndroidComposeUiTest<ComponentActivity> {
            homeReady = false
            setUp()
            homeReady = true
            waitForIdle()

            onNodeWithTag("home_0").assertIsFocused()
        }

    // OK on a library that is still loading leaves focus on its drawer item until it is there.
    @Test
    fun aDestinationThatLoadsTakesFocusFromTheDrawer() =
        runAndroidComposeUiTest<ComponentActivity> {
            libraryReady = false
            setUp()
            val item = "drawer_item_library_${dummyCollections.first().id}"
            onNodeWithTag(item).requestFocus()
            press(item, Key.DirectionCenter)
            onNodeWithTag(item).assertIsFocused()

            libraryReady = true
            waitForIdle()

            onNodeWithTag("library_0").assertIsFocused()
        }
}
