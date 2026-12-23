package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType

/**
 * CE (#1294, ADR 0004 decision 1): one thing a download of an item can put on the device. It names
 * its version and its cap, so nothing is left to guess after the user picks it.
 */
data class DownloadOption(
    /** The version it is made from. */
    val source: ItemSource,
    /**
     * The cap the server converts [source] down to, in bits per second; null for the file as is.
     */
    val maxBitrate: Int?,
    /** The size in bytes: the file's own, or an estimate for a conversion. 0 when not known. */
    val sizeBytes: Long,
) {
    /** The server converts [source]; the size is then an estimate. */
    val converted: Boolean
        get() = maxBitrate != null
}

/**
 * CE (#1294, ADR 0004 decision 1): what the download dialog offers for an item with [versions] (its
 * sources on the server, the default first), given the [caps] the server can convert down to (bits
 * per second; none when it cannot convert a download).
 *
 * First every version as the file it is. Then, for each cut (versions whose runtimes match), the
 * caps below its smallest version, converted from that version: it is the lightest for the server
 * to convert, and a cap a version already fits under would only give that file again. A cut whose
 * versions have no known bitrate is offered every cap. [runtimeTicks] is the item's runtime, for
 * the estimate when a version does not say its own.
 */
fun downloadOptions(
    versions: List<ItemSource>,
    caps: List<Int>,
    runtimeTicks: Long,
): List<DownloadOption> {
    val remote = versions.filter { it.type == ItemSourceType.REMOTE }.distinctBy { it.id }
    val files = remote.map { DownloadOption(it, maxBitrate = null, sizeBytes = it.size) }
    val cuts = mutableListOf<MutableList<ItemSource>>()
    for (version in remote) {
        cuts.firstOrNull { version.isSameCutAs(it.first()) }?.add(version)
            ?: cuts.add(mutableListOf(version))
    }
    val conversions = cuts.flatMap { cut ->
        val smallest = cut.filter { it.bitrate != null }.minByOrNull { it.bitrate ?: 0 }
        val from = smallest ?: cut.first()
        val below = smallest?.bitrate ?: Int.MAX_VALUE
        caps
            .filter { it in 1 until below }
            .sortedDescending()
            .map { cap ->
                val size = estimateCappedDownloadSize(from.runtimeTicks ?: runtimeTicks, cap)
                DownloadOption(from, maxBitrate = cap, sizeBytes = size)
            }
    }
    return files + conversions
}
