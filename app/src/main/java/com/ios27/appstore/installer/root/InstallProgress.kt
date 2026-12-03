package com.ios27.appstore.installer.root

import com.ios27.appstore.data.settings.DownloadSourceId

/**
 * Immutable snapshot of the currently running install operation.
 *
 * [progress] is always in 0f..1f; during DOWNLOADING and PAUSED it is the downloaded
 * byte fraction, during INSTALLING it is the byte fraction copied into the
 * PackageInstaller session.
 */
data class InstallProgress(
    val packageName: String,
    val phase: InstallPhase,
    val progress: Float,        // 0f..1f
    val message: String = "",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val partialFilePath: String? = null,
    val forcedSource: DownloadSourceId? = null
)
