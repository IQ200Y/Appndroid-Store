package com.ios27.appstore.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.ios27.appstore.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Coordinates Android 13+ `POST_NOTIFICATIONS` permission checks, one-time
 * prompt emission on first download, and deep-link [PendingIntent] creation.
 */
object NotificationPermissionHelper {
    const val EXTRA_OPEN_PACKAGE_NAME = "com.ios27.appstore.extra.OPEN_PACKAGE_NAME"
    const val EXTRA_OPEN_UPDATES_SHEET = "com.ios27.appstore.extra.OPEN_UPDATES_SHEET"
    private const val ACTION_OPEN_APP_DETAIL = "com.ios27.appstore.action.OPEN_APP_DETAIL"
    private const val ACTION_OPEN_UPDATES_SHEET = "com.ios27.appstore.action.OPEN_UPDATES_SHEET"
    private const val PREFS_NAME = "ios27_notifications_prefs_v1"
    private const val KEY_HAS_REQUESTED_ON_DOWNLOAD = "has_requested_notif_on_download"

    private val _permissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<Unit> = _permissionRequests.asSharedFlow()

    /**
     * Returns `true` when notification posting is permitted (always `true` below API 33,
     * or when `POST_NOTIFICATIONS` is granted on API 33+).
     */
    fun isPermissionGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return runCatching {
            ContextCompat.checkSelfPermission(
                context.applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    /**
     * Emits a single permission prompt request on the user's first download if
     * `POST_NOTIFICATIONS` has not yet been requested or granted on API 33+.
     */
    fun requestOnFirstDownloadIfNeeded(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val appContext = context.applicationContext
        val prefs = runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull() ?: return
        requestOnFirstDownloadIfNeeded(
            prefs = prefs,
            permissionGranted = isPermissionGranted(appContext),
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    internal fun requestOnFirstDownloadIfNeeded(
        prefs: SharedPreferences,
        permissionGranted: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU || permissionGranted) return false
        if (prefs.getBoolean(KEY_HAS_REQUESTED_ON_DOWNLOAD, false)) return false
        prefs.edit().putBoolean(KEY_HAS_REQUESTED_ON_DOWNLOAD, true).apply()
        _permissionRequests.tryEmit(Unit)
        return true
    }

    /**
     * Builds an immutable [PendingIntent] targeting [MainActivity] to open the
     * product detail screen for [packageName].
     */
    fun createOpenAppDetailPendingIntent(
        context: Context,
        packageName: String,
        requestCode: Int
    ): PendingIntent {
        val appContext = context.applicationContext
        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_APP_DETAIL
            putExtra(EXTRA_OPEN_PACKAGE_NAME, packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Builds an immutable [PendingIntent] targeting [MainActivity] with
     * [EXTRA_OPEN_UPDATES_SHEET] set so the Available Updates sheet expands on launch.
     */
    fun createOpenUpdatesSheetPendingIntent(
        context: Context,
        requestCode: Int
    ): PendingIntent {
        val appContext = context.applicationContext
        val intent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_UPDATES_SHEET
            putExtra(EXTRA_OPEN_UPDATES_SHEET, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
