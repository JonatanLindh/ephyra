package dev.jdtech.jellyfin.domain.playback.rule

import java.util.Locale

/**
 * CE (#1215): the language code of an item's original language as the server's metadata has it,
 * normalized as [normalizeLanguage] does, or null when there is none or it is no language. TMDB
 * gives a code ("en", "ja"), OMDb the names of the languages spoken ("English, Spanish"): the first
 * one is the original, as the server takes it, and a name is looked up in English.
 */
fun originalLanguageCode(value: String?): String? {
    val first = value?.substringBefore(',')?.trim().orEmpty()
    if (first.isEmpty()) return null
    val base = first.substringBefore('-').substringBefore('_')
    if (base.length == 2 || base.length == 3) return normalizeLanguage(first)
    return Locale.getISOLanguages()
        .firstOrNull { Locale(it).getDisplayLanguage(Locale.ENGLISH).equals(first, true) }
        ?.let { normalizeLanguage(it) }
}
