package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.DownloadSources
import dev.jdtech.jellyfin.application.downloads.port.StoredSource
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.common.model.MediaSourceId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFiles
import dev.jdtech.jellyfin.domain.downloads.rule.EarlierVersion
import dev.jdtech.jellyfin.domain.downloads.rule.versionLike
import kotlinx.coroutines.CancellationException

/**
 * CE (#1294, ADR 0004 decision 4): of a series' stored downloads, the one whose choice the next
 * download repeats. One that is still downloading is the most recent choice (a season being queued
 * follows its first episode), and of several the one started last: a download id is minted at the
 * start and only counts up. Otherwise the one that finished last; otherwise any.
 */
fun List<StoredSource>.nearestEarlier(): StoredSource? =
    filter { DownloadFiles.isPartial(it.path) }.maxByOrNull { it.downloadId ?: Long.MIN_VALUE }
        ?: filter { it.downloadedAt != null }.maxByOrNull { it.downloadedAt ?: 0L }
        ?: firstOrNull()

/**
 * CE (#1294, ADR 0004 decision 4): the version a download of [item] that names none should be like:
 * the one the nearest earlier download of its series took, when that download had the same cap
 * ([maxBitrate]). Another cap is a new choice, and the downloader's own rule decides. Null for
 * anything but an episode.
 */
suspend fun DownloadSources.earlierVersionFor(
    item: Item,
    serverId: ServerId?,
    maxBitrate: Int?,
): EarlierVersion? {
    if (item !is Episode || serverId == null) return null
    val earlier =
        sourcesOfSeries(item.seriesId, serverId).filter { it.itemId != item.id }.nearestEarlier()
    return earlier?.takeIf { it.downloadMaxBitrate == maxBitrate }?.asEarlierVersion()
}

/**
 * What a later download is compared with: what this one was itself meant to be like, when it
 * followed an earlier one, and otherwise what it took. So the choice is handed down unchanged, also
 * past an episode that lacks the version and takes another, and after the chosen download is gone.
 */
fun StoredSource.asEarlierVersion() = like ?: EarlierVersion(name, height, bitrate)

/**
 * CE (#1294): of the [versions] of an episode about to be queued, the id of the one most like
 * [earlier], a download of its series read before it was removed. For a caller that removes the
 * only download that says which version a series takes (Smart Downloads, replacing a watched
 * episode): the downloader, which looks when the download starts, would find nothing to repeat.
 * Null when there is nothing to compare or the versions cannot be read.
 */
suspend fun versionToRepeat(
    earlier: StoredSource?,
    versions: suspend () -> List<ItemSource>,
): MediaSourceId? {
    return versionMostLike(earlier?.asEarlierVersion(), versions)
}

/**
 * Of the [versions] of an item, the id of the one most like [like]; null when it cannot be told.
 */
suspend fun versionMostLike(
    like: EarlierVersion?,
    versions: suspend () -> List<ItemSource>,
): MediaSourceId? {
    if (like == null) return null
    val offered =
        try {
            versions()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
    return versionLike(offered, like)?.id
}

/**
 * CE (#1304): true when a request for [sourceId] under [maxBitrate] asks for this partial download
 * again, so that it is resumed. A request that names another version, or has another cap, asks for
 * another file: the bytes on disk are not part of it.
 */
fun StoredSource.isAskedAgain(sourceId: MediaSourceId?, maxBitrate: Int?): Boolean =
    (sourceId == null || sourceId == id) && maxBitrate == downloadMaxBitrate
