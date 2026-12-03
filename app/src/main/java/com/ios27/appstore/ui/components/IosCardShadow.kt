package com.ios27.appstore.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Soft, wide, diffused iOS-style floating card shadow rendered strictly in Light Mode
 * using a cached Skia [BlurMaskFilter] inside [Modifier.drawWithCache] (0% draw cost
 * in Dark Mode and zero per-frame allocations at 120Hz).
 *
 * Always place this modifier **before** `Modifier.clip(...)` and `Modifier.background(...)`.
 */
fun Modifier.iosCardShadow(
    cornerRadius: Dp = 18.dp,
    isDark: Boolean,
    blurRadius: Dp = 22.dp,
    offsetY: Dp = 9.dp,
    spread: Dp = 0.dp,
    alpha: Float = 0.16f,
): Modifier {
    if (isDark) return this
    return this.drawWithCache {
        val blurPx = blurRadius.toPx().coerceAtLeast(0.5f)
        val offsetYPx = offsetY.toPx()
        val spreadPx = spread.toPx()
        val radiusPx = (cornerRadius.toPx() + spreadPx).coerceAtLeast(0f)
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.Black.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
            maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
        }
        onDrawBehind {
            val left = -spreadPx
            val top = -spreadPx + offsetYPx
            val right = size.width + spreadPx
            val bottom = size.height + spreadPx + offsetYPx
            if (right > left && bottom > top) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRoundRect(
                        left,
                        top,
                        right,
                        bottom,
                        radiusPx,
                        radiusPx,
                        paint
                    )
                }
            }
        }
    }
}
