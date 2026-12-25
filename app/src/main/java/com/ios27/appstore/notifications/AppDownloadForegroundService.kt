package com.ios27.appstore.notifications

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ios27.appstore.data.download.DownloadEtaRegistry
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground `dataSync` service keeping active app downloads and installations alive
 * across backgrounding while rendering throttled live progress notifications.
 */
class AppDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val throttler = DownloadNotificationThrottler()
    private val stateLock = Any()
    private var observerJob: Job? = null
    private var previousByPackage: Map<String, InstallProgress> = emptyMap()

    @Volatile
    private var latestStartId: Int = 0

    @Volatile
    private var activeForegroundId: Int = 0

    @Volatile
    private var activeForegroundPackage: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeServiceRef = WeakReference(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 14/15/16 requires synchronous startForeground() on every startForegroundService()
        // entry BEFORE checking whether work already paused or completed.
        latestStartId = startId
        NotificationChannels.ensureCreated(this)

        val isRefreshAction = intent?.action == ACTION_REFRESH_NOTIFICATION
        val silentBg = !SettingsRepository.settings.value.downloadNotificationsEnabled
        val initialMap = InstallManager.progressByPackage.value
        val fallbackCurrent = InstallManager.progress.value
        val presentation = resolvePresentation(this, initialMap, silentBg)

        val immediateId: Int
        val immediatePkg: String?
        val immediateNotification: Notification
        if (presentation != null) {
            immediateId = presentation.id
            immediatePkg = presentation.foregroundKey
            immediateNotification = presentation.notification
            presentation.seedThrottler(throttler)
        } else {
            val fallbackPkg = fallbackCurrent.packageName.takeIf { it.isNotBlank() }
            val fallbackActive = fallbackPkg != null && isActivePhase(fallbackCurrent.phase)
            immediateId = fallbackPkg?.let(DownloadNotificationHelper::downloadNotificationId)
                ?: DownloadNotificationHelper.FALLBACK_FOREGROUND_NOTIFICATION_ID
            immediatePkg = fallbackPkg
            immediateNotification = if (fallbackActive && fallbackPkg != null) {
                throttler.seed(
                    packageName = fallbackPkg,
                    phase = fallbackCurrent.phase,
                    hasDeterminateProgress = DownloadNotificationHelper.hasDeterminateProgress(fallbackCurrent)
                )
                DownloadNotificationHelper.buildProgressNotification(this, fallbackCurrent, silentBg)
            } else {
                DownloadNotificationHelper.buildStartingNotification(this, fallbackPkg, silentBg)
            }
        }

        promoteForeground(immediateId, immediatePkg, immediateNotification)

        val latestMap = InstallManager.progressByPackage.value
        val latest = InstallManager.progress.value
        val latestPkg = latest.packageName.takeIf { it.isNotBlank() }
        when {
            InstallManager.isTransferInFlight() -> {
                ensureObserverRunning()
                val latestSilentBg = !SettingsRepository.settings.value.downloadNotificationsEnabled
                val latestPres = resolvePresentation(this, latestMap, latestSilentBg)
                if (latestPres != null) {
                    val switched = synchronized(stateLock) {
                        activeForegroundId != latestPres.id || activeForegroundPackage != latestPres.foregroundKey
                    }
                    if (switched || isRefreshAction) {
                        latestPres.seedThrottler(throttler)
                        if (switched) {
                            promoteForeground(latestPres.id, latestPres.foregroundKey, latestPres.notification)
                        } else {
                            DownloadNotificationHelper.notifyDirect(this, latestPres.id, latestPres.notification)
                        }
                    }
                }
            }

            latest.phase == InstallPhase.PAUSED && latestPkg != null -> {
                throttler.reset(latestPkg)
                DownloadNotificationHelper.showPausedNotification(this, latest)
                detachForegroundAndStopIfLatest(startId)
                DownloadNotificationHelper.cancelMultiDownloadNotification(this)
                if (latestPkg != immediatePkg &&
                    (immediatePkg == null || !InstallManager.pausedDownloads.value.containsKey(immediatePkg))
                ) {
                    runCatching {
                        getSystemService(NotificationManager::class.java)?.cancel(immediateId)
                    }
                }
                if (!SettingsRepository.settings.value.downloadNotificationsEnabled) {
                    DownloadNotificationHelper.cancelActiveDownloadNotification(this, latestPkg)
                }
            }

            else -> {
                DownloadNotificationHelper.cancelMultiDownloadNotification(this)
                removeForegroundAndStopIfLatest(latestPkg ?: immediatePkg, startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        DownloadNotificationHelper.cancelMultiDownloadNotification(this)
        removeForegroundAndStopIfLatest(activeForegroundPackage, startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        DownloadNotificationHelper.cancelMultiDownloadNotification(this)
        removeForegroundAndStopIfLatest(activeForegroundPackage, startId)
    }

    override fun onDestroy() {
        if (activeServiceRef.get() === this) {
            activeServiceRef = WeakReference(null)
        }
        observerJob?.cancel()
        observerJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureObserverRunning() {
        if (observerJob?.isActive == true) return
        observerJob = serviceScope.launch {
            InstallManager.progressByPackage.collect { byPkg ->
                handleProgressSnapshot(byPkg)
            }
        }
    }

    private fun handleProgressSnapshot(byPkg: Map<String, InstallProgress>) {
        DownloadEtaRegistry.onProgressSnapshot(byPkg)
        val prev = synchronized(stateLock) {
            val p = previousByPackage
            previousByPackage = byPkg
            p
        }

        // Handle per-package transitions (paused / resumed / finished) without killing service
        // as long as other active or queued transfers exist.
        val activeOrQueued = byPkg.values.filter { isActivePhase(it.phase) }
        val inMultiMode = activeOrQueued.size >= 2
        val keys = prev.keys + byPkg.keys
        for (pkg in keys) {
            if (pkg.isBlank()) continue
            val oldState = prev[pkg]
            val newState = byPkg[pkg]
            if (newState?.phase == InstallPhase.PAUSED && oldState?.phase != InstallPhase.PAUSED) {
                throttler.reset(pkg)
                DownloadNotificationHelper.showPausedNotification(this, newState)
            } else if (oldState?.phase == InstallPhase.PAUSED && newState != null && isActivePhase(newState.phase)) {
                if (inMultiMode) {
                    DownloadNotificationHelper.cancelActiveDownloadNotification(this, pkg)
                }
            } else if (newState != null && !isActivePhase(newState.phase) && newState.phase != InstallPhase.PAUSED) {
                if (oldState?.phase != newState.phase) {
                    throttler.reset(pkg)
                }
            }
        }

        val silentBg = !SettingsRepository.settings.value.downloadNotificationsEnabled
        when {
            activeOrQueued.size >= 2 -> {
                val presentation = resolvePresentation(this, byPkg, silentBg) ?: return
                val switched = synchronized(stateLock) {
                    activeForegroundId != presentation.id || activeForegroundPackage != presentation.foregroundKey
                }
                if (switched ||
                    throttler.shouldEmit(
                        MULTI_FOREGROUND_PACKAGE_KEY,
                        presentation.throttlePhase,
                        hasDeterminateProgress = presentation.hasDeterminate
                    )
                ) {
                    if (switched) {
                        presentation.seedThrottler(throttler)
                        promoteForeground(presentation.id, presentation.foregroundKey, presentation.notification)
                    } else {
                        DownloadNotificationHelper.notifyDirect(this, presentation.id, presentation.notification)
                    }
                    // Clear stale per-package ongoing notifications once aggregate notification owns foreground.
                    for (item in activeOrQueued) {
                        if (!InstallManager.pausedDownloads.value.containsKey(item.packageName)) {
                            DownloadNotificationHelper.cancelActiveDownloadNotification(this, item.packageName)
                        }
                    }
                }
            }

            activeOrQueued.size == 1 -> {
                throttler.reset(MULTI_FOREGROUND_PACKAGE_KEY)
                val item = activeOrQueued.first()
                val targetId = DownloadNotificationHelper.downloadNotificationId(item.packageName)
                val switched = synchronized(stateLock) {
                    activeForegroundId != targetId || activeForegroundPackage != item.packageName
                }
                val hasDeterminate = DownloadNotificationHelper.hasDeterminateProgress(item)
                if (switched || throttler.shouldEmit(item.packageName, item.phase, hasDeterminateProgress = hasDeterminate)) {
                    val notif = DownloadNotificationHelper.buildProgressNotification(this, item, silentBg)
                    if (switched) {
                        throttler.seed(item.packageName, item.phase, hasDeterminateProgress = hasDeterminate)
                        promoteForeground(targetId, item.packageName, notif)
                    } else {
                        DownloadNotificationHelper.notifyDirect(this, targetId, notif)
                    }
                }
            }

            else -> {
                throttler.reset(MULTI_FOREGROUND_PACKAGE_KEY)
                if (!InstallManager.hasQueuedBatchTransfers() && !InstallManager.isTransferInFlight()) {
                    observerJob?.cancel()
                    observerJob = null
                    DownloadNotificationHelper.cancelMultiDownloadNotification(this)
                    if (InstallManager.pausedDownloads.value.isNotEmpty()) {
                        detachForegroundAndStopIfLatest(latestStartId)
                        if (!SettingsRepository.settings.value.downloadNotificationsEnabled) {
                            InstallManager.pausedDownloads.value.keys.forEach { pkg ->
                                DownloadNotificationHelper.cancelActiveDownloadNotification(this, pkg)
                            }
                        }
                    } else {
                        val lastEndedPkg = prev.keys.firstOrNull { pkg ->
                            val phase = byPkg[pkg]?.phase
                            phase == InstallPhase.CANCELLED || phase == InstallPhase.FAILED
                        }
                        removeForegroundAndStopIfLatest(lastEndedPkg, latestStartId)
                    }
                }
            }
        }
    }

    private fun promoteForeground(targetId: Int, pkg: String?, notification: Notification) {
        synchronized(stateLock) {
            val previousId = activeForegroundId
            val previousPkg = activeForegroundPackage
            ServiceCompat.startForeground(
                this,
                targetId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            val previousIsPaused = previousPkg != null &&
                previousPkg != MULTI_FOREGROUND_PACKAGE_KEY &&
                InstallManager.pausedDownloads.value.containsKey(previousPkg)
            if (previousId != 0 && previousId != targetId && !previousIsPaused) {
                runCatching {
                    getSystemService(NotificationManager::class.java)?.cancel(previousId)
                }
            }
            activeForegroundId = targetId
            activeForegroundPackage = pkg
        }
    }

    private fun stopIfMatchingPackage(packageName: String) {
        if (InstallManager.hasQueuedBatchTransfers() || InstallManager.isTransferInFlight()) {
            refreshOrPromoteActive(this)
            return
        }
        val currentActive = activeForegroundPackage
        if (currentActive == null ||
            currentActive == packageName ||
            currentActive == MULTI_FOREGROUND_PACKAGE_KEY
        ) {
            observerJob?.cancel()
            observerJob = null
            DownloadNotificationHelper.cancelMultiDownloadNotification(this)
            removeForegroundAndStopIfLatest(packageName.takeIf { it.isNotBlank() }, latestStartId)
        }
    }

    private fun detachForegroundAndStopIfLatest(startId: Int = latestStartId) {
        synchronized(stateLock) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
            activeForegroundId = 0
            activeForegroundPackage = null
        }
        runCatching { stopSelfResult(startId) }
    }

    private fun removeForegroundAndStopIfLatest(
        cancelPackage: String?,
        startId: Int = latestStartId
    ) {
        synchronized(stateLock) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            activeForegroundId = 0
            activeForegroundPackage = null
        }
        if (!cancelPackage.isNullOrBlank() &&
            cancelPackage != MULTI_FOREGROUND_PACKAGE_KEY &&
            !InstallManager.pausedDownloads.value.containsKey(cancelPackage)
        ) {
            DownloadNotificationHelper.cancelActiveDownloadNotification(this, cancelPackage)
        }
        runCatching { stopSelfResult(startId) }
    }

    private fun isActivePhase(phase: InstallPhase): Boolean =
        phase == InstallPhase.QUEUED ||
            phase == InstallPhase.CONNECTING ||
            phase == InstallPhase.DOWNLOADING ||
            phase == InstallPhase.INSTALLING

    private data class ForegroundPresentation(
        val id: Int,
        val foregroundKey: String,
        val notification: Notification,
        val throttlePhase: InstallPhase,
        val hasDeterminate: Boolean
    ) {
        fun seedThrottler(throttler: DownloadNotificationThrottler) {
            throttler.seed(
                packageName = foregroundKey,
                phase = throttlePhase,
                hasDeterminateProgress = hasDeterminate
            )
        }
    }

    private fun resolvePresentation(
        context: Context,
        byPkg: Map<String, InstallProgress>,
        silentBg: Boolean
    ): ForegroundPresentation? {
        val activeOrQueued = byPkg.values.filter { isActivePhase(it.phase) }
        if (activeOrQueued.isEmpty()) return null
        if (activeOrQueued.size == 1) {
            val single = activeOrQueued.first()
            return ForegroundPresentation(
                id = DownloadNotificationHelper.downloadNotificationId(single.packageName),
                foregroundKey = single.packageName,
                notification = DownloadNotificationHelper.buildProgressNotification(context, single, silentBg),
                throttlePhase = single.phase,
                hasDeterminate = DownloadNotificationHelper.hasDeterminateProgress(single)
            )
        }
        val active = activeOrQueued.filter { it.phase != InstallPhase.QUEUED }
        val queued = activeOrQueued.filter { it.phase == InstallPhase.QUEUED }
        val throttlePhase = if (active.any { it.phase == InstallPhase.DOWNLOADING }) {
            InstallPhase.DOWNLOADING
        } else {
            InstallPhase.CONNECTING
        }
        val hasDet = active.any {
            it.phase == InstallPhase.DOWNLOADING && DownloadNotificationHelper.hasDeterminateProgress(it)
        }
        return ForegroundPresentation(
            id = DownloadNotificationHelper.MULTI_DOWNLOAD_NOTIFICATION_ID,
            foregroundKey = MULTI_FOREGROUND_PACKAGE_KEY,
            notification = DownloadNotificationHelper.buildAggregateProgressNotification(
                context,
                active,
                queued,
                silentBg
            ),
            throttlePhase = throttlePhase,
            hasDeterminate = hasDet
        )
    }

    companion object {
        private const val TAG = "AppDownloadFGS"
        private const val MULTI_FOREGROUND_PACKAGE_KEY = "__multi_downloads__"
        const val ACTION_REFRESH_NOTIFICATION =
            "com.ios27.appstore.notifications.ACTION_REFRESH_NOTIFICATION"

        @Volatile
        private var activeServiceRef: WeakReference<AppDownloadForegroundService?> = WeakReference(null)

        /** Promotes or starts [AppDownloadForegroundService] for an active or resumed transfer. */
        fun startTransfer(context: Context) {
            startTransferWithAction(context, action = null)
        }

        /**
         * Safely re-emits the live progress notification on an active foreground service
         * (for example right after `POST_NOTIFICATIONS` permission is granted), or promotes
         * the service if a transfer is in flight without an active foreground instance.
         */
        fun refreshOrPromoteActive(context: Context) {
            val appContext = context.applicationContext
            NotificationChannels.ensureCreated(appContext)
            val active = activeServiceRef.get()
            val byPkg = InstallManager.progressByPackage.value
            val silentBg = !SettingsRepository.settings.value.downloadNotificationsEnabled
            if (active != null && byPkg.values.any { active.isActivePhase(it.phase) }) {
                val presentation = active.resolvePresentation(appContext, byPkg, silentBg)
                if (presentation != null) {
                    presentation.seedThrottler(active.throttler)
                    val sameForegroundTarget = synchronized(active.stateLock) {
                        active.activeForegroundId == presentation.id &&
                            active.activeForegroundPackage == presentation.foregroundKey
                    }
                    if (sameForegroundTarget) {
                        DownloadNotificationHelper.notifyDirect(appContext, presentation.id, presentation.notification)
                    } else {
                        startTransferWithAction(appContext, ACTION_REFRESH_NOTIFICATION)
                    }
                    active.ensureObserverRunning()
                    return
                }
            }
            if (InstallManager.isTransferInFlight()) {
                startTransferWithAction(appContext, ACTION_REFRESH_NOTIFICATION)
            }
        }

        private fun startTransferWithAction(context: Context, action: String?) {
            val appContext = context.applicationContext
            NotificationChannels.ensureCreated(appContext)
            val intent = Intent(appContext, AppDownloadForegroundService::class.java).apply {
                if (action != null) this.action = action
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }.onFailure { err ->
                runCatching { Log.w(TAG, "Unable to start foreground download service", err) }
            }
        }

        /** Stops the foreground service cleanly when backgrounded confirmation notification takes over. */
        internal fun stopForPendingConfirmation(context: Context, packageName: String) {
            activeServiceRef.get()?.stopIfMatchingPackage(packageName)
                ?: DownloadNotificationHelper.cancelActiveDownloadNotification(context, packageName)
        }
    }
}