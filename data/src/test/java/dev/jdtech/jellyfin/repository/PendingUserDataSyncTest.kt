package dev.jdtech.jellyfin.repository

import android.app.Application
import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.jdtech.jellyfin.application.catalog.service.MediaRepositoryImpl
import dev.jdtech.jellyfin.application.userdata.port.UserDataSyncRequester
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.domain.common.model.toUserId
import dev.jdtech.jellyfin.models.MovieEntity
import dev.jdtech.jellyfin.models.ShowEntity
import dev.jdtech.jellyfin.models.UserDataEntity
import dev.jdtech.jellyfin.testing.FakeResumeThresholdsStore
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * CE (#281): progress that could not reach the server asks for a sync when it is marked, not at the
 * next app start, and it survives its download being deleted until the sync has sent it. The server
 * here always fails: the API client has no address.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class PendingUserDataSyncTest {
    private val userId = "00000000-0000-0000-0000-000000000001".toUserId()
    private val movieId = "00000000-0000-0000-0000-000000000040".toItemId()
    private val showId = "00000000-0000-0000-0000-000000000020".toItemId()
    private val notStoredId = "00000000-0000-0000-0000-000000000099".toItemId()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val room =
        Room.inMemoryDatabaseBuilder(context, ServerDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val database: ServerDatabaseDao = room.getServerDatabaseDao()

    private var syncRequests = 0

    private val repository: MediaRepositoryImpl by lazy {
        roomMediaRepository(
            context,
            UnansweredServer(userId),
            database,
            currentServer = { null },
            nextUpMaxDays = { 0 },
            resumeThresholds = FakeResumeThresholdsStore(),
            syncRequester = UserDataSyncRequester { syncRequests++ },
        )
    }

    @AfterEach fun close() = room.close()

    private suspend fun storeMovie(positionTicks: Long = 0L, toBeSynced: Boolean = false) {
        database.insertMovie(
            MovieEntity(
                id = movieId,
                serverId = SERVER.toServerId(),
                name = "Movie",
                originalTitle = null,
                overview = "",
                runtimeTicks = 0L,
                premiereDate = null,
                communityRating = null,
                officialRating = null,
                status = "",
                productionYear = null,
                endDate = null,
                chapters = null,
            ),
        )
        database.insertUserData(userData(movieId, positionTicks, toBeSynced))
    }

    private fun userData(itemId: ItemId, positionTicks: Long, toBeSynced: Boolean) =
        UserDataEntity(
            userId = userId,
            itemId = itemId,
            played = false,
            favorite = false,
            playbackPositionTicks = positionTicks,
            toBeSynced = toBeSynced,
        )

    private suspend fun pending() = database.getAllUserDataToBeSynced(SERVER.toServerId(), userId)

    @Test
    fun `a failed write on a downloaded item asks for a sync`() = runBlocking {
        storeMovie()

        repository.postPlaybackProgress(movieId, 600_000_000L, isPaused = false, transcoded = false)

        assertEquals(1, syncRequests)
        assertEquals(600_000_000L, pending().single().playbackPositionTicks)
    }

    @Test
    fun `a run of failed progress reports asks once`() = runBlocking {
        storeMovie()

        repository.postPlaybackProgress(movieId, 600_000_000L, isPaused = false, transcoded = false)
        repository.postPlaybackProgress(movieId, 700_000_000L, isPaused = false, transcoded = false)
        repository.postPlaybackStop(movieId, 800_000_000L, playedPercentage = 50)

        assertEquals(1, syncRequests)
        assertEquals(800_000_000L, pending().single().playbackPositionTicks)
    }

    @Test
    fun `a failed write on an item that is not stored asks for nothing`() = runBlocking {
        repository.markAsPlayed(notStoredId)

        assertEquals(0, syncRequests)
        assertTrue(pending().isEmpty())
    }

    @Test
    fun `deleting a download keeps progress that has not been synced`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L, toBeSynced = true)

        database.deleteMovie(movieId)
        database.deleteSyncedUserData(movieId)

        assertEquals(600_000_000L, pending().single().playbackPositionTicks)
        assertTrue(database.hasUserDataToBeSynced())
    }

    @Test
    fun `deleting a download removes progress that is in sync`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L)

        database.deleteMovie(movieId)
        database.deleteSyncedUserData(movieId)

        assertNull(database.getUserData(movieId, userId))
    }

    @Test
    fun `the kept row of a deleted download goes once it is synced`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L, toBeSynced = true)
        database.deleteMovie(movieId)
        database.deleteSyncedUserData(movieId)

        // Still marked: not removed.
        database.deleteUserDataIfOrphaned(userId, movieId)
        assertNotNull(database.getUserData(movieId, userId))

        database.clearUserDataToBeSynced(userId, movieId, false, false, 600_000_000L, null)
        database.deleteUserDataIfOrphaned(userId, movieId)

        assertNull(database.getUserData(movieId, userId))
    }

    @Test
    fun `a synced row of a stored download stays`(): Unit = runBlocking {
        storeMovie(positionTicks = 600_000_000L)

        database.deleteUserDataIfOrphaned(userId, movieId)

        assertNotNull(database.getUserData(movieId, userId))
    }

    @Test
    fun `a row that changed during the sync stays marked`() = runBlocking {
        storeMovie(positionTicks = 700_000_000L, toBeSynced = true)

        // The sync sent 600, a failed write has since moved the row to 700.
        database.clearUserDataToBeSynced(userId, movieId, false, false, 600_000_000L, null)

        assertEquals(700_000_000L, pending().single().playbackPositionTicks)
    }

    @Test
    fun `failed progress is marked with when it was played`() = runBlocking {
        storeMovie()
        val before = System.currentTimeMillis()

        repository.postPlaybackProgress(movieId, 600_000_000L, isPaused = false, transcoded = false)

        val lastPlayed = pending().single().lastPlayedDate
        assertNotNull(lastPlayed)
        assertTrue(lastPlayed in before..System.currentTimeMillis())
    }

    @Test
    fun `marking played keeps a known last played time`() = runBlocking {
        storeMovie()
        database.setLastPlayedDate(userId, movieId, 1_000L)

        repository.markAsPlayed(movieId)

        assertEquals(1_000L, pending().single().lastPlayedDate)
    }

    @Test
    fun `marking played without a last played time sets one`(): Unit = runBlocking {
        storeMovie()

        repository.markAsPlayed(movieId)

        assertNotNull(pending().single().lastPlayedDate)
    }

    @Test
    fun `marking unplayed without the server keeps the last played time`() = runBlocking {
        storeMovie()
        database.setLastPlayedDate(userId, movieId, 1_000L)

        repository.markAsUnplayed(movieId)

        // CE (#635): the sync compares it with the server's, so the mark is not taken for older
        // than the play it undoes.
        val row = pending().single()
        assertFalse(row.played)
        assertEquals(1_000L, row.lastPlayedDate)
    }

    @Test
    fun `marking unplayed without the server or a last played time sets one`(): Unit = runBlocking {
        // CE (#635): a download from before 2.6.0 that no refresh has filled in yet. Without a
        // time the mark would always count as older than the server's play.
        storeMovie()

        repository.markAsUnplayed(movieId)

        val row = pending().single()
        assertFalse(row.played)
        assertNotNull(row.lastPlayedDate)
    }

    @Test
    fun `a row played again during the sync stays marked`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L, toBeSynced = true)
        database.setLastPlayedDate(userId, movieId, 2_000L)

        // The sync sent the row as it was at 1000; it has been played since, at the same position.
        database.clearUserDataToBeSynced(userId, movieId, false, false, 600_000_000L, 1_000L)

        assertEquals(2_000L, pending().single().lastPlayedDate)
    }

    @Test
    fun `a newer play elsewhere replaces the row and counts as sent`() {
        runBlocking {
            storeMovie(positionTicks = 600_000_000L, toBeSynced = true)
            database.setFavorite(userId, movieId, true)
            database.setLastPlayedDate(userId, movieId, 1_000L)

            // #635: the sync read the row as stored; the server has a later play that finished it.
            val took =
                database.takeServerProgress(
                    userId = userId,
                    itemId = movieId,
                    played = true,
                    playbackPositionTicks = 0L,
                    lastPlayedDate = 2_000L,
                    sentPlayed = false,
                    sentFavorite = true,
                    sentPlaybackPositionTicks = 600_000_000L,
                    sentLastPlayedDate = 1_000L,
                )

            assertEquals(1, took)
            assertTrue(pending().isEmpty())
            val row = database.getUserData(movieId, userId)!!
            assertTrue(row.played)
            assertEquals(0L, row.playbackPositionTicks)
            assertEquals(2_000L, row.lastPlayedDate)
            // The phone's favourite stays: the sync sends it on its own.
            assertTrue(row.favorite)
        }
    }

    @Test
    fun `a row played again while the sync read the server keeps its own progress`() {
        runBlocking {
            storeMovie(positionTicks = 700_000_000L, toBeSynced = true)
            database.setLastPlayedDate(userId, movieId, 3_000L)

            // The sync read the row at 600 / 1000; it has been played since.
            database.takeServerProgress(
                userId = userId,
                itemId = movieId,
                played = false,
                playbackPositionTicks = 900_000_000L,
                lastPlayedDate = 2_000L,
                sentPlayed = false,
                sentFavorite = false,
                sentPlaybackPositionTicks = 600_000_000L,
                sentLastPlayedDate = 1_000L,
            )

            val row = pending().single()
            assertEquals(700_000_000L, row.playbackPositionTicks)
            assertEquals(3_000L, row.lastPlayedDate)
        }
    }

    @Test
    fun `only a marked row takes the server's progress`() = runBlocking {
        // CE (#635): the row holds what the sync read, but it is no longer waiting to be sent.
        storeMovie(positionTicks = 600_000_000L)
        database.setLastPlayedDate(userId, movieId, 1_000L)

        val took =
            database.takeServerProgress(
                userId = userId,
                itemId = movieId,
                played = false,
                playbackPositionTicks = 900_000_000L,
                lastPlayedDate = 2_000L,
                sentPlayed = false,
                sentFavorite = false,
                sentPlaybackPositionTicks = 600_000_000L,
                sentLastPlayedDate = 1_000L,
            )

        assertEquals(0, took)
        assertEquals(600_000_000L, database.getUserData(movieId, userId)!!.playbackPositionTicks)
    }

    @Test
    fun `a refresh counts only rows it changed`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L)
        database.setLastPlayedDate(userId, movieId, 1_000L)

        suspend fun refresh(positionTicks: Long, lastPlayedDate: Long?) =
            database.refreshUserDataFromServer(
                userId = userId,
                itemId = movieId,
                played = false,
                favorite = false,
                playbackPositionTicks = positionTicks,
                lastPlayedDate = lastPlayedDate,
            )

        // CE (#635): the same values change nothing, so the screen on display is not reloaded.
        assertEquals(0, refresh(600_000_000L, 1_000L))
        assertEquals(1, refresh(900_000_000L, 2_000L))
        assertEquals(1, refresh(900_000_000L, null))
        assertEquals(900_000_000L, database.getUserData(movieId, userId)!!.playbackPositionTicks)
    }

    @Test
    fun `a refresh leaves a marked row alone`() = runBlocking {
        storeMovie(positionTicks = 600_000_000L, toBeSynced = true)

        val changed =
            database.refreshUserDataFromServer(
                userId = userId,
                itemId = movieId,
                played = true,
                favorite = false,
                playbackPositionTicks = 0L,
                lastPlayedDate = 2_000L,
            )

        assertEquals(0, changed)
        assertEquals(600_000_000L, pending().single().playbackPositionTicks)
    }

    @Test
    fun `a write and its mark go together`() = runBlocking {
        storeMovie()

        // CE (#635): one transaction, so a refresh cannot replace the write before it is marked.
        val first =
            database.writeAndMarkToBeSynced(userId, movieId) { setFavorite(userId, movieId, true) }
        val second =
            database.writeAndMarkToBeSynced(userId, movieId) { setFavorite(userId, movieId, false) }

        assertEquals(1, first)
        assertEquals(0, second)
        assertFalse(pending().single().favorite)
    }

    @Test
    fun `a show's row is not synced`() = runBlocking {
        database.insertShow(
            ShowEntity(
                id = showId,
                serverId = SERVER.toServerId(),
                name = "Show",
                originalTitle = null,
                overview = "",
                runtimeTicks = 0L,
                communityRating = null,
                officialRating = null,
                status = "",
                productionYear = null,
                endDate = null,
            ),
        )
        database.insertUserData(userData(showId, 0L, toBeSynced = true))

        assertTrue(pending().isEmpty())
        assertFalse(database.hasUserDataToBeSynced())
    }

    private companion object {
        const val SERVER = "server"
    }
}
