package com.ios27.appstore.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Authentic Instagram multicolor gradient rounded-square camera icon.
 */
@Composable
fun InstagramBrandIcon(
    modifier: Modifier = Modifier.size(28.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val inset = w * 0.06f
        val rectSize = Size(w - inset * 2f, h - inset * 2f)
        val corner = CornerRadius(w * 0.24f, h * 0.24f)

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFFCAF45),
                    Color(0xFFF77737),
                    Color(0xFFE1306C),
                    Color(0xFFC13584),
                    Color(0xFF833AB4)
                ),
                start = Offset(inset, h - inset),
                end = Offset(w - inset, inset)
            ),
            topLeft = Offset(inset, inset),
            size = rectSize,
            cornerRadius = corner
        )
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFDC80).copy(alpha = 0.85f),
                    Color.Transparent
                ),
                center = Offset(w * 0.30f, h * 0.90f),
                radius = w * 0.72f
            ),
            topLeft = Offset(inset, inset),
            size = rectSize,
            cornerRadius = corner
        )

        val strokeWidth = w * 0.068f
        val camInset = w * 0.22f
        val camSize = Size(w - camInset * 2f, h - camInset * 2f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(camInset, camInset),
            size = camSize,
            cornerRadius = CornerRadius(w * 0.14f, h * 0.14f),
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = Color.White,
            radius = w * 0.135f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = Stroke(width = strokeWidth)
        )
        drawCircle(
            color = Color.White,
            radius = w * 0.036f,
            center = Offset(w * 0.655f, h * 0.345f)
        )
    }
}

/**
 * Authentic Telegram sky-blue circle badge with crisp white folded paper plane.
 */
@Composable
fun TelegramBrandIcon(
    modifier: Modifier = Modifier.size(28.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val radius = minOf(w, h) * 0.46f

        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF37AEE2), Color(0xFF1E96C8))
            ),
            radius = radius,
            center = Offset(w * 0.50f, h * 0.50f)
        )

        val plane = Path().apply {
            moveTo(w * 0.21f, h * 0.49f)
            lineTo(w * 0.74f, h * 0.28f)
            lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.47f, h * 0.59f)
            lineTo(w * 0.42f, h * 0.68f)
            lineTo(w * 0.39f, h * 0.55f)
            close()
        }
        drawPath(path = plane, color = Color.White)

        val innerCrease = Path().apply {
            moveTo(w * 0.39f, h * 0.55f)
            lineTo(w * 0.65f, h * 0.37f)
            lineTo(w * 0.47f, h * 0.59f)
            close()
        }
        drawPath(path = innerCrease, color = Color(0xFFD6EAF8))

        val lowerFold = Path().apply {
            moveTo(w * 0.42f, h * 0.68f)
            lineTo(w * 0.52f, h * 0.62f)
            lineTo(w * 0.47f, h * 0.59f)
            close()
        }
        drawPath(path = lowerFold, color = Color(0xFFAED4EE))
    }
}
