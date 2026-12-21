package dev.jdtech.jellyfin.presentation.settings.components

import java.text.Collator
import java.util.Locale

/** One row of the app's own language list: a locale under the name it has in that language. */
data class AppLanguageOption(val locale: Locale, val name: String)

/**
 * The languages of `locales_config.xml` as the app's own list shows them, each in its own language
 * ("Nederlands", "日本語") and sorted by that name.
 *
 * The app has a list of its own because Android's per-app language page leaves out a language the
 * system image has no translation of, such as Esperanto (#1275).
 */
fun appLanguageOptions(locales: List<Locale>): List<AppLanguageOption> {
    val collator = Collator.getInstance(Locale.ROOT)
    return locales
        .distinctBy { it.toLanguageTag() }
        .map { locale ->
            val name = locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
            AppLanguageOption(locale, name)
        }
        .sortedWith { a, b -> collator.compare(a.name, b.name) }
}

/**
 * The option that stands for [current], the locale the app is set to, or null when the list has
 * nothing of that language. A choice made on Android's own page carries a region the list may not
 * have (`nb-NO` for `nb`), so after the same tag this follows the resources Android would load:
 * Traditional Chinese is `zh-TW`, Spanish of the Americas is `es-419`, then the same region, then
 * the language without a region.
 */
fun selectedAppLanguage(options: List<AppLanguageOption>, current: Locale): AppLanguageOption? {
    val tag = current.toLanguageTag()
    val language = Locale.forLanguageTag(tag).language
    val sameLanguage = options.filter {
        Locale.forLanguageTag(it.locale.toLanguageTag()).language == language
    }
    fun option(optionTag: String) = sameLanguage.firstOrNull {
        it.locale.toLanguageTag() == optionTag
    }
    val relative =
        when (language) {
            "zh" -> option(if (isTraditionalChinese(current)) "zh-TW" else "zh-CN")
            "es" -> if (isSpanishOfTheAmericas(current)) option("es-419") else null
            else -> null
        }
    return option(tag)
        ?: relative
        ?: sameLanguage.firstOrNull { it.locale.country == current.country }
        ?: sameLanguage.firstOrNull { it.locale.country.isEmpty() }
        ?: sameLanguage.firstOrNull()
}

private fun isTraditionalChinese(locale: Locale): Boolean =
    locale.script == "Hant" ||
        (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO"))

/** CLDR puts every Spanish region under `es-419` except these, which fall back to `es`. */
private val spanishOutsideTheAmericas = setOf("", "ES", "EA", "IC", "GQ", "PH")

private fun isSpanishOfTheAmericas(locale: Locale): Boolean =
    locale.country !in spanishOutsideTheAmericas
