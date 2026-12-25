package com.ios27.appstore.data.repository

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkSizeBytes: Long,
    val sizeFormatted: String,
    val isGame: Boolean,
    val installedTimeMillis: Long,
    val installSourceDisplay: String = "System / Pre-installed",
    val installedByThisStore: Boolean = false,
    val authoritativeInstallerPackage: String? = null
)

internal data class SourceResolution(
    val display: String,
    val installedByThisStore: Boolean
)

/**
 * Off-main-thread repository of user-visible installed apps and games, paired with a
 * bounded 300-entry `96x96px` [ImageBitmap] [LruCache] decoded strictly on [Dispatchers.IO].
 */
object InstalledAppsRepository {
    private const val MAX_ICON_CACHE_ENTRIES = 300
    private const val ICON_SIZE_PX = 96

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val receiverRegistered = AtomicBoolean(false)
    private val refreshInFlight = AtomicBoolean(false)
    private val refreshQueued = AtomicBoolean(false)

    @Volatile
    internal var hasCompletedInitialScan: Boolean = false
        private set

    private val iconCache: LruCache<String, ImageBitmap> by lazy {
        LruCache(MAX_ICON_CACHE_ENTRIES)
    }

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** Fast O(1) non-blocking icon lookup for Compose list items. */
    fun peekCachedIcon(packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        return iconCache.get(packageName)
    }

    /** Decodes and caches a `96x96px` [ImageBitmap] off the main thread on [Dispatchers.IO]. */
    suspend fun loadAppIcon(context: Context, packageName: String): ImageBitmap? =
        withContext(Dispatchers.IO) {
            if (packageName.isBlank()) return@withContext null
            iconCache.get(packageName)?.let { return@withContext it }
            val pm = context.applicationContext.packageManager
            val drawable = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
                ?: return@withContext null
            runCatching {
                val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
                drawable.draw(canvas)
                val imageBitmap = bitmap.asImageBitmap()
                iconCache.put(packageName, imageBitmap)
                imageBitmap
            }.getOrNull()
        }

    /** Starts package broadcast & monitor observers and kicks off an initial off-main scan. */
    fun ensureStarted(context: Context) {
        val appContext = context.applicationContext
        InstalledPackageMonitor.ensureStarted(appContext)
        if (!started.compareAndSet(false, true)) return

        registerPackageReceiver(appContext)
        refreshInstalledApps(appContext)
        scope.launch {
            InstalledPackageMonitor.installedVersions
                .drop(1)
                .collect {
                    refreshInstalledApps(appContext)
                }
        }
    }

    /** Triggers an off-main scan of installed user-visible apps and games. */
    fun refreshInstalledApps(context: Context) {
        val appContext = context.applicationContext
        if (!refreshInFlight.compareAndSet(false, true)) {
            refreshQueued.set(true)
            return
        }
        scope.launch {
            _isLoading.value = true
            try {
                do {
                    refreshQueued.set(false)
                    val scanned = scanInstalledAppsSync(appContext)
                    _installedApps.value = scanned
                    hasCompletedInitialScan = true
                } while (refreshQueued.getAndSet(false))
            } finally {
                _isLoading.value = false
                refreshInFlight.set(false)
                if (refreshQueued.getAndSet(false)) {
                    refreshInstalledApps(appContext)
                }
            }
        }
    }

    /** Synchronously scans installed apps; invoke only from a background/IO thread. */
    internal suspend fun scanInstalledAppsBlocking(context: Context): List<InstalledAppItem> =
        withContext(Dispatchers.IO) {
            val scanned = scanInstalledAppsSync(context.applicationContext)
            _installedApps.value = scanned
            hasCompletedInitialScan = true
            scanned
        }

    private fun scanInstalledAppsSync(appContext: Context): List<InstalledAppItem> {
        val pm = appContext.packageManager
        val ownPackage = appContext.packageName
        val packages = queryInstalledPackages(pm)
        if (packages.isEmpty()) return emptyList()
        val storeManagedPackages = InstallSourceTracker.getStoreManagedPackages(appContext)
        val launchablePackages = queryLaunchablePackages(pm)

        val items = ArrayList<InstalledAppItem>(packages.size / 3)
        for (info in packages) {
            val pkg = info.packageName.takeIf { it.isNotBlank() } ?: continue
            val appInfo = info.applicationInfo ?: continue
            val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystemApp = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val isOwnPackage = pkg == ownPackage
            if (isOwnPackage) continue

            val hasLaunchIntent = pkg in launchablePackages ||
                runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
            if (!isUserVisibleApp(isSystemApp, isUpdatedSystemApp, hasLaunchIntent, isOwnPackage)) {
                continue
            }

            val versionCode = versionCodeOf(info)
            val versionName = info.versionName?.trim()?.takeIf { it.isNotBlank() }
                ?: versionCode.toString()
            val appName = runCatching { appInfo.loadLabel(pm).toString() }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: pkg
            val apkSizeBytes = computeApkSizeBytes(appInfo)
            val isGame = isGameApp(appInfo)
            val sourceResolution = resolveAppInstallSource(
                appContext = appContext,
                pm = pm,
                packageName = pkg,
                ownPackage = ownPackage,
                versionCode = versionCode,
                versionName = versionName
            )
            val authoritativeInstaller = InstallSourceFilter.resolveAuthoritativeInstaller(
                pm = pm,
                ownPackage = ownPackage,
                packageName = pkg,
                storeManagedPackages = storeManagedPackages
            )

            items += InstalledAppItem(
                packageName = pkg,
                appName = appName,
                versionName = versionName,
                versionCode = versionCode,
                apkSizeBytes = apkSizeBytes,
                sizeFormatted = formatApkSize(apkSizeBytes),
                isGame = isGame,
                installedTimeMillis = info.firstInstallTime,
                installSourceDisplay = sourceResolution.display,
                installedByThisStore = sourceResolution.installedByThisStore,
                authoritativeInstallerPackage = authoritativeInstaller
            )
        }
        items.sortBy { it.appName.lowercase(Locale.ROOT) }
        return items
    }

    private fun registerPackageReceiver(appContext: Context) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart?.takeIf { it.isNotBlank() }
                if (pkg != null) {
                    iconCache.remove(pkg)
                    if (intent.action == Intent.ACTION_PACKAGE_REMOVED &&
                        !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    ) {
                        com.ios27.appstore.installer.root.InstallManager.clearTransferStateOnUninstall(pkg)
                    }
                }
                refreshInstalledApps(appContext)
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(receiver, filter)
            }
        }
    }

    private fun queryInstalledPackages(pm: PackageManager): List<PackageInfo> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
    }.getOrDefault(emptyList())

    private fun queryLaunchablePackages(pm: PackageManager): Set<String> = runCatching {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        activities.mapNotNullTo(HashSet(activities.size)) { it.activityInfo?.packageName }
    }.getOrDefault(emptySet())

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun computeApkSizeBytes(appInfo: ApplicationInfo): Long {
        var total = 0L
        appInfo.sourceDir?.takeIf { it.isNotBlank() }?.let { path ->
            total += runCatching { File(path).length() }.getOrDefault(0L).coerceAtLeast(0L)
        }
        appInfo.splitSourceDirs?.forEach { splitPath ->
            if (!splitPath.isNullOrBlank()) {
                total += runCatching { File(splitPath).length() }.getOrDefault(0L).coerceAtLeast(0L)
            }
        }
        return total
    }

    private fun isGameApp(appInfo: ApplicationInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            appInfo.category == ApplicationInfo.CATEGORY_GAME
        ) {
            return true
        }
        @Suppress("DEPRECATION")
        return (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
    }

    private fun resolveAppInstallSource(
        appContext: Context,
        pm: PackageManager,
        packageName: String,
        ownPackage: String,
        versionCode: Long,
        versionName: String
    ): SourceResolution {
        val provenance = InstallSourceTracker.getProvenance(appContext, packageName)
        if (provenance != null &&
            InstallSourceTracker.doesProvenanceMatchInstalled(provenance, versionCode, versionName)
        ) {
            return SourceResolution(
                display = provenance.formatDisplay(),
                installedByThisStore = true
            )
        }

        val installerPkg = querySystemInstallerPackage(pm, packageName)
        return resolveSystemInstallerDisplay(
            installerPackage = installerPkg,
            ownPackage = ownPackage
        ) { pkgName ->
            runCatching {
                val installerInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkgName, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkgName, 0)
                }
                installerInfo.loadLabel(pm).toString()
            }.getOrNull()
        }
    }

    private fun querySystemInstallerPackage(pm: PackageManager, packageName: String): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                pm.getInstallSourceInfo(packageName).let { info ->
                    info.installingPackageName ?: info.initiatingPackageName
                }
            }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            runCatching { pm.getInstallerPackageName(packageName) }.getOrNull()
        }

    internal fun resolveSystemInstallerDisplay(
        installerPackage: String?,
        ownPackage: String,
        labelResolver: (String) -> String? = { null }
    ): SourceResolution {
        val normalized = installerPackage?.trim()?.takeIf { it.isNotEmpty() }
            ?: return SourceResolution(
                display = "System / Pre-installed",
                installedByThisStore = false
            )
        if (normalized == ownPackage) {
            return SourceResolution(
                display = "App Store (Installed earlier)",
                installedByThisStore = true
            )
        }
        return when (normalized) {
            "com.android.vending" -> SourceResolution("Google Play Store", installedByThisStore = false)
            "com.sec.android.app.samsungapps" -> SourceResolution("Samsung Galaxy Store", installedByThisStore = false)
            "com.google.android.packageinstaller",
            "com.android.packageinstaller" -> SourceResolution("Manual APK (Package Installer)", installedByThisStore = false)
            "com.apkpure.aegon" -> SourceResolution("APKPure App", installedByThisStore = false)
            "org.fdroid.fdroid",
            "org.fdroid.basic" -> SourceResolution("F-Droid", installedByThisStore = false)
            "cm.aptoide.pt" -> SourceResolution("Aptoide", installedByThisStore = false)
            else -> {
                val label = runCatching { labelResolver(normalized)?.trim()?.takeIf { it.isNotEmpty() } }
                    .getOrNull()
                SourceResolution(
                    display = label ?: normalized,
                    installedByThisStore = false
                )
            }
        }
    }

    internal fun isUserVisibleApp(
        isSystemApp: Boolean,
        isUpdatedSystemApp: Boolean,
        hasLaunchIntent: Boolean,
        isOwnPackage: Boolean
    ): Boolean {
        if (isOwnPackage) return false
        return !isSystemApp || hasLaunchIntent
    }

    internal fun formatApkSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> {
                val kb = bytes / 1024.0
                val num = if (kb >= 100.0) {
                    String.format(Locale.US, "%.0f", kb)
                } else {
                    String.format(Locale.US, "%.1f", kb).removeSuffix(".0")
                }
                "$num KB"
            }
            bytes < 1024L * 1024L * 1024L -> {
                val mb = bytes / (1024.0 * 1024.0)
                val num = if (mb >= 100.0) {
                    String.format(Locale.US, "%.0f", mb)
                } else {
                    String.format(Locale.US, "%.1f", mb).removeSuffix(".0")
                }
                "$num MB"
            }
            else -> {
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                val num = String.format(Locale.US, "%.1f", gb).removeSuffix(".0")
                "$num GB"
            }
        }
    }
}
