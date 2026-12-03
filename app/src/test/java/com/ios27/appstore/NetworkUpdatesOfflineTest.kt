package com.ios27.appstore

import android.content.SharedPreferences
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.network.ActiveNetworkTransport
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.network.ValidNetworkTracker
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.DownloadActionState
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.NetworkPolicyVerdict
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NetworkUpdatesOfflineTest {

    @Before
    fun setUp() {
        NetworkMonitor.resetForTesting()
        SettingsRepository.resetForTesting()
        UpdatesRepository.resetForTesting()
        InstallManager.resetForTesting()
    }

    @After
    fun tearDown() {
        NetworkMonitor.resetForTesting()
        SettingsRepository.resetForTesting()
        UpdatesRepository.resetForTesting()
        InstallManager.resetForTesting()
    }

    @Test
    fun networkMonitorEvaluateTransportHandlesPrivateDnsAndAllTransports() {
        // Private-DNS / AdGuard DNS omits VALIDATED; INTERNET + WIFI must still be online/WIFI.
        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = true,
                hasInternetCapability = true,
                hasWifi = true,
                hasEthernet = false,
                hasCellular = false,
                hasVpn = false
            )
        )
        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = true,
                hasInternetCapability = true,
                hasWifi = false,
                hasEthernet = true,
                hasCellular = false,
                hasVpn = false
            )
        )
        assertEquals(
            true to ActiveNetworkTransport.CELLULAR,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = true,
                hasInternetCapability = true,
                hasWifi = false,
                hasEthernet = false,
                hasCellular = true,
                hasVpn = false
            )
        )
        assertEquals(
            true to ActiveNetworkTransport.OTHER,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = true,
                hasInternetCapability = true,
                hasWifi = false,
                hasEthernet = false,
                hasCellular = false,
                hasVpn = true
            )
        )
        assertEquals(
            false to ActiveNetworkTransport.NONE,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = false,
                hasInternetCapability = true,
                hasWifi = true,
                hasEthernet = false,
                hasCellular = false,
                hasVpn = false
            )
        )
        assertEquals(
            false to ActiveNetworkTransport.NONE,
            NetworkMonitor.evaluateTransport(
                hasActiveNetwork = true,
                hasInternetCapability = false,
                hasWifi = true,
                hasEthernet = false,
                hasCellular = false,
                hasVpn = false
            )
        )
    }

    @Test
    fun evaluateDownloadNetworkPolicyCoversAllModesAndTransports() {
        for (mode in DownloadNetworkMode.entries) {
            assertEquals(
                NetworkPolicyVerdict.OFFLINE,
                InstallManager.evaluateDownloadNetworkPolicy(mode, isOnline = false, ActiveNetworkTransport.WIFI)
            )
            assertEquals(
                NetworkPolicyVerdict.OFFLINE,
                InstallManager.evaluateDownloadNetworkPolicy(mode, isOnline = true, ActiveNetworkTransport.NONE)
            )
        }

        // ANY_NETWORK allows every online transport
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.ANY_NETWORK, true, ActiveNetworkTransport.WIFI)
        )
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.ANY_NETWORK, true, ActiveNetworkTransport.CELLULAR)
        )
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.ANY_NETWORK, true, ActiveNetworkTransport.OTHER)
        )

        // WIFI_ONLY blocks CELLULAR only
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.WIFI_ONLY, true, ActiveNetworkTransport.WIFI)
        )
        assertEquals(
            NetworkPolicyVerdict.BLOCKED_WIFI_ONLY_ON_MOBILE,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.WIFI_ONLY, true, ActiveNetworkTransport.CELLULAR)
        )
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.WIFI_ONLY, true, ActiveNetworkTransport.OTHER)
        )

        // MOBILE_DATA_ONLY blocks WIFI only
        assertEquals(
            NetworkPolicyVerdict.BLOCKED_MOBILE_ONLY_ON_WIFI,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.MOBILE_DATA_ONLY, true, ActiveNetworkTransport.WIFI)
        )
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.MOBILE_DATA_ONLY, true, ActiveNetworkTransport.CELLULAR)
        )
        assertEquals(
            NetworkPolicyVerdict.ALLOWED,
            InstallManager.evaluateDownloadNetworkPolicy(DownloadNetworkMode.MOBILE_DATA_ONLY, true, ActiveNetworkTransport.OTHER)
        )
    }

    @Test
    fun settingsRepositoryPersistsAndRestoresDownloadNetworkMode() {
        val prefs = InMemoryTestPrefs()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(DownloadNetworkMode.ANY_NETWORK, SettingsRepository.settings.value.downloadNetworkMode)
        assertEquals(DownloadNetworkMode.ANY_NETWORK, SettingsRepository.downloadNetworkModeFlow.value)

        SettingsRepository.setDownloadNetworkModeInPrefs(prefs, DownloadNetworkMode.WIFI_ONLY)
        assertEquals(DownloadNetworkMode.WIFI_ONLY, SettingsRepository.settings.value.downloadNetworkMode)
        assertEquals(DownloadNetworkMode.WIFI_ONLY, SettingsRepository.downloadNetworkModeFlow.value)

        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(DownloadNetworkMode.WIFI_ONLY, SettingsRepository.settings.value.downloadNetworkMode)

        SettingsRepository.setDownloadNetworkModeInPrefs(prefs, DownloadNetworkMode.MOBILE_DATA_ONLY)
        SettingsRepository.resetForTesting()
        SettingsRepository.hydrateFromPreferences(prefs, systemDark = false)
        assertEquals(DownloadNetworkMode.MOBILE_DATA_ONLY, SettingsRepository.settings.value.downloadNetworkMode)
    }

    @Test
    fun updatesRepositoryTracksAndPrunesGlobalUpdatePackages() {
        val remote = AppInfo(
            packageName = "com.example.chat",
            name = "Chat App",
            versionName = "2.0.0",
            versionCode = 200L,
            installState = InstallState.OPEN,
            isInstalled = true
        )

        // Installed v150 < store v200 -> added to availableUpdatePackages & availableUpdates
        UpdatesRepository.applyObservedRemoteAppVersion(
            remoteApp = remote,
            installedVersionCode = 150L,
            installedVersionName = "1.5.0"
        )
        assertTrue("com.example.chat" in UpdatesRepository.availableUpdatePackages.value)
        assertTrue(UpdatesRepository.hasAvailableUpdates.value)
        assertEquals(200L, UpdatesRepository.availableUpdates.value.single().playApp.versionCode)

        // Same version now installed (post-update) -> pruned immediately
        UpdatesRepository.applyObservedRemoteAppVersion(
            remoteApp = remote,
            installedVersionCode = 200L,
            installedVersionName = "2.0.0"
        )
        assertFalse("com.example.chat" in UpdatesRepository.availableUpdatePackages.value)
        assertFalse(UpdatesRepository.hasAvailableUpdates.value)

        // Re-add then uninstall -> pruned immediately
        UpdatesRepository.applyObservedRemoteAppVersion(
            remoteApp = remote,
            installedVersionCode = 150L,
            installedVersionName = "1.5.0"
        )
        assertTrue("com.example.chat" in UpdatesRepository.availableUpdatePackages.value)
        UpdatesRepository.applyObservedRemoteAppVersion(
            remoteApp = remote,
            installedVersionCode = null
        )
        assertFalse("com.example.chat" in UpdatesRepository.availableUpdatePackages.value)

        // Action state resolves UPDATE when known even on OPEN-tagged AppInfo
        val actionState = InstallerEngine.resolveDownloadActionState(
            packageName = "com.example.chat",
            isInstalled = true,
            hasUpdate = true
        )
        assertEquals(DownloadActionState.UpdateAvailable, actionState)
    }

    @Test
    fun validNetworkTrackerImmediatelyDropsOfflineOnMidSessionDisconnect() {
        val tracker = ValidNetworkTracker<String>()
        assertEquals(false to ActiveNetworkTransport.NONE, tracker.snapshot())

        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            tracker.onNetworkUpdated("wifi", ActiveNetworkTransport.WIFI)
        )
        // Losing the active network must immediately transition offline even without re-querying activeNetwork.
        assertEquals(
            false to ActiveNetworkTransport.NONE,
            tracker.onNetworkLost("wifi")
        )
    }

    @Test
    fun validNetworkTrackerPreservesOnlineStateDuringWifiToCellularHandoff() {
        val tracker = ValidNetworkTracker<String>()
        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            tracker.onNetworkUpdated("wifi", ActiveNetworkTransport.WIFI)
        )
        // Both active -> WIFI takes precedence over CELLULAR.
        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            tracker.onNetworkUpdated("cell", ActiveNetworkTransport.CELLULAR)
        )
        // Losing Wi-Fi while cellular remains up keeps online=true on CELLULAR without offline flicker.
        assertEquals(
            true to ActiveNetworkTransport.CELLULAR,
            tracker.onNetworkLost("wifi")
        )
        // Losing the last remaining physical transport transitions immediately to offline.
        assertEquals(
            false to ActiveNetworkTransport.NONE,
            tracker.onNetworkLost("cell")
        )
    }

    @Test
    fun validNetworkTrackerRemovesNetworkWhenInternetCapabilityDrops() {
        val tracker = ValidNetworkTracker<String>()
        assertEquals(
            true to ActiveNetworkTransport.WIFI,
            tracker.onNetworkUpdated("wifi", ActiveNetworkTransport.WIFI)
        )
        assertEquals(
            false to ActiveNetworkTransport.NONE,
            tracker.onNetworkUpdated("wifi", ActiveNetworkTransport.NONE)
        )
    }

    private class InMemoryTestPrefs : SharedPreferences {
        private val map = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            @Suppress("UNCHECKED_CAST")
            return (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        }
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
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
            override fun remove(key: String?) = apply { if (key != null) pending[key] = REMOVE }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                pending.forEach { (k, v) -> if (v === REMOVE) map.remove(k) else map[k] = v }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        private companion object { val REMOVE = Any() }
    }
}
