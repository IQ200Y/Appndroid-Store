package com.ios27.appstore

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import com.ios27.appstore.data.settings.AppSettingsState
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.NavBarPosition
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SideNavBarEdge
import com.ios27.appstore.data.settings.StoreBackupManager
import com.ios27.appstore.navigation.computeVerticalTabTransitionDirection
import com.ios27.appstore.ui.theme.computeAppWindowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SideNavBarSettingsAndTransitionTest {

    @Test
    fun sideNavBarSettingsPersistClampAndHydrateCorrectly() {
        val prefs = SideTestPrefs()
        SettingsRepository.resetForTesting()
        try {
            SettingsRepository.hydrateFromPreferences(prefs)
            val initial = SettingsRepository.settings.value
            assertEquals(NavBarPosition.AUTO, initial.navBarConfig.barPosition)
            assertEquals(SideNavBarEdge.RIGHT, initial.sideNavBarEdge)
            assertEquals(0.80f, initial.sideNavBarVerticalBias, 0.0001f)

            SettingsRepository.updateNavBarConfigInPrefs(prefs) {
                it.copy(barPosition = NavBarPosition.SIDE)
            }
            SettingsRepository.setSideNavBarEdgeInPrefs(prefs, SideNavBarEdge.LEFT)
            SettingsRepository.setSideNavBarVerticalBiasInPrefs(prefs, -0.5f)
            assertEquals(0f, SettingsRepository.settings.value.sideNavBarVerticalBias, 0.0001f)

            SettingsRepository.setSideNavBarVerticalBiasInPrefs(prefs, 1.5f)
            assertEquals(1f, SettingsRepository.settings.value.sideNavBarVerticalBias, 0.0001f)

            SettingsRepository.setSideNavBarVerticalBiasInPrefs(prefs, Float.NaN)
            assertEquals(0.80f, SettingsRepository.settings.value.sideNavBarVerticalBias, 0.0001f)

            SettingsRepository.setSideNavBarVerticalBiasInPrefs(prefs, 0.35f)

            // Cold launch rehydration preserves SIDE position, LEFT edge, and 0.35f bias.
            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs)
            val rehydrated = SettingsRepository.settings.value
            assertEquals(NavBarPosition.SIDE, rehydrated.navBarConfig.barPosition)
            assertEquals(SideNavBarEdge.LEFT, rehydrated.sideNavBarEdge)
            assertEquals(0.35f, rehydrated.sideNavBarVerticalBias, 0.0001f)
        } finally {
            SettingsRepository.resetForTesting()
        }
    }

    @Test
    fun storeBackupManagerRoundTripsSideNavBarAndFallsBackSafelyForOlderBackups() {
        val customSettings = AppSettingsState(
            navBarConfig = LiquidGlassNavBarConfig(barPosition = NavBarPosition.SIDE),
            sideNavBarEdge = SideNavBarEdge.LEFT,
            sideNavBarVerticalBias = 0.62f
        )
        val exported = StoreBackupManager.encodeSideNavBarPreferences(customSettings)
        val parsed = StoreBackupManager.decodeSideNavBarPreferences(exported)
        assertEquals(NavBarPosition.SIDE, parsed.navBarPosition)
        assertEquals(SideNavBarEdge.LEFT, parsed.sideNavBarEdge)
        assertEquals(0.62f, parsed.sideNavBarVerticalBias, 0.0001f)

        // Older backup payload without side keys falls back cleanly to defaults.
        val legacy = StoreBackupManager.decodeSideNavBarPreferences(emptyMap())
        assertEquals(NavBarPosition.AUTO, legacy.navBarPosition)
        assertEquals(SideNavBarEdge.RIGHT, legacy.sideNavBarEdge)
        assertEquals(0.80f, legacy.sideNavBarVerticalBias, 0.0001f)

        // Out-of-bounds backup bias clamps safely.
        val outOfRange = StoreBackupManager.decodeSideNavBarPreferences(
            mapOf(
                "navBarPosition" to "SIDE",
                "sideNavBarEdge" to "RIGHT",
                "sideNavBarVerticalBias" to 2.4
            )
        )
        assertEquals(1f, outOfRange.sideNavBarVerticalBias, 0.0001f)
    }

    @Test
    fun appWindowLayoutSideModeClearancesAndFlagsAreExact() {
        val phoneSide = computeAppWindowLayout(
            maxWidth = 390.dp,
            maxHeight = 844.dp,
            navBarPosition = NavBarPosition.SIDE,
            sideNavBarEdge = SideNavBarEdge.LEFT,
            sideNavBarVerticalBias = 0.72f
        )
        assertTrue(phoneSide.useSideFloatingNavBar)
        assertFalse(phoneSide.useTopFloatingNavBar)
        assertEquals(NavBarPosition.SIDE, phoneSide.effectiveNavBarPosition)
        assertEquals(0.dp, phoneSide.activeTopNavBarClearance)
        assertEquals(0.dp, phoneSide.activeBottomNavBarClearance)
        assertEquals(SideNavBarEdge.LEFT, phoneSide.sideNavBarEdge)
        assertEquals(0.72f, phoneSide.sideNavBarVerticalBias, 0.0001f)

        val tabletSide = computeAppWindowLayout(
            maxWidth = 960.dp,
            maxHeight = 1280.dp,
            navBarPosition = NavBarPosition.SIDE
        )
        assertTrue(tabletSide.isTablet)
        assertTrue(tabletSide.useSideFloatingNavBar)
        assertFalse(tabletSide.useTopFloatingNavBar)
        assertEquals(0.dp, tabletSide.activeTopNavBarClearance)
        assertEquals(0.dp, tabletSide.activeBottomNavBarClearance)
    }

    @Test
    fun verticalTabTransitionDirectionMatchesRailOrder() {
        assertEquals(1, computeVerticalTabTransitionDirection(oldTabIndex = 0, newTabIndex = 2))
        assertEquals(-1, computeVerticalTabTransitionDirection(oldTabIndex = 3, newTabIndex = 1))
        assertEquals(0, computeVerticalTabTransitionDirection(oldTabIndex = 2, newTabIndex = 2))
        assertEquals(0, computeVerticalTabTransitionDirection(oldTabIndex = null, newTabIndex = 1))
    }

    private class SideTestPrefs : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? = (data[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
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
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }
}
