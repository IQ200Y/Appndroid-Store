package com.ios27.appstore.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException

/**
 * WorkManager worker that selects and posts a personalized or spotlight recommendation
 * notification when enabled, then schedules the next randomized quiet-hours-aware window.
 */
class SmartRecommendationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { SettingsRepository.init(applicationContext) }
        runCatching { BatterySaverManager.init(applicationContext) }
        if (!SettingsRepository.settings.value.recommendationNotificationsEnabled ||
            BatterySaverManager.state.value.shouldPauseBackgroundChecks
        ) {
            return Result.success()
        }
        try {
            SmartRecommendationEngine.selectAndPostNotification(applicationContext)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Recommendation selection failed", t)
        } finally {
            if (SettingsRepository.settings.value.recommendationNotificationsEnabled) {
                runCatching { SmartRecommendationScheduler.scheduleNext(applicationContext) }
            }
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "SmartRecWorker"
    }
}
