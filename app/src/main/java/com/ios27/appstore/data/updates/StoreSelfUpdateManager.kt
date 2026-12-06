package com.ios27.appstore.data.updates

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.ios27.appstore.BuildConfig
import com.ios27.appstore.R
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.RootPackageInstaller
import com.ios27.appstore.ui.components.LiquidGlassNotificationManager
import com.ios27.appstore.ui.components.LiquidGlassNotificationType
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

@Immutable
data class StoreReleaseInfo(
    val tagName: String,
    val normalizedVersion: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long
)

@Immutable
data class StoreSelfUpdateUiState(
    val availableRelease: StoreReleaseInfo? = null,
    val isCardVisible: Boolean = false,
    val isPillDismissedForSession: Boolean = false,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val isVerifying: Boolean = false,
    val isInstalling: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val readyApkPath: String? = null,
    val errorMessage: String? = null,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false,
    val feedbackToken: Long = 0L
) {
    val isActiveTransfer: Boolean
        get() = isDownloading || isVerifying || isInstalling
}

/**
 * Self-update checker, streaming downloader, APK verifier, and crash-safe installer
 * for Appndroid Store using GitHub Releases (`IQ200Y/Appndroid-Store/releases/latest`).
 */
object StoreSelfUpdateManager {
    private const val TAG = "StoreSelfUpdateManager"
    private const val RELEASES_LATEST_URL =
        "https://api.github.com/repos/IQ200Y/Appndroid-Store/releases/latest"
    private const val ACCEPT_HEADER = "application/vnd.github+json"
    private const val USER_AGENT_HEADER = "Appndroid-Store"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val AUTO_CHECK_THROTTLE_MS = 12L * 60L * 60L * 1000L
    private const val STORE_UPDATES_DIR = "store_updates"
    private const val LEGACY_SELF_UPDATES_DIR = "self_updates"

    private const val PREFS_NAME = "ios27_store_self_update_v1"
    private const val KEY_LAST_CHECK_MS = "last_check_timestamp_ms"
    private const val KEY_SKIPPED_VERSION_TAG = "skipped_store_version_tag"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkInFlight = AtomicBoolean(false)
    private val downloadInFlight = AtomicBoolean(false)
    @Volatile
    private var activeDownloadJob: Job? = null

    private val _state = MutableStateFlow(StoreSelfUpdateUiState())
    val state: StateFlow<StoreSelfUpdateUiState> = _state.asStateFlow()

    fun clearFeedback() {
        _state.update { it.copy(feedbackMessage = null, feedbackIsError = false) }
    }

    fun openUpdateCard() {
        if (_state.value.availableRelease == null) return
        _state.update { it.copy(isCardVisible = true, errorMessage = null) }
    }

    fun closeUpdateCard() {
        _state.update { it.copy(isCardVisible = false) }
    }

    fun dismissPillForSession() {
        val current = _state.value
        if (current.isActiveTransfer) return
        _state.update { it.copy(isPillDismissedForSession = true) }
    }

    /** Dismisses the update card while keeping the available release reachable in Settings. */
    fun dismissPrompt() {
        _state.update { it.copy(isCardVisible = false, errorMessage = null) }
    }

    /** Persists the release tag as skipped and clears the current prompt. */
    fun skipCurrentRelease(context: Context) {
        val release = _state.value.availableRelease ?: return
        if (_state.value.isActiveTransfer) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SKIPPED_VERSION_TAG, release.tagName).apply()
        _state.update {
            it.copy(
                availableRelease = null,
                isCardVisible = false,
                isPillDismissedForSession = true,
                readyApkPath = null,
                errorMessage = null
            )
        }
    }

    /** Cancels any in-flight store update download and removes partial files. */
    fun cancelDownload(context: Context) {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        downloadInFlight.set(false)
        val appContext = context.applicationContext
        scope.launch {
            val updatesDir = File(appContext.cacheDir, STORE_UPDATES_DIR)
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part", ignoreCase = true)) {
                    runCatching { file.delete() }
                }
            }
        }
        _state.update {
            it.copy(
                isDownloading = false,
                isVerifying = false,
                isInstalling = false,
                downloadProgress = 0f,
                downloadedBytes = 0L,
                totalBytes = 0L,
                errorMessage = null
            )
        }
    }

    /**
     * Automatically deletes leftover `.part` files and APKs for versions `<= BuildConfig.VERSION_NAME`
     * on startup so completed self-updates never waste cache storage.
     */
    fun cleanupObsoleteUpdateApksAsync(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val currentVersion = UpdatesRepository.normalizeVersionName(BuildConfig.VERSION_NAME)
            listOf(STORE_UPDATES_DIR, LEGACY_SELF_UPDATES_DIR).forEach { dirName ->
                val dir = File(appContext.cacheDir, dirName)
                if (!dir.exists() || !dir.isDirectory) return@forEach
                dir.listFiles()?.forEach { file ->
                    val name = file.name
                    if (name.endsWith(".part", ignoreCase = true)) {
                        runCatching { file.delete() }
                        return@forEach
                    }
                    val versionMatch = Regex("AppndroidStore-([0-9][0-9A-Za-z._-]*)\\.apk$", RegexOption.IGNORE_CASE)
                        .find(name)
                        ?.groupValues
                        ?.getOrNull(1)
                    if (versionMatch == null) {
                        runCatching { file.delete() }
                    } else {
                        val fileVer = UpdatesRepository.normalizeVersionName(versionMatch)
                        val isObsolete = fileVer.isEmpty() ||
                            UpdatesRepository.compareSemVer(fileVer, currentVersion) <= 0
                        if (isObsolete) {
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        }
    }

    private fun emitManualFeedback(message: String, isError: Boolean) {
        _state.update {
            it.copy(
                feedbackMessage = message,
                feedbackIsError = isError,
                feedbackToken = System.currentTimeMillis()
            )
        }
        LiquidGlassNotificationManager.show(
            message = message,
            type = if (isError) LiquidGlassNotificationType.Error else LiquidGlassNotificationType.Success
        )
    }

    /**
     * Triggers an asynchronous GitHub Releases check strictly on [Dispatchers.IO].
     * - When [manual] is `false`: throttled to once per 12h, respects skipped version tag,
     *   shows the persistent top notification pill without interrupting with a modal card.
     * - When [manual] is `true`: bypasses throttle and skipped version, opens the update card
     *   immediately if newer, or shows the green "You're up to date" pill if current.
     */
    fun checkForStoreUpdateAsync(context: Context, manual: Boolean) {
        val appContext = context.applicationContext
        if (!checkInFlight.compareAndSet(false, true)) return

        scope.launch {
            if (manual) {
                _state.update { it.copy(isChecking = true, errorMessage = null, feedbackMessage = null) }
            }
            try {
                checkForStoreUpdate(appContext, manual)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Store self-update check failed (manual=$manual)", t)
                if (manual) {
                    val locCtx = AppLanguageManager.createLocalizedContext(appContext)
                    emitManualFeedback(locCtx.getString(R.string.store_update_check_failed), isError = true)
                }
            } finally {
                if (manual) {
                    _state.update { it.copy(isChecking = false) }
                }
                checkInFlight.set(false)
            }
        }
    }

    private suspend fun checkForStoreUpdate(appContext: Context, manual: Boolean) =
        withContext(Dispatchers.IO) {
            val locCtx = AppLanguageManager.createLocalizedContext(appContext)
            val isOnline = if (manual) NetworkMonitor.refreshNow() else NetworkMonitor.isOnline.value
            if (!isOnline) {
                if (manual) {
                    emitManualFeedback(locCtx.getString(R.string.download_blocked_offline), isError = true)
                }
                return@withContext
            }

            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!manual) {
                val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
                if (lastCheck > 0L && (System.currentTimeMillis() - lastCheck) < AUTO_CHECK_THROTTLE_MS) {
                    return@withContext
                }
            }

            val reqBuilder = Request.Builder()
                .url(RELEASES_LATEST_URL)
                .header("Accept", ACCEPT_HEADER)
                .header("User-Agent", USER_AGENT_HEADER)
                .get()
            GitHubReleasesRepository.getPersonalAccessToken(appContext)?.let { pat ->
                reqBuilder.header("Authorization", "Bearer $pat")
            }

            val responseBody = NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    if (manual) {
                        emitManualFeedback(locCtx.getString(R.string.repos_github_err_rate_limit), isError = true)
                    }
                    return@withContext
                }
                if (!resp.isSuccessful) {
                    if (manual) {
                        emitManualFeedback(locCtx.getString(R.string.store_update_check_failed), isError = true)
                    }
                    return@withContext
                }
                resp.body.string()
            }

            prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()

            val release = parseLatestReleaseJson(responseBody)
            if (release == null) {
                if (manual) {
                    emitManualFeedback(
                        locCtx.getString(R.string.store_update_up_to_date_fmt, BuildConfig.VERSION_NAME),
                        isError = false
                    )
                }
                return@withContext
            }

            val currentVersion = UpdatesRepository.normalizeVersionName(BuildConfig.VERSION_NAME)
            val isNewer = UpdatesRepository.compareSemVer(release.normalizedVersion, currentVersion) > 0
            if (!isNewer) {
                if (manual) {
                    emitManualFeedback(
                        locCtx.getString(R.string.store_update_up_to_date_fmt, BuildConfig.VERSION_NAME),
                        isError = false
                    )
                }
                return@withContext
            }

            val skippedTag = prefs.getString(KEY_SKIPPED_VERSION_TAG, null)?.trim()
            if (!manual && skippedTag != null && skippedTag.equals(release.tagName, ignoreCase = true)) {
                return@withContext
            }

            // Check whether a validated APK for this exact release is already cached.
            val cachedApk = resolveValidatedCachedApk(appContext, release)

            _state.update { current ->
                current.copy(
                    availableRelease = release,
                    isCardVisible = if (manual) true else current.isCardVisible,
                    isPillDismissedForSession = false,
                    readyApkPath = cachedApk?.absolutePath,
                    errorMessage = null
                )
            }
        }

    internal fun parseLatestReleaseJson(
        rawJson: String,
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS ?: emptyArray()
    ): StoreReleaseInfo? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                return@runCatching null
            }
            val rawTag = root.optString("tag_name").trim()
            val normalizedVersion = UpdatesRepository.normalizeVersionName(rawTag)
            if (normalizedVersion.isEmpty()) return@runCatching null

            val assets = root.optJSONArray("assets") ?: return@runCatching null
            data class ApkCandidate(val name: String, val url: String, val size: Long, val score: Int)
            val candidates = ArrayList<ApkCandidate>()

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                val contentType = asset.optString("content_type").trim()
                val url = asset.optString("browser_download_url").trim()
                if (url.isEmpty()) continue
                val isApk = name.endsWith(".apk", ignoreCase = true) ||
                    contentType.equals(APK_MIME_TYPE, ignoreCase = true)
                if (!isApk) continue
                val size = asset.optLong("size", 0L).coerceAtLeast(0L)
                val score = scoreApkForAbis(name, supportedAbis)
                candidates += ApkCandidate(
                    name = name.ifEmpty { "AppndroidStore-$normalizedVersion.apk" },
                    url = url,
                    size = size,
                    score = score
                )
            }

            val best = candidates.maxByOrNull { it.score } ?: return@runCatching null
            val body = root.optString("body").trim()
            StoreReleaseInfo(
                tagName = if (rawTag.startsWith("v", ignoreCase = true)) rawTag else "v$normalizedVersion",
                normalizedVersion = normalizedVersion,
                releaseNotes = body,
                apkDownloadUrl = best.url,
                apkFileName = best.name,
                apkSizeBytes = best.size
            )
        }.getOrNull()
    }

    private fun scoreApkForAbis(fileName: String, supportedAbis: Array<String>): Int {
        val lower = fileName.lowercase()
        val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        val matchedSupportedIndex = supportedAbis.indexOfFirst { abi ->
            lower.contains(abi.lowercase())
        }
        if (matchedSupportedIndex >= 0) {
            return 100 - matchedSupportedIndex
        }
        if (lower.contains("universal")) {
            return 80
        }
        val mentionsOtherAbi = knownAbis.any { abi ->
            lower.contains(abi) && supportedAbis.none { it.equals(abi, ignoreCase = true) }
        }
        if (mentionsOtherAbi) {
            return 10
        }
        // Standard universal/release APK without an ABI suffix.
        return 75
    }

    private fun targetApkFile(appContext: Context, release: StoreReleaseInfo): File {
        val updatesDir = File(appContext.cacheDir, STORE_UPDATES_DIR).apply { mkdirs() }
        val safeTag = release.normalizedVersion.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(updatesDir, "AppndroidStore-$safeTag.apk")
    }

    private fun resolveValidatedCachedApk(appContext: Context, release: StoreReleaseInfo): File? {
        val candidate = targetApkFile(appContext, release)
        if (!candidate.exists() || candidate.length() <= 0L) return null
        return if (isValidSelfUpdateApk(appContext, candidate, release.apkSizeBytes)) {
            candidate
        } else {
            runCatching { candidate.delete() }
            null
        }
    }

    /**
     * Downloads the release APK into `cacheDir/store_updates/` (reusing an already-verified
     * APK for this version when available) and triggers self-installation.
     */
    fun downloadAndInstallUpdate(context: Context) {
        val release = _state.value.availableRelease ?: return
        val appContext = context.applicationContext
        if (!downloadInFlight.compareAndSet(false, true)) return

        val job = scope.launch {
            _state.update {
                it.copy(
                    isPillDismissedForSession = false,
                    errorMessage = null
                )
            }
            try {
                // Reuse already-downloaded, validated APK if present.
                val cached = resolveValidatedCachedApk(appContext, release)
                val apkFile = if (cached != null) {
                    _state.update {
                        it.copy(
                            isDownloading = false,
                            isVerifying = false,
                            downloadProgress = 1f,
                            downloadedBytes = cached.length(),
                            totalBytes = cached.length(),
                            readyApkPath = cached.absolutePath,
                            isInstalling = true
                        )
                    }
                    cached
                } else {
                    _state.update {
                        it.copy(
                            isDownloading = true,
                            isVerifying = false,
                            isInstalling = false,
                            downloadProgress = 0f,
                            downloadedBytes = 0L,
                            totalBytes = release.apkSizeBytes,
                            readyApkPath = null,
                            errorMessage = null
                        )
                    }
                    val downloaded = downloadAndVerifyReleaseApk(appContext, release)
                    _state.update {
                        it.copy(
                            isDownloading = false,
                            isVerifying = false,
                            downloadProgress = 1f,
                            downloadedBytes = downloaded.length(),
                            totalBytes = downloaded.length(),
                            readyApkPath = downloaded.absolutePath,
                            isInstalling = true
                        )
                    }
                    downloaded
                }
                installSelfUpdateApk(appContext, apkFile)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Self-update download/install failed", t)
                val locCtx = AppLanguageManager.createLocalizedContext(appContext)
                val msg = t.message?.takeIf { it.isNotBlank() }
                    ?: locCtx.getString(R.string.store_update_download_failed)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        isVerifying = false,
                        isInstalling = false,
                        errorMessage = msg
                    )
                }
            } finally {
                downloadInFlight.set(false)
                activeDownloadJob = null
            }
        }
        activeDownloadJob = job
    }

    /** Re-triggers installation directly from the already-verified local APK without re-downloading. */
    fun installReadyUpdate(context: Context) {
        val current = _state.value
        val path = current.readyApkPath
        val release = current.availableRelease ?: return
        if (path.isNullOrBlank()) {
            downloadAndInstallUpdate(context)
            return
        }
        val appContext = context.applicationContext
        val apkFile = File(path)
        if (!apkFile.exists() || !isValidSelfUpdateApk(appContext, apkFile, release.apkSizeBytes)) {
            _state.update { it.copy(readyApkPath = null) }
            downloadAndInstallUpdate(context)
            return
        }
        if (!downloadInFlight.compareAndSet(false, true)) return
        val job = scope.launch {
            _state.update { it.copy(isInstalling = true, errorMessage = null) }
            try {
                installSelfUpdateApk(appContext, apkFile)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(TAG, "Self-update install retry failed", t)
                val locCtx = AppLanguageManager.createLocalizedContext(appContext)
                _state.update {
                    it.copy(
                        isInstalling = false,
                        errorMessage = t.message?.takeIf { it.isNotBlank() }
                            ?: locCtx.getString(R.string.store_update_download_failed)
                    )
                }
            } finally {
                downloadInFlight.set(false)
                activeDownloadJob = null
            }
        }
        activeDownloadJob = job
    }

    private suspend fun downloadAndVerifyReleaseApk(
        appContext: Context,
        release: StoreReleaseInfo
    ): File = withContext(Dispatchers.IO) {
        val locCtx = AppLanguageManager.createLocalizedContext(appContext)
        val updatesDir = File(appContext.cacheDir, STORE_UPDATES_DIR).apply { mkdirs() }
        // Clean older self-update files before downloading the new release.
        updatesDir.listFiles()?.forEach { existing -> runCatching { existing.delete() } }

        val destFile = targetApkFile(appContext, release)
        val tmpFile = File(updatesDir, "${destFile.name}.part")

        val reqBuilder = Request.Builder()
            .url(release.apkDownloadUrl)
            .header("User-Agent", USER_AGENT_HEADER)
            .get()
        GitHubReleasesRepository.getPersonalAccessToken(appContext)?.let { pat ->
            reqBuilder.header("Authorization", "Bearer $pat")
        }

        var expectedTotal = release.apkSizeBytes
        try {
            NetworkModule.baseOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    throw IOException(locCtx.getString(R.string.repos_github_err_rate_limit))
                }
                if (!resp.isSuccessful) {
                    throw IOException(locCtx.getString(R.string.store_update_download_failed) + " (HTTP ${resp.code})")
                }
                val body = resp.body
                val contentLength = body.contentLength()
                if (contentLength > 0L) {
                    expectedTotal = contentLength
                }
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var downloaded = 0L
                        var lastEmitMs = 0L
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 60L || (expectedTotal > 0L && downloaded >= expectedTotal)) {
                                lastEmitMs = now
                                val frac = if (expectedTotal > 0L) {
                                    (downloaded.toFloat() / expectedTotal.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                _state.update {
                                    it.copy(
                                        downloadProgress = frac,
                                        downloadedBytes = downloaded,
                                        totalBytes = expectedTotal
                                    )
                                }
                            }
                        }
                        if (!isActive) {
                            throw CancellationException("Download cancelled")
                        }
                        output.flush()
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }

        _state.update { it.copy(isDownloading = false, isVerifying = true, downloadProgress = 1f) }

        if (!isValidSelfUpdateApk(appContext, tmpFile, expectedTotal)) {
            runCatching { tmpFile.delete() }
            throw IOException(locCtx.getString(R.string.store_update_verify_failed))
        }

        if (destFile.exists()) runCatching { destFile.delete() }
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            runCatching { tmpFile.delete() }
        }
        destFile
    }

    private fun isValidSelfUpdateApk(
        appContext: Context,
        file: File,
        expectedSizeBytes: Long
    ): Boolean {
        if (!file.exists() || !file.isFile) return false
        val len = file.length()
        if (len < 1024L) return false
        if (expectedSizeBytes > 0L && len != expectedSizeBytes) {
            // Allow minor CDN header variance only if within 0.5%; reject truncated files.
            val diff = kotlin.math.abs(len - expectedSizeBytes)
            if (diff > (expectedSizeBytes / 200L).coerceAtLeast(4096L)) {
                return false
            }
        }
        // Verify ZIP/APK local file header magic bytes: PK\x03\x04
        val headerOk = runCatching {
            FileInputStream(file).use { fis ->
                val magic = ByteArray(4)
                fis.read(magic) == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
        if (!headerOk) return false

        // Verify parseable PackageInfo matching this app's packageName.
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            }
        }.getOrNull() ?: return false

        return pkgInfo.packageName == appContext.packageName
    }

    private suspend fun installSelfUpdateApk(
        appContext: Context,
        apkFile: File
    ) = withContext(Dispatchers.IO) {
        InstallerEngine.init(appContext)
        val status = InstallerEngine.status.value
        if (status.isSilentReady) {
            // Streams via PackageInstaller session (Shizuku) or root pm install;
            // fall back cleanly to Standard FileProvider installer on any error.
            val silentOutcome = runCatching {
                InstallerEngine.install(
                    context = appContext,
                    packageName = appContext.packageName,
                    apkFiles = listOf(apkFile)
                )
            }.getOrNull()
            if (silentOutcome != null && silentOutcome.accepted) {
                _state.update { it.copy(isInstalling = false, errorMessage = null) }
                return@withContext
            }
            Log.w(TAG, "Silent self-update failed (${silentOutcome?.message}), falling back to standard installer")
        }

        // Standard mode (and safe fallback): check Unknown Sources permission on Android 8.0+.
        if (!RootPackageInstaller.canRequestUnknownSources(appContext)) {
            val locCtx = AppLanguageManager.createLocalizedContext(appContext)
            LiquidGlassNotificationManager.show(
                message = locCtx.getString(R.string.store_update_allow_unknown_sources),
                type = LiquidGlassNotificationType.Warning,
                durationMs = 4000L
            )
            RootPackageInstaller.openUnknownSourcesSettings(appContext)
            _state.update { it.copy(isInstalling = false) }
            return@withContext
        }

        val launched = runCatching {
            val contentUri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            RootPackageInstaller.installWithPackageInstaller(
                context = appContext,
                packageName = appContext.packageName,
                apkFiles = listOf(apkFile),
                onProgress = {}
            )
        }
        // Keep readyApkPath & availableRelease available so the user can tap
        // "Install Now" again if they dismissed the Android installer prompt.
        _state.update { it.copy(isInstalling = false, errorMessage = null) }
    }
}
