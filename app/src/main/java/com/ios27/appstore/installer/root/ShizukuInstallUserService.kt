package com.ios27.appstore.installer.root

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Bound Shizuku UserService executed inside Shizuku's privileged shell/root process.
 *
 * Streams single and split APKs via Binder [ParcelFileDescriptor] directly into
 * `pm install-write -S <bytes> <sessionId> <index>.apk -` so private cache APKs
 * install silently without SELinux app_data_file denials or temporary file copies.
 */
@Keep
class ShizukuInstallUserService : IShellInstallService.Stub {

    @Keep
    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun createInstallSession(installerPackage: String?): String {
        var remaining = installerPackage?.trim().orEmpty()
        var allowDowngrade = false
        var bypassLowTargetSdk = false
        while (true) {
            when {
                remaining.startsWith("downgrade:") -> {
                    allowDowngrade = true
                    remaining = remaining.removePrefix("downgrade:").trim()
                }
                remaining.startsWith("bypass_sdk:") -> {
                    bypassLowTargetSdk = true
                    remaining = remaining.removePrefix("bypass_sdk:").trim()
                }
                else -> break
            }
        }
        val installer = remaining
        val flags = buildList {
            add("-r")
            if (allowDowngrade) add("-d")
            if (bypassLowTargetSdk && android.os.Build.VERSION.SDK_INT >= 34) {
                add("--bypass-low-target-sdk-block")
            }
        }.toTypedArray()
        if (installer.isNotEmpty() && SAFE_TOKEN.matches(installer)) {
            val withInstaller = runPmCommand("pm", "install-create", "-i", installer, *flags)
            if (withInstaller.startsWith("OK:")) {
                return withInstaller
            }
        }
        // Safe automatic fallback without -i if a device rejects the installer package flag.
        return runPmCommand("pm", "install-create", *flags)
    }

    override fun writeInstallSplit(
        sessionId: String?,
        splitName: String?,
        sizeBytes: Long,
        pfd: ParcelFileDescriptor?,
        callback: IShellProgressCallback?
    ): String {
        val sid = sessionId?.trim().orEmpty()
        val name = splitName?.trim().orEmpty()
        if (!SESSION_ID_REGEX.matches(sid)) {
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

        val process = try {
            ProcessBuilder(
                "pm",
                "install-write",
                "-S",
                sizeBytes.toString(),
                sid,
                name,
                "-"
            ).redirectErrorStream(true).start()
        } catch (t: Throwable) {
            pfd.runCatching { close() }
            return "ERR:${t.message ?: t.javaClass.simpleName}"
        }

        val outputBuffer = StringBuilder()
        val readerThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (outputBuffer.length < MAX_OUTPUT_CHARS) {
                            if (outputBuffer.isNotEmpty()) outputBuffer.append('\n')
                            outputBuffer.append(line)
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        var writeFailure: Throwable? = null
        try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                process.outputStream.use { stdin ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var copied = 0L
                    var lastReportBytes = 0L
                    var lastReportTimeMs = System.currentTimeMillis()
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (read > 0) {
                            stdin.write(buffer, 0, read)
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
                    stdin.flush()
                    if (callback != null && copied > lastReportBytes) {
                        runCatching { callback.onBytesWritten(copied) }
                    }
                }
            }
        } catch (t: Throwable) {
            writeFailure = t
            runCatching { process.outputStream.close() }
        }

        val finished = process.waitFor(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return "ERR:pm install-write timed out"
        }
        runCatching { readerThread.join(1_000L) }

        val exit = process.exitValue()
        val outText = outputBuffer.toString().trim()
        if (writeFailure != null) {
            return "ERR:${outText.ifBlank { writeFailure.message ?: "Stream write failed" }}"
        }
        return if (exit == 0) {
            "OK:$outText"
        } else {
            "ERR:${outText.ifBlank { "pm install-write exited with $exit" }}"
        }
    }

    override fun commitInstallSession(sessionId: String?): String {
        val sid = sessionId?.trim().orEmpty()
        if (!SESSION_ID_REGEX.matches(sid)) return "ERR:Invalid session id"
        return runPmCommand(
            "pm",
            "install-commit",
            sid,
            timeoutSeconds = COMMIT_TIMEOUT_SECONDS,
            requireSuccessOutput = true
        )
    }

    override fun abandonInstallSession(sessionId: String?) {
        val sid = sessionId?.trim().orEmpty()
        if (!SESSION_ID_REGEX.matches(sid)) return
        runCatching { runPmCommand("pm", "install-abandon", sid, timeoutSeconds = 15L) }
    }

    override fun uninstallPackage(packageName: String?): String {
        val pkg = packageName?.trim().orEmpty()
        if (!SAFE_TOKEN.matches(pkg)) return "ERR:Invalid package name"
        return runPmCommand(
            "pm",
            "uninstall",
            pkg,
            timeoutSeconds = 60L,
            requireSuccessOutput = true
        )
    }

    private fun runPmCommand(
        vararg command: String,
        timeoutSeconds: Long = 30L,
        requireSuccessOutput: Boolean = false
    ): String = try {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        val outputBuffer = StringBuilder()
        val readerThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (outputBuffer.length < MAX_OUTPUT_CHARS) {
                            if (outputBuffer.isNotEmpty()) outputBuffer.append('\n')
                            outputBuffer.append(line)
                        }
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            runCatching { readerThread.join(1_000L) }
            "ERR:${command.firstOrNull().orEmpty()} timed out"
        } else {
            runCatching { readerThread.join(1_000L) }
            val output = outputBuffer.toString().trim()
            val exitCode = process.exitValue()
            val ok = if (requireSuccessOutput) {
                isPmSuccessOutput(exitCode, output)
            } else {
                exitCode == 0
            }
            if (ok) {
                "OK:$output"
            } else {
                "ERR:${output.ifBlank { "Command failed with exit $exitCode" }}"
            }
        }
    } catch (e: IOException) {
        "ERR:${e.message ?: e.javaClass.simpleName}"
    } catch (t: Throwable) {
        "ERR:${t.message ?: t.javaClass.simpleName}"
    }

    companion object {
        internal fun isPmSuccessOutput(exitCode: Int, output: String): Boolean {
            if (exitCode != 0) return false
            val lower = output.lowercase()
            if (lower.contains("failure") ||
                lower.contains("install_failed") ||
                lower.contains("install_parse_failed") ||
                lower.contains("delete_failed") ||
                lower.contains("securityexception") ||
                lower.contains("exception")
            ) {
                return false
            }
            return lower.contains("success")
        }
        private const val INSTALLER_VENDING = "com.android.vending"
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 256L * 1024L
        private const val PROGRESS_STEP_MS = 60L
        private const val WRITE_TIMEOUT_SECONDS = 180L
        private const val COMMIT_TIMEOUT_SECONDS = 180L
        private const val MAX_OUTPUT_CHARS = 4096
        private val SESSION_ID_REGEX = Regex("^\\d+$")
        private val SAFE_TOKEN = Regex("^[A-Za-z0-9._-]+$")
        private val SAFE_SPLIT_NAME = Regex("^[A-Za-z0-9._-]+\\.apk$")
    }
}
