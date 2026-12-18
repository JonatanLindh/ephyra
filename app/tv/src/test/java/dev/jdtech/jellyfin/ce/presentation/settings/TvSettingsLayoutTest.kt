package dev.jdtech.jellyfin.ce.presentation.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** The details pane of a TV settings page gives focus back to the row that opened it (#419). */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1920dp-h1080dp")
class TvSettingsLayoutTest {
    private var pagesLeft = 0

    private fun select(name: Int) =
        PreferenceSelect(
            nameStringResource = name,
            backendPreference = Preference("", null),
            options = SettingsR.array.languages,
            optionValues = SettingsR.array.languages_values,
            optionsIncludeNull = true,
        )

    private fun AndroidComposeUiTest<ComponentActivity>.setUp() {
        setContent {
            // Stands in for the navigation's Back, which leaves the page.
            BackHandler { pagesLeft++ }
            FindroidTheme {
                TvSettingsLayout(
                    title = "Language",
                    groups =
                        listOf(
                            PreferenceGroup(
                                preferences =
                                    listOf(
                                        select(SettingsR.string.settings_preferred_audio_language),
                                        select(
                                            SettingsR.string.settings_preferred_subtitle_language,
                                        ),
                                    ),
                            ),
                        ),
                    onAction = {},
                )
            }
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.press(keys: List<Key>) {
        keys.forEach { key ->
            onNode(isFocused()).performKeyInput { pressKey(key) }
            waitForIdle()
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.pressBack() {
        runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.assertFocused(text: String) {
        onNode(isFocused()).assert(hasText(text, substring = true))
    }

    /** OK on the audio row, then two options down the pane, level with the subtitle row. */
    private fun AndroidComposeUiTest<ComponentActivity>.openPaneAndMoveDown() {
        assertFocused("Preferred audio language")
        press(listOf(Key.DirectionCenter))
        assertFocused("Not set")
        press(listOf(Key.DirectionDown, Key.DirectionDown))
        assertFocused("Afar")
    }

    @Test
    fun leftFromThePaneReturnsToTheRowThatOpenedIt() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            openPaneAndMoveDown()

            press(listOf(Key.DirectionLeft))

            assertFocused("Preferred audio language")
        }

    @Test
    fun backFromThePaneReturnsToTheRowAndASecondBackLeavesThePage() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            openPaneAndMoveDown()

            pressBack()
            assertFocused("Preferred audio language")
            assertEquals(0, pagesLeft)

            pressBack()
            assertEquals(1, pagesLeft)
        }

    @Test
    fun backFromARowLeavesThePageInOnePress() =
        runAndroidComposeUiTest<ComponentActivity> {
            setUp()
            assertFocused("Preferred audio language")

            pressBack()

            assertEquals(1, pagesLeft)
        }
}
