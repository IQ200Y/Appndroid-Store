package com.ios27.appstore.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Schedules and cancels periodic background app-update notifications via WorkManager
 * (`12h` cadence under [NetworkType.CONNECTED] with [ExistingPeriodicWorkPolicy.KEEP]).
 */
object UpdateNotificationScheduler {
    const val UNIQUE_WORK_NAME = "ios27_app_updates_check_v1"
    private const val CHECK_INTERVAL_HOURS = 12L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Enqueues periodic update checks if enabled in settings, keeping any existing schedule. */
    fun enqueueIfEnabled(context: Context) {
        val appContext = context.applicationContext
        runCatching { SettingsRepository.init(appContext) }
        if (!SettingsRepository.settings.value.updateNotificationsEnabled) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateNotificationWorker>(
            CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    /** Applies user toggle changes for App Update Notifications immediately. */
    fun onUpdateNotificationSettingChanged(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        if (enabled) {
            enqueueIfEnabled(appContext)
            evaluateCachedUpdatesAsync(appContext)
        } else {
            runCatching {
                WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            }
            UpdateNotificationEngine.cancelNotification(appContext)
        }
    }

    /**
     * Called once `POST_NOTIFICATIONS` is granted on Android 13+: ensures the periodic
     * worker is scheduled and immediately evaluates any already-discovered updates.
     */
    fun onPermissionGranted(context: Context) {
        val appContext = context.applicationContext
        NotificationChannels.ensureCreated(appContext)
        enqueueIfEnabled(appContext)
        evaluateCachedUpdatesAsync(appContext)
    }

    private fun evaluateCachedUpdatesAsync(appContext: Context) {
        scope.launch {
            runCatching {
                val updates = UpdatesRepository.availableUpdates.value
                    .ifEmpty { UpdatesRepository.loadCachedUpdates(appContext) }
                if (updates.isNotEmpty()) {
                    UpdateNotificationEngine.evaluateAndNotify(appContext, updates)
                }
            }
        }
    }
}