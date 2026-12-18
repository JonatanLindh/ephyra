package dev.jdtech.jellyfin.ce.presentation.main

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import dev.jdtech.jellyfin.core.presentation.dummy.dummyCollections
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.core.presentation.dummy.dummyUser
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class MainScreenTest {
    private var settingsOpened = false
    private var usersOpened = false

    private var focusManager: androidx.compose.ui.focus.FocusManager? = null

    private fun AndroidComposeUiTest<ComponentActivity>.setUpMainScreen(
        showFavorites: Boolean = true,
    ) {
        settingsOpened = false
        usersOpened = false

        setContent {
            focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            FindroidTheme {
                MainScreenLayout(
                    user = dummyUser,
                    server = dummyServer,
                    libraries = dummyCollections,
                    showFavorites = showFavorites,
                    navigateToSettings = { settingsOpened = true },
                    navigateToUsers = { usersOpened = true },
                    homeContent = {
                        Box(Modifier.fillMaxSize().testTag("home_screen_content").focusable())
                    },
                    searchContent = {
                        Box(Modifier.fillMaxSize().testTag("placeholder_search").focusable())
                    },
                    favoritesContent = {
                        Box(Modifier.fillMaxSize().testTag("placeholder_favorites").focusable())
                    },
                    libraryContent = {
                        Box(
                            Modifier.fillMaxSize()
                                .testTag("library_screen_content_${it.id.asString()}")
                                .focusable(),
                        )
                    },
                )
            }
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.selectDrawerItem(testTag: String) {
        onNodeWithTag(testTag).requestFocus()
        onNodeWithTag(testTag).performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
    }

    @Test
    fun drawerItemsAreDisplayed() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            onNodeWithTag("main_drawer_content").assertIsDisplayed()
            onNodeWithTag("drawer_item_profile").assertIsDisplayed()
            onNodeWithTag("drawer_item_search").assertIsDisplayed()
            onNodeWithTag("drawer_item_home").assertIsDisplayed()
            onNodeWithTag("drawer_item_favorites").assertIsDisplayed()
            onNodeWithTag("drawer_item_settings").assertIsDisplayed()
        }

    @Test
    fun selectingSearchOpensSearchPlaceholder() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            selectDrawerItem("drawer_item_search")
            onNodeWithTag("placeholder_search").assertIsDisplayed()
        }

    @Test
    fun selectingFavoritesOpensFavoritesPlaceholder() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            selectDrawerItem("drawer_item_favorites")
            onNodeWithTag("placeholder_favorites").assertIsDisplayed()
        }

    @Test
    fun selectingLibraryOpensLibraryContent() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            val library = dummyCollections.first()
            selectDrawerItem("drawer_item_library_${library.id.asString()}")

            onNodeWithTag("library_screen_content_${library.id.asString()}").assertIsDisplayed()
        }

    @Test
    fun selectingSettingsInvokesCallback() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            selectDrawerItem("drawer_item_settings")
            assertTrue(settingsOpened)
        }

    @Test
    fun selectingProfileInvokesUsersCallback() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            selectDrawerItem("drawer_item_profile")
            assertTrue(usersOpened)
        }

    @Test
    fun backOnNonHomeDestinationReturnsToHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            // Navigate to search
            selectDrawerItem("drawer_item_search")
            onNodeWithTag("placeholder_search").assertIsDisplayed()

            // Press back via activity onBackPressedDispatcher
            runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
            waitForIdle()

            // Should return to Home
            onNode(hasTestTag("placeholder_search")).assertDoesNotExist()
            onNodeWithTag("home_screen_content").assertIsDisplayed()
        }

    private fun AndroidComposeUiTest<ComponentActivity>.pressBack() {
        runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    @Test
    fun selectingADestinationMovesFocusIntoTheContent() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            selectDrawerItem("drawer_item_search")
            onNodeWithTag("placeholder_search").assertIsFocused()
        }

    @Test
    fun backFromTheContentOfADestinationFocusesHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()
            selectDrawerItem("drawer_item_favorites")
            onNodeWithTag("placeholder_favorites").assertIsFocused()

            // The focused placeholder leaves the composition: focus must not get lost.
            pressBack()
            onNodeWithTag("home_screen_content").assertIsFocused()
        }

    @Test
    fun backOnHomeOpensTheDrawerOnHomeAndASecondBackExits() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()
            onNodeWithTag("home_screen_content").requestFocus()

            pressBack()
            onNodeWithTag("drawer_item_home").assertIsFocused()
            var finishing = activity!!.isFinishing
            assertFalse(finishing)

            pressBack()
            finishing = activity!!.isFinishing
            assertTrue(finishing)
        }

    // #411: Back from a library goes Home without passing the drawer. Entering the drawer then
    // still lands on Home, not on the library that was opened from it.
    @Test
    fun backOnHomeAfterALibraryOpensTheDrawerOnHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()
            val library = dummyCollections.first()
            selectDrawerItem("drawer_item_library_${library.id.asString()}")
            onNodeWithTag("library_screen_content_${library.id.asString()}").assertIsFocused()

            pressBack()
            onNodeWithTag("home_screen_content").assertIsFocused()

            pressBack()
            onNodeWithTag("drawer_item_home").assertIsFocused()
        }

    @Test
    fun leftFromHomeAfterALibraryFocusesHomeInTheDrawer() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()
            val library = dummyCollections.first()
            selectDrawerItem("drawer_item_library_${library.id.asString()}")

            pressBack()
            onNodeWithTag("home_screen_content").assertIsFocused()

            onNodeWithTag("home_screen_content").performKeyInput { pressKey(Key.DirectionLeft) }
            waitForIdle()
            onNodeWithTag("drawer_item_home").assertIsFocused()
        }

    @Test
    fun drawerFavoritesHiddenWhenDisabled() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen(showFavorites = false)
            waitForIdle()

            onNode(hasTestTag("drawer_item_favorites")).assertDoesNotExist()
        }

    @Test
    fun disablingFavoritesWhileOnFavoritesDestinationReturnsToHome() =
        runAndroidComposeUiTest<ComponentActivity> {
            var showFavorites by mutableStateOf(true)
            setContent {
                FindroidTheme {
                    MainScreenLayout(
                        user = dummyUser,
                        server = dummyServer,
                        libraries = dummyCollections,
                        showFavorites = showFavorites,
                        navigateToSettings = { settingsOpened = true },
                        navigateToUsers = { usersOpened = true },
                        homeContent = {
                            Box(Modifier.fillMaxSize().testTag("home_screen_content").focusable())
                        },
                        searchContent = {
                            Box(Modifier.fillMaxSize().testTag("placeholder_search").focusable())
                        },
                        favoritesContent = {
                            Box(Modifier.fillMaxSize().testTag("placeholder_favorites").focusable())
                        },
                        libraryContent = {
                            Box(
                                Modifier.fillMaxSize()
                                    .testTag("library_screen_content_${it.id.asString()}")
                                    .focusable(),
                            )
                        },
                    )
                }
            }
            waitForIdle()

            selectDrawerItem("drawer_item_favorites")
            onNodeWithTag("placeholder_favorites").assertIsDisplayed()

            runOnIdle { showFavorites = false }
            waitForIdle()

            onNode(hasTestTag("placeholder_favorites")).assertDoesNotExist()
            onNodeWithTag("home_screen_content").assertIsDisplayed()
        }

    private fun AndroidComposeUiTest<ComponentActivity>.pressDpadLeft() {
        runOnIdle { focusManager?.moveFocus(androidx.compose.ui.focus.FocusDirection.Left) }
        waitForIdle()
    }

    @Test
    fun leftFromContentFocusesActiveDrawerItem() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUpMainScreen()
            waitForIdle()

            // Home is active by default. Request focus on content, then press Left.
            onNodeWithTag("home_screen_content").requestFocus()
            pressDpadLeft()
            onNodeWithTag("drawer_item_home").assertIsFocused()

            // Navigate to Favorites
            selectDrawerItem("drawer_item_favorites")
            onNodeWithTag("placeholder_favorites").assertIsFocused()

            // Press Left from Favorites content -> lands on Favorites drawer item
            pressDpadLeft()
            onNodeWithTag("drawer_item_favorites").assertIsFocused()
        }
}
