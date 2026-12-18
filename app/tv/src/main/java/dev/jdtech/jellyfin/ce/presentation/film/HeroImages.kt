package dev.jdtech.jellyfin.ce.presentation.film

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.HttpException
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.transition.CrossfadeTransition
import coil3.transition.Transition
import coil3.transition.TransitionTarget
import dev.jdtech.jellyfin.domain.catalog.model.Episode
import dev.jdtech.jellyfin.domain.catalog.model.Item
import dev.jdtech.jellyfin.domain.common.model.ItemId
import dev.jdtech.jellyfin.utils.withImageSize
import java.util.concurrent.ConcurrentHashMap

/**
 * The hero's backdrop and logo requests, and the prefetch of the cards around the focused one
 * (#155).
 *
 * The hero and the prefetch build their requests here, so a prefetched image is a memory cache hit
 * when the hero asks for it: same URL, same size and the URL as the memory cache key. The size is
 * explicit, not the layout's, so a request without a view decodes to the same bitmap.
 *
 * Nothing here is state: a prefetch recomposes nothing.
 */
internal class HeroImages(
    private val context: PlatformContext,
    private val imageLoader: ImageLoader,
    private val backdropWidthPx: Int,
    private val logoWidthPx: Int,
    private val logoHeightPx: Int,
    /** The URL of a season's backdrop, from the repository. */
    private val seasonBackdropUrl: (ItemId) -> String? = { null },
) {
    /** Prefetches that may still be loading, by memory cache key. */
    private val pending = mutableMapOf<MemoryCache.Key, Disposable>()

    /** Backdrops the server doesn't have (404), so the hero goes on to the next candidate. */
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun backdrop(item: Item): ImageRequest? = backdrop(item, hideStill = false)

    /** The first of [heroBackdropUrls] that isn't known to be missing. */
    fun backdrop(item: Item, hideStill: Boolean): ImageRequest? =
        heroBackdropUrls(item, backdropWidthPx, hideStill, seasonBackdropUrl)
            .firstOrNull { it !in missing }
            ?.let { request(it, backdropWidthPx, backdropWidthPx * 9 / 16, Scale.FILL) }

    fun logo(item: Item): ImageRequest? =
        heroLogoUrl(item, logoWidthPx)?.let { request(it, logoWidthPx, logoHeightPx, Scale.FIT) }

    /**
     * The memory cache key the hero keeps [uri] under as a backdrop, or null for none. A detail
     * page uses it as its backdrop's placeholder: opened from Home, it shows the hero's image
     * straight away while its own, larger one loads (#257).
     */
    fun backdropCacheKey(uri: String?): MemoryCache.Key? =
        uri?.withImageSize(backdropWidthPx, null)?.let { MemoryCache.Key(it) }

    private fun request(url: String, width: Int, height: Int, scale: Scale) =
        ImageRequest.Builder(context)
            .data(url)
            .memoryCacheKey(url)
            .size(width, height)
            .scale(scale)
            .precision(Precision.INEXACT)
            // A prefetch finds a missing image as well as the hero does, before focus gets there.
            .listener(
                onError = { _, result ->
                    if ((result.throwable as? HttpException)?.response?.code == 404) missing += url
                },
            )
            .build()

    private fun requests(item: Item) = listOfNotNull(backdrop(item), logo(item))

    /** True when the item's backdrop and logo can be drawn straight from the memory cache. */
    fun isCached(item: Item): Boolean = requests(item).all { it.isCached() }

    /** Waits for a prefetch of the item's images that is still loading. */
    suspend fun awaitPrefetch(item: Item): Boolean {
        val jobs = requests(item).mapNotNull { pending[it.key()]?.takeUnless { it.isDisposed } }
        jobs.forEach { it.job.join() }
        return jobs.isNotEmpty()
    }

    /**
     * Loads the images of [neighbours] into the memory cache. Prefetches for cards that are no
     * longer near [focused] are cancelled; one for [focused] itself keeps running, as the hero
     * waits for it.
     */
    fun prefetch(focused: Item, neighbours: List<Item>) {
        val wanted = neighbours.flatMap { requests(it) }
        val keep = (wanted + requests(focused)).mapTo(HashSet()) { it.key() }
        cancel { it !in keep }
        for (request in wanted) {
            val key = request.key()
            if (key in pending || request.isCached()) continue
            pending[key] = imageLoader.enqueue(request)
        }
    }

    /** Cancels prefetches whose key matches [which], and forgets the ones that are done. */
    fun cancel(which: (MemoryCache.Key) -> Boolean = { true }) {
        pending.entries.removeAll { (key, disposable) ->
            when {
                disposable.isDisposed -> true
                which(key) -> {
                    disposable.dispose()
                    true
                }
                else -> false
            }
        }
    }

    private fun ImageRequest.key() = MemoryCache.Key(memoryCacheKey!!, memoryCacheKeyExtras)

    private fun ImageRequest.isCached() = imageLoader.memoryCache?.get(key()) != null
}

/** The hero's requests at the current window size. */
@Composable
internal fun rememberHeroImages(seasonBackdropUrl: (ItemId) -> String? = { null }): HeroImages {
    val context = LocalContext.current
    val imageLoader = SingletonImageLoader.get(context)
    val backdropWidthPx =
        (LocalWindowInfo.current.containerSize.width * HERO_BACKDROP_WIDTH).toInt()
    val density = LocalDensity.current
    val logoWidthPx = with(density) { HERO_LOGO_MAX_WIDTH.roundToPx() }
    val logoHeightPx = with(density) { HERO_LOGO_MAX_HEIGHT.roundToPx() }
    // The lambda of a caller may be a new instance on every recomposition: a changed one must not
    // throw away the prefetched images.
    val currentSeasonBackdropUrl by rememberUpdatedState(seasonBackdropUrl)
    return remember(context, imageLoader, backdropWidthPx, logoWidthPx, logoHeightPx) {
        HeroImages(context, imageLoader, backdropWidthPx, logoWidthPx, logoHeightPx) {
            currentSeasonBackdropUrl(it)
        }
    }
}

/**
 * A detail page's full-screen backdrop. It is requested at the page's own size, with the hero's
 * smaller copy of the same image as the placeholder, so a page opened from Home doesn't show a bare
 * background while the backdrop decodes (#257), and at most [DETAIL_BACKDROP_MAX_WIDTH_PX] wide.
 * Without a hero copy in the memory cache it loads as before.
 */
@Composable
internal fun rememberDetailBackdrop(uri: String?): ImageRequest? {
    val context = LocalContext.current
    val images = rememberHeroImages()
    val widthPx =
        LocalWindowInfo.current.containerSize.width.coerceAtMost(DETAIL_BACKDROP_MAX_WIDTH_PX)
    return remember(uri, images, widthPx) {
        uri?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(widthPx, widthPx * 9 / 16)
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .placeholderMemoryCacheKey(images.backdropCacheKey(it))
                .build()
        }
    }
}

/** A detail page's backdrop is decoded at most this wide: 4K TVs don't need a 3840 px bitmap. */
internal const val DETAIL_BACKDROP_MAX_WIDTH_PX = 1280

/** The hero backdrop's share of the screen width, from the right. */
internal const val HERO_BACKDROP_WIDTH = .7f
internal val HERO_LOGO_MAX_WIDTH = 320.dp
internal val HERO_LOGO_MAX_HEIGHT = 80.dp

/**
 * The hero backdrop's crossfade over [durationMillis] (VISION §6: backdrops never cut), 0 for none.
 * Coil's own `crossfade` cuts to an image that comes from the memory cache, and the prefetch puts
 * nearly every backdrop there, so this one fades those too.
 */
internal fun heroCrossfade(durationMillis: Int): Transition.Factory =
    if (durationMillis <= 0) Transition.Factory.NONE
    else
        object : Transition.Factory {
            override fun create(target: TransitionTarget, result: ImageResult): Transition =
                CrossfadeTransition(target, result, durationMillis)
        }

/**
 * The backdrops the hero can show for [item], best first. An episode has its show's backdrop, then
 * its own, then its season's, then its own picture, the one on its card: a hero with the episode's
 * still beats an empty one.
 *
 * The server sends an episode the backdrop of its show but not of its season, so the season's is
 * asked for without a tag and may not exist: [HeroImages] skips it after the first 404.
 */
internal fun heroBackdropUrls(
    item: Item,
    widthPx: Int,
    hideStill: Boolean = false,
    seasonBackdropUrl: (ItemId) -> String? = { null },
): List<String> {
    val uris =
        when (item) {
            is Episode ->
                listOf(
                    item.images.showBackdrop,
                    // CE (#618): "Hide spoilers" leaves the episode's own pictures out.
                    item.images.backdrop.takeUnless { hideStill },
                    seasonBackdrop(item, seasonBackdropUrl),
                    item.images.primary.takeUnless { hideStill },
                )
            else -> listOf(item.images.backdrop)
        }
    return uris.filterNotNull().map { it.withImageSize(widthPx, null) }.distinct()
}

/**
 * The season's backdrop, from [seasonBackdropUrl], for an episode with a picture on the server. An
 * episode whose picture is a local file (a download) has none.
 */
private fun seasonBackdrop(episode: Episode, seasonBackdropUrl: (ItemId) -> String?): String? {
    val scheme = episode.images.primary?.toUri()?.scheme ?: return null
    if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) {
        return null
    }
    return seasonBackdropUrl(episode.seasonId)
}

/**
 * The backdrop the server said the item has: an episode's is its show's. The screensaver uses it,
 * which only wants pictures that are there.
 */
internal fun heroBackdropUrl(item: Item, widthPx: Int): String? {
    val uri =
        when (item) {
            is Episode -> item.images.showBackdrop ?: item.images.backdrop
            else -> item.images.backdrop
        }
    return uri?.withImageSize(widthPx, null)
}

internal fun heroLogoUrl(item: Item, widthPx: Int): String? {
    val uri = if (item is Episode) item.images.showLogo else item.images.logo
    return uri?.withImageSize(widthPx, null)
}

/**
 * The cards around [index] in a row of [size], nearest first and the next card before the previous
 * one, as focus moves right more often. At most [count] on each side.
 */
internal fun neighbourIndices(index: Int, size: Int, count: Int): List<Int> = buildList {
    for (distance in 1..count) {
        (index + distance).takeIf { it < size }?.let(::add)
        (index - distance).takeIf { it >= 0 }?.let(::add)
    }
}
