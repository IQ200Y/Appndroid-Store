package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.ui.components.computeTopBarDropletRouting
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TopBarLayoutCustomizationTest {

    @Before
    fun setUp() {
        SettingsRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        SettingsRepository.resetForTesting()
    }

    @Test
    fun settingsRepository_defaultsFalse_andPersistsBothTogglesAcrossHydration() {
        val prefs = InMemorySharedPreferences()

        // Default fresh prefs -> both false
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertFalse(SettingsRepository.settings.value.mergeUpdatesWithInstalled)
        assertFalse(SettingsRepository.settings.value.moveInstalledAppsToSettings)

        // Toggle both ON
        SettingsRepository.setMergeUpdatesWithInstalledInPrefs(prefs, true)
        SettingsRepository.setMoveInstalledAppsToSettingsInPrefs(prefs, true)
        assertTrue(SettingsRepository.settings.value.mergeUpdatesWithInstalled)
        assertTrue(SettingsRepository.settings.value.moveInstalledAppsToSettings)

        // Reset in-memory state and re-hydrate from same SharedPreferences
        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertTrue(SettingsRepository.settings.value.mergeUpdatesWithInstalled)
        assertTrue(SettingsRepository.settings.value.moveInstalledAppsToSettings)

        // Toggle both back OFF and re-hydrate
        SettingsRepository.setMergeUpdatesWithInstalledInPrefs(prefs, false)
        SettingsRepository.setMoveInstalledAppsToSettingsInPrefs(prefs, false)
        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertFalse(SettingsRepository.settings.value.mergeUpdatesWithInstalled)
        assertFalse(SettingsRepository.settings.value.moveInstalledAppsToSettings)
    }

    @Test
    fun dropletRouting_allFourStates_withPendingUpdates_hasExactlyOneBadge() {
        // 1. Default: merge=false, move=false -> Updates + Installed visible; badge on Updates
        val state1 = computeTopBarDropletRouting(
            updatesCount = 5,
            mergeUpdatesWithInstalled = false,
            moveInstalledAppsToSettings = false
        )
        assertTrue(state1.showUpdatesDroplet)
        assertTrue(state1.showInstalledDroplet)
        assertEquals(5, state1.updatesBadgeCount)
        assertEquals(0, state1.installedBadgeCount)
        assertEquals(0, state1.accountBadgeCount)
        assertEquals(1, listOf(state1.updatesBadgeCount, state1.installedBadgeCount, state1.accountBadgeCount).count { it > 0 })

        // 2. Merge only: merge=true, move=false -> Updates hidden, Installed visible; badge on Installed
        val state2 = computeTopBarDropletRouting(
            updatesCount = 5,
            mergeUpdatesWithInstalled = true,
            moveInstalledAppsToSettings = false
        )
        assertFalse(state2.showUpdatesDroplet)
        assertTrue(state2.showInstalledDroplet)
        assertEquals(0, state2.updatesBadgeCount)
        assertEquals(5, state2.installedBadgeCount)
        assertEquals(0, state2.accountBadgeCount)
        assertEquals(1, listOf(state2.updatesBadgeCount, state2.installedBadgeCount, state2.accountBadgeCount).count { it > 0 })

        // 3. Move only: merge=false, move=true -> Updates visible outside, Installed hidden; badge on Updates
        val state3 = computeTopBarDropletRouting(
            updatesCount = 5,
            mergeUpdatesWithInstalled = false,
            moveInstalledAppsToSettings = true
        )
        assertTrue(state3.showUpdatesDroplet)
        assertFalse(state3.showInstalledDroplet)
        assertEquals(5, state3.updatesBadgeCount)
        assertEquals(0, state3.installedBadgeCount)
        assertEquals(0, state3.accountBadgeCount)
        assertEquals(1, listOf(state3.updatesBadgeCount, state3.installedBadgeCount, state3.accountBadgeCount).count { it > 0 })

        // 4. Merge + Move: merge=true, move=true -> Updates & Installed hidden; badge on Account
        val state4 = computeTopBarDropletRouting(
            updatesCount = 5,
            mergeUpdatesWithInstalled = true,
            moveInstalledAppsToSettings = true
        )
        assertFalse(state4.showUpdatesDroplet)
        assertFalse(state4.showInstalledDroplet)
        assertEquals(0, state4.updatesBadgeCount)
        assertEquals(0, state4.installedBadgeCount)
        assertEquals(5, state4.accountBadgeCount)
        assertEquals(1, listOf(state4.updatesBadgeCount, state4.installedBadgeCount, state4.accountBadgeCount).count { it > 0 })
    }

    @Test
    fun dropletRouting_allFourStates_withZeroUpdates_hasZeroBadges() {
        val combos = listOf(
            false to false,
            true to false,
            false to true,
            true to true
        )
        for ((merge, move) in combos) {
            val routing = computeTopBarDropletRouting(
                updatesCount = 0,
                mergeUpdatesWithInstalled = merge,
                moveInstalledAppsToSettings = move
            )
            assertFalse("Updates droplet should hide when updatesCount == 0", routing.showUpdatesDroplet)
            assertEquals(!move, routing.showInstalledDroplet)
            assertEquals(0, routing.updatesBadgeCount)
            assertEquals(0, routing.installedBadgeCount)
            assertEquals(0, routing.accountBadgeCount)
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int =
            (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long =
            (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float =
            (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply { if (key != null) pending[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?): SharedPreferences.Editor = apply { if (key != null) pending[key] = null }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
