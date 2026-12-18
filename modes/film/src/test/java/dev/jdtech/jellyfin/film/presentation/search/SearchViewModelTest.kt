package dev.jdtech.jellyfin.film.presentation.search

import dev.jdtech.jellyfin.application.catalog.port.ItemLists
import dev.jdtech.jellyfin.application.catalog.port.ItemsResult
import dev.jdtech.jellyfin.application.server.port.CurrentAccount
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.testing.FakeRoles
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val requests = mutableListOf<String>()
    private val viewModel by lazy { SearchViewModel(repository.role(), repository.role()) }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `typing a word sends one request`() =
        runTest(dispatcher) {
            "bluey".indices.forEach { end ->
                viewModel.onAction(SearchAction.Search("bluey".take(end + 1)))
                advanceTimeBy(SearchViewModel.SEARCH_DEBOUNCE_MS - 1)
            }
            advanceUntilIdle()

            assertEquals(listOf("bluey"), requests)
            assertEquals("bluey", viewModel.state.value.query)
            assertEquals(1, viewModel.state.value.items.size)
        }

    @Test
    fun `nothing is sent during the debounce`() =
        runTest(dispatcher) {
            viewModel.onAction(SearchAction.Search("bluey"))
            advanceTimeBy(SearchViewModel.SEARCH_DEBOUNCE_MS - 1)
            runCurrent()

            assertTrue(requests.isEmpty())
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `clearing the query empties the results at once`() =
        runTest(dispatcher) {
            search("bluey")
            assertEquals(1, viewModel.state.value.items.size)

            viewModel.onAction(SearchAction.Search(""))
            runCurrent()

            assertTrue(viewModel.state.value.items.isEmpty())
        }

    @Test
    fun `clearing the query drops the waiting request`() =
        runTest(dispatcher) {
            viewModel.onAction(SearchAction.Search("bluey"))
            advanceTimeBy(SearchViewModel.SEARCH_DEBOUNCE_MS - 1)
            viewModel.onAction(SearchAction.Search(""))
            advanceUntilIdle()

            assertTrue(requests.isEmpty())
        }

    private fun TestScope.search(query: String) {
        viewModel.onAction(SearchAction.Search(query))
        advanceUntilIdle()
    }

    private val repository: FakeRoles =
        FakeRoles(ItemLists::class, CurrentAccount::class) { _, method, args ->
            when (method.kotlinName) {
                "getSearchItems" -> {
                    requests += args!![0] as String
                    ItemsResult(listOf(item()))
                }
                else ->
                    throw NotImplementedError(
                        "${method.declaringClass.simpleName}.${method.kotlinName}",
                    )
            }
        }

    private fun item(): Item =
        fakeProxy(Item::class.java.classLoader, arrayOf(Item::class.java)) { _, method, _ ->
            throw NotImplementedError("Item.${method.kotlinName}")
        }
            as Item
}
