package com.ios27.appstore.data.availability

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Isolated periodic worker that probes watched apps for release availability.
 * Self-cancels via [AppAvailabilityScheduler.sync] once no WAITING apps remain.
 */
class AppAvailabilityWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            AppAvailabilityWatchlistStore.init(applicationContext)
            if (!AppAvailabilityWatchlistStore.backgroundChecksEnabled.value ||
                AppAvailabilityWatchlistStore.entries.value.none { it.status == WatchStatus.WAITING }
            ) {
                AppAvailabilityScheduler.sync(applicationContext)
                return Result.success()
            }
            AppAvailabilityChecker.checkAllNow(applicationContext)
            Result.success()
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}
