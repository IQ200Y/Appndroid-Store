package com.ios27.appstore.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Additive scheduling entry point for W7's AppApplication.
 *
 * Usage: `com.ios27.appstore.data.sync.CatalogSyncScheduler.enqueue(this)`
 * in Application.onCreate(). Both jobs are unique and KEEP existing work, so
 * repeated app starts never stack duplicate refreshes. Constraints require a
 * connected network and a non-low battery.
 */
object CatalogSyncScheduler {

    private const val ONE_TIME_NAME = "ios27_catalog_sync_once"
    private const val PERIODIC_NAME = "ios27_catalog_sync_periodic"
    private const val PERIODIC_INTERVAL_HOURS = 12L

    fun enqueue(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val oneTime = OneTimeWorkRequestBuilder<CatalogSyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(120L, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        val periodic = PeriodicWorkRequestBuilder<CatalogSyncWorker>(
            PERIODIC_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()

        val workManager = WorkManager.getInstance(context.applicationContext)
        workManager.enqueueUniqueWork(ONE_TIME_NAME, ExistingWorkPolicy.REPLACE, oneTime)
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
    }
}
