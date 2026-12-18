package dev.jdtech.jellyfin.presentation.film

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.Density
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSection
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.core.presentation.localnetwork.LocalLocalNetworkBlock
import dev.jdtech.jellyfin.core.presentation.localnetwork.LocalNetworkBlock
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.film.presentation.home.HomeState
import dev.jdtech.jellyfin.presentation.components.ErrorDialog
import dev.jdtech.jellyfin.presentation.film.components.ErrorCard
import dev.jdtech.jellyfin.presentation.film.components.ErrorState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.setup.R as SetupR
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#571): with local network access revoked on Android 17, a server on the local network only
 * gave "Error loading data". The error card, the error page and the details dialog now say that
 * access is off and offer to allow it, and the screen loads again by itself once access is back.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h914dp")
class LocalNetworkErrorTest {
    private var blocked by mutableStateOf(true)
    private var error: Exception by mutableStateOf(SocketTimeoutException("failed to connect"))
    private var requests = 0
    private var refreshes = 0
    private var retries = 0

    private fun AndroidComposeUiTest<ComponentActivity>.string(id: Int, vararg args: Any) =
        activity!!.getString(id, *args)

    private val AndroidComposeUiTest<ComponentActivity>.deniedText: String
        get() =
            string(SetupR.string.ce_local_network_denied) +
                " " +
                string(SetupR.string.ce_local_network_denied_where, "Nearby devices")

    private fun AndroidComposeUiTest<ComponentActivity>.setScreen(
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) {
        setContent {
            val block =
                LocalNetworkBlock(
                    blocked = blocked,
                    settingName = "Nearby devices",
                    refresh = { refreshes++ },
                    request = { requests++ },
                )
            val density = LocalDensity.current
            FindroidTheme {
                CompositionLocalProvider(
                    LocalLocalNetworkBlock provides block,
                    LocalDensity provides Density(density.density, fontScale),
                ) {
                    content()
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.setErrorState() = setScreen {
        ErrorState(error = error, onRetryClick = { retries++ })
    }

    @Test
    fun theErrorPageNamesThePermissionAndOffersToAllowIt() =
        runAndroidComposeUiTest<ComponentActivity> {
            setErrorState()

            onNodeWithText(deniedText).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.retry)).assertIsDisplayed()
            onAllNodes(hasText(string(CoreR.string.show_stacktrace))).assertCountEquals(0)

            onNodeWithText(string(SetupR.string.ce_local_network_allow)).performClick()
            assertEquals(1, requests)
            assertEquals(0, retries)
        }

    @Test
    fun aServerThatIsNotBlockedKeepsTheUsualPage() =
        runAndroidComposeUiTest<ComponentActivity> {
            blocked = false
            setErrorState()

            onNodeWithText(string(CoreR.string.error_loading_data_body)).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.show_stacktrace)).assertIsDisplayed()
            onAllNodes(hasText(string(SetupR.string.ce_local_network_allow))).assertCountEquals(0)
            assertEquals(0, retries)
        }

    @Test
    fun anAnswerFromTheServerIsNotBlamedOnThePermission() =
        runAndroidComposeUiTest<ComponentActivity> {
            // Access is denied, but the server answered: HTTP 500 is not the permission's doing.
            error = ServerException.HttpStatus(500)
            setErrorState()

            onNodeWithText(string(CoreR.string.show_stacktrace)).assertIsDisplayed()
            onAllNodes(hasText(string(SetupR.string.ce_local_network_allow))).assertCountEquals(0)
        }

    @Test
    fun aConnectionErrorLooksAtThePermissionAgain() =
        runAndroidComposeUiTest<ComponentActivity> {
            blocked = false
            setErrorState()

            // The server may have changed since the last resume.
            assertEquals(1, refreshes)
        }

    @Test
    fun accessComingBackLoadsAgainOnce() =
        runAndroidComposeUiTest<ComponentActivity> {
            setErrorState()
            assertEquals(0, retries)

            blocked = false
            mainClock.advanceTimeBy(1_000)
            waitForIdle()

            assertEquals(1, retries)
        }

    @Test
    fun aRetryThatFailsForAnotherReasonShowsThatErrorAndStops() =
        runAndroidComposeUiTest<ComponentActivity> {
            setErrorState()
            blocked = false
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            assertEquals(1, retries)

            // The retry reached the network and failed again: the server is down as well.
            error = SocketTimeoutException("failed to connect, again")
            mainClock.advanceTimeBy(5_000)
            waitForIdle()
            error = ServerException.HttpStatus(503)
            mainClock.advanceTimeBy(5_000)
            waitForIdle()

            assertEquals(1, retries)
            onNodeWithText(string(CoreR.string.error_loading_data_body)).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.show_stacktrace)).assertIsDisplayed()
        }

    @Test
    fun theErrorCardNamesThePermissionAndOffersToAllowIt() =
        runAndroidComposeUiTest<ComponentActivity> {
            setScreen {
                ErrorCard(onShowStacktrace = {}, onRetryClick = { retries++ }, error = error)
            }

            onNodeWithText(string(SetupR.string.ce_local_network_off)).assertIsDisplayed()
            onNodeWithContentDescription(string(CoreR.string.retry)).assertIsDisplayed()
            onNodeWithText(string(SetupR.string.ce_local_network_allow)).performClick()
            assertEquals(1, requests)

            blocked = false
            mainClock.advanceTimeBy(1_000)
            waitForIdle()

            assertEquals(1, retries)
            onNodeWithText(string(CoreR.string.error_loading_data)).assertIsDisplayed()
            onAllNodes(hasText(string(SetupR.string.ce_local_network_allow))).assertCountEquals(0)
        }

    @Test
    fun theDetailsDialogNamesThePermissionAndKeepsShareAndClose() =
        runAndroidComposeUiTest<ComponentActivity> {
            var dismissed = 0
            setScreen {
                ErrorDialog(exception = error, onDismissRequest = { dismissed++ }, onRetry = {})
            }

            onNodeWithText(deniedText).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.share)).assertIsDisplayed()
            onNodeWithText(string(CoreR.string.close)).assertIsDisplayed()

            onNodeWithText(string(SetupR.string.ce_local_network_allow)).performClick()
            assertEquals(1, requests)
            assertEquals(1, dismissed)
        }

    /** Home lays the card over its rows and moves them down by the card's real height. */
    @Test
    fun homeRowsStartUnderTheTallerCard() =
        runAndroidComposeUiTest<ComponentActivity> { assertRowsStartUnderTheCard(fontScale = 1f) }

    @Test
    fun homeRowsStartUnderTheCardAtTwiceTheFontSize() =
        runAndroidComposeUiTest<ComponentActivity> { assertRowsStartUnderTheCard(fontScale = 2f) }

    private fun AndroidComposeUiTest<ComponentActivity>.assertRowsStartUnderTheCard(
        fontScale: Float,
    ) {
        val state =
            HomeState(
                server = dummyServer,
                resumeSection = dummyHomeSection,
                isLoading = false,
                error = error,
            )
        setScreen(fontScale) { HomeScreenLayout(state = state, onAction = {}) }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()

        val allow = onNodeWithText(string(SetupR.string.ce_local_network_allow))
        allow.assertIsDisplayed()
        val cardBottom = allow.getBoundsInRoot().bottom
        val rowTop = onNodeWithText("Continue watching").getBoundsInRoot().top
        assertTrue(
            rowTop >= cardBottom,
            message = "rows at $rowTop start above the card's end, $cardBottom",
        )
    }
}
