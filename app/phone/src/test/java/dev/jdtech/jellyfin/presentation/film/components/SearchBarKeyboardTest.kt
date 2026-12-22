package dev.jdtech.jellyfin.presentation.film.components

import android.app.Application
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import dev.jdtech.jellyfin.film.presentation.search.SearchAction
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.presentation.utils.KeyboardShortcuts
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #430: with a hardware keyboard, Tab onto the collapsed search bar on My media opened the
 * full-screen search, so the library cards were never reached, and Esc did not close it.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
@OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class SearchBarKeyboardTest {
    private var expanded by mutableStateOf(false)
    private lateinit var inputModeManager: InputModeManager

    private fun AndroidComposeUiTest<ComponentActivity>.setBar() {
        setContent {
            inputModeManager = LocalInputModeManager.current
            FilmSearchBar(
                state = SearchState(),
                expanded = expanded,
                onExpand = { expanded = it },
                onAction = {},
            )
        }
    }

    private fun AndroidComposeUiTest<ComponentActivity>.focusFromKeyboard() {
        runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }
        onNode(hasSetTextAction()).requestFocus()
        waitForIdle()
    }

    private val AndroidComposeUiTest<ComponentActivity>.field
        get() = onNode(hasSetTextAction())

    private fun AndroidComposeUiTest<ComponentActivity>.fieldText(): String {
        waitForIdle()
        return field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    }

    @Test
    fun keyboardFocusLeavesTheBarClosed() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            focusFromKeyboard()
            runOnIdle { assertFalse(expanded) }
        }

    @Test
    fun enterOpensTheFocusedBar() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            focusFromKeyboard()
            field.performKeyInput { pressKey(Key.Enter) }
            runOnIdle { assertTrue(expanded) }
        }

    @Test
    fun typingOpensTheFocusedBar() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            focusFromKeyboard()
            field.performTextInput("dra")
            runOnIdle { assertTrue(expanded) }
        }

    /** #1281: the search that was closed came back with its last query still in the field. */
    @Test
    fun closingTheSearchEmptiesTheField() =
        runAndroidComposeUiTest<ComponentActivity> {
            val searched = mutableListOf<String>()
            setContent {
                FilmSearchBar(
                    state = SearchState(),
                    expanded = expanded,
                    onExpand = { expanded = it },
                    onAction = { if (it is SearchAction.Search) searched += it.query },
                )
            }
            field.performTouchInput { click() }
            field.performTextInput("dra")
            assertEquals("dra", fieldText())

            runOnIdle { expanded = false }
            assertEquals("", fieldText())
            // The view model hears it too, so the old results go with the query.
            runOnIdle { assertEquals("", searched.last()) }

            runOnIdle { expanded = true }
            assertEquals("", fieldText())
        }

    @Test
    fun aTapOpensTheBar() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            field.performTouchInput { click() }
            runOnIdle { assertTrue(expanded) }
        }

    @Test
    fun aTapAfterTabOpensTheBar() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            focusFromKeyboard()
            field.performTouchInput { click() }
            runOnIdle { assertTrue(expanded) }
        }

    @Test
    fun aMouseClickAfterTabOpensTheBar() =
        runAndroidComposeUiTest<ComponentActivity> {
            setBar()
            focusFromKeyboard()
            field.performMouseInput { click() }
            runOnIdle { assertTrue(expanded) }
        }

    @Test
    fun escapeIsTakenOnlyWhileAScreenListens() =
        runAndroidComposeUiTest<ComponentActivity> {
            var open by mutableStateOf(true)
            setContent { if (open) KeyboardShortcuts.OnEscape { open = false } }
            waitForIdle()

            assertTrue(KeyboardShortcuts.onKeyEvent(escape(AndroidKeyEvent.ACTION_DOWN)))
            assertTrue(KeyboardShortcuts.onKeyEvent(escape(AndroidKeyEvent.ACTION_UP)))
            runOnIdle { assertFalse(open) }

            // Nothing listens once the search is closed, so Esc goes on to the views.
            assertFalse(KeyboardShortcuts.onKeyEvent(escape(AndroidKeyEvent.ACTION_DOWN)))
        }

    private fun escape(action: Int) = AndroidKeyEvent(action, AndroidKeyEvent.KEYCODE_ESCAPE)
}
