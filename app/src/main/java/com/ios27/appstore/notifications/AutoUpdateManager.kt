package com.ios27.appstore.notifications

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ios27.appstore.R
import com.ios27.appstore.data.network.ActiveNetworkTransport
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdateOriginWarning
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AutoUpdateScope
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SkippedUpdateEntry
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.InstallerMode
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates battery-friendly, network-policy-aware automatic updates for
 * installed apps & games via WorkManager (`6h` cadence) and throttled startup checks.
 */
object AutoUpdateManager {
    const val UNIQUE_WORK_NAME = "ios27_auto_update_apps_v1"
    const val AUTO_UPDATE_NOTIFICATION_ID = 34_100

    private const val TAG = "AutoUpdateManager"
    private const val PERIODIC_INTERVAL_HOURS = 6L
    private const val COOLDOWN_MS = 3L * 60L * 60L * 1000L
    private const val PER_APP_TIMEOUT_MS = 8L * 60L * 1000L
    private const val MAX_APPS_PER_RUN = 12
    private const val MAX_STANDARD_STAGED_PER_RUN = 2
    private const val ICON_LOAD_TIMEOUT_MS = 2_500L
    private const val DAY_MS = 86_400_000L

    private const val PREFS_NAME = "ios27_auto_update_state_v1"
    private const val KEY_LAST_RUN_MS = "last_auto_update_run_ms"
    private const val KEY_FAILED_DAY = "failed_targets_day"
    private const val KEY_FAILED_TARGETS = "failed_targets_set"
    private const val KEY_CONFLICT_PACKAGES = "signature_conflict_packages_set"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runMutex = Mutex()
    private val isRunning = AtomicBoolean(false)

    private enum class TransferOutcome {
        SUCCESS,
        FAILED,
        CANCELLED,
        PAUSED,
        PENDING_CONFIRMATION_OR_IDLE,
        TIMEOUT
    }

    /**
     * Pure policy filter for whether a candidate update is allowed by the user's
     * auto-update scope, ignored packages, and skipped-version state.
     */
    internal fun isAllowedByAutoUpdatePolicy(
        packageName: String,
        targetVersionCode: Long,
        targetVersionName: String,
        scope: AutoUpdateScope,
        selectedPackages: Set<String>,
        ignoredPackages: Set<String>,
        skippedByPackage: Map<String, SkippedUpdateEntry>
    ): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        if (pkg in ignoredPackages) return false
        if (IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = skippedByPackage[pkg],
                remoteVersionCode = targetVersionCode,
                remoteVersionName = targetVersionName
            )
        ) {
            return false
        }
        return when (scope) {
            AutoUpdateScope.ALL_APPS -> true
            AutoUpdateScope.SELECTED_APPS -> pkg in selectedPackages
        }
    }

    /** Schedules periodic WorkManager checks if enabled, or cancels existing work if disabled. */
    fun enqueueIfEnabled(context: Context, replaceExisting: Boolean = false) {
        val appContext = context.applicationContext
        runCatching { SettingsRepository.init(appContext) }
        val settings = SettingsRepository.settings.value
        if (!settings.autoUpdateAppsEnabled) {
            cancelScheduledWork(appContext)
            return
        }

        val networkType = when (settings.downloadNetworkMode) {
            DownloadNetworkMode.WIFI_ONLY -> NetworkType.UNMETERED
            DownloadNetworkMode.ANY_NETWORK,
            DownloadNetworkMode.MOBILE_DATA_ONLY -> NetworkType.CONNECTED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<AutoUpdateWorker>(
            PERIODIC_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()

        val policy = if (replaceExisting) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        runCatching {
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                policy,
                request
            )
        }.onFailure { error ->
            Log.w(TAG, "Failed to schedule AutoUpdateWorker", error)
        }
    }

    /** Cancels any scheduled periodic auto-update work. */
    fun cancelScheduledWork(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }

    /** Applies user toggle changes for Auto-Update Apps & Games immediately. */
    fun onAutoUpdateSettingChanged(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        if (enabled) {
            enqueueIfEnabled(appContext, replaceExisting = true)
            triggerCheckAsync(appContext, bypassCooldown = true)
        } else {
            cancelScheduledWork(appContext)
        }
    }

    /** Updates WorkManager network constraints when Download Network preference changes. */
    fun onDownloadNetworkModeChanged(context: Context, mode: DownloadNetworkMode) {
        val appContext = context.applicationContext
        if (SettingsRepository.settings.value.autoUpdateAppsEnabled) {
            enqueueIfEnabled(appContext, replaceExisting = true)
        }
    }

    /** Launches an asynchronous auto-update pass on [Dispatchers.IO]. */
    fun triggerCheckAsync(context: Context, bypassCooldown: Boolean = false) {
        val appContext = context.applicationContext
        scope.launch {
            runCatching {
                runAutoUpdatePass(appContext, bypassCooldown = bypassCooldown)
            }.onFailure { error ->
                if (error !is CancellationException) {
                    Log.w(TAG, "Async auto-update pass failed", error)
                }
            }
        }
    }

    /**
     * Evaluates network, battery, cooldown, and active queue guards, discovers available updates,
     * and processes them gently sequentially according to [InstallerEngine] privileges.
     */
    suspend fun runAutoUpdatePass(
        context: Context,
        bypassCooldown: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching { SettingsRepository.init(appContext) }
        runCatching { IgnoredUpdatesManager.init(appContext) }
        runCatching { BatterySaverManager.init(appContext) }
        runCatching { NetworkMonitor.init(appContext) }
        runCatching { InstallManager.init(appContext) }
        runCatching { InstallerEngine.init(appContext) }

        val settings = SettingsRepository.settings.value
        if (!settings.autoUpdateAppsEnabled) return@withContext false
        if (!bypassCooldown && BatterySaverManager.state.value.shouldPauseBackgroundChecks) {
            return@withContext false
        }
        if (!isNetworkAllowedForAutoUpdate(appContext, settings.downloadNetworkMode)) {
            return@withContext false
        }

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!bypassCooldown) {
            val lastRunMs = prefs.getLong(KEY_LAST_RUN_MS, 0L)
            if (lastRunMs > 0L && (System.currentTimeMillis() - lastRunMs) < COOLDOWN_MS) {
                return@withContext false
            }
        }

        if (!isRunning.compareAndSet(false, true)) return@withContext false
        try {
            runMutex.withLock {
                val currentSettings = SettingsRepository.settings.value
                if (!currentSettings.autoUpdateAppsEnabled) return@withLock false
                if (!isNetworkAllowedForAutoUpdate(appContext, currentSettings.downloadNetworkMode)) {
                    return@withLock false
                }

                runCatching { GooglePlayAuthManager.init(appContext) }
                runCatching { PurchasesRepository.init(appContext) }
                runCatching { InstalledAppsRepository.ensureStarted(appContext) }
                runCatching { InstalledPackageMonitor.ensureStarted(appContext) }
                runCatching { UpdatesRepository.ensureStarted(appContext) }

                InstallerEngine.refreshStatusAsync(appContext)
                val initialStatus = InstallerEngine.status.value
                if (initialStatus.mode != InstallerMode.STANDARD && !initialStatus.rootChecked) {
                    delay(400L)
                }

                val updates = UpdatesRepository.checkForUpdatesAndAwait(
                    appContext,
                    force = bypassCooldown
                )
                prefs.edit().putLong(KEY_LAST_RUN_MS, System.currentTimeMillis()).apply()
                if (updates.isEmpty()) return@withLock true

                val todayKey = System.currentTimeMillis() / DAY_MS
                val failedTargets = loadFailedTargetsForDay(prefs, todayKey).toMutableSet()
                val conflictPackages = prefs.getStringSet(KEY_CONFLICT_PACKAGES, emptySet())
                    ?.toMutableSet()
                    ?: mutableSetOf()
                val ignoredPackages = IgnoredUpdatesManager.ignoredPackages.value
                val skippedByPackage = IgnoredUpdatesManager.skippedByPackage.value
                val autoUpdateScope = currentSettings.autoUpdateScope
                val selectedPackages = currentSettings.autoUpdateSelectedPackages
                InstallSourceTracker.hydrateVersionHistory(appContext)
                val versionHistoryPackages = InstallSourceTracker.versionHistoryPackages.value
                val ownedPackages = PurchasesRepository.ownedPackages.value
                val pausedPackages = InstallManager.pausedDownloads.value.keys
                val progressMap = InstallManager.progressByPackage.value

                val eligible = updates.filter { item ->
                    val pkg = item.packageName.trim()
                    val phase = progressMap[pkg]?.phase
                    val inQueue = pkg in pausedPackages || isActiveOrPausedPhase(phase)
                    val targetKey = targetKey(pkg, item.playApp.versionCode)
                    val paidUnavailable = !item.playApp.isFree && pkg !in ownedPackages
                    val allowedByPolicy = isAllowedByAutoUpdatePolicy(
                        packageName = pkg,
                        targetVersionCode = item.playApp.versionCode,
                        targetVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                        scope = autoUpdateScope,
                        selectedPackages = selectedPackages,
                        ignoredPackages = ignoredPackages,
                        skippedByPackage = skippedByPackage
                    )
                    pkg.isNotEmpty() &&
                        pkg != appContext.packageName &&
                        allowedByPolicy &&
                        pkg !in versionHistoryPackages &&
                        item.originWarning == UpdateOriginWarning.NONE &&
                        pkg !in conflictPackages &&
                        !paidUnavailable &&
                        !inQueue &&
                        targetKey !in failedTargets
                }.take(MAX_APPS_PER_RUN)

                if (eligible.isEmpty()) return@withLock true

                val silentReady = InstallerEngine.status.value.isSilentReady
                if (silentReady) {
                    processSilentBatch(appContext, prefs, todayKey, failedTargets, conflictPackages, eligible)
                } else {
                    processStandardBatch(appContext, prefs, todayKey, failedTargets, conflictPackages, eligible)
                }
                true
            }
        } finally {
            isRunning.set(false)
        }
    }

    private suspend fun processSilentBatch(
        appContext: Context,
        prefs: android.content.SharedPreferences,
        todayKey: Long,
        failedTargets: MutableSet<String>,
        conflictPackages: MutableSet<String>,
        eligible: List<AppUpdateItem>
    ) {
        val succeeded = ArrayList<AppUpdateItem>()
        for (item in eligible) {
            val latestSettings = SettingsRepository.settings.value
            if (!latestSettings.autoUpdateAppsEnabled) break
            if (!isNetworkAllowedForAutoUpdate(appContext, latestSettings.downloadNetworkMode)) break
            val pkg = item.packageName
            if (!isAllowedByAutoUpdatePolicy(
                    packageName = pkg,
                    targetVersionCode = item.playApp.versionCode,
                    targetVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                    scope = latestSettings.autoUpdateScope,
                    selectedPackages = latestSettings.autoUpdateSelectedPackages,
                    ignoredPackages = IgnoredUpdatesManager.ignoredPackages.value,
                    skippedByPackage = IgnoredUpdatesManager.skippedByPackage.value
                )
            ) {
                continue
            }
            if (isPackageBusy(pkg)) continue

            InstallManager.markSilentAutoUpdate(pkg)
            val outcome = try {
                val forcedSource = UpdatesRepository.resolveUpdateForcedSource(appContext, item)
                InstallerEngine.startDownload(
                    item.playApp,
                    forcedSource = forcedSource,
                    bypassNetworkCheck = false
                )
                awaitTransferOutcome(pkg, PER_APP_TIMEOUT_MS)
            } finally {
                InstallManager.unmarkSilentAutoUpdate(pkg)
            }
            when (outcome) {
                TransferOutcome.SUCCESS -> succeeded.add(item)
                TransferOutcome.FAILED -> {
                    val failMsg = InstallManager.progressByPackage.value[pkg]?.message
                    if (InstallManager.isSignatureConflictMessage(failMsg)) {
                        conflictPackages.add(pkg)
                        prefs.edit().putStringSet(KEY_CONFLICT_PACKAGES, conflictPackages.toSet()).apply()
                    } else {
                        failedTargets.add(targetKey(pkg, item.playApp.versionCode))
                        saveFailedTargetsForDay(prefs, todayKey, failedTargets)
                    }
                }
                TransferOutcome.PAUSED,
                TransferOutcome.CANCELLED -> break
                TransferOutcome.PENDING_CONFIRMATION_OR_IDLE,
                TransferOutcome.TIMEOUT -> Unit
            }
        }

        if (succeeded.isNotEmpty()) {
            postAutoUpdatedNotification(appContext, succeeded)
        }
    }

    private suspend fun processStandardBatch(
        appContext: Context,
        prefs: android.content.SharedPreferences,
        todayKey: Long,
        failedTargets: MutableSet<String>,
        conflictPackages: MutableSet<String>,
        eligible: List<AppUpdateItem>
    ) {
        val maxStage = if (isAppInForeground(appContext)) 1 else MAX_STANDARD_STAGED_PER_RUN
        val succeeded = ArrayList<AppUpdateItem>()
        val remainingReady = ArrayList<AppUpdateItem>()
        var stagedCount = 0

        for (item in eligible) {
            val latestSettings = SettingsRepository.settings.value
            if (!latestSettings.autoUpdateAppsEnabled) break
            if (!isNetworkAllowedForAutoUpdate(appContext, latestSettings.downloadNetworkMode)) break

            val pkg = item.packageName
            if (!isAllowedByAutoUpdatePolicy(
                    packageName = pkg,
                    targetVersionCode = item.playApp.versionCode,
                    targetVersionName = item.newVersionName.ifBlank { item.playApp.versionName },
                    scope = latestSettings.autoUpdateScope,
                    selectedPackages = latestSettings.autoUpdateSelectedPackages,
                    ignoredPackages = IgnoredUpdatesManager.ignoredPackages.value,
                    skippedByPackage = IgnoredUpdatesManager.skippedByPackage.value
                )
            ) {
                continue
            }
            if (isPackageBusy(pkg)) continue

            if (stagedCount >= maxStage) {
                remainingReady.add(item)
                continue
            }

            stagedCount++
            InstallManager.markSilentAutoUpdate(pkg)
            val outcome = try {
                val forcedSource = UpdatesRepository.resolveUpdateForcedSource(appContext, item)
                InstallerEngine.startDownload(
                    item.playApp,
                    forcedSource = forcedSource,
                    bypassNetworkCheck = false
                )
                awaitTransferOutcome(pkg, PER_APP_TIMEOUT_MS)
            } finally {
                InstallManager.unmarkSilentAutoUpdate(pkg)
            }
            when (outcome) {
                TransferOutcome.SUCCESS -> succeeded.add(item)
                TransferOutcome.FAILED -> {
                    val failMsg = InstallManager.progressByPackage.value[pkg]?.message
                    if (InstallManager.isSignatureConflictMessage(failMsg)) {
                        conflictPackages.add(pkg)
                        prefs.edit().putStringSet(KEY_CONFLICT_PACKAGES, conflictPackages.toSet()).apply()
                    } else {
                        failedTargets.add(targetKey(pkg, item.playApp.versionCode))
                        saveFailedTargetsForDay(prefs, todayKey, failedTargets)
                    }
                }
                TransferOutcome.PAUSED,
                TransferOutcome.CANCELLED -> break
                TransferOutcome.PENDING_CONFIRMATION_OR_IDLE,
                TransferOutcome.TIMEOUT -> Unit
            }
        }

        if (succeeded.isNotEmpty()) {
            postAutoUpdatedNotification(appContext, succeeded)
        } else if (remainingReady.isNotEmpty()) {
            postUpdatesReadyNotification(appContext, remainingReady)
        }
    }

    private suspend fun awaitTransferOutcome(
        packageName: String,
        timeoutMs: Long
    ): TransferOutcome {
        var sawNonIdle = false
        val outcome = withTimeoutOrNull(timeoutMs) {
            var resolved: TransferOutcome? = null
            InstallManager.progressByPackage.first { byPackage ->
                val phase = byPackage[packageName]?.phase
                when {
                    phase == null -> {
                        if (sawNonIdle) {
                            resolved = TransferOutcome.PENDING_CONFIRMATION_OR_IDLE
                            true
                        } else {
                            false
                        }
                    }
                    phase == InstallPhase.SUCCESS -> {
                        resolved = TransferOutcome.SUCCESS
                        true
                    }
                    phase == InstallPhase.FAILED -> {
                        resolved = TransferOutcome.FAILED
                        true
                    }
                    phase == InstallPhase.CANCELLED -> {
                        resolved = TransferOutcome.CANCELLED
                        true
                    }
                    phase == InstallPhase.PAUSED -> {
                        if (sawNonIdle) {
                            resolved = TransferOutcome.PAUSED
                            true
                        } else {
                            false
                        }
                    }
                    phase == InstallPhase.IDLE -> {
                        if (sawNonIdle) {
                            resolved = TransferOutcome.PENDING_CONFIRMATION_OR_IDLE
                            true
                        } else {
                            false
                        }
                    }
                    else -> {
                        sawNonIdle = true
                        false
                    }
                }
            }
            resolved ?: TransferOutcome.TIMEOUT
        }
        return outcome ?: TransferOutcome.TIMEOUT
    }

    internal fun isNetworkAllowedForAutoUpdate(
        context: Context,
        mode: DownloadNetworkMode
    ): Boolean {
        val cm = runCatching {
            context.applicationContext.getSystemService(ConnectivityManager::class.java)
        }.getOrNull()
        val caps = runCatching {
            cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        }.getOrNull()

        if (caps != null) {
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (!hasInternet) return false
            val hasWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            val hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

            return when (mode) {
                DownloadNetworkMode.ANY_NETWORK -> true
                DownloadNetworkMode.WIFI_ONLY -> hasWifiOrEthernet || (isUnmetered && !hasCellular)
                DownloadNetworkMode.MOBILE_DATA_ONLY -> hasCellular && !hasWifiOrEthernet
            }
        }

        if (!NetworkMonitor.isOnline.value) return false
        val transport = NetworkMonitor.activeTransport.value
        return when (mode) {
            DownloadNetworkMode.ANY_NETWORK -> transport != ActiveNetworkTransport.NONE
            DownloadNetworkMode.WIFI_ONLY -> transport == ActiveNetworkTransport.WIFI
            DownloadNetworkMode.MOBILE_DATA_ONLY -> transport == ActiveNetworkTransport.CELLULAR
        }
    }

    private suspend fun postAutoUpdatedNotification(
        appContext: Context,
        updatedItems: List<AppUpdateItem>
    ) {
        if (updatedItems.isEmpty()) return
        if (!NotificationPermissionHelper.isPermissionGranted(appContext)) return
        NotificationChannels.ensureCreated(appContext)

        val lead = updatedItems.first()
        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        val title = locCtx.getString(R.string.notif_auto_updated_title)
        val body = if (updatedItems.size == 1) {
            val appName = lead.title.trim().ifBlank { lead.packageName }
            locCtx.getString(R.string.notif_auto_updated_text, appName)
        } else {
            locCtx.getString(R.string.notif_auto_updated_multi_text, updatedItems.size)
        }

        postAutoUpdateSummaryNotification(
            appContext = appContext,
            lead = lead,
            isSingle = updatedItems.size == 1,
            title = title,
            body = body
        )
    }

    private suspend fun postUpdatesReadyNotification(
        appContext: Context,
        readyItems: List<AppUpdateItem>
    ) {
        if (readyItems.isEmpty()) return
        if (!NotificationPermissionHelper.isPermissionGranted(appContext)) return
        NotificationChannels.ensureCreated(appContext)

        val lead = readyItems.first()
        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        val title = locCtx.getString(R.string.notif_auto_update_ready_title)
        val body = if (readyItems.size == 1) {
            val appName = lead.title.trim().ifBlank { lead.packageName }
            locCtx.getString(R.string.notif_auto_update_ready_text, appName)
        } else {
            locCtx.getString(R.string.notif_auto_updates_ready_text, readyItems.size)
        }

        postAutoUpdateSummaryNotification(
            appContext = appContext,
            lead = lead,
            isSingle = readyItems.size == 1,
            title = title,
            body = body
        )
    }

    private suspend fun postAutoUpdateSummaryNotification(
        appContext: Context,
        lead: AppUpdateItem,
        isSingle: Boolean,
        title: String,
        body: String
    ) {
        val iconBitmap = withTimeoutOrNull(ICON_LOAD_TIMEOUT_MS) {
            DownloadNotificationHelper.loadIconBitmapBlocking(
                appContext,
                lead.packageName,
                lead.iconUrl ?: lead.playApp.iconUrl
            )
        }
        val tapIntent = if (isSingle) {
            NotificationPermissionHelper.createOpenAppDetailPendingIntent(
                appContext,
                lead.packageName,
                AUTO_UPDATE_NOTIFICATION_ID
            )
        } else {
            NotificationPermissionHelper.createOpenUpdatesSheetPendingIntent(
                appContext,
                AUTO_UPDATE_NOTIFICATION_ID
            )
        }

        val notification = DownloadNotificationHelper.buildBaseNotification(
            context = appContext,
            channelId = NotificationChannels.CHANNEL_APP_UPDATES,
            smallIconRes = R.drawable.ic_stat_android_head,
            title = title,
            body = body,
            largeIcon = iconBitmap,
            ongoing = false,
            autoCancel = true,
            silent = false,
            contentIntent = tapIntent
        )
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            nm.notify(AUTO_UPDATE_NOTIFICATION_ID, notification)
        }
    }

    private fun isPackageBusy(packageName: String): Boolean {
        if (packageName in InstallManager.pausedDownloads.value) return true
        return isActiveOrPausedPhase(InstallManager.progressByPackage.value[packageName]?.phase)
    }

    private fun isActiveOrPausedPhase(phase: InstallPhase?): Boolean = when (phase) {
        InstallPhase.QUEUED,
        InstallPhase.CONNECTING,
        InstallPhase.DOWNLOADING,
        InstallPhase.INSTALLING,
        InstallPhase.PAUSED -> true
        else -> false
    }

    private fun targetKey(packageName: String, versionCode: Long): String =
        "$packageName:$versionCode"

    private fun loadFailedTargetsForDay(
        prefs: android.content.SharedPreferences,
        todayKey: Long
    ): Set<String> {
        val storedDay = prefs.getLong(KEY_FAILED_DAY, -1L)
        if (storedDay != todayKey) {
            prefs.edit()
                .putLong(KEY_FAILED_DAY, todayKey)
                .remove(KEY_FAILED_TARGETS)
                .apply()
            return emptySet()
        }
        return prefs.getStringSet(KEY_FAILED_TARGETS, emptySet())?.toSet() ?: emptySet()
    }

    private fun saveFailedTargetsForDay(
        prefs: android.content.SharedPreferences,
        todayKey: Long,
        targets: Set<String>
    ) {
        prefs.edit()
            .putLong(KEY_FAILED_DAY, todayKey)
            .putStringSet(KEY_FAILED_TARGETS, targets.toSet())
            .apply()
    }

    private fun isAppInForeground(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val ownPid = Process.myPid()
        val ownPkg = context.packageName
        am.runningAppProcesses?.any { proc ->
            (proc.pid == ownPid || proc.processName == ownPkg) &&
                proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } == true
    }.getOrDefault(false)
}
