package com.ios27.appstore.ui.theme

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.FoldDualTabDetailMode
import java.util.Locale

private const val DISPLAY_CATEGORY_ALL_INCLUDING_DISABLED =
    "android.hardware.display.category.ALL_INCLUDING_DISABLED"

@Immutable
data class HingeGeometryDp(
    val leftDp: Dp,
    val rightDp: Dp,
    val widthDp: Dp,
    val isVertical: Boolean,
    val isSeparating: Boolean
)

@Immutable
data class FoldableWindowState(
    val isBookFoldableDevice: Boolean = false,
    val isUnfoldedInnerDisplay: Boolean = false,
    val hinge: HingeGeometryDp? = null
)

enum class FoldPaneSide {
    LEFT,
    RIGHT
}

sealed interface FoldPaneOverlayRoute {
    data class Detail(val packageName: String) : FoldPaneOverlayRoute
    data class Shelf(val feedKey: String) : FoldPaneOverlayRoute
    data class Developer(val developer: String) : FoldPaneOverlayRoute
}

private val CLAMSHELL_FLIP_TOKENS = listOf("flip", "razr", "pocket", "clamshell")

private val BOOK_FOLD_TOKENS = listOf(
    "fold", "felix", "comet", "oneplus open", "cph2551",
    "q4q", "q5q", "q6q", "q7q",
    "magic v", "mix fold", "x fold", "find n",
    "mate x", "phantom v"
)

internal fun isClamshellFlipFingerprint(fingerprint: String): Boolean {
    val norm = fingerprint.lowercase(Locale.US)
    return CLAMSHELL_FLIP_TOKENS.any { norm.contains(it) }
}

internal fun matchesBookFoldFingerprint(fingerprint: String): Boolean {
    val norm = fingerprint.lowercase(Locale.US)
    return BOOK_FOLD_TOKENS.any { norm.contains(it) }
}

/**
 * Pure, JVM-testable book-style foldable classifier.
 *
 * Strictly rejects clamshell Flip phones (`Z Flip`, `Razr`, `Pocket`, etc.) and regular
 * non-hinge tablets/phones (hard hardware gate: requires a real hinge sensor or live
 * `FoldingFeature`, or a previously hardware-confirmed persisted flag), while universally
 * identifying book-style foldables (`Pixel Fold`, `Z Fold`, `OnePlus Open`, `Magic V`,
 * `Mix Fold`, `X Fold`, `Find N`, `Mate X`, `Phantom V`, and Android Studio Fold AVDs)
 * on both cover and unfolded inner displays (including flat 180° where `displayFeatures` is empty).
 */
fun evaluateFoldableWindowState(
    persistedFoldableDetected: Boolean,
    hasHingeSensor: Boolean,
    deviceFingerprint: String,
    windowWidthDp: Dp,
    windowHeightDp: Dp,
    hasLargeSecondaryDisplay: Boolean = false,
    liveHinge: HingeGeometryDp? = null
): FoldableWindowState {
    if (isClamshellFlipFingerprint(deviceFingerprint)) {
        return FoldableWindowState(
            isBookFoldableDevice = false,
            isUnfoldedInnerDisplay = false,
            hinge = null
        )
    }

    val minWindowDim = minOf(windowWidthDp, windowHeightDp)

    // Rule A: Already hardware-confirmed on this device (survives folded cover screen launches).
    val ruleA = persistedFoldableDetected
    // Rule B: Live WindowInfoTracker FoldingFeature on a non-flip device.
    val ruleB = liveHinge != null && (liveHinge.isVertical || minWindowDim >= 540.dp)
    // Rule C: Flat 180° unfolded book foldable where displayFeatures may be empty (e.g. Pixel Fold AVD).
    // Tablets have hasHingeSensor == false; Flip phones have minWindowDim ~360-412dp < 540dp.
    val ruleC = hasHingeSensor && minWindowDim >= 540.dp
    // Rule D: Cold launch while closed on cover screen of a book foldable.
    val ruleD = hasHingeSensor && (hasLargeSecondaryDisplay || matchesBookFoldFingerprint(deviceFingerprint))

    val isBookFoldable = ruleA || ruleB || ruleC || ruleD

    // Do NOT require liveHinge != null: flat 180° unfolded screens have liveHinge == null.
    val isUnfolded = isBookFoldable &&
        (windowWidthDp >= 580.dp || (liveHinge != null && liveHinge.isVertical && windowWidthDp >= 520.dp))

    return FoldableWindowState(
        isBookFoldableDevice = isBookFoldable,
        isUnfoldedInnerDisplay = isUnfolded,
        hinge = if (isUnfolded) liveHinge else null
    )
}

fun hasHingeFeatureFlag(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
        }.getOrDefault(false)

fun hasHingeSensorHardware(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        runCatching {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            sm?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null
        }.getOrDefault(false)

fun hasHingeAngleSensor(context: Context): Boolean =
    hasHingeFeatureFlag(context) || hasHingeSensorHardware(context)

fun buildDeviceFingerprint(): String =
    "${Build.MODEL} ${Build.DEVICE} ${Build.PRODUCT}".lowercase(Locale.US)

fun hasLargeBuiltInSecondaryDisplay(context: Context): Boolean = runCatching {
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return false
    val allDisplays = runCatching {
        dm.getDisplays(DISPLAY_CATEGORY_ALL_INCLUDING_DISABLED)
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: dm.displays ?: return false
    if (allDisplays.size < 2) return false
    allDisplays.any { display ->
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        val density = when {
            metrics.density > 0f -> metrics.density
            metrics.densityDpi > 0 -> metrics.densityDpi / 160f
            else -> context.resources.displayMetrics.density.coerceAtLeast(1f)
        }
        val physW = runCatching { display.mode.physicalWidth }.getOrDefault(0)
        val physH = runCatching { display.mode.physicalHeight }.getOrDefault(0)
        val wPx = if (physW > 0) physW else metrics.widthPixels
        val hPx = if (physH > 0) physH else metrics.heightPixels
        if (wPx <= 0 || hPx <= 0) return@any false
        val wDp = wPx / density
        val hDp = hPx / density
        minOf(wDp, hDp) >= 540f
    }
}.getOrDefault(false)

/**
 * Pure dual-tab state snapshot + routing helpers (100% JVM-testable).
 */
@Immutable
data class FoldDualTabSnapshot(
    val leftTab: Int = AppTab.TODAY.id,
    val rightTab: Int = AppTab.APPS.id,
    val activePane: FoldPaneSide = FoldPaneSide.LEFT,
    val leftStack: List<FoldPaneOverlayRoute> = emptyList(),
    val rightStack: List<FoldPaneOverlayRoute> = emptyList()
) {
    val activeTab: Int
        get() = if (activePane == FoldPaneSide.LEFT) leftTab else rightTab

    val activeStack: List<FoldPaneOverlayRoute>
        get() = if (activePane == FoldPaneSide.LEFT) leftStack else rightStack
}

fun defaultCompanionTabFor(primaryTab: Int): Int =
    if (primaryTab != AppTab.APPS.id) AppTab.APPS.id else AppTab.GAMES.id

/**
 * Pure tab-selection transition when tapping tab [targetTab] on the navigation bar in Dual-Tab mode:
 * - Never shows the same tab in both halves simultaneously.
 * - If [targetTab] is already open in the opposite pane, focuses that pane.
 * - If [targetTab] is already open in the active pane, pops its overlay stack to root.
 * - Otherwise replaces the active pane's tab and clears its overlay stack.
 */
fun selectDualTabFromNavBar(
    current: FoldDualTabSnapshot,
    targetTab: Int
): FoldDualTabSnapshot {
    val safeTarget = targetTab.coerceIn(0, 4)
    return when (current.activePane) {
        FoldPaneSide.LEFT -> when {
            safeTarget == current.rightTab -> current.copy(activePane = FoldPaneSide.RIGHT)
            safeTarget == current.leftTab -> current.copy(leftStack = emptyList())
            else -> current.copy(leftTab = safeTarget, leftStack = emptyList())
        }
        FoldPaneSide.RIGHT -> when {
            safeTarget == current.leftTab -> current.copy(activePane = FoldPaneSide.LEFT)
            safeTarget == current.rightTab -> current.copy(rightStack = emptyList())
            else -> current.copy(rightTab = safeTarget, rightStack = emptyList())
        }
    }
}

sealed interface FoldOverlayRouteResolution {
    data class InPane(val nextSnapshot: FoldDualTabSnapshot) : FoldOverlayRouteResolution
    data class FullScreen(val route: FoldPaneOverlayRoute) : FoldOverlayRouteResolution
}

/**
 * Pure routing rule for opening a Detail / Shelf / Developer screen from [sourcePane]
 * under the user's [FoldDualTabDetailMode] preference.
 */
fun routeDualTabOverlayOpen(
    current: FoldDualTabSnapshot,
    sourcePane: FoldPaneSide,
    fromInsideOverlay: Boolean,
    route: FoldPaneOverlayRoute,
    detailMode: FoldDualTabDetailMode
): FoldOverlayRouteResolution {
    if (detailMode == FoldDualTabDetailMode.FULL_SCREEN) {
        return FoldOverlayRouteResolution.FullScreen(route)
    }
    val targetPane = when {
        detailMode == FoldDualTabDetailMode.SAME_HALF -> sourcePane
        fromInsideOverlay -> sourcePane
        sourcePane == FoldPaneSide.LEFT -> FoldPaneSide.RIGHT
        else -> FoldPaneSide.LEFT
    }
    val replaceStack = detailMode == FoldDualTabDetailMode.OPPOSITE_HALF && !fromInsideOverlay
    val nextSnapshot = when (targetPane) {
        FoldPaneSide.LEFT -> current.copy(
            activePane = FoldPaneSide.LEFT,
            leftStack = if (replaceStack) listOf(route) else current.leftStack + route
        )
        FoldPaneSide.RIGHT -> current.copy(
            activePane = FoldPaneSide.RIGHT,
            rightStack = if (replaceStack) listOf(route) else current.rightStack + route
        )
    }
    return FoldOverlayRouteResolution.InPane(nextSnapshot)
}

fun popDualTabBack(current: FoldDualTabSnapshot): FoldDualTabSnapshot? {
    return when (current.activePane) {
        FoldPaneSide.LEFT -> when {
            current.leftStack.isNotEmpty() -> current.copy(leftStack = current.leftStack.dropLast(1))
            current.rightStack.isNotEmpty() -> current.copy(
                activePane = FoldPaneSide.RIGHT,
                rightStack = current.rightStack.dropLast(1)
            )
            else -> null
        }
        FoldPaneSide.RIGHT -> when {
            current.rightStack.isNotEmpty() -> current.copy(rightStack = current.rightStack.dropLast(1))
            current.leftStack.isNotEmpty() -> current.copy(
                activePane = FoldPaneSide.LEFT,
                leftStack = current.leftStack.dropLast(1)
            )
            else -> null
        }
    }
}
