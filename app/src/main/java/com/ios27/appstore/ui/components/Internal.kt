@file:Suppress("unused")

package com.ios27.appstore.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sign

/**
 * File-scoped helpers shared by the public components in this package.
 *
 * Everything here is `internal` so it cannot leak into the API that the other
 * workers compile against. The file is intentionally dependency-light (no
 * theme-colour names are referenced) so this subtree compiles independently
 * of the exact colour names chosen by the theme worker.
 */

/** iOS-like system tints used by the store controls. */
internal object ComponentTokens {
    val Accent = Color(0xFF007AFF)
    val AccentDeep = Color(0xFF084E9E)
    val Green = Color(0xFF248A52)
    val Red = Color(0xFFC84034)
    val Star = Color(0xFFB8862B)
    val SecondaryLabel = Color(0xFF6E7787)
    val Separator = Color(0x33FFFFFF)
    val Scrim = Color(0xB3000000)

    val PlaceholderPalette = listOf(
        Color(0xFF5AC8FA),
        Color(0xFF007AFF),
        Color(0xFF5856D6),
        Color(0xFFFF2D55),
        Color(0xFFFF9500),
        Color(0xFF34C759),
        Color(0xFFAF52DE),
    )

    fun placeholderFor(key: String): Color {
        val index = ((key.hashCode().toLong() and 0x7FFFFFFF) % PlaceholderPalette.size).toInt()
        return PlaceholderPalette[index]
    }
}

/**
 * Applies the documented 0.94f press scale without consuming the pointer, so a
 * parent `clickable` (e.g. a list row) still receives the click. Uses the
 * Initial pointer pass purely for observation.
 */
@Composable
internal fun Modifier.pressScale(target: Float = 0.94f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) target else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
    return this
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        pressed = when (event.type) {
                            PointerEventType.Release,
                            PointerEventType.Exit -> false
                            else -> event.changes.any { it.pressed && !it.isConsumed }
                        }
                    }
                }
            } finally {
                pressed = false
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/** Continuous-corner squircle (~22% smoothing) drawn as a superellipse, n = 4.4. */
internal val squircleShape = GenericShape { size, _ ->
    val a = size.width / 2f
    val b = size.height / 2f
    val cx = a
    val cy = b
    val exponent = 0.455f // 2 / n with n ~ 4.4 (iOS-style continuous corner)
    val steps = 96
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * 2f * PI.toFloat()
        val ct = cos(t)
        val st = sin(t)
        val x = cx + a * sign(ct) * abs(ct).pow(exponent)
        val y = cy + b * sign(st) * abs(st).pow(exponent)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

internal fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024f)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024f * 1024f))
    else -> "%.2f GB".format(bytes / (1024f * 1024f * 1024f))
}

internal fun formatCount(count: Long): String = when {
    count <= 0L -> "—"
    count < 1_000L -> count.toString()
    count < 1_000_000L -> "%.1fK".format(count / 1_000f)
    else -> "%.1fM".format(count / 1_000_000f)
}

internal fun String.safeInitial(): String =
    trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

/* -------------------------------------------------------------------------- */
/* Small self-drawn glyphs — avoids any dependency on material-icons artifacts */
/* -------------------------------------------------------------------------- */

/**
 * Builds a closed quadratic-rounded polygon path matching Skia CornerPathEffect(radius)
 * pullback semantics so filled shapes share exact corner curvature with stroked siblings.
 */
private fun roundedCornerPolygonPath(points: List<Offset>, radius: Float): Path {
    val n = points.size
    return Path().apply {
        if (n < 3) return@apply
        fun segmentEndpoints(i: Int): Pair<Offset, Offset> {
            val prev = points[(i - 1 + n) % n]
            val curr = points[i]
            val next = points[(i + 1) % n]
            val inDx = curr.x - prev.x
            val inDy = curr.y - prev.y
            val inLen = hypot(inDx, inDy).coerceAtLeast(1e-4f)
            val dIn = min(radius, inLen * 0.499f)

            val outDx = next.x - curr.x
            val outDy = next.y - curr.y
            val outLen = hypot(outDx, outDy).coerceAtLeast(1e-4f)
            val dOut = min(radius, outLen * 0.499f)

            val entry = Offset(curr.x - inDx / inLen * dIn, curr.y - inDy / inLen * dIn)
            val exit = Offset(curr.x + outDx / outLen * dOut, curr.y + outDy / outLen * dOut)
            return entry to exit
        }

        val (_, firstExit) = segmentEndpoints(0)
        moveTo(firstExit.x, firstExit.y)
        for (i in 1..n) {
            val idx = i % n
            val vertex = points[idx]
            val (entry, exit) = segmentEndpoints(idx)
            lineTo(entry.x, entry.y)
            quadraticTo(vertex.x, vertex.y, exit.x, exit.y)
        }
        close()
    }
}

/**
 * Builds a single seamless 3D extruded isometric rounded console block by splitting the
 * left/right CornerPathEffect quadratic curves at their exact vertical tangents and
 * extruding vertically downward by [skirtDepth].
 */
private fun extrudedIsometricBasePath(
    cx: Float,
    topY: Float,
    rightX: Float,
    bottomY: Float,
    leftX: Float,
    cornerRadius: Float,
    skirtDepth: Float
): Path {
    val midY = (topY + bottomY) * 0.5f
    val halfW = rightX - cx
    val halfH = midY - topY
    val edgeLen = hypot(halfW, halfH).coerceAtLeast(1e-4f)
    val pullback = min(cornerRadius, edgeLen * 0.499f)
    val dx = pullback * (halfW / edgeLen)
    val dy = pullback * (halfH / edgeLen)

    val rightPeakX = rightX - dx * 0.5f
    val leftPeakX = leftX + dx * 0.5f
    val midBotY = midY + skirtDepth
    val botY = bottomY + skirtDepth

    return Path().apply {
        // Start after top corner, sweep down-right to the vertical tangent peak
        moveTo(cx + dx, topY + dy)
        lineTo(rightX - dx, midY - dy)
        quadraticTo(rightPeakX, midY - dy * 0.5f, rightPeakX, midY)

        // Vertical front-right thickness skirt
        lineTo(rightPeakX, midBotY)

        // Lower-right rounded corner into bottom edge
        quadraticTo(rightPeakX, midBotY + dy * 0.5f, rightX - dx, midBotY + dy)
        lineTo(cx + dx, botY - dy)
        quadraticTo(cx, botY, cx - dx, botY - dy)

        // Lower-left rounded corner up to vertical front-left thickness skirt
        lineTo(leftX + dx, midBotY + dy)
        quadraticTo(leftPeakX, midBotY + dy * 0.5f, leftPeakX, midBotY)

        // Vertical front-left thickness skirt
        lineTo(leftPeakX, midY)

        // Upper-left rounded corner back to top
        quadraticTo(leftPeakX, midY - dy * 0.5f, leftX + dx, midY - dy)
        lineTo(cx - dx, topY + dy)
        quadraticTo(cx, topY, cx + dx, topY + dy)
        close()
    }
}

/**
 * Centers and scales canonical 24×24 glyph coordinates uniformly inside any Canvas bounds.
 */
private inline fun DrawScope.drawCanonical24(block: DrawScope.(s: Float) -> Unit) {
    val s = size.minDimension / 24f
    val dx = (size.width - 24f * s) * 0.5f
    val dy = (size.height - 24f * s) * 0.5f
    translate(dx, dy) {
        block(s)
    }
}

/**
 * Builds one symmetric curved swept-back rocket fin path mirrored via [sideSign] (`+1f` or `-1f`)
 * around the local rocket centerline [cx].
 */
private fun sweptRocketFinPath(cx: Float, s: Float, sideSign: Float): Path = Path().apply {
    fun x(offset: Float) = cx + sideSign * offset * s
    moveTo(x(2.5f), 10.6f * s)
    cubicTo(
        x(5.55f), 11.75f * s,
        x(7.00f), 13.85f * s,
        x(6.75f), 16.32f * s
    )
    cubicTo(
        x(6.60f), 17.04f * s,
        x(5.90f), 17.14f * s,
        x(5.42f), 16.66f * s
    )
    cubicTo(
        x(4.65f), 15.84f * s,
        x(3.80f), 15.20f * s,
        x(2.30f), 15.52f * s
    )
    close()
}

/** Search tab — bold iOS App Store magnifying glass in 24×24 canonical coordinates. */
@Composable
internal fun SearchGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        drawCanonical24 { s ->
            val stroke = 2.35f * s
            drawCircle(
                color = tint,
                radius = 6.3f * s,
                center = Offset(10.5f * s, 10.5f * s),
                style = Stroke(width = stroke)
            )
            drawLine(
                color = tint,
                start = Offset(15.1f * s, 15.1f * s),
                end = Offset(19.8f * s, 19.8f * s),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
internal fun GridGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val gap = size.minDimension * 0.10f
        val cell = (size.minDimension - gap * 3f) / 2f
        val r = cell * 0.22f
        for (row in 0..1) {
            for (col in 0..1) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(gap + col * (cell + gap), gap + row * (cell + gap)),
                    size = Size(cell, cell),
                    cornerRadius = CornerRadius(r, r)
                )
            }
        }
    }
}

/**
 * Today tab — vertical App Store editorial card in 24×24 canonical coordinates
 * with 2.0 stroke frame, two left-aligned header bars, and solid lower feature block.
 */
@Composable
internal fun CalendarGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        drawCanonical24 { s ->
            drawRoundRect(
                color = tint,
                topLeft = Offset(4.75f * s, 2.25f * s),
                size = Size(14.5f * s, 19.5f * s),
                cornerRadius = CornerRadius(3.0f * s, 3.0f * s),
                style = Stroke(width = 2.0f * s)
            )

            val barStroke = 1.75f * s
            drawLine(
                color = tint,
                start = Offset(7.5f * s, 6.3f * s),
                end = Offset(14.5f * s, 6.3f * s),
                strokeWidth = barStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tint,
                start = Offset(7.5f * s, 9.2f * s),
                end = Offset(11.8f * s, 9.2f * s),
                strokeWidth = barStroke,
                cap = StrokeCap.Round
            )

            drawRoundRect(
                color = tint,
                topLeft = Offset(7.3f * s, 11.7f * s),
                size = Size(9.4f * s, 7.2f * s),
                cornerRadius = CornerRadius(1.4f * s, 1.4f * s)
            )
        }
    }
}

@Composable
internal fun StarGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = size.minDimension * 0.44f
        val inner = outer * 0.46f
        val path = Path()
        for (i in 0 until 10) {
            val angle = (-Math.PI / 2 + i * Math.PI / 5).toFloat()
            val radius = if (i % 2 == 0) outer else inner
            val x = cx + cos(angle) * radius
            val y = cy + sin(angle) * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path = path, color = tint)
    }
}

/**
 * Arcade tab — 3D chunky isometric console base with seamless 2.1 vertical front skirt,
 * true BlendMode.Clear oval action button and socket collar cutouts, and upright ball joystick.
 */
@Composable
internal fun ArcadeGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawCanonical24 { s ->
            // Chunky 3D isometric base (top rounded diamond + 2.1 vertical front skirt)
            val basePath = extrudedIsometricBasePath(
                cx = 12.0f * s,
                topY = 10.6f * s,
                rightX = 21.2f * s,
                bottomY = 19.4f * s,
                leftX = 2.8f * s,
                cornerRadius = 2.0f * s,
                skirtDepth = 2.1f * s
            )
            drawPath(path = basePath, color = tint)

            // True transparent oval action button cutout on the left deck
            drawOval(
                color = Color.Black,
                topLeft = Offset((7.4f - 1.25f) * s, (15.0f - 0.85f) * s),
                size = Size(2.5f * s, 1.7f * s),
                blendMode = BlendMode.Clear
            )

            // Subtle base socket collar cutout where the stick meets the deck
            drawOval(
                color = Color.Black,
                topLeft = Offset((12.0f - 1.9f) * s, (14.3f - 1.1f) * s),
                size = Size(3.8f * s, 2.2f * s),
                style = Stroke(width = 0.9f * s),
                blendMode = BlendMode.Clear
            )

            // Vertical joystick shaft sitting cleanly inside the recessed socket collar + solid ball knob
            drawLine(
                color = tint,
                start = Offset(12.0f * s, 13.95f * s),
                end = Offset(12.0f * s, 6.6f * s),
                strokeWidth = 2.1f * s,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = tint,
                radius = 2.75f * s,
                center = Offset(12.0f * s, 5.2f * s)
            )
        }
    }
}

/**
 * Games tab — plump 45°-tilted App Store rocket with smoothly rounded nose, curved swept-back
 * side fins emerging gracefully from the lower waist, curved tail base, BlendMode.Clear circular
 * porthole, and plump teardrop flame.
 */
@Composable
internal fun RocketGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawCanonical24 { s ->
            val cx = 12f * s
            rotate(degrees = 45f, pivot = Offset(cx, cx)) {
                // Smooth plump aerodynamic fuselage pointing up in local space (-> (20.2, 3.8) rotated)
                val fuselage = Path().apply {
                    moveTo(cx, 0.42f * s)
                    cubicTo(
                        13.65f * s, 0.42f * s,
                        15.95f * s, 4.15f * s,
                        15.95f * s, 8.65f * s
                    )
                    cubicTo(
                        15.95f * s, 12.15f * s,
                        15.30f * s, 15.20f * s,
                        14.38f * s, 17.18f * s
                    )
                    // Slightly curved tail base centered at (8.2f, 15.8f) when rotated
                    quadraticTo(cx, 17.64f * s, 9.62f * s, 17.18f * s)
                    cubicTo(
                        8.70f * s, 15.20f * s,
                        8.05f * s, 12.15f * s,
                        8.05f * s, 8.65f * s
                    )
                    cubicTo(
                        8.05f * s, 4.15f * s,
                        10.35f * s, 0.42f * s,
                        cx, 0.42f * s
                    )
                    close()
                }

                val rightFin = sweptRocketFinPath(cx = cx, s = s, sideSign = 1f)
                val leftFin = sweptRocketFinPath(cx = cx, s = s, sideSign = -1f)
                val body = Path.combine(
                    PathOperation.Union,
                    fuselage,
                    Path.combine(PathOperation.Union, rightFin, leftFin)
                )
                drawPath(path = body, color = tint)

                // Plump rounded teardrop exhaust flame separated by a clean ~1.4f gap behind tail
                val flame = Path().apply {
                    moveTo(cx, 18.82f * s)
                    cubicTo(
                        13.52f * s, 18.82f * s,
                        14.22f * s, 19.72f * s,
                        14.04f * s, 20.80f * s
                    )
                    cubicTo(
                        13.82f * s, 22.05f * s,
                        12.72f * s, 23.62f * s,
                        cx, 23.82f * s
                    )
                    cubicTo(
                        11.28f * s, 23.62f * s,
                        10.18f * s, 22.05f * s,
                        9.96f * s, 20.80f * s
                    )
                    cubicTo(
                        9.78f * s, 19.72f * s,
                        10.48f * s, 18.82f * s,
                        cx, 18.82f * s
                    )
                    close()
                }
                drawPath(path = flame, color = tint)
            }

            // Crisp true transparent porthole cutout centered at (14.4f, 9.6f)
            drawCircle(
                color = Color.Black,
                radius = 1.85f * s,
                center = Offset(14.4f * s, 9.6f * s),
                blendMode = BlendMode.Clear
            )
        }
    }
}

/**
 * Apps tab — 3 solid isometric rounded layers in 24×24 canonical coordinates:
 * rounded top diamond plus two bold parallel V-shaped chevrons of equal visual thickness
 * and crisp transparent separation gaps.
 */
@Composable
internal fun StackedDiamondsGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        drawCanonical24 { s ->
            val cornerR = 1.8f * s

            // Layer 1: Solid filled rounded isometric diamond
            val topDiamond = roundedCornerPolygonPath(
                points = listOf(
                    Offset(12.0f * s, 2.6f * s),
                    Offset(21.0f * s, 7.2f * s),
                    Offset(12.0f * s, 11.8f * s),
                    Offset(3.0f * s, 7.2f * s)
                ),
                radius = cornerR
            )
            drawPath(path = topDiamond, color = tint)

            // Layers 2 & 3: Two thick parallel V-shaped chevrons matching CornerPathEffect(1.8 * s)
            val strokeWidth = 2.35f * s
            val chevronStyle = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = PathEffect.cornerPathEffect(cornerR)
            )
            // Round caps extend half-stroke outward; inset endpoints so all 3 layers align flush
            val leftX = 4.75f * s
            val rightX = 19.25f * s
            val endRise = (12.0f * s - leftX) * (4.6f / 9.0f)

            for (bottomCenterY in listOf(15.25f * s, 20.0f * s)) {
                val chevron = Path().apply {
                    moveTo(leftX, bottomCenterY - endRise)
                    lineTo(12.0f * s, bottomCenterY)
                    lineTo(rightX, bottomCenterY - endRise)
                }
                drawPath(path = chevron, color = tint, style = chevronStyle)
            }
        }
    }
}

@Composable
internal fun CloseGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val pad = size.minDimension * 0.30f
        val stroke = 2.dp.toPx()
        drawLine(tint, Offset(pad, pad), Offset(size.width - pad, size.height - pad), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width - pad, pad), Offset(pad, size.height - pad), stroke, StrokeCap.Round)
    }
}

@Composable
internal fun PersonGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val headR = size.minDimension * 0.15f
        drawCircle(tint, radius = headR, center = Offset(size.width / 2f, size.height * 0.36f))
        val bodyW = size.minDimension * 0.52f
        val bodyH = size.minDimension * 0.30f
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset((size.width - bodyW) / 2f, size.height * 0.52f),
            size = Size(bodyW, bodyH * 2f)
        )
    }
}

@Composable
internal fun ArrowDownGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val stroke = 2.dp.toPx()
        drawLine(tint, Offset(cx, size.height * 0.12f), Offset(cx, size.height * 0.72f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(cx - size.width * 0.20f, size.height * 0.52f), Offset(cx, size.height * 0.74f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(cx + size.width * 0.20f, size.height * 0.52f), Offset(cx, size.height * 0.74f), stroke, StrokeCap.Round)
    }
}

@Composable
internal fun RefreshGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        val r = size.minDimension * 0.32f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawArc(tint, 40f, 280f, false, c, Size(r * 2f, r * 2f), style = Stroke(width = stroke))
        val endAngle = Math.toRadians(320.0).toFloat()
        val tip = Offset(c.x + cos(endAngle) * r, c.y + sin(endAngle) * r)
        drawCircle(tint, radius = stroke * 1.4f, center = tip)
    }
}
