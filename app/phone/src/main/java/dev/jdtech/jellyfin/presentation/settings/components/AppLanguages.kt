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
 * The option that stands for [current], the locale the app is set to: the same tag when the list
 * has it, otherwise the same language and region, otherwise the first option of that language. A
 * choice made on Android's own page carries a region the list may not have (`nb-NO` for `nb`). Null
 * when the app follows the system or the list has nothing of that language.
 */
fun selectedAppLanguage(options: List<AppLanguageOption>, current: Locale?): AppLanguageOption? {
    if (current == null) return null
    val language = Locale.forLanguageTag(current.toLanguageTag()).language
    val sameLanguage = options.filter {
        Locale.forLanguageTag(it.locale.toLanguageTag()).language == language
    }
    return sameLanguage.firstOrNull { it.locale.toLanguageTag() == current.toLanguageTag() }
        ?: sameLanguage.firstOrNull { it.locale.country == current.country }
        ?: sameLanguage.firstOrNull { it.locale.country.isEmpty() }
        ?: sameLanguage.firstOrNull()
}
