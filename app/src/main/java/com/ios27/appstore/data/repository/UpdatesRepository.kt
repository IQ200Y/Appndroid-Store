package com.ios27.appstore.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.ItemFields
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.remote.play.PlayClientProvider
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

enum class UpdateOriginWarning {
    NONE,
    SIDELOADED_MAYBE_MODDED,
    CONFIRMED_MODDED
}

@Immutable
data class AppUpdateItem(
    val packageName: String,
    val title: String,
    val iconUrl: String?,
    val installedVersionName: String,
    val newVersionName: String,
    val whatsNew: String,
    val sizeFormatted: String,
    val playApp: AppInfo,
    val originWarning: UpdateOriginWarning = UpdateOriginWarning.NONE
)

/**
 * Tracks real Google Play (and optional non-Play/F-Droid catalog) app updates by
 * comparing installed package `versionCode`s against live remote versions, with
 * disk caching (`filesDir/cache/available_updates_v1.json`) and instant post-install pruning.
 */
object UpdatesRepository {
    private const val TAG = "UpdatesRepository"
    private const val CACHE_DIR = "cache"
    private const val CACHE_FILE = "available_updates_v1.json"
    private const val AUTO_CHECK_DELAY_MS = 7_000L
    private const val CHECK_THROTTLE_MS = 10L * 60L * 1000L
    private const val PLAY_BULK_CHUNK_SIZE = 25
    private const val PLAY_BULK_CONCURRENCY = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val checkInFlight = AtomicBoolean(false)

    @Volatile
    private var lastCheckCompletedAtMs: Long = 0L

    @Volatile
    private var activeCheckJob: Job? = null

    @Volatile
    var onUpdatesDiscoveredListener: ((Context, List<AppUpdateItem>) -> Unit)? = null

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var rawDiscoveredUpdates: List<AppUpdateItem> = emptyList()
    private val nonAdvancingPlayTargets = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val _availableUpdates = MutableStateFlow<List<AppUpdateItem>>(emptyList())
    val availableUpdates: StateFlow<List<AppUpdateItem>> = _availableUpdates.asStateFlow()

    private val _availableUpdatePackages = MutableStateFlow<Set<String>>(emptySet())
    val availableUpdatePackages: StateFlow<Set<String>> = _availableUpdatePackages.asStateFlow()

    private val _hasAvailableUpdates = MutableStateFlow(false)
    val hasAvailableUpdates: StateFlow<Boolean> = _hasAvailableUpdates.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private fun publishUpdates(items: List<AppUpdateItem>, updateRaw: Boolean = true) {
        if (updateRaw) {
            rawDiscoveredUpdates = items
        }
        val filtered = applyUserFilters(items)
        _availableUpdates.value = filtered
        _availableUpdatePackages.value = filtered.mapTo(HashSet(filtered.size)) { it.packageName }
        _hasAvailableUpdates.value = filtered.isNotEmpty()
        if (filtered.isNotEmpty()) {
            InstallManager.clearStaleSuccessForPackages(filtered.map { it.packageName })
        }
    }

    private fun applyUserFilters(items: List<AppUpdateItem>): List<AppUpdateItem> {
        if (items.isEmpty()) return emptyList()
        val ignored = IgnoredUpdatesManager.ignoredPackages.value
        val skippedMap = IgnoredUpdatesManager.skippedByPackage.value
        val includeSideloaded = SettingsRepository.settings.value.includeSideloadedUpdates
        val ctx = appContextRef
        val installedByPkg = InstalledAppsRepository.installedApps.value.associateBy { it.packageName }
        val ownPackage = ctx?.packageName.orEmpty()
        val onMain = runCatching {
            android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        }.getOrDefault(false)
        val storeManaged = if (ctx != null && !onMain) {
            InstallSourceTracker.getStoreManagedPackages(ctx)
        } else {
            emptySet()
        }

        val launchableSet = InstalledPackageMonitor.launchablePackages.value
        val monitorLoaded = InstalledPackageMonitor.isLoaded
        val isRealAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
        val ownedPackages = PurchasesRepository.ownedPackages.value
        val archivedDelisted = InstallSourceTracker.archivedDelistedPackages.value

        var needsOffMainRefilter = false
        val filtered = items.filter { item ->
            val pkg = item.packageName
            if (pkg in ignored || pkg in archivedDelisted) return@filter false
            if (!com.ios27.appstore.installer.root.ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                    versionName = item.newVersionName.ifBlank { item.playApp.versionName },
                    apkName = item.playApp.apkName
                )
            ) {
                return@filter false
            }
            if (pkg in skippedMap) {
                val candidateVn = item.newVersionName.ifBlank { item.playApp.versionName }
                if (IgnoredUpdatesManager.isVersionSkipped(pkg, item.playApp.versionCode, candidateVn)) {
                    return@filter false
                } else if (ctx != null) {
                    scope.launch { IgnoredUpdatesManager.unskipVersion(ctx, pkg) }
                }
            }
            if (isUnpurchasedPaidApp(item.playApp, isRealAccount, ownedPackages)) {
                return@filter false
            }
            if (ctx != null && !onMain &&
                !isEligibleInstalledPackageForUpdates(ctx, pkg, storeManaged)
            ) {
                return@filter false
            }
            if (item.playApp.source.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, true) ||
                item.playApp.source.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, true)
            ) {
                return@filter true
            }
            if (ctx != null && !onMain) {
                val trackedLabel = InstallSourceTracker.getProvenance(ctx, pkg)?.sourceLabel.orEmpty()
                if (isOpenSourceChannelLabel(trackedLabel)) {
                    return@filter false
                }
            }
            // Always include launchable installed apps (including OEM/Meta/Samsung/pre-installed apps).
            val isLaunchable = if (monitorLoaded && pkg in launchableSet) {
                true
            } else if (ctx != null && !onMain) {
                runCatching { ctx.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            } else if (onMain && (pkg in installedByPkg || !monitorLoaded)) {
                needsOffMainRefilter = true
                true
            } else {
                false
            }
            if (isLaunchable) return@filter true
            if (includeSideloaded || ctx == null) return@filter true
            val cachedInstalled = installedByPkg[pkg]
            val installer = if (cachedInstalled != null) {
                cachedInstalled.authoritativeInstallerPackage
            } else if (!onMain) {
                InstallSourceFilter.resolveAuthoritativeInstaller(
                    pm = ctx.packageManager,
                    ownPackage = ownPackage,
                    packageName = pkg,
                    storeManagedPackages = storeManaged
                )
            } else {
                // Avoid blocking Main thread with PackageManager IPC when scanning hasn't populated cache yet.
                needsOffMainRefilter = true
                return@filter true
            }
            InstallSourceFilter.isInstallerAllowed(
                authoritativeInstaller = installer,
                ownPackage = ownPackage,
                includeSideloaded = false
            )
        }
        if (needsOffMainRefilter && onMain && ctx != null) {
            scope.launch {
                publishUpdates(rawDiscoveredUpdates, updateRaw = false)
            }
        }
        return filtered
    }

    /** True when [source] is Google Play and a real signed-in Google account is active. */
    fun isSignedInPlaySource(source: String?): Boolean =
        source.equals("play", ignoreCase = true) &&
            GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn

    /**
     * Anti-loop guard: returns true if a Play update to [remoteVersionCode] already completed
     * without advancing the installed `versionCode` (e.g. Play delivered an older/same build).
     * Automatically clears suppression when a strictly newer `remoteVersionCode` appears.
     */
    fun isSuppressedByAntiLoop(packageName: String, remoteVersionCode: Long): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || remoteVersionCode <= 0L) return false
        val suppressedTarget = nonAdvancingPlayTargets[pkg] ?: return false
        if (remoteVersionCode > suppressedTarget) {
            nonAdvancingPlayTargets.remove(pkg, suppressedTarget)
            return false
        }
        return true
    }

    /**
     * Records a non-advancing Play install for [packageName] at [expectedRemoteVersionCode]
     * and immediately prunes it from [availableUpdates] to prevent infinite UPDATE loops.
     */
    fun recordNonAdvancingPlayInstall(packageName: String, expectedRemoteVersionCode: Long) {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || expectedRemoteVersionCode <= 0L) return
        nonAdvancingPlayTargets[pkg] = expectedRemoteVersionCode
        val current = rawDiscoveredUpdates
        val pruned = current.filterNot { item ->
            item.packageName == pkg &&
                item.playApp.source.equals("play", ignoreCase = true) &&
                item.playApp.versionCode <= expectedRemoteVersionCode
        }
        if (pruned.size != current.size) {
            publishUpdates(pruned)
            appContextRef?.let { saveCacheToDisk(it, pruned) }
        }
    }

    fun clearAntiLoopForPackage(packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isNotEmpty()) {
            nonAdvancingPlayTargets.remove(pkg)
        }
    }

    /** Refreshes the published list immediately from [rawDiscoveredUpdates] after filter changes. */
    fun reapplyFilters(context: Context? = null) {
        context?.applicationContext?.let { appContextRef = it }
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
    }

    /** Adds [packageName] to the per-app Ignored Updates blacklist and removes it immediately. */
    fun ignoreUpdate(
        context: Context,
        packageName: String,
        title: String = packageName,
        iconUrl: String? = null
    ) {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.ignore(appContext, packageName, title, iconUrl)
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
    }

    /** Removes [packageName] from the Ignored Updates blacklist and restores it if still eligible. */
    fun unignoreUpdate(context: Context, packageName: String) {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.unignore(appContext, packageName)
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
    }

    /** Skips ONLY the currently advertised version of [item] and hides it until a newer release arrives. */
    fun skipUpdateVersion(context: Context, item: AppUpdateItem) {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.skipVersion(
            context = appContext,
            packageName = item.packageName,
            versionCode = item.playApp.versionCode,
            versionName = item.newVersionName.ifBlank { item.playApp.versionName },
            title = item.title,
            iconUrl = item.iconUrl ?: item.playApp.iconUrl
        )
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
    }

    /** Clears any skipped-version entry for [packageName] and restores it if still eligible. */
    fun unskipUpdateVersion(context: Context, packageName: String) {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.unskipVersion(appContext, packageName)
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
    }

    /** Called when "Include Sideloaded & Third-Party Apps" is toggled in Settings. */
    fun onIncludeSideloadedChanged(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        appContextRef = appContext
        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
        if (NetworkMonitor.isOnline.value) {
            checkForUpdates(appContext, force = true)
        }
    }

    /**
     * Hydrates cached updates immediately off-main, observes installed package & install
     * completion events for instant pruning, and schedules a throttled background Play check.
     */
    fun ensureStarted(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.init(appContext)
        SettingsRepository.init(appContext)
        InstallSourceTracker.hydrateVersionHistory(appContext)
        InstallSourceTracker.hydrateArchivedAndRegional(appContext)
        if (!started.compareAndSet(false, true)) return

        scope.launch {
            delay(2_000L)
            InstalledAppsRepository.ensureStarted(appContext)
        }

        scope.launch {
            IgnoredUpdatesManager.ignoredPackages
                .drop(1)
                .distinctUntilChanged()
                .collect {
                    publishUpdates(rawDiscoveredUpdates, updateRaw = false)
                }
        }

        scope.launch {
            IgnoredUpdatesManager.skippedByPackage
                .drop(1)
                .distinctUntilChanged()
                .collect {
                    publishUpdates(rawDiscoveredUpdates, updateRaw = false)
                }
        }

        scope.launch {
            SettingsRepository.includeSideloadedUpdatesFlow
                .drop(1)
                .distinctUntilChanged()
                .collect {
                    publishUpdates(rawDiscoveredUpdates, updateRaw = false)
                }
        }

        scope.launch {
            val cached = loadCacheFromDisk(appContext)
            if (cached.isNotEmpty()) {
                val liveInfo = currentLiveInstalledInfo(appContext)
                val pruned = if (liveInfo.isNotEmpty()) {
                    pruneResolvedUpdatesWithNames(cached, liveInfo)
                } else {
                    cached
                }
                publishUpdates(pruned)
                if (pruned.size != cached.size) {
                    saveCacheToDisk(appContext, pruned)
                }
            }
        }

        scope.launch {
            delay(AUTO_CHECK_DELAY_MS)
            if (NetworkMonitor.isOnline.value && !BatterySaverManager.state.value.isActive) {
                checkForUpdates(appContext, force = false)
            }
        }

        scope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online && lastCheckCompletedAtMs == 0L && !BatterySaverManager.state.value.isActive) {
                        checkForUpdates(appContext, force = false)
                    }
                }
        }

        scope.launch {
            InstalledPackageMonitor.installedVersions
                .drop(1)
                .collect { installedVersions ->
                    if (installedVersions.isEmpty() && !InstalledPackageMonitor.isLoaded) return@collect
                    if (InstalledPackageMonitor.isLoaded) {
                        InstallSourceTracker.pruneUninstalledVersionHistoryPackages(
                            appContext,
                            installedVersions.keys
                        )
                        InstallSourceTracker.pruneUninstalledArchiveClassifications(
                            appContext,
                            installedVersions.keys
                        )
                        val activeSkipped = IgnoredUpdatesManager.skippedByPackage.value
                        if (activeSkipped.isNotEmpty()) {
                            for ((pkg, skippedEntry) in activeSkipped) {
                                val installedVc = installedVersions[pkg]
                                if (installedVc == null ||
                                    (skippedEntry.skippedVersionCode > 0L && installedVc >= skippedEntry.skippedVersionCode)
                                ) {
                                    IgnoredUpdatesManager.unskipVersion(appContext, pkg)
                                }
                            }
                        }
                    }
                    val currentRaw = rawDiscoveredUpdates
                    if (currentRaw.isEmpty()) return@collect
                    val pruned = pruneResolvedUpdates(currentRaw, installedVersions)
                    if (pruned != currentRaw) {
                        publishUpdates(pruned)
                        saveCacheToDisk(appContext, pruned)
                        if (_availableUpdates.value.isEmpty()) {
                            runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                        }
                    }
                }
        }

        scope.launch {
            InstalledAppsRepository.installedApps.collect { apps ->
                if (apps.isEmpty() && !InstalledAppsRepository.hasCompletedInitialScan) return@collect
                val currentRaw = rawDiscoveredUpdates
                if (currentRaw.isEmpty()) return@collect
                val installedInfo = apps.associate { it.packageName to (it.versionCode to it.versionName) }
                val pruned = pruneResolvedUpdatesWithNames(currentRaw, installedInfo)
                if (pruned != currentRaw) {
                    publishUpdates(pruned)
                    saveCacheToDisk(appContext, pruned)
                    if (_availableUpdates.value.isEmpty()) {
                        runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                    }
                } else {
                    // Re-apply install source filter once scan populates authoritative installers
                    publishUpdates(currentRaw, updateRaw = false)
                }
            }
        }

        scope.launch {
            GooglePlayAuthManager.accountChangeVersion
                .drop(1)
                .collect {
                    nonAdvancingPlayTargets.clear()
                    if (GooglePlayAuthManager.authState.value !is PlayAuthState.SignedIn) {
                        publishUpdates(rawDiscoveredUpdates, updateRaw = false)
                    }
                    checkForUpdates(appContext, force = true)
                }
        }

        scope.launch {
            InstallManager.progress
                .filter { it.phase == InstallPhase.SUCCESS && it.packageName.isNotBlank() }
                .collect { prog ->
                    val installedCode = queryInstalledVersionCode(appContext, prog.packageName)
                    val installedName = queryInstalledVersionName(appContext, prog.packageName) ?: ""
                    val currentRaw = rawDiscoveredUpdates
                    val matchingPlayUpdate = currentRaw.firstOrNull {
                        it.packageName == prog.packageName &&
                            it.playApp.source.equals("play", ignoreCase = true)
                    }
                    if (matchingPlayUpdate != null &&
                        installedCode != null &&
                        matchingPlayUpdate.playApp.versionCode > 0L &&
                        installedCode < matchingPlayUpdate.playApp.versionCode
                    ) {
                        recordNonAdvancingPlayInstall(prog.packageName, matchingPlayUpdate.playApp.versionCode)
                    }
                    val postAntiLoopRaw = rawDiscoveredUpdates
                    if (postAntiLoopRaw.any { it.packageName == prog.packageName }) {
                        val fullInfo = currentLiveInstalledInfo(appContext)
                        val pruned = if (fullInfo.isNotEmpty()) {
                            val merged = if (installedCode != null) {
                                fullInfo + (prog.packageName to (installedCode to installedName))
                            } else {
                                fullInfo - prog.packageName
                            }
                            pruneResolvedUpdatesWithNames(postAntiLoopRaw, merged)
                        } else {
                            postAntiLoopRaw.filterNot { item ->
                                item.packageName == prog.packageName &&
                                    (installedCode == null || !isEligibleVersionUpdate(
                                        installedVersionCode = installedCode,
                                        installedVersionName = installedName,
                                        remoteVersionCode = item.playApp.versionCode,
                                        remoteVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                                        allowLowerSemVerOnHigherVersionCode = item.playApp.source.equals("play", ignoreCase = true),
                                        allowSameVersionNameOnHigherVersionCode = isSignedInPlaySource(item.playApp.source),
                                        packageName = item.packageName
                                    ))
                            }
                        }
                        if (pruned != postAntiLoopRaw) {
                            publishUpdates(pruned)
                            saveCacheToDisk(appContext, pruned)
                            if (_availableUpdates.value.isEmpty()) {
                                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                            }
                        }
                    }
                    InstalledAppsRepository.refreshInstalledApps(appContext)
                    if (prog.packageName in InstallSourceTracker.versionHistoryPackages.value) {
                        InstalledAppsRepository.scanInstalledAppsBlocking(appContext)
                        checkForUpdates(appContext, force = true)
                    }
                }
        }
    }

    /**
     * Queries Google Play (and optional non-Play/F-Droid catalog) off the main thread for
     * packages whose real remote `versionCode` exceeds the locally installed `versionCode`.
     */
    fun checkForUpdates(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        if (!NetworkMonitor.isOnline.value) return
        if (!force && (System.currentTimeMillis() - lastCheckCompletedAtMs) < CHECK_THROTTLE_MS) {
            return
        }
        if (!checkInFlight.compareAndSet(false, true)) return
        activeCheckJob = launchUpdateCheck(appContext, force)
    }

    /**
     * Suspends until a live or already in-flight update check completes and returns the
     * resolved [AppUpdateItem] list. Used by background workers such as `UpdateNotificationWorker`.
     */
    suspend fun checkForUpdatesAndAwait(
        context: Context,
        force: Boolean = false
    ): List<AppUpdateItem> {
        val appContext = context.applicationContext
        if (!NetworkMonitor.isOnline.value) {
            return _availableUpdates.value.ifEmpty { loadCachedUpdates(appContext) }
        }
        if (!force && (System.currentTimeMillis() - lastCheckCompletedAtMs) < CHECK_THROTTLE_MS) {
            return _availableUpdates.value.ifEmpty { loadCachedUpdates(appContext) }
        }
        if (checkInFlight.compareAndSet(false, true)) {
            val job = launchUpdateCheck(appContext, force)
            activeCheckJob = job
            job.join()
        } else {
            activeCheckJob?.join()
        }
        return _availableUpdates.value
    }

    /** Loads cached updates from disk and prunes any already-updated or uninstalled packages. */
    fun loadCachedUpdates(context: Context): List<AppUpdateItem> {
        val appContext = context.applicationContext
        appContextRef = appContext
        IgnoredUpdatesManager.init(appContext)
        SettingsRepository.init(appContext)
        val cached = loadCacheFromDisk(appContext)
        if (cached.isEmpty()) return emptyList()
        val liveInfo = currentLiveInstalledInfo(appContext)
        val pruned = if (liveInfo.isNotEmpty()) {
            pruneResolvedUpdatesWithNames(cached, liveInfo)
        } else {
            cached
        }
        if (pruned.size != cached.size) {
            saveCacheToDisk(appContext, pruned)
        }
        return applyUserFilters(pruned)
    }

    /** Resolves an updateable [AppInfo] for [packageName] from memory or cached update metadata. */
    fun findUpdateApp(context: Context, packageName: String): AppInfo? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        _availableUpdates.value.firstOrNull { it.packageName == pkg }?.playApp?.let { return it }
        return loadCachedUpdates(context).firstOrNull { it.packageName == pkg }?.playApp
    }

    /**
     * Synchronizes a live remote [AppInfo] (e.g. from `AppDetailScreen`) into [availableUpdates]
     * and [availableUpdatePackages] immediately when its store `versionCode` exceeds the
     * locally installed version, or prunes it if already up to date / uninstalled.
     */
    fun observeRemoteAppVersion(context: Context, remoteApp: AppInfo) {
        val pkg = remoteApp.packageName.trim()
        if (pkg.isEmpty() || (remoteApp.versionCode <= 0L && remoteApp.versionName.isBlank())) return
        val appContext = context.applicationContext
        appContextRef = appContext
        val installedCode = InstalledPackageMonitor.currentInstalledVersions()?.get(pkg)
            ?: queryInstalledVersionCode(appContext, pkg)
        applyObservedRemoteAppVersion(
            remoteApp = remoteApp,
            installedVersionCode = installedCode,
            installedVersionName = queryInstalledVersionName(appContext, pkg) ?: "",
            persistContext = appContext
        )
    }

    internal fun applyObservedRemoteAppVersion(
        remoteApp: AppInfo,
        installedVersionCode: Long?,
        installedVersionName: String = "",
        persistContext: Context? = null
    ) {
        val pkg = remoteApp.packageName.trim()
        if (pkg.isEmpty() || installedVersionCode == null) return
        if (!com.ios27.appstore.installer.root.ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = remoteApp.versionName,
                apkName = remoteApp.apkName
            )
        ) {
            return
        }
        // Strictly non-destructive: inspecting app details or mirrors must NEVER clear or remove
        // an existing pending update from the global Updates list.
        if (!isEligibleVersionUpdate(
                installedVersionCode = installedVersionCode,
                installedVersionName = installedVersionName,
                remoteVersionCode = remoteApp.versionCode,
                remoteVersionName = remoteApp.versionName,
                allowLowerSemVerOnHigherVersionCode = remoteApp.source.equals("play", ignoreCase = true),
                allowSameVersionNameOnHigherVersionCode = isSignedInPlaySource(remoteApp.source),
                packageName = pkg
            )
        ) {
            return
        }
        val isRealAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
        if (isUnpurchasedPaidApp(remoteApp, isRealAccount, PurchasesRepository.ownedPackages.value)) {
            return
        }

        val current = rawDiscoveredUpdates
        val existing = current.firstOrNull { it.packageName == pkg }
        if (existing != null && existing.playApp.versionCode >= remoteApp.versionCode) {
            return
        }

        val item = AppUpdateItem(
            packageName = pkg,
            title = remoteApp.name.trim().ifBlank { existing?.title ?: pkg },
            iconUrl = remoteApp.iconUrl ?: existing?.iconUrl,
            installedVersionName = installedVersionName.ifBlank { existing?.installedVersionName ?: "" },
            newVersionName = remoteApp.versionName.trim().ifBlank { remoteApp.versionCode.toString() },
            whatsNew = remoteApp.changelog.trim().ifBlank { existing?.whatsNew ?: "" },
            sizeFormatted = if (remoteApp.sizeBytes > 0L) {
                InstalledAppsRepository.formatApkSize(remoteApp.sizeBytes)
            } else {
                existing?.sizeFormatted ?: "Varies"
            },
            playApp = remoteApp.copy(
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        )
        val updated = (current.filterNot { it.packageName == pkg } + item)
            .sortedBy { it.title.lowercase(Locale.ROOT) }
        publishUpdates(updated)
        persistContext?.let { saveCacheToDisk(it, updated) }
    }

    internal fun resetForTesting() {
        activeCheckJob?.cancel()
        activeCheckJob = null
        checkInFlight.set(false)
        started.set(false)
        lastCheckCompletedAtMs = 0L
        _isChecking.value = false
        nonAdvancingPlayTargets.clear()
        rawDiscoveredUpdates = emptyList()
        publishUpdates(emptyList())
    }

    private fun launchUpdateCheck(appContext: Context, force: Boolean): Job = scope.launch {
        _isChecking.value = true
        try {
            val installedApps = if (force) {
                InstalledAppsRepository.scanInstalledAppsBlocking(appContext)
            } else {
                InstalledAppsRepository.installedApps.value
                    .takeIf { it.isNotEmpty() || InstalledAppsRepository.hasCompletedInitialScan }
                    ?: InstalledAppsRepository.scanInstalledAppsBlocking(appContext)
            }

            if (installedApps.isEmpty()) {
                publishUpdates(emptyList())
                saveCacheToDisk(appContext, emptyList())
                lastCheckCompletedAtMs = System.currentTimeMillis()
                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, emptyList()) }
                return@launch
            }

            val installedByPkg = installedApps.associateBy { it.packageName }
            val includeSideloaded = SettingsRepository.settings.value.includeSideloadedUpdates
            val ownPackage = appContext.packageName
            val ignored = IgnoredUpdatesManager.ignoredPackages.value
            val storeManagedPackages = InstallSourceTracker.getStoreManagedPackages(appContext)
            var archivedDelistedPackages = InstallSourceTracker.getArchivedDelistedPackages(appContext)
            var regionalPackages = InstallSourceTracker.getRegionalPackages(appContext)
            val rawVersionHistory = InstallSourceTracker.getVersionHistoryPackages(appContext)
            val overlappingHistory = rawVersionHistory.filter {
                it in archivedDelistedPackages || it in regionalPackages
            }
            if (overlappingHistory.isNotEmpty()) {
                for (pkg in overlappingHistory) {
                    InstallSourceTracker.clearVersionHistoryPackage(appContext, pkg)
                }
            }
            var versionHistoryPackages = rawVersionHistory - archivedDelistedPackages - regionalPackages

            val provenanceByPkg = InstallSourceTracker.getAllProvenance(appContext)
            val openSourceIsolatedFromProvenance = provenanceByPkg.entries
                .asSequence()
                .filter { (_, prov) -> isOpenSourceChannelLabel(prov.sourceLabel) }
                .map { it.key }
                .toSet()

            val fdroidResult = runCatching {
                com.ios27.appstore.data.repos.FdroidRepositoryManager.checkUpdatesForInstalledApps(appContext)
            }.getOrDefault(com.ios27.appstore.data.repos.FdroidUpdateResult(emptyList(), emptySet()))
            val githubResult = runCatching {
                com.ios27.appstore.data.repos.GitHubReleasesRepository.checkUpdatesForInstalledApps(appContext)
            }.getOrDefault(com.ios27.appstore.data.repos.GitHubUpdateResult(emptyList(), emptySet()))
            val sourceIsolatedPackages = fdroidResult.fdroidOwnedPackages +
                githubResult.githubOwnedPackages +
                openSourceIsolatedFromProvenance

            val packageNames = installedApps
                .asSequence()
                .filter { app ->
                    if (app.packageName in ignored ||
                        app.packageName in sourceIsolatedPackages ||
                        app.packageName in archivedDelistedPackages
                    ) {
                        return@filter false
                    }
                    if (!isEligibleInstalledPackageForUpdates(
                            context = appContext,
                            packageName = app.packageName,
                            storeManagedPackages = storeManagedPackages
                        )
                    ) {
                        return@filter false
                    }
                    val hasLaunchIntent = runCatching {
                        appContext.packageManager.getLaunchIntentForPackage(app.packageName) != null
                    }.getOrDefault(false)
                    hasLaunchIntent ||
                        app.packageName in versionHistoryPackages ||
                        InstallSourceFilter.isInstallerAllowed(
                            authoritativeInstaller = app.authoritativeInstallerPackage,
                            ownPackage = ownPackage,
                            includeSideloaded = includeSideloaded
                        )
                }
                .map { it.packageName }
                .toList()

            val thirdPartyMirrorTargets = LinkedHashMap<String, DownloadSourceId>()
            for (pkg in packageNames) {
                val recorded = InstallSourceTracker.toDownloadSourceId(provenanceByPkg[pkg]?.sourceLabel)
                if (recorded == DownloadSourceId.APKPURE ||
                    recorded == DownloadSourceId.APTOIDE ||
                    recorded == DownloadSourceId.UPTODOWN ||
                    recorded == DownloadSourceId.APKCOMBO
                ) {
                    thirdPartyMirrorTargets[pkg] = recorded
                } else if (pkg in regionalPackages) {
                    thirdPartyMirrorTargets[pkg] = DownloadSourceId.APKPURE
                }
            }

            val mirrorCheckResults = if (thirdPartyMirrorTargets.isNotEmpty()) {
                checkThirdPartyMirrorUpdates(thirdPartyMirrorTargets, installedByPkg, regionalPackages)
            } else {
                emptyMap()
            }

            // Fall back to Google Play detection whenever a mirror fails, times out, or reports no update.
            val playQueryPackages = packageNames.filterNot { pkg ->
                mirrorCheckResults[pkg]?.updateItem != null
            }

            var anyPlayChunkSucceeded = false
            val playFoundPackages = HashSet<String>()
            val playUpdatesByPkg = LinkedHashMap<String, AppUpdateItem>()
            val unpurchasedPaidPackages = HashSet<String>()
            val isRealAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
            val ownedPackages = PurchasesRepository.ownedPackages.value
            val noPlayPackagesToCheck = playQueryPackages.isEmpty()
            if (!noPlayPackagesToCheck) {
                val playClientProvider = PlayClientProvider.get(appContext)
                val playGate = Semaphore(PLAY_BULK_CONCURRENCY)
                val chunkResults = coroutineScope {
                    playQueryPackages.chunked(PLAY_BULK_CHUNK_SIZE).map { chunk ->
                        async(Dispatchers.IO) {
                            playGate.withPermit {
                                fetchPlayDetailsChunkResilient(appContext, playClientProvider, chunk)
                            }
                        }
                    }.awaitAll()
                }
                for ((succeeded, remoteApps) in chunkResults) {
                    if (succeeded) anyPlayChunkSucceeded = true
                    for (remote in remoteApps) {
                        val pkg = remote.packageName.trim()
                        if (pkg.isEmpty()) continue
                        playFoundPackages += pkg
                        val installedItem = installedByPkg[pkg] ?: continue
                        val isPaidRemote = !remote.isFree ||
                            (remote.price.trim().isNotEmpty() && !remote.price.trim().equals("Free", ignoreCase = true))
                        if (isPaidRemote && !(isRealAccount && pkg in ownedPackages)) {
                            unpurchasedPaidPackages += pkg
                            continue
                        }
                        if (!isEligibleVersionUpdate(
                                installedVersionCode = installedItem.versionCode,
                                installedVersionName = installedItem.versionName,
                                remoteVersionCode = remote.versionCode,
                                remoteVersionName = remote.versionName,
                                allowLowerSemVerOnHigherVersionCode = true,
                                allowSameVersionNameOnHigherVersionCode = isRealAccount,
                                packageName = pkg
                            )
                        ) {
                            continue
                        }
                        playUpdatesByPkg[pkg] = mapPlayRemoteToUpdateItem(remote, installedItem)
                    }
                }
            }

            val localCatalogUpdates = runCatching {
                RepositoryProvider.repository(appContext).getAvailableUpdates()
            }.getOrDefault(emptyList())

            val mergedByPkg = LinkedHashMap<String, AppUpdateItem>(playUpdatesByPkg)
            for ((pkg, mirrorOutcome) in mirrorCheckResults) {
                val updateItem = mirrorOutcome.updateItem
                if (updateItem != null && pkg !in ignored && pkg !in unpurchasedPaidPackages) {
                    mergedByPkg[pkg] = updateItem
                }
            }

            // One-time legacy hygiene: migrate stale Archive/Delisted and Regional packages
            // that were recorded in `version_history_packages` before archive/regional separation.
            // Genuine Google Play apps intentionally downgraded via Versions stay untouched.
            if (versionHistoryPackages.isNotEmpty()) {
                val playClientProvider = PlayClientProvider.get(appContext)
                val legacyCandidates = versionHistoryPackages.filter { pkg ->
                    pkg in installedByPkg &&
                        pkg !in archivedDelistedPackages &&
                        pkg !in regionalPackages &&
                        pkg !in sourceIsolatedPackages
                }
                for (pkg in legacyCandidates) {
                    val provLabel = provenanceByPkg[pkg]?.sourceLabel.orEmpty()
                    val recordedMirrorSource = InstallSourceTracker.toDownloadSourceId(provLabel)
                    val hasThirdPartyMirrorProvenance = recordedMirrorSource == DownloadSourceId.APKPURE ||
                        recordedMirrorSource == DownloadSourceId.APTOIDE ||
                        recordedMirrorSource == DownloadSourceId.UPTODOWN ||
                        recordedMirrorSource == DownloadSourceId.APKCOMBO
                    val cachedArchiveApp = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache
                        .getArchivedApp(pkg)
                    val isArchiveProvenance = provLabel.equals("Archive", ignoreCase = true) ||
                        cachedArchiveApp != null

                    // Never mark a package as delisted solely because bulkDetails omitted it;
                    // confirm with a single-package Play lookup (404 / NotFound, or AppNotSupported /
                    // 403 / region-block when third-party mirror provenance is recorded).
                    val confirmedPlayUnavailable = if (pkg in playFoundPackages) {
                        false
                    } else if (anyPlayChunkSucceeded || isArchiveProvenance || hasThirdPartyMirrorProvenance) {
                        confirmPlayPackageUnavailable(
                            appContext = appContext,
                            playClientProvider = playClientProvider,
                            packageName = pkg,
                            allowRegionBlocked = hasThirdPartyMirrorProvenance || isArchiveProvenance
                        )
                    } else {
                        false
                    }

                    if (!isArchiveProvenance && !confirmedPlayUnavailable) continue

                    val isPurchasedHistory = runCatching {
                        com.ios27.appstore.data.repos.PurchasedVersionHistoryStore
                            .getRecordedVersions(appContext, pkg)
                            .isNotEmpty()
                    }.getOrDefault(false)
                    if (isPurchasedHistory && !confirmedPlayUnavailable) continue

                    val installedItem = installedByPkg[pkg] ?: continue
                    val looksRegionalOrBeta =
                        pkg.contains("beta", ignoreCase = true) ||
                            pkg.endsWith("ce", ignoreCase = true) ||
                            installedItem.appName.contains("beta", ignoreCase = true)

                    val isArchivedDelisted: Boolean = when {
                        cachedArchiveApp?.metadataSource.equals("archive-delisted", ignoreCase = true) -> true
                        cachedArchiveApp != null -> false
                        else -> {
                            val existingMirror = mirrorCheckResults[pkg]
                            val mirrorOutcome = if (existingMirror != null && existingMirror.updateItem != null) {
                                existingMirror
                            } else {
                                val probeTarget = mapOf(
                                    pkg to (recordedMirrorSource?.takeIf {
                                        it == DownloadSourceId.APKPURE ||
                                            it == DownloadSourceId.APTOIDE ||
                                            it == DownloadSourceId.UPTODOWN ||
                                            it == DownloadSourceId.APKCOMBO
                                    } ?: DownloadSourceId.APKPURE)
                                )
                                checkThirdPartyMirrorUpdates(
                                    targets = probeTarget,
                                    installedByPkg = installedByPkg,
                                    regionalPackages = setOf(pkg)
                                )[pkg]
                            }
                            if (mirrorOutcome?.updateItem != null && pkg !in ignored && pkg !in unpurchasedPaidPackages) {
                                mergedByPkg[pkg] = mirrorOutcome.updateItem
                                false
                            } else {
                                !looksRegionalOrBeta
                            }
                        }
                    }

                    InstallSourceTracker.reclassifyLegacyVersionHistoryPackage(
                        context = appContext,
                        packageName = pkg,
                        isArchivedDelisted = isArchivedDelisted
                    )
                    versionHistoryPackages = versionHistoryPackages - pkg
                    if (isArchivedDelisted) {
                        archivedDelistedPackages = archivedDelistedPackages + pkg
                        mergedByPkg.remove(pkg)
                    } else {
                        regionalPackages = regionalPackages + pkg
                    }
                }
            }
            for (fdUpdate in fdroidResult.updates) {
                if (fdUpdate.packageName !in ignored) {
                    mergedByPkg[fdUpdate.packageName] = fdUpdate
                }
            }
            for (ghUpdate in githubResult.updates) {
                if (ghUpdate.packageName !in ignored) {
                    mergedByPkg[ghUpdate.packageName] = ghUpdate
                }
            }
            for (localApp in localCatalogUpdates) {
                val pkg = localApp.packageName.trim()
                if (pkg.isEmpty() || pkg in mergedByPkg || pkg in sourceIsolatedPackages) continue
                if (localApp.source.equals("play", ignoreCase = true)) continue
                if (localApp.apkUrl.isNullOrBlank()) continue
                val installedItem = installedByPkg[pkg] ?: continue
                // Never allow unverified F-Droid/IzzyOnDroid local catalog entries to hijack
                // Play Store, system, or non-F-Droid packages by packageName alone.
                val trackedSource = provenanceByPkg[pkg]?.sourceLabel.orEmpty()
                val installedFromFdroid = trackedSource.equals("F-Droid", ignoreCase = true) ||
                    trackedSource.equals("IzzyOnDroid", ignoreCase = true) ||
                    trackedSource.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true)
                val isFdroidCatalogEntry = localApp.source.equals("fdroid", ignoreCase = true) ||
                    localApp.source.equals("izzyondroid", ignoreCase = true) ||
                    localApp.source.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true)
                if (isFdroidCatalogEntry && !installedFromFdroid) {
                    continue
                }
                if (!isEligibleVersionUpdate(
                        installedVersionCode = installedItem.versionCode,
                        installedVersionName = installedItem.versionName,
                        remoteVersionCode = localApp.versionCode,
                        remoteVersionName = localApp.versionName
                    )
                ) continue

                val safeTitle = installedItem.appName.trim().ifBlank { localApp.name.trim().ifBlank { pkg } }
                mergedByPkg[pkg] = AppUpdateItem(
                    packageName = pkg,
                    title = safeTitle,
                    iconUrl = localApp.iconUrl,
                    installedVersionName = installedItem.versionName,
                    newVersionName = localApp.versionName.trim().ifBlank { localApp.versionCode.toString() },
                    whatsNew = localApp.changelog.trim(),
                    sizeFormatted = if (localApp.sizeBytes > 0L) {
                        InstalledAppsRepository.formatApkSize(localApp.sizeBytes)
                    } else {
                        "Varies"
                    },
                    playApp = localApp.copy(
                        name = safeTitle,
                        isInstalled = true,
                        installState = InstallState.UPDATE
                    )
                )
            }

            // Preserve valid previously-discovered Play updates (e.g. from observeRemoteAppVersion)
            // if the package transiently failed or was omitted during this bulk check; only clear
            // when a real successful response confirms it is up to date or uninstalled.
            for (existing in rawDiscoveredUpdates) {
                val pkg = existing.packageName
                if (pkg in mergedByPkg || pkg in playFoundPackages || pkg in ignored ||
                    pkg in archivedDelistedPackages || pkg in unpurchasedPaidPackages ||
                    pkg in sourceIsolatedPackages
                ) {
                    continue
                }
                if (!existing.playApp.source.equals("play", ignoreCase = true)) continue
                val installedItem = installedByPkg[pkg] ?: continue
                if (isEligibleVersionUpdate(
                        installedVersionCode = installedItem.versionCode,
                        installedVersionName = installedItem.versionName,
                        remoteVersionCode = existing.playApp.versionCode,
                        remoteVersionName = existing.newVersionName.ifBlank { existing.playApp.versionName },
                        allowLowerSemVerOnHigherVersionCode = true,
                        allowSameVersionNameOnHigherVersionCode = isRealAccount,
                        packageName = pkg
                    )
                ) {
                    mergedByPkg[pkg] = existing
                }
            }

            if (anyPlayChunkSucceeded || noPlayPackagesToCheck || mergedByPkg.isNotEmpty()) {
                val conflictPackages = InstallSourceTracker.getSignatureConflictPackages(appContext)
                val sorted = mergedByPkg.values
                    .filter { item ->
                        item.packageName !in unpurchasedPaidPackages &&
                            !isUnpurchasedPaidApp(item.playApp, isRealAccount, ownedPackages) &&
                            com.ios27.appstore.installer.root.ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                                versionName = item.newVersionName.ifBlank { item.playApp.versionName },
                                apkName = item.playApp.apkName
                            ) &&
                            isEligibleInstalledPackageForUpdates(
                                context = appContext,
                                packageName = item.packageName,
                                storeManagedPackages = storeManagedPackages
                            )
                    }
                    .map { item ->
                        val warning = classifyUpdateOriginWarning(
                            context = appContext,
                            packageName = item.packageName,
                            storeManagedPackages = storeManagedPackages,
                            versionHistoryPackages = versionHistoryPackages,
                            conflictPackages = conflictPackages
                        )
                        if (warning != item.originWarning) item.copy(originWarning = warning) else item
                    }
                    .sortedBy { it.title.lowercase(Locale.ROOT) }
                publishUpdates(sorted)
                saveCacheToDisk(appContext, sorted)
                if (anyPlayChunkSucceeded || noPlayPackagesToCheck) {
                    lastCheckCompletedAtMs = System.currentTimeMillis()
                }
                runCatching { onUpdatesDiscoveredListener?.invoke(appContext, _availableUpdates.value) }
            } else {
                val liveInfo = installedApps.associate { it.packageName to (it.versionCode to it.versionName) }
                val pruned = pruneResolvedUpdatesWithNames(rawDiscoveredUpdates, liveInfo)
                if (pruned != rawDiscoveredUpdates) {
                    publishUpdates(pruned)
                    saveCacheToDisk(appContext, pruned)
                }
            }
        } finally {
            _isChecking.value = false
            checkInFlight.set(false)
        }
    }

    /**
     * Fetches Google Play `bulkDetails` for [chunk] using the signed-in account FIRST when signed in
     * (falling back to anonymous [PlayClientProvider] only if signed out or auth fails), recovers
     * packages silently omitted or returned with empty version metadata via single-package lookups,
     * and recursively splits the batch on failure.
     */
    private suspend fun fetchPlayDetailsChunkResilient(
        appContext: Context,
        playClientProvider: com.ios27.appstore.data.remote.play.PlayAuthManager,
        chunk: List<String>
    ): Pair<Boolean, List<App>> {
        if (chunk.isEmpty()) return false to emptyList()
        val useSignedInFirst = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
        if (chunk.size == 1) {
            val pkg = chunk.first()
            if (useSignedInFirst) {
                val authRes = GooglePlayAuthManager.fetchAuthenticatedAppDetails(appContext, pkg)
                val authApp = authRes?.getOrNull()
                if (authApp != null && (authApp.versionCode > 0L || authApp.versionName.isNotBlank())) {
                    return true to listOf(authApp)
                }
            }
            return try {
                val app = playClientProvider.withRetry { client ->
                    client.apps.details(pkg, ItemFields.FULL)
                }
                true to listOf(app)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Play single details failed for package $pkg", t)
                false to emptyList()
            }
        }
        return try {
            val authBulk = if (useSignedInFirst) {
                GooglePlayAuthManager.fetchAuthenticatedBulkAppDetails(appContext, chunk)
            } else {
                null
            }
            val apps = authBulk?.getOrNull() ?: playClientProvider.withRetry { client ->
                client.apps.details(chunk, ItemFields.FULL)
            }
            val validByPkg = LinkedHashMap<String, App>(apps.size)
            for (app in apps) {
                val pkg = app.packageName.trim()
                if (pkg.isNotEmpty() && (app.versionCode > 0L || app.versionName.isNotBlank())) {
                    validByPkg[pkg] = app
                }
            }
            val missingOrEmpty = chunk.filter { it !in validByPkg }
            if (missingOrEmpty.isNotEmpty()) {
                val recoverGate = Semaphore(4)
                val recovered = coroutineScope {
                    missingOrEmpty.map { pkg ->
                        async(Dispatchers.IO) {
                            recoverGate.withPermit {
                                val fromAuth = if (useSignedInFirst) {
                                    GooglePlayAuthManager.fetchAuthenticatedAppDetails(appContext, pkg)
                                        ?.getOrNull()
                                        ?.takeIf { it.versionCode > 0L || it.versionName.isNotBlank() }
                                } else {
                                    null
                                }
                                fromAuth ?: try {
                                    playClientProvider.withRetry { client ->
                                        client.apps.details(pkg, ItemFields.FULL)
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    null
                                }
                            }
                        }
                    }.awaitAll()
                }
                for (app in recovered) {
                    if (app == null) continue
                    val pkg = app.packageName.trim()
                    if (pkg.isNotEmpty() && (app.versionCode > 0L || app.versionName.isNotBlank())) {
                        validByPkg[pkg] = app
                    }
                }
            }
            true to validByPkg.values.toList()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Play bulk details failed for chunk (${chunk.size}); splitting for retry", t)
            val mid = chunk.size / 2
            val left = fetchPlayDetailsChunkResilient(appContext, playClientProvider, chunk.subList(0, mid))
            val right = fetchPlayDetailsChunkResilient(appContext, playClientProvider, chunk.subList(mid, chunk.size))
            (left.first || right.first) to (left.second + right.second)
        }
    }

    /**
     * Performs a single-package Play lookup (using the signed-in session FIRST when signed in)
     * and returns true when Google Play explicitly responds with 404 / NotFound (or
     * AppNotSupported / 403 / region-block when [allowRegionBlocked] is true).
     */
    private suspend fun confirmPlayPackageUnavailable(
        appContext: Context,
        playClientProvider: com.ios27.appstore.data.remote.play.PlayAuthManager,
        packageName: String,
        allowRegionBlocked: Boolean
    ): Boolean {
        if (GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn) {
            val authRes = GooglePlayAuthManager.fetchAuthenticatedAppDetails(appContext, packageName)
            if (authRes != null) {
                if (authRes.isSuccess) {
                    return authRes.getOrNull()?.packageName.isNullOrBlank()
                }
                val err = authRes.exceptionOrNull()
                if (err != null && (isPlayNotFoundError(err) || (allowRegionBlocked && isPlayRegionBlockedError(err)))) {
                    return true
                }
            }
        }
        return try {
            val app = playClientProvider.withRetry { client ->
                client.apps.details(packageName, ItemFields.FULL)
            }
            app.packageName.isBlank()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            isPlayNotFoundError(t) || (allowRegionBlocked && isPlayRegionBlockedError(t))
        }
    }

    private fun isPlayRegionBlockedError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val cls = cur.javaClass.simpleName.lowercase(Locale.ROOT)
            val msg = cur.message.orEmpty().lowercase(Locale.ROOT)
            if (cls.contains("appnotsupported") ||
                msg.contains("appnotsupported") ||
                msg.contains("not available in your country") ||
                msg.contains("region") ||
                msg.contains("http 403") ||
                msg.contains("403")
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun isPlayNotFoundError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val cls = cur.javaClass.simpleName.lowercase(Locale.ROOT)
            val msg = cur.message.orEmpty().lowercase(Locale.ROOT)
            if (cls.contains("notfound") ||
                msg.contains("404") ||
                msg.contains("not found") ||
                msg.contains("item not found") ||
                msg.contains("doc not found")
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /**
     * Verifies [packageName] is currently installed and excludes non-launcher system
     * background services unless explicitly installed/managed by this store.
     */
    private fun isEligibleInstalledPackageForUpdates(
        context: Context,
        packageName: String,
        storeManagedPackages: Set<String>
    ): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        val pm = context.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
        }.getOrNull() ?: return false
        if (pkg in storeManagedPackages) return true
        val appInfo = info.applicationInfo ?: return false
        val isSystem = (appInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        if (isSystem) {
            val hasLaunchIntent = runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            if (!hasLaunchIntent) return false
        }
        return true
    }

    /** Resolves the preferred mirror for updating [item] based on recorded provenance and installer info. */
    fun resolveUpdateForcedSource(context: Context, item: AppUpdateItem): DownloadSourceId? =
        resolveUpdateForcedSource(
            context = context,
            packageName = item.packageName,
            appSource = item.playApp.source,
            metadataSource = item.playApp.metadataSource
        )

    private fun isOpenSourceChannelLabel(sourceLabel: String?): Boolean {
        val label = sourceLabel?.trim().orEmpty()
        if (label.isEmpty()) return false
        return label.equals("GitHub", ignoreCase = true) ||
            label.equals("F-Droid", ignoreCase = true) ||
            label.equals("IzzyOnDroid", ignoreCase = true) ||
            label.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true) ||
            label.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, ignoreCase = true)
    }

    /** Resolves the preferred mirror for updating [packageName] without bypassing signature safety. */
    fun resolveUpdateForcedSource(
        context: Context,
        packageName: String,
        appSource: String = "",
        metadataSource: String = ""
    ): DownloadSourceId? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        if (appSource.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true) ||
            appSource.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, ignoreCase = true)
        ) {
            return null
        }
        val appContext = context.applicationContext
        val recorded = InstallSourceTracker.getProvenance(appContext, pkg)?.sourceLabel
        if (isOpenSourceChannelLabel(recorded)) {
            return InstallSourceTracker.toDownloadSourceId(recorded)
        }
        val recordedSource = InstallSourceTracker.toDownloadSourceId(recorded)
        // Route mirror-discovered updates directly to the mirror that detected the newer build.
        when (metadataSource.lowercase(Locale.ROOT)) {
            "apkpure-updates" -> return DownloadSourceId.APKPURE
            "aptoide-updates" -> return DownloadSourceId.APTOIDE
            "uptodown-updates" -> return DownloadSourceId.UPTODOWN
            "apkcombo-updates" -> return DownloadSourceId.APKCOMBO
        }
        // If Google Play was the fallback source that found a newer version the recorded
        // third-party mirror did not have, route the update to Google Play directly.
        if (metadataSource.equals("play-updates", ignoreCase = true) &&
            recordedSource != null &&
            recordedSource != DownloadSourceId.GOOGLE_PLAY
        ) {
            return DownloadSourceId.GOOGLE_PLAY
        }
        if (recordedSource != null) return recordedSource

        val installerPkg = resolveSystemInstallerPackage(appContext, pkg)
        return when (installerPkg) {
            "com.android.vending" -> DownloadSourceId.GOOGLE_PLAY
            "cm.aptoide.pt" -> DownloadSourceId.APTOIDE
            "com.apkpure.aegon" -> DownloadSourceId.APKPURE
            "com.uptodown" -> DownloadSourceId.UPTODOWN
            "org.fdroid.fdroid", "org.fdroid.fdroid.privileged" -> DownloadSourceId.FDROID
            else -> null
        }
    }

    private fun resolveSystemInstallerPackage(context: Context, packageName: String): String? =
        runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private data class MirrorCheckOutcome(
        val checkedSuccessfully: Boolean,
        val updateItem: AppUpdateItem? = null
    )

    private suspend fun checkThirdPartyMirrorUpdates(
        targets: Map<String, DownloadSourceId>,
        installedByPkg: Map<String, InstalledAppItem>,
        regionalPackages: Set<String> = emptySet()
    ): Map<String, MirrorCheckOutcome> = coroutineScope {
        val gate = Semaphore(4)
        val mirrorFallbackOrder = listOf(
            DownloadSourceId.APKPURE,
            DownloadSourceId.APTOIDE,
            DownloadSourceId.UPTODOWN,
            DownloadSourceId.APKCOMBO
        )
        targets.entries.map { (pkg, primarySource) ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val installedItem = installedByPkg[pkg] ?: return@withPermit pkg to MirrorCheckOutcome(false)
                    val sourcesToTry = if (pkg in regionalPackages) {
                        listOf(primarySource) + mirrorFallbackOrder.filter { it != primarySource }
                    } else {
                        listOf(primarySource)
                    }
                    var lastOutcome = MirrorCheckOutcome(false)
                    for (source in sourcesToTry) {
                        val outcome = try {
                            when (source) {
                                DownloadSourceId.APTOIDE -> checkAptoideLatest(pkg, installedItem)
                                DownloadSourceId.APKPURE -> checkApkPureLatest(pkg, installedItem)
                                DownloadSourceId.UPTODOWN -> checkUptodownLatest(pkg, installedItem)
                                DownloadSourceId.APKCOMBO -> checkApkComboLatest(pkg, installedItem)
                                else -> MirrorCheckOutcome(false)
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            Log.w(TAG, "Mirror update check failed pkg=$pkg source=${source.displayName}", t)
                            MirrorCheckOutcome(false)
                        }
                        if (outcome.updateItem != null) {
                            lastOutcome = outcome
                            break
                        }
                        if (outcome.checkedSuccessfully) {
                            lastOutcome = outcome
                        }
                    }
                    pkg to lastOutcome
                }
            }
        }.awaitAll().toMap()
    }

    private fun checkApkComboLatest(pkg: String, installedItem: InstalledAppItem): MirrorCheckOutcome {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "arm64-v8a"
        val encodedAbi = URLEncoder.encode(primaryAbi, "UTF-8")
        val url = "https://apkcombo.com/wp-json/apkcombo/v1/ajax" +
            "?action=apkcombo_dl&package=$encoded&ui=en&device=phone&arches=$encodedAbi"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36")
            .header("Accept", "application/json")
            .header("Referer", "https://apkcombo.com/")
            .build()
        val body = NetworkModule.baseOkHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return MirrorCheckOutcome(false)
            resp.body.string()
        }
        if (body.isBlank()) return MirrorCheckOutcome(false)
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return MirrorCheckOutcome(false)
        val status = root.optString("status").trim().lowercase(Locale.ROOT)
        if (status != "ready" && status != "catalog") {
            return MirrorCheckOutcome(false)
        }
        val appObj = root.optJSONObject("app")
        val filesArr = root.optJSONArray("files")
        val firstFile = if (filesArr != null && filesArr.length() > 0) filesArr.optJSONObject(0) else null
        val verName = appObj?.optString("version").orEmpty().trim()
            .ifBlank { firstFile?.optString("version").orEmpty().trim() }
        val verCode = appObj?.optLong("version_code", 0L)
            ?.takeIf { it > 0L }
            ?: firstFile?.optLong("version_code", 0L)
            ?: 0L
        if (verName.isBlank() && verCode <= 0L) return MirrorCheckOutcome(false)
        if (!isEligibleVersionUpdate(
                installedVersionCode = installedItem.versionCode,
                installedVersionName = installedItem.versionName,
                remoteVersionCode = verCode,
                remoteVersionName = verName
            )
        ) {
            return MirrorCheckOutcome(checkedSuccessfully = true, updateItem = null)
        }
        val title = appObj?.optString("name").orEmpty().trim().ifBlank { installedItem.appName }
        val iconUrl = appObj?.optString("icon").orEmpty().trim().takeIf { it.startsWith("http", true) }
        val sizeBytes = firstFile?.optLong("size", 0L)?.coerceAtLeast(0L) ?: 0L
        val playApp = AppInfo(
            packageName = pkg,
            name = title,
            iconUrl = iconUrl,
            versionName = verName.ifBlank { verCode.toString() },
            versionCode = verCode,
            sizeBytes = sizeBytes,
            source = "apkcombo",
            isInstalled = true,
            installState = InstallState.UPDATE,
            metadataSource = "apkcombo-updates",
            isFree = true
        )
        return MirrorCheckOutcome(
            checkedSuccessfully = true,
            updateItem = AppUpdateItem(
                packageName = pkg,
                title = title,
                iconUrl = iconUrl,
                installedVersionName = installedItem.versionName,
                newVersionName = verName.ifBlank { verCode.toString() },
                whatsNew = "",
                sizeFormatted = if (sizeBytes > 0L) InstalledAppsRepository.formatApkSize(sizeBytes) else "Varies",
                playApp = playApp
            )
        )
    }

    private fun checkAptoideLatest(pkg: String, installedItem: InstalledAppItem): MirrorCheckOutcome {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val url = "https://ws75.aptoide.com/api/7/app/getMeta?package_name=$encoded"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
            .build()
        val body = NetworkModule.baseOkHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return MirrorCheckOutcome(false)
            resp.body?.string().orEmpty()
        }
        if (body.isBlank()) return MirrorCheckOutcome(false)
        val data = JSONObject(body).optJSONObject("data") ?: return MirrorCheckOutcome(false)
        val fileObj = data.optJSONObject("file") ?: return MirrorCheckOutcome(false)
        val rank = fileObj.optJSONObject("malware")?.optString("rank").orEmpty()
        if (!rank.equals("TRUSTED", ignoreCase = true)) {
            return MirrorCheckOutcome(false)
        }
        val verName = fileObj.optString("vername").trim()
        val verCode = fileObj.optLong("vercode", 0L)
        if (verName.isBlank() && verCode <= 0L) return MirrorCheckOutcome(false)
        if (!isEligibleVersionUpdate(
                installedVersionCode = installedItem.versionCode,
                installedVersionName = installedItem.versionName,
                remoteVersionCode = verCode,
                remoteVersionName = verName
            )
        ) {
            return MirrorCheckOutcome(checkedSuccessfully = true, updateItem = null)
        }
        val sizeBytes = fileObj.optLong("filesize", 0L).coerceAtLeast(0L)
        val title = data.optString("name").trim().ifBlank { installedItem.appName }
        val iconUrl = data.optString("icon").trim().takeIf { it.isNotEmpty() }
        val apkPath = fileObj.optString("path").trim().takeIf { it.startsWith("http", ignoreCase = true) }
        val whatsNew = data.optJSONObject("media")?.optString("news").orEmpty().trim()
        val playApp = AppInfo(
            packageName = pkg,
            name = title,
            iconUrl = iconUrl,
            changelog = whatsNew,
            versionName = verName.ifBlank { verCode.toString() },
            versionCode = verCode,
            sizeBytes = sizeBytes,
            apkUrl = apkPath,
            source = "aptoide",
            isInstalled = true,
            installState = InstallState.UPDATE,
            metadataSource = "aptoide-updates",
            isFree = true
        )
        return MirrorCheckOutcome(
            checkedSuccessfully = true,
            updateItem = AppUpdateItem(
                packageName = pkg,
                title = title,
                iconUrl = iconUrl,
                installedVersionName = installedItem.versionName,
                newVersionName = playApp.versionName,
                whatsNew = whatsNew,
                sizeFormatted = if (sizeBytes > 0L) InstalledAppsRepository.formatApkSize(sizeBytes) else "Varies",
                playApp = playApp
            )
        )
    }

    private fun checkApkPureLatest(pkg: String, installedItem: InstalledAppItem): MirrorCheckOutcome {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val url = "https://tapi.pureapk.com/v3/get_app_his_version?package_name=$encoded"
        val deviceAbis = Build.SUPPORTED_ABIS?.filter { it.isNotBlank() }.orEmpty()
            .ifEmpty { listOf("arm64-v8a", "armeabi-v7a") }
        val abisJson = deviceAbis.joinToString(",") { "\"$it\"" }
        val projectAHeader = """{"device_info":{"abis":[$abisJson],"os_ver":"${Build.VERSION.SDK_INT}"}}"""
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android ${Build.VERSION.RELEASE.ifBlank { "13" }}; Pixel 7 Build/TQ3A.230901.001)")
            .header("Ual-Access-Businessid", "projecta")
            .header("Ual-Access-ProjectA", projectAHeader)
            .build()
        val body = NetworkModule.baseOkHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return MirrorCheckOutcome(false)
            resp.body?.string().orEmpty()
        }
        if (body.isBlank()) return MirrorCheckOutcome(false)
        val root = JSONObject(body)
        val list = root.optJSONArray("version_list") ?: return MirrorCheckOutcome(false)
        if (list.length() == 0) return MirrorCheckOutcome(false)
        val supportedLower = deviceAbis.map { it.lowercase(Locale.ROOT) }.toSet()
        var latest: JSONObject? = null
        for (i in 0 until list.length()) {
            val candidate = list.optJSONObject(i) ?: continue
            val candVerName = candidate.optString("version_name").trim()
            val candAsset = candidate.optJSONObject("asset")
            val candAssetName = candAsset?.optString("name").orEmpty().trim()
            if (!com.ios27.appstore.installer.root.ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                    versionName = candVerName,
                    apkName = candAssetName,
                    supportedAbis = deviceAbis
                )
            ) {
                continue
            }
            val candAbisJson = candidate.optJSONArray("abis") ?: candAsset?.optJSONArray("abis")
            if (candAbisJson != null && candAbisJson.length() > 0) {
                var anyAbiMatch = false
                for (j in 0 until candAbisJson.length()) {
                    val abi = candAbisJson.optString(j).trim().lowercase(Locale.ROOT)
                    if (abi == "universal" || abi == "noarch" || abi in supportedLower) {
                        anyAbiMatch = true
                        break
                    }
                }
                if (!anyAbiMatch) continue
            }
            latest = candidate
            break
        }
        val selected = latest ?: return MirrorCheckOutcome(checkedSuccessfully = true, updateItem = null)
        val verName = selected.optString("version_name").trim()
        val verCode = selected.optLong("version_code", 0L)
        if (verName.isBlank() && verCode <= 0L) return MirrorCheckOutcome(false)
        if (!isEligibleVersionUpdate(
                installedVersionCode = installedItem.versionCode,
                installedVersionName = installedItem.versionName,
                remoteVersionCode = verCode,
                remoteVersionName = verName
            )
        ) {
            return MirrorCheckOutcome(checkedSuccessfully = true, updateItem = null)
        }
        val sizeBytes = selected.optJSONObject("asset")?.optLong("size", 0L)?.coerceAtLeast(0L) ?: 0L
        val whatsNew = selected.optString("whatsnew").trim()
        val playApp = AppInfo(
            packageName = pkg,
            name = installedItem.appName,
            changelog = whatsNew,
            versionName = verName.ifBlank { verCode.toString() },
            versionCode = verCode,
            sizeBytes = sizeBytes,
            source = "apkpure",
            isInstalled = true,
            installState = InstallState.UPDATE,
            metadataSource = "apkpure-updates",
            isFree = true
        )
        return MirrorCheckOutcome(
            checkedSuccessfully = true,
            updateItem = AppUpdateItem(
                packageName = pkg,
                title = installedItem.appName,
                iconUrl = null,
                installedVersionName = installedItem.versionName,
                newVersionName = playApp.versionName,
                whatsNew = whatsNew,
                sizeFormatted = if (sizeBytes > 0L) InstalledAppsRepository.formatApkSize(sizeBytes) else "Varies",
                playApp = playApp
            )
        )
    }

    private fun checkUptodownLatest(pkg: String, installedItem: InstalledAppItem): MirrorCheckOutcome {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val url = "https://www.uptodown.app/eapi/apps/byPackagename/$encoded"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Uptodown_Android")
            .header("Identificador", "Uptodown_Android")
            .build()
        val body = NetworkModule.baseOkHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return MirrorCheckOutcome(false)
            resp.body?.string().orEmpty()
        }
        if (body.isBlank()) return MirrorCheckOutcome(false)
        val data = JSONObject(body).optJSONObject("data") ?: return MirrorCheckOutcome(false)
        val verName = data.optString("lastVersion").trim().ifBlank { data.optString("version").trim() }
        val verCode = data.optLong("versionCode", 0L)
        if (verName.isBlank() && verCode <= 0L) return MirrorCheckOutcome(false)
        if (!isEligibleVersionUpdate(
                installedVersionCode = installedItem.versionCode,
                installedVersionName = installedItem.versionName,
                remoteVersionCode = verCode,
                remoteVersionName = verName
            )
        ) {
            return MirrorCheckOutcome(checkedSuccessfully = true, updateItem = null)
        }
        val sizeBytes = data.optLong("size", 0L).coerceAtLeast(0L)
        val title = data.optString("name").trim().ifBlank { installedItem.appName }
        val iconUrl = data.optString("iconURL").trim().takeIf { it.isNotEmpty() }
        val playApp = AppInfo(
            packageName = pkg,
            name = title,
            iconUrl = iconUrl,
            versionName = verName.ifBlank { verCode.toString() },
            versionCode = verCode,
            sizeBytes = sizeBytes,
            source = "uptodown",
            isInstalled = true,
            installState = InstallState.UPDATE,
            metadataSource = "uptodown-updates",
            isFree = true
        )
        return MirrorCheckOutcome(
            checkedSuccessfully = true,
            updateItem = AppUpdateItem(
                packageName = pkg,
                title = title,
                iconUrl = iconUrl,
                installedVersionName = installedItem.versionName,
                newVersionName = playApp.versionName,
                whatsNew = "",
                sizeFormatted = if (sizeBytes > 0L) InstalledAppsRepository.formatApkSize(sizeBytes) else "Varies",
                playApp = playApp
            )
        )
    }

    /** Starts downloading/updating a single [AppUpdateItem] through [InstallerEngine]. */
    fun updateApp(item: AppUpdateItem) {
        val forced = appContextRef?.let { resolveUpdateForcedSource(it, item) }
        InstallerEngine.startDownload(item.playApp, forcedSource = forced)
    }

    internal fun isUnpurchasedPaidApp(
        app: AppInfo,
        isRealAccount: Boolean,
        ownedPackages: Set<String>
    ): Boolean {
        val priceText = app.formattedPrice?.trim().orEmpty()
        val hasNonFreePrice = priceText.isNotEmpty() && !priceText.equals("Free", ignoreCase = true)
        val isPaid = (!app.isFree || app.rawPriceMicros > 0L || hasNonFreePrice) && !app.isFullDiscountFree
        if (!isPaid) return false
        val isOwned = isRealAccount && (app.isOwnedPaidApp || app.packageName in ownedPackages)
        return !isOwned
    }

    private fun classifyUpdateOriginWarning(
        context: Context,
        packageName: String,
        storeManagedPackages: Set<String>,
        versionHistoryPackages: Set<String>,
        conflictPackages: Set<String>
    ): UpdateOriginWarning = InstalledAppOriginClassifier.classifySyncOffMain(
        context = context,
        packageName = packageName,
        storeManagedPackages = storeManagedPackages,
        versionHistoryPackages = versionHistoryPackages,
        conflictPackages = conflictPackages
    )

    /** Queues sequential updates for safe regular available updates, excluding Version History and modded/sideloaded apps. */
    fun updateAll(excludePackages: Set<String>? = null) {
        val excluded = excludePackages ?: InstallSourceTracker.versionHistoryPackages.value
        val items = _availableUpdates.value.filterNot {
            it.packageName in excluded || it.originWarning != UpdateOriginWarning.NONE
        }
        if (items.isEmpty()) return
        val ctx = appContextRef
        val forcedByPkg = if (ctx != null) {
            items.associate { it.packageName to resolveUpdateForcedSource(ctx, it) }
        } else {
            emptyMap()
        }
        InstallManager.updateAll(
            apps = items.map { it.playApp },
            forcedSourcesByPackage = forcedByPkg
        )
    }

    internal fun normalizeVersionName(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val stripped = if (trimmed.startsWith("v", ignoreCase = true) && trimmed.length > 1) {
            trimmed.substring(1).trimStart()
        } else {
            trimmed
        }
        return stripped.lowercase(Locale.ROOT)
    }

    /**
     * Compares two normalized semantic version strings numerically (`major.minor.patch...`).
     * Returns positive if [remote] > [installed], 0 if equal, negative if [remote] < [installed].
     */
    internal fun compareSemVer(remote: String, installed: String): Int {
        val normRemote = normalizeVersionName(remote)
        val normInstalled = normalizeVersionName(installed)
        if (normRemote == normInstalled) return 0
        val rParts = parseNumericVersionParts(normRemote)
        val iParts = parseNumericVersionParts(normInstalled)
        if (rParts.isEmpty() || iParts.isEmpty()) {
            return normRemote.compareTo(normInstalled)
        }
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val rVal = rParts.getOrElse(idx) { 0L }
            val iVal = iParts.getOrElse(idx) { 0L }
            if (rVal != iVal) return rVal.compareTo(iVal)
        }
        return 0
    }

    private fun parseNumericVersionParts(normalized: String): List<Long> {
        if (normalized.isEmpty()) return emptyList()
        val parts = ArrayList<Long>(4)
        var i = 0
        val n = normalized.length
        while (i < n) {
            while (i < n && !normalized[i].isDigit()) {
                if (normalized[i] == '-' || normalized[i] == '+') return parts
                i++
            }
            if (i >= n) break
            var value = 0L
            while (i < n && normalized[i].isDigit()) {
                value = value * 10L + (normalized[i] - '0')
                i++
            }
            parts.add(value)
        }
        return parts
    }

    /**
     * Authoritative update eligibility rule:
     * 1. If normalized [remoteVersionName] equals normalized [installedVersionName], NEVER flag
     *    an update (even if `versionCode` differs across distribution builds).
     * 2. When [remoteVersionCode] > 0, require `remoteVersionCode > installedVersionCode`.
     * 3. When [remoteVersionCode] <= 0, fall back to numeric Semantic Version comparison.
     */
    internal fun isEligibleVersionUpdate(
        installedVersionCode: Long,
        installedVersionName: String?,
        remoteVersionCode: Long,
        remoteVersionName: String?,
        allowLowerSemVerOnHigherVersionCode: Boolean = false,
        allowSameVersionNameOnHigherVersionCode: Boolean = false,
        packageName: String = ""
    ): Boolean {
        if (packageName.isNotBlank() && isSuppressedByAntiLoop(packageName, remoteVersionCode)) {
            return false
        }
        val normInstalled = normalizeVersionName(installedVersionName)
        val normRemote = normalizeVersionName(remoteVersionName)
        if (normInstalled.isNotEmpty() && normRemote.isNotEmpty()) {
            if (normRemote == normInstalled) {
                return allowSameVersionNameOnHigherVersionCode &&
                    remoteVersionCode > 0L &&
                    remoteVersionCode > installedVersionCode
            }
            if (!allowLowerSemVerOnHigherVersionCode && compareSemVer(normRemote, normInstalled) < 0) {
                return false
            }
        }
        if (remoteVersionCode > 0L) {
            return remoteVersionCode > installedVersionCode
        }
        if (normInstalled.isNotEmpty() && normRemote.isNotEmpty()) {
            return compareSemVer(normRemote, normInstalled) > 0
        }
        return false
    }

    internal fun hasStrictVersionUpdate(
        installedVersionCode: Long,
        remoteVersionCode: Long
    ): Boolean = remoteVersionCode > installedVersionCode && remoteVersionCode > 0L

    internal fun pruneResolvedUpdates(
        current: List<AppUpdateItem>,
        installedVersions: Map<String, Long>,
        allowSameVersionNameForPlay: Boolean = isSignedInPlaySource("play")
    ): List<AppUpdateItem> {
        if (current.isEmpty()) return emptyList()
        return current.filter { item ->
            val installedCode = installedVersions[item.packageName] ?: return@filter false
            val isPlay = item.playApp.source.equals("play", ignoreCase = true)
            isEligibleVersionUpdate(
                installedVersionCode = installedCode,
                installedVersionName = item.installedVersionName,
                remoteVersionCode = item.playApp.versionCode,
                remoteVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                allowLowerSemVerOnHigherVersionCode = isPlay,
                allowSameVersionNameOnHigherVersionCode = isPlay && allowSameVersionNameForPlay,
                packageName = item.packageName
            )
        }
    }

    internal fun pruneResolvedUpdatesWithNames(
        current: List<AppUpdateItem>,
        installedInfo: Map<String, Pair<Long, String>>,
        allowSameVersionNameForPlay: Boolean = isSignedInPlaySource("play")
    ): List<AppUpdateItem> {
        if (current.isEmpty()) return emptyList()
        return current.filter { item ->
            val (installedCode, installedName) = installedInfo[item.packageName] ?: return@filter false
            val isPlay = item.playApp.source.equals("play", ignoreCase = true)
            isEligibleVersionUpdate(
                installedVersionCode = installedCode,
                installedVersionName = installedName,
                remoteVersionCode = item.playApp.versionCode,
                remoteVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                allowLowerSemVerOnHigherVersionCode = isPlay,
                allowSameVersionNameOnHigherVersionCode = isPlay && allowSameVersionNameForPlay,
                packageName = item.packageName
            )
        }
    }

    private fun mapPlayRemoteToUpdateItem(
        remote: App,
        installedItem: InstalledAppItem
    ): AppUpdateItem {
        val pkg = remote.packageName.trim().ifEmpty { installedItem.packageName }
        val title = WebPlaySource.decodeHtmlText(remote.displayName)
            .trim()
            .ifBlank { installedItem.appName }
        val developer = WebPlaySource.decodeHtmlText(remote.developerName).trim()
        val iconUrl = remote.iconArtwork.url
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { upgradePlayImageUrl(it, 256) }
        val newVersionName = remote.versionName
            .trim()
            .ifBlank { remote.versionCode.toString() }
        val whatsNew = WebPlaySource.decodeHtmlText(remote.changes).trim()
        val sizeBytes = remote.size.coerceAtLeast(0L)
        val sizeFormatted = if (sizeBytes > 0L) {
            InstalledAppsRepository.formatApkSize(sizeBytes)
        } else {
            "Varies"
        }
        val playApp = AppInfo(
            packageName = pkg,
            name = title,
            developer = developer,
            iconUrl = iconUrl,
            summary = WebPlaySource.decodeHtmlText(remote.shortDescription).trim(),
            description = WebPlaySource.decodeHtmlText(remote.description).trim(),
            changelog = whatsNew,
            versionName = newVersionName,
            versionCode = remote.versionCode,
            sizeBytes = sizeBytes,
            rating = remote.rating.average.coerceIn(0f, 5f),
            category = remote.categoryName,
            source = "play",
            isInstalled = true,
            installState = InstallState.UPDATE,
            hasRealRatings = remote.rating.average > 0f,
            metadataSource = "play-updates",
            isFree = remote.isFree,
            formattedPrice = remote.price.trim().takeIf { it.isNotEmpty() }
        )
        return AppUpdateItem(
            packageName = pkg,
            title = title,
            iconUrl = iconUrl,
            installedVersionName = installedItem.versionName,
            newVersionName = newVersionName,
            whatsNew = whatsNew,
            sizeFormatted = sizeFormatted,
            playApp = playApp
        )
    }

    private fun currentLiveInstalledInfo(context: Context): Map<String, Pair<Long, String>> {
        val fromInstalledRepo = InstalledAppsRepository.installedApps.value
        if (fromInstalledRepo.isNotEmpty()) {
            return fromInstalledRepo.associate { it.packageName to (it.versionCode to it.versionName) }
        }
        val pm = context.packageManager
        return runCatching {
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            packages.associate { info ->
                info.packageName to (versionCodeOf(info) to (info.versionName?.trim().orEmpty()))
            }
        }.getOrDefault(emptyMap())
    }

    private fun currentLiveInstalledVersions(context: Context): Map<String, Long> {
        val fromInstalledRepo = InstalledAppsRepository.installedApps.value
        if (fromInstalledRepo.isNotEmpty()) {
            return fromInstalledRepo.associate { it.packageName to it.versionCode }
        }
        InstalledPackageMonitor.currentInstalledVersions()?.takeIf { it.isNotEmpty() }?.let {
            return it
        }
        val pm = context.packageManager
        return runCatching {
            val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
            packages.associate { info -> info.packageName to versionCodeOf(info) }
        }.getOrDefault(emptyMap())
    }

    private fun queryInstalledVersionCode(context: Context, packageName: String): Long? =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            versionCodeOf(info)
        }.getOrNull()

    private fun queryInstalledVersionName(context: Context, packageName: String): String? =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            info.versionName?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun cacheFile(context: Context): File =
        File(File(context.filesDir, CACHE_DIR), CACHE_FILE)

    private fun loadCacheFromDisk(context: Context): List<AppUpdateItem> {
        val file = cacheFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("items") ?: return@runCatching emptyList()
            val out = ArrayList<AppUpdateItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseUpdateItem(obj)?.let { out += it }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun saveCacheToDisk(context: Context, items: List<AppUpdateItem>) {
        runCatching {
            val file = cacheFile(context)
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            items.forEach { arr.put(serializeUpdateItem(it)) }
            val root = JSONObject().apply {
                put("savedAtMs", System.currentTimeMillis())
                put("items", arr)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed saving updates cache", error)
        }
    }

    private fun serializeUpdateItem(item: AppUpdateItem): JSONObject {
        val info = item.playApp
        return JSONObject().apply {
            put("packageName", item.packageName)
            put("title", item.title)
            if (item.iconUrl != null) put("iconUrl", item.iconUrl)
            put("installedVersionName", item.installedVersionName)
            put("newVersionName", item.newVersionName)
            put("whatsNew", item.whatsNew)
            put("sizeFormatted", item.sizeFormatted)
            put("originWarning", item.originWarning.name)
            put("playApp", JSONObject().apply {
                put("packageName", info.packageName)
                put("name", info.name)
                put("developer", info.developer)
                if (info.iconUrl != null) put("iconUrl", info.iconUrl)
                put("summary", info.summary)
                put("description", info.description)
                put("changelog", info.changelog)
                put("versionName", info.versionName)
                put("versionCode", info.versionCode)
                put("sizeBytes", info.sizeBytes)
                put("rating", info.rating.toDouble())
                put("category", info.category)
                if (info.apkUrl != null) put("apkUrl", info.apkUrl)
                put("apkName", info.apkName)
                put("source", info.source)
                put("hasRealRatings", info.hasRealRatings)
                put("metadataSource", info.metadataSource)
                put("isFree", info.isFree)
                if (info.formattedPrice != null) put("formattedPrice", info.formattedPrice)
            })
        }
    }

    private fun parseUpdateItem(obj: JSONObject): AppUpdateItem? {
        val pkg = obj.optString("packageName").trim()
        if (pkg.isEmpty()) return null
        val title = obj.optString("title").trim().ifBlank { pkg }
        val iconUrl = obj.optString("iconUrl").takeIf { it.isNotBlank() }
        val installedVersionName = obj.optString("installedVersionName")
        val newVersionName = obj.optString("newVersionName")
        val whatsNew = obj.optString("whatsNew")
        val sizeFormatted = obj.optString("sizeFormatted").ifBlank { "Varies" }
        val appObj = obj.optJSONObject("playApp")
        val playApp = if (appObj != null) {
            AppInfo(
                packageName = appObj.optString("packageName").ifBlank { pkg },
                name = appObj.optString("name").ifBlank { title },
                developer = appObj.optString("developer"),
                iconUrl = appObj.optString("iconUrl").takeIf { it.isNotBlank() } ?: iconUrl,
                summary = appObj.optString("summary"),
                description = appObj.optString("description"),
                changelog = appObj.optString("changelog").ifBlank { whatsNew },
                versionName = appObj.optString("versionName").ifBlank { newVersionName },
                versionCode = appObj.optLong("versionCode", 0L),
                sizeBytes = appObj.optLong("sizeBytes", 0L),
                rating = appObj.optDouble("rating", 0.0).toFloat(),
                category = appObj.optString("category"),
                apkUrl = appObj.optString("apkUrl").takeIf { it.isNotBlank() },
                apkName = appObj.optString("apkName"),
                source = appObj.optString("source").ifBlank { "play" },
                isInstalled = true,
                installState = InstallState.UPDATE,
                hasRealRatings = appObj.optBoolean("hasRealRatings", false),
                metadataSource = appObj.optString("metadataSource").ifBlank { "play-updates" },
                isFree = appObj.optBoolean("isFree", true),
                formattedPrice = appObj.optString("formattedPrice").takeIf { it.isNotBlank() }
            )
        } else {
            AppInfo(
                packageName = pkg,
                name = title,
                iconUrl = iconUrl,
                changelog = whatsNew,
                versionName = newVersionName,
                source = "play",
                isInstalled = true,
                installState = InstallState.UPDATE
            )
        }
        if (playApp.versionCode <= 0L && newVersionName.isBlank()) return null
        val originWarning = runCatching {
            UpdateOriginWarning.valueOf(obj.optString("originWarning"))
        }.getOrDefault(UpdateOriginWarning.NONE)
        return AppUpdateItem(
            packageName = pkg,
            title = title,
            iconUrl = iconUrl,
            installedVersionName = installedVersionName,
            newVersionName = newVersionName,
            whatsNew = whatsNew,
            sizeFormatted = sizeFormatted,
            playApp = playApp,
            originWarning = originWarning
        )
    }
}
