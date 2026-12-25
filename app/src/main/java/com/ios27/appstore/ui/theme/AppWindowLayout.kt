package com.ios27.appstore.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.FoldDualTabDetailMode
import com.ios27.appstore.data.settings.FoldInnerLayoutMode
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.data.settings.SideNavBarEdge

enum class AppFormFactor {
    PHONE,
    TABLET_PORTRAIT,
    TABLET_LANDSCAPE
}

@Immutable
data class AppWindowLayout(
    val windowWidthDp: Dp,
    val windowHeightDp: Dp,
    val formFactor: AppFormFactor,
    val navBarPositionPreference: NavBarPosition = NavBarPosition.AUTO,
    val navBarDisplayModePreference: NavBarDisplayMode = NavBarDisplayMode.AUTO,
    val sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    val sideNavBarVerticalBias: Float = 0.80f,
    val navBarWidthLevel: Int = LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL,
    val foldableState: FoldableWindowState = FoldableWindowState(),
    val foldInnerLayoutMode: FoldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB,
    val foldDualTabDetailMode: FoldDualTabDetailMode = FoldDualTabDetailMode.SAME_HALF,
    val isDualTabPane: Boolean = false,
    val dualTabPaneSide: SideNavBarEdge? = null
) {
    val navBarWidthScale: Float
        get() = LiquidGlassNavBarConfig.widthScaleForLevel(navBarWidthLevel)

    val isFoldableDevice: Boolean
        get() = foldableState.isBookFoldableDevice

    val isFoldUnfolded: Boolean
        get() = foldableState.isUnfoldedInnerDisplay && !isDualTabPane

    val isDualTabActive: Boolean
        get() = isFoldUnfolded &&
            foldInnerLayoutMode == FoldInnerLayoutMode.DUAL_TAB

    val isFoldSingleTabActive: Boolean
        get() = isFoldUnfolded && foldInnerLayoutMode == FoldInnerLayoutMode.SINGLE_TAB

    val hingeGutterWidthDp: Dp
        get() = if (isFoldUnfolded) {
            foldableState.hinge?.takeIf { it.isVertical }?.widthDp?.coerceAtLeast(12.dp) ?: 16.dp
        } else {
            0.dp
        }

    val isTablet: Boolean
        get() = formFactor != AppFormFactor.PHONE

    val effectiveNavBarPosition: NavBarPosition
        get() = when (navBarPositionPreference) {
            NavBarPosition.TOP -> NavBarPosition.TOP
            NavBarPosition.BOTTOM -> NavBarPosition.BOTTOM
            NavBarPosition.SIDE -> NavBarPosition.SIDE
            NavBarPosition.AUTO -> when {
                isFoldableDevice -> NavBarPosition.SIDE
                isTablet -> NavBarPosition.TOP
                else -> NavBarPosition.BOTTOM
            }
        }

    val useSideFloatingNavBar: Boolean
        get() = effectiveNavBarPosition == NavBarPosition.SIDE

    val useTopFloatingNavBar: Boolean
        get() = !useSideFloatingNavBar && effectiveNavBarPosition == NavBarPosition.TOP

    val effectiveNavBarDisplayMode: NavBarDisplayMode
        get() = when (navBarDisplayModePreference) {
            NavBarDisplayMode.AUTO ->
                if (isTablet && useTopFloatingNavBar) NavBarDisplayMode.AUTO
                else NavBarDisplayMode.ICONS_AND_LABELS
            else -> navBarDisplayModePreference
        }

    val topFloatingPillHeight: Dp
        get() {
            val base = when (effectiveNavBarDisplayMode) {
                NavBarDisplayMode.ICONS_AND_LABELS -> 54.dp
                NavBarDisplayMode.ICONS_ONLY -> 50.dp
                NavBarDisplayMode.LABELS_ONLY, NavBarDisplayMode.AUTO -> 46.dp
            }
            val level = navBarWidthLevel.coerceIn(
                LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL,
                LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL
            )
            if (level == LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL) return base
            return (base * navBarWidthScale).coerceIn(38.dp, 64.dp)
        }

    val activeTopNavBarClearance: Dp
        get() = if (useTopFloatingNavBar) topFloatingPillHeight + 22.dp else 0.dp

    val activeBottomNavBarClearance: Dp
        get() = when {
            useSideFloatingNavBar -> 0.dp
            !useTopFloatingNavBar -> {
                val extraSteps = (navBarWidthLevel.coerceIn(
                    LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL,
                    LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL
                ) - LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL).coerceAtLeast(0)
                136.dp + (extraSteps * 4).dp
            }
            else -> 48.dp
        }

    val pushedScreenTopClearance: Dp
        get() = if (isTablet) maxOf(activeTopNavBarClearance, 68.dp) else 60.dp

    val horizontalPadding: Dp
        get() = when {
            isFoldSingleTabActive -> 20.dp
            formFactor == AppFormFactor.PHONE -> 20.dp
            formFactor == AppFormFactor.TABLET_PORTRAIT -> 24.dp
            else -> 36.dp
        }

    val maxContentWidth: Dp
        get() = when (formFactor) {
            AppFormFactor.PHONE -> Dp.Unspecified
            AppFormFactor.TABLET_PORTRAIT -> 920.dp
            AppFormFactor.TABLET_LANDSCAPE -> 1180.dp
        }

    val detailMaxContentWidth: Dp
        get() = when (formFactor) {
            AppFormFactor.PHONE -> Dp.Unspecified
            AppFormFactor.TABLET_PORTRAIT -> 840.dp
            AppFormFactor.TABLET_LANDSCAPE -> 980.dp
        }

    val todayColumns: Int
        get() = when {
            isFoldSingleTabActive -> 2
            formFactor == AppFormFactor.PHONE -> 1
            formFactor == AppFormFactor.TABLET_PORTRAIT -> 2
            else -> if (windowWidthDp >= 1080.dp) 3 else 2
        }

    val appListVisibleColumns: Int
        get() = when {
            isFoldSingleTabActive -> 2
            formFactor == AppFormFactor.PHONE -> 1
            formFactor == AppFormFactor.TABLET_PORTRAIT -> 2
            else -> 3
        }

    val heroCardWidth: Dp
        get() = when (formFactor) {
            AppFormFactor.PHONE -> (windowWidthDp - 40.dp).coerceAtLeast(260.dp)
            AppFormFactor.TABLET_PORTRAIT -> ((windowWidthDp - 48.dp) * 0.56f).coerceIn(360.dp, 460.dp)
            AppFormFactor.TABLET_LANDSCAPE ->
                ((windowWidthDp.coerceAtMost(1180.dp) - 72.dp) * 0.44f).coerceIn(420.dp, 510.dp)
        }

    val searchResultColumns: Int
        get() = when {
            isFoldSingleTabActive -> 2
            formFactor == AppFormFactor.PHONE -> 1
            formFactor == AppFormFactor.TABLET_PORTRAIT -> 2
            else -> if (windowWidthDp >= 1060.dp) 3 else 2
        }

    val searchBrowseColumns: Int
        get() = when {
            isFoldSingleTabActive -> if (windowWidthDp >= 780.dp) 4 else 2
            formFactor == AppFormFactor.PHONE -> 2
            formFactor == AppFormFactor.TABLET_PORTRAIT -> 3
            else -> 4
        }

    val detailInfoColumns: Int
        get() = if (isTablet || isFoldSingleTabActive) 2 else 1

    val detailPrivacyColumns: Int
        get() = if (isTablet || isFoldSingleTabActive) 2 else 1

    fun createDualTabPaneLayout(
        paneWidthDp: Dp,
        paneHeightDp: Dp,
        paneSide: SideNavBarEdge
    ): AppWindowLayout = AppWindowLayout(
        windowWidthDp = paneWidthDp.coerceAtLeast(0.dp),
        windowHeightDp = paneHeightDp.coerceAtLeast(0.dp),
        formFactor = AppFormFactor.PHONE,
        navBarPositionPreference = navBarPositionPreference,
        navBarDisplayModePreference = navBarDisplayModePreference,
        sideNavBarEdge = sideNavBarEdge,
        sideNavBarVerticalBias = sideNavBarVerticalBias,
        navBarWidthLevel = navBarWidthLevel,
        foldableState = FoldableWindowState(
            isBookFoldableDevice = true,
            isUnfoldedInnerDisplay = false,
            hinge = null
        ),
        foldInnerLayoutMode = foldInnerLayoutMode,
        foldDualTabDetailMode = foldDualTabDetailMode,
        isDualTabPane = true,
        dualTabPaneSide = paneSide
    )

    val modalSheetMaxWidth: Dp
        get() = if (isTablet) 580.dp else Dp.Unspecified

    val topBarClearance: Dp
        get() = activeTopNavBarClearance

    val bottomContentPadding: Dp
        get() = activeBottomNavBarClearance
}

fun computeAppWindowLayout(
    maxWidth: Dp,
    maxHeight: Dp,
    navBarPosition: NavBarPosition = NavBarPosition.AUTO,
    navBarDisplayMode: NavBarDisplayMode = NavBarDisplayMode.AUTO,
    sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    sideNavBarVerticalBias: Float = 0.80f,
    navBarWidthLevel: Int = LiquidGlassNavBarConfig.DEFAULT_BAR_WIDTH_LEVEL,
    foldableState: FoldableWindowState = FoldableWindowState(),
    foldInnerLayoutMode: FoldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB,
    foldDualTabDetailMode: FoldDualTabDetailMode = FoldDualTabDetailMode.SAME_HALF
): AppWindowLayout {
    val safeWidth = maxWidth.coerceAtLeast(0.dp)
    val safeHeight = maxHeight.coerceAtLeast(0.dp)
    val isFoldUnfoldedSingle = foldableState.isUnfoldedInnerDisplay &&
        foldInnerLayoutMode == FoldInnerLayoutMode.SINGLE_TAB
    val formFactor = when {
        isFoldUnfoldedSingle && safeWidth >= 580.dp && safeWidth < 900.dp -> AppFormFactor.TABLET_PORTRAIT
        safeWidth < 600.dp -> AppFormFactor.PHONE
        safeWidth < 900.dp -> AppFormFactor.TABLET_PORTRAIT
        else -> AppFormFactor.TABLET_LANDSCAPE
    }
    return AppWindowLayout(
        windowWidthDp = safeWidth,
        windowHeightDp = safeHeight,
        formFactor = formFactor,
        navBarPositionPreference = navBarPosition,
        navBarDisplayModePreference = navBarDisplayMode,
        sideNavBarEdge = sideNavBarEdge,
        sideNavBarVerticalBias = sideNavBarVerticalBias.coerceIn(0f, 1f),
        navBarWidthLevel = navBarWidthLevel.coerceIn(
            LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL,
            LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL
        ),
        foldableState = foldableState,
        foldInnerLayoutMode = foldInnerLayoutMode,
        foldDualTabDetailMode = foldDualTabDetailMode
    )
}

val LocalAppWindowLayout = compositionLocalOf {
    computeAppWindowLayout(390.dp, 844.dp)
}

@Composable
fun ProvideAppWindowLayout(
    navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    sideNavBarVerticalBias: Float = 0.80f,
    foldableState: FoldableWindowState = FoldableWindowState(),
    foldableStateResolver: ((Dp, Dp) -> FoldableWindowState)? = null,
    onFoldableStateChanged: ((FoldableWindowState, Dp, Dp) -> Unit)? = null,
    foldInnerLayoutMode: FoldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB,
    foldDualTabDetailMode: FoldDualTabDetailMode = FoldDualTabDetailMode.SAME_HALF,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val resolvedFoldableState = remember(
            maxWidth,
            maxHeight,
            foldableState,
            foldableStateResolver
        ) {
            foldableStateResolver?.invoke(maxWidth, maxHeight) ?: foldableState
        }
        androidx.compose.runtime.LaunchedEffect(resolvedFoldableState, maxWidth, maxHeight) {
            onFoldableStateChanged?.invoke(resolvedFoldableState, maxWidth, maxHeight)
        }
        val layout = remember(
            maxWidth,
            maxHeight,
            navBarConfig.barPosition,
            navBarConfig.displayMode,
            navBarConfig.clampedBarWidthLevel,
            sideNavBarEdge,
            sideNavBarVerticalBias,
            resolvedFoldableState,
            foldInnerLayoutMode,
            foldDualTabDetailMode
        ) {
            computeAppWindowLayout(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                navBarPosition = navBarConfig.barPosition,
                navBarDisplayMode = navBarConfig.displayMode,
                sideNavBarEdge = sideNavBarEdge,
                sideNavBarVerticalBias = sideNavBarVerticalBias,
                navBarWidthLevel = navBarConfig.clampedBarWidthLevel,
                foldableState = resolvedFoldableState,
                foldInnerLayoutMode = foldInnerLayoutMode,
                foldDualTabDetailMode = foldDualTabDetailMode
            )
        }
        CompositionLocalProvider(LocalAppWindowLayout provides layout) {
            content()
        }
    }
}

/**
 * Constrains inner content width cleanly on tablets while keeping the outer container
 * full-width so parent [androidx.compose.foundation.lazy.LazyColumn] margin touch scrolling
 * works seamlessly across large screens.
 */
@Composable
fun TabletCenteredContainer(
    modifier: Modifier = Modifier,
    maxWidth: Dp = LocalAppWindowLayout.current.maxContentWidth,
    content: @Composable BoxScope.() -> Unit
) {
    val layout = LocalAppWindowLayout.current
    val isTablet = layout.isTablet
    if (!isTablet || maxWidth == Dp.Unspecified) {
        val dualPaneSideClearance = if (layout.isDualTabPane &&
            layout.useSideFloatingNavBar &&
            layout.dualTabPaneSide == layout.sideNavBarEdge
        ) {
            val scaledRailWidth = 54.dp * layout.navBarWidthScale
            Modifier.absolutePadding(
                left = if (layout.sideNavBarEdge == SideNavBarEdge.LEFT) scaledRailWidth else 0.dp,
                right = if (layout.sideNavBarEdge == SideNavBarEdge.RIGHT) scaledRailWidth else 0.dp
            )
        } else {
            Modifier
        }
        Box(modifier = modifier.fillMaxWidth().then(dualPaneSideClearance), content = content)
    } else {
        val sideClearanceMod = if (layout.useSideFloatingNavBar) {
            val naturalSideMargin = ((layout.windowWidthDp - maxWidth) / 2f).coerceAtLeast(0.dp)
            val scaledRailWidth = 60.dp * layout.navBarWidthScale
            val extraRailClearance = (scaledRailWidth - naturalSideMargin).coerceAtLeast(0.dp)
            Modifier.absolutePadding(
                left = if (layout.sideNavBarEdge == SideNavBarEdge.LEFT) extraRailClearance else 0.dp,
                right = if (layout.sideNavBarEdge == SideNavBarEdge.RIGHT) extraRailClearance else 0.dp
            )
        } else {
            Modifier
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .then(sideClearanceMod),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = maxWidth),
                content = content
            )
        }
    }
}

fun computeTabletShelfColumnWidth(
    availableWidth: Dp,
    horizontalPadding: Dp,
    spacing: Dp,
    visibleColumns: Int,
    totalColumns: Int
): Dp {
    val cols = visibleColumns.coerceAtLeast(1)
    val inner = (availableWidth - horizontalPadding * 2).coerceAtLeast(260.dp)
    val peek = if (totalColumns > cols) 28.dp else 0.dp
    val gaps = spacing * (cols - 1).coerceAtLeast(0)
    return ((inner - gaps - peek) / cols).coerceAtLeast(240.dp)
}
