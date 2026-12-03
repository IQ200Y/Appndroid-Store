package com.ios27.appstore.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidPlatformFont
import android.graphics.fonts.FontFamily as AndroidPlatformFontFamily
import android.graphics.fonts.FontStyle as AndroidPlatformFontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.ios27.appstore.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Authentic iPhone composite variable font family.
 *
 * On Android 10+ (API 29+), every weight (`Normal`, `Medium`, `SemiBold`, `Bold`)
 * builds and caches a single [Typeface] via [Typeface.CustomFallbackBuilder] using:
 * 1. Primary: `R.font.sf_pro` with explicit `'wght'` variation axis and weight.
 * 2. Custom fallback: `R.font.sf_arabic` with matching `'wght'` variation axis and weight,
 *    so mixed Latin + Arabic text renders natively on the same line at every weight.
 * 3. System fallback: `"sans-serif"` for CJK (Japanese, Korean, Simplified Chinese) and symbols.
 *
 * On API < 29 and in pure JVM unit tests (where `Build.VERSION.SDK_INT == 0`), this safely
 * resolves to [FontFamily.SansSerif].
 */
val IosFontFamily: FontFamily =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        FontFamily(
            IosCompositeFont(FontWeight.Light),
            IosCompositeFont(FontWeight.Normal),
            IosCompositeFont(FontWeight.Medium),
            IosCompositeFont(FontWeight.SemiBold),
            IosCompositeFont(FontWeight.Bold),
            IosCompositeFont(FontWeight.ExtraBold),
            IosCompositeFont(FontWeight.Black),
        )
    } else {
        FontFamily.SansSerif
    }

private class IosCompositeFont(
    override val weight: FontWeight,
    override val style: FontStyle = FontStyle.Normal,
) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = IosCompositeTypefaceLoader,
    variationSettings = FontVariation.Settings(weight, style),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IosCompositeFont) return false
        if (weight != other.weight) return false
        if (style != other.style) return false
        if (variationSettings != other.variationSettings) return false
        return true
    }

    override fun hashCode(): Int {
        var result = weight.hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + variationSettings.hashCode()
        return result
    }

    override fun toString(): String =
        "IosCompositeFont(weight=$weight, style=$style)"
}

private object IosCompositeTypefaceLoader : AndroidFont.TypefaceLoader {
    private val cache = ConcurrentHashMap<Int, Typeface>()

    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val weight = font.weight.weight
        cache[weight]?.let { return it }
        val typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            IosCompositeTypefaceFactory.create(context, weight)
        } else {
            Typeface.DEFAULT
        } ?: return null
        return cache.putIfAbsent(weight, typeface) ?: typeface
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? =
        loadBlocking(context, font)
}

@RequiresApi(Build.VERSION_CODES.Q)
private object IosCompositeTypefaceFactory {
    fun create(context: Context, weight: Int): Typeface? {
        return try {
            val resources = context.resources
            val sfProFont = AndroidPlatformFont.Builder(resources, R.font.sf_pro)
                .setWeight(weight)
                .setSlant(AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT)
                .setFontVariationSettings("'wght' $weight")
                .build()
            val sfProFamily = AndroidPlatformFontFamily.Builder(sfProFont).build()

            val sfArabicFont = AndroidPlatformFont.Builder(resources, R.font.sf_arabic)
                .setWeight(weight)
                .setSlant(AndroidPlatformFontStyle.FONT_SLANT_UPRIGHT)
                .setFontVariationSettings("'wght' $weight")
                .build()
            val sfArabicFamily = AndroidPlatformFontFamily.Builder(sfArabicFont).build()

            Typeface.CustomFallbackBuilder(sfProFamily)
                .addCustomFallback(sfArabicFamily)
                .setSystemFallback("sans-serif")
                .build()
        } catch (_: Throwable) {
            Typeface.DEFAULT
        }
    }
}
