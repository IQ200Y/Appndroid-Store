package com.ios27.appstore.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarPosition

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
    val navBarDisplayModePreference: NavBarDisplayMode = NavBarDisplayMode.AUTO
) {
    val isTablet: Boolean
        get() = formFactor != AppFormFactor.PHONE

    val effectiveNavBarPosition: NavBarPosition
        get() = when (navBarPositionPreference) {
            NavBarPosition.TOP -> NavBarPosition.TOP
            NavBarPosition.BOTTOM -> NavBarPosition.BOTTOM
            NavBarPosition.AUTO -> if (isTablet) NavBarPosition.TOP else NavBarPosition.BOTTOM
        }

    val useTopFloatingNavBar: Boolean
        get() = effectiveNavBarPosition == NavBarPosition.TOP

    val effectiveNavBarDisplayMode: NavBarDisplayMode
        get() = when (navBarDisplayModePreference) {
            NavBarDisplayMode.AUTO ->
                if (isTablet && useTopFloatingNavBar) NavBarDisplayMode.AUTO
                else NavBarDisplayMode.ICONS_AND_LABELS
            else -> navBarDisplayModePreference
        }

    val topFloatingPillHeight: Dp
        get() = when (effectiveNavBarDisplayMode) {
            NavBarDisplayMode.ICONS_AND_LABELS -> 54.dp
            NavBarDisplayMode.ICONS_ONLY -> 50.dp
            NavBarDisplayMode.LABELS_ONLY, NavBarDisplayMode.AUTO -> 46.dp
        }

    val activeTopNavBarClearance: Dp
        get() = if (useTopFloatingNavBar) topFloatingPillHeight + 22.dp else 0.dp

    val activeBottomNavBarClearance: Dp
        get() = if (!useTopFloatingNavBar) 136.dp else 48.dp

    val pushedScreenTopClearance: Dp
        get() = if (isTablet) maxOf(activeTopNavBarClearance, 68.dp) else 60.dp

    val horizontalPadding: Dp
        get() = when (formFactor) {
            AppFormFactor.PHONE -> 20.dp
            AppFormFactor.TABLET_PORTRAIT -> 24.dp
            AppFormFactor.TABLET_LANDSCAPE -> 36.dp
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
        get() = when (formFactor) {
            AppFormFactor.PHONE -> 1
            AppFormFactor.TABLET_PORTRAIT -> 2
            AppFormFactor.TABLET_LANDSCAPE -> if (windowWidthDp >= 1080.dp) 3 else 2
        }

    val appListVisibleColumns: Int
        get() = when (formFactor) {
            AppFormFactor.PHONE -> 1
            AppFormFactor.TABLET_PORTRAIT -> 2
            AppFormFactor.TABLET_LANDSCAPE -> 3
        }

    val heroCardWidth: Dp
        get() = when (formFactor) {
            AppFormFactor.PHONE -> (windowWidthDp - 40.dp).coerceAtLeast(260.dp)
            AppFormFactor.TABLET_PORTRAIT -> ((windowWidthDp - 48.dp) * 0.56f).coerceIn(360.dp, 460.dp)
            AppFormFactor.TABLET_LANDSCAPE ->
                ((windowWidthDp.coerceAtMost(1180.dp) - 72.dp) * 0.44f).coerceIn(420.dp, 510.dp)
        }

    val searchResultColumns: Int
        get() = when (formFactor) {
            AppFormFactor.PHONE -> 1
            AppFormFactor.TABLET_PORTRAIT -> 2
            AppFormFactor.TABLET_LANDSCAPE -> if (windowWidthDp >= 1060.dp) 3 else 2
        }

    val searchBrowseColumns: Int
        get() = when (formFactor) {
            AppFormFactor.PHONE -> 2
            AppFormFactor.TABLET_PORTRAIT -> 3
            AppFormFactor.TABLET_LANDSCAPE -> 4
        }

    val detailInfoColumns: Int
        get() = if (isTablet) 2 else 1

    val detailPrivacyColumns: Int
        get() = if (isTablet) 2 else 1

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
    navBarDisplayMode: NavBarDisplayMode = NavBarDisplayMode.AUTO
): AppWindowLayout {
    val safeWidth = maxWidth.coerceAtLeast(0.dp)
    val safeHeight = maxHeight.coerceAtLeast(0.dp)
    val formFactor = when {
        safeWidth < 600.dp -> AppFormFactor.PHONE
        safeWidth < 900.dp -> AppFormFactor.TABLET_PORTRAIT
        else -> AppFormFactor.TABLET_LANDSCAPE
    }
    return AppWindowLayout(
        windowWidthDp = safeWidth,
        windowHeightDp = safeHeight,
        formFactor = formFactor,
        navBarPositionPreference = navBarPosition,
        navBarDisplayModePreference = navBarDisplayMode
    )
}

val LocalAppWindowLayout = compositionLocalOf {
    computeAppWindowLayout(390.dp, 844.dp)
}

@Composable
fun ProvideAppWindowLayout(
    navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val layout = remember(
            maxWidth,
            maxHeight,
            navBarConfig.barPosition,
            navBarConfig.displayMode
        ) {
            computeAppWindowLayout(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                navBarPosition = navBarConfig.barPosition,
                navBarDisplayMode = navBarConfig.displayMode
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
    val isTablet = LocalAppWindowLayout.current.isTablet
    if (!isTablet || maxWidth == Dp.Unspecified) {
        Box(modifier = modifier.fillMaxWidth(), content = content)
    } else {
        Box(
            modifier = modifier.fillMaxWidth(),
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
