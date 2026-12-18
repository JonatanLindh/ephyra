package dev.jdtech.jellyfin.setup.presentation

import android.app.Application
import android.content.Context
import dev.jdtech.jellyfin.di.AppPreferencesCurrentServerId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.setup.domain.FakeLocalNetworkAccess
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import dev.jdtech.jellyfin.setup.presentation.addserver.AddServerAction
import dev.jdtech.jellyfin.setup.presentation.addserver.AddServerViewModel
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#404): the TV Add server screen passes the field as typed, so an address with spaces around
 * it failed with "Server not found". The ViewModel trims it, for the phone and TV alike.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class AddServerAddressTrimTest {
    private val addedAddresses = mutableListOf<String>()

    private val repository =
        fakeProxy(SetupRepository::class.java.classLoader, arrayOf(SetupRepository::class.java)) {
            _,
            method,
            args ->
            when (method.kotlinName) {
                "addServer" -> {
                    addedAddresses.add(args[0] as String)
                    Server(
                        id = "s".toServerId(),
                        name = "Demo",
                        currentServerAddressId = null,
                        currentUserId = null,
                    )
                }
                "toString" -> "FakeSetupRepository"
                else -> throw UnsupportedOperationException(method.kotlinName)
            }
        }
            as SetupRepository

    private val appPreferences =
        AppPreferences(
            RuntimeEnvironment.getApplication()
                .getSharedPreferences("add-server-trim-test", Context.MODE_PRIVATE),
        )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `an address with spaces around it reaches the repository trimmed`() = runTest {
        val viewModel =
            AddServerViewModel(
                repository,
                AppPreferencesCurrentServerId(appPreferences),
                FakeLocalNetworkAccess(),
            )

        viewModel.onAction(AddServerAction.OnConnectClick("  demo.jellyfin.org/stable  "))

        assertEquals(listOf("demo.jellyfin.org/stable"), addedAddresses)
        assertEquals("s", appPreferences.getValue(appPreferences.currentServer))
    }
}
