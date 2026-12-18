package dev.jdtech.jellyfin.application.downloads.service

import dev.jdtech.jellyfin.application.downloads.port.DownloadText
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.downloads.model.DownloadFacts
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStage
import dev.jdtech.jellyfin.domain.downloads.model.Transfer
import dev.jdtech.jellyfin.domain.downloads.rule.withFacts as stageWithFacts

/*
 * #970, ADR 0003 step 7: the queue stores each download's stage. These read a fact of the stage
 * under the name the entry had for it before, so the tests read as they did, and build the entries
 * a test puts in the list or hands to a function.
 */

internal val DownloadQueue.Entry.addedAt: Long
    get() = stage.facts.addedAt

internal val DownloadQueue.Entry.maxBitrate: Int?
    get() = stage.facts.maxBitrate

internal val DownloadQueue.Entry.smartQueued: Boolean
    get() = stage.facts.smartQueued

internal val DownloadQueue.Entry.retryCount: Int
    get() = stage.facts.retryCount

/** When a queued download may start again, or null. */
internal val DownloadQueue.Entry.retryAt: Long?
    get() = (stage as? DownloadStage.Queued)?.retryAt

internal val DownloadQueue.Entry.waitingForNetwork: Boolean
    get() = (stage as? DownloadStage.Queued)?.waitingForNetwork == true

internal val DownloadQueue.Entry.retryWhenServerReturns: Boolean
    get() = (stage as? DownloadStage.Failed)?.resumesWhenServerReturns == true

internal val DownloadQueue.Entry.startedAt: Long?
    get() = stage.transferOrNull?.startedAt

/** A queued entry of [item], as a test puts it in the list. */
internal fun queuedEntry(
    item: Item,
    addedAt: Long = 0L,
    smartQueued: Boolean = false,
    retryCount: Int = 0,
    retryAt: Long? = null,
    waitingForNetwork: Boolean = false,
): DownloadQueue.Entry =
    DownloadQueue.Entry(
        item = item,
        stage =
            DownloadStage.Queued(
                DownloadFacts(item.id, null, smartQueued, addedAt, retryCount),
                retryAt = retryAt,
                waitingForNetwork = waitingForNetwork,
            ),
    )

/** A running entry of [item] with engine task [downloadId]. */
internal fun runningEntry(
    item: Item,
    downloadId: Long = 1L,
    addedAt: Long = 0L,
    retryCount: Int = 0,
): DownloadQueue.Entry =
    DownloadQueue.Entry(
        item = item,
        stage =
            DownloadStage.Running(
                DownloadFacts(item.id, null, false, addedAt, retryCount),
                Transfer(downloadId, startedAt = addedAt, isTranscode = false),
            ),
    )

/** A paused entry of [item]. */
internal fun pausedEntry(item: Item, downloadId: Long = 1L): DownloadQueue.Entry =
    DownloadQueue.Entry(
        item = item,
        stage =
            DownloadStage.Paused(
                DownloadFacts(item.id, null, false, 0L),
                Transfer(downloadId, startedAt = 0L, isTranscode = false),
            ),
    )

/** A finished entry of [item]. */
internal fun finishedEntry(item: Item, downloadId: Long = 1L): DownloadQueue.Entry =
    DownloadQueue.Entry(
        item = item,
        stage =
            DownloadStage.Finished(
                DownloadFacts(item.id, null, false, 0L),
                Transfer(downloadId, startedAt = 0L, isTranscode = false),
            ),
    )

/**
 * A failed entry of [item] with the words [failure], failed to start (no [transfer]) or in a
 * transfer.
 */
internal fun failedEntry(
    item: Item,
    failure: DownloadText? = null,
    smartQueued: Boolean = false,
    retryCount: Int = 0,
    transfer: Transfer? = null,
    resumesWhenServerReturns: Boolean = false,
): DownloadQueue.Entry =
    DownloadQueue.Entry(
        item = item,
        stage =
            DownloadStage.Failed(
                DownloadFacts(item.id, null, smartQueued, 0L, retryCount),
                reason = null,
                resumesWhenServerReturns = resumesWhenServerReturns,
                transfer = transfer,
            ),
        failure = failure,
    )

/** This entry with its stage's facts changed by [change]. */
internal fun DownloadQueue.Entry.withFacts(
    change: (DownloadFacts) -> DownloadFacts,
): DownloadQueue.Entry = copy(stage = stage.stageWithFacts(change(stage.facts)))
