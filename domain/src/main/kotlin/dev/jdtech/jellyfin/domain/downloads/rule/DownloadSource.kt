package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import kotlin.math.abs

/** Two versions whose runtimes differ by more than this are different cuts. */
private const val SAME_CUT_SECONDS = 5L

/**
 * CE (#1294, ADR 0004 decision 5): the version a download takes when nobody named one. [sources] is
 * the server's answer, the default version first. Without a cap that is the default version. Under
 * a cap ([capped]) a source that is [ItemSource.transcoded] does not fit under it, and:
 *
 * The default version when it fits. Otherwise the largest version that does, downloaded as it is:
 * the server would transcode the default while a file that fits is already there. When none fits,
 * the smallest version, because converting it is the lightest work for the server.
 *
 * Only a version with the default's runtime is taken in its place: one with another runtime is
 * another cut of the item. A version whose bitrate the server does not say is never preferred.
 *
 * Before that rule, [like] (decision 4): the version most like the one an earlier download of the
 * series took ([versionLike]), when there is one to compare with.
 */
fun downloadSource(
    sources: List<ItemSource>,
    capped: Boolean,
    named: MediaSourceId? = null,
    like: EarlierVersion? = null,
): ItemSource? {
    if (named != null) return sources.firstOrNull { it.id == named }
    if (like != null) {
        versionLike(sources, like)?.let {
            return it
        }
    }
    if (!capped) return sources.firstOrNull()
    val default = sources.firstOrNull() ?: return null
    if (!default.transcoded) return default
    val sameCut = sources.filter {
        it === default || (it.type == ItemSourceType.REMOTE && it.isSameCutAs(default))
    }
    val fitting = sameCut.filter { !it.transcoded && it.bitrate != null }
    fitting
        .maxByOrNull { it.bitrate ?: 0 }
        ?.let {
            return it
        }
    val defaultBitrate = default.bitrate ?: return default
    return sameCut
        .filter { it.transcoded }
        .minByOrNull { it.bitrate ?: Int.MAX_VALUE }
        ?.takeIf { (it.bitrate ?: Int.MAX_VALUE) < defaultBitrate } ?: default
}

internal fun ItemSource.isSameCutAs(other: ItemSource): Boolean {
    val mine = runtimeTicks ?: return false
    val theirs = other.runtimeTicks ?: return false
    return abs(mine - theirs) <= SAME_CUT_SECONDS * Ticks.PER_SECOND
}
