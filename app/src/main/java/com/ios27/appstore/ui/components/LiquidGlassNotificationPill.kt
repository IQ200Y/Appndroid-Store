package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.updates.StoreSelfUpdateUiState
import com.ios27.appstore.ui.shaders.LocalHazeState
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LiquidGlassNotificationType {
    Info,
    Success,
    Warning,
    Error
}

@Immutable
data class LiquidGlassNotification(
    val id: Long,
    val message: String,
    val type: LiquidGlassNotificationType,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = 2600L
)

/**
 * Global in-app notification controller replacing default Material 3 Snackbars
 * and in-app Android Toasts with a single floating iOS 26/27 Liquid Glass top pill.
 */
object LiquidGlassNotificationManager {
    private val nextId = AtomicLong(1L)
    private val _current = MutableStateFlow<LiquidGlassNotification?>(null)
    val current: StateFlow<LiquidGlassNotification?> = _current.asStateFlow()

    fun show(
        message: String,
        type: LiquidGlassNotificationType? = null,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        durationMs: Long? = null
    ) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return
        val resolvedType = type ?: detectNotificationType(trimmed)
        val resolvedDuration = durationMs ?: if (!actionLabel.isNullOrBlank() || trimmed.length > 52) {
            4000L
        } else {
            2600L
        }
        _current.value = LiquidGlassNotification(
            id = nextId.getAndIncrement(),
            message = trimmed,
            type = resolvedType,
            actionLabel = actionLabel?.takeIf { it.isNotBlank() },
            onAction = onAction,
            durationMs = resolvedDuration
        )
    }

    fun dismiss(id: Long? = null) {
        val active = _current.value ?: return
        if (id == null || active.id == id) {
            _current.value = null
        }
    }
}

/**
 * Smart semantic classifier for standard string-only notifications across
 * English and Arabic so every existing call site automatically gets the right icon.
 */
internal fun detectNotificationType(message: String): LiquidGlassNotificationType {
    val lower = message.lowercase(Locale.ROOT)

    val errorKeywords = listOf(
        "not available", "unavailable", "failed", "error", "couldn't", "could not",
        "unable", "invalid", "denied", "rejected", "blocked", "no browser", "not found",
        "cannot", "can't", "missing", "corrupt",
        "غير متاح", "غير متوفر", "فشل", "خطأ", "تعذر", "غير صالح", "مرفوض",
        "غير موجود", "لا يمكن", "مفقود", "تالف"
    )
    if (errorKeywords.any { lower.contains(it) }) {
        return LiquidGlassNotificationType.Error
    }

    val warningKeywords = listOf(
        "warning", "rate limit", "incompatible", "signature", "conflict", "offline",
        "permission", "at least one", "sign in", "first", "slow", "retry", "unknown sources",
        "shizuku", "drm", "paid",
        "تحذير", "حد الطلبات", "غير متوافق", "توقيع", "تعارض", "غير متصل",
        "إذن", "صلاحية", "واحد على الأقل", "سجّل الدخول", "تسجيل الدخول", "أولاً", "مدفوع"
    )
    if (warningKeywords.any { lower.contains(it) }) {
        return LiquidGlassNotificationType.Warning
    }

    val successKeywords = listOf(
        "up to date", "installed", "cleared", "exported", "restored", "imported",
        "copied", "saved", "added", "updated", "synced", "reset", "completed",
        "success", "done", "free deal", "removed",
        "تم", "محدّث", "أحدث إصدار", "نجاح", "بنجاح", "حُفظ", "أُضيف", "مُثبّت",
        "مسح", "تصدير", "استعادة", "نسخ", "مزامنة"
    )
    if (successKeywords.any { lower.contains(it) }) {
        return LiquidGlassNotificationType.Success
    }

    return LiquidGlassNotificationType.Info
}

private data class NotificationVisualSpec(
    val accent: Color,
    val icon: ImageVector
)

private fun visualSpecFor(type: LiquidGlassNotificationType): NotificationVisualSpec = when (type) {
    LiquidGlassNotificationType.Error -> NotificationVisualSpec(
        accent = Color(0xFFFF453A),
        icon = Icons.Rounded.ErrorOutline
    )
    LiquidGlassNotificationType.Success -> NotificationVisualSpec(
        accent = Color(0xFF30D158),
        icon = Icons.Rounded.Check
    )
    LiquidGlassNotificationType.Warning -> NotificationVisualSpec(
        accent = Color(0xFFFF9F0A),
        icon = Icons.Rounded.WarningAmber
    )
    LiquidGlassNotificationType.Info -> NotificationVisualSpec(
        accent = Color(0xFF0A84FF),
        icon = Icons.Rounded.Info
    )
}

private sealed interface NotificationPillSlot {
    val stableKey: String

    data class Transient(val notification: LiquidGlassNotification) : NotificationPillSlot {
        override val stableKey: String = "transient_${notification.id}"
    }

    data class StoreUpdate(val state: StoreSelfUpdateUiState) : NotificationPillSlot {
        override val stableKey: String =
            "store_update_${state.availableRelease?.tagName.orEmpty()}_${state.isActiveTransfer}"
    }
}

/**
 * In-window floating iOS 26/27 Liquid Glass Top Notification Pill host.
 * Supports both auto-dismissing transient notifications and a persistent
 * Store Update pill (which survives transient toasts and shows live download progress).
 * Mounts zero nodes and zero shaders when idle.
 */
@Composable
fun LiquidGlassNotificationHost(
    backdrop: LayerBackdrop? = null,
    backdropLive: Boolean = true,
    topClearanceDp: Dp = 0.dp,
    storeUpdateState: StoreSelfUpdateUiState = StoreSelfUpdateUiState(),
    showPersistentStoreUpdatePill: Boolean = false,
    onOpenStoreUpdateCard: () -> Unit = {},
    onDismissStoreUpdatePill: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeNotification by LiquidGlassNotificationManager.current.collectAsState()
    val targetSlot: NotificationPillSlot? = when {
        activeNotification != null -> NotificationPillSlot.Transient(activeNotification!!)
        showPersistentStoreUpdatePill && storeUpdateState.availableRelease != null ->
            NotificationPillSlot.StoreUpdate(storeUpdateState)
        else -> null
    }

    var renderedSlot by remember { mutableStateOf<NotificationPillSlot?>(null) }
    var isDragging by remember { mutableStateOf(false) }

    val progress = remember { Animatable(0f) }
    val dragOffsetPx = remember { Animatable(0f) }
    val replacePulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    // Keep live progress values fresh without re-triggering entry pulse animations.
    if (targetSlot is NotificationPillSlot.StoreUpdate &&
        renderedSlot is NotificationPillSlot.StoreUpdate &&
        renderedSlot?.stableKey == targetSlot.stableKey
    ) {
        renderedSlot = targetSlot
    }

    // Drive critically-damped zero-overshoot entry/exit and instant superseding pulse.
    LaunchedEffect(targetSlot?.stableKey) {
        val next = targetSlot
        if (next != null) {
            val wasAlreadyVisible = renderedSlot != null && progress.value > 0.25f
            renderedSlot = next
            dragOffsetPx.snapTo(0f)
            if (wasAlreadyVisible) {
                replacePulse.snapTo(0.965f)
                replacePulse.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 560f,
                        visibilityThreshold = 0.001f
                    )
                )
            } else {
                replacePulse.snapTo(1f)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 500f,
                        visibilityThreshold = 0.0005f
                    )
                )
            }
        } else if (renderedSlot != null) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 620f,
                    visibilityThreshold = 0.001f
                )
            )
            renderedSlot = null
            dragOffsetPx.snapTo(0f)
        }
    }

    // Auto-dismiss timer ONLY for transient notifications (Store Update pill is persistent).
    LaunchedEffect(activeNotification?.id, isDragging) {
        val current = activeNotification ?: return@LaunchedEffect
        if (isDragging) return@LaunchedEffect
        delay(current.durationMs)
        LiquidGlassNotificationManager.dismiss(current.id)
    }

    val currentSlot = renderedSlot ?: return

    val isDark = LocalAppColors.current.isDark
    val glassConfig = LocalLiquidGlassConfig.current
    val popupsStyle = glassConfig.popupsAndMenusStyle
    val synced = resolveRoleSurfaceTuning(
        glassConfig = glassConfig,
        sectionStyle = popupsStyle,
        role = GlassSurfaceRole.POPUP_MENU,
        isDark = isDark
    )
    val hazeState = LocalHazeState.current
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val maxPillWidth = minOf(340.dp, screenWidthDp * 0.88f)

    val topOffsetPxTarget = with(density) { topClearanceDp.toPx() }
    val animatedTopOffsetPx by animateFloatAsState(
        targetValue = topOffsetPxTarget,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 480f,
            visibilityThreshold = 0.5f
        ),
        label = "notificationTopClearance"
    )

    val hiddenTravelPx = with(density) { 56.dp.toPx() }
    val dismissDragThresholdPx = with(density) { 24.dp.toPx() }
    val maxDownRubberBandPx = with(density) { 14.dp.toPx() }

    val blurPx = with(density) { 28.dp.toPx() }
    val refHeightPx = with(density) { 5.dp.toPx() }
    val refAmountPx = with(density) { 10.dp.toPx() }

    val glassSurfaceTint = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.58f)
    } else {
        Color(0xFFF9F9FB).copy(alpha = 0.72f)
    }
    val frostedHazeTint = if (isDark) {
        Color(0xFF1C1C1E).copy(alpha = 0.68f)
    } else {
        Color(0xFFF9F9FB).copy(alpha = 0.78f)
    }
    val solidSurfaceColor = if (isDark) Color(0xFF1F1F23) else Color.White
    val solidBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    val topSpecularWash = remember(isDark) {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (isDark) 0.10f else 0.22f),
            0.42f to Color.White.copy(alpha = if (isDark) 0.015f else 0.04f),
            1.0f to Color.Transparent
        )
    }
    val rimBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = 0.30f),
                0.50f to Color.White.copy(alpha = 0.08f),
                1.0f to Color.White.copy(alpha = 0.18f)
            )
        } else {
            Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = 0.78f),
                0.50f to Color.White.copy(alpha = 0.24f),
                1.0f to Color.White.copy(alpha = 0.52f)
            )
        }
    }
    val shadowColor = Color.Black.copy(alpha = if (isDark) 0.44f else 0.16f)
    val primaryTextColor = if (isDark) Color.White else Color(0xFF111114)

    val surfaceModifier = when {
        popupsStyle == GlassSurfaceStyle.SOLID -> {
            Modifier
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(CircleShape)
                .background(solidSurfaceColor, CircleShape)
                .border(0.75.dp, solidBorderColor, CircleShape)
        }
        backdrop != null && backdropLive -> {
            val pillModifier = Modifier
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        val minDim = minOf(size.width, size.height)
                        if (minDim.isFinite() && minDim > 2f) {
                            if (synced == null || synced.vibrancy) {
                                vibrancy()
                            }
                            val effBlurPx = if (synced != null) {
                                synced.blurRadiusDp.dp.toPx()
                            } else {
                                blurPx
                            }
                            if (effBlurPx.isFinite() && effBlurPx > 0.5f) {
                                blur(effBlurPx)
                            }
                            if (popupsStyle == GlassSurfaceStyle.LIQUID_GLASS) {
                                if (synced != null) {
                                    val (lensH, lensA) = synced.clampLensForSize(
                                        minDimensionPx = minDim,
                                        density = density.density
                                    )
                                    if (lensH >= 0.75f && lensA >= 0.75f) {
                                        lens(
                                            refractionHeight = lensH,
                                            refractionAmount = lensA,
                                            depthEffect = synced.depthEffect,
                                            chromaticAberration = synced.chromaticAberration
                                        )
                                    }
                                } else {
                                    val safeRefH = refHeightPx.coerceAtMost(minDim * 0.38f)
                                    val safeRefA = refAmountPx.coerceAtMost(minDim * 0.45f)
                                    if (safeRefH.isFinite() && safeRefA.isFinite() &&
                                        safeRefH > 0.5f && safeRefA > 0.5f
                                    ) {
                                        lens(
                                            refractionHeight = safeRefH,
                                            refractionAmount = safeRefA,
                                            depthEffect = true,
                                            chromaticAberration = false
                                        )
                                    }
                                }
                            }
                        }
                    },
                    highlight = { null },
                    shadow = {
                        if (synced == null || synced.dropShadow) {
                            Shadow(
                                radius = 22.dp,
                                offset = DpOffset(0.dp, 10.dp),
                                color = synced?.shadowColor ?: shadowColor
                            )
                        } else {
                            null
                        }
                    },
                    onDrawSurface = {
                        drawRect(synced?.surfaceColor ?: glassSurfaceTint)
                        if (synced == null || synced.topSheen) {
                            drawRect(topSpecularWash)
                        }
                    }
                )
            if (synced == null || synced.edgeHighlight) {
                pillModifier.border(0.75.dp, rimBrush, CircleShape)
            } else {
                pillModifier
            }
        }
        hazeState != null -> {
            val hazeStyle = remember(frostedHazeTint, popupsStyle) {
                HazeBlurStyle {
                    blurRadius(if (popupsStyle == GlassSurfaceStyle.LIQUID_GLASS) 26.dp else 20.dp)
                    noiseFactor(0f)
                    colorEffects(listOf(HazeColorEffect.tint(frostedHazeTint)))
                }
            }
            Modifier
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(CircleShape)
                .hazeBlur(
                    input = HazeInput.Sources(hazeState),
                    style = hazeStyle,
                    performanceMode = LocalLiquidGlassConfig.current.effectiveHazePerformanceMode
                )
                .background(topSpecularWash, CircleShape)
                .border(0.75.dp, rimBrush, CircleShape)
        }
        else -> {
            val fallbackTint = if (isDark) {
                Color(0xFF1C1C1E).copy(alpha = 0.88f)
            } else {
                Color(0xFFF9F9FB).copy(alpha = 0.92f)
            }
            Modifier
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                )
                .clip(CircleShape)
                .background(fallbackTint, CircleShape)
                .background(topSpecularWash, CircleShape)
                .border(0.75.dp, rimBrush, CircleShape)
        }
    }

    val iosBlue = Color(0xFF0A84FF)
    val canSwipeDismiss = when (currentSlot) {
        is NotificationPillSlot.Transient -> true
        is NotificationPillSlot.StoreUpdate -> !currentSlot.state.isActiveTransfer
    }
    val activeTransferProgress = (currentSlot as? NotificationPillSlot.StoreUpdate)
        ?.state
        ?.takeIf { it.isActiveTransfer }
        ?.downloadProgress
        ?.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 10.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    val scale = (0.90f + 0.10f * p) * replacePulse.value
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    translationY = animatedTopOffsetPx - hiddenTravelPx * (1f - p) + dragOffsetPx.value
                    scaleX = scale
                    scaleY = scale
                    alpha = p
                }
                .widthIn(min = 140.dp, max = maxPillWidth)
                .heightIn(min = 44.dp)
                .then(surfaceModifier)
                .pointerInput(currentSlot.stableKey, canSwipeDismiss) {
                    detectVerticalDragGestures(
                        onDragStart = { isDragging = true },
                        onDragCancel = {
                            isDragging = false
                            scope.launch {
                                dragOffsetPx.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = 560f
                                    )
                                )
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            if (canSwipeDismiss && dragOffsetPx.value <= -dismissDragThresholdPx) {
                                when (currentSlot) {
                                    is NotificationPillSlot.Transient ->
                                        LiquidGlassNotificationManager.dismiss(currentSlot.notification.id)
                                    is NotificationPillSlot.StoreUpdate ->
                                        onDismissStoreUpdatePill()
                                }
                            } else {
                                scope.launch {
                                    dragOffsetPx.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = 560f
                                        )
                                    )
                                }
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            val current = dragOffsetPx.value
                            val next = when {
                                !canSwipeDismiss -> (current + dragAmount * 0.18f)
                                    .coerceIn(-maxDownRubberBandPx, maxDownRubberBandPx)
                                dragAmount > 0f && current >= 0f ->
                                    (current + dragAmount * 0.22f).coerceAtMost(maxDownRubberBandPx)
                                else ->
                                    (current + dragAmount).coerceAtMost(maxDownRubberBandPx)
                            }
                            scope.launch { dragOffsetPx.snapTo(next) }
                        }
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (currentSlot is NotificationPillSlot.StoreUpdate) {
                            onOpenStoreUpdateCard()
                        }
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = currentSlot,
                    contentKey = { it.stableKey },
                    transitionSpec = {
                        fadeIn(animationSpec = tween(durationMillis = 150)) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 110))
                    },
                    label = "liquidGlassNotificationContent"
                ) { slot ->
                    when (slot) {
                        is NotificationPillSlot.Transient -> {
                            val item = slot.notification
                            val spec = visualSpecFor(item.type)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Start
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(spec.accent.copy(alpha = if (isDark) 0.22f else 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = spec.icon,
                                        contentDescription = null,
                                        tint = spec.accent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }

                                Spacer(Modifier.width(10.dp))

                                Text(
                                    text = item.message,
                                    color = primaryTextColor,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )

                                val actionLabel = item.actionLabel
                                val onAction = item.onAction
                                if (actionLabel != null && onAction != null) {
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(spec.accent.copy(alpha = if (isDark) 0.24f else 0.16f))
                                            .clickable(
                                                role = Role.Button,
                                                onClick = {
                                                    onAction()
                                                    LiquidGlassNotificationManager.dismiss(item.id)
                                                }
                                            )
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = actionLabel,
                                            color = spec.accent,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        is NotificationPillSlot.StoreUpdate -> {
                            val state = slot.state
                            val release = state.availableRelease
                            val labelText = when {
                                state.isVerifying -> stringResource(R.string.store_update_verifying)
                                state.isInstalling -> stringResource(R.string.store_update_installing)
                                state.isDownloading -> {
                                    val pct = (state.downloadProgress * 100f).toInt().coerceIn(0, 100)
                                    stringResource(R.string.store_update_pill_progress_fmt, pct)
                                }
                                release != null -> stringResource(R.string.store_update_pill_title_fmt, release.tagName)
                                else -> ""
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Start
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(iosBlue.copy(alpha = if (isDark) 0.22f else 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = null,
                                        tint = iosBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }

                                Spacer(Modifier.width(10.dp))

                                Text(
                                    text = labelText,
                                    color = primaryTextColor,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )

                                if (!state.isActiveTransfer) {
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(iosBlue)
                                            .clickable(
                                                role = Role.Button,
                                                onClick = onOpenStoreUpdateCard
                                            )
                                            .padding(horizontal = 11.dp, vertical = 5.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (state.readyApkPath != null) {
                                                stringResource(R.string.store_update_install_now)
                                            } else {
                                                stringResource(R.string.store_update_pill_action)
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Slim bottom-edge live progress track when minimizing an active store download.
            if (activeTransferProgress != null) {
                val animatedProgress by animateFloatAsState(
                    targetValue = activeTransferProgress,
                    animationSpec = tween(durationMillis = 120),
                    label = "storeUpdatePillProgress"
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = iosBlue,
                    trackColor = iosBlue.copy(alpha = if (isDark) 0.22f else 0.16f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}
