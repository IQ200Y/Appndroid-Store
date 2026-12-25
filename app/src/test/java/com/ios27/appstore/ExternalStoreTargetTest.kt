package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.remote.ExternalStoreLinkResolver
import com.ios27.appstore.data.settings.ExternalStoreTarget
import com.ios27.appstore.data.settings.SettingsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExternalStoreTargetTest {

    @Before
    fun setUp() {
        SettingsRepository.resetForTesting()
    }

    @After
    fun tearDown() {
        SettingsRepository.resetForTesting()
    }

    @Test
    fun externalStoreTarget_defaultsToGooglePlay_andPersistsAllSevenValues() {
        val prefs = InMemoryPrefs()

        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(ExternalStoreTarget.GOOGLE_PLAY, SettingsRepository.settings.value.externalStoreTarget)

        assertEquals(ExternalStoreTarget.GOOGLE_PLAY, ExternalStoreTarget.fromStorageKey(null))
        assertEquals(ExternalStoreTarget.GOOGLE_PLAY, ExternalStoreTarget.fromStorageKey("fdroid"))
        assertEquals(ExternalStoreTarget.GOOGLE_PLAY, ExternalStoreTarget.fromStorageKey("unknown_store"))

        for (target in ExternalStoreTarget.entries) {
            SettingsRepository.setExternalStoreTargetInPrefs(prefs, target)
            assertEquals(target, SettingsRepository.settings.value.externalStoreTarget)

            SettingsRepository.resetForTesting()
            SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
            assertEquals(target, SettingsRepository.settings.value.externalStoreTarget)
        }
    }

    @Test
    fun isTargetDimmed_followsExactPlayAndAuroraRules_andNeverDimsWebTargets() {
        // Google Play: dimmed iff Google Play unavailable
        assertFalse(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.GOOGLE_PLAY, false, false))
        assertFalse(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.GOOGLE_PLAY, false, true))
        assertTrue(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.GOOGLE_PLAY, true, false))
        assertTrue(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.GOOGLE_PLAY, true, true))

        // Aurora Store: enabled ONLY when installed AND Google Play available
        assertFalse(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.AURORA_STORE, false, true))
        assertTrue(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.AURORA_STORE, false, false))
        assertTrue(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.AURORA_STORE, true, true))
        assertTrue(ExternalStoreLinkResolver.isTargetDimmed(ExternalStoreTarget.AURORA_STORE, true, false))

        // Web targets: NEVER dimmed regardless of Play availability or Aurora installation
        val webTargets = listOf(
            ExternalStoreTarget.APKPURE,
            ExternalStoreTarget.APKCOMBO,
            ExternalStoreTarget.APKMIRROR,
            ExternalStoreTarget.UPTODOWN,
            ExternalStoreTarget.APTOIDE
        )
        for (target in webTargets) {
            assertFalse(ExternalStoreLinkResolver.isTargetDimmed(target, false, false))
            assertFalse(ExternalStoreLinkResolver.isTargetDimmed(target, false, true))
            assertFalse(ExternalStoreLinkResolver.isTargetDimmed(target, true, false))
            assertFalse(ExternalStoreLinkResolver.isTargetDimmed(target, true, true))
        }
    }

    @Test
    fun buildWebTargetUrl_encodesCleanly_usesAppNameForUptodown_andHonorsValidDirectUrl() {
        val pkg = "com.rovio.angrybirds"
        val name = "Angry Birds Classic"

        assertEquals(
            "https://play.google.com/store/apps/details?id=com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.GOOGLE_PLAY, pkg, name)
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.AURORA_STORE, pkg, name)
        )
        assertEquals(
            "https://apkpure.net/p/com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.APKPURE, pkg, name)
        )
        assertEquals(
            "https://apkcombo.com/app/com.rovio.angrybirds/",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.APKCOMBO, pkg, name)
        )
        assertEquals(
            "https://www.apkmirror.com/?post_type=app_release&searchtype=app&s=com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.APKMIRROR, pkg, name)
        )
        assertEquals(
            "https://en.uptodown.com/android/search?query=Angry%20Birds%20Classic",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.UPTODOWN, pkg, name)
        )
        assertEquals(
            "https://en.uptodown.com/android/search?query=com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.UPTODOWN, pkg, "   ")
        )
        assertEquals(
            "https://en.aptoide.com/search?query=com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(ExternalStoreTarget.APTOIDE, pkg, name)
        )

        // Valid matching-domain cached direct URL override
        val cachedUptodown = "https://angry-birds.en.uptodown.com/android"
        assertEquals(
            cachedUptodown,
            ExternalStoreLinkResolver.buildWebTargetUrl(
                ExternalStoreTarget.UPTODOWN,
                pkg,
                name,
                cachedDirectUrl = cachedUptodown
            )
        )

        val cachedApkCombo = "https://apkcombo.com/angry-birds/com.rovio.angrybirds/"
        assertEquals(
            cachedApkCombo,
            ExternalStoreLinkResolver.buildWebTargetUrl(
                ExternalStoreTarget.APKCOMBO,
                pkg,
                name,
                cachedDirectUrl = cachedApkCombo
            )
        )

        // Mismatched-domain cached URL must be ignored
        assertEquals(
            "https://apkpure.net/p/com.rovio.angrybirds",
            ExternalStoreLinkResolver.buildWebTargetUrl(
                ExternalStoreTarget.APKPURE,
                pkg,
                name,
                cachedDirectUrl = cachedUptodown
            )
        )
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
                if (key != null) removals.add(key)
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
                staged.forEach { (k, v) -> map[k] = v }
            }
        }
    }
}
