package com.ios27.appstore

import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarDisplayMode
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.ui.theme.computeAppWindowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarWidthScalingTest {

    @Test
    fun widthScaleForLevelIsExactAtDefaultMonotonicAndClamped() {
        assertEquals(1.0f, LiquidGlassNavBarConfig.widthScaleForLevel(4), 0.0001f)
        assertEquals(0.82f, LiquidGlassNavBarConfig.widthScaleForLevel(1), 0.0001f)
        assertEquals(1.18f, LiquidGlassNavBarConfig.widthScaleForLevel(7), 0.0001f)

        // Clamping outside 1..7
        assertEquals(
            LiquidGlassNavBarConfig.widthScaleForLevel(1),
            LiquidGlassNavBarConfig.widthScaleForLevel(-5),
            0.0001f
        )
        assertEquals(
            LiquidGlassNavBarConfig.widthScaleForLevel(7),
            LiquidGlassNavBarConfig.widthScaleForLevel(99),
            0.0001f
        )

        // Strictly monotonic 1 < 2 < 3 < 4 < 5 < 6 < 7
        for (level in 1 until 7) {
            assertTrue(
                "Expected scale($level) < scale(${level + 1})",
                LiquidGlassNavBarConfig.widthScaleForLevel(level) <
                    LiquidGlassNavBarConfig.widthScaleForLevel(level + 1)
            )
        }
    }

    @Test
    fun appWindowLayoutMatchesExactBaselineAtDefaultAndScalesAtExtremes() {
        // Level 4 (default) Top bar on Tablet (AUTO display mode -> 46.dp)
        val tabletDefault = computeAppWindowLayout(
            maxWidth = 1024.dp,
            maxHeight = 768.dp,
            navBarPosition = NavBarPosition.TOP,
            navBarDisplayMode = NavBarDisplayMode.AUTO,
            navBarWidthLevel = 4
        )
        assertEquals(46.dp, tabletDefault.topFloatingPillHeight)
        assertEquals(68.dp, tabletDefault.activeTopNavBarClearance)

        // Level 4 (default) Bottom bar on Phone -> exact 136.dp clearance
        val phoneDefault = computeAppWindowLayout(
            maxWidth = 390.dp,
            maxHeight = 844.dp,
            navBarPosition = NavBarPosition.BOTTOM,
            navBarDisplayMode = NavBarDisplayMode.ICONS_AND_LABELS,
            navBarWidthLevel = 4
        )
        assertEquals(54.dp, phoneDefault.topFloatingPillHeight)
        assertEquals(136.dp, phoneDefault.activeBottomNavBarClearance)

        // Level 1 shrinks Top pill height; keeps Bottom clearance >= 136.dp
        val phoneSmall = computeAppWindowLayout(
            maxWidth = 390.dp,
            maxHeight = 844.dp,
            navBarPosition = NavBarPosition.TOP,
            navBarDisplayMode = NavBarDisplayMode.ICONS_AND_LABELS,
            navBarWidthLevel = 1
        )
        assertTrue(phoneSmall.topFloatingPillHeight < 54.dp)
        assertTrue(phoneSmall.topFloatingPillHeight >= 38.dp)

        // Level 7 increases Top pill height and Bottom clearance cleanly
        val phoneLargeTop = computeAppWindowLayout(
            maxWidth = 390.dp,
            maxHeight = 844.dp,
            navBarPosition = NavBarPosition.TOP,
            navBarDisplayMode = NavBarDisplayMode.ICONS_AND_LABELS,
            navBarWidthLevel = 7
        )
        assertTrue(phoneLargeTop.topFloatingPillHeight > 54.dp)
        assertTrue(phoneLargeTop.topFloatingPillHeight <= 64.dp)

        val phoneLargeBottom = computeAppWindowLayout(
            maxWidth = 390.dp,
            maxHeight = 844.dp,
            navBarPosition = NavBarPosition.BOTTOM,
            navBarDisplayMode = NavBarDisplayMode.ICONS_AND_LABELS,
            navBarWidthLevel = 7
        )
        assertEquals(148.dp, phoneLargeBottom.activeBottomNavBarClearance)
    }
}
