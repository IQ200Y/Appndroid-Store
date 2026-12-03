package com.ios27.appstore.ui.components

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Single synchronized shimmer phase (`0f..1f`) shared across all mounted skeletons and image placeholders. */
val LocalShimmerPhase = compositionLocalOf<State<Float>?> { null }

/** Backward-compatible alias for [LocalShimmerPhase]. */
val LocalIosShimmerPhase = LocalShimmerPhase

/**
 * Ref-counted process-wide shimmer clock running strictly on Compose's
 * [withInfiniteAnimationFrameNanos] while at least one visible shimmer is mounted
 * (`activeCount > 0`), stopping automatically on the next frame with 0% overhead
 * when all shimmers unmount or the tab becomes inactive.
 */
private object SyncedShimmerClock {
    private const val DURATION_MS = 1500L
    private const val DURATION_NS = DURATION_MS * 1_000_000L

    private val _phase = mutableFloatStateOf(0f)
    val phase: State<Float> get() = _phase

    private var activeCount = 0
    private var tickerJob: Job? = null
    private var startNanos = -1L
    private val clockScope by lazy { CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main) }

    @Synchronized
    fun acquire() {
        activeCount++
        if (activeCount == 1 && (tickerJob == null || tickerJob?.isActive != true)) {
            startNanos = -1L
            tickerJob = clockScope.launch {
                var keepRunning = true
                while (isActive && keepRunning) {
                    withInfiniteAnimationFrameNanos { frameNanos ->
                        val stop = synchronized(this@SyncedShimmerClock) {
                            if (activeCount <= 0) {
                                tickerJob = null
                                startNanos = -1L
                                keepRunning = false
                                true
                            } else {
                                false
                            }
                        }
                        if (stop) return@withInfiniteAnimationFrameNanos
                        if (startNanos < 0L) {
                            startNanos = frameNanos
                        }
                        val elapsedNs = (frameNanos - startNanos).coerceAtLeast(0L)
                        _phase.floatValue = ((elapsedNs % DURATION_NS).toFloat() / DURATION_NS.toFloat())
                            .coerceIn(0f, 1f)
                    }
                }
            }
        }
    }

    @Synchronized
    fun release() {
        if (activeCount > 0) {
            activeCount--
        }
        // Keep tickerJob alive through the current composition/frame so adjacent
        // skeleton/card swaps never reset the phase; next frame stops if activeCount == 0.
    }
}

@Composable
private fun rememberSyncedShimmerPhase(): State<Float> {
    DisposableEffect(Unit) {
        SyncedShimmerClock.acquire()
        onDispose { SyncedShimmerClock.release() }
    }
    return SyncedShimmerClock.phase
}

/**
 * Provides the shared synchronized shimmer phase via [LocalShimmerPhase] / [LocalIosShimmerPhase]
 * while mounted and [LocalTabActive] is true, without per-frame recomposition.
 */
@Composable
fun IosShimmerGroup(
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val isTabActive = LocalTabActive.current
    val phaseState: State<Float>? = if (enabled && isTabActive) {
        rememberSyncedShimmerPhase()
    } else {
        null
    }
    CompositionLocalProvider(LocalShimmerPhase provides phaseState, content = content)
}

/**
 * Edge-to-edge iOS-style shimmer modifier whose wide symmetrical gradient band (`0.9 * w`)
 * sweeps smoothly from completely off-screen left to completely off-screen right
 * (`-1.2 * w` .. `2.2 * w`) strictly inside `drawWithCache` (`onDrawBehind`) on a single
 * synchronized ref-counted clock — zero per-frame recomposition, zero mid-card resets,
 * zero loop jump, and zero background-tab ticks.
 */
@Composable
fun Modifier.iosShimmer(
    isDark: Boolean = LocalAppColors.current.isDark,
    shape: Shape? = null
): Modifier {
    val isTabActive = LocalTabActive.current
    val providedPhase = LocalShimmerPhase.current
    val phaseState: State<Float>? = when {
        !isTabActive -> null
        providedPhase != null -> providedPhase
        else -> rememberSyncedShimmerPhase()
    }
    val base = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
    val highlight = if (isDark) Color(0xFF28282B) else Color(0xFFF2F2F7)
    val mid = lerp(base, highlight, 0.35f)
    val clipped = if (shape != null) this.clip(shape) else this
    return clipped.drawWithCache {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val shimmerWidth = w * 0.9f
        val startMinX = -w * 1.2f
        val startMaxX = w * 2.2f
        // Bound vertical tilt by aspect ratio so right <= 0 at p=0 and left >= w at p=1 for any box shape.
        val tiltY = minOf(h * 0.25f, (w * w * 0.25f) / h)
        val colorStops = arrayOf(
            0.00f to base,
            0.25f to mid,
            0.50f to highlight,
            0.75f to mid,
            1.00f to base
        )
        onDrawBehind {
            if (phaseState == null) {
                drawRect(base)
            } else {
                val p = phaseState.value
                val leftX = startMinX + (startMaxX - startMinX) * p
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = colorStops,
                        start = Offset(leftX, 0f),
                        end = Offset(leftX + shimmerWidth, tiltY)
                    )
                )
            }
        }
    }
}

/** Sleek iOS-style animated shimmer skeleton (`#1C1C1E` <-> `#28282B` dark / `#E5E5EA` <-> `#F2F2F7` light). */
@Composable
fun IosShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape
) {
    Box(
        modifier = modifier
            .clip(shape)
            .iosShimmer(isDark = LocalAppColors.current.isDark)
    )
}
