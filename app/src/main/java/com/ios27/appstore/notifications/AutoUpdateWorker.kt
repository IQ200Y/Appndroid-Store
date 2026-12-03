package com.ios27.appstore.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Periodic WorkManager worker that runs [AutoUpdateManager.runAutoUpdatePass]
 * when "Auto-Update Apps & Games" is enabled.
 */
class AutoUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { SettingsRepository.init(applicationContext) }
        runCatching { BatterySaverManager.init(applicationContext) }
        if (!SettingsRepository.settings.value.autoUpdateAppsEnabled ||
            BatterySaverManager.state.value.shouldPauseBackgroundChecks
        ) {
            return Result.success()
        }

        return try {
            AutoUpdateManager.runAutoUpdatePass(applicationContext, bypassCooldown = false)
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Auto-update background worker failed", t)
            if (t is IOException && runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "AutoUpdateWorker"
        private const val MAX_ATTEMPTS = 2
    }
}
