package com.ios27.appstore

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.FoldDualTabDetailMode
import com.ios27.appstore.data.settings.FoldInnerLayoutMode
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SideNavBarEdge
import com.ios27.appstore.ui.theme.AppFormFactor
import com.ios27.appstore.ui.theme.AppWindowLayout
import com.ios27.appstore.ui.theme.FoldDualTabSnapshot
import com.ios27.appstore.ui.theme.FoldOverlayRouteResolution
import com.ios27.appstore.ui.theme.FoldPaneOverlayRoute
import com.ios27.appstore.ui.theme.FoldPaneSide
import com.ios27.appstore.ui.theme.FoldableWindowState
import com.ios27.appstore.ui.theme.HingeGeometryDp
import com.ios27.appstore.ui.theme.evaluateFoldableWindowState
import com.ios27.appstore.ui.theme.popDualTabBack
import com.ios27.appstore.ui.theme.routeDualTabOverlayOpen
import com.ios27.appstore.ui.theme.selectDualTabFromNavBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldableSupportTest {

    @Test
    fun evaluateFoldable_acceptsBookFoldables_unfoldedAndCover() {
        val zFoldHinge = HingeGeometryDp(
            leftDp = 378.dp,
            rightDp = 382.dp,
            widthDp = 4.dp,
            isVertical = true,
            isSeparating = false
        )
        val unfoldedZFold = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "samsung sm-f956b q6q",
            windowWidthDp = 760.dp,
            windowHeightDp = 840.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = zFoldHinge
        )
        assertTrue(unfoldedZFold.isBookFoldableDevice)
        assertTrue(unfoldedZFold.isUnfoldedInnerDisplay)

        val foldedZFoldCover = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "samsung sm-f956b q6q",
            windowWidthDp = 380.dp,
            windowHeightDp = 840.dp,
            hasLargeSecondaryDisplay = true,
            liveHinge = null
        )
        assertTrue(foldedZFoldCover.isBookFoldableDevice)
        assertFalse(foldedZFoldCover.isUnfoldedInnerDisplay)

        val emulatorVerticalHinge = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = false,
            deviceFingerprint = "google sdk_gphone64_x86_64",
            windowWidthDp = 674.dp,
            windowHeightDp = 841.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = HingeGeometryDp(
                leftDp = 336.dp,
                rightDp = 338.dp,
                widthDp = 2.dp,
                isVertical = true,
                isSeparating = false
            )
        )
        assertTrue(emulatorVerticalHinge.isBookFoldableDevice)
        assertTrue(emulatorVerticalHinge.isUnfoldedInnerDisplay)

        // Pixel Fold AVD flat 180° (displayFeatures empty -> liveHinge == null)
        val pixelFoldFlat180 = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "sdk_gphone64_x86_64",
            windowWidthDp = 841.dp,
            windowHeightDp = 701.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = null
        )
        assertTrue(pixelFoldFlat180.isBookFoldableDevice)
        assertTrue(pixelFoldFlat180.isUnfoldedInnerDisplay)
        val pixelFoldFlatLayout = AppWindowLayout(
            windowWidthDp = 841.dp,
            windowHeightDp = 701.dp,
            formFactor = AppFormFactor.TABLET_PORTRAIT,
            navBarPositionPreference = NavBarPosition.AUTO,
            foldableState = pixelFoldFlat180,
            foldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB
        )
        assertTrue(pixelFoldFlatLayout.isDualTabActive)

        // Pixel Fold closed cover screen (412x799 with wide inactive inner display)
        val pixelFoldCover = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "google pixel fold felix",
            windowWidthDp = 412.dp,
            windowHeightDp = 799.dp,
            hasLargeSecondaryDisplay = true,
            liveHinge = null
        )
        assertTrue(pixelFoldCover.isBookFoldableDevice)
        assertFalse(pixelFoldCover.isUnfoldedInnerDisplay)

        // Universal book-fold OEMs (OnePlus Open, Honor Magic V, Xiaomi Mix Fold, Huawei Mate X, Phantom V)
        listOf(
            "oneplus oneplus open cph2551",
            "honor magic v3",
            "xiaomi mix fold 4",
            "huawei mate x5",
            "tecno phantom v fold"
        ).forEach { fp ->
            val state = evaluateFoldableWindowState(
                persistedFoldableDetected = false,
                hasHingeSensor = true,
                deviceFingerprint = fp,
                windowWidthDp = 390.dp,
                windowHeightDp = 840.dp,
                hasLargeSecondaryDisplay = false,
                liveHinge = null
            )
            assertTrue("Expected book foldable for $fp", state.isBookFoldableDevice)
        }
    }

    @Test
    fun evaluateFoldable_rejectsClamshellFlipPhones_andRegularTablets() {
        val horizontalFlipHinge = HingeGeometryDp(
            leftDp = 0.dp,
            rightDp = 412.dp,
            widthDp = 412.dp,
            isVertical = false,
            isSeparating = false
        )
        val zFlip = evaluateFoldableWindowState(
            persistedFoldableDetected = true,
            hasHingeSensor = true,
            deviceFingerprint = "samsung galaxy z flip 6 sm-f741b",
            windowWidthDp = 412.dp,
            windowHeightDp = 915.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = horizontalFlipHinge
        )
        assertFalse(zFlip.isBookFoldableDevice)
        assertFalse(zFlip.isUnfoldedInnerDisplay)

        val razr = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "motorola razr 50 ultra",
            windowWidthDp = 412.dp,
            windowHeightDp = 915.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = horizontalFlipHinge
        )
        assertFalse(razr.isBookFoldableDevice)

        // Generic unknown clamshell flip unfolded (412x915 -> min < 540dp) with hinge sensor
        val genericFlip = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = true,
            deviceFingerprint = "generic unknown_phone",
            windowWidthDp = 412.dp,
            windowHeightDp = 915.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = null
        )
        assertFalse(genericFlip.isBookFoldableDevice)
        assertFalse(genericFlip.isUnfoldedInnerDisplay)

        // Regular tablet at Pixel-Fold-like 841x701 and 1280x800 (no hinge sensor, no live hinge)
        val regularTabletSquare = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = false,
            deviceFingerprint = "google pixel tablet tangorpro",
            windowWidthDp = 841.dp,
            windowHeightDp = 701.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = null
        )
        assertFalse(regularTabletSquare.isBookFoldableDevice)
        assertFalse(regularTabletSquare.isUnfoldedInnerDisplay)
        val regularTabletLayout = AppWindowLayout(
            windowWidthDp = 841.dp,
            windowHeightDp = 701.dp,
            formFactor = AppFormFactor.TABLET_PORTRAIT,
            navBarPositionPreference = NavBarPosition.AUTO,
            foldableState = regularTabletSquare,
            foldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB
        )
        assertFalse(regularTabletLayout.isDualTabActive)

        val regularTabletWide = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = false,
            deviceFingerprint = "samsung galaxy tab s9 sm-x710",
            windowWidthDp = 1280.dp,
            windowHeightDp = 800.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = null
        )
        assertFalse(regularTabletWide.isBookFoldableDevice)
        assertFalse(regularTabletWide.isUnfoldedInnerDisplay)

        // Normal phone
        val normalPhone = evaluateFoldableWindowState(
            persistedFoldableDetected = false,
            hasHingeSensor = false,
            deviceFingerprint = "google pixel 9 pro",
            windowWidthDp = 390.dp,
            windowHeightDp = 844.dp,
            hasLargeSecondaryDisplay = false,
            liveHinge = null
        )
        assertFalse(normalPhone.isBookFoldableDevice)
        assertFalse(normalPhone.isUnfoldedInnerDisplay)
    }

    @Test
    fun settingsRepository_autoSwitchesToSideOnce_andNeverOverridesUserChoice() {
        val freshPrefs = InMemorySharedPreferences()
        SettingsRepository.onBookFoldableDetectedInPrefs(freshPrefs)
        assertTrue(freshPrefs.getBoolean("foldable_device_detected", false))
        assertEquals(NavBarPosition.SIDE.name, freshPrefs.getString("nav_bar_position", null))

        // User manually switches to BOTTOM; subsequent foldable detection must not overwrite it.
        freshPrefs.edit().putString("nav_bar_position", NavBarPosition.BOTTOM.name).apply()
        SettingsRepository.onBookFoldableDetectedInPrefs(freshPrefs)
        assertEquals(NavBarPosition.BOTTOM.name, freshPrefs.getString("nav_bar_position", null))

        // Existing user who already chose TOP before foldable detection must keep TOP.
        val existingUserPrefs = InMemorySharedPreferences()
        existingUserPrefs.edit().putString("nav_bar_position", NavBarPosition.TOP.name).apply()
        SettingsRepository.onBookFoldableDetectedInPrefs(existingUserPrefs)
        assertTrue(existingUserPrefs.getBoolean("foldable_device_detected", false))
        assertEquals(NavBarPosition.TOP.name, existingUserPrefs.getString("nav_bar_position", null))

        // Fold layout and detail mode persistence
        SettingsRepository.setFoldInnerLayoutModeInPrefs(freshPrefs, FoldInnerLayoutMode.SINGLE_TAB)
        assertEquals(FoldInnerLayoutMode.SINGLE_TAB.name, freshPrefs.getString("fold_inner_layout_mode", null))
        SettingsRepository.setFoldDualTabDetailModeInPrefs(freshPrefs, FoldDualTabDetailMode.OPPOSITE_HALF)
        assertEquals(FoldDualTabDetailMode.OPPOSITE_HALF.name, freshPrefs.getString("fold_dual_tab_detail_mode", null))
    }

    @Test
    fun appWindowLayout_nonFoldableUnchanged_andFoldableModesAccurate() {
        val regularPhone = AppWindowLayout(
            windowWidthDp = 390.dp,
            windowHeightDp = 844.dp,
            formFactor = AppFormFactor.PHONE,
            navBarPositionPreference = NavBarPosition.AUTO
        )
        assertFalse(regularPhone.isFoldableDevice)
        assertFalse(regularPhone.isDualTabActive)
        assertEquals(NavBarPosition.BOTTOM, regularPhone.effectiveNavBarPosition)

        val regularTablet = AppWindowLayout(
            windowWidthDp = 900.dp,
            windowHeightDp = 1200.dp,
            formFactor = AppFormFactor.TABLET_PORTRAIT,
            navBarPositionPreference = NavBarPosition.AUTO
        )
        assertFalse(regularTablet.isFoldableDevice)
        assertFalse(regularTablet.isDualTabActive)
        assertEquals(NavBarPosition.TOP, regularTablet.effectiveNavBarPosition)

        val unfoldedFoldState = FoldableWindowState(
            isBookFoldableDevice = true,
            isUnfoldedInnerDisplay = true,
            hinge = HingeGeometryDp(378.dp, 382.dp, 4.dp, isVertical = true, isSeparating = false)
        )
        val dualTabLayout = AppWindowLayout(
            windowWidthDp = 760.dp,
            windowHeightDp = 840.dp,
            formFactor = AppFormFactor.TABLET_PORTRAIT,
            navBarPositionPreference = NavBarPosition.AUTO,
            foldableState = unfoldedFoldState,
            foldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB
        )
        assertTrue(dualTabLayout.isFoldableDevice)
        assertTrue(dualTabLayout.isDualTabActive)
        assertFalse(dualTabLayout.isFoldSingleTabActive)
        assertEquals(NavBarPosition.SIDE, dualTabLayout.effectiveNavBarPosition)

        val singleTabFoldLayout = dualTabLayout.copy(foldInnerLayoutMode = FoldInnerLayoutMode.SINGLE_TAB)
        assertFalse(singleTabFoldLayout.isDualTabActive)
        assertTrue(singleTabFoldLayout.isFoldSingleTabActive)
        assertEquals(2, singleTabFoldLayout.todayColumns)
        assertEquals(2, singleTabFoldLayout.searchResultColumns)

        val leftPane = dualTabLayout.createDualTabPaneLayout(378.dp, 840.dp, SideNavBarEdge.LEFT)
        assertTrue(leftPane.isDualTabPane)
        assertFalse(leftPane.isDualTabActive)
        assertFalse(leftPane.isTablet)
        assertEquals(SideNavBarEdge.LEFT, leftPane.dualTabPaneSide)
    }

    @Test
    fun dualTabNavigationAndOverlayRouting_behavesPredictably() {
        val initial = FoldDualTabSnapshot(leftTab = 0, rightTab = 1, activePane = FoldPaneSide.LEFT)

        // Selecting tab already on opposite pane focuses opposite pane without duplicating
        val focusedRight = selectDualTabFromNavBar(initial, 1)
        assertEquals(FoldPaneSide.RIGHT, focusedRight.activePane)
        assertEquals(0, focusedRight.leftTab)
        assertEquals(1, focusedRight.rightTab)

        // Selecting a new tab replaces active pane's tab
        val replacedRight = selectDualTabFromNavBar(focusedRight, 4)
        assertEquals(0, replacedRight.leftTab)
        assertEquals(4, replacedRight.rightTab)
        assertEquals(FoldPaneSide.RIGHT, replacedRight.activePane)

        // SAME_HALF opens detail inside the tapped half
        val detailRoute = FoldPaneOverlayRoute.Detail("com.example.app")
        val sameHalf = routeDualTabOverlayOpen(
            current = initial,
            sourcePane = FoldPaneSide.LEFT,
            fromInsideOverlay = false,
            route = detailRoute,
            detailMode = FoldDualTabDetailMode.SAME_HALF
        ) as FoldOverlayRouteResolution.InPane
        assertEquals(listOf(detailRoute), sameHalf.nextSnapshot.leftStack)
        assertTrue(sameHalf.nextSnapshot.rightStack.isEmpty())
        assertEquals(FoldPaneSide.LEFT, sameHalf.nextSnapshot.activePane)

        // OPPOSITE_HALF opens detail on the opposite half
        val oppHalf = routeDualTabOverlayOpen(
            current = initial,
            sourcePane = FoldPaneSide.LEFT,
            fromInsideOverlay = false,
            route = detailRoute,
            detailMode = FoldDualTabDetailMode.OPPOSITE_HALF
        ) as FoldOverlayRouteResolution.InPane
        assertTrue(oppHalf.nextSnapshot.leftStack.isEmpty())
        assertEquals(listOf(detailRoute), oppHalf.nextSnapshot.rightStack)
        assertEquals(FoldPaneSide.RIGHT, oppHalf.nextSnapshot.activePane)

        // FULL_SCREEN returns FullScreen resolution
        val fullScreen = routeDualTabOverlayOpen(
            current = initial,
            sourcePane = FoldPaneSide.LEFT,
            fromInsideOverlay = false,
            route = detailRoute,
            detailMode = FoldDualTabDetailMode.FULL_SCREEN
        )
        assertTrue(fullScreen is FoldOverlayRouteResolution.FullScreen)

        // popDualTabBack pops active pane's overlay stack, and returns null when empty
        val popped = popDualTabBack(sameHalf.nextSnapshot)
        assertNotNull(popped)
        assertTrue(popped!!.leftStack.isEmpty())
        assertTrue(popped.rightStack.isEmpty())
        assertNull(popDualTabBack(popped))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                map.putAll(pending)
            }
        }
    }
}
