package com.ios27.appstore.installer.root

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Process
import com.ios27.appstore.notifications.DownloadNotificationHelper
import java.lang.ref.WeakReference

/**
 * Receives the asynchronous result of a PackageInstaller commit/uninstall.
 *
 * The manifest entry for this receiver is owned by W1; the PendingIntent that
 * targets it is created in [RootPackageInstaller]. The actual UI state update
 * is delegated to [InstallManager.onInstallResult] so there is a single source
 * of truth for progress.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()

        // Some devices still require a user confirmation before applying the
        // session. Launch directly when foregrounded, or post an interactive
        // tap-to-confirm notification when backgrounded so Standard installs complete cleanly.
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = pendingUserActionIntent(intent)
            if (confirmation != null) {
                val resumedActivity = activeActivityRef?.get()?.takeIf {
                    !it.isFinishing && !it.isDestroyed
                }
                val startedFromActivity = if (resumedActivity != null) {
                    runCatching { resumedActivity.startActivity(confirmation) }.isSuccess
                } else {
                    false
                }
                if (startedFromActivity) return

                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val startedInForeground = if (resumedActivity == null && isAppInForeground(context)) {
                    runCatching { context.startActivity(confirmation) }.isSuccess
                } else {
                    false
                }
                if (startedInForeground) return

                if (packageName.isNotBlank()) {
                    InstallManager.onPendingUserConfirmationInBackground(packageName)
                    DownloadNotificationHelper.showPendingUserActionNotification(
                        context = context,
                        packageName = packageName,
                        confirmationIntent = confirmation,
                        apkPath = intent.getStringExtra(EXTRA_APK_PATH)
                    )
                    return
                }
                if (runCatching { context.startActivity(confirmation) }.isSuccess) {
                    return
                }
            }
        }

        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val isUninstall = intent.getBooleanExtra(EXTRA_IS_UNINSTALL, false)
        val success = status == PackageInstaller.STATUS_SUCCESS
        val isConflict = status == PackageInstaller.STATUS_FAILURE_CONFLICT ||
            InstallManager.isSignatureConflictMessage(statusMessage)

        val message = when {
            success && isUninstall -> "Uninstalled $packageName"
            success -> "Installed $packageName"
            isConflict -> "INSTALL_FAILED_UPDATE_INCOMPATIBLE: ${statusMessage.ifBlank { "Signature mismatch" }}"
            statusMessage.isNotBlank() -> statusMessage
            status == PackageInstaller.STATUS_FAILURE_ABORTED ->
                if (isUninstall) "Uninstall cancelled" else "Installation cancelled"
            else -> "Installation failed (status $status)"
        }
        InstallManager.onInstallResult(packageName, success, message, isUninstall)
    }

    private fun isAppInForeground(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        val ownPid = Process.myPid()
        val ownPkg = context.packageName
        am.runningAppProcesses?.any { proc ->
            (proc.pid == ownPid || proc.processName == ownPkg) &&
                proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } == true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun pendingUserActionIntent(intent: Intent): Intent? =
        intent.getParcelableExtra(Intent.EXTRA_INTENT)

    companion object {
        const val ACTION_INSTALL_RESULT = "com.ios27.appstore.installer.root.INSTALL_RESULT"
        const val EXTRA_PACKAGE_NAME = "com.ios27.appstore.installer.root.EXTRA_PACKAGE_NAME"
        const val EXTRA_REQUEST_CODE = "com.ios27.appstore.installer.root.EXTRA_REQUEST_CODE"
        const val EXTRA_IS_UNINSTALL = "com.ios27.appstore.installer.root.EXTRA_IS_UNINSTALL"
        const val EXTRA_APK_PATH = "com.ios27.appstore.installer.root.EXTRA_APK_PATH"

        @Volatile
        private var activeActivityRef: WeakReference<Activity>? = null

        fun onActivityResumed(activity: Activity) {
            activeActivityRef = WeakReference(activity)
        }

        fun onActivityPaused(activity: Activity) {
            if (activeActivityRef?.get() === activity) {
                activeActivityRef = null
            }
        }
    }
}
