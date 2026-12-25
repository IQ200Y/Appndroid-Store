package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.download.DownloadEtaFormatter
import com.ios27.appstore.data.download.DownloadEtaRegistry
import com.ios27.appstore.data.download.DownloadEtaTracker
import com.ios27.appstore.data.settings.AppSettingsState
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import com.ios27.appstore.notifications.DownloadNotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadEtaTest {

    @Test
    fun trackerReturnsNullForUnknownTotalAndWarmupThenComputesSmoothEma() {
        val tracker = DownloadEtaTracker()
        val total = 100_000_000L // 100 MB

        // Unknown total or zero bytes -> null
        assertNull(tracker.update(downloadedBytes = 1_000_000L, totalBytes = 0L, nowMs = 1_000L))
        assertNull(tracker.update(downloadedBytes = 0L, totalBytes = total, nowMs = 1_000L))

        // First progress sample starts warm-up timer
        assertNull(tracker.update(downloadedBytes = 1_000_000L, totalBytes = total, nowMs = 1_000L))

        // At +500ms: EMA initializes (10 MB/s), but still inside 800ms warm-up guard -> null
        assertNull(tracker.update(downloadedBytes = 6_000_000L, totalBytes = total, nowMs = 1_500L))

        // At +1000ms (>= 800ms warm-up): 10 MB/s steady -> remaining 89 MB => 9 sec
        val eta1 = tracker.update(downloadedBytes = 11_000_000L, totalBytes = total, nowMs = 2_000L)
        assertEquals(9L, eta1)

        // Sudden speed drop to 2 MB/s for 500ms: EMA blends 0.25*2 + 0.75*10 = 8 MB/s (no wild spike!)
        // Remaining = 88 MB / 8 MB/s = 11 sec
        val eta2 = tracker.update(downloadedBytes = 12_000_000L, totalBytes = total, nowMs = 2_500L)
        assertEquals(11L, eta2)

        // Completion returns null
        assertNull(tracker.update(downloadedBytes = total, totalBytes = total, nowMs = 3_000L))
    }

    @Test
    fun trackerHidesEtaOn4SecondStallAndResetsOnPauseResume() {
        val tracker = DownloadEtaTracker()
        val total = 50_000_000L

        assertNull(tracker.update(1_000_000L, total, nowMs = 1_000L))
        assertNull(tracker.update(6_000_000L, total, nowMs = 1_500L))
        val eta = tracker.update(11_000_000L, total, nowMs = 2_000L)
        assertNotNull(eta)

        // No new bytes for 3.9s -> still returns ETA
        assertNotNull(tracker.update(11_000_000L, total, nowMs = 5_900L))

        // At 4.0s stall -> hides ETA cleanly
        assertNull(tracker.update(11_000_000L, total, nowMs = 6_000L))

        // Pause -> reset() requires fresh warm-up on resume
        tracker.reset()
        assertNull(tracker.update(11_000_000L, total, nowMs = 10_000L))
        assertNull(tracker.update(16_000_000L, total, nowMs = 10_500L))
        assertNotNull(tracker.update(21_000_000L, total, nowMs = 11_000L))
    }

    @Test
    fun trackerHidesEtaOver24Hours() {
        val tracker = DownloadEtaTracker()
        val hugeTotal = 10_000_000_000L // 10 GB

        assertNull(tracker.update(1_000L, hugeTotal, nowMs = 1_000L))
        assertNull(tracker.update(2_000L, hugeTotal, nowMs = 1_500L))
        // 2 KB/s on 10 GB => > 86,400 seconds -> null
        assertNull(tracker.update(3_000L, hugeTotal, nowMs = 2_000L))
    }

    @Test
    fun registryClearsEtaWhenTransferPausesOrFinishes() {
        DownloadEtaRegistry.reset()
        val pkg = "com.example.eta"
        val total = 50_000_000L

        DownloadEtaRegistry.onProgressSnapshot(
            mapOf(pkg to InstallProgress(pkg, InstallPhase.DOWNLOADING, 0.02f, bytesDownloaded = 1_000_000L, totalBytes = total)),
            nowMs = 1_000L
        )
        DownloadEtaRegistry.onProgressSnapshot(
            mapOf(pkg to InstallProgress(pkg, InstallPhase.DOWNLOADING, 0.12f, bytesDownloaded = 6_000_000L, totalBytes = total)),
            nowMs = 1_500L
        )
        DownloadEtaRegistry.onProgressSnapshot(
            mapOf(pkg to InstallProgress(pkg, InstallPhase.DOWNLOADING, 0.22f, bytesDownloaded = 11_000_000L, totalBytes = total)),
            nowMs = 2_000L
        )
        assertNotNull(DownloadEtaRegistry.etaByPackage.value[pkg])

        // Pausing immediately clears ETA
        DownloadEtaRegistry.onProgressSnapshot(
            mapOf(pkg to InstallProgress(pkg, InstallPhase.PAUSED, 0.22f, bytesDownloaded = 11_000_000L, totalBytes = total)),
            nowMs = 2_200L
        )
        assertNull(DownloadEtaRegistry.etaByPackage.value[pkg])
        DownloadEtaRegistry.reset()
    }

    @Test
    fun formatterFormatsAllRangesForDetailedAndCompact() {
        assertEquals("1 sec remaining", DownloadEtaFormatter.formatDetailedFallback(0L))
        assertEquals("45 sec remaining", DownloadEtaFormatter.formatDetailedFallback(45L))
        assertEquals("1 min, 1 sec remaining", DownloadEtaFormatter.formatDetailedFallback(61L))
        assertEquals("2 min remaining", DownloadEtaFormatter.formatDetailedFallback(120L))
        assertEquals("1 hr remaining", DownloadEtaFormatter.formatDetailedFallback(3_600L))
        assertEquals("1 hr, 12 min remaining", DownloadEtaFormatter.formatDetailedFallback(4_320L))

        assertEquals("1s left", DownloadEtaFormatter.formatCompactFallback(0L))
        assertEquals("45s left", DownloadEtaFormatter.formatCompactFallback(45L))
        assertEquals("1m 1s left", DownloadEtaFormatter.formatCompactFallback(61L))
        assertEquals("2m left", DownloadEtaFormatter.formatCompactFallback(120L))
        assertEquals("1h left", DownloadEtaFormatter.formatCompactFallback(3_600L))
        assertEquals("1h 12m left", DownloadEtaFormatter.formatCompactFallback(4_320L))
    }

    @Test
    fun notificationFormatProgressTextAppendsCompactEtaWhenDownloading() {
        val mb = 1024L * 1024L
        val downloading = InstallProgress(
            packageName = "com.spotify.music",
            phase = InstallPhase.DOWNLOADING,
            progress = 0.50f,
            bytesDownloaded = 50L * mb,
            totalBytes = 100L * mb
        )
        assertEquals(
            "Downloading · 50% (50.0 / 100.0 MB) · 1m 24s left",
            DownloadNotificationHelper.formatProgressText(downloading, context = null, etaSeconds = 84L)
        )
        assertEquals(
            "Downloading · 50% (50.0 / 100.0 MB)",
            DownloadNotificationHelper.formatProgressText(downloading, context = null, etaSeconds = null)
        )
    }

    @Test
    fun settingsShowDownloadTimeRemainingDefaultsFalseAndPersists() {
        assertFalse(AppSettingsState().showDownloadTimeRemaining)

        val fakePrefs = InMemorySharedPreferences()
        val original = SettingsRepository.settings.value.showDownloadTimeRemaining
        try {
            SettingsRepository.setShowDownloadTimeRemainingInPrefs(fakePrefs, true)
            assertTrue(SettingsRepository.settings.value.showDownloadTimeRemaining)
            assertTrue(fakePrefs.getBoolean("show_download_time_remaining", false))

            SettingsRepository.setShowDownloadTimeRemainingInPrefs(fakePrefs, false)
            assertFalse(SettingsRepository.settings.value.showDownloadTimeRemaining)
            assertFalse(fakePrefs.getBoolean("show_download_time_remaining", true))
        } finally {
            SettingsRepository.setShowDownloadTimeRemainingInPrefs(fakePrefs, original)
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            map[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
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
