package dev.jdtech.jellyfin.domain.playback.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

/** CE (#1215): an item's original language as the server's metadata has it, as a code. */
class OriginalLanguageTest {
    @Test
    fun `a code from TMDB is normalized as track languages are`() {
        assertEquals("eng", originalLanguageCode("en"))
        assertEquals("jpn", originalLanguageCode("ja"))
        assertEquals("nld", originalLanguageCode("nl"))
        assertEquals("nld", originalLanguageCode("dut"))
        assertEquals("zho", originalLanguageCode("zh-CN"))
    }

    @Test
    fun `the first of OMDb's language names is the original`() {
        assertEquals("eng", originalLanguageCode("English, Spanish"))
        assertEquals("fra", originalLanguageCode(" French"))
        assertEquals("kor", originalLanguageCode("korean"))
        assertEquals("jpn", originalLanguageCode("ja,en"))
    }

    @Test
    fun `nothing, blanks and unknown names give no language`() {
        assertNull(originalLanguageCode(null))
        assertNull(originalLanguageCode(""))
        assertNull(originalLanguageCode("  , English"))
        assertNull(originalLanguageCode("Klingonese"))
        assertNull(originalLanguageCode("und"))
        assertNull(originalLanguageCode("xx"))
        assertNull(originalLanguageCode("N/A"))
    }

    @Test
    fun `TMDB's own code for Cantonese is Cantonese`() {
        assertEquals("yue", originalLanguageCode("cn"))
    }

    @Test
    fun `a download keeps the marked stream's language when the metadata is no language`() {
        val marked = listOf(sourceWith(audio("eng"), audio("jpn", original = true)))

        assertEquals("ja", storedOriginalLanguage("ja", marked))
        assertEquals("jpn", storedOriginalLanguage("N/A", marked))
        assertEquals("jpn", storedOriginalLanguage(null, marked, series = "xx"))
        assertNull(storedOriginalLanguage(null, marked, series = "Japanese"))
        assertNull(storedOriginalLanguage("N/A", emptyList()))
    }

    @Test
    fun `a two-letter value that is no code is no language`() {
        assertNull(originalLanguageCode("zz"))
        assertEquals("tgl", originalLanguageCode("tl"), "an old code TMDB still sends")
        val marked = listOf(sourceWith(audio("jpn", original = true)))
        assertEquals("jpn", storedOriginalLanguage("zz", marked))
    }

    @Test
    fun `a marked stream without a language does not hide a later one`() {
        val sources =
            listOf(
                sourceWith(audio("", original = true)),
                sourceWith(audio("jpn", original = true)),
            )
        assertEquals("jpn", markedOriginalAudioLanguage(sources))
    }

    private fun sourceWith(vararg streams: MediaStream) =
        ItemSource(
            id = "source".toMediaSourceId(),
            name = "Original",
            type = ItemSourceType.REMOTE,
            path = "http://server/stream",
            size = 0L,
            mediaStreams = streams.toList(),
            transcoded = false,
        )

    private fun audio(language: String, original: Boolean = false) =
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
            isOriginal = original,
        )
}
