@file:Suppress("DEPRECATION")

package com.ios27.appstore.installer.root

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.FileData
import com.ios27.appstore.data.settings.DownloadSpeedLimiter
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/**
 * Places Google Play OBB expansion files at the location Android expects before
 * the native install confirmation, so a split-APK install of a game no longer
 * fails at launch with "Download failed because you may not have purchased this
 * app" (that error is what the platform shows when the APKs are installed but
 * their expansion files are missing).
 *
 * The canonical paths are:
 * ```
 * /sdcard/Android/obb/<pkg>/main.<obbVersionCode>.<pkg>.obb
 * /sdcard/Android/obb/<pkg>/patch.<obbVersionCode>.<pkg>.obb
 * ```
 * The `obbVersionCode` and the SHA-1 used for verification both come verbatim
 * from the delivery's `additionalFile` entry (see [FileData.obbType]).
 *
 * Placement is strictly best-effort with respect to the APK install: a missing
 * permission, a failed download or a checksum mismatch is reported to the user
 * but never throws into the caller, so the APKs are always installed. This is a
 * separate object from [RootPackageInstaller] on purpose — OBBs are external
 * data files, never members of a PackageInstaller session.
 */
object ObbInstaller {
    private const val TAG = "ObbInstaller"
    private const val BUFFER_SIZE = 64 * 1024
    private const val USER_AGENT = "iOS27AppStore/1.0 (Android)"

    /** One OBB written successfully. [type] is `0` main / `1` patch. */
    data class Placement(val type: Int, val file: File)

    private val client: OkHttpClient get() = NetworkModule.downloadOkHttpClient

    /**
     * Checks that we can write to shared external storage, tells the user what
     * to do when we cannot, and (on API 30+) opens the All-files-access settings
     * page for this exact package. Returns `true` only when placement should be
     * attempted. Never throws and never blocks the caller's APK install.
     */
    fun ensureAccess(context: Context, onMessage: (String) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) return true
            onMessage(
                "Grant “All files” access so this game's OBB data can be installed, " +
                    "then tap Get again."
            )
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (t: Throwable) {
                Log.e(TAG, "Could not launch all-files-access settings: ${t.message}")
            }
            return false
        }

        // API 26..29: MANAGE_EXTERNAL_STORAGE does not exist yet; the legacy
        // WRITE_EXTERNAL_STORAGE permission (declared with maxSdkVersion=29)
        // governs writes to /sdcard/Android/obb.
        val granted = try {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        if (granted) return true
        onMessage("Grant Storage permission so this game's OBB data can be installed.")
        runCatching {
            val settingsIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
        }.onFailure { t ->
            Log.e(TAG, "Could not launch app details settings: ${t.message}")
        }
        return false
    }

    /**
     * Downloads and writes every OBB in [obbs] under the canonical directory for
     * [packageName]. Returns the placements that succeeded. Individual failures
     * are logged and surfaced through [onMessage] but never abort the loop or
     * the caller's install. Cancellation propagates so the install job can stop.
     */
    suspend fun placeAll(
        context: Context,
        packageName: String,
        obbs: List<FileData>,
        cancelled: () -> Boolean = { false },
        onMessage: (String) -> Unit = { InstallManager.notifyUser(it) },
        onProgress: (placed: Int, total: Int) -> Unit = { _, _ -> }
    ): List<Placement> = withContext(Dispatchers.IO) {
        val targets = obbs.filter { it.isObb && it.url.isNotBlank() }
        if (targets.isEmpty() || packageName.isBlank()) return@withContext emptyList()

        val obbDir = File(
            Environment.getExternalStorageDirectory(),
            "Android${File.separator}obb${File.separator}$packageName"
        )
        val useRootCopy = !hasDirectStorageAccess(context) && InstallerEngine.status.value.rootGranted
        if (!useRootCopy && !ensureAccess(context, onMessage)) {
            Log.w(TAG, "OBB placement skipped: external storage access not granted")
            return@withContext emptyList()
        }

        val stagingDir = if (useRootCopy) {
            File(context.cacheDir, "play_obb_staging/$packageName").apply { mkdirs() }
        } else {
            if (!obbDir.exists() && !obbDir.mkdirs()) {
                val message = "Cannot create OBB directory ${obbDir.absolutePath}"
                Log.e(TAG, message)
                onMessage(message)
                return@withContext emptyList()
            }
            obbDir
        }

        val placed = ArrayList<Placement>(targets.size)
        targets.forEachIndexed { index, obb ->
            currentCoroutineContext().ensureActive()
            if (cancelled()) throw CancellationException("Download cancelled")

            val prefix = if (obb.obbType == 0) "main" else "patch"
            val version = obb.versionCode.coerceAtLeast(0L)
            val fileName = "$prefix.$version.$packageName.obb"
            val finalTarget = File(obbDir, fileName)
            val downloadTarget = File(stagingDir, fileName)
            try {
                downloadObb(obb, downloadTarget, cancelled)
                if (useRootCopy) {
                    InstallerEngine.ensureShellConfigured()
                    val destDirQuoted = quoteShell(obbDir.absolutePath)
                    val srcQuoted = quoteShell(downloadTarget.absolutePath)
                    val destQuoted = quoteShell(finalTarget.absolutePath)
                    val copyRes = Shell.cmd(
                        "mkdir -p $destDirQuoted && cp -f $srcQuoted $destQuoted && chmod 644 $destQuoted"
                    ).exec()
                    runCatching { downloadTarget.delete() }
                    if (!copyRes.isSuccess) {
                        throw IOException("Root OBB copy failed: ${(copyRes.err + copyRes.out).joinToString("; ")}")
                    }
                }
                placed += Placement(obb.obbType, finalTarget)
                Log.d(
                    "PlayDelivery",
                    "OBB ready pkg=$packageName type=$prefix version=$version " +
                        "path=${finalTarget.absolutePath} root=$useRootCopy"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "OBB download failed pkg=$packageName file=$fileName: ${t.message}", t)
                onMessage(
                    "Could not install game data ($prefix OBB): " +
                        (t.message?.takeIf { it.isNotBlank() } ?: "download failed")
                )
            }
            onProgress(index + 1, targets.size)
        }
        if (useRootCopy) {
            runCatching { stagingDir.delete() }
        }
        placed
    }

    /**
     * Streams one OBB to a `.part` sibling, verifies its SHA-1 when the delivery
     * supplied one, then atomically replaces [target]. A pre-existing file whose
     * size and checksum already match is kept untouched.
     */
    private suspend fun downloadObb(
        obb: FileData,
        target: File,
        cancelled: () -> Boolean
    ) = withContext(Dispatchers.IO) {
        if (isValidExisting(target, obb)) {
            Log.d(TAG, "OBB already present and valid: ${target.absolutePath}")
            return@withContext
        }

        val requestBuilder = Request.Builder()
            .url(obb.url)
            .header("User-Agent", USER_AGENT)
        obb.downloadCookie?.takeIf { it.isNotBlank() }?.let {
            requestBuilder.header("Cookie", it)
        }
        val digest = if (obb.sha1.isNotBlank()) {
            runCatching { MessageDigest.getInstance("SHA-1") }.getOrNull()
        } else {
            null
        }

        val partial = File(target.parentFile, "${target.name}.part")
        if (partial.exists() && !partial.delete()) partial.deleteOnExit()
        var completed = false
        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} while downloading OBB")
                }
                val body = response.body
                partial.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            if (cancelled()) throw CancellationException("Download cancelled")
                            currentCoroutineContext().ensureActive()
                            val chunkSize = DownloadSpeedLimiter.recommendedChunkSize(BUFFER_SIZE)
                            val n = input.read(buffer, 0, chunkSize)
                            if (n == -1) break
                            if (n > 0) {
                                out.write(buffer, 0, n)
                                digest?.update(buffer, 0, n)
                                DownloadSpeedLimiter.acquire(n, cancelled)
                            }
                        }
                        out.flush()
                    }
                }
            }
            if (cancelled()) throw CancellationException("Download cancelled")

            if (digest != null) {
                val actual = hex(digest.digest())
                if (!obb.sha1.equals(actual, ignoreCase = true)) {
                    throw IOException("OBB checksum mismatch: expected ${obb.sha1}, got $actual")
                }
            }
            if (obb.sizeBytes > 0L && partial.length() != obb.sizeBytes) {
                Log.w(
                    TAG,
                    "OBB size ${partial.length()} differs from advertised ${obb.sizeBytes} " +
                        "for ${target.name}; keeping the downloaded file"
                )
            }

            if (target.exists() && !target.delete()) {
                throw IOException("Cannot replace existing OBB ${target.absolutePath}")
            }
            if (!partial.renameTo(target)) {
                partial.inputStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            output.write(buffer, 0, n)
                        }
                        output.flush()
                    }
                }
                if (!partial.delete()) partial.deleteOnExit()
            }
            completed = true
        } finally {
            if (!completed && partial.exists() && !partial.delete()) partial.deleteOnExit()
        }
    }

    /** True only when an existing OBB still matches the advertised size and SHA-1. */
    private fun isValidExisting(target: File, obb: FileData): Boolean {
        if (!target.exists() || target.length() <= 0L) return false
        if (obb.sizeBytes > 0L && target.length() != obb.sizeBytes) return false
        if (obb.sha1.isBlank()) return true
        val digest = runCatching { MessageDigest.getInstance("SHA-1") }.getOrNull()
            ?: return false
        return try {
            target.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val n = input.read(buffer)
                    if (n == -1) break
                    if (n > 0) digest.update(buffer, 0, n)
                }
            }
            obb.sha1.equals(hex(digest.digest()), ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    private fun hasDirectStorageAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            try {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            } catch (_: Throwable) {
                false
            }
        }

    private fun quoteShell(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}
