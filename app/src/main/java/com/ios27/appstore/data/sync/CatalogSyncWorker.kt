package com.ios27.appstore.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ios27.appstore.data.repository.RepositoryProvider
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

/**
 * Background catalog sync: streaming F-Droid refresh (batched Room upserts) plus
 * real GitHub metadata enrichment, both performed by refreshCatalog().
 *
 * Returns success on any usable refresh (including HTTP 304 / offline-with-cache),
 * retries transient network/5xx failures a few times, and fails definitively for
 * permanent errors. It never throws for ordinary network problems.
 */
class CatalogSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        val outcome = RepositoryProvider.repository(applicationContext).refreshCatalog()
        if (outcome.isSuccess) {
            Result.success()
        } else {
            finishWith(outcome.exceptionOrNull())
        }
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        finishWith(t)
    }

    private fun finishWith(error: Throwable?): Result {
        if (error is CancellationException) throw error
        android.util.Log.w(TAG, "Catalog sync failed (attempt $runAttemptCount)", error)
        val transient = error == null || error is IOException ||
            (error is HttpException && (error.code() >= 500 || error.code() == 429))
        return if (transient && runAttemptCount < MAX_ATTEMPTS) {
            Result.retry()
        } else {
            Result.failure()
        }
    }

    companion object {
        private const val TAG = "CatalogSyncWorker"
        private const val MAX_ATTEMPTS = 3
    }
}
