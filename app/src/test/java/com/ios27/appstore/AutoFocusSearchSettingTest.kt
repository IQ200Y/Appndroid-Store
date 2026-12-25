package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.settings.SettingsRepository
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AutoFocusSearchSettingTest {

    @Before
    fun setUp() {
        SettingsRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        SettingsRepository.resetForTesting()
    }

    @Test
    fun autoFocusSearchOnTabTap_defaultsTrue_andPersistsToggleAcrossHydration() {
        val prefs = InMemoryPrefs()

        // Fresh prefs -> defaults to true
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertTrue(SettingsRepository.settings.value.autoFocusSearchOnTabTap)

        // Toggle OFF -> persists across re-hydration
        SettingsRepository.setAutoFocusSearchOnTabTapInPrefs(prefs, false)
        assertFalse(SettingsRepository.settings.value.autoFocusSearchOnTabTap)

        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertFalse(SettingsRepository.settings.value.autoFocusSearchOnTabTap)

        // Toggle back ON -> persists across re-hydration
        SettingsRepository.setAutoFocusSearchOnTabTapInPrefs(prefs, true)
        assertTrue(SettingsRepository.settings.value.autoFocusSearchOnTabTap)

        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertTrue(SettingsRepository.settings.value.autoFocusSearchOnTabTap)
    }

    private class InMemoryPrefs : SharedPreferences {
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
