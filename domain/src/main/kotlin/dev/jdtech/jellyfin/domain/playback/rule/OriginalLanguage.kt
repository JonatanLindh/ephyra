package dev.jdtech.jellyfin.domain.playback.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import java.util.Locale

/** Values that say there is no language, or that it is unknown: TMDB's "xx", OMDb's "N/A". */
private val NO_LANGUAGE = setOf("xx", "zxx", "und", "mis", "mul", "n/a", "none")

private val ISO_639_1 = Locale.getISOLanguages().toSet()

/** TMDB's codes that are no ISO 639 code: "cn" is Cantonese. */
private val TMDB_CODES = mapOf("cn" to "yue")

/**
 * CE (#1215): the language code of an item's original language as the server's metadata has it,
 * normalized as [normalizeLanguage] does, or null when there is none or it is no language. TMDB
 * gives a code ("en", "ja"), OMDb the names of the languages spoken ("English, Spanish"): the first
 * one is the original, as the server takes it, and a name is looked up in English.
 */
fun originalLanguageCode(value: String?): String? {
    val first = value?.substringBefore(',')?.trim().orEmpty()
    if (first.isEmpty()) return null
    val base = first.substringBefore('-').substringBefore('_').lowercase()
    if (base in NO_LANGUAGE) return null
    TMDB_CODES[base]?.let {
        return it
    }
    // A two-letter code only when it is one: "zz" is no language, and stays no language.
    if (base.length == 2) return normalizeLanguage(first).takeIf { base in ISO_639_1 }
    if (base.length == 3) return normalizeLanguage(first)
    return Locale.getISOLanguages()
        .firstOrNull { Locale(it).getDisplayLanguage(Locale.ENGLISH).equals(first, true) }
        ?.let { normalizeLanguage(it) }
}

/**
 * CE (#1215): the language of the first audio stream of [sources] the file marks as the original,
 * as the stream has it, or null. The last place an item's original language is looked for.
 */
fun markedOriginalAudioLanguage(sources: List<ItemSource>): String? =
    sources
        .flatMap { it.mediaStreams }
        .firstOrNull {
            it.type == MediaStreamType.AUDIO && it.isOriginal && it.language.isNotBlank()
        }
        ?.language

/**
 * CE (#1215): the original language a download keeps for an item, which keeps no rows for its
 * embedded audio: the item's own metadata value ([own]) when it is a language, else the language of
 * the audio stream of [sources] marked original, unless the series' value ([series]) is a language,
 * which comes first for an episode.
 */
fun storedOriginalLanguage(
    own: String?,
    sources: List<ItemSource>,
    series: String? = null,
): String? =
    own.takeIf { originalLanguageCode(it) != null }
        ?: markedOriginalAudioLanguage(sources).takeIf { originalLanguageCode(series) == null }
