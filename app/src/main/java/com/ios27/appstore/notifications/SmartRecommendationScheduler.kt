package com.ios27.appstore.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.ios27.appstore.data.settings.SettingsRepository
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Schedules and cancels [SmartRecommendationWorker] using [ExistingWorkPolicy.KEEP]
 * across app launches and randomized `14..34h` quiet-hours-safe delays.
 */
object SmartRecommendationScheduler {
    const val UNIQUE_WORK_NAME = "ios27_smart_recommendations_v1"

    /** Enqueues the next recommendation check if enabled, preserving any active timer (`KEEP`). */
    fun enqueueIfEnabled(context: Context) {
        if (!SettingsRepository.settings.value.recommendationNotificationsEnabled) return
        enqueueWithPolicy(context.applicationContext, ExistingWorkPolicy.KEEP)
    }

    /** Schedules the next randomized `14..34h` window (`REPLACE`), typically after worker completion. */
    fun scheduleNext(context: Context) {
        if (!SettingsRepository.settings.value.recommendationNotificationsEnabled) return
        enqueueWithPolicy(context.applicationContext, ExistingWorkPolicy.REPLACE)
    }

    /** Applies user toggle changes from Settings immediately. */
    fun onRecommendationSettingChanged(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        if (enabled) {
            enqueueIfEnabled(appContext)
        } else {
            runCatching {
                WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            }
            runCatching {
                val nm = appContext.getSystemService(NotificationManager::class.java)
                nm?.cancel(SmartRecommendationEngine.RECOMMENDATION_NOTIFICATION_ID)
            }
        }
    }

    private fun enqueueWithPolicy(appContext: Context, policy: ExistingWorkPolicy) {
        val delayMillis = SmartRecommendationEngine.computeNextDelayMillis(
            nowMillis = System.currentTimeMillis(),
            randomUnit = Random.nextDouble()
        )
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SmartRecommendationWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(appContext).enqueueUniqueWork(UNIQUE_WORK_NAME, policy, request)
        }
    }
}
