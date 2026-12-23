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
 * The resolution of the version's video as the height it is named after (1080 for "1080p"), when
 * the server says its size (the width alone will do). It goes by the width as well as the height,
 * so a film in a wide frame (1920 by 800) and a cinema frame (4096 by 1716) count as 1080 and 2160,
 * and two versions of one resolution compare as equal whatever their frames.
 */
val ItemSource.videoHeight: Int?
    get() {
        val video = mediaStreams.firstOrNull { it.type == MediaStreamType.VIDEO } ?: return null
        val width = video.width ?: 0
        val height = video.height ?: 0
        if (width <= 0 && height <= 0) return null
        // A portrait frame is named after its short side, as a landscape one is.
        return if (height > width && width > 0) resolutionOf(height, width)
        else resolutionOf(width, height)
    }

/** The common resolution a frame of [width] by [height] belongs to, or [height] below them all. */
internal fun resolutionOf(width: Int, height: Int): Int =
    RESOLUTIONS.firstOrNull { width >= it.minWidth || height >= it.minHeight }?.name
        ?: if (height > 0) height else width * 9 / 16

private class Resolution(val name: Int, val minWidth: Int, val minHeight: Int)

/** Highest first. A width never decides for 576 (PAL): it shares its width with 480. */
private val RESOLUTIONS =
    listOf(
        Resolution(4320, 7600, 4000),
        Resolution(2160, 3800, 2000),
        Resolution(1440, 2500, 1400),
        Resolution(1080, 1900, 1000),
        Resolution(720, 1260, 700),
        Resolution(576, Int.MAX_VALUE, 560),
        Resolution(480, 700, 440),
        Resolution(360, 600, 340),
        Resolution(240, 400, 220),
    )

/**
 * CE (#1294, ADR 0004 decision 4): of [versions] (an item's sources on the server), the one most
 * like [earlier], the version an earlier download of the same series took. Each episode has its own
 * source ids, so a choice made for one episode names nothing in the next; this finds its match.
 *
 * With one version, that one. Otherwise the version with the same name: Jellyfin names a version
 * after the file's suffix, which a season usually shares, and which keeps a cut (extended stays
 * extended). Among several of that name, or among all when none has it: one of the same height, the
 * closest in bitrate; otherwise the closest in bitrate. Null when nothing can be compared, and the
 * caller's own rule decides.
 */
fun versionLike(versions: List<ItemSource>, earlier: EarlierVersion): ItemSource? {
    val remote = versions.filter { it.type == ItemSourceType.REMOTE }.distinctBy { it.id }
    if (remote.size <= 1) return remote.firstOrNull()
    val name = earlier.name.trim()
    val sameName = remote.filter { name.isNotEmpty() && it.name.trim().equals(name, true) }
    // Two versions can share a name: the height and the bitrate then choose between them.
    val candidates = sameName.ifEmpty { remote }
    if (candidates.size == 1) return candidates.first()
    val sameHeight =
        earlier.height?.let { height -> candidates.filter { it.videoHeight == height } }
    val closest = earlier.bitrate?.let { bitrate -> sameHeight.orEmpty().closestTo(bitrate) }
    return closest
        ?: sameHeight?.firstOrNull()
        ?: earlier.bitrate?.let { candidates.closestTo(it) }
        ?: sameName.firstOrNull()
}

private fun List<ItemSource>.closestTo(bitrate: Int): ItemSource? = filter {
    it.bitrate != null
}
    .minByOrNull { abs((it.bitrate ?: 0).toLong() - bitrate) }

/**
 * CE (#1294, ADR 0004 decision 7): the name of a stored [height] ([videoHeight]) as a resolution,
 * "1080p".
 */
fun resolutionLabel(height: Int): String = "${height}p"
