package com.ios27.appstore

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.RepositoryProvider
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.sync.CatalogSyncScheduler
import com.ios27.appstore.data.updates.StoreSelfUpdateManager
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.notifications.AutoUpdateManager
import com.ios27.appstore.notifications.DownloadCompletionObserver
import com.ios27.appstore.notifications.DownloadNotificationHelper
import com.ios27.appstore.notifications.NotificationChannels
import com.ios27.appstore.notifications.SmartRecommendationScheduler
import com.ios27.appstore.notifications.UpdateNotificationEngine
import com.ios27.appstore.notifications.UpdateNotificationScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Process-wide application entry point.
 *
 * libsu's default shell builder is configured once here so that the root
 * installer (W3) shares a single, predictable shell configuration. The call is
 * deliberately defensive: some build flavors / stripped environments may not
 * ship libsu's native bits, and the installer has its own fallbacks in that
 * case. Nothing here may prevent the UI from starting.
 */
class AppApplication : Application(), ImageLoaderFactory {

    private val imageOkHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", "iOS27AppStore/1.0 (Android; open-source catalog client)")
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .build()
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { imageOkHttpClient }
            .allowHardware(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { coil.Coil.imageLoader(this).memoryCache?.trimMemory(level) }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
    }

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        applicationContextRef = applicationContext
        // Synchronous SharedPreferences read so Frame 1 renders with the saved
        // Light/Dark theme and NavBar config with zero flash.
        runCatching { SettingsRepository.init(applicationContext) }
            .onFailure { error -> android.util.Log.w(TAG, "settings init failed", error) }
        runCatching { IgnoredUpdatesManager.init(applicationContext) }
            .onFailure { error -> android.util.Log.w(TAG, "ignored updates init failed", error) }
        runCatching { NetworkMonitor.init(applicationContext) }
            .onFailure { error -> android.util.Log.w(TAG, "network monitor init failed", error) }
        // Give the installer an explicit Context; its hidden-API reflection
        // fallback is blocked on modern Android, so this is the safe path.
        runCatching { InstallManager.init(applicationContext) }
            .onFailure { error -> android.util.Log.w(TAG, "installer init failed", error) }
        runCatching { NotificationChannels.ensureCreated(applicationContext) }
            .onFailure { error -> android.util.Log.w(TAG, "notification channels init failed", error) }
        SettingsRepository.recommendationSettingListener = { ctx, enabled ->
            SmartRecommendationScheduler.onRecommendationSettingChanged(ctx, enabled)
        }
        SettingsRepository.downloadNotificationSettingListener = { ctx, enabled ->
            DownloadNotificationHelper.onDownloadNotificationsSettingChanged(ctx, enabled)
        }
        SettingsRepository.updateNotificationSettingListener = { ctx, enabled ->
            UpdateNotificationScheduler.onUpdateNotificationSettingChanged(ctx, enabled)
        }
        SettingsRepository.autoUpdateSettingListener = { ctx, enabled ->
            AutoUpdateManager.onAutoUpdateSettingChanged(ctx, enabled)
        }
        SettingsRepository.includeSideloadedUpdatesListener = { ctx, enabled ->
            UpdatesRepository.onIncludeSideloadedChanged(ctx, enabled)
        }
        SettingsRepository.downloadNetworkModeListener = { ctx, mode ->
            AutoUpdateManager.onDownloadNetworkModeChanged(ctx, mode)
        }
        UpdatesRepository.onUpdatesDiscoveredListener = { ctx, updates ->
            startupScope.launch {
                runCatching { UpdateNotificationEngine.evaluateAndNotify(ctx, updates) }
                    .onFailure { error -> android.util.Log.w(TAG, "update notification eval failed", error) }
            }
        }
        runCatching { DownloadCompletionObserver.start(applicationContext, startupScope) }
            .onFailure { error -> android.util.Log.w(TAG, "download completion observer init failed", error) }
        // Staged cold-start pipeline off main thread so Frame 1..30 paint at 120Hz with zero
        // SQLite/Keystore/binder lock contention.
        startupScope.launch {
            // Frame-1 breather: let MainActivity.onCreate, first frame, and Today disk cache finish.
            delay(350L)

            // Stage 1 (~350ms): lightweight essentials
            runCatching { CurrencyRepository.init(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "currency init failed", error) }
            runCatching { GooglePlayAuthManager.init(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "play auth init failed", error) }
            runCatching { PurchasesRepository.init(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "purchases init failed", error) }
            runCatching { InstalledPackageMonitor.ensureStarted(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "package monitor init failed", error) }
            runCatching { com.ios27.appstore.data.repos.FdroidRepositoryManager.ensureSeeded(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "fdroid seed init failed", error) }
            runCatching { com.ios27.appstore.data.repos.GitHubReleasesRepository.init(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "github repos init failed", error) }

            // Stage 2 (~1.3s): cached updates badge & lightweight syncs
            delay(950L)
            runCatching { UpdatesRepository.ensureStarted(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "updates repo init failed", error) }
            runCatching { CurrencyRepository.refreshIfStale(applicationContext, force = false) }
                .onFailure { error -> android.util.Log.w(TAG, "currency refresh failed", error) }
            runCatching {
                if (GooglePlayAuthManager.currentAuthenticatedSession(applicationContext) != null) {
                    SettingsRepository.syncGooglePlayAvatar(applicationContext)
                }
            }.onFailure { error -> android.util.Log.w(TAG, "avatar sync failed", error) }

            // Stage 3 (~2.5s): installer backend probe (on-demand init still works if tapped earlier)
            delay(1_200L)
            runCatching { InstallerEngine.ensureShellConfigured() }
                .onFailure { error -> android.util.Log.w(TAG, "libsu default builder unavailable", error) }
            runCatching { InstallerEngine.refreshStatusAsync(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "installer env refresh failed", error) }

            // Stage 4 (~7.5s): background schedulers & self-update check
            delay(5_000L)
            runCatching { CatalogSyncScheduler.enqueue(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "catalog sync enqueue failed", error) }
            runCatching { SmartRecommendationScheduler.enqueueIfEnabled(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "smart recommendation enqueue failed", error) }
            runCatching { UpdateNotificationScheduler.enqueueIfEnabled(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "update notification enqueue failed", error) }
            runCatching { AutoUpdateManager.enqueueIfEnabled(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "auto-update enqueue failed", error) }
            runCatching { AutoUpdateManager.triggerCheckAsync(applicationContext, bypassCooldown = false) }
                .onFailure { error -> android.util.Log.w(TAG, "auto-update startup trigger failed", error) }
            runCatching { StoreSelfUpdateManager.cleanupObsoleteUpdateApksAsync(applicationContext) }
                .onFailure { error -> android.util.Log.w(TAG, "store self-update cleanup failed", error) }
            runCatching { StoreSelfUpdateManager.checkForStoreUpdateAsync(applicationContext, manual = false) }
                .onFailure { error -> android.util.Log.w(TAG, "store self-update check failed", error) }
        }
    }

    companion object {
        private const val TAG = "AppApplication"

        @Volatile
        private var applicationContextRef: Context? = null

        /** Process-wide application context. Null only before [onCreate] ran. */
        @JvmStatic
        fun appContext(): Context? = applicationContextRef
    }
}
