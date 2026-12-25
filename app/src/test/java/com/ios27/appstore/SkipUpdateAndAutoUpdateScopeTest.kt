package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.settings.AutoUpdateScope
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SkippedUpdateEntry
import com.ios27.appstore.notifications.AutoUpdateManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SkipUpdateAndAutoUpdateScopeTest {

    @Before
    fun setUp() {
        SettingsRepository.resetForTesting()
        IgnoredUpdatesManager.resetForTesting()
    }

    @After
    fun tearDown() {
        SettingsRepository.resetForTesting()
        IgnoredUpdatesManager.resetForTesting()
    }

    @Test
    fun skipUpdate_matchesSkippedVersion_andClearsWhenNewerVersionArrives() {
        val entry = SkippedUpdateEntry(
            packageName = "com.example.roblox",
            skippedVersionCode = 100L,
            skippedVersionName = "2.750.2046",
            title = "Roblox",
            iconUrl = null,
            timestampMs = 1_000L
        )

        // Exact skipped version -> skipped
        assertTrue(
            IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = entry,
                remoteVersionCode = 100L,
                remoteVersionName = "2.750.2046"
            )
        )
        // Older or equal versionCode -> still skipped
        assertTrue(
            IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = entry,
                remoteVersionCode = 99L,
                remoteVersionName = "2.749.0"
            )
        )
        // Strictly newer versionCode -> NOT skipped (auto-resurfaces)
        assertFalse(
            IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = entry,
                remoteVersionCode = 101L,
                remoteVersionName = "2.751.0"
            )
        )
        // Null entry (unskipped) -> NOT skipped
        assertFalse(
            IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = null,
                remoteVersionCode = 100L,
                remoteVersionName = "2.750.2046"
            )
        )
    }

    @Test
    fun skipUpdate_prefsFlow_skipAndUnskipWorksImmediately() {
        val prefs = TestInMemorySharedPreferences()
        IgnoredUpdatesManager.skipVersionInPrefs(
            prefs = prefs,
            packageName = "com.example.app",
            versionCode = 100L,
            versionName = "2.750.2046",
            title = "Example App"
        )
        assertTrue(
            IgnoredUpdatesManager.isVersionSkipped(
                packageName = "com.example.app",
                remoteVersionCode = 100L,
                remoteVersionName = "2.750.2046"
            )
        )
        assertFalse(
            IgnoredUpdatesManager.isVersionSkipped(
                packageName = "com.example.app",
                remoteVersionCode = 101L,
                remoteVersionName = "2.751.0"
            )
        )

        // Unskip immediately restores visibility for version 100
        IgnoredUpdatesManager.unskipVersionInPrefs(prefs, "com.example.app")
        assertFalse(
            IgnoredUpdatesManager.isVersionSkipped(
                packageName = "com.example.app",
                remoteVersionCode = 100L,
                remoteVersionName = "2.750.2046"
            )
        )
    }

    @Test
    fun settingsRepository_persistsAutoUpdateScopeAndSelectedPackagesAcrossHydration() {
        val prefs = TestInMemorySharedPreferences()

        // Defaults: ALL_APPS and empty selection
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(AutoUpdateScope.ALL_APPS, SettingsRepository.settings.value.autoUpdateScope)
        assertTrue(SettingsRepository.settings.value.autoUpdateSelectedPackages.isEmpty())

        // Switch to SELECTED_APPS and toggle packages
        SettingsRepository.setAutoUpdateScopeInPrefs(prefs, AutoUpdateScope.SELECTED_APPS)
        SettingsRepository.toggleAutoUpdatePackageInPrefs(prefs, "com.example.alpha")
        SettingsRepository.toggleAutoUpdatePackageInPrefs(prefs, "com.example.beta")
        assertEquals(AutoUpdateScope.SELECTED_APPS, SettingsRepository.settings.value.autoUpdateScope)
        assertEquals(
            setOf("com.example.alpha", "com.example.beta"),
            SettingsRepository.settings.value.autoUpdateSelectedPackages
        )

        // Toggle off alpha
        SettingsRepository.toggleAutoUpdatePackageInPrefs(prefs, "com.example.alpha")
        assertEquals(
            setOf("com.example.beta"),
            SettingsRepository.settings.value.autoUpdateSelectedPackages
        )

        // Reset in-memory state and re-hydrate from prefs
        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(AutoUpdateScope.SELECTED_APPS, SettingsRepository.settings.value.autoUpdateScope)
        assertEquals(
            setOf("com.example.beta"),
            SettingsRepository.settings.value.autoUpdateSelectedPackages
        )

        // Bulk set & switch back to ALL_APPS
        SettingsRepository.setAutoUpdateSelectedPackagesInPrefs(prefs, setOf("com.example.gamma"))
        SettingsRepository.setAutoUpdateScopeInPrefs(prefs, AutoUpdateScope.ALL_APPS)
        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(AutoUpdateScope.ALL_APPS, SettingsRepository.settings.value.autoUpdateScope)
        assertEquals(
            setOf("com.example.gamma"),
            SettingsRepository.settings.value.autoUpdateSelectedPackages
        )
    }

    @Test
    fun autoUpdatePolicy_enforcesScopeIgnoredAndSkippedVersions() {
        val skipped = mapOf(
            "com.example.skipped" to SkippedUpdateEntry(
                packageName = "com.example.skipped",
                skippedVersionCode = 200L,
                skippedVersionName = "3.0.0",
                title = "Skipped App"
            )
        )
        val ignored = setOf("com.example.ignored")
        val selected = setOf("com.example.selected", "com.example.skipped")

        // ALL_APPS allows normal apps, blocks ignored and skipped versions, allows newer version of skipped
        assertTrue(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.other",
                targetVersionCode = 10L,
                targetVersionName = "1.1",
                scope = AutoUpdateScope.ALL_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertFalse(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.ignored",
                targetVersionCode = 10L,
                targetVersionName = "1.1",
                scope = AutoUpdateScope.ALL_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertFalse(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.skipped",
                targetVersionCode = 200L,
                targetVersionName = "3.0.0",
                scope = AutoUpdateScope.ALL_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertTrue(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.skipped",
                targetVersionCode = 201L,
                targetVersionName = "3.0.1",
                scope = AutoUpdateScope.ALL_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )

        // SELECTED_APPS allows ONLY selected packages, still blocks skipped version until newer arrives
        assertTrue(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.selected",
                targetVersionCode = 50L,
                targetVersionName = "2.0",
                scope = AutoUpdateScope.SELECTED_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertFalse(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.unselected",
                targetVersionCode = 50L,
                targetVersionName = "2.0",
                scope = AutoUpdateScope.SELECTED_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertFalse(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.skipped",
                targetVersionCode = 200L,
                targetVersionName = "3.0.0",
                scope = AutoUpdateScope.SELECTED_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
        assertTrue(
            AutoUpdateManager.isAllowedByAutoUpdatePolicy(
                packageName = "com.example.skipped",
                targetVersionCode = 201L,
                targetVersionName = "3.0.1",
                scope = AutoUpdateScope.SELECTED_APPS,
                selectedPackages = selected,
                ignoredPackages = ignored,
                skippedByPackage = skipped
            )
        )
    }

    private class TestInMemorySharedPreferences : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()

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
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val staged = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) staged[key] = value
                return this
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?
            ): SharedPreferences.Editor {
                if (key != null) staged[key] = values?.toSet()
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) staged[key] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) staged[key] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) staged[key] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) staged[key] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) removals += key
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                staged.forEach { (k, v) ->
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
