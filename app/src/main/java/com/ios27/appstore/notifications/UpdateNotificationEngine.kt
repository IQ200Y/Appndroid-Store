package com.ios27.appstore.notifications

import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationCompat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Formatted notification payload produced by [UpdateNotificationEngine]. */
data class UpdateNotificationCopy(
    val title: String,
    val body: String,
    val isGrouped: Boolean,
    val leadPackageName: String
)

/**
 * Deduplicating notification engine for discovered app updates.
 *
 * Tracks the highest `versionCode` already notified per package in
 * [SharedPreferences] (`ios27_update_notifications_v1`), prunes resolved packages,
 * and posts either a single-app alert with an `Update` action button or one grouped
 * summary alert with an `Update All` action button on [NotificationChannels.CHANNEL_APP_UPDATES].
 */
object UpdateNotificationEngine {
    const val UPDATE_NOTIFICATION_ID = 29_950

    private const val PREFS_NAME = "ios27_update_notifications_v1"
    private const val KEY_LAST_NOTIFIED_VERSIONS = "last_notified_update_versions"
    private const val ICON_LOAD_TIMEOUT_MS = 2_500L

    private val evalMutex = Mutex()

    /**
     * Evaluates [updates] against persisted notified versions, prunes resolved packages,
     * and posts (or cancels) the update notification on [NotificationChannels.CHANNEL_APP_UPDATES].
     *
     * Returns `true` if a new notification was posted.
     */
    suspend fun evaluateAndNotify(
        context: Context,
        updates: List<AppUpdateItem>
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching { SettingsRepository.init(appContext) }
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        evaluateAndNotifyWithPrefs(
            prefs = prefs,
            updates = updates,
            enabled = SettingsRepository.settings.value.updateNotificationsEnabled,
            permissionGranted = NotificationPermissionHelper.isPermissionGranted(appContext),
            onCancel = { cancelNotification(appContext) },
            onPost = { copy, items -> postUpdateNotification(appContext, copy, items) },
            context = appContext
        )
    }

    /** Dismisses any active update notification from the shade. */
    fun cancelNotification(context: Context) {
        runCatching {
            val nm = context.applicationContext.getSystemService(NotificationManager::class.java)
            nm?.cancel(UPDATE_NOTIFICATION_ID)
        }
    }

    /**
     * Returns only those [updates] whose `playApp.versionCode` strictly exceeds the
     * last notified version code recorded for `packageName`.
     */
    fun findUnnotifiedUpdates(
        updates: List<AppUpdateItem>,
        lastNotifiedVersions: Map<String, Long>
    ): List<AppUpdateItem> {
        if (updates.isEmpty()) return emptyList()
        return updates.filter { item ->
            val pkg = item.packageName.trim()
            val versionCode = item.playApp.versionCode
            pkg.isNotEmpty() &&
                versionCode > 0L &&
                versionCode > (lastNotifiedVersions[pkg] ?: 0L)
        }
    }

    /**
     * Removes any packages from [lastNotifiedVersions] that are no longer present
     * in [currentUpdates] (because the user updated or uninstalled them).
     */
    fun pruneNotifiedVersions(
        lastNotifiedVersions: Map<String, Long>,
        currentUpdates: List<AppUpdateItem>
    ): Map<String, Long> {
        if (lastNotifiedVersions.isEmpty() || currentUpdates.isEmpty()) return emptyMap()
        val activePackages = HashSet<String>(currentUpdates.size)
        for (item in currentUpdates) {
            val pkg = item.packageName.trim()
            if (pkg.isNotEmpty()) {
                activePackages.add(pkg)
            }
        }
        if (activePackages.isEmpty()) return emptyMap()
        return lastNotifiedVersions.filterKeys { it in activePackages }
    }

    /** Formats single-app or grouped multi-app update notification copy cleanly. */
    @JvmOverloads
    fun formatNotificationCopy(
        updates: List<AppUpdateItem>,
        context: Context? = null
    ): UpdateNotificationCopy? {
        if (updates.isEmpty()) return null
        val locCtx = context?.let { AppLanguageManager.createLocalizedContext(it) }
        if (updates.size == 1) {
            val item = updates[0]
            val title = item.title.trim().ifBlank { item.packageName }
            val version = item.newVersionName.trim().ifBlank {
                item.playApp.versionCode.takeIf { it > 0L }?.toString()
                    ?: (locCtx?.getString(R.string.notif_update_latest) ?: "latest")
            }
            val rawSize = item.sizeFormatted.trim()
            val size = when {
                rawSize.isBlank() -> locCtx?.getString(R.string.detail_varies) ?: "Varies"
                rawSize.equals("Varies with device", ignoreCase = true) ->
                    locCtx?.getString(R.string.detail_varies_with_device) ?: rawSize
                else -> rawSize
            }
            return UpdateNotificationCopy(
                title = locCtx?.getString(R.string.notif_update_available_fmt, title)
                    ?: "Update Available: $title",
                body = locCtx?.getString(R.string.notif_update_version_ready_fmt, version, size)
                    ?: "Version $version is ready ($size)",
                isGrouped = false,
                leadPackageName = item.packageName
            )
        }

        val firstTitle = updates[0].title.trim().ifBlank { updates[0].packageName }
        val secondTitle = updates[1].title.trim().ifBlank { updates[1].packageName }
        val body = when (updates.size) {
            2 -> locCtx?.getString(R.string.notif_updates_two_apps_fmt, firstTitle, secondTitle)
                ?: "$firstTitle and $secondTitle have updates ready."
            3 -> locCtx?.getString(R.string.notif_updates_three_apps_fmt, firstTitle, secondTitle)
                ?: "$firstTitle, $secondTitle, and 1 more installed app have updates ready."
            else -> locCtx?.getString(
                R.string.notif_updates_many_apps_fmt,
                firstTitle,
                secondTitle,
                updates.size - 2
            ) ?: "$firstTitle, $secondTitle, and ${updates.size - 2} more installed apps have updates ready."
        }
        return UpdateNotificationCopy(
            title = locCtx?.getString(R.string.notif_updates_available_count_fmt, updates.size)
                ?: "${updates.size} App Updates Available",
            body = body,
            isGrouped = true,
            leadPackageName = updates[0].packageName
        )
    }

    internal suspend fun evaluateAndNotifyWithPrefs(
        prefs: SharedPreferences,
        updates: List<AppUpdateItem>,
        enabled: Boolean,
        permissionGranted: Boolean,
        onCancel: () -> Unit,
        onPost: suspend (UpdateNotificationCopy, List<AppUpdateItem>) -> Boolean,
        context: Context? = null
    ): Boolean = evalMutex.withLock {
        val normalizedUpdates = updates.filter { it.packageName.isNotBlank() }
        val previous = loadNotifiedVersions(prefs)
        val pruned = pruneNotifiedVersions(previous, normalizedUpdates)
        if (pruned != previous) {
            saveNotifiedVersions(prefs, pruned)
        }

        if (normalizedUpdates.isEmpty()) {
            onCancel()
            return@withLock false
        }
        if (!enabled || !permissionGranted) {
            return@withLock false
        }

        val unnotified = findUnnotifiedUpdates(normalizedUpdates, pruned)
        if (unnotified.isEmpty()) {
            return@withLock false
        }

        val copy = formatNotificationCopy(normalizedUpdates, context) ?: return@withLock false
        val posted = onPost(copy, normalizedUpdates)
        if (posted) {
            val recorded = LinkedHashMap<String, Long>(pruned.size + normalizedUpdates.size).apply {
                putAll(pruned)
                normalizedUpdates.forEach { item ->
                    val pkg = item.packageName.trim()
                    val vc = item.playApp.versionCode
                    if (pkg.isNotEmpty() && vc > 0L) {
                        put(pkg, maxOf(this[pkg] ?: 0L, vc))
                    }
                }
            }
            saveNotifiedVersions(prefs, recorded)
        }
        posted
    }

    internal fun loadNotifiedVersions(prefs: SharedPreferences): Map<String, Long> {
        val raw = prefs.getString(KEY_LAST_NOTIFIED_VERSIONS, null)?.trim()
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val out = LinkedHashMap<String, Long>(obj.size())
            for ((pkg, elem) in obj.entrySet()) {
                val versionCode = elem.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                    ?.let { runCatching { it.asLong }.getOrNull() }
                if (pkg.isNotBlank() && versionCode != null && versionCode > 0L) {
                    out[pkg] = versionCode
                }
            }
            out
        }.getOrDefault(emptyMap())
    }

    internal fun saveNotifiedVersions(prefs: SharedPreferences, versions: Map<String, Long>) {
        if (versions.isEmpty()) {
            prefs.edit().remove(KEY_LAST_NOTIFIED_VERSIONS).apply()
            return
        }
        val obj = JsonObject()
        for ((pkg, versionCode) in versions) {
            if (pkg.isNotBlank() && versionCode > 0L) {
                obj.addProperty(pkg, versionCode)
            }
        }
        prefs.edit().putString(KEY_LAST_NOTIFIED_VERSIONS, obj.toString()).apply()
    }

    private suspend fun postUpdateNotification(
        appContext: Context,
        copy: UpdateNotificationCopy,
        updates: List<AppUpdateItem>
    ): Boolean {
        NotificationChannels.ensureCreated(appContext)
        val leadItem = updates.first()
        val iconBitmap = withTimeoutOrNull(ICON_LOAD_TIMEOUT_MS) {
            DownloadNotificationHelper.loadIconBitmapBlocking(
                appContext,
                leadItem.packageName,
                leadItem.iconUrl ?: leadItem.playApp.iconUrl
            )
        }
        val isSingle = updates.size == 1
        val tapIntent = if (isSingle) {
            NotificationPermissionHelper.createOpenAppDetailPendingIntent(
                appContext,
                leadItem.packageName,
                UPDATE_NOTIFICATION_ID
            )
        } else {
            NotificationPermissionHelper.createOpenUpdatesSheetPendingIntent(
                appContext,
                UPDATE_NOTIFICATION_ID
            )
        }
        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        val actionLabel = if (isSingle) {
            locCtx.getString(R.string.action_update)
        } else {
            locCtx.getString(R.string.action_update_all)
        }
        val actionIntent = if (isSingle) {
            DownloadNotificationActionReceiver.createActionPendingIntent(
                appContext,
                leadItem.packageName,
                DownloadNotificationActionReceiver.ACTION_UPDATE_SINGLE
            )
        } else {
            DownloadNotificationActionReceiver.createActionPendingIntent(
                appContext,
                "",
                DownloadNotificationActionReceiver.ACTION_UPDATE_ALL
            )
        }

        val notification = DownloadNotificationHelper.buildBaseNotification(
            context = appContext,
            channelId = NotificationChannels.CHANNEL_APP_UPDATES,
            smallIconRes = R.drawable.ic_stat_android_head,
            title = copy.title,
            body = copy.body,
            largeIcon = iconBitmap,
            ongoing = false,
            autoCancel = true,
            silent = false,
            contentIntent = tapIntent
        )
            .setStyle(NotificationCompat.BigTextStyle().bigText(copy.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(0, actionLabel, actionIntent)
            .build()

        return runCatching {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return false
            nm.notify(UPDATE_NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }
}