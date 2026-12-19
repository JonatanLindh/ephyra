package dev.jdtech.jellyfin

import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.core.presentation.dummy.dummySeason
import dev.jdtech.jellyfin.core.presentation.dummy.dummyShow
import dev.jdtech.jellyfin.domain.catalog.model.BoxSet
import dev.jdtech.jellyfin.domain.catalog.model.Folder
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.common.model.toItemId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** Which page each kind of item opens on TV (#1220: a season opened nothing from Home). */
class ItemRoutesTest {

    @Test
    fun `a season opens its season page, with its show`() {
        assertEquals(
            SeasonRoute(seasonId = dummySeason.id, seriesId = dummySeason.seriesId),
            itemRoute(dummySeason),
        )
    }

    @Test
    fun `an episode opens on its season page`() {
        assertEquals(EpisodeRoute(episodeId = dummyEpisode.id), itemRoute(dummyEpisode))
    }

    @Test
    fun `a movie, a show and a collection open their own pages`() {
        assertEquals(MovieRoute(dummyMovie.id), itemRoute(dummyMovie))
        assertEquals(ShowRoute(dummyShow.id), itemRoute(dummyShow))
        val boxSet = BoxSet(id = ID.toItemId(), name = "Trilogy", images = ItemImages())
        assertEquals(
            CollectionRoute(collectionId = boxSet.id, collectionName = "Trilogy"),
            itemRoute(boxSet),
        )
    }

    @Test
    fun `a folder is left to the library screen`() {
        val folder =
            Folder(
                id = ID.toItemId(),
                name = "Extras",
                played = false,
                favorite = false,
                unplayedItemCount = null,
                images = ItemImages(),
            )
        assertNull(itemRoute(folder))
    }

    private companion object {
        const val ID = "00000000-0000-0000-0000-000000000001"
    }
}
