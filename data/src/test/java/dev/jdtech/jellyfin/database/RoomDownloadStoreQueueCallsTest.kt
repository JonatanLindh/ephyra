package dev.jdtech.jellyfin.database

import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.models.ItemSourceEntity
import dev.jdtech.jellyfin.testing.asItemId
import dev.jdtech.jellyfin.testing.fakeProxy
import dev.jdtech.jellyfin.testing.kotlinName
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/**
 * #970, ADR 0003 step 6: the two calls the download queue makes to the download store, on the Room
 * side. The queue's tests moved to `application`, where they fake the store's port; before, they
 * ran over this store with a fake DAO, and so also checked what it does with these calls.
 */
class RoomDownloadStoreQueueCallsTest {
    private val itemId = "11111111-1111-1111-1111-111111111111".toItemId()
    private val calls = mutableListOf<Pair<String, ItemId>>()

    private val partial =
        ItemSourceEntity(
            id = "source".toMediaSourceId(),
            itemId = itemId,
            name = "Original",
            type = ItemSourceType.LOCAL,
            path = "/downloads/Show/S01/S01E01 - Episode.ts.download",
            downloadId = 42L,
        )

    private val store =
        RoomDownloadStore(
            fakeProxy(
                ServerDatabaseDao::class.java.classLoader,
                arrayOf(ServerDatabaseDao::class.java),
            ) { _, method, args ->
                when (val name = method.kotlinName) {
                    "getSources" -> listOf(partial).filter { it.itemId == args!![0].asItemId() }
                    "clearPendingDownloadSmartQueued",
                    "clearSourceSmartQueued" -> calls.add(name to args!![0].asItemId()).let {}
                    else -> throw NotImplementedError("ServerDatabaseDao.$name")
                }
            }
                as ServerDatabaseDao,
        )

    @Test
    fun `the source rows of an item keep their path and download id`() = runBlocking {
        assertEquals(
            listOf(
                StoredSource(
                    id = partial.id,
                    itemId = itemId,
                    name = "Original",
                    type = ItemSourceType.LOCAL,
                    path = partial.path,
                    downloadId = 42L,
                ),
            ),
            store.sources(itemId),
        )
    }

    @Test
    fun `claiming a download clears the mark on its waiting row and on its source rows`() =
        runBlocking {
            store.clearSmartQueued(itemId)

            assertEquals(
                listOf(
                    "clearPendingDownloadSmartQueued" to itemId,
                    "clearSourceSmartQueued" to itemId,
                ),
                calls,
            )
        }
}
