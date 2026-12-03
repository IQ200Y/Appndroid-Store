package com.ios27.appstore.data.settings

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import com.ios27.appstore.ui.components.logicalToPhysicalSegmentIndex
import com.ios27.appstore.ui.components.physicalToLogicalSegmentIndex
import com.ios27.appstore.ui.theme.computeAppWindowLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarOptionsAndRtlSegmentTest {

    @Test
    fun navBarPositionAndDisplayModePersistAndResetThroughPreferences() {
        val prefs = InMemoryPrefs()
        SettingsRepository.resetForTesting()
        try {
            SettingsRepository.hydrateFromPreferences(prefs)
            assertEquals(NavBarPosition.AUTO, SettingsRepository.glassNavBarFlow.value.barPosition)
            assertEquals(NavBarDisplayMode.AUTO, SettingsRepository.glassNavBarFlow.value.displayMode)

            SettingsRepository.updateNavBarConfigInPrefs(prefs) {
                it.copy(
                    barPosition = NavBarPosition.TOP,
                    displayMode = NavBarDisplayMode.LABELS_ONLY
                )
            }
            assertEquals(NavBarPosition.TOP, SettingsRepository.glassNavBarFlow.value.barPosition)
            assertEquals(NavBarDisplayMode.LABELS_ONLY, SettingsRepository.glassNavBarFlow.value.displayMode)

            // Applying a glass preset preserves bar position & tab display preference
            SettingsRepository.applyGlassPresetInPrefs(prefs, GlassSurfaceStyle.FROSTED)
            assertEquals(NavBarGlassStyle.FROSTED, SettingsRepository.glassNavBarFlow.value.styleMode)
            assertEquals(NavBarPosition.TOP, SettingsRepository.glassNavBarFlow.value.barPosition)
            assertEquals(NavBarDisplayMode.LABELS_ONLY, SettingsRepository.glassNavBarFlow.value.displayMode)

            // Cold launch rehydration preserves persisted position & display mode
            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs)
            val rehydrated = SettingsRepository.glassNavBarFlow.value
            assertEquals(NavBarPosition.TOP, rehydrated.barPosition)
            assertEquals(NavBarDisplayMode.LABELS_ONLY, rehydrated.displayMode)

            // Reset restores AUTO defaults
            SettingsRepository.resetAllGlassDefaultsInPrefs(prefs)
            assertEquals(NavBarPosition.AUTO, SettingsRepository.glassNavBarFlow.value.barPosition)
            assertEquals(NavBarDisplayMode.AUTO, SettingsRepository.glassNavBarFlow.value.displayMode)
        } finally {
            SettingsRepository.resetForTesting()
        }
    }

    @Test
    fun appWindowLayoutComputesEffectivePositionDisplayAndClearances() {
        val phoneAuto = computeAppWindowLayout(390.dp, 844.dp)
        assertFalse(phoneAuto.isTablet)
        assertEquals(NavBarPosition.BOTTOM, phoneAuto.effectiveNavBarPosition)
        assertFalse(phoneAuto.useTopFloatingNavBar)
        assertEquals(NavBarDisplayMode.ICONS_AND_LABELS, phoneAuto.effectiveNavBarDisplayMode)
        assertEquals(0.dp, phoneAuto.activeTopNavBarClearance)
        assertEquals(136.dp, phoneAuto.activeBottomNavBarClearance)

        val phoneTop = computeAppWindowLayout(
            360.dp,
            800.dp,
            navBarPosition = NavBarPosition.TOP,
            navBarDisplayMode = NavBarDisplayMode.AUTO
        )
        assertEquals(NavBarPosition.TOP, phoneTop.effectiveNavBarPosition)
        assertTrue(phoneTop.useTopFloatingNavBar)
        assertEquals(NavBarDisplayMode.ICONS_AND_LABELS, phoneTop.effectiveNavBarDisplayMode)
        assertEquals(54.dp, phoneTop.topFloatingPillHeight)
        assertEquals(76.dp, phoneTop.activeTopNavBarClearance)
        assertEquals(48.dp, phoneTop.activeBottomNavBarClearance)

        val phoneTopIconsOnly = computeAppWindowLayout(
            360.dp,
            800.dp,
            navBarPosition = NavBarPosition.TOP,
            navBarDisplayMode = NavBarDisplayMode.ICONS_ONLY
        )
        assertEquals(50.dp, phoneTopIconsOnly.topFloatingPillHeight)
        assertEquals(72.dp, phoneTopIconsOnly.activeTopNavBarClearance)

        val tabletAuto = computeAppWindowLayout(900.dp, 1200.dp)
        assertTrue(tabletAuto.isTablet)
        assertEquals(NavBarPosition.TOP, tabletAuto.effectiveNavBarPosition)
        assertTrue(tabletAuto.useTopFloatingNavBar)
        assertEquals(NavBarDisplayMode.AUTO, tabletAuto.effectiveNavBarDisplayMode)
        assertEquals(46.dp, tabletAuto.topFloatingPillHeight)
        assertEquals(68.dp, tabletAuto.activeTopNavBarClearance)
        assertEquals(48.dp, tabletAuto.activeBottomNavBarClearance)

        val tabletBottom = computeAppWindowLayout(
            900.dp,
            1200.dp,
            navBarPosition = NavBarPosition.BOTTOM,
            navBarDisplayMode = NavBarDisplayMode.AUTO
        )
        assertEquals(NavBarPosition.BOTTOM, tabletBottom.effectiveNavBarPosition)
        assertFalse(tabletBottom.useTopFloatingNavBar)
        assertEquals(NavBarDisplayMode.ICONS_AND_LABELS, tabletBottom.effectiveNavBarDisplayMode)
        assertEquals(0.dp, tabletBottom.activeTopNavBarClearance)
        assertEquals(136.dp, tabletBottom.activeBottomNavBarClearance)
        assertEquals(68.dp, tabletBottom.pushedScreenTopClearance)
    }

    @Test
    fun installedSegmentMappingIsSymmetricInLtrAndRtl() {
        val count = 3
        // LTR: logical 0 ("All") -> physical 0 (left), logical 2 ("Games") -> physical 2 (right)
        assertEquals(0, logicalToPhysicalSegmentIndex(0, count, isRtl = false))
        assertEquals(1, logicalToPhysicalSegmentIndex(1, count, isRtl = false))
        assertEquals(2, logicalToPhysicalSegmentIndex(2, count, isRtl = false))
        for (idx in 0 until count) {
            assertEquals(idx, physicalToLogicalSegmentIndex(logicalToPhysicalSegmentIndex(idx, count, false), count, false))
        }

        // RTL: logical 0 ("All" / الكل) -> physical 2 (right), logical 2 ("Games" / الألعاب) -> physical 0 (left)
        assertEquals(2, logicalToPhysicalSegmentIndex(0, count, isRtl = true))
        assertEquals(1, logicalToPhysicalSegmentIndex(1, count, isRtl = true))
        assertEquals(0, logicalToPhysicalSegmentIndex(2, count, isRtl = true))
        for (idx in 0 until count) {
            assertEquals(idx, physicalToLogicalSegmentIndex(logicalToPhysicalSegmentIndex(idx, count, true), count, true))
        }
    }

    private class InMemoryPrefs : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = REMOVE_SENTINEL }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) map.clear()
                pending.forEach { (k, v) -> if (v === REMOVE_SENTINEL) map.remove(k) else map[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        private companion object { val REMOVE_SENTINEL = Any() }
    }
}
