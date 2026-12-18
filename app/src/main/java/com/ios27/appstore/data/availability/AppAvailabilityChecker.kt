package com.ios27.appstore.data.availability

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.model.Restriction
import com.ios27.appstore.MainActivity
import com.ios27.appstore.R
import com.ios27.appstore.data.remote.play.PlayClientProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Isolated read-only availability probe for watched apps.
 * Works for both signed-in and anonymous users via [PlayClientProvider].
 */
object AppAvailabilityChecker {

    private const val TAG = "AppAvailabilityChecker"
    const val CHANNEL_ID = "app_availability_alerts"
    private const val PER_APP_TIMEOUT_MS = 12_000L
    private const val NOTIFICATION_ID_BASE = 84_000

    suspend fun checkAllNow(context: Context): Int = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        AppAvailabilityWatchlistStore.init(appCtx)

        val snapshot = AppAvailabilityWatchlistStore.entries.value
        if (snapshot.isEmpty()) {
            AppAvailabilityScheduler.sync(appCtx)
            return@withContext 0
        }

        // Remove any watched app that is already installed on the device.
        val waitingEntries = mutableListOf<WatchedAppEntry>()
        for (entry in snapshot) {
            if (isPackageInstalled(appCtx, entry.packageName)) {
                AppAvailabilityWatchlistStore.remove(appCtx, entry.packageName)
            } else if (entry.status == WatchStatus.WAITING) {
                waitingEntries.add(entry)
            }
        }

        if (waitingEntries.isEmpty()) {
            AppAvailabilityScheduler.sync(appCtx)
            return@withContext 0
        }

        val manager = runCatching { PlayClientProvider.get(appCtx) }.getOrNull()
        if (manager == null) {
            return@withContext 0
        }

        var newlyAvailableCount = 0
        for (entry in waitingEntries) {
            val nowMs = System.currentTimeMillis()
            val probeResult = try {
                withTimeoutOrNull(PER_APP_TIMEOUT_MS) {
                    manager.withRetry { client ->
                        client.apps.details(
                            entry.packageName,
                            ItemFields.of(
                                AppField.VERSION,
                                AppField.SIZE,
                                AppField.RESTRICTION
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Probe failed for ${entry.packageName}: ${t.message}")
                null
            }

            // Network failure or timeout: preserve existing status without mutating.
            if (probeResult == null) continue

            val versionOk = probeResult.versionCode > 0L &&
                (entry.initialVersionCode <= 0L || probeResult.versionCode > entry.initialVersionCode)
            val sizeOk = probeResult.size > 0L
            val restrictionOk = probeResult.restriction == Restriction.AVAILABLE
            val isAvailable = versionOk && sizeOk && restrictionOk

            val updated = AppAvailabilityWatchlistStore.markChecked(
                context = appCtx,
                packageName = entry.packageName,
                nowMs = nowMs,
                isAvailable = isAvailable
            )

            if (isAvailable && updated != null && updated.notifiedAtMs == null) {
                newlyAvailableCount++
                postAvailabilityNotification(appCtx, updated)
                AppAvailabilityWatchlistStore.markNotified(appCtx, updated.packageName, nowMs)
            }
        }

        AppAvailabilityScheduler.sync(appCtx)
        newlyAvailableCount
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun postAvailabilityNotification(context: Context, entry: WatchedAppEntry) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching {
            ensureNotificationChannel(context)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_PACKAGE_NAME, entry.packageName)
            }
            val requestCode = NOTIFICATION_ID_BASE + (entry.packageName.hashCode() and 0x7FFF)
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(context.getString(R.string.availability_notif_title, entry.appName))
                .setContentText(context.getString(R.string.availability_notif_body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            NotificationManagerCompat.from(context).notify(requestCode, notification)
        }.onFailure { t ->
            Log.w(TAG, "Failed to post availability notification for ${entry.packageName}: ${t.message}")
        }
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.availability_notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        nm.createNotificationChannel(channel)
    }
}
