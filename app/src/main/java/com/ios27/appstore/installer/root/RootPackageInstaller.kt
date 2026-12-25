package com.ios27.appstore.installer.root

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Result of submitting an install/uninstall request.
 *
 * [accepted] means the request was handed off successfully. When
 * [usedFallback] is true the operation already completed synchronously via a
 * root shell, so the caller may publish SUCCESS/FAILED immediately. When it
 * is false the final result arrives asynchronously through
 * [InstallResultReceiver].
 */
data class InstallSubmission(
    val accepted: Boolean,
    val usedFallback: Boolean,
    val message: String = ""
)

/**
 * Real installation engine.
 *
 * Primary path: android.content.pm.PackageInstaller with a MODE_FULL_INSTALL
 * session. Every APK (base + splits + config splits) is copied into the
 * session with `openWrite`, fsynced and committed through a PendingIntent
 * bound to [InstallResultReceiver].
 *
 * Fallback path: libsu `Shell.cmd("pm install -r <path>")` (or a staged
 * `pm install-create/write/commit` session for multi-APK bundles) whenever
 * PackageInstaller is unavailable or permission is denied. Uninstall uses
 * PackageInstaller.uninstall with a `pm uninstall` fallback as well.
 */
object RootPackageInstaller {
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * Expands [source] into concrete APK files ready for a session.
     *
     * Zip based bundles (.apks / .xapk / .zip, also detected via the "PK"
     * magic bytes) are unpacked into `cacheDir/installer_bundles`; every
     * `*.apk` entry is extracted, with the base APK (no "config." in its
     * name) placed first so PackageInstaller always sees it first.
     * Plain .apk files are returned as-is.
     */
    fun collectApkFiles(context: Context, source: File): List<File> =
        collectApkFilesInto(context.cacheDir, source)

    /** Pure-JVM-testable implementation of [collectApkFiles] parameterized on [cacheDir]. */
    internal fun collectApkFilesInto(cacheDir: File, source: File): List<File> {
        if (!source.exists() || source.length() <= 0L) {
            throw IOException("File not found or empty: ${source.absolutePath}")
        }
        if (!isZip(source)) {
            throw IOException("Downloaded file is not a valid APK or bundle archive")
        }

        // Inspect actual ZIP contents rather than trusting the filename extension alone:
        // mirrors sometimes serve .xapk/.apks/.apkm split bundles under a .apk filename.
        var hasRootManifest = false
        var hasNestedApks = false
        ZipFile(source).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (entry.name == "AndroidManifest.xml") {
                    hasRootManifest = true
                } else if (entry.name.endsWith(".apk", ignoreCase = true)) {
                    hasNestedApks = true
                }
                if (hasRootManifest) break
            }
        }
        if (hasRootManifest) return listOf(source)
        if (!hasNestedApks) {
            throw IOException("Archive contains neither AndroidManifest.xml nor split APK entries")
        }

        val outDir = File(
            cacheDir,
            "installer_bundles/${source.nameWithoutExtension}-${source.lastModified()}"
        )
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw IOException("Cannot create bundle directory ${outDir.absolutePath}")
        }

        val extracted = mutableListOf<File>()
        ZipFile(source).use { zip ->
            val entries: List<ZipEntry> = zip.entries().asSequence().toList().filter { entry ->
                !entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)
            }
            if (entries.isEmpty()) throw IOException("Bundle contains no *.apk entries")

            entries.sortedWith(
                compareBy<ZipEntry> { entry ->
                    val leaf = entry.name.substringAfterLast('/').substringAfterLast('\\').lowercase()
                    when {
                        leaf == "base.apk" -> 0
                        !leaf.contains("config.") && !leaf.startsWith("split_") -> 1
                        else -> 2
                    }
                }.thenBy { it.name.lowercase() }
            ).forEachIndexed { index, entry ->
                val baseSegment = entry.name.substringAfterLast('/').substringAfterLast('\\')
                var name = sanitizeName(baseSegment)
                if (name.isBlank()) name = "split_$index.apk"
                if (!name.endsWith(".apk", ignoreCase = true)) name = "$name.apk"

                val out = File(outDir, "$index-$name")
                BufferedInputStream(zip.getInputStream(entry)).use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            output.write(buf, 0, n)
                        }
                        output.flush()
                    }
                }
                extracted.add(out)
            }
        }
        return filterMultiAbiSplits(extracted)
    }

    /**
     * Filters non-base split APKs in a multi-ABI bundle against [supportedAbis]:
     * - Always keeps the base APK (`index == 0`) and all splits without native `lib/` folders.
     * - Drops non-base splits whose `lib/` contains exclusively unsupported ABIs ONLY when at
     *   least one compatible ABI split exists in the bundle (so genuinely incompatible single-ABI
     *   bundles still reach [ApkCompatibilityValidator] cleanly).
     */
    internal fun filterMultiAbiSplits(
        apks: List<File>,
        supportedAbis: Collection<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()
    ): List<File> {
        if (apks.size <= 1 || supportedAbis.isEmpty()) return apks
        val supported = supportedAbis
            .map { it.trim().lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (supported.isEmpty()) return apks

        val knownAbis = setOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86", "mips", "mips64")
        val splitAbisByIndex = HashMap<Int, Set<String>>()
        for (i in 1 until apks.size) {
            val file = apks[i]
            val found = LinkedHashSet<String>()
            runCatching {
                ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name.startsWith("lib/") && name.endsWith(".so")) {
                            val abi = name.removePrefix("lib/").substringBefore('/').lowercase(java.util.Locale.ROOT)
                            if (abi in knownAbis) found.add(abi)
                        }
                    }
                }
            }
            if (found.isNotEmpty()) {
                splitAbisByIndex[i] = found
            }
        }
        if (splitAbisByIndex.isEmpty()) return apks

        val hasAnyCompatibleAbiSplit = splitAbisByIndex.values.any { abis ->
            abis.any { it in supported }
        }
        if (!hasAnyCompatibleAbiSplit) return apks

        return apks.filterIndexed { index, _ ->
            if (index == 0) return@filterIndexed true
            val abis = splitAbisByIndex[index] ?: return@filterIndexed true
            abis.any { it in supported }
        }
    }

    /**
     * Submits [apkFiles] through [InstallerEngine], which selects Root,
     * Shizuku, or Standard PackageInstaller according to user preference.
     * [onProgress] receives the fraction (0f..1f) of the total bytes written.
     */
    fun install(
        context: Context,
        packageName: String,
        apkFiles: List<File>,
        allowDowngrade: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): InstallSubmission = InstallerEngine.install(context, packageName, apkFiles, allowDowngrade, onProgress)

    /**
     * Uninstalls [packageName] via [InstallerEngine]. Asynchronous Standard
     * results arrive at [InstallResultReceiver]; silent Root/Shizuku uninstalls
     * complete synchronously and report via [InstallSubmission.usedFallback].
     */
    fun uninstall(context: Context, packageName: String): InstallSubmission =
        InstallerEngine.uninstall(context, packageName)

    internal fun uninstallWithPackageInstaller(
        context: Context,
        packageName: String
    ): InstallSubmission = try {
        val installer = context.packageManager.packageInstaller
            ?: throw IOException("PackageInstaller unavailable")

        val intent = Intent(context, InstallResultReceiver::class.java).apply {
            action = InstallResultReceiver.ACTION_INSTALL_RESULT
            putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, packageName)
            putExtra(InstallResultReceiver.EXTRA_IS_UNINSTALL, true)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or statusReceiverFlag()
        val pending = PendingIntent.getBroadcast(
            context, packageName.hashCode(), intent, flags
        )
        installer.uninstall(packageName, pending.intentSender)
        InstallSubmission(true, false, "Uninstall requested")
    } catch (t: Throwable) {
        InstallSubmission(false, true, "Uninstall failed: ${describe(t)}")
    }

    internal fun canRequestUnknownSources(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    internal fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Deletes temporary APK/bundle files and empty bundle directories once no longer needed. */
    fun cleanup(files: List<File>) {
        val candidateDirs = LinkedHashSet<File>()
        files.forEach { file ->
            try {
                file.parentFile?.let { parent ->
                    if (parent.parentFile?.name == "installer_bundles" ||
                        parent.parentFile?.name == "play_downloads"
                    ) {
                        candidateDirs += parent
                    }
                }
                if (file.exists() && !file.delete()) file.deleteOnExit()
            } catch (_: Throwable) {
                // Best-effort cleanup only.
            }
        }
        candidateDirs.forEach { dir ->
            runCatching {
                if (dir.isDirectory && dir.listFiles()?.isEmpty() == true) {
                    dir.delete()
                }
            }
        }
    }

    /** Returns total disk bytes occupied by cached/downloaded APK and bundle files. */
    fun calculateDownloadedApksBytes(context: Context): Long {
        val cacheDir = context.applicationContext.cacheDir ?: return 0L
        var total = 0L
        for (dirName in listOf("play_downloads", "installer_bundles", "store_updates")) {
            val dir = File(cacheDir, dirName)
            if (dir.exists()) {
                dir.walkTopDown().forEach { f ->
                    if (f.isFile) total += f.length().coerceAtLeast(0L)
                }
            }
        }
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && isDownloadedPackageFile(f.name)) {
                total += f.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    /** Deletes cached/downloaded APK and bundle files off the main thread and returns bytes freed. */
    fun clearDownloadedApks(context: Context): Long {
        val cacheDir = context.applicationContext.cacheDir ?: return 0L
        var freed = 0L
        for (dirName in listOf("play_downloads", "installer_bundles", "store_updates")) {
            val dir = File(cacheDir, dirName)
            if (dir.exists()) {
                dir.walkBottomUp().forEach { f ->
                    if (f == dir) return@forEach
                    val size = if (f.isFile) f.length().coerceAtLeast(0L) else 0L
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        freed += size
                    }
                }
            }
        }
        cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && isDownloadedPackageFile(f.name)) {
                val size = f.length().coerceAtLeast(0L)
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    freed += size
                }
            }
        }
        return freed
    }

    private fun isDownloadedPackageFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".apk") ||
            lower.endsWith(".apks") ||
            lower.endsWith(".xapk") ||
            lower.endsWith(".apkm") ||
            lower.endsWith(".part")
    }

    internal fun shouldUseUserActionNotRequired(apiLevel: Int, isUpdate: Boolean): Boolean =
        apiLevel >= Build.VERSION_CODES.S && isUpdate

    internal fun shouldUseGentleUpdateConstraints(
        apiLevel: Int,
        isUpdate: Boolean,
        isSilentBackgroundAutoUpdate: Boolean
    ): Boolean = apiLevel >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        isUpdate &&
        isSilentBackgroundAutoUpdate

    private fun abandonStaleSessions(installer: PackageInstaller, packageName: String) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val staleAgeMs = 30L * 60_000L
            for (info in installer.mySessions) {
                if (info.isActive) continue
                val samePackage = info.appPackageName == packageName
                val isOrphanedOld = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    (nowMs - info.createdMillis) > staleAgeMs
                if (samePackage || isOrphanedOld) {
                    runCatching { installer.abandonSession(info.sessionId) }
                }
            }
        }
    }

    internal fun installWithPackageInstaller(
        context: Context,
        packageName: String,
        apkFiles: List<File>,
        onProgress: (Float) -> Unit,
        isUpdate: Boolean = false,
        requestUpdateOwnership: Boolean = false,
        isSilentBackgroundAutoUpdate: Boolean = false
    ): InstallSubmission {
        val installer = context.packageManager.packageInstaller
            ?: return InstallSubmission(false, false, "PackageInstaller unavailable")

        abandonStaleSessions(installer, packageName)

        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        // setInstallerPackageName only exists from API 34; on older devices the
        // caller is recorded as the installer automatically.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                params.setInstallerPackageName(context.packageName)
            } catch (_: Throwable) {
                // Optional hint only.
            }
            if (requestUpdateOwnership) {
                runCatching { params.setRequestUpdateOwnership(true) }
            }
        }
        try {
            params.setAppPackageName(packageName)
        } catch (_: Throwable) {
            // Optional hint.
        }
        // Mark this session as a user-initiated install from an app store so
        // the platform attributes it correctly (e.g. in Settings / install
        // source reporting).
        params.setInstallReason(PackageManager.INSTALL_REASON_USER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        try {
            params.setSize(apkFiles.sumOf { it.length() })
        } catch (_: Throwable) {
            // Optional size hint.
        }
        if (shouldUseUserActionNotRequired(Build.VERSION.SDK_INT, isUpdate)) {
            runCatching {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        android.util.Log.d(
            "ApkDownload",
            "PackageInstaller session=$sessionId files=${apkFiles.size} " +
                "names=${apkFiles.map { it.name }}"
        )
        try {
            val totalBytes = apkFiles.sumOf { maxOf(1L, it.length()) }
            var copied = 0L
            apkFiles.forEachIndexed { index, file ->
                val out = session.openWrite("apk_$index", 0L, file.length())
                android.util.Log.d(
                    "ApkDownload",
                    "openWrite[$index] name=${file.name} size=${file.length()}"
                )
                try {
                    FileInputStream(file).use { input ->
                        val buf = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                            copied += n.toLong()
                            onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    out.flush()
                    try {
                        session.fsync(out)
                    } catch (_: Throwable) {
                        // fsync is an optimization; commit still works without it.
                    }
                } finally {
                    try {
                        out.close()
                    } catch (_: Throwable) {
                        // Ignore close failures.
                    }
                }
            }

            val baseApkPath = apkFiles.firstOrNull { it.name.equals("base.apk", ignoreCase = true) }?.absolutePath
                ?: apkFiles.firstOrNull()?.absolutePath
            val receiverIntent = Intent(context, InstallResultReceiver::class.java).apply {
                action = InstallResultReceiver.ACTION_INSTALL_RESULT
                putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, packageName)
                putExtra(InstallResultReceiver.EXTRA_REQUEST_CODE, sessionId)
                if (!baseApkPath.isNullOrBlank()) {
                    putExtra(InstallResultReceiver.EXTRA_APK_PATH, baseApkPath)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or statusReceiverFlag()
            val pending = PendingIntent.getBroadcast(context, sessionId, receiverIntent, flags)
            if (shouldUseGentleUpdateConstraints(
                    apiLevel = Build.VERSION.SDK_INT,
                    isUpdate = isUpdate,
                    isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                )
            ) {
                val committedGently = runCatching {
                    installer.commitSessionAfterInstallConstraintsAreMet(
                        sessionId,
                        pending.intentSender,
                        PackageInstaller.InstallConstraints.GENTLE_UPDATE,
                        20_000L
                    )
                }.isSuccess
                if (!committedGently) {
                    session.commit(pending.intentSender)
                }
            } else {
                session.commit(pending.intentSender)
            }
            return InstallSubmission(true, false, "Committed install session $sessionId")
        } catch (t: Throwable) {
            try {
                session.abandon()
            } catch (_: Throwable) {
                // Nothing else to do.
            }
            throw t
        } finally {
            try {
                session.close()
            } catch (_: Throwable) {
                // Nothing else to do.
            }
        }
    }

    private fun isZip(file: File): Boolean {
        if (file.name.endsWith(".zip", true) ||
            file.name.endsWith(".apks", true) ||
            file.name.endsWith(".xapk", true)
        ) return true
        return try {
            FileInputStream(file).use { input ->
                input.read() == 'P'.code && input.read() == 'K'.code
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun sanitizeName(raw: String): String = buildString {
        for (c in raw.take(120)) {
            append(if (c.isLetterOrDigit() || c == '.' || c == '-' || c == '_') c else '_')
        }
    }

    /**
     * The status receiver must be MUTABLE: starting with target SDK 35 the
     * platform fills EXTRA_STATUS / EXTRA_STATUS_MESSAGE into the PendingIntent
     * and rejects immutable receivers with IllegalArgumentException.
     * FLAG_MUTABLE itself only exists from API 31.
     */
    private fun statusReceiverFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    private fun describe(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
}
