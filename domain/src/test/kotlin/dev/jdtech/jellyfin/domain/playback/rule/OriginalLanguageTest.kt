package dev.jdtech.jellyfin.domain.playback.rule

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
}
