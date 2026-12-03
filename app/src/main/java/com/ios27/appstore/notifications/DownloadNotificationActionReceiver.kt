package com.ios27.appstore.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles `Pause`, `Resume`, `Cancel`, `Update`, and `Update All` action button
 * taps on download and app-update notifications.
 */
class DownloadNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME)?.trim().orEmpty()
        val appContext = context.applicationContext
        runCatching { SettingsRepository.init(appContext) }
        runCatching { InstallManager.init(appContext) }

        when (action) {
            ACTION_PAUSE -> {
                if (pkg.isEmpty()) return
                InstallerEngine.pauseDownload(pkg)
            }

            ACTION_RESUME -> {
                if (pkg.isEmpty()) return
                val paused = InstallManager.pausedDownloads.value[pkg]
                val resolvedApp = paused?.app
                    ?: InstallManager.appMetadataFor(pkg)
                    ?: AppInfo(packageName = pkg, name = pkg)
                InstallerEngine.resumeDownload(resolvedApp, paused?.forcedSource)
            }

            ACTION_CANCEL -> {
                if (pkg.isEmpty()) return
                InstallerEngine.cancelDownload(pkg)
                DownloadNotificationHelper.cancelActiveDownloadNotification(appContext, pkg)
            }

            ACTION_UPDATE_SINGLE -> {
                if (pkg.isEmpty()) return
                UpdateNotificationEngine.cancelNotification(appContext)
                runCatching { GooglePlayAuthManager.init(appContext) }
                val inMemoryApp = UpdatesRepository.availableUpdates.value
                    .firstOrNull { it.packageName == pkg }
                    ?.playApp
                    ?: InstallManager.appMetadataFor(pkg)
                if (inMemoryApp != null) {
                    InstallerEngine.startDownload(inMemoryApp)
                } else {
                    val pendingResult = goAsync()
                    receiverScope.launch {
                        try {
                            val resolved = UpdatesRepository.findUpdateApp(appContext, pkg)
                                ?: InstallManager.appMetadataFor(pkg)
                                ?: AppInfo(packageName = pkg, name = pkg)
                            InstallerEngine.startDownload(resolved)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }

            ACTION_UPDATE_ALL -> {
                UpdateNotificationEngine.cancelNotification(appContext)
                runCatching { GooglePlayAuthManager.init(appContext) }
                val inMemoryUpdates = UpdatesRepository.availableUpdates.value
                if (inMemoryUpdates.isNotEmpty()) {
                    InstallManager.updateAll(inMemoryUpdates.map { it.playApp })
                } else {
                    val pendingResult = goAsync()
                    receiverScope.launch {
                        try {
                            val updates = UpdatesRepository.loadCachedUpdates(appContext)
                            if (updates.isNotEmpty()) {
                                InstallManager.updateAll(updates.map { it.playApp })
                            }
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.ios27.appstore.notifications.ACTION_PAUSE"
        const val ACTION_RESUME = "com.ios27.appstore.notifications.ACTION_RESUME"
        const val ACTION_CANCEL = "com.ios27.appstore.notifications.ACTION_CANCEL"
        const val ACTION_UPDATE_SINGLE = "com.ios27.appstore.notifications.ACTION_UPDATE_SINGLE"
        const val ACTION_UPDATE_ALL = "com.ios27.appstore.notifications.ACTION_UPDATE_ALL"
        const val EXTRA_PACKAGE_NAME = "com.ios27.appstore.notifications.EXTRA_PACKAGE_NAME"

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Creates a deterministic immutable [PendingIntent] scoped to `(packageName, action)`. */
        fun createActionPendingIntent(
            context: Context,
            packageName: String,
            action: String
        ): PendingIntent {
            val appContext = context.applicationContext
            val intent = Intent(appContext, DownloadNotificationActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_PACKAGE_NAME, packageName)
            }
            val requestCode = ((packageName.hashCode() * 31) + action.hashCode()) and 0x7FFFFFFF
            return PendingIntent.getBroadcast(
                appContext,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}