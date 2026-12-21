package dev.jdtech.jellyfin

import dev.jdtech.jellyfin.presentation.settings.components.appLanguageOptions
import dev.jdtech.jellyfin.presentation.settings.components.selectedAppLanguage
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** The app's own language list (#1275). */
class AppLanguagesTest {
    /** The tags of `locales_config.xml`, as `LocaleConfig` hands them to the app. */
    private val configured: List<Locale> =
        Regex("""android:name="([^"]+)"""")
            .findAll(localesConfig().readText())
            .map { Locale.forLanguageTag(it.groupValues[1]) }
            .toList()

    private val options = appLanguageOptions(configured)

    @Test
    fun `every configured language is listed once, Esperanto included`() {
        assertEquals(configured.size, options.size)
        assertEquals(options.size, options.map { it.locale.toLanguageTag() }.toSet().size)
        assertTrue(options.any { it.locale.language == "eo" })
    }

    @Test
    fun `no configured tag is malformed`() {
        // An ill-formed tag ("es-r419") parses to an empty locale and would show a blank row.
        assertTrue(configured.none { it.language.isEmpty() })
        assertTrue(options.none { it.name.isBlank() })
    }

    @Test
    fun `a language is named in itself and capitalised`() {
        val names = options.associate { it.locale.toLanguageTag() to it.name }
        assertEquals("Nederlands", names["nl"])
        assertEquals("Esperanto", names["eo"])
        assertEquals("Deutsch", names["de"])
        assertEquals("Français", names["fr"])
    }

    @Test
    fun `a duplicate locale is listed once`() {
        val twice =
            appLanguageOptions(listOf(Locale.forLanguageTag("nl"), Locale.forLanguageTag("nl")))
        assertEquals(1, twice.size)
    }

    @Test
    fun `no app locale selects the system row`() {
        assertNull(selectedAppLanguage(options, null))
    }

    @Test
    fun `the exact tag wins over the bare language`() {
        assertEquals("pt-BR", selected("pt-BR"))
        assertEquals("pt", selected("pt"))
        assertEquals("es-MX", selected("es-MX"))
        assertEquals("zh-TW", selected("zh-TW"))
    }

    @Test
    fun `a region the list lacks falls back to the language`() {
        // Android's own page stores a region: "Norsk bokmål (Norge)" is nb-NO.
        assertEquals("nb", selected("nb-NO"))
        assertEquals("ja", selected("ja-JP"))
        assertEquals("ar", selected("ar-EG"))
        assertEquals("es", selected("es-AR"))
    }

    @Test
    fun `the old and the new code of a language are the same language`() {
        val hebrew = Locale.forLanguageTag("iw").toLanguageTag()
        val indonesian = Locale.forLanguageTag("in").toLanguageTag()
        assertEquals(hebrew, selected("he-IL"))
        assertEquals(indonesian, selected("id-ID"))
    }

    @Test
    fun `a language the app does not have selects nothing`() {
        assertNull(selectedAppLanguage(options, Locale.forLanguageTag("sw")))
    }

    private fun selected(tag: String): String? =
        selectedAppLanguage(options, Locale.forLanguageTag(tag))?.locale?.toLanguageTag()

    private fun localesConfig(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val file = File(dir, "core/src/main/res/xml/locales_config.xml")
            if (file.isFile) return file
            dir = dir.parentFile
        }
        error("locales_config.xml not found from ${File("").absolutePath}")
    }
}
