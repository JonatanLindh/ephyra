package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.EpisodeField
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemKind
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemsPage
import dev.jdtech.jellyfin.domain.catalog.model.Library
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Person
import dev.jdtech.jellyfin.domain.catalog.model.Season
import dev.jdtech.jellyfin.domain.catalog.model.Segment
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.catalog.port.ItemExtrasPort
import dev.jdtech.jellyfin.domain.catalog.port.ItemListPort
import dev.jdtech.jellyfin.domain.catalog.port.ItemPort
import dev.jdtech.jellyfin.domain.catalog.port.ItemQuery
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.UserId
import dev.jdtech.jellyfin.domain.playback.port.PlaybackPort
import dev.jdtech.jellyfin.domain.playback.port.PlaybackReport
import dev.jdtech.jellyfin.domain.playback.port.PlaybackRequest
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.model.ServerInfo
import dev.jdtech.jellyfin.domain.server.model.ServerType
import dev.jdtech.jellyfin.domain.server.port.MediaServer
import dev.jdtech.jellyfin.domain.server.port.RequestWatcher
import dev.jdtech.jellyfin.domain.server.port.ServerInfoPort
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.domain.server.port.UserImage
import dev.jdtech.jellyfin.domain.userdata.model.ResumeThresholds
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPort
import dev.jdtech.jellyfin.domain.userdata.port.UserDataPush
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * #758: a server that never answers, for the tests of what the repository makes of Room while the
 * server is away. Every request fails with [failure]: by default [ServerException.Unreachable],
 * what the Jellyfin adapter throws for a client without an address, the way these tests reached no
 * server before the adapter left `data` (see its SdkErrorsTest). The URLs it would build are null,
 * as the adapter's are without an address. Signed in as [userId].
 */
internal class UnansweredServer(
    var userId: UserId?,
    var failure: () -> Exception = { ServerException.Unreachable() },
) : MediaServer {
    override val type = ServerType.JELLYFIN

    /** #769: as a Jellyfin server, so the repository asks for everything it would ask Jellyfin. */
    override val capabilities = ServerCapabilities.ALL

    private fun fail(): Nothing = throw failure()

    override val session =
        object : ServerSession {
            override val baseUrl: String? = null
            override val userId: UserId?
                get() = this@UnansweredServer.userId

            override val accessToken: String? = null
            override val unauthorized: Flow<String> = emptyFlow()
            override val serverReturned: Flow<Unit> = emptyFlow()
            override var requestWatcher: RequestWatcher? = null
            override val probeTimeoutMs: Long = ServerSession.MAX_PROBE_TIMEOUT_MS

            fun use(baseUrl: String?, accessToken: String?, userId: UserId?) {
                this@UnansweredServer.userId = userId
            }

            override suspend fun probe(): Boolean? = null

            override suspend fun isTokenValid(): Boolean = fail()

            override fun keepAlive(): Flow<Nothing> = emptyFlow()

            override fun userDataChanges(): Flow<UserDataPush> = emptyFlow()

            override fun userImageUrl(userId: UserId, tag: String): String? = null

            override suspend fun autoPlayNextEpisode(): Boolean? = fail()

            override suspend fun currentUserImage(): UserImage = fail()
        }

    private val catalog =
        object : ItemPort, ItemListPort, ItemExtrasPort, ServerInfoPort {
            override suspend fun serverInfo(): ServerInfo = fail()

            override suspend fun libraries(): List<Library> = fail()

            override suspend fun userViews(): List<Library> = fail()

            override suspend fun item(id: ItemId): Item? = fail()

            override suspend fun movie(id: ItemId): Movie = fail()

            override suspend fun show(id: ItemId): Show = fail()

            override suspend fun season(id: ItemId): Season = fail()

            override suspend fun episode(id: ItemId): Episode = fail()

            override suspend fun items(query: ItemQuery, includeTotal: Boolean): ItemsPage = fail()

            override suspend fun itemCount(query: ItemQuery, nameLessThan: String?): Int = fail()

            override suspend fun randomItemsWithBackdrop(
                kinds: List<ItemKind>,
                limit: Int,
            ): List<Item> = fail()

            override suspend fun person(id: ItemId): Person = fail()

            override suspend fun personItems(
                personIds: List<ItemId>,
                kinds: List<ItemKind>?,
                recursive: Boolean,
                limit: Int?,
            ): List<Item> = fail()

            override suspend fun favorites(): List<Item> = fail()

            override suspend fun search(query: String, kinds: List<ItemKind>?): List<Item> = fail()

            override suspend fun suggestions(): List<Item> = fail()

            override suspend fun resumeItems(): List<Item> = fail()

            override suspend fun latest(parentId: ItemId, kinds: List<ItemKind>?): List<Item> =
                fail()

            override suspend fun seasons(seriesId: ItemId): List<Season> = fail()

            override suspend fun nextUp(
                seriesId: ItemId?,
                dateCutoff: LocalDateTime?,
            ): List<Episode> = fail()

            override suspend fun episodes(
                seriesId: ItemId,
                seasonId: ItemId?,
                fields: Set<EpisodeField>?,
                startItemId: ItemId?,
                limit: Int?,
            ): List<Episode> = fail()

            override suspend fun similar(itemId: ItemId, limit: Int): List<Item> = fail()

            override suspend fun extras(
                itemId: ItemId,
                localTrailers: Boolean,
                specialFeatures: Boolean,
            ): List<Movie> = fail()

            override suspend fun collectionsOf(itemId: ItemId): List<Item> = fail()

            override suspend fun themeSongUrl(itemId: ItemId): String? = fail()
        }

    override val items: ItemPort = catalog
    override val itemLists: ItemListPort = catalog
    override val itemExtras: ItemExtrasPort = catalog
    override val info: ServerInfoPort = catalog

    override val userData =
        object : UserDataPort {
            override suspend fun setFavorite(itemId: ItemId, favorite: Boolean) = fail()

            override suspend fun setPlayed(itemId: ItemId, played: Boolean) = fail()
        }

    override val playback =
        object : PlaybackPort {
            override suspend fun sources(request: PlaybackRequest): List<ItemSource> = fail()

            override suspend fun segments(itemId: ItemId): List<Segment> = fail()

            override suspend fun trickplayTile(
                itemId: ItemId,
                width: Int,
                index: Int,
                mediaSourceId: MediaSourceId?,
            ): ByteArray? = fail()

            override fun chapterImageUrl(itemId: ItemId, chapterIndex: Int, tag: String): String? =
                null

            override fun seasonBackdropUrl(seasonId: ItemId): String? = null

            override suspend fun reportStart(report: PlaybackReport) = fail()

            override suspend fun reportProgress(report: PlaybackReport) = fail()

            override suspend fun reportStopped(report: PlaybackReport) = fail()

            override suspend fun resumeThresholds(): ResumeThresholds? = fail()
        }
}
