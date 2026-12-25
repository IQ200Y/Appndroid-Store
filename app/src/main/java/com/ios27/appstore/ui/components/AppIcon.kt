package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.ui.theme.LocalAppColors

private val SMALL_ICON_THRESHOLD = 96.dp
private val SQUIRCLE_ICON_SHAPE = RoundedCornerShape(percent = 22)

/**
 * Continuous-corner squircle app icon backed by a sleek iOS shimmer skeleton
 * (zero colored letter boxes) and automatic raw Play URL retry on CDN error.
 */
@Composable
fun SquircleAppIcon(
    url: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val highResUrl = remember(url) { url?.let { upgradePlayImageUrl(it, 256) } }
    val isDark = LocalAppColors.current.isDark
    val rimStroke = if (size > SMALL_ICON_THRESHOLD) 0.9.dp else 0.85.dp

    if (size <= SMALL_ICON_THRESHOLD) {
        val context = LocalContext.current
        val density = LocalDensity.current
        val pxSize = with(density) { size.roundToPx().coerceAtLeast(1) }
        val fallbackRaw = remember(highResUrl) {
            highResUrl?.let(::rawPlayImageUrl)?.takeIf { it != highResUrl }
        }
        var useFallback by remember(highResUrl) { mutableStateOf(false) }
        val activeUrl = if (useFallback && fallbackRaw != null) fallbackRaw else highResUrl
        val cacheKey = if (!activeUrl.isNullOrBlank()) "$activeUrl|${pxSize}x${pxSize}" else ""
        val inMemoryCache = remember(context, cacheKey) {
            cacheKey.isNotEmpty() && context.imageLoader.memoryCache?.get(MemoryCache.Key(cacheKey)) != null
        }
        var loaded by remember(cacheKey) { mutableStateOf(inMemoryCache) }
        var failed by remember(cacheKey) { mutableStateOf(false) }
        val baseFill = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)

        val request = remember(context, activeUrl, pxSize, cacheKey) {
            ImageRequest.Builder(context)
                .data(activeUrl)
                .size(pxSize, pxSize)
                .precision(Precision.EXACT)
                .scale(Scale.FILL)
                .memoryCacheKey(cacheKey)
                .crossfade(0)
                .build()
        }

        Box(
            modifier = modifier
                .size(size)
                .clip(SQUIRCLE_ICON_SHAPE)
                .then(
                    if (loaded && !activeUrl.isNullOrBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = SQUIRCLE_ICON_SHAPE,
                            isDarkTheme = isDark,
                            strokeWidth = rimStroke
                        )
                    } else {
                        Modifier
                    }
                )
                .pressScale(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(baseFill)
            ) {
                if (!loaded && !failed && !activeUrl.isNullOrBlank()) {
                    IosShimmerBox(modifier = Modifier.matchParentSize())
                }
                if (!activeUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = request,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Low,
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
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(SQUIRCLE_ICON_SHAPE)
                .then(
                    if (!highResUrl.isNullOrBlank()) {
                        Modifier.iosLiquidGlassIconRim(
                            shape = SQUIRCLE_ICON_SHAPE,
                            isDarkTheme = isDark,
                            strokeWidth = rimStroke
                        )
                    } else {
                        Modifier
                    }
                )
                .pressScale(),
            contentAlignment = Alignment.Center
        ) {
            CrossfadeAsyncImage(
                url = highResUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                showShimmer = true,
                targetWidth = size,
                targetHeight = size,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}
