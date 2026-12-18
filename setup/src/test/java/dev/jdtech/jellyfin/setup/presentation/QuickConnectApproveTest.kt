package dev.jdtech.jellyfin.setup.presentation

import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.port.QuickConnectApproval
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveAction
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveStatus
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveViewModel
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * CE (#855): the profile sheet's Quick Connect approval. It is offered only where the server has
 * Quick Connect on, sends only a whole code, and says in plain words why a code was not approved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickConnectApproveTest {
    private val scheduler = TestCoroutineScheduler()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a whole code is sent and approved`() =
        runTest(scheduler) {
            val answer = CompletableDeferred<QuickConnectApproval>()
            val repository = FakeRepository(onAuthorize = { answer.await() })
            val viewModel = QuickConnectApproveViewModel(repository)
            viewModel.load()
            runCurrent()
            assertTrue(viewModel.state.value.available)

            viewModel.onAction(QuickConnectApproveAction.OnCodeChange("12 34-56"))
            viewModel.onAction(QuickConnectApproveAction.OnSubmit)
            runCurrent()
            assertEquals(QuickConnectApproveStatus.Busy, viewModel.state.value.status)
            assertFalse(viewModel.state.value.canSubmit)

            answer.complete(QuickConnectApproval.APPROVED)
            runCurrent()

            assertEquals(listOf("123456"), repository.authorized)
            assertEquals(QuickConnectApproveStatus.Approved, viewModel.state.value.status)
        }

    @Test
    fun `a code no device waits with says so`() =
        runTest(scheduler) {
            val viewModel = submitted { QuickConnectApproval.UNKNOWN_CODE }

            assertFailedWith(SetupR.string.ce_quick_connect_approve_unknown, viewModel)
        }

    @Test
    fun `a server that cannot be reached says so`() =
        runTest(scheduler) {
            val viewModel = submitted { throw ServerException.Unreachable() }

            assertFailedWith(CoreR.string.download_error_server_unreachable, viewModel)
        }

    @Test
    fun `a refusal by the server says Quick Connect may be off`() =
        runTest(scheduler) {
            val viewModel = submitted { throw ServerException.HttpStatus(403) }

            assertFailedWith(SetupR.string.ce_quick_connect_approve_refused, viewModel)
        }

    @Test
    fun `a changed code clears the error and a short code is not sent`() =
        runTest(scheduler) {
            val viewModel = submitted { QuickConnectApproval.UNKNOWN_CODE }

            viewModel.onAction(QuickConnectApproveAction.OnCodeChange("65432"))
            viewModel.onAction(QuickConnectApproveAction.OnSubmit)
            runCurrent()

            assertEquals(QuickConnectApproveStatus.Idle, viewModel.state.value.status)
            assertEquals("65432", viewModel.state.value.code)
        }

    @Test
    fun `a server type without Quick Connect is not offered it, nor asked`() =
        runTest(scheduler) {
            val repository = FakeRepository(capabilities = ServerCapabilities.NONE)
            val viewModel = QuickConnectApproveViewModel(repository)

            viewModel.load()
            runCurrent()

            assertFalse(viewModel.state.value.available)
            assertEquals(0, repository.enabledAsked)
        }

    @Test
    fun `a server with Quick Connect turned off is not offered it`() =
        runTest(scheduler) {
            val viewModel = QuickConnectApproveViewModel(FakeRepository(enabled = { false }))

            viewModel.load()
            runCurrent()

            assertFalse(viewModel.state.value.available)
        }

    @Test
    fun `a server that cannot say whether it is on is still offered it`() =
        runTest(scheduler) {
            val viewModel =
                QuickConnectApproveViewModel(
                    FakeRepository(enabled = { throw ServerException.Timeout() }),
                )

            viewModel.load()
            runCurrent()

            assertTrue(viewModel.state.value.available)
        }

    private fun submitted(
        onAuthorize: suspend (String) -> QuickConnectApproval,
    ): QuickConnectApproveViewModel {
        val viewModel = QuickConnectApproveViewModel(FakeRepository(onAuthorize = onAuthorize))
        viewModel.onAction(QuickConnectApproveAction.OnCodeChange("123456"))
        viewModel.onAction(QuickConnectApproveAction.OnSubmit)
        scheduler.runCurrent()
        return viewModel
    }

    private fun assertFailedWith(resId: Int, viewModel: QuickConnectApproveViewModel) {
        val failed = assertIs<QuickConnectApproveStatus.Failed>(viewModel.state.value.status)
        assertEquals(resId, assertIs<UiText.StringResource>(failed.message).resId)
        // The code stays, so a typo can be fixed.
        assertEquals("123456", viewModel.state.value.code)
        assertTrue(viewModel.state.value.canSubmit)
    }

    /** The repository of a signed-in user; calls other than Quick Connect's fail. */
    private class FakeRepository(
        override val capabilities: ServerCapabilities = ServerCapabilities.ALL,
        private val enabled: suspend () -> Boolean = { true },
        private val onAuthorize: suspend (String) -> QuickConnectApproval = {
            QuickConnectApproval.APPROVED
        },
    ) : SetupRepository by unused() {
        val authorized = mutableListOf<String>()
        var enabledAsked = 0

        override suspend fun getIsQuickConnectEnabled(): Boolean {
            enabledAsked++
            return enabled()
        }

        override suspend fun authorizeQuickConnect(code: String): QuickConnectApproval {
            authorized += code
            return onAuthorize(code)
        }
    }

    private companion object {
        fun unused(): SetupRepository =
            fakeProxy(
                SetupRepository::class.java.classLoader,
                arrayOf(SetupRepository::class.java),
            ) { _, method, _ ->
                when (method.kotlinName) {
                    "toString" -> "UnusedSetupRepository"
                    "hashCode" -> 0
                    "equals" -> false
                    else -> throw UnsupportedOperationException(method.kotlinName)
                }
            }
                as SetupRepository
    }
}
