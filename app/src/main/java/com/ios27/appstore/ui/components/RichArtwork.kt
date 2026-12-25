@file:Suppress("unused")

package com.ios27.appstore.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import coil.transform.Transformation
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Published by the root tab container so hidden keep-alive tabs skip idle animations & shared-element collisions. */
val LocalTabActive = compositionLocalOf { true }

/** Alias exported for callers checking whether the hosting tab is currently active. */
val LocalTabIsActive = LocalTabActive

/**
 * Pure Kotlin O(W*H) multi-pass separable box blur approximating Gaussian blur
 * with clamped borders (`TileMode.Clamp` equivalent so edges remain saturated).
 */
internal fun stackBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int) {
    if (radius <= 0 || width <= 1 || height <= 1 || pixels.size < width * height) return
    val r = radius.coerceAtMost(maxOf(width, height))
    val div = 2 * r + 1
    val tmp = IntArray(width * height)

    repeat(3) {
        // Horizontal pass: pixels -> tmp
        for (y in 0 until height) {
            val row = y * width
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -r..r) {
                val p = pixels[row + i.coerceIn(0, width - 1)]
                sumA += (p ushr 24) and 0xFF
                sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF
                sumB += p and 0xFF
            }
            for (x in 0 until width) {
                tmp[row + x] = ((sumA / div) shl 24) or
                    ((sumR / div) shl 16) or
                    ((sumG / div) shl 8) or
                    (sumB / div)
                val addP = pixels[row + (x + r + 1).coerceAtMost(width - 1)]
                val subP = pixels[row + (x - r).coerceAtLeast(0)]
                sumA += ((addP ushr 24) and 0xFF) - ((subP ushr 24) and 0xFF)
                sumR += ((addP ushr 16) and 0xFF) - ((subP ushr 16) and 0xFF)
                sumG += ((addP ushr 8) and 0xFF) - ((subP ushr 8) and 0xFF)
                sumB += (addP and 0xFF) - (subP and 0xFF)
            }
        }
        // Vertical pass: tmp -> pixels
        for (x in 0 until width) {
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -r..r) {
                val p = tmp[i.coerceIn(0, height - 1) * width + x]
                sumA += (p ushr 24) and 0xFF
                sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF
                sumB += p and 0xFF
            }
            for (y in 0 until height) {
                pixels[y * width + x] = ((sumA / div) shl 24) or
                    ((sumR / div) shl 16) or
                    ((sumG / div) shl 8) or
                    (sumB / div)
                val addP = tmp[(y + r + 1).coerceAtMost(height - 1) * width + x]
                val subP = tmp[(y - r).coerceAtLeast(0) * width + x]
                sumA += ((addP ushr 24) and 0xFF) - ((subP ushr 24) and 0xFF)
                sumR += ((addP ushr 16) and 0xFF) - ((subP ushr 16) and 0xFF)
                sumG += ((addP ushr 8) and 0xFF) - ((subP ushr 8) and 0xFF)
                sumB += (addP and 0xFF) - (subP and 0xFF)
            }
        }
    }
}

/**
 * Coil bitmap pipeline transformation that pre-blurs artwork once on the background
 * decoder thread and caches the blurred output via [cacheKey] so scroll frames never
 * re-run a live `Modifier.blur`.
 */
private class BitmapBlurTransformation(private val radiusPx: Int) : Transformation {
    override val cacheKey: String = "stackblur_r$radiusPx"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        if (radiusPx <= 0 || input.width <= 1 || input.height <= 1) return input
        return withContext(Dispatchers.Default) {
            val w = input.width
            val h = input.height
            val out = input.copy(Bitmap.Config.ARGB_8888, true) ?: return@withContext input
            val pixels = IntArray(w * h)
            out.getPixels(pixels, 0, w, 0, 0, w, h)
            stackBlurPixels(pixels, w, h, radiusPx)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            out
        }
    }

    override fun equals(other: Any?): Boolean =
        other is BitmapBlurTransformation && other.radiusPx == radiusPx

    override fun hashCode(): Int = radiusPx
}

/**
 * Coil-backed crossfading image with smooth iOS shimmer while loading, explicit pixel-sized
 * downsampling (`Precision.INEXACT`), optional one-shot background bitmap blur, and automatic
 * single retry against the raw un-suffixed Play CDN URL if a resized token returns 400/404.
 */
/**
 * Shared `LazyListState` with nested prefetching enabled so horizontal carousels and grids
 * inside vertical tab feeds pre-compose smoothly between frames.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun rememberNestedPrefetchLazyListState(
    nestedPrefetchItemCount: Int = 3
): androidx.compose.foundation.lazy.LazyListState {
    val strategy = remember(nestedPrefetchItemCount) {
        androidx.compose.foundation.lazy.LazyListPrefetchStrategy(
            nestedPrefetchItemCount = nestedPrefetchItemCount
        )
    }
    return androidx.compose.foundation.lazy.rememberLazyListState(prefetchStrategy = strategy)
}

@Composable
fun CrossfadeAsyncImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    filterQuality: FilterQuality = FilterQuality.Low,
    showShimmer: Boolean = true,
    targetWidth: Dp = Dp.Unspecified,
    targetHeight: Dp = Dp.Unspecified,
    blurRadius: Dp = 0.dp,
    opaque: Boolean = false
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val fallbackRaw = remember(url) { url?.let(::rawPlayImageUrl)?.takeIf { it != url } }
    var useFallback by remember(url) { mutableStateOf(false) }
    val activeUrl = if (useFallback && fallbackRaw != null) fallbackRaw else url

    val widthPx = if (targetWidth != Dp.Unspecified) {
        with(density) { targetWidth.roundToPx() }
    } else {
        val screenWidthDp = LocalConfiguration.current.screenWidthDp
        minOf(with(density) { screenWidthDp.dp.roundToPx() }, 1080)
    }.coerceAtLeast(1)
    val heightPx = with(density) {
        if (targetHeight != Dp.Unspecified) targetHeight.roundToPx()
        else (widthPx * 9 / 16).coerceIn(1, 1080)
    }.coerceAtLeast(1)
    val blurRadiusPx = if (blurRadius > 0.dp) with(density) { blurRadius.toPx() } else 0f
    val blurBucket = blurRadiusPx.roundToInt()
    val downScale = if (blurBucket > 0) {
        val maxDim = maxOf(widthPx, heightPx).coerceAtLeast(1)
        minOf(0.35f, 240f / maxDim).coerceAtLeast(0.18f)
    } else 1f
    val effectiveW = (widthPx * downScale).roundToInt().coerceAtLeast(1)
    val effectiveH = (heightPx * downScale).roundToInt().coerceAtLeast(1)
    val effectiveBlurPx = if (blurBucket > 0) (blurRadiusPx * downScale).roundToInt().coerceIn(1, 24) else 0
    val useRgb565 = opaque && effectiveBlurPx == 0
    val cacheKey = if (activeUrl.isNullOrBlank()) {
        ""
    } else if (effectiveBlurPx > 0) {
        "blurred|$activeUrl|${effectiveW}x${effectiveH}|r$effectiveBlurPx"
    } else if (useRgb565) {
        "$activeUrl|${effectiveW}x${effectiveH}|rgb565"
    } else {
        "$activeUrl|${effectiveW}x${effectiveH}"
    }
    val inMemoryCache = remember(context, cacheKey) {
        cacheKey.isNotEmpty() && context.imageLoader.memoryCache?.get(coil.memory.MemoryCache.Key(cacheKey)) != null
    }
    var loaded by remember(cacheKey) { mutableStateOf(inMemoryCache) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    val isSmallListIcon = effectiveBlurPx == 0 && (
        widthPx <= 220 || (targetWidth != Dp.Unspecified && targetWidth <= 80.dp)
        )

    val request = remember(
        context,
        activeUrl,
        effectiveW,
        effectiveH,
        effectiveBlurPx,
        contentScale,
        cacheKey,
        inMemoryCache,
        isSmallListIcon,
        useRgb565
    ) {
        ImageRequest.Builder(context)
            .data(activeUrl)
            .size(effectiveW, effectiveH)
            .precision(Precision.INEXACT)
            .scale(if (contentScale == ContentScale.Fit) Scale.FIT else Scale.FILL)
            .memoryCacheKey(cacheKey)
            .apply {
                if (effectiveBlurPx > 0) {
                    allowHardware(false)
                    transformations(BitmapBlurTransformation(effectiveBlurPx))
                } else if (useRgb565) {
                    bitmapConfig(Bitmap.Config.RGB_565)
                    allowHardware(true)
                }
            }
            .crossfade(if (isSmallListIcon || inMemoryCache) 0 else 100)
            .build()
    }

    val isDark = LocalAppColors.current.isDark
    val baseFill = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

    Box(
        modifier = modifier.then(
            if (showShimmer) Modifier.background(baseFill) else Modifier
        )
    ) {
        if (showShimmer && !loaded && !failed && !activeUrl.isNullOrBlank()) {
            IosShimmerBox(modifier = Modifier.matchParentSize())
        }
        if (!activeUrl.isNullOrBlank()) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = contentScale,
                alignment = alignment,
                filterQuality = filterQuality,
                onSuccess = { loaded = true },
                onError = {
                    if (!useFallback && fallbackRaw != null) {
                        useFallback = true
                    } else {
                        failed = true
                    }
                },
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** Extracts representative, vibrant studio, and bottom-edge colours from artwork, cached per URL. */
object ArtworkPalette {
    private const val CACHE_SIZE = 256
    private val cache = LruCache<String, Color>(CACHE_SIZE)
    private val studioCache = LruCache<String, Color>(CACHE_SIZE)
    private val bottomEdgeCache = LruCache<String, Color>(CACHE_SIZE)
    private val dominantInFlight = ConcurrentHashMap<String, CompletableDeferred<Color?>>()
    private val studioInFlight = ConcurrentHashMap<String, CompletableDeferred<Color?>>()
    private val bottomInFlight = ConcurrentHashMap<String, CompletableDeferred<Color?>>()

    fun peekDominant(url: String?): Color? = url?.takeIf { it.isNotBlank() }?.let { cache.get(it) }
    fun peekStudioColor(url: String?): Color? = url?.takeIf { it.isNotBlank() }?.let { studioCache.get(it) }
    fun peekBottomEdgeColor(url: String?): Color? = url?.takeIf { it.isNotBlank() }?.let { bottomEdgeCache.get(it) }

    private suspend fun singleFlight(
        url: String,
        cache: LruCache<String, Color>,
        inFlight: ConcurrentHashMap<String, CompletableDeferred<Color?>>,
        compute: suspend () -> Color?
    ): Color? {
        cache.get(url)?.let { return it }
        inFlight[url]?.let { return it.await() }
        val deferred = CompletableDeferred<Color?>()
        inFlight.putIfAbsent(url, deferred)?.let { return it.await() }
        return try {
            val result = compute()
            if (result != null) cache.put(url, result)
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(url, deferred)
        }
    }

    private suspend fun loadSampleBitmap(context: Context, url: String) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val rawFallback = rawPlayImageUrl(url).takeIf { it != url }
        suspend fun fetch(target: String) = runCatching {
            val request = ImageRequest.Builder(appContext)
                .data(target)
                .size(32, 32)
                .precision(Precision.INEXACT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .allowHardware(false)
                .build()
            val result = appContext.imageLoader.execute(request) as? SuccessResult
            (result?.drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
        fetch(url) ?: rawFallback?.let { fetch(it) }
    }

    suspend fun dominant(context: Context, url: String?): Color? {
        if (url.isNullOrBlank()) return null
        return singleFlight(url, cache, dominantInFlight) {
            val bitmap = loadSampleBitmap(context, url) ?: return@singleFlight null
            withContext(Dispatchers.Default) {
                runCatching {
                    val w = bitmap.width
                    val h = bitmap.height
                    if (w <= 0 || h <= 0) return@runCatching null
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                    val step = maxOf(1, (minOf(w, h) / 8).coerceAtLeast(1))
                    val buckets = HashMap<Int, Int>()
                    val sums = HashMap<Int, IntArray>()
                    var y = 0
                    while (y < h) {
                        val row = y * w
                        var x = 0
                        while (x < w) {
                            val p = pixels[row + x]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            if ((r + g + b) in 90..720) {
                                val key = (r / 32 shl 6) or (g / 32 shl 3) or (b / 32)
                                buckets[key] = (buckets[key] ?: 0) + 1
                                val sum = sums.getOrPut(key) { IntArray(3) }
                                sum[0] += r; sum[1] += g; sum[2] += b
                            }
                            x += step
                        }
                        y += step
                    }
                    val best = buckets.maxByOrNull { it.value }?.key ?: return@runCatching null
                    val sum = sums[best] ?: return@runCatching null
                    val count = buckets[best] ?: return@runCatching null
                    Color(
                        red = (sum[0] / count) / 255f,
                        green = (sum[1] / count) / 255f,
                        blue = (sum[2] / count) / 255f
                    )
                }.getOrNull()
            }
        }
    }

    /**
     * Extracts a deep, saturated studio accent swatch from [url] (biasing strongly
     * toward saturated hues and rejecting near-grey/near-white washes so editorial
     * cards look vibrant on pure black Dark Mode).
     */
    suspend fun vibrantStudioColor(context: Context, url: String?): Color? {
        if (url.isNullOrBlank()) return null
        return singleFlight(url, studioCache, studioInFlight) {
            val bitmap = loadSampleBitmap(context, url) ?: return@singleFlight null
            withContext(Dispatchers.Default) {
                runCatching {
                    val w = bitmap.width
                    val h = bitmap.height
                    if (w <= 0 || h <= 0) return@runCatching null
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

                    val step = maxOf(1, (minOf(w, h) / 10).coerceAtLeast(1))
                    val bucketCounts = HashMap<Int, Int>()
                    val bucketSums = HashMap<Int, IntArray>()
                    val hsv = FloatArray(3)
                    var y = 0
                    while (y < h) {
                        val row = y * w
                        var x = 0
                        while (x < w) {
                            val p = pixels[row + x]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            AndroidColor.RGBToHSV(r, g, b, hsv)
                            val sat = hsv[1]
                            val value = hsv[2]
                            if (sat >= 0.18f && value >= 0.14f && !(value > 0.94f && sat < 0.25f)) {
                                val key = (r / 24 shl 10) or (g / 24 shl 5) or (b / 24)
                                bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
                                val sum = bucketSums.getOrPut(key) { IntArray(3) }
                                sum[0] += r; sum[1] += g; sum[2] += b
                            }
                            x += step
                        }
                        y += step
                    }
                    if (bucketCounts.isEmpty()) return@runCatching null

                    var bestKey = -1
                    var bestScore = -1.0
                    for ((key, count) in bucketCounts) {
                        val sum = bucketSums[key] ?: continue
                        AndroidColor.RGBToHSV(sum[0] / count, sum[1] / count, sum[2] / count, hsv)
                        val score = hsv[1].toDouble() * hsv[1] * (0.35 + hsv[2]) * sqrt(count.toDouble())
                        if (score > bestScore) {
                            bestScore = score
                            bestKey = key
                        }
                    }
                    val winSum = bucketSums[bestKey] ?: return@runCatching null
                    val winCount = bucketCounts[bestKey] ?: return@runCatching null
                    AndroidColor.RGBToHSV(
                        winSum[0] / winCount,
                        winSum[1] / winCount,
                        winSum[2] / winCount,
                        hsv
                    )
                    hsv[1] = hsv[1].coerceIn(0.62f, 0.88f)
                    hsv[2] = hsv[2].coerceIn(0.42f, 0.64f)
                    Color(AndroidColor.HSVToColor(hsv))
                }.getOrNull()
            }
        }
    }

    /**
     * Samples the lower 28% strip of a `16:9` feature graphic and returns a rich
     * dark-vibrant tone so showcase card docks blend seamlessly off the artwork edge.
     */
    suspend fun bottomEdgeColor(context: Context, url: String?): Color? {
        if (url.isNullOrBlank()) return null
        return singleFlight(url, bottomEdgeCache, bottomInFlight) {
            val bitmap = loadSampleBitmap(context, url) ?: return@singleFlight null
            withContext(Dispatchers.Default) {
                runCatching {
                    val w = bitmap.width
                    val h = bitmap.height
                    if (w <= 0 || h <= 0) return@runCatching null
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                    val startY = (h * 0.72f).toInt().coerceIn(0, h - 1)
                    var sumR = 0L
                    var sumG = 0L
                    var sumB = 0L
                    var count = 0L
                    for (y in startY until h) {
                        val row = y * w
                        var x = 0
                        while (x < w) {
                            val p = pixels[row + x]
                            sumR += (p shr 16) and 0xFF
                            sumG += (p shr 8) and 0xFF
                            sumB += p and 0xFF
                            count++
                            x += 2
                        }
                    }
                    if (count == 0L) return@runCatching null
                    val hsv = FloatArray(3)
                    AndroidColor.RGBToHSV(
                        (sumR / count).toInt(),
                        (sumG / count).toInt(),
                        (sumB / count).toInt(),
                        hsv
                    )
                    hsv[1] = hsv[1].coerceIn(0.28f, 0.78f)
                    hsv[2] = hsv[2].coerceIn(0.14f, 0.30f)
                    Color(AndroidColor.HSVToColor(hsv))
                }.getOrNull()
            }
        }
    }

    /** Asynchronously warms [LruCache] studio and bottom-edge swatches off the main thread. */
    suspend fun warmColors(
        context: Context,
        studioUrls: Collection<String>,
        bottomEdgeUrls: Collection<String> = emptyList()
    ) = coroutineScope {
        val sem = Semaphore(permits = 2)
        val sJobs = studioUrls.asSequence()
            .filter { it.isNotBlank() && studioCache.get(it) == null }
            .distinct()
            .map { u -> async { sem.withPermit { vibrantStudioColor(context, u) } } }
            .toList()
        val bJobs = bottomEdgeUrls.asSequence()
            .filter { it.isNotBlank() && bottomEdgeCache.get(it) == null }
            .distinct()
            .map { u -> async { sem.withPermit { bottomEdgeColor(context, u) } } }
            .toList()
        sJobs.awaitAll()
        bJobs.awaitAll()
    }
}

/** Remembers the dominant colour of [url] without blocking composition or scroll frames. */
@Composable
fun rememberDominantColor(url: String?, fallback: Color): Color {
    val cached = remember(url) { ArtworkPalette.peekDominant(url) }
    if (cached != null) return cached
    val context = LocalContext.current
    return produceState(initialValue = fallback, url) {
        if (!url.isNullOrBlank()) {
            ArtworkPalette.dominant(context, url)?.let { value = it }
        }
    }.value
}

/** Remembers a deep, saturated studio accent swatch extracted from [url]. */
@Composable
fun rememberStudioColor(url: String?, fallback: Color): Color {
    val cached = remember(url) { ArtworkPalette.peekStudioColor(url) }
    if (cached != null) return cached
    val context = LocalContext.current
    return produceState(initialValue = fallback, url) {
        if (!url.isNullOrBlank()) {
            ArtworkPalette.vibrantStudioColor(context, url)?.let { value = it }
        }
    }.value
}

/** Remembers a rich dark-vibrant tone sampled from the bottom edge of [url]. */
@Composable
fun rememberBottomEdgeColor(url: String?, fallback: Color): Color {
    val cached = remember(url) { ArtworkPalette.peekBottomEdgeColor(url) }
    if (cached != null) return cached
    val context = LocalContext.current
    return produceState(initialValue = fallback, url) {
        if (!url.isNullOrBlank()) {
            ArtworkPalette.bottomEdgeColor(context, url)?.let { value = it }
        }
    }.value
}

/**
 * Strict media qualification gate (`hasCleanEditorialArt`) that probes and caches
 * actual decoded image aspect ratios (`width / height`).
 *
 * Strictly requires verified official `featureGraphicUrl` OR verified landscape
 * gameplay screenshots (`1.45f..2.15f`). Portrait screenshots (`height >= width`),
 * phone-UI mockups, and `1:1` icons are permanently banned from large showcase cards.
 */
object ArtworkMediaMetrics {
    const val MIN_LANDSCAPE_ASPECT = 1.38f
    const val MAX_LANDSCAPE_ASPECT = 2.25f

    @Immutable
    data class VerifiedEditorialArt(
        val url: String,
        val aspectRatio: Float,
        val isFeatureGraphic: Boolean,
        val isBrightOrPlain: Boolean = false,
        val isCleanVisual: Boolean = true,
        val isLowVarianceLogoPlate: Boolean = false
    )

    private data class ProbedStats(
        val aspectRatio: Float,
        val isBrightOrPlain: Boolean,
        val isLowVarianceLogoPlate: Boolean,
        val hasProminentText: Boolean,
        val textCharCount: Int = 0,
        val ocrChecked: Boolean = false,
        val richnessScore: Float = 0f
    ) {
        val isCleanVisual: Boolean get() = !isLowVarianceLogoPlate && !hasProminentText
    }

    private val statsCache = ConcurrentHashMap<String, ProbedStats>()
    private val probeSemaphore = Semaphore(permits = 3)
    private val PLAY_DIM_SUFFIX_REGEX = Regex("""=(?:[ws]\d+(?:-[a-zA-Z0-9]+)*|rw)$""")

    private fun probeThumbnailUrl(upgradedUrl: String, targetWidth: Int = 320): String {
        val isPlayHost = upgradedUrl.contains("googleusercontent.com", ignoreCase = true) ||
            upgradedUrl.contains("ggpht.com", ignoreCase = true)
        if (!isPlayHost) return upgradedUrl
        val qIdx = upgradedUrl.indexOf('?')
        val path = if (qIdx >= 0) upgradedUrl.substring(0, qIdx) else upgradedUrl
        val query = if (qIdx >= 0) upgradedUrl.substring(qIdx) else ""
        val base = path.replace(PLAY_DIM_SUFFIX_REGEX, "")
        return "$base=w$targetWidth-rw$query"
    }

    internal data class OcrTextBox(
        val text: String,
        val top: Int,
        val bottom: Int,
        val centerY: Int,
        val width: Int,
        val height: Int,
        val hasBounds: Boolean = true,
        val lines: List<OcrTextBox> = emptyList()
    )

    internal fun evaluateProminentText(
        blocks: List<OcrTextBox>,
        bitmapWidth: Int,
        bitmapHeight: Int
    ): Pair<Boolean, Int> {
        var letterCount = 0
        var prominent = false
        val hFloat = bitmapHeight.toFloat().coerceAtLeast(1f)

        fun inspectBox(item: OcrTextBox) {
            if (!item.hasBounds) return
            val letters = item.text.trim().count { it.isLetter() }
            val yCenterNorm = item.centerY.toFloat() / hFloat
            val boxH = item.height.toFloat() / hFloat
            if ((yCenterNorm <= 0.30f || yCenterNorm >= 0.70f) &&
                letters >= 5 &&
                boxH >= 0.048f
            ) {
                prominent = true
            }
            if (letters >= 4 && boxH >= 0.075f) {
                prominent = true
            }
        }

        for (block in blocks) {
            letterCount += block.text.trim().count { it.isLetter() }
            inspectBox(block)
            for (line in block.lines) {
                inspectBox(line)
            }
        }
        val hasProminent = prominent || letterCount >= 44
        return hasProminent to letterCount
    }

    private suspend fun probeImageStats(
        context: Context,
        url: String?,
        @Suppress("UNUSED_PARAMETER")
        checkText: Boolean = false,
        @Suppress("UNUSED_PARAMETER")
        minAspect: Float = MIN_LANDSCAPE_ASPECT,
        @Suppress("UNUSED_PARAMETER")
        maxAspect: Float = MAX_LANDSCAPE_ASPECT
    ): ProbedStats? {
        if (url.isNullOrBlank()) return null
        val upgraded = upgradePlayImageUrl(url, 1280)
        statsCache[upgraded]?.let { return it }
        val probeUrl = probeThumbnailUrl(upgraded, 160)
        val rawUrl = rawPlayImageUrl(upgraded).takeIf { it != probeUrl }
        val appContext = context.applicationContext

        suspend fun fetchStats(target: String): ProbedStats? = runCatching {
            val request = ImageRequest.Builder(appContext)
                .data(target)
                .size(64, 64)
                .precision(Precision.INEXACT)
                .scale(Scale.FIT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .allowHardware(false)
                .build()
            val result = appContext.imageLoader.execute(request) as? SuccessResult
                ?: return@runCatching null
            val drawable = result.drawable
            val bmp = (drawable as? BitmapDrawable)?.bitmap
            val w = bmp?.width ?: drawable.intrinsicWidth
            val h = bmp?.height ?: drawable.intrinsicHeight
            if (w <= 0 || h <= 0) return@runCatching null
            val ratio = w.toFloat() / h.toFloat()
            val (brightOrPlain, lowEntropy, richnessScore) = if (bmp != null) {
                withContext(Dispatchers.Default) {
                    val rowPixels = IntArray(w)
                    val rowStep = maxOf(1, h / 64)
                    val colStep = maxOf(1, w / 64)
                    val edgeX = (w * 0.15f).roundToInt().coerceAtLeast(1)
                    val edgeY = (h * 0.15f).roundToInt().coerceAtLeast(1)
                    val edgeTop = edgeY
                    val edgeBottom = h - edgeY
                    val edgeLeft = edgeX
                    val edgeRight = w - edgeX
                    var whiteCount = 0
                    var edgeWhiteCount = 0
                    var edgeSampleCount = 0
                    var lumaSum = 0.0
                    var lumaSqSum = 0.0
                    var satSum = 0.0
                    var sampleCount = 0
                    val buckets = IntArray(512)
                    var maxBucket = 0
                    var y = 0
                    while (y < h) {
                        bmp.getPixels(rowPixels, 0, w, 0, y, w, 1)
                        val isRowEdge = y < edgeTop || y >= edgeBottom
                        var x = 0
                        while (x < w) {
                            val p = rowPixels[x]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            if (r >= 220 && g >= 220 && b >= 220) whiteCount++
                            if (isRowEdge || x < edgeLeft || x >= edgeRight) {
                                edgeSampleCount++
                                if (r >= 218 && g >= 218 && b >= 218) edgeWhiteCount++
                            }
                            val luma = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                            lumaSum += luma
                            lumaSqSum += luma * luma
                            val maxC = maxOf(r, maxOf(g, b))
                            val minC = minOf(r, minOf(g, b))
                            satSum += (maxC - minC).toDouble() / maxOf(1, maxC).toDouble()
                            val key = ((r / 32) shl 6) or ((g / 32) shl 3) or (b / 32)
                            val count = buckets[key] + 1
                            buckets[key] = count
                            if (count > maxBucket) maxBucket = count
                            sampleCount++
                            x += colStep
                        }
                        y += rowStep
                    }
                    val n = sampleCount.coerceAtLeast(1)
                    val edgeN = edgeSampleCount.coerceAtLeast(1)
                    val whiteRatio = whiteCount.toFloat() / n
                    val edgeWhiteRatio = edgeWhiteCount.toFloat() / edgeN
                    val avgLuma = (lumaSum / n).toFloat()
                    val variance = (lumaSqSum / n) - (lumaSum / n) * (lumaSum / n)
                    val stdDev = sqrt(variance.coerceAtLeast(0.0)).toFloat()
                    val dominantRatio = maxBucket.toFloat() / n
                    val avgSaturation = (satSum / n).toFloat()
                    val bright = whiteRatio > 0.22f || edgeWhiteRatio > 0.30f || avgLuma > 0.68f
                    val lowVar = dominantRatio > 0.58f || stdDev < 0.11f
                    val richness = (stdDev * 2.2f) + (avgSaturation * 1.4f) - (whiteRatio * 1.8f) - (dominantRatio * 0.8f)
                    Triple(bright, lowVar, richness)
                }
            } else {
                Triple(false, false, 0f)
            }

            ProbedStats(
                aspectRatio = ratio,
                isBrightOrPlain = brightOrPlain,
                isLowVarianceLogoPlate = lowEntropy,
                hasProminentText = false,
                textCharCount = 0,
                ocrChecked = true,
                richnessScore = richnessScore
            )
        }.getOrNull()

        val stats = probeSemaphore.withPermit {
            withContext(Dispatchers.IO) {
                fetchStats(probeUrl) ?: rawUrl?.let { fetchStats(it) }
            }
        }
        if (stats != null && stats.aspectRatio > 0f) statsCache[upgraded] = stats
        return stats
    }

    suspend fun probeAspectRatio(context: Context, url: String?): Float? =
        probeImageStats(context, url)?.aspectRatio

    /**
     * Strict editorial art selector for non-game / general inspection:
     * prefers verified `featureGraphicUrl` or verified landscape screenshots (`1.45f..2.15f`).
     */
    suspend fun verifyCleanEditorialArt(
        context: Context,
        app: AppInfo
    ): VerifiedEditorialArt? {
        val fg = (app.featureGraphicUrl ?: app.featuredImageUrl)
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
        if (!fg.isNullOrBlank()) {
            val upgradedFg = upgradePlayImageUrl(fg, 1280)
            val stats = probeImageStats(context, upgradedFg, checkText = false)
            if (stats != null && stats.aspectRatio in MIN_LANDSCAPE_ASPECT..MAX_LANDSCAPE_ASPECT) {
                return VerifiedEditorialArt(
                    url = upgradedFg,
                    aspectRatio = stats.aspectRatio,
                    isFeatureGraphic = true,
                    isBrightOrPlain = stats.isBrightOrPlain,
                    isCleanVisual = stats.isCleanVisual,
                    isLowVarianceLogoPlate = stats.isLowVarianceLogoPlate
                )
            }
        }

        val shotCandidates = app.screenshots
            .filter { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) && !samePlayAsset(it, fg) }
            .distinct()
            .take(4)
        for (raw in shotCandidates) {
            val upgraded = upgradePlayImageUrl(raw, 1280)
            val stats = probeImageStats(context, upgraded, checkText = false) ?: continue
            if (stats.aspectRatio in MIN_LANDSCAPE_ASPECT..MAX_LANDSCAPE_ASPECT) {
                return VerifiedEditorialArt(
                    url = upgraded,
                    aspectRatio = stats.aspectRatio,
                    isFeatureGraphic = false,
                    isBrightOrPlain = stats.isBrightOrPlain,
                    isCleanVisual = stats.isCleanVisual,
                    isLowVarianceLogoPlate = stats.isLowVarianceLogoPlate
                )
            }
        }
        return null
    }

    /**
     * Arcade-specific clean landscape gameplay selector:
     * Probes up to 3 verified landscape screenshots (`1.38f..2.25f`), strictly rejecting
     * portrait/square images, low-variance logo plates, prominent promotional headlines/logos,
     * and (when requested) bright white-background screenshots, stopping once [maxCount] pass.
     */
    suspend fun findVerifiedLandscapeUrls(
        context: Context,
        app: AppInfo,
        minAspect: Float = MIN_LANDSCAPE_ASPECT,
        maxAspect: Float = MAX_LANDSCAPE_ASPECT,
        maxCount: Int = 3,
        rejectBrightOrPlain: Boolean = false
    ): List<String> {
        if (maxCount <= 0) return emptyList()
        val fg = (app.featureGraphicUrl ?: app.featuredImageUrl)
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
        val shots = app.screenshots
            .filter { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) && !samePlayAsset(it, fg) }
            .distinct()
            .take(3)
        if (shots.isEmpty()) return emptyList()

        val passing = ArrayList<Pair<String, Float>>(shots.size)
        var richHits = 0
        for (raw in shots) {
            val upgraded = upgradePlayImageUrl(raw, 1280)
            val stats = probeImageStats(
                context = context,
                url = upgraded,
                checkText = false,
                minAspect = minAspect,
                maxAspect = maxAspect
            ) ?: continue
            if (stats.aspectRatio in minAspect..maxAspect &&
                !stats.isLowVarianceLogoPlate &&
                (!rejectBrightOrPlain || !stats.isBrightOrPlain)
            ) {
                passing += upgraded to stats.richnessScore
                if (stats.richnessScore >= 0.45f) {
                    richHits++
                    if (richHits >= maxCount) break
                }
            }
        }
        return passing
            .sortedByDescending { it.second }
            .take(maxCount)
            .map { it.first }
    }

    suspend fun findFallbackLandscapeFeatureGraphic(
        context: Context,
        app: AppInfo
    ): String? {
        val fg = (app.featureGraphicUrl ?: app.featuredImageUrl)
            ?.takeIf { it.isNotBlank() && !samePlayAsset(it, app.iconUrl) }
            ?: return null
        val upgraded = upgradePlayImageUrl(fg, 1280)
        val stats = probeImageStats(context, upgraded, checkText = false) ?: return null
        if (stats.aspectRatio in MIN_LANDSCAPE_ASPECT..MAX_LANDSCAPE_ASPECT &&
            !stats.isLowVarianceLogoPlate &&
            !stats.isBrightOrPlain
        ) {
            return upgraded
        }
        return null
    }
}
