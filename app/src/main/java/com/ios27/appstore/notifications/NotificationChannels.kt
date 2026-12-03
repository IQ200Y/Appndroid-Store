package com.ios27.appstore.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppLanguageManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Registers and exposes all notification channel identifiers used by the store.
 *
 * Creation is idempotent and safe to invoke repeatedly across app startup,
 * foreground service starts, and background WorkManager executions.
 */
object NotificationChannels {
    const val CHANNEL_DOWNLOADS_PROGRESS = "channel_downloads_progress"
    const val CHANNEL_DOWNLOADS_SILENT_BG = "channel_downloads_silent_bg"
    const val CHANNEL_DOWNLOADS_COMPLETE = "channel_downloads_complete"
    const val CHANNEL_RECOMMENDATIONS = "channel_recommendations"
    const val CHANNEL_APP_UPDATES = "channel_app_updates"

    private val created = AtomicBoolean(false)
    private val lock = Any()

    /** Ensures all notification channels are registered on Android O+. */
    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || created.get()) return
        synchronized(lock) {
            if (created.get()) return
            val appCtx = context.applicationContext
            val nm = runCatching {
                appCtx.getSystemService(NotificationManager::class.java)
            }.getOrNull() ?: return
            val locCtx = AppLanguageManager.createLocalizedContext(appCtx)

            val progressChannel = NotificationChannel(
                CHANNEL_DOWNLOADS_PROGRESS,
                locCtx.getString(R.string.notif_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = locCtx.getString(R.string.notif_channel_downloads_desc)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }

            val silentBgChannel = NotificationChannel(
                CHANNEL_DOWNLOADS_SILENT_BG,
                locCtx.getString(R.string.notif_channel_bg_downloads),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = locCtx.getString(R.string.notif_channel_bg_downloads_desc)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }

            val completeChannel = NotificationChannel(
                CHANNEL_DOWNLOADS_COMPLETE,
                locCtx.getString(R.string.notif_channel_complete),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = locCtx.getString(R.string.notif_channel_complete_desc)
                setShowBadge(true)
            }

            val recommendationsChannel = NotificationChannel(
                CHANNEL_RECOMMENDATIONS,
                locCtx.getString(R.string.notif_channel_recommendations),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = locCtx.getString(R.string.notif_channel_recommendations_desc)
                setShowBadge(true)
            }

            val appUpdatesChannel = NotificationChannel(
                CHANNEL_APP_UPDATES,
                locCtx.getString(R.string.notif_channel_updates),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = locCtx.getString(R.string.notif_channel_updates_desc)
                setShowBadge(true)
            }

            val registered = runCatching {
                nm.createNotificationChannels(
                    listOf(
                        progressChannel,
                        silentBgChannel,
                        completeChannel,
                        recommendationsChannel,
                        appUpdatesChannel
                    )
                )
                true
            }.getOrDefault(false)
            if (registered) {
                created.set(true)
            }
        }
    }
}
