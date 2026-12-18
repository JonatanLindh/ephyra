package dev.jdtech.jellyfin.film.presentation.home

import dev.jdtech.jellyfin.application.catalog.service.StoredLibraries
import dev.jdtech.jellyfin.domain.catalog.model.CollectionType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.View
import java.util.UUID
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class HomeRowsOrderTest {
    private val suggestions =
        HomeItem.Suggestions(UUID.randomUUID().toString().toItemId(), emptyList())
    private val resume = section()
    private val nextUp = section()

    private fun section() =
        HomeItem.Section(
            HomeSection(
                UUID.randomUUID().toString().toItemId(),
                UiText.DynamicString(""),
                emptyList(),
            ),
        )

    private val state =
        HomeState(suggestionsSection = suggestions, resumeSection = resume, nextUpSection = nextUp)

    @Test
    fun `without an order the rows keep the default order`() {
        assertEquals(listOf(suggestions, resume, nextUp), state.orderedRows())
    }

    @Test
    fun `rows follow the stored order and hidden rows aren't there`() {
        val rows =
            state
                .copy(
                    suggestionsSection = null,
                    rowOrder = listOf("next_up", "suggestions", "continue_watching"),
                )
                .orderedRows()

        assertEquals(listOf(nextUp, resume), rows)
    }

    @Test
    fun `a row missing from the order goes at the end`() {
        val rows = state.copy(rowOrder = listOf("next_up")).orderedRows()

        assertEquals(listOf(nextUp, suggestions, resume), rows)
    }

    private fun view(id: ItemId) =
        HomeItem.ViewItem(View(id, "", emptyList(), CollectionType.Movies))

    @Test
    fun `the Latest rows of the downloads go where the first Latest row is`() {
        // CE (#1054): the order knows the server's libraries, not the stored ones.
        val movies = view(StoredLibraries.MOVIES)
        val shows = view(StoredLibraries.SHOWS)
        val away =
            state.copy(
                views = listOf(movies, shows),
                downloadsOnly = true,
                rowOrder =
                    listOf(
                        "suggestions",
                        "latest:11111111-1111-1111-1111-111111111111",
                        "next_up",
                        "latest:22222222-2222-2222-2222-222222222222",
                        "continue_watching",
                    ),
            )

        assertEquals(listOf(suggestions, movies, shows, nextUp, resume), away.orderedRows())
    }

    @Test
    fun `without a Latest row in the order the downloads go at the end`() {
        val movies = view(StoredLibraries.MOVIES)
        val away =
            state.copy(
                views = listOf(movies),
                downloadsOnly = true,
                rowOrder = listOf("next_up", "suggestions", "continue_watching"),
            )

        assertEquals(listOf(nextUp, suggestions, resume, movies), away.orderedRows())
    }

    @Test
    fun `the server's Latest rows keep their own places`() {
        val library = "11111111-1111-1111-1111-111111111111".toItemId()
        val online =
            state.copy(
                views = listOf(view(library), view(StoredLibraries.MOVIES)),
                rowOrder = listOf("latest:${library.asString()}", "suggestions"),
            )

        // Not the downloads: a library the order does not know goes at the end, as before.
        assertEquals(
            listOf(online.views[0], suggestions, resume, nextUp, online.views[1]),
            online.orderedRows(),
        )
    }
}
