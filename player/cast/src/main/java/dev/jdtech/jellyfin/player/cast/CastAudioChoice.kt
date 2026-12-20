package dev.jdtech.jellyfin.player.cast

import dev.jdtech.jellyfin.application.playback.service.preferredAudioStreamIndex
import dev.jdtech.jellyfin.application.playback.service.transcodeAudioStreams
import dev.jdtech.jellyfin.application.settings.port.PlayerSettings
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * The receiver's source and the index of the audio track that plays: the one it was asked for, or
 * without one the track the receiver plays (null: the source's default).
 */
data class CastReceiverSource(val source: ItemSource, val audioStreamIndex: Int?)

/**
 * CE (#1225): which audio track the receiver's source is asked for. A track picked by hand wins;
 * without one, the item's original language (with "Original language") or the preferred audio
 * language (#834), as the local player does. The server plays a source asked for with a track as a
 * remux or a transcode, so the track is asked for only when it is not the server's default.
 */
class CastAudioChoice internal constructor(private val preferredLanguage: () -> String?) {
    @Inject constructor(settings: PlayerSettings) : this({ settings.preferredAudioLanguage })

    /** Read on the IO dispatcher, written on the main thread. */
    private val picks = ConcurrentHashMap<ItemId, Int>()

    /** A track picked by hand for [itemId]: it wins over the language on later builds of it. */
    fun picked(itemId: ItemId, audioStreamIndex: Int) {
        picks[itemId] = audioStreamIndex
    }

    /** A new play queue: the picks are forgotten, as the local player's are with a new queue. */
    fun forget() = picks.clear()

    /**
     * The receiver's source for [item], from [request]. With [handPick] (or a pick remembered for
     * the item) it is asked for with that track. Without one it is asked for once without a track,
     * and again with the track of the item's language when that answer has one that is not its
     * default. The index comes from the server's answer, never from the item's own tracks, which
     * may be a download's. When the second request fails, the first answer is kept.
     */
    suspend fun source(
        item: PlayerItem,
        handPick: Int?,
        request: suspend (audioStreamIndex: Int?) -> ItemSource?,
    ): CastReceiverSource? {
        val pick = handPick ?: picks[item.itemId]
        if (pick != null) return request(pick)?.let { CastReceiverSource(it, pick) }
        val first = request(null) ?: return null
        val language = item.originalAudioLanguage ?: preferredLanguage()
        val playing = playingAudio(first)
        val index =
            preferredAudioStreamIndex(first.copy(defaultAudioStreamIndex = playing), language)
                ?: return CastReceiverSource(first, playing)
        Timber.d("Cast audio of %s: %s, stream %d", item.itemId.asString(), language, index)
        val second =
            try {
                request(index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to request audio stream %d for the receiver", index)
                null
            }
        return second?.let { CastReceiverSource(it, index) } ?: CastReceiverSource(first, playing)
    }

    /**
     * The audio track the receiver plays of [source] asked for without a track. A transcode carries
     * the server's default track. A source played directly plays the file's own default, which the
     * server's default index need not name: the server picks that one by the user's language.
     */
    private fun playingAudio(source: ItemSource): Int? {
        if (source.transcoded) return source.defaultAudioStreamIndex
        val audio = transcodeAudioStreams(source.mediaStreams)
        return (audio.firstOrNull { it.isDefault } ?: audio.firstOrNull())?.index
            ?: source.defaultAudioStreamIndex
    }
}
