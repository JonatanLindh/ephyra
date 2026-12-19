package dev.jdtech.jellyfin.application.playback.service

import dev.jdtech.jellyfin.application.catalog.port.ItemCatalog
import dev.jdtech.jellyfin.application.log.port.AppLog
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.playback.rule.markedOriginalAudioLanguage
import dev.jdtech.jellyfin.domain.playback.rule.normalizeLanguage
import dev.jdtech.jellyfin.domain.playback.rule.originalLanguageCode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * CE (#1215): the audio language to start an item with when the user prefers each item's original
 * language. In order, as the server picks it for its own setting (Jellyfin 12.0): the item's
 * original language, an episode's series' one, then the language of the audio track the file marks
 * as the original. Null when none says: the file's default track plays.
 *
 * One per play queue: it keeps the language of each series it looked up.
 */
class OriginalAudioLanguage(private val catalog: ItemCatalog, private val log: AppLog) {
    /** The series looked up, to their language; "" for none. */
    private val series = ConcurrentHashMap<ItemId, String>()

    /**
     * The language code to start [item] with when it plays [source], or null. The marked track is
     * looked for in [source] and then in the item's other sources: a download's own source lists no
     * embedded audio, the server's does.
     */
    suspend fun of(item: Item, source: ItemSource): String? =
        metadataLanguage(item)
            ?: normalizeLanguage(markedOriginalAudioLanguage(listOf(source) + item.sources))

    private suspend fun metadataLanguage(item: Item): String? =
        when (item) {
            is Movie -> originalLanguageCode(item.originalLanguage)
            is Episode ->
                originalLanguageCode(item.originalLanguage) ?: seriesLanguage(item.seriesId)
            else -> null
        }

    private suspend fun seriesLanguage(seriesId: ItemId): String? {
        val known =
            series[seriesId]
                ?: try {
                        originalLanguageCode(catalog.getShow(seriesId).originalLanguage).orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Without the series the file's own marks decide. Not asked again for
                        // this queue: a server that does not answer would hold up every episode.
                        log.error(e, "Failed to read the series' original language")
                        ""
                    }
                    .also { series[seriesId] = it }
        return known.ifEmpty { null }
    }
}
