package dev.jdtech.jellyfin.ce.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.catalog.model.Movie
import dev.jdtech.jellyfin.domain.catalog.model.Show
import dev.jdtech.jellyfin.domain.common.rule.Ticks
import dev.jdtech.jellyfin.utils.format
import java.util.Date

/**
 * CE: `S1 E6 · date · runtime · time left · ends at` for an episode, `year · runtime · time left ·
 * ends at` for a movie and `year · rating` for a show, leaving out what isn't known.
 */
@Composable
fun itemInfoLine(item: Item): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales.get(0)
    val remainingTicks = (item.runtimeTicks - item.playbackPositionTicks).coerceAtLeast(0)
    val inProgress = item.playbackPositionTicks > 0 && !item.played
    val parts = buildList {
        when (item) {
            is Episode -> {
                add(
                    stringResource(
                        CoreR.string.season_episode_number,
                        item.parentIndexNumber,
                        item.indexNumber,
                    ),
                )
                item.premiereDate?.let { add(it.format(locale)) }
            }
            is Movie -> item.productionYear?.let { add(it.toString()) }
            is Show -> {
                item.productionYear?.let { add(it.toString()) }
                item.officialRating?.let { add(it) }
            }
        }
        // A show's runtime is that of one episode, so it says nothing about when it ends.
        if (item.runtimeTicks > 0 && item !is Show) {
            add(stringResource(CoreR.string.runtime_minutes, minutes(item.runtimeTicks)))
            if (inProgress) {
                add(stringResource(CoreR.string.runtime_minutes_left, minutes(remainingTicks)))
            }
            val endsAt = Date(System.currentTimeMillis() + Ticks.toMilliseconds(remainingTicks))
            add(
                stringResource(
                    CoreR.string.ends_at,
                    DateFormat.getTimeFormat(context).format(endsAt),
                ),
            )
        }
    }
    return parts.joinToString(" · ")
}

/** Whole minutes, at least 1, so a short episode doesn't show "0 mins". */
private fun minutes(ticks: Long): Long = Ticks.toMinutes(ticks).coerceAtLeast(1)
