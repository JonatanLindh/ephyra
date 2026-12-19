package dev.jdtech.jellyfin.application.playback.service

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.log.port.AppLog
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.ItemImages
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.testing.fakeRole
import dev.jdtech.jellyfin.testing.kotlinName
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * CE (#1215): the language an item starts in with "Original language": its own, its series', then
 * the audio track the file marks as the original.
 */
class OriginalAudioLanguageTest {
    private val seriesId = id()

    /** The original language of the series, as the server has it. */
    private var seriesLanguage: String? = "ja"
    private var failShow = false
    private val shows = mutableListOf<ItemId>()

    private val catalog =
        fakeRole<ItemCatalog> { _, method, args ->
            when (method.kotlinName) {
                "getShow" -> {
                    // A value class reaches the proxy unboxed.
                    shows += (args[0] as String).toItemId()
                    if (failShow) error("offline")
                    show(seriesLanguage)
                }
                else -> error("Unexpected call to ${method.kotlinName}")
            }
        }

    private val original = OriginalAudioLanguage(catalog, AppLog.NONE)

    @Test
    fun `a movie starts in its own original language`() = runTest {
        assertEquals("eng", original.of(movie("en"), source()))
        assertEquals("fra", original.of(movie("French, English"), source()))
        assertEquals(emptyList(), shows, message = "a movie has no series to read")
    }

    @Test
    fun `an episode without one of its own takes its series', read once`() = runTest {
        assertEquals("jpn", original.of(episode(null), source()))
        assertEquals("jpn", original.of(episode(null), source()))
        assertEquals(listOf(seriesId), shows)
    }

    @Test
    fun `an episode's own language wins over its series'`() = runTest {
        assertEquals("kor", original.of(episode("ko"), source()))
        assertEquals(emptyList(), shows)
    }

    @Test
    fun `without metadata the track the file marks as original decides`() = runTest {
        seriesLanguage = null
        val marked = source(audio("eng"), audio("dut", isOriginal = true))

        assertEquals("nld", original.of(episode(null), marked))
        assertEquals("nld", original.of(movie(null), marked))
        assertNull(original.of(movie(null), source(audio("eng"), audio("nld"))))
    }

    @Test
    fun `a series that cannot be read gives no language and is not asked again`() = runTest {
        failShow = true
        assertNull(original.of(episode(null), source()))

        failShow = false
        assertNull(original.of(episode(null), source()))
        assertEquals(listOf(seriesId), shows, "a server that hangs would hold up every episode")
    }

    @Test
    fun `the marked track of the item's server source counts for its download`() = runTest {
        seriesLanguage = null
        val download = source(audio("eng"))
        val movie = movie(null).copy(sources = listOf(source(audio("eng"), audio("jpn", true))))

        assertEquals("jpn", original.of(movie, download))
    }

    private fun audio(language: String, isOriginal: Boolean = false) =
        MediaStream(
            title = "",
            displayTitle = null,
            language = language,
            type = MediaStreamType.AUDIO,
            codec = "aac",
            profile = null,
            isExternal = false,
            path = null,
            channelLayout = null,
            videoRangeType = null,
            height = null,
            width = null,
            videoDoViTitle = null,
            isOriginal = isOriginal,
        )

    private fun source(vararg streams: MediaStream) =
        ItemSource(
            id = "source".toMediaSourceId(),
            name = "Source",
            type = ItemSourceType.REMOTE,
            path = "",
            size = 0L,
            mediaStreams = streams.toList(),
        )

    private fun movie(language: String?) =
        Movie(
            id = id(),
            name = "Movie",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = false,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            people = emptyList(),
            genres = emptyList(),
            communityRating = null,
            officialRating = null,
            status = "",
            productionYear = null,
            endDate = null,
            trailer = null,
            originalLanguage = language,
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    private fun episode(language: String?) =
        Episode(
            id = id(),
            name = "Episode 1",
            originalTitle = null,
            overview = "",
            indexNumber = 1,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = false,
            runtimeTicks = 0L,
            playbackPositionTicks = 0L,
            premiereDate = null,
            seriesId = seriesId,
            seriesName = "Show",
            seasonId = id(),
            seasonName = "Season 1",
            communityRating = null,
            people = emptyList(),
            originalLanguage = language,
            images = ItemImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    private fun show(language: String?) =
        Show(
            id = seriesId,
            name = "Show",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            seasons = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = false,
            unplayedItemCount = null,
            genres = emptyList(),
            people = emptyList(),
            runtimeTicks = 0L,
            communityRating = null,
            officialRating = null,
            status = "",
            productionYear = null,
            endDate = null,
            trailer = null,
            originalLanguage = language,
            images = ItemImages(),
        )

    private fun id() = UUID.randomUUID().toString().toItemId()
}
