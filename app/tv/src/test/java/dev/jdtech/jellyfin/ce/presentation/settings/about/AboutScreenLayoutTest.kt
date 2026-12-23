package dev.jdtech.jellyfin.ce.presentation.settings.about

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.about.AboutServer
import dev.jdtech.jellyfin.ce.ui.TvSafeArea
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.viewmodels.AboutState
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * The buttons of the TV About screen stay on screen and reachable when the sections are too long
 * for it (#1303): a server address and decoder lists that wrap over many lines pushed them below
 * the edge.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp")
class AboutScreenLayoutTest {
    private val longInfo =
        previewInfo.copy(
            versionName = "2.11.2-beta.648",
            model =
                "MiTV-AFMU0 with a model name that wraps over several lines of the column, and then over a few more so that the sections are a good deal higher than the screen",
            videoDecoders =
                listOf("av1", "h263", "h264", "hevc", "mpeg2", "mpeg4", "vp8", "vp9", "vc1", "avs"),
            dolbyVisionProfiles = listOf(4, 5, 7, 8, 9, 10),
        )

    private val longServer =
        AboutServer(
            name = "A server with a long name that wraps",
            address =
                "https://jellyfin.a-long-subdomain.example.com:8920/a/long/base/path/jellyfin/and/some/more/of/it/so/that/the/address/alone/takes/many/lines/of/the/column/on/any/tv",
            userName = "a-user-with-a-long-name@example.com",
            jellyfinVersion = "10.11.2",
        )

    private fun ComposeUiTest.setUp() {
        setContent {
            FindroidTheme {
                AboutScreenLayout(
                    state = AboutState(info = longInfo, server = longServer),
                    onLicensesClick = {},
                    onDeviceProfileClick = {},
                )
            }
        }
        waitForIdle()
    }

    @Test
    fun theButtonsAreInsideTheSafeAreaWhenTheSectionsDoNotFit() = runComposeUiTest {
        setUp()
        val bottom = onRoot().getUnclippedBoundsInRoot().bottom - TvSafeArea.vertical
        for (tag in listOf(ABOUT_LICENSES_TAG, ABOUT_DEVICE_PROFILE_TAG, ABOUT_SAVE_LOG_TAG)) {
            val bounds = onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(bounds.bottom <= bottom, "$tag ends at ${bounds.bottom}, below $bottom")
            assertTrue(
                bounds.bottom - bounds.top >= 32.dp,
                "$tag is ${bounds.bottom - bounds.top} high",
            )
        }
        // The sections end above the buttons instead of running over them.
        val info = onNodeWithTag(ABOUT_INFO_TAG).getUnclippedBoundsInRoot()
        val buttons = onNodeWithTag(ABOUT_LICENSES_TAG).getUnclippedBoundsInRoot()
        assertTrue(
            info.bottom <= buttons.top,
            "sections end at ${info.bottom}, buttons at ${buttons.top}",
        )
    }

    @Test
    fun rightReachesEveryButton() = runComposeUiTest {
        setUp()
        onNodeWithTag(ABOUT_LICENSES_TAG).assertIsFocused()
        onNodeWithTag(ABOUT_LICENSES_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag(ABOUT_DEVICE_PROFILE_TAG).assertIsFocused()
        onNodeWithTag(ABOUT_DEVICE_PROFILE_TAG).performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithTag(ABOUT_SAVE_LOG_TAG).assertIsFocused()
    }

    @Test
    fun theSectionsScrollWithTheDpadWhenTheyDoNotFit() = runComposeUiTest {
        setUp()
        val last = onNodeWithText("10.11.2")
        val areaBottom = onNodeWithTag(ABOUT_INFO_TAG).getUnclippedBoundsInRoot().bottom
        assertTrue(last.getUnclippedBoundsInRoot().bottom > areaBottom, "the sections fit: no test")

        onNodeWithTag(ABOUT_LICENSES_TAG).performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag(ABOUT_INFO_TAG).assertIsFocused()
        repeat(12) {
            onNodeWithTag(ABOUT_INFO_TAG).performKeyInput { pressKey(Key.DirectionDown) }
            waitForIdle()
        }
        // Scrolled to the end, the last row is in view and Down has gone on to the buttons.
        assertTrue(last.getUnclippedBoundsInRoot().bottom <= areaBottom, "the last row is hidden")
        onNodeWithTag(ABOUT_LICENSES_TAG).assertIsFocused()
    }

    // A lower screen, so that more than two steps are hidden.
    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h400dp")
    fun keysPressedDuringAScrollAllCount() = runComposeUiTest {
        setUp()
        onNodeWithTag(ABOUT_LICENSES_TAG).performKeyInput { pressKey(Key.DirectionUp) }
        waitForIdle()
        val row = onNodeWithText("10.11.2")
        val before = row.getUnclippedBoundsInRoot().top

        // Two presses with the clock stopped: the second arrives while the first still scrolls.
        mainClock.autoAdvance = false
        onNodeWithTag(ABOUT_INFO_TAG).performKeyInput { pressKey(Key.DirectionDown) }
        mainClock.advanceTimeBy(50)
        onNodeWithTag(ABOUT_INFO_TAG).performKeyInput { pressKey(Key.DirectionDown) }
        mainClock.autoAdvance = true
        waitForIdle()

        val moved = before - row.getUnclippedBoundsInRoot().top
        assertTrue(moved >= 190.dp, "two steps of 96 dp moved the sections $moved")
    }
}
