package com.ios27.appstore.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.DisplayMetrics
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.res.ResourcesCompat
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ResolvedInstalledIcon(
    val imageBitmap: ImageBitmap,
    val isFullBleed: Boolean
)

/**
 * Off-main-thread, bounded-LRU loader for installed app icons that bypasses
 * OEM launcher masks (such as Samsung One UI's squircle/circle wrapper) by
 * rendering AdaptiveIconDrawable background + foreground layers directly at
 * full bleed, then sampling the 4 corners to classify full-bleed vs legacy
 * transparent-corner icons.
 */
object InstalledAppIconLoader {

    private const val MAX_CACHE_ENTRIES = 320
    private const val DEFAULT_TARGET_PX = 180

    private val cache = object : LruCache<String, ResolvedInstalledIcon>(MAX_CACHE_ENTRIES) {}
    private val latestKeyByPackage = ConcurrentHashMap<String, String>()

    fun peekCached(packageName: String): ResolvedInstalledIcon? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        val key = latestKeyByPackage[pkg] ?: return null
        return synchronized(cache) { cache.get(key) }
    }

    suspend fun load(
        context: Context,
        packageName: String,
        targetPx: Int = DEFAULT_TARGET_PX
    ): ResolvedInstalledIcon? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val sizePx = targetPx.coerceIn(96, 256)

        val lastUpdateTime = runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0).lastUpdateTime
        }.getOrDefault(0L)
        val cacheKey = "$pkg:$lastUpdateTime"

        synchronized(cache) { cache.get(cacheKey) }?.let { hit ->
            latestKeyByPackage[pkg] = cacheKey
            return@withContext hit
        }

        // Step A: Fetch raw unmasked APK drawable first (bypasses OEM PackageManager mask)
        val rawDrawable: Drawable? = runCatching {
            val appInfo = pm.getApplicationInfo(pkg, 0)
            if (appInfo.icon != 0) {
                val res = pm.getResourcesForApplication(appInfo)
                ResourcesCompat.getDrawableForDensity(
                    res,
                    appInfo.icon,
                    DisplayMetrics.DENSITY_XXXHIGH,
                    null
                ) ?: ResourcesCompat.getDrawable(res, appInfo.icon, null)
            } else {
                null
            }
        }.getOrNull() ?: runCatching { pm.getApplicationIcon(pkg) }.getOrNull()

        if (rawDrawable == null) return@withContext null

        val bitmap = runCatching {
            renderUnmaskedBitmap(rawDrawable, sizePx)
        }.getOrNull() ?: return@withContext null

        // Step D: Corner opacity check
        val isFullBleed = checkCornersOpaque(bitmap)
        val resolved = ResolvedInstalledIcon(
            imageBitmap = bitmap.asImageBitmap(),
            isFullBleed = isFullBleed
        )

        synchronized(cache) { cache.put(cacheKey, resolved) }
        latestKeyByPackage[pkg] = cacheKey
        resolved
    }

    private fun renderUnmaskedBitmap(rawDrawable: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Step B: AdaptiveIconDrawable — draw background & foreground layers directly (NO OEM mask)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rawDrawable is AdaptiveIconDrawable) {
            val inset = (sizePx * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
            rawDrawable.background?.let { bg ->
                val mutated = bg.constantState?.newDrawable()?.mutate() ?: bg.mutate()
                mutated.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                mutated.draw(canvas)
            }
            rawDrawable.foreground?.let { fg ->
                val mutated = fg.constantState?.newDrawable()?.mutate() ?: fg.mutate()
                mutated.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                mutated.draw(canvas)
            }
            return bitmap
        }

        // Step C: Legacy / non-adaptive Drawable
        val mutated = rawDrawable.constantState?.newDrawable()?.mutate() ?: rawDrawable.mutate()
        mutated.setBounds(0, 0, sizePx, sizePx)
        mutated.draw(canvas)
        return bitmap
    }

    private fun checkCornersOpaque(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return false
        val corners = intArrayOf(
            bitmap.getPixel(3, 3),
            bitmap.getPixel(w - 4, 3),
            bitmap.getPixel(3, h - 4),
            bitmap.getPixel(w - 4, h - 4)
        )
        return corners.all { android.graphics.Color.alpha(it) >= 230 }
    }
}
