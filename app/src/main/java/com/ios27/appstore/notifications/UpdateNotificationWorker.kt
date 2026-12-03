package com.ios27.appstore.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException

/**
 * Background WorkManager worker that checks for Play and non-Play app updates
 * and posts deduplicated notifications via [UpdateNotificationEngine].
 */
class UpdateNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { SettingsRepository.init(applicationContext) }
        runCatching { BatterySaverManager.init(applicationContext) }
        if (!SettingsRepository.settings.value.updateNotificationsEnabled ||
            BatterySaverManager.state.value.shouldPauseBackgroundChecks
        ) {
            return Result.success()
        }
        runCatching { NotificationChannels.ensureCreated(applicationContext) }
        runCatching { GooglePlayAuthManager.init(applicationContext) }
        runCatching { InstalledAppsRepository.ensureStarted(applicationContext) }

        return try {
            val updates = UpdatesRepository.checkForUpdatesAndAwait(applicationContext, force = false)
            UpdateNotificationEngine.evaluateAndNotify(applicationContext, updates)
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Background app update check failed", t)
            if (t is IOException && runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "UpdateNotifWorker"
        private const val MAX_ATTEMPTS = 2
    }
}