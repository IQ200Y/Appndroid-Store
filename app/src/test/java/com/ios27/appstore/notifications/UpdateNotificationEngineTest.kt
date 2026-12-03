package com.ios27.appstore.notifications

import android.content.SharedPreferences
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.AppUpdateItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNotificationEngineTest {

    @Test
    fun findUnnotifiedUpdatesFiltersAlreadyNotifiedAndInvalidVersionCodes() {
        val updates = listOf(
            sampleUpdate("com.app.new", "New App", versionCode = 10L),
            sampleUpdate("com.app.same", "Same App", versionCode = 20L),
            sampleUpdate("com.app.bumped", "Bumped App", versionCode = 31L),
            sampleUpdate("com.app.zero", "Zero Version", versionCode = 0L)
        )
        val lastNotified = mapOf(
            "com.app.same" to 20L,
            "com.app.bumped" to 30L
        )

        val unnotified = UpdateNotificationEngine.findUnnotifiedUpdates(updates, lastNotified)
        assertEquals(listOf("com.app.new", "com.app.bumped"), unnotified.map { it.packageName })
    }

    @Test
    fun pruneNotifiedVersionsRemovesResolvedAndUninstalledPackagesOnly() {
        val previous = mapOf(
            "com.app.stillpending" to 100L,
            "com.app.updated" to 200L,
            "com.app.removed" to 300L
        )
        val current = listOf(
            sampleUpdate("com.app.stillpending", "Pending", versionCode = 100L),
            sampleUpdate("com.app.fresh", "Fresh", versionCode = 50L)
        )

        val pruned = UpdateNotificationEngine.pruneNotifiedVersions(previous, current)
        assertEquals(mapOf("com.app.stillpending" to 100L), pruned)
        assertTrue(UpdateNotificationEngine.pruneNotifiedVersions(previous, emptyList()).isEmpty())
    }

    @Test
    fun formatNotificationCopyCoversEmptySinglePairTripleAndMultiCountFormats() {
        assertNull(UpdateNotificationEngine.formatNotificationCopy(emptyList()))

        val one = UpdateNotificationEngine.formatNotificationCopy(
            listOf(
                sampleUpdate(
                    pkg = "com.spotify.music",
                    title = "Spotify",
                    versionName = "8.9.40",
                    sizeFormatted = "45.2 MB",
                    versionCode = 123L
                )
            )
        )
        assertNotNull(one)
        assertEquals("Update Available: Spotify", one!!.title)
        assertEquals("Version 8.9.40 is ready (45.2 MB)", one.body)
        assertFalse(one.isGrouped)
        assertEquals("com.spotify.music", one.leadPackageName)

        val two = UpdateNotificationEngine.formatNotificationCopy(
            listOf(
                sampleUpdate("com.instagram.android", "Instagram", versionCode = 10L),
                sampleUpdate("com.spotify.music", "Spotify", versionCode = 20L)
            )
        )
        assertNotNull(two)
        assertEquals("2 App Updates Available", two!!.title)
        assertEquals("Instagram and Spotify have updates ready.", two.body)
        assertTrue(two.isGrouped)

        val three = UpdateNotificationEngine.formatNotificationCopy(
            listOf(
                sampleUpdate("com.discord", "Discord", versionCode = 10L),
                sampleUpdate("com.instagram.android", "Instagram", versionCode = 20L),
                sampleUpdate("com.spotify.music", "Spotify", versionCode = 30L)
            )
        )
        assertNotNull(three)
        assertEquals("3 App Updates Available", three!!.title)
        assertEquals(
            "Discord, Instagram, and 1 more installed app have updates ready.",
            three.body
        )

        val five = UpdateNotificationEngine.formatNotificationCopy(
            listOf(
                sampleUpdate("com.one", "Alpha", versionCode = 1L),
                sampleUpdate("com.two", "Beta", versionCode = 2L),
                sampleUpdate("com.three", "Gamma", versionCode = 3L),
                sampleUpdate("com.four", "Delta", versionCode = 4L),
                sampleUpdate("com.five", "Epsilon", versionCode = 5L)
            )
        )
        assertNotNull(five)
        assertEquals("5 App Updates Available", five!!.title)
        assertEquals(
            "Alpha, Beta, and 3 more installed apps have updates ready.",
            five.body
        )
    }

    @Test
    fun evaluateAndNotifyWithPrefsDeduplicatesPrunesAndHonorsGates() = runBlocking {
        val prefs = InMemoryPrefs()
        val postedCopies = mutableListOf<UpdateNotificationCopy>()
        var cancelledCount = 0

        val appA = sampleUpdate("com.example.a", "Alpha", versionCode = 100L)
        val appB = sampleUpdate("com.example.b", "Beta", versionCode = 200L)

        // Disabled setting skips notification without marking versions as notified.
        assertFalse(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appA),
                enabled = false,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertTrue(postedCopies.isEmpty())
        assertTrue(UpdateNotificationEngine.loadNotifiedVersions(prefs).isEmpty())

        // Denied POST_NOTIFICATIONS skips without marking notified.
        assertFalse(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appA),
                enabled = true,
                permissionGranted = false,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertTrue(postedCopies.isEmpty())
        assertTrue(UpdateNotificationEngine.loadNotifiedVersions(prefs).isEmpty())

        // Enabled + permitted posts single notification and records versionCode.
        assertTrue(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appA),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(1, postedCopies.size)
        assertEquals("Update Available: Alpha", postedCopies[0].title)
        assertEquals(mapOf("com.example.a" to 100L), UpdateNotificationEngine.loadNotifiedVersions(prefs))

        // Repeating the exact same update set must NOT re-notify.
        assertFalse(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appA),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(1, postedCopies.size)

        // Discovering a second unnotified app posts one grouped summary notification.
        assertTrue(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appA, appB),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(2, postedCopies.size)
        assertEquals("2 App Updates Available", postedCopies[1].title)
        assertEquals(
            mapOf("com.example.a" to 100L, "com.example.b" to 200L),
            UpdateNotificationEngine.loadNotifiedVersions(prefs)
        )

        // When user resolves appA, pruning drops appA and does NOT re-notify for appB.
        assertFalse(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appB),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(mapOf("com.example.b" to 200L), UpdateNotificationEngine.loadNotifiedVersions(prefs))

        // Higher versionCode for appB notifies again.
        val appBBumped = sampleUpdate("com.example.b", "Beta", versionName = "2.1.0", versionCode = 201L)
        assertTrue(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = listOf(appBBumped),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(3, postedCopies.size)
        assertEquals(mapOf("com.example.b" to 201L), UpdateNotificationEngine.loadNotifiedVersions(prefs))

        // When all updates resolve, clears persisted versions and cancels notification.
        assertFalse(
            UpdateNotificationEngine.evaluateAndNotifyWithPrefs(
                prefs = prefs,
                updates = emptyList(),
                enabled = true,
                permissionGranted = true,
                onCancel = { cancelledCount++ },
                onPost = { copy, _ -> postedCopies += copy; true }
            )
        )
        assertEquals(1, cancelledCount)
        assertTrue(UpdateNotificationEngine.loadNotifiedVersions(prefs).isEmpty())
    }

    private fun sampleUpdate(
        pkg: String,
        title: String,
        versionName: String = "2.0.0",
        sizeFormatted: String = "24.0 MB",
        versionCode: Long
    ): AppUpdateItem = AppUpdateItem(
        packageName = pkg,
        title = title,
        iconUrl = null,
        installedVersionName = "1.0.0",
        newVersionName = versionName,
        whatsNew = "Bug fixes",
        sizeFormatted = sizeFormatted,
        playApp = AppInfo(
            packageName = pkg,
            name = title,
            versionName = versionName,
            versionCode = versionCode,
            source = "play",
            isInstalled = true,
            installState = InstallState.UPDATE
        )
    )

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