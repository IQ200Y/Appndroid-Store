package com.ios27.appstore.installer.root

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Off-main-thread tracker of installed and launchable packages.
 *
 * Replaces synchronous `PackageManager.getLaunchIntentForPackage()` IPCs during
 * Compose recomposition and keeps live `packageName -> versionCode` snapshots
 * updated via package broadcasts and [InstallManager] completion hooks.
 */
object InstalledPackageMonitor {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)

    private val _launchablePackages = MutableStateFlow<Set<String>>(emptySet())
    val launchablePackages: StateFlow<Set<String>> = _launchablePackages.asStateFlow()

    private val _installedVersions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val installedVersions: StateFlow<Map<String, Long>> = _installedVersions.asStateFlow()

    @Volatile
    private var loaded: Boolean = false

    val isLoaded: Boolean get() = loaded

    fun ensureStarted(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        registerPackageReceiver(appContext)
        refreshAll(appContext)
    }

    /** Returns the live installed version map if loaded, or null before first scan. */
    fun currentInstalledVersions(): Map<String, Long>? =
        if (loaded) _installedVersions.value else null

    /** Re-queries all launchable and installed packages in background IPCs. */
    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val pm = appContext.packageManager
            val packages = queryLaunchablePackages(pm)
            val versions = queryInstalledVersions(pm)
            _installedVersions.value = versions
            loaded = true
            _launchablePackages.value = packages
        }
    }

    /** Updates a single package's launchable and installed-version status off the main thread. */
    fun refreshPackage(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        val appContext = context.applicationContext
        scope.launch {
            refreshPackageSync(appContext, packageName)
        }
    }

    /** Synchronously refreshes a single package's launchable state; invoke off the main thread. */
    fun refreshPackageSync(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        val pm = context.applicationContext.packageManager
        val launchable = runCatching {
            pm.getLaunchIntentForPackage(packageName) != null
        }.getOrDefault(false)
        val versionCode = queryPackageVersionCode(pm, packageName)
        applyPackageSnapshot(packageName = packageName, versionCode = versionCode, launchable = launchable)
    }

    /**
     * Publishes a package's installed-version and launchable state in strict order:
     * `_installedVersions` FIRST, `loaded = true` SECOND, `_launchablePackages` LAST,
     * so observers reacting to `launchablePackages` always see updated `currentInstalledVersions()`.
     */
    internal fun applyPackageSnapshot(
        packageName: String,
        versionCode: Long?,
        launchable: Boolean
    ) {
        if (packageName.isBlank()) return
        _installedVersions.update { current ->
            if (versionCode != null) current + (packageName to versionCode)
            else current - packageName
        }
        loaded = true
        _launchablePackages.update { current ->
            if (launchable) current + packageName else current - packageName
        }
    }

    internal fun resetForTesting() {
        loaded = false
        _installedVersions.value = emptyMap()
        _launchablePackages.value = emptySet()
    }

    private fun registerPackageReceiver(appContext: Context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED &&
                    !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                ) {
                    InstallManager.clearTransferStateOnUninstall(pkg)
                }
                refreshPackage(appContext, pkg)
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

    private fun queryInstalledVersions(pm: PackageManager): Map<String, Long> = runCatching {
        val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
        packages.associate { info -> info.packageName to versionCodeOf(info) }
    }.getOrDefault(emptyMap())

    private fun queryPackageVersionCode(pm: PackageManager, packageName: String): Long? = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        versionCodeOf(info)
    } catch (_: Throwable) {
        null
    }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
}
