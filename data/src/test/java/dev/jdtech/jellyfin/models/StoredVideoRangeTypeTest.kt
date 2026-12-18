package dev.jdtech.jellyfin.models

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.VideoRangeType
import dev.jdtech.jellyfin.domain.common.model.MediaStreamId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #776: a downloaded video stream keeps its range type. The column stores the constant name, which
 * was read back by the server's serial name, so every value whose two names differ came back as
 * null: `UNKNOWN`, `HDR10_PLUS` and every Dolby Vision variant except plain `DOVI`.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class StoredVideoRangeTypeTest {
    private val room =
        Room.inMemoryDatabaseBuilder(
                RuntimeEnvironment.getApplication(),
                ServerDatabase::class.java,
            )
            .setDriver(AndroidSQLiteDriver())
            .build()
    private val database = room.getServerDatabaseDao()

    @AfterEach fun close() = room.close()

    private fun video(range: VideoRangeType?) =
        MediaStream(
            title = "",
            displayTitle = "4K",
            language = "",
            type = MediaStreamType.VIDEO,
            codec = "hevc",
            profile = "Main 10",
            isExternal = false,
            path = null,
            channelLayout = null,
            videoRangeType = range,
            height = 2160,
            width = 3840,
            videoDoViTitle = null,
        )

    @Test
    fun `every range type survives the entity mappers`() {
        VideoRangeType.entries.forEach { range ->
            val dto =
                video(range)
                    .toMediaStreamEntity(MediaStreamId.random(), "source".toMediaSourceId(), "path")

            assertEquals(range.name, dto.videoRangeType)
            assertEquals(range, dto.toMediaStream().videoRangeType)
        }
        val none =
            video(null)
                .toMediaStreamEntity(MediaStreamId.random(), "source".toMediaSourceId(), "path")
        assertNull(none.videoRangeType)
        assertNull(none.toMediaStream().videoRangeType)
    }

    @Test
    fun `a download keeps the range type of its video stream`() = runBlocking {
        // Every value, the HDR10, HLG, HDR10+ and Dolby Vision ones included.
        VideoRangeType.entries.forEach { range ->
            val sourceId = "source-${range.name}"
            database.insertMediaStream(
                video(range)
                    .toMediaStreamEntity(
                        MediaStreamId.random(),
                        sourceId.toMediaSourceId(),
                        "path",
                    ),
            )

            val stored = database.getMediaStreamsBySourceId(sourceId.toMediaSourceId()).single()
            assertEquals(range, stored.toMediaStream().videoRangeType)
        }
    }

    @Test
    fun `a stored row with the serial name or an unknown value reads as expected`() {
        VideoRangeType.entries.forEach { assertEquals(it, storedVideoRangeType(it.serialName)) }
        assertNull(storedVideoRangeType(""))
        assertNull(storedVideoRangeType("DOVI_WITH_SOMETHING_NEW"))
    }
}
