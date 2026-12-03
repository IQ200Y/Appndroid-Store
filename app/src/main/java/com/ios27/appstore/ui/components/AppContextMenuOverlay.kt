package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class AppContextUndoKind {
    HIDDEN,
    MUTED
}

data class AppContextMenuTarget(
    val app: AppInfo,
    val boundsInRoot: Rect
)

data class AppContextUndoToast(
    val app: AppInfo,
    val kind: AppContextUndoKind,
    val nonce: Long
)

@Stable
class AppContextMenuController {
    var activeTarget by mutableStateOf<AppContextMenuTarget?>(null)
        private set
    var undoToast by mutableStateOf<AppContextUndoToast?>(null)
        private set
    private var nextNonce = 1L
    private var actionButtonInteractionDepth = 0
    private var openActionButtonMenus = 0
    private var suppressUntilUptimeMs = 0L

    fun onActionButtonPressStart() {
        actionButtonInteractionDepth++
        activeTarget = null
    }

    fun onActionButtonPressEnd() {
        if (actionButtonInteractionDepth > 0) {
            actionButtonInteractionDepth--
        }
    }

    fun onActionButtonLongPressTriggered() {
        suppressUntilUptimeMs = maxOf(suppressUntilUptimeMs, SystemClock.uptimeMillis() + 300L)
        activeTarget = null
    }

    fun onActionButtonMenuVisibilityChanged(open: Boolean) {
        if (open) {
            openActionButtonMenus++
            activeTarget = null
        } else {
            if (openActionButtonMenus > 0) {
                openActionButtonMenus--
            }
            suppressUntilUptimeMs = maxOf(suppressUntilUptimeMs, SystemClock.uptimeMillis() + 250L)
        }
    }

    fun isSuppressedByActionButton(): Boolean =
        actionButtonInteractionDepth > 0 ||
            openActionButtonMenus > 0 ||
            SystemClock.uptimeMillis() < suppressUntilUptimeMs

    fun showMenu(app: AppInfo, boundsInRoot: Rect) {
        if (isSuppressedByActionButton()) return
        activeTarget = AppContextMenuTarget(app = app, boundsInRoot = boundsInRoot)
    }

    fun dismissMenu() {
        activeTarget = null
    }

    fun showUndoToast(app: AppInfo, kind: AppContextUndoKind) {
        undoToast = AppContextUndoToast(app = app, kind = kind, nonce = nextNonce++)
    }

    fun dismissToast(nonce: Long) {
        if (undoToast?.nonce == nonce) {
            undoToast = null
        }
    }

    fun clearToast() {
        undoToast = null
    }
}

val LocalAppContextMenuController = staticCompositionLocalOf<AppContextMenuController?> { null }

/**
 * Attaches normal tap + native long-press context menu trigger while preserving
 * parent lazy list scrolling and visual hierarchy untouched.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.appContextClickable(
    app: AppInfo,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val controller = LocalAppContextMenuController.current
    val haptic = LocalHapticFeedback.current
    val currentApp by rememberUpdatedState(app)
    val currentOnClick by rememberUpdatedState(onClick)
    var rootBounds by remember { mutableStateOf(Rect.Zero) }

    this
        .onGloballyPositioned { coords ->
            rootBounds = coords.boundsInRoot()
        }
        .combinedClickable(
            enabled = enabled,
            onClick = { currentOnClick() },
            onLongClick = {
                if (controller?.isSuppressedByActionButton() == true) {
                    return@combinedClickable
                }
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                controller?.showMenu(currentApp, rootBounds)
            }
        )
}

@Composable
fun AppContextMenuHost(
    controller: AppContextMenuController,
    modifier: Modifier = Modifier
) {
    val target = controller.activeTarget
    val toast = controller.undoToast
    val context = LocalContext.current
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val layout = LocalAppWindowLayout.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val popupStyle = LocalLiquidGlassConfig.current.popupsAndMenusStyle

    BackHandler(enabled = target != null) {
        controller.dismissMenu()
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (target != null) {
            val animScale = remember(target.app.packageName) { Animatable(0.90f) }
            val animAlpha = remember(target.app.packageName) { Animatable(0f) }
            LaunchedEffect(target.app.packageName) {
                animScale.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 520f))
            }
            LaunchedEffect(target.app.packageName) {
                animAlpha.animateTo(1f, tween(150))
            }

            var rootSize by remember { mutableStateOf(IntSize.Zero) }
            var menuSize by remember(target.app.packageName, target.boundsInRoot) { mutableStateOf(IntSize.Zero) }
            val isLayoutReady = rootSize.width > 0 && rootSize.height > 0 && menuSize.width > 0 && menuSize.height > 0

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { rootSize = it }
                    .background(Color.Black.copy(alpha = (if (isDark) 0.38f else 0.22f) * animAlpha.value))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        controller.dismissMenu()
                    },
                contentAlignment = AbsoluteAlignment.TopLeft
            ) {
                val rootWidthPx = rootSize.width.toFloat()
                val rootHeightPx = rootSize.height.toFloat()
                val rootWidthDp = with(density) { rootWidthPx.toDp() }
                val maxAllowedWidthDp = if (rootWidthPx > 0f) (rootWidthDp - 32.dp).coerceAtLeast(200.dp) else 286.dp
                val minMenuWidthDp = minOf(236.dp, maxAllowedWidthDp)
                val maxMenuWidthDp = minOf(286.dp, maxAllowedWidthDp)

                val fallbackMenuWidthPx = with(density) { minMenuWidthDp.toPx() }
                val fallbackMenuHeightPx = with(density) { 156.dp.toPx() }
                val menuWidthPx = if (menuSize.width > 0) menuSize.width.toFloat() else fallbackMenuWidthPx
                val menuHeightPx = if (menuSize.height > 0) menuSize.height.toFloat() else fallbackMenuHeightPx

                val edgeMarginPx = with(density) { 16.dp.toPx() }
                val gapPx = with(density) { 8.dp.toPx() }
                val topSafeMarginPx = with(density) {
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() +
                        (if (layout.useTopFloatingNavBar) 56.dp.toPx() else 10.dp.toPx())
                }
                val bottomSafeMarginPx = with(density) {
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() +
                        (if (layout.useTopFloatingNavBar) 24.dp.toPx() else 84.dp.toPx())
                }

                val anchorBounds = target.boundsInRoot
                val preferredLeftPx = if (anchorBounds == Rect.Zero) {
                    (rootWidthPx - menuWidthPx) * 0.5f
                } else if (isRtl) {
                    anchorBounds.right - menuWidthPx
                } else {
                    anchorBounds.left
                }
                val maxLeftPx = (rootWidthPx - menuWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                val clampedLeftPx = preferredLeftPx.coerceIn(edgeMarginPx, maxLeftPx)

                val belowTopPx = if (anchorBounds == Rect.Zero) {
                    (rootHeightPx - menuHeightPx) * 0.5f
                } else {
                    anchorBounds.bottom + gapPx
                }
                val aboveTopPx = anchorBounds.top - menuHeightPx - gapPx
                val opensAbove = anchorBounds != Rect.Zero &&
                    (belowTopPx + menuHeightPx > rootHeightPx - bottomSafeMarginPx) &&
                    (aboveTopPx >= topSafeMarginPx)
                val preferredTopPx = when {
                    anchorBounds == Rect.Zero -> (rootHeightPx - menuHeightPx) * 0.5f
                    opensAbove -> aboveTopPx
                    else -> belowTopPx
                }
                val maxTopPx = (rootHeightPx - menuHeightPx - bottomSafeMarginPx).coerceAtLeast(topSafeMarginPx)
                val clampedTopPx = preferredTopPx.coerceIn(topSafeMarginPx, maxTopPx)

                val anchorCenterX = if (anchorBounds == Rect.Zero) {
                    rootWidthPx * 0.5f
                } else {
                    (anchorBounds.left + anchorBounds.right) * 0.5f
                }
                val pivotFractionX = ((anchorCenterX - clampedLeftPx) / menuWidthPx.coerceAtLeast(1f)).coerceIn(0.15f, 0.85f)
                val pivotFractionY = if (opensAbove) 1f else 0f

                val menuShape = RoundedCornerShape(22.dp)
                val surfaceBg = when (popupStyle) {
                    GlassSurfaceStyle.SOLID -> if (isDark) Color(0xFF2C2C2E) else Color.White
                    GlassSurfaceStyle.FROSTED ->
                        if (isDark) Color(0xFF262629).copy(alpha = 0.94f)
                        else Color(0xFFFBFBFD).copy(alpha = 0.95f)
                    GlassSurfaceStyle.LIQUID_GLASS ->
                        if (isDark) Color(0xFF242428).copy(alpha = 0.90f)
                        else Color.White.copy(alpha = 0.92f)
                }
                val borderColor = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
                val hairlineColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
                val cleanTitle = remember(target.app.packageName, target.app.name) {
                    cleanDisplayName(target.app.name).ifBlank { target.app.packageName }
                }

                Column(
                    modifier = Modifier
                        .absoluteOffset { IntOffset(clampedLeftPx.roundToInt(), clampedTopPx.roundToInt()) }
                        .widthIn(min = minMenuWidthDp, max = maxMenuWidthDp)
                        .onSizeChanged { menuSize = it }
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(pivotFractionX, pivotFractionY)
                            scaleX = animScale.value
                            scaleY = animScale.value
                            alpha = if (isLayoutReady) animAlpha.value else 0f
                        }
                        .shadow(
                            elevation = 20.dp,
                            shape = menuShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.52f else 0.20f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.52f else 0.20f)
                        )
                        .clip(menuShape)
                        .background(surfaceBg)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isDark) 0.07f else 0.35f),
                                    Color.Transparent
                                )
                            )
                        )
                        .border(0.75.dp, borderColor, menuShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SquircleAppIcon(
                            url = target.app.iconUrl,
                            name = cleanTitle,
                            size = 28.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = cleanTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = androidx.compose.ui.text.TextStyle(textDirection = TextDirection.ContentOrLtr),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(hairlineColor)
                    )

                    AppContextMenuActionRow(
                        label = stringResource(R.string.action_dont_recommend),
                        icon = Icons.Rounded.ThumbDownOffAlt,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val selectedApp = target.app
                            controller.dismissMenu()
                            AppVisibilityManager.muteApp(context, selectedApp)
                            controller.showUndoToast(selectedApp, AppContextUndoKind.MUTED)
                        }
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(hairlineColor)
                    )

                    AppContextMenuActionRow(
                        label = stringResource(R.string.action_hide_app),
                        icon = Icons.Rounded.VisibilityOff,
                        tint = Color(0xFFFF3B30),
                        onClick = {
                            val selectedApp = target.app
                            controller.dismissMenu()
                            AppVisibilityManager.hideApp(context, selectedApp)
                            controller.showUndoToast(selectedApp, AppContextUndoKind.HIDDEN)
                        }
                    )
                }
            }
        }

        if (toast != null) {
            LaunchedEffect(toast.nonce) {
                delay(4000L)
                controller.dismissToast(toast.nonce)
            }
        }

        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = if (layout.useTopFloatingNavBar) 24.dp else 88.dp)
        ) {
            val activeToast = toast ?: return@AnimatedVisibility
            val pillBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFF1C1C1E)
            val message = when (activeToast.kind) {
                AppContextUndoKind.HIDDEN -> stringResource(R.string.toast_app_hidden)
                AppContextUndoKind.MUTED -> stringResource(R.string.toast_app_muted)
            }
            Row(
                modifier = Modifier
                    .widthIn(min = 240.dp, max = 420.dp)
                    .shadow(10.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(pillBg)
                    .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF0A84FF).copy(alpha = 0.18f))
                        .clickable(role = Role.Button) {
                            when (activeToast.kind) {
                                AppContextUndoKind.HIDDEN ->
                                    AppVisibilityManager.restoreHidden(context, activeToast.app.packageName)
                                AppContextUndoKind.MUTED ->
                                    AppVisibilityManager.restoreMuted(context, activeToast.app.packageName)
                            }
                            controller.clearToast()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.action_undo),
                        color = Color(0xFF409CFF),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun AppContextMenuActionRow(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}
