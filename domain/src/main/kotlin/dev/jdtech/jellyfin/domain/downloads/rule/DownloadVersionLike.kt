package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import kotlin.math.abs

/**
 * CE (#1294, ADR 0004 decision 4): what is known of the version an earlier download took. A
 * download from before the height and the bitrate were kept has only its [name].
 */
data class EarlierVersion(val name: String, val height: Int? = null, val bitrate: Int? = null)

/**
 * The height of the version's video as a 16:9 frame of its width would have it, when the server
 * says them: a film in a wide frame (1920 by 800) is as high as its resolution (1080), so two
 * versions of one resolution compare as equal whatever their frames.
 */
val ItemSource.videoHeight: Int?
    get() {
        val video = mediaStreams.firstOrNull { it.type == MediaStreamType.VIDEO } ?: return null
        val height = video.height ?: return null
        return maxOf(height, (video.width ?: 0) * 9 / 16)
    }

/**
 * CE (#1294, ADR 0004 decision 4): of [versions] (an item's sources on the server), the one most
 * like [earlier], the version an earlier download of the same series took. Each episode has its own
 * source ids, so a choice made for one episode names nothing in the next; this finds its match.
 *
 * With one version, that one. Otherwise the version with the same name: Jellyfin names a version
 * after the file's suffix, which a season usually shares, and which keeps a cut (extended stays
 * extended). Otherwise one of the same height, the closest in bitrate; otherwise the closest in
 * bitrate of all. Null when nothing can be compared, and the caller's own rule decides.
 */
fun versionLike(versions: List<ItemSource>, earlier: EarlierVersion): ItemSource? {
    val remote = versions.filter { it.type == ItemSourceType.REMOTE }.distinctBy { it.id }
    if (remote.size <= 1) return remote.firstOrNull()
    val name = earlier.name.trim()
    if (name.isNotEmpty()) {
        remote
            .firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
            ?.let {
                return it
            }
    }
    val sameHeight = earlier.height?.let { height -> remote.filter { it.videoHeight == height } }
    if (!sameHeight.isNullOrEmpty()) {
        return earlier.bitrate?.let { sameHeight.closestTo(it) } ?: sameHeight.first()
    }
    return earlier.bitrate?.let { remote.closestTo(it) }
}

private fun List<ItemSource>.closestTo(bitrate: Int): ItemSource? = filter {
    it.bitrate != null
}
    .minByOrNull { abs((it.bitrate ?: 0).toLong() - bitrate) }

/**
 * CE (#1294, ADR 0004 decision 7): the name of a video [height] as a resolution, "1080p". A film in
 * a wide frame is lower than its resolution's name (1920 by 800), so a height counts up to the next
 * common one.
 */
fun resolutionLabel(height: Int): String {
    val common = COMMON_HEIGHTS.firstOrNull { height <= it } ?: height
    return "${common}p"
}

private val COMMON_HEIGHTS = listOf(240, 360, 480, 576, 720, 1080, 1440, 2160, 4320)
