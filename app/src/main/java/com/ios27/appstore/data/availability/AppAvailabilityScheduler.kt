package com.ios27.appstore.data.availability

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Manages the isolated periodic availability WorkManager job.
 * Automatically cancels the job when disabled or when 0 WAITING entries exist.
 */
object AppAvailabilityScheduler {

    const val UNIQUE_WORK_NAME = "appndroid_availability_watch_periodic"
    private const val REPEAT_INTERVAL_HOURS = 12L

    fun sync(context: Context) {
        val appCtx = context.applicationContext
        AppAvailabilityWatchlistStore.init(appCtx)

        val enabled = AppAvailabilityWatchlistStore.backgroundChecksEnabled.value
        val hasWaiting = AppAvailabilityWatchlistStore.entries.value.any { it.status == WatchStatus.WAITING }

        val workManager = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
        if (!enabled || !hasWaiting) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<AppAvailabilityWorker>(
            REPEAT_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
