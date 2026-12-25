package com.ios27.appstore.installer.root

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Bound Dhizuku UserService executed inside Dhizuku's Device Owner process.
 *
 * Uses [PackageInstaller] directly (NEVER `pm` shell commands, since Device Owner runs
 * under the Dhizuku app UID rather than `shell`/`root`) to perform silent single-APK,
 * multi-split APK installs and silent uninstalls with zero user confirmation popups.
 */
@Keep
class DhizukuInstallUserService : IShellInstallService.Stub {

    private val context: Context

    @Keep
    constructor(context: Context) : super() {
        this.context = context.applicationContext ?: context
    }

    override fun destroy() {
        // Safe no-op teardown: never call exitProcess(0) inside Dhizuku's host process.
    }

    override fun createInstallSession(installerPackage: String?): String = try {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        params.setInstallReason(PackageManager.INSTALL_REASON_USER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        "OK:Success: created install session [$sessionId]"
    } catch (t: Throwable) {
        "ERR:${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
    }

    override fun writeInstallSplit(
        sessionId: String?,
        splitName: String?,
        sizeBytes: Long,
        pfd: ParcelFileDescriptor?,
        callback: IShellProgressCallback?
    ): String {
        val sid = sessionId?.trim()?.toIntOrNull()
        val name = splitName?.trim().orEmpty()
        if (sid == null || sid <= 0) {
            pfd?.runCatching { close() }
            return "ERR:Invalid session id"
        }
        if (!SAFE_SPLIT_NAME.matches(name)) {
            pfd?.runCatching { close() }
            return "ERR:Invalid split name"
        }
        if (sizeBytes <= 0L || pfd == null) {
            pfd?.runCatching { close() }
            return "ERR:Invalid APK descriptor or size"
        }

        val installer = context.packageManager.packageInstaller
        var session: PackageInstaller.Session? = null
        return try {
            session = installer.openSession(sid)
            val out = session.openWrite(name, 0L, sizeBytes)
            try {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var copied = 0L
                    var lastReportBytes = 0L
                    var lastReportTimeMs = System.currentTimeMillis()
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            copied += read.toLong()
                            val now = System.currentTimeMillis()
                            if (callback != null &&
                                copied - lastReportBytes >= PROGRESS_STEP_BYTES &&
                                now - lastReportTimeMs >= PROGRESS_STEP_MS
                            ) {
                                lastReportBytes = copied
                                lastReportTimeMs = now
                                runCatching { callback.onBytesWritten(copied) }
                            }
                        }
                    }
                    out.flush()
                    runCatching { session.fsync(out) }
                    if (callback != null && copied > lastReportBytes) {
                        runCatching { callback.onBytesWritten(copied) }
                    }
                }
            } finally {
                runCatching { out.close() }
            }
            "OK:Success"
        } catch (t: Throwable) {
            pfd.runCatching { close() }
            "ERR:${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
        } finally {
            runCatching { session?.close() }
        }
    }

    override fun commitInstallSession(sessionId: String?): String {
        val sid = sessionId?.trim()?.toIntOrNull()
            ?: return "ERR:Invalid session id"
        val installer = context.packageManager.packageInstaller
        val action = "com.ios27.appstore.DHIZUKU_COMMIT_${sid}_${System.nanoTime()}"
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<String?>(null)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) {
                    resultRef.compareAndSet(null, "ERR:Empty commit broadcast")
                    latch.countDown()
                    return
                }
                val status = intent.getIntExtra(
                    PackageInstaller.EXTRA_STATUS,
                    PackageInstaller.STATUS_FAILURE
                )
                val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty().trim()
                val mapped = when (status) {
                    PackageInstaller.STATUS_SUCCESS -> "OK:Success"
                    PackageInstaller.STATUS_PENDING_USER_ACTION ->
                        "ERR:Dhizuku Device Owner inactive (user confirmation required)"
                    else -> "ERR:Failure [${statusMsg.ifBlank { "status $status" }}]"
                }
                resultRef.compareAndSet(null, mapped)
                latch.countDown()
            }
        }

        registerLocalReceiver(receiver, IntentFilter(action))
        var session: PackageInstaller.Session? = null
        return try {
            val intent = Intent(action).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutablePendingIntentFlag()
            val pending = PendingIntent.getBroadcast(context, sid, intent, flags)
            session = installer.openSession(sid)
            session.commit(pending.intentSender)
            runCatching { session.close() }
            session = null

            val signaled = latch.await(COMMIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!signaled) {
                "ERR:Dhizuku commit timed out after ${COMMIT_TIMEOUT_SECONDS}s"
            } else {
                resultRef.get() ?: "ERR:Dhizuku commit returned no result"
            }
        } catch (t: Throwable) {
            "ERR:${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
        } finally {
            runCatching { session?.close() }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    override fun abandonInstallSession(sessionId: String?) {
        val sid = sessionId?.trim()?.toIntOrNull() ?: return
        runCatching { context.packageManager.packageInstaller.abandonSession(sid) }
    }

    override fun uninstallPackage(packageName: String?): String {
        val pkg = packageName?.trim().orEmpty()
        if (!SAFE_TOKEN.matches(pkg)) return "ERR:Invalid package name"
        val installer = context.packageManager.packageInstaller
        val action = "com.ios27.appstore.DHIZUKU_UNINSTALL_${pkg.hashCode()}_${System.nanoTime()}"
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<String?>(null)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent == null) {
                    resultRef.compareAndSet(null, "ERR:Empty uninstall broadcast")
                    latch.countDown()
                    return
                }
                val status = intent.getIntExtra(
                    PackageInstaller.EXTRA_STATUS,
                    PackageInstaller.STATUS_FAILURE
                )
                val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty().trim()
                val mapped = when (status) {
                    PackageInstaller.STATUS_SUCCESS -> "OK:Success"
                    PackageInstaller.STATUS_PENDING_USER_ACTION ->
                        "ERR:Dhizuku Device Owner inactive (user confirmation required)"
                    else -> "ERR:Failure [${statusMsg.ifBlank { "status $status" }}]"
                }
                resultRef.compareAndSet(null, mapped)
                latch.countDown()
            }
        }

        registerLocalReceiver(receiver, IntentFilter(action))
        return try {
            val intent = Intent(action).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutablePendingIntentFlag()
            val pending = PendingIntent.getBroadcast(context, pkg.hashCode(), intent, flags)
            installer.uninstall(pkg, pending.intentSender)

            val signaled = latch.await(UNINSTALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!signaled) {
                "ERR:Dhizuku uninstall timed out after ${UNINSTALL_TIMEOUT_SECONDS}s"
            } else {
                resultRef.get() ?: "ERR:Dhizuku uninstall returned no result"
            }
        } catch (t: Throwable) {
            "ERR:${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun registerLocalReceiver(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }

    private fun mutablePendingIntentFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 256L * 1024L
        private const val PROGRESS_STEP_MS = 60L
        private const val COMMIT_TIMEOUT_SECONDS = 180L
        private const val UNINSTALL_TIMEOUT_SECONDS = 60L

        private val SAFE_TOKEN = Regex("^[A-Za-z0-9._-]+$")
        private val SAFE_SPLIT_NAME = Regex("^[A-Za-z0-9._-]+\\.apk$")
    }
}
