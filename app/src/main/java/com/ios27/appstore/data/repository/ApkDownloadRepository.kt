@file:Suppress("DEPRECATION")

package com.ios27.appstore.data.repository

import android.content.Context
import android.os.Build
import android.util.Log
import com.aurora.gplayapi.PlayException
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.FileData
import com.ios27.appstore.data.remote.play.PaidAppNotOwnedException
import com.ios27.appstore.data.remote.play.PlayDownloader
import com.ios27.appstore.data.repos.DeepArchiveWebEngine
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.integrity.ThreatSignatures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "ApkDownload"

private fun logD(tag: String, message: String) {
    runCatching { Log.d(tag, message) }
}

private fun logI(tag: String, message: String) {
    runCatching { Log.i(tag, message) }
}

private fun logE(tag: String, message: String, throwable: Throwable? = null) {
    runCatching {
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
    }
}

/** Compact, human-readable description of one resolver tier's failure. */
private data class TierFailure(val tier: String, val detail: String) {
    fun label(): String = "$tier $detail"
}

/**
 * A resolved, actually downloadable source for an app.
 *
 * [PlayFiles] is the anonymous Play F-DFE delivery (base.apk + device-matched
 * split_config APKs + auth cookies). [DirectApk] is a public repo APK.
 * [Unavailable] carries the *real* reasons from every tier that failed.
 */
sealed class ResolvedDownload {
    data class PlayFiles(
        val files: List<FileData>,
        val sourcePlatform: String = "Google Play"
    ) : ResolvedDownload()
    data class PaidOnPlay(val packageName: String, val price: String) : ResolvedDownload()
    data class DirectApk(
        val url: String,
        val fileName: String,
        val sizeBytes: Long = 0L,
        /** Additional split APK URLs (base first) installed in one session. */
        val extraUrls: List<String> = emptyList(),
        /** Adapter that produced this URL, used by the integrity gate for provenance. */
        val sourcePlatform: String = "Mirror",
        /** Listing title used by the anti-cheat / variant policy. */
        val displayName: String = ""
    ) : ResolvedDownload()
    data class Unavailable(val reason: String) : ResolvedDownload()
}

/**
 * Multi-tier APK delivery resolver. Every tier logs its exact URL, HTTP status
 * and exception message with [Log.e]; if all tiers fail, the returned reason is
 * built from those real failures (e.g. "Download failed: Play 403 | Aptoide HTTP 404")
 * and is shown verbatim in the Snackbar — nothing is masked behind a generic
 * "not available for your device" message.
 */
class ApkDownloadRepository private constructor() {
    private var appContext: Context? = null

    constructor(context: Context) : this() {
        appContext = context.applicationContext
    }

    // Share the process-wide connection pool/dispatcher instead of allocating a
    // brand-new OkHttpClient per install attempt, bounded per-mirror for fast failover.
    private val http: OkHttpClient by lazy {
        NetworkModule.fastOkHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    internal data class ResolverConfig(
        val httpClient: OkHttpClient,
        val playResolver: suspend (String) -> List<FileData>,
        val apkPureBaseUrl: String = "https://d.apkpure.net",
        val uptodownSearchBaseUrl: String = UPTODOWN_SEARCH_BASE,
        val apkComboBaseUrl: String = APKCOMBO_DOWNLOADER_BASE,
        val apkMirrorSearchBaseUrl: String = APKMIRROR_SEARCH_BASE,
        val aptoideMirrors: List<String> = APTOIDE_MIRRORS,
        val aptoideSearchBase: String = APTOIDE_SEARCH,
        val repositories: List<Pair<String, String>> = REPOSITORIES,
        val izzyOnDroidRepo: Pair<String, String> = IZZYONDROID_REPO,
        val verifyArchiveBytes: Boolean = false,
        val isSourceEnabled: (DownloadSourceId) -> Boolean = { SettingsRepository.isSourceEnabled(it) },
        val debugForceTierProvider: () -> String? = { debugForceTier }
    )

    private fun defaultConfig(): ResolverConfig {
        val ctx = requireNotNull(appContext) { "ApkDownloadRepository requires Context" }
        return ResolverConfig(
            httpClient = http,
            playResolver = { pkg -> PlayDownloader.resolveWithDetails(context = ctx, packageName = pkg) },
            verifyArchiveBytes = true
        )
    }

    suspend fun resolve(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null
    ): ResolvedDownload = resolveWithConfig(app, forcedSource, defaultConfig())

    internal suspend fun resolveWithConfig(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        config: ResolverConfig
    ): ResolvedDownload = withContext(Dispatchers.IO) {
        val failures = ArrayList<TierFailure>()
        val pkg = app.packageName

        // Source-locked F-Droid repository or GitHub Releases direct APK assets must
        // never fall back to Play/mirror sources to avoid signature cross-contamination.
        val isSourceLockedFdroid = app.source.startsWith(
            com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX,
            ignoreCase = true
        )
        val isSourceLockedGitHub = app.source.startsWith(
            com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX,
            ignoreCase = true
        )
        if ((isSourceLockedFdroid || isSourceLockedGitHub) && !app.apkUrl.isNullOrBlank()) {
            val directUrl = normalizeUrl(app.apkUrl)
            val label = if (isSourceLockedGitHub) "GitHub Releases" else "F-Droid"
            return@withContext ResolvedDownload.DirectApk(
                url = directUrl,
                fileName = app.apkName.ifBlank { "$pkg.apk" },
                extraUrls = emptyList(),
                sourcePlatform = app.source,
                displayName = app.name.ifBlank { label }
            )
        }

        if (forcedSource != null) {
            logD(TAG, "resolve() strict forcedSource=$forcedSource pkg=$pkg")
            return@withContext resolveStrictMirror(app, forcedSource, failures, config)
        }

        // Archived / Delisted Apps direct mirror resolution (Auto mode: Aptoide / APKPure / Uptodown).
        if (com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(app.source)) {
            val cachedMeta = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(pkg)
            val isValidCandidate: (String?) -> Boolean = { raw ->
                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isValidArchiveDownloadUrl(raw)
            }
            val enrichedApp = if (!isValidCandidate(app.apkUrl)) {
                runCatching {
                    com.ios27.appstore.data.remote.archive.ArchiveAppsClient.fetchFullArchiveDetails(app)
                }.getOrNull()
            } else {
                null
            }
            val candidateUrl = app.apkUrl?.takeIf(isValidCandidate)
                ?: enrichedApp?.apkUrl?.takeIf(isValidCandidate)
                ?: cachedMeta?.fallbackApkUrl?.takeIf(isValidCandidate)
            if (!candidateUrl.isNullOrBlank()) {
                val directUrl = normalizeUrl(candidateUrl)
                return@withContext ResolvedDownload.DirectApk(
                    url = directUrl,
                    fileName = app.apkName.ifBlank { "$pkg.apk" },
                    extraUrls = emptyList(),
                    sourcePlatform = app.source,
                    displayName = app.name.ifBlank { cachedMeta?.mirrorName ?: "Archive" }
                )
            }
            // Prefer fast direct-API mirrors (Aptoide, APKPure) before Uptodown Turnstile fallback.
            resolveAptoide(pkg, failures, config)?.let { return@withContext it }
            resolveApkPure(pkg, failures, config)?.let { return@withContext it }
            resolveUptodown(app, failures, config)?.let { return@withContext it }
            return@withContext ResolvedDownload.Unavailable(
                "Download failed: archive mirror returned no APK"
            )
        }

        val activeDebugTier = config.debugForceTierProvider()
        val forceMirror = activeDebugTier == "mirror"
        val skipPlay = forceMirror || activeDebugTier == "apkpure" || activeDebugTier == "apkpure_xapk"
        logD(TAG, "resolve() pkg=$pkg forceTier=$activeDebugTier skipPlay=$skipPlay")

        val playEnabled = config.isSourceEnabled(DownloadSourceId.GOOGLE_PLAY)
        val apkPureEnabled = config.isSourceEnabled(DownloadSourceId.APKPURE)
        val uptodownEnabled = config.isSourceEnabled(DownloadSourceId.UPTODOWN)
        val apkComboEnabled = config.isSourceEnabled(DownloadSourceId.APKCOMBO)
        val aptoideEnabled = config.isSourceEnabled(DownloadSourceId.APTOIDE)
        val fdroidEnabled = config.isSourceEnabled(DownloadSourceId.FDROID)
        val izzyEnabled = config.isSourceEnabled(DownloadSourceId.IZZYONDROID)
        val apkMirrorEnabled = config.isSourceEnabled(DownloadSourceId.APKMIRROR)

        // ---- Tier 1: gplayapi signed anonymous details -> delivery ----------
        if (!skipPlay && playEnabled) {
            val playResult = resolvePlayTier(pkg, failures, config)
            if (playResult != null) return@withContext playResult
        }

        // ---- Tier 2: APKPure direct .net CDN (APK then XAPK) ---------------
        if (!forceMirror && apkPureEnabled) {
            val apkPure = resolveApkPure(pkg, failures, config)
            if (apkPure != null) return@withContext apkPure
        }

        // ---- Tier 3: Aptoide meta API (mirrors + search fallback) ----------
        if (aptoideEnabled) {
            val aptoide = resolveAptoide(pkg, failures, config)
            if (aptoide != null) return@withContext aptoide
        }

        // ---- Tier 4: direct public URL cached from F-Droid/Izzy index ------
        if (!forceMirror && !app.apkUrl.isNullOrBlank() && isApkUrlAllowed(app.apkUrl, app.source, config)) {
            val url = normalizeUrl(app.apkUrl)
            if (!config.verifyArchiveBytes || verifyArchiveMagicBytes(url, config.httpClient)) {
                logD(TAG, "Repo-index OK pkg=$pkg url=$url")
                return@withContext ResolvedDownload.DirectApk(
                    url = url,
                    fileName = app.apkName.ifBlank { "$pkg.apk" },
                    extraUrls = emptyList(),
                    sourcePlatform = inferSourcePlatform(url, app.source),
                    displayName = app.name
                )
            }
        }

        // ---- Tier 5: F-Droid public API ------------------------------------
        if (!forceMirror && fdroidEnabled) {
            for ((api, repo) in config.repositories) {
                val direct = resolvePublicApi(pkg, api, repo, failures, config, platformLabel = "F-Droid")
                if (direct != null) return@withContext direct
            }
        }

        // ---- Tier 6: IzzyOnDroid public F-Droid repository -----------------
        if (!forceMirror && izzyEnabled) {
            val (izzyApi, izzyRepo) = config.izzyOnDroidRepo
            val izzyDirect = resolvePublicApi(
                pkg,
                izzyApi,
                izzyRepo,
                failures,
                config,
                platformLabel = "IzzyOnDroid"
            )
            if (izzyDirect != null) return@withContext izzyDirect
        }

        // ---- Tier 7: Uptodown official Android direct CDN ------------------
        if (!forceMirror && uptodownEnabled) {
            val uptodown = resolveUptodown(app, failures, config)
            if (uptodown != null) return@withContext uptodown
        }

        // ---- Tier 8: APKCombo clean direct CDN -----------------------------
        if (!forceMirror && apkComboEnabled) {
            val apkCombo = resolveApkCombo(app, failures, config)
            if (apkCombo != null) return@withContext apkCombo
        }

        // ---- Tier 9: APKMirror signed official releases --------------------
        if (!forceMirror && apkMirrorEnabled) {
            val apkMirror = resolveApkMirror(app, failures, config)
            if (apkMirror != null) return@withContext apkMirror
        }

        val reason = if (failures.isEmpty()) {
            "Download failed: all enabled download sources returned no candidate"
        } else {
            "Download failed: " + failures.joinToString(" | ") { it.label() }
        }
        logE(TAG, "ALL TIERS FAILED pkg=$pkg :: $reason")
        ResolvedDownload.Unavailable(reason)
    }

    private suspend fun resolveStrictMirror(
        app: AppInfo,
        forcedSource: DownloadSourceId,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload {
        val pkg = app.packageName
        when (forcedSource) {
            DownloadSourceId.GOOGLE_PLAY -> {
                resolvePlayTier(pkg, failures, config)?.let { return it }
            }
            DownloadSourceId.APKPURE -> {
                resolveApkPure(pkg, failures, config)?.let { return it }
            }
            DownloadSourceId.UPTODOWN -> {
                resolveUptodown(app, failures, config)?.let { return it }
            }
            DownloadSourceId.APKCOMBO -> {
                resolveApkCombo(app, failures, config)?.let { return it }
            }
            DownloadSourceId.APTOIDE -> {
                resolveAptoide(pkg, failures, config)?.let { return it }
            }
            DownloadSourceId.FDROID -> {
                if (!app.apkUrl.isNullOrBlank() && isFdroidUrl(app.apkUrl)) {
                    val url = normalizeUrl(app.apkUrl)
                    if (!config.verifyArchiveBytes || verifyArchiveMagicBytes(url, config.httpClient)) {
                        logD(TAG, "Strict F-Droid Repo-index OK pkg=$pkg url=$url")
                        return ResolvedDownload.DirectApk(
                            url = url,
                            fileName = app.apkName.ifBlank { "$pkg.apk" },
                            extraUrls = emptyList(),
                            sourcePlatform = "F-Droid",
                            displayName = app.name
                        )
                    }
                }
                for ((api, repo) in config.repositories) {
                    val direct = resolvePublicApi(pkg, api, repo, failures, config, platformLabel = "F-Droid")
                    if (direct != null) return direct
                }
            }
            DownloadSourceId.IZZYONDROID -> {
                if (!app.apkUrl.isNullOrBlank() && isIzzyUrl(app.apkUrl)) {
                    val url = normalizeUrl(app.apkUrl)
                    if (!config.verifyArchiveBytes || verifyArchiveMagicBytes(url, config.httpClient)) {
                        logD(TAG, "Strict IzzyOnDroid Repo-index OK pkg=$pkg url=$url")
                        return ResolvedDownload.DirectApk(
                            url = url,
                            fileName = app.apkName.ifBlank { "$pkg.apk" },
                            extraUrls = emptyList(),
                            sourcePlatform = "IzzyOnDroid",
                            displayName = app.name
                        )
                    }
                }
                val (izzyApi, izzyRepo) = config.izzyOnDroidRepo
                val direct = resolvePublicApi(
                    pkg,
                    izzyApi,
                    izzyRepo,
                    failures,
                    config,
                    platformLabel = "IzzyOnDroid"
                )
                if (direct != null) return direct
            }
            DownloadSourceId.APKMIRROR -> {
                resolveApkMirror(app, failures, config)?.let { return it }
            }
        }
        val reason = formatStrictMirrorError(forcedSource, failures)
        logE(TAG, "STRICT MIRROR FAILED source=$forcedSource pkg=$pkg :: $reason")
        return ResolvedDownload.Unavailable(reason)
    }

    private fun formatStrictMirrorError(
        forcedSource: DownloadSourceId,
        failures: List<TierFailure>
    ): String {
        if (failures.isEmpty()) {
            return "Not available on ${forcedSource.displayName}"
        }
        val details = failures.map { it.detail.trim() }.filter { it.isNotEmpty() }.distinct()
        if (details.isEmpty() || details.all(::isNotFoundDetail)) {
            return "Not available on ${forcedSource.displayName}"
        }
        return "Not available on ${forcedSource.displayName} (${details.joinToString("; ")})"
    }

    private fun isNotFoundDetail(detail: String): Boolean {
        val lower = detail.lowercase(Locale.ROOT)
        return lower == "http 404" ||
            lower.startsWith("http 404 ") ||
            lower == "404 not found" ||
            lower.contains("not found") ||
            lower.contains("no match") ||
            lower.contains("no file") ||
            lower.contains("no path") ||
            lower.contains("empty body") ||
            lower.contains("returned 0 files")
    }

    private suspend fun resolvePlayTier(
        pkg: String,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload? {
        try {
            val files = config.playResolver(pkg)
            if (files.isNotEmpty()) {
                logD(TAG, "Play OK pkg=$pkg files=${files.size}")
                return ResolvedDownload.PlayFiles(files)
            }
            val detail = "returned 0 files"
            logE(TAG, "Play FAIL pkg=$pkg $detail")
            failures += TierFailure("Play", detail)
        } catch (ce: CancellationException) {
            throw ce
        } catch (paid: PaidAppNotOwnedException) {
            logI("PlayDelivery", "Paid unowned app pkg=$pkg price=${paid.price}; redirecting to Play Store")
            return ResolvedDownload.PaidOnPlay(pkg, paid.price)
        } catch (t: Throwable) {
            val detail = playDetail(t)
            logE(TAG, "Play FAIL pkg=$pkg $detail", t)
            failures += TierFailure("Play", detail)
        }
        return null
    }

    /**
     * APKPure's working direct CDN is d.apkpure.net (d.apkpure.com returns 403).
     * Tries /APK/ (universal) then /XAPK/ (split bundle); both follow the
     * 302 to the signed winudf.com object. A returned XAPK is unpacked by
     * [com.ios27.appstore.installer.root.RootPackageInstaller.collectApkFiles].
     */
    private suspend fun resolveApkPure(
        packageName: String,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload.DirectApk? {
        if (packageName.isBlank()) return null
        val activeDebugTier = config.debugForceTierProvider()
        val is64BitOnly = Build.SUPPORTED_32_BIT_ABIS?.isEmpty() == true
        val kinds = when {
            activeDebugTier == "apkpure_xapk" -> listOf("XAPK")
            is64BitOnly -> listOf("XAPK", "APK")
            else -> listOf("APK", "XAPK")
        }
        val baseUrl = config.apkPureBaseUrl.trimEnd('/')
        for (kind in kinds) {
            val url = "$baseUrl/b/$kind/$packageName?version=latest"
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", CHROME_UA)
                    .header("Referer", "https://apkpure.com/")
                    .build()
                config.httpClient.newCall(request).execute().use { response ->
                    val status = response.code
                    val type = response.header("Content-Type").orEmpty()
                    if (!response.isSuccessful) {
                        logE(TAG, "APKPure FAIL $kind url=$url HTTP $status")
                        failures += TierFailure("APKPure", "HTTP $status")
                        return@use null
                    }
                    // Guard against an HTML interstitial with a 200 status.
                    if (!type.contains("package-archive", true) &&
                        !type.contains("application/octet-stream", true) &&
                        !type.contains("zip", true)
                    ) {
                        logE(TAG, "APKPure FAIL $kind url=$url unexpected type=$type")
                        failures += TierFailure("APKPure", "HTTP $status wrong type")
                        return@use null
                    }
                    // APKPure's /APK/ endpoint often 302s to an XAPK bundle
                    // (final URL contains /XAPK/ or filename=*.xapk). Name the
                    // file .xapk in that case so collectApkFiles() expands its
                    // .apk entries instead of handing a bundle to a flat session.
                    val finalUrl = response.request.url.toString()
                    val decoded = runCatching {
                        java.net.URLDecoder.decode(finalUrl, Charsets.UTF_8.name())
                    }.getOrDefault(finalUrl)
                    val disposition = response.header("Content-Disposition").orEmpty()
                    val isBundle = kind == "XAPK" ||
                        decoded.contains("/XAPK/", true) ||
                        decoded.contains(".xapk", true) ||
                        decoded.contains(".apks", true) ||
                        disposition.contains(".xapk", true) ||
                        disposition.contains(".apks", true)
                    val suffix = if (isBundle) ".xapk" else ".apk"
                    logD(
                        TAG,
                        "APKPure OK $kind url=$url HTTP $status type=$type " +
                            "bundle=$isBundle final=${finalUrl.take(90)}"
                    )
                    return ResolvedDownload.DirectApk(
                        url = url,
                        fileName = "$packageName$suffix",
                        sourcePlatform = "APKPure",
                        displayName = packageName
                    )
                }
            } catch (t: Throwable) {
                logE(TAG, "APKPure FAIL $kind url=$url ${t.message}", t)
                failures += TierFailure("APKPure", t.message ?: t::class.java.simpleName)
            }
        }

        // Fallback: reuse AppVersionHistoryRepository's APKPure API resolution when the
        // d.apkpure.net/b/{APK|XAPK}/<pkg>?version=latest shortcut fails (e.g. Canva).
        val ctx = appContext
        if (ctx != null && baseUrl == "https://d.apkpure.net") {
            val fallback = try {
                com.ios27.appstore.data.repos.AppVersionHistoryRepository
                    .resolveLatestApkPureMirrorFallback(ctx, packageName)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                logE(TAG, "APKPure fallback FAIL pkg=$packageName ${t.message}", t)
                failures += TierFailure("APKPure", t.message ?: t::class.java.simpleName)
                null
            }
            if (fallback != null) {
                val (rawUrl, fallbackBundle) = fallback
                val normalized = normalizeUrl(rawUrl)
                if (ThreatSignatures.cheatTagMatch(normalized) == null) {
                    val probe = if (config.verifyArchiveBytes) {
                        probeArchiveDownload(normalized, config.httpClient, referer = "https://apkpure.com/")
                    } else {
                        null
                    }
                    if (probe == null || probe.valid) {
                        val isBundle = fallbackBundle || probe?.isBundle == true
                        val suffix = if (isBundle) ".xapk" else ".apk"
                        logD(TAG, "APKPure fallback OK pkg=$packageName bundle=$isBundle url=${normalized.take(90)}")
                        return ResolvedDownload.DirectApk(
                            url = normalized,
                            fileName = "$packageName$suffix",
                            sourcePlatform = "APKPure",
                            displayName = packageName
                        )
                    } else {
                        failures += TierFailure("APKPure", "fallback archive probe failed")
                    }
                }
            }
        }
        return null
    }

    /**
     * Aptoide getMeta across both mirrors. Prioritises the documented
     * `nodes.meta.data.file.path` then `path_alt`, then the live `data.file`.
     * If all mirrors 404, searches the catalogue and matches `package`.
     */
    private fun resolveAptoide(
        packageName: String,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload.DirectApk? {
        if (packageName.isBlank()) return null
        for (mirror in config.aptoideMirrors) {
            val url = mirror + packageName
            val status: Int
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", APTOIDE_UA)
                    .build()
                config.httpClient.newCall(request).execute().use { response ->
                    status = response.code
                    if (!response.isSuccessful) {
                        logE(TAG, "Aptoide FAIL url=$url HTTP $status")
                        failures += TierFailure("Aptoide", "HTTP $status")
                        return@use null
                    }
                    val bodyText = response.body.string()
                    if (bodyText.isBlank()) {
                        failures += TierFailure("Aptoide", "HTTP $status empty body")
                        return@use null
                    }
                    val root = JsonParser.parseString(bodyText).asJsonObject
                    val file = root.getAsJsonObject("nodes")
                        ?.getAsJsonObject("meta")?.getAsJsonObject("data")?.getAsJsonObject("file")
                        ?: root.getAsJsonObject("data")?.getAsJsonObject("file")
                    if (file == null) {
                        logE(TAG, "Aptoide FAIL url=$url HTTP $status (no file object)")
                        failures += TierFailure("Aptoide", "HTTP $status no file")
                        return@use null
                    }
                    val path = file.optStringOrNull("path")
                        ?: file.optStringOrNull("path_alt")
                    if (path.isNullOrBlank()) {
                        logE(TAG, "Aptoide FAIL url=$url HTTP $status (no apk path)")
                        failures += TierFailure("Aptoide", "HTTP $status no path")
                        return@use null
                    }
                    val extra = extractAptoideSplits(file)
                    val size = file.optStringOrNull("filesize")?.toLongOrNull() ?: 0L
                    logD(TAG, "Aptoide OK url=$url HTTP $status apk=$path splits=${extra.size}")
                    return ResolvedDownload.DirectApk(
                        url = normalizeUrl(path),
                        fileName = "$packageName.apk",
                        sizeBytes = size,
                        extraUrls = extra,
                        sourcePlatform = "Aptoide",
                        displayName = packageName
                    )
                }
            } catch (t: Throwable) {
                logE(TAG, "Aptoide FAIL url=$url ${t.message}", t)
                failures += TierFailure("Aptoide", t.message ?: t::class.java.simpleName)
            }
        }
        // Search fallback when getMeta doesn't know the exact package.
        val searchUrl = config.aptoideSearchBase + packageName + "&limit=3"
        try {
            val request = Request.Builder().url(searchUrl).header("User-Agent", APTOIDE_UA).build()
            config.httpClient.newCall(request).execute().use { response ->
                val status = response.code
                if (!response.isSuccessful) {
                    logE(TAG, "Aptoide search FAIL url=$searchUrl HTTP $status")
                    failures += TierFailure("Aptoide", "search HTTP $status")
                    return@use null
                }
                val bodyText = response.body.string()
                val list = JsonParser.parseString(bodyText).asJsonObject
                    .getAsJsonObject("datalist")?.getAsJsonArray("list") ?: return@use null
                for (i in 0 until list.size()) {
                    val item = list[i].asJsonObjectOrNull() ?: continue
                    if (!packageName.equals(item.optStringOrNull("package"), ignoreCase = true)) continue
                    val file = item.getAsJsonObject("file") ?: continue
                    val path = file.optStringOrNull("path")
                        ?: file.optStringOrNull("path_alt")
                        ?: continue
                    val extra = extractAptoideSplits(file)
                    val size = file.optStringOrNull("filesize")?.toLongOrNull() ?: 0L
                    logD(TAG, "Aptoide search OK url=$searchUrl HTTP $status apk=$path splits=${extra.size}")
                    return ResolvedDownload.DirectApk(
                        url = normalizeUrl(path),
                        fileName = "$packageName.apk",
                        sizeBytes = size,
                        extraUrls = extra,
                        sourcePlatform = "Aptoide",
                        displayName = packageName
                    )
                }
                logE(TAG, "Aptoide search FAIL url=$searchUrl no exact package match")
                failures += TierFailure("Aptoide", "search no match")
            }
        } catch (t: Throwable) {
            logE(TAG, "Aptoide search FAIL url=$searchUrl ${t.message}", t)
            failures += TierFailure("Aptoide", "search ${t.message ?: t::class.java.simpleName}")
        }
        return null
    }

    private fun extractAptoideSplits(file: JsonObject): List<String> {
        val extra = mutableListOf<String>()
        val splits: JsonArray = file.getAsJsonArray("splits") ?: return extra
        for (i in 0 until splits.size()) {
            val entry = splits[i]
            val splitUrl = when {
                entry.isJsonPrimitive -> entry.asString
                entry.isJsonObject -> {
                    val obj = entry.asJsonObject
                    obj.optStringOrNull("path") ?: obj.optStringOrNull("url") ?: ""
                }
                else -> ""
            }
            if (splitUrl.isNotBlank()) extra += normalizeUrl(splitUrl)
        }
        return extra
    }

    /** Queries F-Droid / IzzyOnDroid public APIs; records exact status for each failure. */
    private fun resolvePublicApi(
        packageName: String,
        apiBase: String,
        repoBase: String,
        failures: MutableList<TierFailure>,
        config: ResolverConfig,
        platformLabel: String = "F-Droid"
    ): ResolvedDownload.DirectApk? {
        if (packageName.isBlank()) return null
        val url = apiBase.trimEnd('/') + "/" + packageName
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", APTOIDE_UA)
                .build()
            config.httpClient.newCall(request).execute().use { response ->
                val status = response.code
                if (!response.isSuccessful) {
                    logE(TAG, "$platformLabel FAIL url=$url HTTP $status")
                    failures += TierFailure(platformLabel, "HTTP $status")
                    return null
                }
                val bodyText = response.body.string()
                val root = JsonParser.parseString(bodyText).asJsonObject
                val suggested = root.optStringOrNull("suggestedVersionCode").orEmpty()
                // Schema A: `versions: [{ versionCode, apkName, size }]`.
                val versions = root.getAsJsonArray("versions")
                if (versions != null) {
                    var chosen: JsonObject? = null
                    for (i in 0 until versions.size()) {
                        val version = versions[i].asJsonObjectOrNull() ?: continue
                        if (version.optStringOrNull("versionCode") == suggested) {
                            chosen = version; break
                        }
                        if (chosen == null) chosen = version
                    }
                    val apkName = chosen?.optStringOrNull("apkName")
                        ?: return null
                    val downloadUrl = repoBase + apkName
                    if (config.verifyArchiveBytes && !verifyArchiveMagicBytes(downloadUrl, config.httpClient)) {
                        failures += TierFailure(platformLabel, "invalid archive")
                        return null
                    }
                    val size = chosen.optStringOrNull("size")?.toLongOrNull() ?: 0L
                    logD(TAG, "$platformLabel OK url=$url HTTP $status apk=$apkName")
                    return ResolvedDownload.DirectApk(
                        url = downloadUrl,
                        fileName = apkName,
                        sizeBytes = size,
                        sourcePlatform = platformLabel,
                        displayName = packageName
                    )
                }
                // Schema B: `packages: [{ versionCode }]` -> {pkg}_{code}.apk
                val packages = root.getAsJsonArray("packages") ?: return null
                val code = suggested.takeIf { it.isNotBlank() }
                    ?: (0 until packages.size()).firstNotNullOfOrNull { i ->
                        packages[i].asJsonObjectOrNull()?.optStringOrNull("versionCode")
                    } ?: return null
                val apkName = "${packageName}_$code.apk"
                val downloadUrl = repoBase + apkName
                if (config.verifyArchiveBytes && !verifyArchiveMagicBytes(downloadUrl, config.httpClient)) {
                    failures += TierFailure(platformLabel, "invalid archive")
                    return null
                }
                logD(TAG, "$platformLabel OK url=$url HTTP $status apk=$apkName")
                return ResolvedDownload.DirectApk(
                    url = downloadUrl,
                    fileName = apkName,
                    sourcePlatform = platformLabel,
                    displayName = packageName
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            logE(TAG, "$platformLabel FAIL url=$url ${t.message}", t)
            failures += TierFailure(platformLabel, t.message ?: t::class.java.simpleName)
        }
        return null
    }

    /**
     * Resolves clean official APK/XAPK releases from Uptodown without accepting modified builds.
     */
    private suspend fun resolveUptodown(
        app: AppInfo,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload.DirectApk? {
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return null
        val cachedDetailUrl = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.get(pkg)
            ?.detailPageUrl
            ?.takeIf { it.contains("uptodown.com/android", ignoreCase = true) }
            ?.trimEnd('/')
        try {
            val verifiedSlug = if (cachedDetailUrl == null) {
                DeepArchiveWebEngine.resolveVerifiedUptodownSlug(config.httpClient, pkg, app.name)
            } else {
                null
            }
            val verifiedPageUrl = cachedDetailUrl ?: verifiedSlug?.let { "https://$it.en.uptodown.com/android" }
            val appPageUrl = verifiedPageUrl ?: run {
                val encoded = URLEncoder.encode(pkg, "UTF-8")
                val searchUrl = if (config.uptodownSearchBaseUrl.contains("?")) {
                    "${config.uptodownSearchBaseUrl}$encoded"
                } else {
                    "${config.uptodownSearchBaseUrl.trimEnd('/')}/$encoded"
                }
                val searchHtml = fetchHtmlPage(searchUrl, config.httpClient, referer = "https://en.uptodown.com/")
                    ?: run {
                        failures += TierFailure("Uptodown", "search unavailable")
                        return null
                    }
                if (searchHtml.contains("data-list-name=\"empty-search\"", ignoreCase = true)) {
                    failures += TierFailure("Uptodown", "not found")
                    return null
                }
                val markerIdx = searchHtml.indexOf("data-origin=\"search\"", ignoreCase = true)
                val searchSection = if (markerIdx >= 0) searchHtml.substring(markerIdx) else searchHtml
                val excludedSlugs = setOf("uptodown-android", "uptodown-app-store", "www", "en", "dw", "img", "static")
                val appPageRegex = Regex("""https://([a-z0-9-]+)\.en\.uptodown\.com/android(?=['"/?#;\s])""", RegexOption.IGNORE_CASE)
                appPageRegex.findAll(searchSection)
                    .firstOrNull { m ->
                        val slug = m.groupValues[1].lowercase(Locale.ROOT)
                        slug.length >= 2 && slug !in excludedSlugs
                    }
                    ?.value ?: run {
                        failures += TierFailure("Uptodown", "not found")
                        return null
                    }
            }
            val downloadPageUrl = "$appPageUrl/download"
            val downloadPageHtml = fetchHtmlPage(
                downloadPageUrl,
                config.httpClient,
                referer = appPageUrl
            )
            if (downloadPageHtml != null) {
                if (ThreatSignatures.cheatTagMatch(downloadPageHtml.take(6_000)) != null) {
                    failures += TierFailure("Uptodown", "rejected unsafe variant")
                    return null
                }
                if (verifiedPageUrl == null && !isHtmlCleanForPackage(downloadPageHtml, pkg, app.name)) {
                    failures += TierFailure("Uptodown", "listing mismatch")
                    return null
                }
            }
            val directCdnRegex = Regex("""https://dw\.uptodown\.(?:com|net)/dwn/[^\s"'<>]+""", RegexOption.IGNORE_CASE)
            val directUrl = downloadPageHtml?.let { html ->
                val btnTag = Regex(
                    """<[^>]*id=["']detail-download-button["'][^>]*>""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                ).find(html)?.value.orEmpty()
                directCdnRegex.find(btnTag)?.value?.let(::normalizeUrl)
                    ?: Regex("""data-url=["'](https://dw\.uptodown\.(?:com|net)/[^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(btnTag)?.groupValues?.getOrNull(1)?.let(::normalizeUrl)
            }?.takeUnless { u ->
                u.contains("uptodown-android", true) || u.contains("com.uptodown", true)
            } ?: appContext?.let { ctx ->
                DeepArchiveWebEngine.resolveUptodownDownloadPage(
                    context = ctx,
                    downloadPageUrl = downloadPageUrl,
                    client = null
                )?.let(::normalizeUrl)
            } ?: run {
                failures += TierFailure("Uptodown", "no direct CDN link")
                return null
            }
            if (ThreatSignatures.cheatTagMatch(directUrl) != null) {
                failures += TierFailure("Uptodown", "rejected unsafe variant")
                return null
            }
            val pageIndicatesXapk = downloadPageHtml != null && Regex(
                """<[^>]*class=["'][^"']*\btype\b[^"']*["'][^>]*>\s*xapk\s*<""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(downloadPageHtml)
            var isBundle = directUrl.contains("xapk", true) || pageIndicatesXapk
            if (config.verifyArchiveBytes) {
                val probe = probeArchiveDownload(
                    url = directUrl,
                    client = config.httpClient,
                    referer = downloadPageUrl
                )
                if (!probe.valid) {
                    failures += TierFailure("Uptodown", "invalid archive header")
                    return null
                }
                if (probe.isUptodownStoreWrapper && !pkg.equals("com.uptodown", ignoreCase = true)) {
                    failures += TierFailure("Uptodown", "returned Uptodown store wrapper instead of app")
                    return null
                }
                if (probe.isBundle) {
                    isBundle = true
                }
            }
            val suffix = if (isBundle) ".xapk" else ".apk"
            return ResolvedDownload.DirectApk(
                url = directUrl,
                fileName = "$pkg$suffix",
                sourcePlatform = "Uptodown",
                displayName = app.name
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            logE(TAG, "Uptodown FAIL pkg=$pkg ${t.message}", t)
            failures += TierFailure("Uptodown", t.message?.take(48) ?: t::class.java.simpleName)
        }
        return null
    }

    /**
     * Resolves clean official ABI-compatible APK/XAPK links from APKCombo via its JSON AJAX
     * downloader API (with automatic offscreen Turnstile WebView fallback when required).
     */
    private suspend fun resolveApkCombo(
        app: AppInfo,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload.DirectApk? {
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return null

        // Production runtime path: use APKCombo's live /wp-json/apkcombo/v1/ajax + WebView Turnstile engine.
        if (config.apkComboBaseUrl == APKCOMBO_DOWNLOADER_BASE) {
            try {
                val resolved = DeepArchiveWebEngine.resolveApkComboDownload(
                    context = appContext,
                    packageName = pkg,
                    client = config.httpClient
                ) ?: run {
                    failures += TierFailure("APKCombo", "not found")
                    return null
                }
                val directUrl = normalizeUrl(resolved.url)
                if (ThreatSignatures.cheatTagMatch(directUrl) != null) {
                    failures += TierFailure("APKCombo", "rejected unsafe variant")
                    return null
                }
                var isBundle = resolved.isBundle ||
                    directUrl.contains(".xapk", true) ||
                    directUrl.contains(".apks", true)
                if (config.verifyArchiveBytes) {
                    val probe = probeArchiveDownload(
                        url = directUrl,
                        client = config.httpClient,
                        referer = "https://apkcombo.com/apk-downloader/"
                    )
                    if (!probe.valid) {
                        failures += TierFailure("APKCombo", "invalid archive header")
                        return null
                    }
                    if (probe.isBundle) {
                        isBundle = true
                    }
                }
                val suffix = if (isBundle) ".xapk" else ".apk"
                return ResolvedDownload.DirectApk(
                    url = directUrl,
                    fileName = "$pkg$suffix",
                    sourcePlatform = "APKCombo",
                    displayName = app.name
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                logE(TAG, "APKCombo FAIL pkg=$pkg ${t.message}", t)
                failures += TierFailure("APKCombo", t.message?.take(48) ?: t::class.java.simpleName)
                return null
            }
        }

        // Custom base-URL fallback preserved for local MockWebServer unit tests.
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        val url = "${config.apkComboBaseUrl}$encoded" +
            if (primaryAbi.isNotBlank()) "&abi=${URLEncoder.encode(primaryAbi, "UTF-8")}" else ""
        try {
            val html = fetchHtmlPage(url, config.httpClient, referer = "https://apkcombo.com/")
                ?: run {
                    failures += TierFailure("APKCombo", "unavailable")
                    return null
                }
            if (!isHtmlCleanForPackage(html, pkg, app.name)) {
                failures += TierFailure("APKCombo", "listing mismatch")
                return null
            }
            val cdnRegex = Regex(
                """https://[a-z0-9.-]*apkcombo\.com/[^\s"'<>]+""",
                RegexOption.IGNORE_CASE
            )
            val candidates = cdnRegex.findAll(html)
                .map { normalizeUrl(it.value) }
                .filter { link ->
                    val lower = link.lowercase(Locale.ROOT)
                    ThreatSignatures.cheatTagMatch(link) == null &&
                        !lower.endsWith(".js") &&
                        !lower.endsWith(".css") &&
                        !lower.endsWith(".png") &&
                        !lower.endsWith(".jpg") &&
                        !lower.endsWith(".svg") &&
                        (lower.contains(".apk") || lower.contains(".xapk") ||
                            lower.contains("r2.apkcombo") || lower.contains("download."))
                }
                .distinct()
                .take(4)
                .toList()
            for (candidateUrl in candidates) {
                val okHeader = !config.verifyArchiveBytes ||
                    verifyArchiveMagicBytes(candidateUrl, config.httpClient, referer = url)
                if (okHeader) {
                    val isBundle = candidateUrl.contains("xapk", true) || candidateUrl.contains("apks", true)
                    return ResolvedDownload.DirectApk(
                        url = candidateUrl,
                        fileName = "$pkg${if (isBundle) ".xapk" else ".apk"}",
                        sourcePlatform = "APKCombo",
                        displayName = app.name
                    )
                }
            }
            failures += TierFailure("APKCombo", "no valid APK link")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            logE(TAG, "APKCombo FAIL pkg=$pkg ${t.message}", t)
            failures += TierFailure("APKCombo", t.message?.take(48) ?: t::class.java.simpleName)
        }
        return null
    }

    /**
     * Resolves developer-signed untouched APKs from APKMirror without attempting any anti-bot bypass.
     */
    private fun resolveApkMirror(
        app: AppInfo,
        failures: MutableList<TierFailure>,
        config: ResolverConfig
    ): ResolvedDownload.DirectApk? {
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return null
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val searchUrl = "${config.apkMirrorSearchBaseUrl}$encoded"
        try {
            val searchHtml = fetchHtmlPage(searchUrl, config.httpClient, referer = "https://www.apkmirror.com/")
                ?: run {
                    failures += TierFailure("APKMirror", "unavailable")
                    return null
                }
            val releasePath = com.ios27.appstore.data.settings.MirrorPingService
                .extractApkMirrorSearchResultPath(searchHtml)
                ?: run {
                    failures += TierFailure("APKMirror", "release not found")
                    return null
                }
            val releaseUrl = "https://www.apkmirror.com$releasePath"
            val releaseHtml = fetchHtmlPage(releaseUrl, config.httpClient, referer = searchUrl) ?: run {
                failures += TierFailure("APKMirror", "release page unavailable")
                return null
            }
            if (!releaseHtml.contains(pkg, ignoreCase = true) &&
                !releaseHtml.contains("id=$pkg", ignoreCase = true)
            ) {
                failures += TierFailure("APKMirror", "package mismatch")
                return null
            }
            val downloadBtnRegex = Regex("""href=["']([^"']+/download/[^"']*)["']""", RegexOption.IGNORE_CASE)
            val downloadPath = downloadBtnRegex.find(releaseHtml)?.groupValues?.getOrNull(1) ?: run {
                failures += TierFailure("APKMirror", "no download page")
                return null
            }
            val dlPageUrl = if (downloadPath.startsWith("http")) {
                downloadPath
            } else {
                "https://www.apkmirror.com$downloadPath"
            }
            val dlHtml = fetchHtmlPage(dlPageUrl, config.httpClient, referer = releaseUrl) ?: run {
                failures += TierFailure("APKMirror", "ticket page unavailable")
                return null
            }
            val directPhpRegex = Regex(
                """href=["']([^"']*download\.php\?[^"']+)["']""",
                RegexOption.IGNORE_CASE
            )
            val rawDirect = directPhpRegex.find(dlHtml)?.groupValues?.getOrNull(1) ?: run {
                failures += TierFailure("APKMirror", "no direct ticket")
                return null
            }
            val directUrl = normalizeUrl(
                if (rawDirect.startsWith("http")) rawDirect else "https://www.apkmirror.com$rawDirect"
            )
            if (ThreatSignatures.cheatTagMatch(directUrl) != null) {
                failures += TierFailure("APKMirror", "rejected unsafe variant")
                return null
            }
            if (config.verifyArchiveBytes &&
                !verifyArchiveMagicBytes(directUrl, config.httpClient, referer = dlPageUrl)
            ) {
                failures += TierFailure("APKMirror", "invalid archive header")
                return null
            }
            val isBundle = directUrl.contains("apkm", true) || releasePath.contains("bundle", true)
            return ResolvedDownload.DirectApk(
                url = directUrl,
                fileName = "$pkg${if (isBundle) ".apks" else ".apk"}",
                sourcePlatform = "APKMirror",
                displayName = app.name
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            logE(TAG, "APKMirror FAIL pkg=$pkg ${t.message}", t)
            failures += TierFailure("APKMirror", t.message?.take(48) ?: t::class.java.simpleName)
        }
        return null
    }

    private fun fetchHtmlPage(
        url: String,
        client: OkHttpClient,
        referer: String
    ): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", referer)
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val text = resp.body.string()
            if (text.isBlank()) null else text
        }
    }

    private fun isHtmlCleanForPackage(html: String, pkg: String, appName: String): Boolean {
        val head = html.take(12_000)
        if (ThreatSignatures.cheatTagMatch(head.take(4_000)) != null) return false
        if (head.contains(pkg, ignoreCase = true)) return true
        val baseTitle = appName
            .substringBefore(":")
            .substringBefore(" - ")
            .substringBefore(" – ")
            .substringBefore(" | ")
            .substringBefore(" (")
            .trim()
        return (appName.length >= 3 && head.contains(appName.take(12), ignoreCase = true)) ||
            (baseTitle.length >= 3 && head.contains(baseTitle, ignoreCase = true))
    }

    private fun JsonObject.optStringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString.takeIf { it.isNotBlank() }
    }

    private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun isFdroidUrl(url: String): Boolean =
        url.lowercase(Locale.ROOT).contains("f-droid.org")

    private fun isIzzyUrl(url: String): Boolean =
        url.lowercase(Locale.ROOT).contains("izzysoft.de")

    private fun isFdroidOrIzzyUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("f-droid.org") || lower.contains("izzysoft.de")
    }

    private fun inferSourcePlatform(url: String, source: String): String {
        val lower = url.lowercase(Locale.ROOT)
        return when {
            lower.contains("izzysoft.de") || source.equals("izzyondroid", ignoreCase = true) -> "IzzyOnDroid"
            lower.contains("f-droid.org") || source.equals("fdroid", ignoreCase = true) -> "F-Droid"
            lower.contains("uptodown") -> "Uptodown"
            lower.contains("apkcombo") -> "APKCombo"
            lower.contains("apkmirror") -> "APKMirror"
            lower.contains("aptoide") -> "Aptoide"
            lower.contains("apkpure") || lower.contains("winudf") -> "APKPure"
            else -> "Mirror"
        }
    }

    private fun isApkUrlAllowed(
        url: String,
        source: String,
        config: ResolverConfig
    ): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return when {
            lower.contains("izzysoft.de") || source.equals("izzyondroid", ignoreCase = true) ->
                config.isSourceEnabled(DownloadSourceId.IZZYONDROID)
            lower.contains("f-droid.org") || source.equals("fdroid", ignoreCase = true) ->
                config.isSourceEnabled(DownloadSourceId.FDROID)
            lower.contains("uptodown") ->
                config.isSourceEnabled(DownloadSourceId.UPTODOWN)
            lower.contains("apkcombo") ->
                config.isSourceEnabled(DownloadSourceId.APKCOMBO)
            lower.contains("apkmirror") ->
                config.isSourceEnabled(DownloadSourceId.APKMIRROR)
            lower.contains("aptoide") ->
                config.isSourceEnabled(DownloadSourceId.APTOIDE)
            lower.contains("apkpure") || lower.contains("winudf") ->
                config.isSourceEnabled(DownloadSourceId.APKPURE)
            else -> config.isSourceEnabled(DownloadSourceId.FDROID)
        }
    }

    private data class ArchiveProbeResult(
        val valid: Boolean,
        val isBundle: Boolean = false,
        val isUptodownStoreWrapper: Boolean = false
    )

    private fun probeArchiveDownload(
        url: String,
        client: OkHttpClient,
        referer: String? = null
    ): ArchiveProbeResult {
        return runCatching {
            val cachedHeaders = DeepArchiveWebEngine.getHeadersForUrl(url)
            val effectiveUa = cachedHeaders?.get("User-Agent")?.takeIf { it.isNotBlank() } ?: CHROME_UA
            val effectiveReferer = cachedHeaders?.get("Referer")?.takeIf { it.isNotBlank() } ?: referer
            val effectiveCookie = cachedHeaders?.get("Cookie")?.takeIf { it.isNotBlank() }
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", effectiveUa)
                .header("Range", "bytes=0-3")
            if (!effectiveReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", effectiveReferer)
            }
            if (!effectiveCookie.isNullOrBlank()) {
                reqBuilder.header("Cookie", effectiveCookie)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code != 200 && resp.code != 206) return@use ArchiveProbeResult(false)
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) return@use ArchiveProbeResult(false)
                val disposition = resp.header("Content-Disposition").orEmpty()
                val finalUrl = resp.request.url.toString()
                val decoded = runCatching {
                    java.net.URLDecoder.decode(finalUrl, Charsets.UTF_8.name())
                }.getOrDefault(finalUrl)
                val isBundle = disposition.contains(".xapk", true) ||
                    disposition.contains(".apks", true) ||
                    decoded.contains(".xapk", true) ||
                    decoded.contains(".apks", true) ||
                    decoded.contains("/XAPK/", true)
                val isStoreWrapper = disposition.contains("uptodown-android", true) ||
                    disposition.contains("uptodown-app-store", true) ||
                    decoded.contains("uptodown-android", true)
                val stream = resp.body.byteStream()
                val buf = ByteArray(4)
                var totalRead = 0
                while (totalRead < 4) {
                    val read = stream.read(buf, totalRead, 4 - totalRead)
                    if (read <= 0) break
                    totalRead += read
                }
                if (totalRead < 4) return@use ArchiveProbeResult(false)
                ArchiveProbeResult(
                    valid = hasZipApkMagic(buf),
                    isBundle = isBundle,
                    isUptodownStoreWrapper = isStoreWrapper
                )
            }
        }.getOrDefault(ArchiveProbeResult(false))
    }

    /**
     * Checks that a remote download URL returns a valid non-HTML 200/206 response whose
     * first 4 bytes begin with the ZIP/APK signature `PK\x03\x04` (`0x50 0x4B 0x03 0x04`).
     */
    private fun verifyArchiveMagicBytes(
        url: String,
        client: OkHttpClient,
        referer: String? = null
    ): Boolean = probeArchiveDownload(url, client, referer).valid

    /**
     * Normalise escaped JSON entities and whitespace. The scheme is preserved:
     * http:// CDN URLs are allowed via usesCleartextTraffic, and OkHttp follows
     * all 301/302 redirects to the final signed download location.
     */
    private fun normalizeUrl(raw: String): String = raw.trim()
        .replace("\\u0026", "&")
        .replace("\\/", "/")
        .replace("&amp;", "&")

    private fun playDetail(t: Throwable): String = when (t) {
        is PlayException.AppNotPurchased -> "403 not purchased (${t.code})"
        is PlayException.RequiresAccount -> "requires account: ${t.reason.take(40)}"
        is PlayException.AppNotSupported -> "AppNotSupported"
        is PlayException.RateLimited -> "429 rate limited"
        is PlayException.Unauthorized -> "401 unauthorized (${t.code})"
        is PlayException.NotFound -> "404 not found"
        is IOException -> "IO ${t.message?.take(60)}"
        else -> "${t::class.java.simpleName}: ${t.message?.take(60)}"
    }

    companion object {
        internal fun forTesting(): ApkDownloadRepository = ApkDownloadRepository()

        /** Returns true iff [bytes] begins with the ZIP / APK magic header `PK\x03\x04`. */
        fun hasZipApkMagic(bytes: ByteArray): Boolean =
            bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() &&
                bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() &&
                bytes[3] == 0x04.toByte()

        /** Reads the first 4 bytes of [file] and verifies the `PK\x03\x04` signature. */
        fun hasZipApkMagicHeader(file: File): Boolean {
            if (!file.exists() || !file.isFile || file.length() < 4L) return false
            return runCatching {
                file.inputStream().use { input ->
                    val header = ByteArray(4)
                    val read = input.read(header)
                    read >= 4 && hasZipApkMagic(header)
                }
            }.getOrDefault(false)
        }

        /** Debug-only tier selector, set by DebugTierReceiver via adb broadcast. */
        @Volatile
        var debugForceTier: String? = null

        const val APTOIDE_SEARCH =
            "https://ws75.aptoide.com/api/7/apps/search?query="
        const val UPTODOWN_SEARCH_BASE =
            "https://en.uptodown.com/android/search?query="
        const val APKCOMBO_DOWNLOADER_BASE =
            "https://apkcombo.com/downloader?package="
        const val APKMIRROR_SEARCH_BASE =
            "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s="
        const val CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro Build/UQ1A.240205.004) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36"
        const val APTOIDE_UA =
            "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Pro Build/UQ1A.240205.004)"
        val APTOIDE_MIRRORS = listOf(
            "https://ws75.aptoide.com/api/7/app/getMeta?package_name=",
            "https://ws75-cache.aptoide.com/api/7/app/getMeta?package_name="
        )
        val REPOSITORIES = listOf(
            "https://f-droid.org/api/v1/packages/" to "https://f-droid.org/repo/"
        )
        val IZZYONDROID_REPO =
            "https://apt.izzysoft.de/fdroid/api/v1/packages/" to "https://apt.izzysoft.de/fdroid/repo/"
    }
}
