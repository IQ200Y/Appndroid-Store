package com.ios27.appstore.notifications

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.core.app.NotificationCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.ios27.appstore.R
import com.ios27.appstore.data.download.DownloadEtaFormatter
import com.ios27.appstore.data.download.DownloadEtaRegistry
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import com.ios27.appstore.installer.root.PausedDownloadState
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Per-package throttling gate that limits continuous [InstallPhase.DOWNLOADING]
 * notification updates to once per [minIntervalMs] while passing phase changes
 * and first determinate byte transitions immediately.
 */
class DownloadNotificationThrottler(
    private val minIntervalMs: Long = PROGRESS_THROTTLE_MS
) {
    private val lock = Any()
    private val lastEmitMillis = HashMap<String, Long>()
    private val lastPhase = HashMap<String, InstallPhase>()
    private val lastDeterminate = HashMap<String, Boolean>()

    /**
     * Seeds throttling state for [packageName] when a synchronous `startForeground` call
     * has already published a notification for [phase].
     */
    @JvmOverloads
    fun seed(
        packageName: String,
        phase: InstallPhase,
        nowMillis: Long = System.currentTimeMillis(),
        hasDeterminateProgress: Boolean = false
    ) {
        if (packageName.isBlank()) return
        synchronized(lock) {
            lastPhase[packageName] = phase
            lastEmitMillis[packageName] = nowMillis
            lastDeterminate[packageName] = phase == InstallPhase.DOWNLOADING && hasDeterminateProgress
        }
    }

    /**
     * Returns `true` when [phase] for [packageName] should publish a notification update at [nowMillis].
     *
     * Any transition into a new phase or first determinate byte transition inside
     * [InstallPhase.DOWNLOADING] emits immediately (`0ms` delay).
     */
    @JvmOverloads
    fun shouldEmit(
        packageName: String,
        phase: InstallPhase,
        nowMillis: Long = System.currentTimeMillis(),
        hasDeterminateProgress: Boolean = false
    ): Boolean {
        if (packageName.isBlank()) return false
        synchronized(lock) {
            val prevPhase = lastPhase[packageName]
            val isDeterminate = phase == InstallPhase.DOWNLOADING && hasDeterminateProgress
            if (prevPhase == null || prevPhase != phase) {
                lastPhase[packageName] = phase
                lastEmitMillis[packageName] = nowMillis
                lastDeterminate[packageName] = isDeterminate
                return true
            }
            if (phase == InstallPhase.DOWNLOADING) {
                val prevDeterminate = lastDeterminate[packageName] ?: false
                if (!prevDeterminate && isDeterminate) {
                    lastDeterminate[packageName] = true
                    lastEmitMillis[packageName] = nowMillis
                    return true
                }
                val prevTs = lastEmitMillis[packageName] ?: 0L
                if (nowMillis - prevTs >= minIntervalMs) {
                    lastEmitMillis[packageName] = nowMillis
                    lastDeterminate[packageName] = prevDeterminate || isDeterminate
                    return true
                }
                return false
            }
            val prevTs = lastEmitMillis[packageName] ?: 0L
            if (nowMillis - prevTs >= minIntervalMs) {
                lastEmitMillis[packageName] = nowMillis
                return true
            }
            return false
        }
    }

    /** Clears recorded throttling state for [packageName], or all packages when null. */
    fun reset(packageName: String? = null) {
        synchronized(lock) {
            if (packageName == null) {
                lastEmitMillis.clear()
                lastPhase.clear()
                lastDeterminate.clear()
            } else {
                lastEmitMillis.remove(packageName)
                lastPhase.remove(packageName)
                lastDeterminate.remove(packageName)
            }
        }
    }

    companion object {
        const val PROGRESS_THROTTLE_MS = 1_000L
    }
}

/**
 * Pure formatting, deterministic ID generation, bounded app-icon bitmap caching,
 * and unified [NotificationCompat] builder helpers for download/install notifications.
 */
object DownloadNotificationHelper {
    const val FALLBACK_FOREGROUND_NOTIFICATION_ID = 27_000
    const val MULTI_DOWNLOAD_NOTIFICATION_ID = 27_099
    private const val MAX_ICON_CACHE_ENTRIES = 48
    private const val ICON_BITMAP_SIZE_PX = 192
    private const val KB_BYTES = 1024L
    private const val MB_BYTES = 1024L * 1024L
    private const val GB_BYTES = 1024L * 1024L * 1024L

    private val iconScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightIconLoads = ConcurrentHashMap.newKeySet<String>()
    private val iconBitmapCache = object : LruCache<String, Bitmap>(MAX_ICON_CACHE_ENTRIES) {}

    /** Deterministic notification ID for active or paused downloads of [packageName]. */
    fun downloadNotificationId(packageName: String): Int =
        27_100 + (packageName.hashCode() and 0x0FFF)

    /** Deterministic notification ID for install completion and confirmation prompts of [packageName]. */
    fun completionNotificationId(packageName: String): Int =
        29_100 + (packageName.hashCode() and 0x0FFF)

    /** Resolves an integer percentage `0..100` from byte counts or [InstallProgress.progress]. */
    fun resolveProgressPercent(progress: InstallProgress): Int = when {
        progress.totalBytes > 0L && progress.bytesDownloaded > 0L ->
            ((progress.bytesDownloaded.toDouble() / progress.totalBytes.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
        else -> (progress.progress.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)
    }

    /** True when [progress] carries determinate byte counts or a positive progress fraction. */
    fun hasDeterminateProgress(progress: InstallProgress): Boolean =
        progress.totalBytes > 0L || progress.bytesDownloaded > 0L || progress.progress > 0f

    /** True when the notification progress bar should render in indeterminate mode. */
    fun isIndeterminateProgress(progress: InstallProgress): Boolean = when (progress.phase) {
        InstallPhase.QUEUED,
        InstallPhase.CONNECTING,
        InstallPhase.INSTALLING -> true
        InstallPhase.DOWNLOADING -> progress.totalBytes <= 0L && progress.progress <= 0f
        else -> false
    }

    /** Formats human-readable notification body copy for any [InstallProgress] snapshot. */
    @JvmOverloads
    fun formatProgressText(
        progress: InstallProgress,
        context: Context? = null,
        etaSeconds: Long? = null
    ): String {
        val locCtx = context?.let { AppLanguageManager.createLocalizedContext(it) }
        return when (progress.phase) {
            InstallPhase.QUEUED ->
                locCtx?.getString(R.string.notif_queued_waiting) ?: "Queued · Waiting..."
            InstallPhase.CONNECTING ->
                locCtx?.getString(R.string.notif_connecting) ?: "Connecting..."
            InstallPhase.DOWNLOADING -> {
                val percent = resolveProgressPercent(progress)
                val baseText = when {
                    progress.totalBytes > 0L -> {
                        val sizePair = formatProgressSizePair(progress.bytesDownloaded, progress.totalBytes)
                        locCtx?.getString(R.string.notif_downloading_pct_size, percent, sizePair)
                            ?: "Downloading · $percent% ($sizePair)"
                    }
                    progress.bytesDownloaded > 0L -> {
                        val singleSize = formatSingleSize(progress.bytesDownloaded)
                        locCtx?.getString(R.string.notif_downloading_size, singleSize)
                            ?: "Downloading · $singleSize"
                    }
                    progress.progress > 0f -> {
                        locCtx?.getString(R.string.notif_downloading_pct, percent)
                            ?: "Downloading · $percent%"
                    }
                    else -> locCtx?.getString(R.string.notif_connecting) ?: "Connecting..."
                }
                if (etaSeconds != null && etaSeconds > 0L && progress.totalBytes > 0L) {
                    val etaText = if (context != null) {
                        DownloadEtaFormatter.formatCompact(context, etaSeconds)
                    } else {
                        DownloadEtaFormatter.formatCompactFallback(etaSeconds)
                    }
                    "$baseText · $etaText"
                } else {
                    baseText
                }
            }
            InstallPhase.PAUSED -> {
                val percent = resolveProgressPercent(progress)
                locCtx?.getString(R.string.notif_paused_pct, percent) ?: "Paused · $percent%"
            }
            InstallPhase.INSTALLING ->
                locCtx?.getString(R.string.notif_installing) ?: "Installing..."
            InstallPhase.SUCCESS ->
                locCtx?.getString(R.string.notif_installed_success) ?: "Installed successfully"
            InstallPhase.FAILED -> progress.message.ifBlank {
                locCtx?.getString(R.string.notif_install_failed) ?: "Installation failed"
            }
            InstallPhase.CANCELLED ->
                locCtx?.getString(R.string.notif_cancelled) ?: "Cancelled"
            InstallPhase.IDLE ->
                locCtx?.getString(R.string.notif_starting_download) ?: "Starting download..."
        }
    }

    private fun formatProgressSizePair(downloaded: Long, total: Long): String {
        val safeDl = downloaded.coerceAtLeast(0L)
        val safeTotal = total.coerceAtLeast(1L)
        return when {
            safeTotal >= GB_BYTES -> String.format(
                Locale.US,
                "%.2f / %.2f GB",
                safeDl / GB_BYTES.toDouble(),
                safeTotal / GB_BYTES.toDouble()
            )
            safeTotal >= MB_BYTES -> String.format(
                Locale.US,
                "%.1f / %.1f MB",
                safeDl / MB_BYTES.toDouble(),
                safeTotal / MB_BYTES.toDouble()
            )
            safeTotal >= KB_BYTES -> String.format(
                Locale.US,
                "%.0f / %.0f KB",
                safeDl / KB_BYTES.toDouble(),
                safeTotal / KB_BYTES.toDouble()
            )
            else -> "$safeDl / $safeTotal B"
        }
    }

    private fun formatSingleSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= GB_BYTES -> String.format(Locale.US, "%.2f GB", safe / GB_BYTES.toDouble())
            safe >= MB_BYTES -> String.format(Locale.US, "%.1f MB", safe / MB_BYTES.toDouble())
            safe >= KB_BYTES -> String.format(Locale.US, "%.0f KB", safe / KB_BYTES.toDouble())
            else -> "$safe B"
        }
    }

    /** Returns an already-cached non-recycled [Bitmap] for [packageName] or null on cache miss. */
    fun cachedIconBitmap(packageName: String, iconUrl: String?): Bitmap? {
        if (packageName.isBlank()) return null
        val key = iconCacheKey(packageName, iconUrl)
        return iconBitmapCache.get(key)?.takeIf { !it.isRecycled }
            ?: iconBitmapCache.get(packageName)?.takeIf { !it.isRecycled }
    }

    /**
     * Loads and caches an app icon bitmap off the main thread via Coil / OkHttp / PackageManager.
     * Safe to invoke from [Dispatchers.IO] workers such as [SmartRecommendationEngine].
     */
    suspend fun loadIconBitmapBlocking(
        context: Context,
        packageName: String,
        iconUrl: String?
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (packageName.isBlank()) return@withContext null
        cachedIconBitmap(packageName, iconUrl)?.let { return@withContext it }

        val appContext = context.applicationContext
        val key = iconCacheKey(packageName, iconUrl)
        val cleanUrl = iconUrl?.trim()?.takeIf { it.isNotBlank() }

        // Check local PackageManager FIRST (0ms, zero network dependency for already-installed apps & updates),
        // then Coil (allowHardware(false)) + raw URL + OkHttp fallback for brand-new uninstalled apps.
        val bitmap = loadFromPackageManager(appContext, packageName)
            ?: if (cleanUrl != null) {
                fetchViaCoil(appContext, cleanUrl)
                    ?: rawPlayImageUrl(cleanUrl).takeIf { it != cleanUrl }?.let { fetchViaCoil(appContext, it) }
                    ?: fetchViaOkHttp(cleanUrl)
            } else {
                null
            }

        if (bitmap != null && !bitmap.isRecycled && bitmap.config != Bitmap.Config.HARDWARE) {
            iconBitmapCache.put(key, bitmap)
            iconBitmapCache.put(packageName, bitmap)
        }
        bitmap
    }

    /** Triggers an asynchronous icon load on [Dispatchers.IO] and runs [onLoaded] when cached. */
    fun ensureIconLoadedAsync(
        context: Context,
        packageName: String,
        iconUrl: String?,
        onLoaded: (Bitmap) -> Unit
    ) {
        if (packageName.isBlank()) return
        cachedIconBitmap(packageName, iconUrl)?.let { return }
        val key = iconCacheKey(packageName, iconUrl)
        if (!inFlightIconLoads.add(key)) return
        val appContext = context.applicationContext
        iconScope.launch {
            try {
                val bitmap = loadIconBitmapBlocking(appContext, packageName, iconUrl)
                if (bitmap != null && !bitmap.isRecycled) {
                    onLoaded(bitmap)
                }
            } finally {
                inFlightIconLoads.remove(key)
            }
        }
    }

    /** Builds a minimal immediate foreground notification safe for synchronous `startForeground`. */
    fun buildStartingNotification(
        context: Context,
        packageName: String?,
        silentBg: Boolean
    ): Notification {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val app = packageName?.takeIf { it.isNotBlank() }?.let(InstallManager::appMetadataFor)
        val title = if (silentBg) {
            locCtx.getString(R.string.notif_download_in_progress)
        } else if (!packageName.isNullOrBlank()) {
            resolveAppDisplayName(context, packageName, app)
        } else {
            locCtx.getString(R.string.common_app_store)
        }
        val body = if (silentBg) {
            locCtx.getString(R.string.notif_downloading_in_bg)
        } else {
            locCtx.getString(R.string.notif_starting_download)
        }
        val channelId = if (silentBg) {
            NotificationChannels.CHANNEL_DOWNLOADS_SILENT_BG
        } else {
            NotificationChannels.CHANNEL_DOWNLOADS_PROGRESS
        }
        val smallIcon = if (silentBg) R.drawable.ic_stat_android_head else R.drawable.ic_stat_download
        val tapIntent = packageName?.takeIf { it.isNotBlank() }?.let {
            NotificationPermissionHelper.createOpenAppDetailPendingIntent(
                context,
                it,
                downloadNotificationId(it)
            )
        }
        return buildBaseNotification(
            context = context,
            channelId = channelId,
            smallIconRes = smallIcon,
            title = title,
            body = body,
            largeIcon = if (silentBg || packageName.isNullOrBlank()) null else cachedIconBitmap(packageName, app?.iconUrl),
            ongoing = true,
            autoCancel = false,
            silent = true,
            contentIntent = tapIntent
        )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(if (silentBg) NotificationCompat.PRIORITY_MIN else NotificationCompat.PRIORITY_LOW)
            .setProgress(100, 0, true)
            .build()
    }

    /** Builds the live foreground notification for queued, connecting, downloading, or installing states. */
    fun buildProgressNotification(
        context: Context,
        progress: InstallProgress,
        silentBg: Boolean
    ): Notification {
        val pkg = progress.packageName
        if (silentBg) {
            return buildStartingNotification(context, pkg, silentBg = true)
        }
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val app = InstallManager.appMetadataFor(pkg)
        val appName = resolveAppDisplayName(context, pkg, app)
        // Always-on ETA in system download notifications (never gated by in-app toggle)
        val etaSeconds = DownloadEtaRegistry.updateAndGetEta(progress)
        val body = formatProgressText(progress, context, etaSeconds)
        val largeIcon = cachedIconBitmap(pkg, app?.iconUrl)
        if (largeIcon == null && pkg.isNotBlank()) {
            ensureIconLoadedAsync(context, pkg, app?.iconUrl) {
                val current = InstallManager.progressByPackage.value[pkg] ?: InstallManager.progress.value
                val activeCount = InstallManager.progressByPackage.value.values.count {
                    isActiveTransferPhase(it.phase)
                }
                if (activeCount <= 1 &&
                    current.packageName == pkg &&
                    isActiveTransferPhase(current.phase) &&
                    NotificationPermissionHelper.isPermissionGranted(context)
                ) {
                    val stillSilent = !SettingsRepository.settings.value.downloadNotificationsEnabled
                    if (!stillSilent) {
                        notifyDirect(
                            context,
                            downloadNotificationId(pkg),
                            buildProgressNotification(context, current, silentBg = false)
                        )
                    }
                }
            }
        }
        val notifId = downloadNotificationId(pkg)
        val tapIntent = NotificationPermissionHelper.createOpenAppDetailPendingIntent(context, pkg, notifId)
        val builder = buildBaseNotification(
            context = context,
            channelId = NotificationChannels.CHANNEL_DOWNLOADS_PROGRESS,
            smallIconRes = R.drawable.ic_stat_download,
            title = appName,
            body = body,
            largeIcon = largeIcon,
            ongoing = true,
            autoCancel = false,
            silent = true,
            contentIntent = tapIntent
        )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, resolveProgressPercent(progress), isIndeterminateProgress(progress))

        if (progress.phase == InstallPhase.QUEUED) {
            builder.addAction(
                0,
                locCtx.getString(R.string.action_cancel),
                DownloadNotificationActionReceiver.createActionPendingIntent(
                    context,
                    pkg,
                    DownloadNotificationActionReceiver.ACTION_CANCEL
                )
            )
        } else if (progress.phase == InstallPhase.CONNECTING || progress.phase == InstallPhase.DOWNLOADING) {
            builder.addAction(
                0,
                locCtx.getString(R.string.notif_action_pause),
                DownloadNotificationActionReceiver.createActionPendingIntent(
                    context,
                    pkg,
                    DownloadNotificationActionReceiver.ACTION_PAUSE
                )
            )
            builder.addAction(
                0,
                locCtx.getString(R.string.action_cancel),
                DownloadNotificationActionReceiver.createActionPendingIntent(
                    context,
                    pkg,
                    DownloadNotificationActionReceiver.ACTION_CANCEL
                )
            )
        }
        return builder.build()
    }

    /**
     * Builds an aggregate foreground notification summarizing multiple active
     * and queued downloads on [MULTI_DOWNLOAD_NOTIFICATION_ID].
     */
    fun buildAggregateProgressNotification(
        context: Context,
        activeTransfers: List<InstallProgress>,
        queuedTransfers: List<InstallProgress>,
        silentBg: Boolean
    ): Notification {
        if (silentBg) {
            return buildStartingNotification(context, null, silentBg = true)
        }
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val activeCount = activeTransfers.size
        val queuedCount = queuedTransfers.size
        val title = when {
            activeCount > 0 && queuedCount > 0 -> if (activeCount == 1) {
                locCtx.getString(R.string.notif_downloading_one_queued_fmt, queuedCount)
            } else {
                locCtx.getString(R.string.notif_downloading_many_queued_fmt, activeCount, queuedCount)
            }
            activeCount > 0 -> if (activeCount == 1) {
                locCtx.getString(R.string.notif_downloading_one)
            } else {
                locCtx.getString(R.string.notif_downloading_many_fmt, activeCount)
            }
            else -> if (queuedCount == 1) {
                locCtx.getString(R.string.notif_queued_one)
            } else {
                locCtx.getString(R.string.notif_queued_many_fmt, queuedCount)
            }
        }
        val combined = activeTransfers + queuedTransfers
        val displayNames = combined.take(3).map { item ->
            resolveAppDisplayName(context, item.packageName, InstallManager.appMetadataFor(item.packageName))
        }
        val remaining = combined.size - displayNames.size
        val body = when {
            displayNames.isEmpty() -> locCtx.getString(R.string.notif_downloads_in_progress)
            remaining > 0 ->
                "${displayNames.joinToString(", ")} ${locCtx.getString(R.string.notif_more_suffix_fmt, remaining)}"
            else -> displayNames.joinToString(", ")
        }
        val determinateItems = activeTransfers.filter {
            it.phase == InstallPhase.DOWNLOADING && hasDeterminateProgress(it)
        }
        val avgPercent = if (determinateItems.isNotEmpty()) {
            (determinateItems.sumOf { resolveProgressPercent(it) } / determinateItems.size)
                .coerceIn(0, 100)
        } else {
            0
        }
        val tapPkg = combined.firstOrNull()?.packageName.orEmpty()
        val tapIntent = tapPkg.takeIf { it.isNotBlank() }?.let {
            NotificationPermissionHelper.createOpenAppDetailPendingIntent(
                context,
                it,
                MULTI_DOWNLOAD_NOTIFICATION_ID
            )
        }
        return buildBaseNotification(
            context = context,
            channelId = NotificationChannels.CHANNEL_DOWNLOADS_PROGRESS,
            smallIconRes = R.drawable.ic_stat_download,
            title = title,
            body = body,
            largeIcon = null,
            ongoing = true,
            autoCancel = false,
            silent = true,
            contentIntent = tapIntent
        )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, avgPercent, determinateItems.isEmpty())
            .build()
    }

    /** Cancels the multi-download aggregate foreground notification if present. */
    fun cancelMultiDownloadNotification(context: Context) {
        runCatching {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
            nm?.cancel(MULTI_DOWNLOAD_NOTIFICATION_ID)
        }
    }

    /** Builds the interactive paused download notification with `Resume` and `Cancel` actions. */
    fun buildPausedNotification(context: Context, progress: InstallProgress): Notification {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val pkg = progress.packageName
        val app = InstallManager.appMetadataFor(pkg)
        val appName = resolveAppDisplayName(context, pkg, app)
        val percent = resolveProgressPercent(progress)
        val body = formatProgressText(progress.copy(phase = InstallPhase.PAUSED), context)
        val largeIcon = cachedIconBitmap(pkg, app?.iconUrl)
        if (largeIcon == null && pkg.isNotBlank()) {
            ensureIconLoadedAsync(context, pkg, app?.iconUrl) {
                if (InstallManager.pausedDownloads.value.containsKey(pkg) &&
                    SettingsRepository.settings.value.downloadNotificationsEnabled &&
                    NotificationPermissionHelper.isPermissionGranted(context)
                ) {
                    notifyDirect(
                        context,
                        downloadNotificationId(pkg),
                        buildPausedNotification(context, progress)
                    )
                }
            }
        }
        val notifId = downloadNotificationId(pkg)
        val tapIntent = NotificationPermissionHelper.createOpenAppDetailPendingIntent(context, pkg, notifId)
        return buildBaseNotification(
            context = context,
            channelId = NotificationChannels.CHANNEL_DOWNLOADS_PROGRESS,
            smallIconRes = R.drawable.ic_stat_download,
            title = appName,
            body = body,
            largeIcon = largeIcon,
            ongoing = false,
            autoCancel = false,
            silent = true,
            contentIntent = tapIntent
        )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, false)
            .addAction(
                0,
                locCtx.getString(R.string.action_resume),
                DownloadNotificationActionReceiver.createActionPendingIntent(
                    context,
                    pkg,
                    DownloadNotificationActionReceiver.ACTION_RESUME
                )
            )
            .addAction(
                0,
                locCtx.getString(R.string.action_cancel),
                DownloadNotificationActionReceiver.createActionPendingIntent(
                    context,
                    pkg,
                    DownloadNotificationActionReceiver.ACTION_CANCEL
                )
            )
            .build()
    }

    /** Posts the static paused notification when enabled and permitted. */
    fun showPausedNotification(context: Context, progress: InstallProgress) {
        val pkg = progress.packageName
        if (pkg.isBlank()) return
        if (!SettingsRepository.settings.value.downloadNotificationsEnabled ||
            !NotificationPermissionHelper.isPermissionGranted(context)
        ) {
            return
        }
        NotificationChannels.ensureCreated(context)
        notifyDirect(context, downloadNotificationId(pkg), buildPausedNotification(context, progress))
    }

    /**
     * Cancels the active progress notification for [app] and posts the install completion
     * notification on [NotificationChannels.CHANNEL_DOWNLOADS_COMPLETE] when enabled.
     */
    fun onInstallSucceeded(context: Context, app: AppInfo) {
        val pkg = app.packageName
        if (pkg.isBlank()) return
        cancelActiveDownloadNotification(context, pkg)
        if (!SettingsRepository.settings.value.downloadNotificationsEnabled ||
            !NotificationPermissionHelper.isPermissionGranted(context)
        ) {
            return
        }
        NotificationChannels.ensureCreated(context)
        val appContext = context.applicationContext
        val notifId = completionNotificationId(pkg)
        // Because the APK just finished installing, PackageManager is guaranteed to have the
        // exact local app icon (0ms, zero network dependency — fixes Google apps & batch updates).
        val immediateIcon = cachedIconBitmap(pkg, app.iconUrl)
            ?: loadFromPackageManager(appContext, pkg)?.also { bmp ->
                iconBitmapCache.put(iconCacheKey(pkg, app.iconUrl), bmp)
                iconBitmapCache.put(pkg, bmp)
            }
        notifyDirect(appContext, notifId, buildCompletionNotification(appContext, app, immediateIcon, alertOnce = false))
        if (immediateIcon == null) {
            iconScope.launch {
                val resolved = resolveNotificationAppIcon(appContext, pkg, app.iconUrl) ?: return@launch
                if (SettingsRepository.settings.value.downloadNotificationsEnabled &&
                    NotificationPermissionHelper.isPermissionGranted(appContext)
                ) {
                    notifyDirect(appContext, notifId, buildCompletionNotification(appContext, app, resolved, alertOnce = true))
                }
            }
        }
    }

    /**
     * Posts an interactive tap-to-confirm notification when Standard `PackageInstaller`
     * returns `STATUS_PENDING_USER_ACTION` while the store is backgrounded.
     */
    fun showPendingUserActionNotification(
        context: Context,
        packageName: String,
        confirmationIntent: Intent,
        apkPath: String? = null
    ) {
        if (packageName.isBlank()) return
        val appContext = context.applicationContext
        AppDownloadForegroundService.stopForPendingConfirmation(appContext, packageName)
        cancelActiveDownloadNotification(appContext, packageName)
        if (!NotificationPermissionHelper.isPermissionGranted(appContext)) return

        NotificationChannels.ensureCreated(appContext)
        val app = InstallManager.appMetadataFor(packageName)
        val iconUrl = app?.iconUrl
        val appName = resolveAppDisplayName(appContext, packageName, app)
        val notifId = completionNotificationId(packageName)
        val pendingConfirm = PendingIntent.getActivity(
            appContext,
            notifId,
            confirmationIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        val bodyText = locCtx.getString(R.string.notif_tap_confirm_install)

        // Immediate synchronous icon: in-memory cache -> Tier 2 installed PackageManager -> Tier 3 APK archive
        val immediateIcon = cachedIconBitmap(packageName, iconUrl)
            ?: loadFromPackageManager(appContext, packageName)?.also { bmp ->
                iconBitmapCache.put(iconCacheKey(packageName, iconUrl), bmp)
            }
            ?: loadFromApkArchive(appContext, apkPath)?.also { bmp ->
                iconBitmapCache.put(iconCacheKey(packageName, iconUrl), bmp)
            }

        fun buildConfirmNotification(icon: Bitmap?, alertOnce: Boolean): Notification =
            buildBaseNotification(
                context = appContext,
                channelId = NotificationChannels.CHANNEL_DOWNLOADS_COMPLETE,
                smallIconRes = R.drawable.ic_stat_android_head,
                title = appName,
                body = bodyText,
                largeIcon = icon,
                ongoing = false,
                autoCancel = true,
                silent = false,
                contentIntent = pendingConfirm
            )
                .setOnlyAlertOnce(alertOnce)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()

        notifyDirect(appContext, notifId, buildConfirmNotification(immediateIcon, alertOnce = false))

        // If no local icon was available yet, resolve asynchronously via 3-tier resolver and silently update
        if (immediateIcon == null) {
            iconScope.launch {
                val resolved = resolveNotificationAppIcon(
                    context = appContext,
                    packageName = packageName,
                    iconUrl = iconUrl,
                    apkPath = apkPath
                ) ?: return@launch
                notifyDirect(appContext, notifId, buildConfirmNotification(resolved, alertOnce = true))
            }
        }
    }

    /** Cancels any active or paused progress notification for [packageName]. */
    fun cancelActiveDownloadNotification(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        runCatching {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
            nm?.cancel(downloadNotificationId(packageName))
        }
    }

    /**
     * Immediately applies user changes to the "Download Notifications" setting across any
     * currently active foreground transfer or paused download notification cards.
     */
    fun onDownloadNotificationsSettingChanged(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        val byPkg = InstallManager.progressByPackage.value
        val activeItems = byPkg.values.filter { isActiveTransferPhase(it.phase) }
        if (activeItems.size >= 2) {
            NotificationChannels.ensureCreated(appContext)
            val active = activeItems.filter { it.phase != InstallPhase.QUEUED }
            val queued = activeItems.filter { it.phase == InstallPhase.QUEUED }
            notifyDirect(
                appContext,
                MULTI_DOWNLOAD_NOTIFICATION_ID,
                buildAggregateProgressNotification(appContext, active, queued, silentBg = !enabled)
            )
        } else if (activeItems.size == 1) {
            val current = activeItems.first()
            NotificationChannels.ensureCreated(appContext)
            notifyDirect(
                appContext,
                downloadNotificationId(current.packageName),
                buildProgressNotification(appContext, current, silentBg = !enabled)
            )
        } else {
            val current = InstallManager.progress.value
            val activePkg = current.packageName.takeIf { it.isNotBlank() && isActiveTransferPhase(current.phase) }
            if (activePkg != null) {
                NotificationChannels.ensureCreated(appContext)
                notifyDirect(
                    appContext,
                    downloadNotificationId(activePkg),
                    buildProgressNotification(appContext, current, silentBg = !enabled)
                )
            }
        }
        if (!enabled) {
            InstallManager.pausedDownloads.value.keys.forEach { pkg ->
                cancelActiveDownloadNotification(appContext, pkg)
            }
        } else if (NotificationPermissionHelper.isPermissionGranted(appContext)) {
            InstallManager.pausedDownloads.value.values.forEach { paused ->
                showPausedNotification(appContext, pausedToInstallProgress(paused, appContext))
            }
        }
    }

    /**
     * Immediately ensures channels exist, promotes/re-emits any in-flight active download
     * notification, and re-posts all paused download notifications once `POST_NOTIFICATIONS`
     * is granted.
     */
    fun syncActiveNotificationsOnPermissionGranted(context: Context) {
        val appContext = context.applicationContext
        if (!NotificationPermissionHelper.isPermissionGranted(appContext)) return
        NotificationChannels.ensureCreated(appContext)
        if (InstallManager.isTransferInFlight()) {
            AppDownloadForegroundService.refreshOrPromoteActive(appContext)
        }
        if (SettingsRepository.settings.value.downloadNotificationsEnabled) {
            InstallManager.pausedDownloads.value.values.forEach { paused ->
                showPausedNotification(appContext, pausedToInstallProgress(paused, appContext))
            }
        }
    }

    private fun pausedToInstallProgress(paused: PausedDownloadState, context: Context): InstallProgress =
        InstallProgress(
            packageName = paused.packageName,
            phase = InstallPhase.PAUSED,
            progress = paused.progress,
            message = AppLanguageManager.createLocalizedContext(context).getString(R.string.notif_paused),
            bytesDownloaded = paused.bytesDownloaded,
            totalBytes = paused.totalBytes,
            partialFilePath = paused.partialFilePath.takeIf { it.isNotBlank() },
            forcedSource = paused.forcedSource
        )

    /** Posts [notification] under [id] directly to [NotificationManager] inside a safe guard. */
    fun notifyDirect(context: Context, id: Int, notification: Notification) {
        runCatching {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
            nm?.notify(id, notification)
        }
    }

    /** Shared builder factory preventing duplicated `NotificationCompat.Builder` setup. */
    internal fun buildBaseNotification(
        context: Context,
        channelId: String,
        smallIconRes: Int,
        title: String,
        body: String,
        largeIcon: Bitmap?,
        ongoing: Boolean,
        autoCancel: Boolean,
        silent: Boolean,
        contentIntent: PendingIntent?
    ): NotificationCompat.Builder = NotificationCompat.Builder(context.applicationContext, channelId)
        .setSmallIcon(smallIconRes)
        .setContentTitle(title)
        .setContentText(body)
        .setLargeIcon(largeIcon)
        .setOngoing(ongoing)
        .setAutoCancel(autoCancel)
        .setSilent(silent)
        .setOnlyAlertOnce(silent)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .apply {
            if (contentIntent != null) {
                setContentIntent(contentIntent)
            }
        }

    private fun buildCompletionNotification(
        context: Context,
        app: AppInfo,
        largeIcon: Bitmap?,
        alertOnce: Boolean = false
    ): Notification {
        val pkg = app.packageName
        val appContext = context.applicationContext
        val notifId = completionNotificationId(pkg)
        val launchPendingIntent = runCatching {
            appContext.packageManager.getLaunchIntentForPackage(pkg)?.let { launch ->
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(
                    appContext,
                    notifId,
                    launch,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        }.getOrNull() ?: NotificationPermissionHelper.createOpenAppDetailPendingIntent(appContext, pkg, notifId)

        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        return buildBaseNotification(
            context = appContext,
            channelId = NotificationChannels.CHANNEL_DOWNLOADS_COMPLETE,
            smallIconRes = R.drawable.ic_stat_done,
            title = resolveAppDisplayName(appContext, pkg, app),
            body = locCtx.getString(R.string.notif_installed_success),
            largeIcon = largeIcon,
            ongoing = false,
            autoCancel = true,
            silent = false,
            contentIntent = launchPendingIntent
        )
            .setOnlyAlertOnce(alertOnce)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun isActiveTransferPhase(phase: InstallPhase): Boolean =
        phase == InstallPhase.QUEUED ||
            phase == InstallPhase.CONNECTING ||
            phase == InstallPhase.DOWNLOADING ||
            phase == InstallPhase.INSTALLING

    private fun resolveAppDisplayName(context: Context, packageName: String, app: AppInfo?): String {
        val fromApp = app?.name?.trim()?.takeIf { it.isNotBlank() && it != packageName }
        if (fromApp != null) return fromApp
        val fromPm = runCatching {
            val pm = context.applicationContext.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotBlank() }
        }.getOrNull()
        return fromPm ?: app?.name?.trim()?.takeIf { it.isNotBlank() } ?: packageName
    }

    private fun iconCacheKey(packageName: String, iconUrl: String?): String =
        if (iconUrl.isNullOrBlank()) packageName else "$packageName|${iconUrl.trim()}"

    /**
     * 3-tier notification icon resolver strictly returning a software `ARGB_8888` bitmap
     * capped to `192 x 192` px (never `HARDWARE`, never oversized):
     * 1. Coil (memory/disk/network, `allowHardware(false)`, 3s timeout) + OkHttp fallback
     * 2. Installed app icon via `PackageManager.getApplicationIcon`
     * 3. Local downloaded APK archive icon via `PackageManager.getPackageArchiveInfo`
     */
    suspend fun resolveNotificationAppIcon(
        context: Context,
        packageName: String?,
        iconUrl: String?,
        apkPath: String? = null
    ): Bitmap? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val pkg = packageName?.trim().orEmpty()
        val cacheKey = if (pkg.isNotEmpty()) iconCacheKey(pkg, iconUrl) else null
        if (cacheKey != null) {
            iconBitmapCache.get(cacheKey)?.takeIf { !it.isRecycled && it.config != Bitmap.Config.HARDWARE }?.let {
                return@withContext it
            }
        }
        val cleanUrl = iconUrl?.trim().orEmpty()
        val resolved = (if (pkg.isNotEmpty()) loadFromPackageManager(appCtx, pkg) else null)
            ?: (if (cleanUrl.isNotEmpty()) {
                kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                    fetchViaCoil(appCtx, cleanUrl)
                        ?: rawPlayImageUrl(cleanUrl).takeIf { it != cleanUrl }?.let { fetchViaCoil(appCtx, it) }
                        ?: fetchViaOkHttp(cleanUrl)
                }
            } else {
                null
            })
            ?: loadFromApkArchive(appCtx, apkPath)

        if (resolved != null && !resolved.isRecycled && resolved.config != Bitmap.Config.HARDWARE) {
            if (cacheKey != null) iconBitmapCache.put(cacheKey, resolved)
            if (pkg.isNotEmpty()) iconBitmapCache.put(pkg, resolved)
        }
        resolved
    }

    private suspend fun fetchViaCoil(context: Context, url: String): Bitmap? = runCatching {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(ICON_BITMAP_SIZE_PX, ICON_BITMAP_SIZE_PX)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult
        result?.drawable?.let(::drawableToBitmap)
    }.getOrNull()

    private fun fetchViaOkHttp(url: String): Bitmap? = runCatching {
        val req = Request.Builder().url(url).build()
        NetworkModule.okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body.bytes()
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
            toSafeNotificationBitmap(decoded)
        }
    }.getOrNull()

    private fun loadFromPackageManager(context: Context, packageName: String): Bitmap? = runCatching {
        val drawable = context.applicationContext.packageManager.getApplicationIcon(packageName)
        drawableToBitmap(drawable)
    }.getOrNull()

    private fun loadFromApkArchive(context: Context, apkPath: String?): Bitmap? {
        val path = apkPath?.trim().orEmpty()
        if (path.isEmpty()) return null
        val file = java.io.File(path)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val pm = context.applicationContext.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, 0)
            } ?: return@runCatching null
            val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
            appInfo.sourceDir = path
            appInfo.publicSourceDir = path
            val drawable = appInfo.loadIcon(pm) ?: return@runCatching null
            drawableToBitmap(drawable)
        }.getOrNull()
    }

    private fun toSafeNotificationBitmap(source: Bitmap): Bitmap? = runCatching {
        if (source.isRecycled) return@runCatching null
        val soft = if (source.config == Bitmap.Config.HARDWARE || source.config != Bitmap.Config.ARGB_8888) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
        } else {
            source
        }
        if (soft.width <= ICON_BITMAP_SIZE_PX && soft.height <= ICON_BITMAP_SIZE_PX) {
            soft
        } else {
            Bitmap.createScaledBitmap(soft, ICON_BITMAP_SIZE_PX, ICON_BITMAP_SIZE_PX, true)
        }
    }.getOrNull()

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int = ICON_BITMAP_SIZE_PX): Bitmap? {
        if (drawable is BitmapDrawable) {
            val bmp = drawable.bitmap
            if (bmp != null && !bmp.isRecycled) {
                return toSafeNotificationBitmap(bmp)
            }
        }
        return runCatching {
            val safeDrawable = drawable.constantState?.newDrawable()?.mutate() ?: drawable
            val bitmap = Bitmap.createBitmap(
                sizePx,
                sizePx,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            safeDrawable.setBounds(0, 0, sizePx, sizePx)
            safeDrawable.draw(canvas)
            bitmap
        }.getOrNull()
    }
}

/**
 * Long-lived observer attached in [com.ios27.appstore.AppApplication] so install
 * completion notifications still fire even when an asynchronous Standard-mode
 * `PackageInstaller` verdict arrives after [AppDownloadForegroundService] has exited.
 */
object DownloadCompletionObserver {
    private val started = AtomicBoolean(false)

    /** Begins collecting [InstallManager.installCompletions] on [Dispatchers.IO] once per process. */
    fun start(context: Context, scope: CoroutineScope) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            InstallManager.installCompletions.collect { event ->
                if (event.success && !event.isUninstall) {
                    DownloadNotificationHelper.onInstallSucceeded(appContext, event.app)
                } else if (!event.isUninstall) {
                    DownloadNotificationHelper.cancelActiveDownloadNotification(appContext, event.packageName)
                }
            }
        }
    }
}
