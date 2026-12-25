package com.ios27.appstore.data.repos

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class AppVersionHistoryItem(
    val versionName: String,
    val versionCode: Long = 0L,
    val dateText: String = "",
    val releaseTimeMs: Long = 0L,
    val hasExactTime: Boolean = false,
    val sizeBytes: Long = 0L,
    val abiTag: String = "",
    val minSdk: Int = 0,
    val sourceLabel: String,
    val mirrorSource: DownloadSourceId? = null,
    val downloadUrl: String,
    val pageUrl: String = "",
    val sha256: String = "",
    val fileExtension: String = "apk",
    val signatureSha1: String = "",
    val releaseYear: Int? = null,
    val isDateReliableForYearFilter: Boolean = true
)

enum class PaidOwnershipState {
    FREE,
    PAID_UNPURCHASED,
    PAID_PURCHASED
}

enum class VersionCompatibilityStatus {
    COMPATIBLE,
    INCOMPATIBLE_ANDROID_VERSION,
    INCOMPATIBLE_ABI,
    LIKELY_TOO_OLD_FOR_DEVICE
}

@Immutable
data class ResolvedReleaseDate(
    val dateText: String,
    val timeText: String,
    val year: Int?
)

@Immutable
data class VersionHistoryFetchResult(
    val items: List<AppVersionHistoryItem>,
    val collapsedItems: List<AppVersionHistoryItem> = items,
    val hadNetworkError: Boolean = false,
    val isPaidUnavailable: Boolean = false,
    val ownershipState: PaidOwnershipState = PaidOwnershipState.FREE,
    val canLoadMore: Boolean = false
)

/**
 * Fetches historical versions across enabled sources (F-Droid / IzzyOnDroid,
 * tracked GitHub Releases, APKPure JSON API, Aptoide listAppVersions, and Uptodown),
 * preserving each entry's host mirror and release timestamp.
 */
object AppVersionHistoryRepository {
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private const val APKPURE_UA = "APKPure/3.19.83 (Aegon)"
    private const val APKPURE_HISTORY_URL = "https://tapi.pureapk.com/v3/get_app_his_version"
    private const val APTOIDE_APP_ID_PREFIX = "aptoide_app_id:"
    private const val MIRROR_TIMEOUT_MS = 7_500L

    private val APTOIDE_HOSTS = listOf(
        "https://ws75.aptoide.com",
        "https://ws75-cache.aptoide.com"
    )

    private val MOD_REJECT_TOKENS = listOf(
        "mod menu", "modded", "cracked", "hacked", "unlimited money", "unlocked apk", "cheat"
    )

    private const val APTOIDE_PAGE_LIMIT = 50

    private const val MAX_CACHED_SESSIONS = 15
    private val DIGITS_REGEX: Regex = Regex("\\d+")
    private val X86_32_REGEX: Regex = Regex("(?<![a-z0-9_])x86(?!_64)")
    private val ARMEABI_32_REGEX: Regex = Regex("(?<![a-z0-9_-])armeabi(?!-v7a)")
    private val MIPS_32_REGEX: Regex = Regex("(?<![a-z0-9_])mips(?!64)")
    private val ASCII_DATE_REGEX: Regex = Regex("^\\d{4}/\\d{2}/\\d{2}$")

    private data class CachedHistorySession(
        val rawItems: List<AppVersionHistoryItem>,
        val cleanedItems: List<AppVersionHistoryItem>,
        val collapsedItems: List<AppVersionHistoryItem>,
        val nextAptoideOffset: Int,
        val aptoideHasMore: Boolean,
        val aptoideTrustedSig: String?,
        val uptodownCursor: DeepArchiveWebEngine.UptodownCursor? = null,
        val apkPureWebCursor: DeepArchiveWebEngine.ApkPureWebCursor? = null,
        val deepArchiveLoaded: Boolean = false
    )

    private val sessionCache = ConcurrentHashMap<String, CachedHistorySession>()

    private fun putCachedSession(pkg: String, session: CachedHistorySession) {
        if (sessionCache.size >= MAX_CACHED_SESSIONS && !sessionCache.containsKey(pkg)) {
            sessionCache.keys.take(sessionCache.size - MAX_CACHED_SESSIONS + 1)
                .forEach { sessionCache.remove(it) }
        }
        sessionCache[pkg] = session
    }

    fun isPaidApp(app: AppInfo): Boolean =
        !app.isFree || app.rawPriceMicros > 0L || app.isOwnedPaidApp

    fun resolveOwnershipState(
        app: AppInfo,
        explicitState: PaidOwnershipState? = null
    ): PaidOwnershipState {
        val isRealAccount = GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn
        val isOwnedInPurchases = app.packageName in PurchasesRepository.ownedPackages.value
        val isPaidApp = !app.isFree ||
            app.rawPriceMicros > 0L ||
            app.isOwnedPaidApp ||
            explicitState == PaidOwnershipState.PAID_PURCHASED ||
            explicitState == PaidOwnershipState.PAID_UNPURCHASED
        val raw = when {
            isPaidApp && (app.isOwnedPaidApp || isOwnedInPurchases || explicitState == PaidOwnershipState.PAID_PURCHASED) ->
                PaidOwnershipState.PAID_PURCHASED
            explicitState != null -> explicitState
            isPaidApp -> PaidOwnershipState.PAID_UNPURCHASED
            else -> PaidOwnershipState.FREE
        }
        return if (raw == PaidOwnershipState.PAID_PURCHASED && !isRealAccount) {
            PaidOwnershipState.PAID_UNPURCHASED
        } else {
            raw
        }
    }

    fun getCachedHistory(packageName: String): List<AppVersionHistoryItem>? =
        sessionCache[packageName.trim()]?.cleanedItems

    fun getCachedCollapsedHistory(packageName: String): List<AppVersionHistoryItem>? =
        sessionCache[packageName.trim()]?.collapsedItems

    fun getCachedCanLoadMore(packageName: String): Boolean {
        val cached = sessionCache[packageName.trim()] ?: return false
        return cached.aptoideHasMore ||
            cached.uptodownCursor?.hasMore == true ||
            cached.apkPureWebCursor?.hasMore == true
    }

    fun isDeepArchiveLoaded(packageName: String): Boolean =
        sessionCache[packageName.trim()]?.deepArchiveLoaded == true

    /** Read-only check for whether the in-memory Versions cache already holds an APKPure entry. */
    fun hasCachedApkPureVersion(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return false
        return sessionCache[pkg]?.cleanedItems?.any {
            it.mirrorSource == DownloadSourceId.APKPURE &&
                (it.downloadUrl.isNotBlank() || it.pageUrl.isNotBlank())
        } == true
    }

    /** Lightweight read-only APKPure API availability check (never mutates Versions session cache). */
    suspend fun probeApkPureApiAvailable(packageName: String): Boolean = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return@withContext false
        if (hasCachedApkPureVersion(pkg)) return@withContext true
        withTimeoutOrNull(5_000L) {
            runCatching {
                fetchApkPureApiVersions(pkg)?.any { it.downloadUrl.isNotBlank() } == true
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
        } == true
    }

    /**
     * Isolated read-only fallback for `ApkDownloadRepository.resolveApkPure` when the fast
     * `d.apkpure.net/b/{APK|XAPK}/<pkg>?version=latest` endpoint fails. Returns `(directUrl, isBundle)`
     * for the newest compatible APKPure release without mutating the Versions session cache.
     */
    suspend fun resolveLatestApkPureMirrorFallback(
        context: Context,
        packageName: String
    ): Pair<String, Boolean>? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return@withContext null
        DeepArchiveWebEngine.ensureContext(context)
        val cachedCandidates = sessionCache[pkg]?.cleanedItems
            ?.filter {
                it.mirrorSource == DownloadSourceId.APKPURE &&
                    (it.downloadUrl.isNotBlank() || it.pageUrl.isNotBlank())
            }
            .orEmpty()
        val candidates = if (cachedCandidates.isNotEmpty()) {
            cachedCandidates
        } else {
            withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                runCatching { fetchApkPureApiVersions(pkg) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }.orEmpty()
        }
        if (candidates.isEmpty()) return@withContext null

        val chosen = candidates.firstOrNull { item ->
            val status = evaluateDeviceCompatibility(item)
            status != VersionCompatibilityStatus.INCOMPATIBLE_ANDROID_VERSION &&
                status != VersionCompatibilityStatus.INCOMPATIBLE_ABI
        } ?: candidates.first()

        val directUrl = chosen.downloadUrl.trim().ifBlank {
            resolveDownloadUrl(chosen)?.trim().orEmpty()
        }
        if (directUrl.isBlank()) return@withContext null
        val isBundle = chosen.fileExtension.equals("xapk", ignoreCase = true) ||
            directUrl.contains("/XAPK/", ignoreCase = true) ||
            directUrl.contains(".xapk", ignoreCase = true) ||
            directUrl.contains(".apks", ignoreCase = true)
        directUrl to isBundle
    }

    suspend fun fetchHistoryWithStatus(
        context: Context,
        app: AppInfo,
        forceRefresh: Boolean = false,
        ownershipState: PaidOwnershipState? = null
    ): VersionHistoryFetchResult = withContext(Dispatchers.IO) {
        DeepArchiveWebEngine.ensureContext(context)
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return@withContext VersionHistoryFetchResult(emptyList())

        val resolvedOwnership = resolveOwnershipState(app, ownershipState)
        if (resolvedOwnership == PaidOwnershipState.PAID_UNPURCHASED) {
            return@withContext VersionHistoryFetchResult(
                items = emptyList(),
                hadNetworkError = false,
                isPaidUnavailable = true,
                ownershipState = PaidOwnershipState.PAID_UNPURCHASED
            )
        }
        if (resolvedOwnership == PaidOwnershipState.PAID_PURCHASED) {
            val recorded = PurchasedVersionHistoryStore.getRecordedVersions(context.applicationContext, pkg)
            val mapped = recorded.map { entry ->
                val ts = entry.releaseDateMillis ?: entry.recordedAtMillis
                val yr = if (ts > 0L) extractYearFromMillis(ts) else null
                AppVersionHistoryItem(
                    versionName = entry.versionName,
                    versionCode = entry.versionCode,
                    releaseTimeMs = ts,
                    hasExactTime = ts > 0L,
                    sizeBytes = entry.sizeBytes ?: 0L,
                    sourceLabel = "Google Play",
                    mirrorSource = DownloadSourceId.GOOGLE_PLAY,
                    downloadUrl = "",
                    releaseYear = yr,
                    isDateReliableForYearFilter = yr != null
                )
            }
            return@withContext VersionHistoryFetchResult(
                items = mapped,
                hadNetworkError = false,
                isPaidUnavailable = false,
                ownershipState = PaidOwnershipState.PAID_PURCHASED,
                canLoadMore = false
            )
        }

        if (!forceRefresh) {
            sessionCache[pkg]?.let { cached ->
                return@withContext VersionHistoryFetchResult(
                    items = cached.cleanedItems,
                    collapsedItems = cached.collapsedItems,
                    hadNetworkError = false,
                    canLoadMore = cached.aptoideHasMore ||
                        cached.uptodownCursor?.hasMore == true ||
                        cached.apkPureWebCursor?.hasMore == true
                )
            }
        }

        val appContext = context.applicationContext
        val online = NetworkMonitor.isOnline.value
        val settings = SettingsRepository.settings.value
        val isFdroidOnly = app.source.startsWith(FdroidRepositoryManager.SOURCE_PREFIX)

        val rawResults = ArrayList<AppVersionHistoryItem>()
        var anyOnlineFetchAttempted = false
        var anyOnlineFetchSucceeded = false

        coroutineScope {
            // 1. Enabled F-Droid / IzzyOnDroid repos (local Room cache)
            val fdroidDeferred = async {
                runCatching {
                    val fdroidVersions = FdroidRepositoryManager.getVersionHistory(appContext, pkg)
                    fdroidVersions.map { (repoName, entry) ->
                        val mirror = when {
                            repoName.contains("Izzy", ignoreCase = true) -> DownloadSourceId.IZZYONDROID
                            else -> DownloadSourceId.FDROID
                        }
                        val abiTag = if (entry.abis.isEmpty()) "universal" else entry.abis.joinToString(", ")
                        val timeMs = entry.addedMs.coerceAtLeast(0L)
                        AppVersionHistoryItem(
                            versionName = entry.versionName,
                            versionCode = entry.versionCode,
                            dateText = "",
                            releaseTimeMs = timeMs,
                            hasExactTime = timeMs > 0L && (timeMs % 86_400_000L != 0L),
                            sizeBytes = entry.sizeBytes,
                            abiTag = abiTag,
                            minSdk = entry.minSdk,
                            sourceLabel = repoName,
                            mirrorSource = mirror,
                            downloadUrl = entry.apkUrl,
                            sha256 = entry.sha256
                        )
                    }
                }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            }

            // 2. Tracked GitHub Releases (up to 30 releases, optional PAT attached)
            val githubDeferred = async {
                if (!online) return@async emptyList<AppVersionHistoryItem>()
                withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                    runCatching {
                        val tracked = GitHubReleasesRepository.findTrackedByPackage(pkg)
                            ?: return@runCatching emptyList<AppVersionHistoryItem>()
                        anyOnlineFetchAttempted = true
                        val releases = GitHubReleasesRepository.fetchReleaseHistory(appContext, tracked.repoSlug, limit = 30)
                        anyOnlineFetchSucceeded = true
                        releases.mapNotNull { rel ->
                            val best = GitHubReleasesRepository.selectBestApkAsset(rel.assets) ?: return@mapNotNull null
                            val parsedTime = parseIsoTimestampMs(rel.publishedAt)
                            AppVersionHistoryItem(
                                versionName = rel.versionName,
                                versionCode = 0L,
                                dateText = rel.publishedAt.take(10),
                                releaseTimeMs = parsedTime,
                                hasExactTime = parsedTime > 0L,
                                sizeBytes = best.sizeBytes,
                                abiTag = best.abiHint,
                                minSdk = 0,
                                sourceLabel = "GitHub · ${tracked.repoSlug}",
                                mirrorSource = null,
                                downloadUrl = best.downloadUrl
                            )
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
                }.orEmpty()
            }

            // 3. Free mirrors run concurrently with per-mirror timeouts and full aggregation
            val allowMirrors = online && !isFdroidOnly
            val apkPureEnabled = allowMirrors && (
                settings.downloadSourceAutoMode || DownloadSourceId.APKPURE in settings.enabledDownloadSources
                )
            val aptoideEnabled = allowMirrors && (
                settings.downloadSourceAutoMode || DownloadSourceId.APTOIDE in settings.enabledDownloadSources
                )
            val installedSigSha1 = getInstalledSigningSha1(appContext, pkg)

            val apkPureDeferred = async {
                if (!apkPureEnabled) return@async null
                anyOnlineFetchAttempted = true
                withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                    runCatching { fetchApkPureApiVersions(pkg) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
            }

            val aptoideDeferred = async {
                if (!aptoideEnabled) return@async null
                anyOnlineFetchAttempted = true
                withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                    runCatching { fetchAptoideVersionsPage(pkg, installedSigSha1, offset = 0, includeMeta = true) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
            }

            rawResults += fdroidDeferred.await()
            rawResults += githubDeferred.await()

            apkPureDeferred.await()?.let { list ->
                anyOnlineFetchSucceeded = true
                rawResults += list
            }
            var aptoideHasMore = false
            var nextAptoideOffset = APTOIDE_PAGE_LIMIT
            var aptoideTrustedSig = installedSigSha1
            aptoideDeferred.await()?.let { page ->
                anyOnlineFetchSucceeded = true
                rawResults += page.items
                aptoideHasMore = page.hasMore
                nextAptoideOffset = page.nextOffset
                if (!page.trustedSig.isNullOrBlank()) aptoideTrustedSig = page.trustedSig
            }

            val installedVersionName = getInstalledVersionName(appContext, pkg)
            val cleaned = processAndAnnotateVersions(rawResults, app, installedVersionName)
            val collapsed = collapseCrossMirrorDuplicates(cleaned)
            if (cleaned.isNotEmpty() || !anyOnlineFetchAttempted || anyOnlineFetchSucceeded) {
                putCachedSession(
                    pkg,
                    CachedHistorySession(
                        rawItems = rawResults.toList(),
                        cleanedItems = cleaned,
                        collapsedItems = collapsed,
                        nextAptoideOffset = nextAptoideOffset,
                        aptoideHasMore = aptoideHasMore,
                        aptoideTrustedSig = aptoideTrustedSig
                    )
                )
            }
            val hadNetworkError = (!online && cleaned.isEmpty()) ||
                (anyOnlineFetchAttempted && !anyOnlineFetchSucceeded && cleaned.isEmpty())

            VersionHistoryFetchResult(
                items = cleaned,
                collapsedItems = collapsed,
                hadNetworkError = hadNetworkError,
                canLoadMore = aptoideHasMore
            )
        }
    }

    /** Tier 2: Fetches multi-year Uptodown Web & APKPure Web archives and merges into the session. */
    suspend fun fetchDeepArchive(
        context: Context,
        app: AppInfo
    ): VersionHistoryFetchResult? = withContext(Dispatchers.IO) {
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return@withContext null
        if (resolveOwnershipState(app) != PaidOwnershipState.FREE) return@withContext null
        if (!NetworkMonitor.isOnline.value) return@withContext null

        val isFdroidOnly = app.source.startsWith(FdroidRepositoryManager.SOURCE_PREFIX)
        val isGithubOnly = app.source.startsWith(GitHubReleasesRepository.SOURCE_PREFIX)
        if (isFdroidOnly || isGithubOnly) return@withContext null

        val existing = sessionCache[pkg]
        if (existing?.deepArchiveLoaded == true) return@withContext null

        val appContext = context.applicationContext
        DeepArchiveWebEngine.ensureContext(appContext)
        val settings = SettingsRepository.settings.value
        val allowUptodown = settings.downloadSourceAutoMode ||
            DownloadSourceId.UPTODOWN in settings.enabledDownloadSources
        val allowApkPure = settings.downloadSourceAutoMode ||
            DownloadSourceId.APKPURE in settings.enabledDownloadSources
        if (!allowUptodown && !allowApkPure) return@withContext null

        val titleHint = resolveAppTitleHint(appContext, app)
        val deepPage = DeepArchiveWebEngine.fetchInitialArchive(
            context = appContext,
            client = NetworkModule.baseOkHttpClient,
            packageName = pkg,
            appTitle = titleHint
        )

        val filteredDeepItems = deepPage.items.filter { item ->
            when (item.mirrorSource) {
                DownloadSourceId.UPTODOWN -> allowUptodown
                DownloadSourceId.APKPURE -> allowApkPure
                else -> true
            }
        }
        val utdCursor = if (allowUptodown) deepPage.uptodownCursor else null
        val apkpCursor = if (allowApkPure) deepPage.apkPureCursor else null

        val baseRaw = existing?.rawItems.orEmpty()
        val combinedRaw = baseRaw + filteredDeepItems
        val installedVersionName = getInstalledVersionName(appContext, pkg)
        val cleaned = processAndAnnotateVersions(combinedRaw, app, installedVersionName)
        val collapsed = collapseCrossMirrorDuplicates(cleaned)

        val aptoideHasMore = existing?.aptoideHasMore == true
        val canLoadMore = aptoideHasMore ||
            utdCursor?.hasMore == true ||
            apkpCursor?.hasMore == true

        putCachedSession(
            pkg,
            CachedHistorySession(
                rawItems = combinedRaw,
                cleanedItems = cleaned,
                collapsedItems = collapsed,
                nextAptoideOffset = existing?.nextAptoideOffset ?: APTOIDE_PAGE_LIMIT,
                aptoideHasMore = aptoideHasMore,
                aptoideTrustedSig = existing?.aptoideTrustedSig,
                uptodownCursor = utdCursor,
                apkPureWebCursor = apkpCursor,
                deepArchiveLoaded = true
            )
        )

        VersionHistoryFetchResult(
            items = cleaned,
            collapsedItems = collapsed,
            hadNetworkError = false,
            canLoadMore = canLoadMore
        )
    }

    /** Loads the next older page of versions across Aptoide, Uptodown Web, and APKPure Web. */
    suspend fun loadMoreHistory(
        context: Context,
        app: AppInfo
    ): VersionHistoryFetchResult = withContext(Dispatchers.IO) {
        val pkg = app.packageName.trim()
        val appContext = context.applicationContext
        DeepArchiveWebEngine.ensureContext(appContext)

        val existing = sessionCache[pkg]
            ?: return@withContext fetchHistoryWithStatus(context, app, forceRefresh = false)

        val canLoadAptoide = existing.aptoideHasMore
        val canLoadDeep = existing.uptodownCursor?.hasMore == true ||
            existing.apkPureWebCursor?.hasMore == true

        if ((!canLoadAptoide && !canLoadDeep) || !NetworkMonitor.isOnline.value) {
            return@withContext VersionHistoryFetchResult(
                items = existing.cleanedItems,
                collapsedItems = existing.collapsedItems,
                hadNetworkError = false,
                canLoadMore = false
            )
        }

        val addedItems = ArrayList<AppVersionHistoryItem>()
        var nextAptoideOffset = existing.nextAptoideOffset
        var nextAptoideHasMore = existing.aptoideHasMore
        var nextAptoideSig = existing.aptoideTrustedSig
        var nextUtdCursor = existing.uptodownCursor
        var nextApkpCursor = existing.apkPureWebCursor

        if (canLoadAptoide) {
            val page = withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                runCatching {
                    fetchAptoideVersionsPage(
                        pkg = pkg,
                        installedSigSha1 = existing.aptoideTrustedSig,
                        offset = existing.nextAptoideOffset,
                        includeMeta = false
                    )
                }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            }
            if (page != null) {
                addedItems += page.items
                nextAptoideOffset = page.nextOffset
                nextAptoideHasMore = page.hasMore && page.items.isNotEmpty()
                if (!page.trustedSig.isNullOrBlank()) nextAptoideSig = page.trustedSig
            }
        }

        if (canLoadDeep) {
            val deepMore = runCatching {
                DeepArchiveWebEngine.fetchMoreArchive(
                    context = appContext,
                    client = NetworkModule.baseOkHttpClient,
                    packageName = pkg,
                    uptodownCursor = existing.uptodownCursor,
                    apkPureCursor = existing.apkPureWebCursor
                )
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()

            if (deepMore != null) {
                addedItems += deepMore.items
                nextUtdCursor = deepMore.uptodownCursor
                nextApkpCursor = deepMore.apkPureCursor
            }
        }

        val combinedRaw = existing.rawItems + addedItems
        val installedVersionName = getInstalledVersionName(appContext, pkg)
        val cleaned = processAndAnnotateVersions(combinedRaw, app, installedVersionName)
        val collapsed = collapseCrossMirrorDuplicates(cleaned)
        val hasMore = nextAptoideHasMore ||
            nextUtdCursor?.hasMore == true ||
            nextApkpCursor?.hasMore == true

        putCachedSession(
            pkg,
            CachedHistorySession(
                rawItems = combinedRaw,
                cleanedItems = cleaned,
                collapsedItems = collapsed,
                nextAptoideOffset = nextAptoideOffset,
                aptoideHasMore = nextAptoideHasMore,
                aptoideTrustedSig = nextAptoideSig,
                uptodownCursor = nextUtdCursor,
                apkPureWebCursor = nextApkpCursor,
                deepArchiveLoaded = existing.deepArchiveLoaded
            )
        )

        VersionHistoryFetchResult(
            items = cleaned,
            collapsedItems = collapsed,
            hadNetworkError = false,
            canLoadMore = hasMore
        )
    }

    suspend fun fetchHistory(
        context: Context,
        app: AppInfo
    ): List<AppVersionHistoryItem> = fetchHistoryWithStatus(context, app).items

    /** Resolves a mirror version reference into a direct CDN download URL if needed. */
    suspend fun resolveDownloadUrl(item: AppVersionHistoryItem): String? = withContext(Dispatchers.IO) {
        if (item.downloadUrl.isNotBlank()) return@withContext item.downloadUrl
        if (item.pageUrl.isBlank()) return@withContext null

        // Resolve Aptoide historical version ID via app/getMeta?app_id=<id>
        if (item.pageUrl.startsWith(APTOIDE_APP_ID_PREFIX)) {
            val appId = item.pageUrl.removePrefix(APTOIDE_APP_ID_PREFIX).trim()
            if (appId.isNotEmpty()) {
                for (host in APTOIDE_HOSTS) {
                    val meta = fetchJson("$host/api/7/app/getMeta?app_id=$appId") ?: continue
                    val fileObj = meta.optJSONObject("data")?.optJSONObject("file") ?: continue
                    val path = fileObj.optString("path").trim()
                        .ifBlank { fileObj.optString("path_alt").trim() }
                    if (path.isNotBlank()) return@withContext path
                }
            }
            return@withContext null
        }

        val resolvedViaWeb = DeepArchiveWebEngine.resolveDirectDownload(item, NetworkModule.baseOkHttpClient)
        if (!resolvedViaWeb.isNullOrBlank()) return@withContext resolvedViaWeb

        val html = fetchHtml(item.pageUrl, referer = "https://en.uptodown.com/") ?: return@withContext null
        val directCdnRegex = Regex("""https://dw\.uptodown\.com/dwn/[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        directCdnRegex.find(html)?.value
            ?: Regex("""data-url=["'](https://dw\.uptodown\.com/[^"']+)["']""")
                .find(html)?.groupValues?.getOrNull(1)
    }

    private fun resolveAppTitleHint(context: Context, app: AppInfo): String {
        val installedLabel = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getApplicationInfo(
                    app.packageName,
                    PackageManager.ApplicationInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(app.packageName, 0)
            }
            context.packageManager.getApplicationLabel(info)?.toString()?.trim()
        }.getOrNull()
        if (!installedLabel.isNullOrBlank()) return installedLabel

        val fromToString = Regex("""(?:title|name)=([^,)]+)""")
            .find(app.toString())?.groupValues?.getOrNull(1)?.trim()
        if (!fromToString.isNullOrBlank() && !fromToString.equals("null", ignoreCase = true)) {
            return fromToString
        }
        return app.packageName.substringAfterLast('.').replace('_', ' ')
    }

    /**
     * Single source of truth for displaying date/time and extracting the `Year` filter value.
     * Uses one `ZoneId` conversion so displayed `yyyy/MM/dd` and `year` can never disagree.
     */
    fun resolveReleaseDate(
        item: AppVersionHistoryItem,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ResolvedReleaseDate {
        if (!item.isDateReliableForYearFilter && item.releaseTimeMs <= 0L && item.dateText.isBlank()) {
            return ResolvedReleaseDate("", "", null)
        }
        if (item.isDateReliableForYearFilter &&
            item.releaseYear != null &&
            ASCII_DATE_REGEX.matches(item.dateText)
        ) {
            return ResolvedReleaseDate(
                dateText = item.dateText,
                timeText = "",
                year = item.releaseYear
            )
        }
        val effectiveMs = when {
            item.releaseTimeMs > 0L -> item.releaseTimeMs
            else -> {
                val raw = item.dateText.trim()
                if (raw.isEmpty() || raw.equals("null", ignoreCase = true) || raw.startsWith("1970")) {
                    0L
                } else {
                    parseLooseDateMs(raw)
                }
            }
        }
        if (effectiveMs > 0L) {
            val zoned = Instant.ofEpochMilli(effectiveMs).atZone(zoneId)
            val yr = zoned.year.takeIf { it in 2008..2100 }
            val datePart = "%04d/%02d/%02d".format(Locale.US, zoned.year, zoned.monthValue, zoned.dayOfMonth)
            val timePart = if (item.hasExactTime && item.releaseTimeMs > 0L) {
                "%02d:%02d".format(Locale.US, zoned.hour, zoned.minute)
            } else {
                ""
            }
            return ResolvedReleaseDate(
                dateText = datePart,
                timeText = timePart,
                year = if (item.isDateReliableForYearFilter) yr else null
            )
        }
        return ResolvedReleaseDate("", "", null)
    }

    /** Returns strictly LTR ASCII date (`yyyy/MM/dd`) and time (`HH:mm`) parts. */
    fun formatReleaseDateParts(item: AppVersionHistoryItem): Pair<String, String> {
        val resolved = resolveReleaseDate(item)
        return resolved.dateText to resolved.timeText
    }

    /** Formats a version's release date using consistent ASCII digits. */
    fun formatReleaseDate(item: AppVersionHistoryItem, locale: Locale): String {
        val resolved = resolveReleaseDate(item)
        return resolved.dateText
    }

    /** Formats a version's minimum supported Android OS version (e.g. `Android 8.0+`). */
    fun formatMinSdkLabel(minSdk: Int): String = when (minSdk) {
        in 1..13 -> "Android 2.x+"
        14, 15 -> "Android 4.0+"
        16 -> "Android 4.1+"
        17 -> "Android 4.2+"
        18 -> "Android 4.3+"
        19, 20 -> "Android 4.4+"
        21 -> "Android 5.0+"
        22 -> "Android 5.1+"
        23 -> "Android 6.0+"
        24 -> "Android 7.0+"
        25 -> "Android 7.1+"
        26 -> "Android 8.0+"
        27 -> "Android 8.1+"
        28 -> "Android 9+"
        29 -> "Android 10+"
        30 -> "Android 11+"
        31 -> "Android 12+"
        32 -> "Android 12L+"
        33 -> "Android 13+"
        34 -> "Android 14+"
        35 -> "Android 15+"
        36 -> "Android 16+"
        else -> if (minSdk > 36) "API $minSdk+" else ""
    }

    /** Formats ABI metadata into concise `64-bit`, `32-bit`, or `32/64-bit` labels. */
    fun formatBitArchitecture(abiTag: String): String {
        val lower = abiTag.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return ""
        if (lower.contains("universal") || lower.contains("noarch")) return "32/64-bit"
        val has64 = lower.contains("arm64") || lower.contains("x86_64") || lower.contains("64-bit")
        val has32 = lower.contains("armeabi") ||
            lower.contains("mips") ||
            lower.contains("32-bit") ||
            X86_32_REGEX.containsMatchIn(lower)
        return when {
            has64 && has32 -> "32/64-bit"
            has64 -> "64-bit"
            has32 -> "32-bit"
            else -> ""
        }
    }

    /** Returns true when metadata explicitly indicates a 32-bit-only native binary. */
    fun is32BitOnly(abiTag: String): Boolean = formatBitArchitecture(abiTag) == "32-bit"

    /**
     * Evaluates whether a historical build is compatible with the current device using
     * available mirror metadata (`minSdk`, `abiTag`, and release year on Android 14+).
     */
    fun evaluateDeviceCompatibility(
        item: AppVersionHistoryItem,
        resolvedYear: Int? = resolveReleaseDate(item).year,
        deviceSdkInt: Int = Build.VERSION.SDK_INT,
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS ?: emptyArray(),
        supported32BitAbis: Array<String> = Build.SUPPORTED_32_BIT_ABIS ?: emptyArray(),
        supported64BitAbis: Array<String> = Build.SUPPORTED_64_BIT_ABIS ?: emptyArray()
    ): VersionCompatibilityStatus {
        // 1. App explicitly requires a newer Android OS than this device runs.
        if (item.minSdk > 0 && item.minSdk > deviceSdkInt) {
            return VersionCompatibilityStatus.INCOMPATIBLE_ANDROID_VERSION
        }

        // 2. App explicitly lists native CPU architectures with zero overlap on this device.
        val rawAbi = item.abiTag.trim().lowercase(Locale.US)
        if (rawAbi.isNotEmpty() && !rawAbi.contains("universal") && !rawAbi.contains("noarch")) {
            val deviceAbis = supportedAbis.map { it.trim().lowercase(Locale.US) }.toSet()
            val listedExplicitAbis = buildSet {
                if (rawAbi.contains("arm64-v8a") || rawAbi.contains("arm64")) add("arm64-v8a")
                if (rawAbi.contains("armeabi-v7a")) add("armeabi-v7a")
                if (ARMEABI_32_REGEX.containsMatchIn(rawAbi)) add("armeabi")
                if (rawAbi.contains("x86_64")) add("x86_64")
                if (X86_32_REGEX.containsMatchIn(rawAbi)) add("x86")
                if (rawAbi.contains("mips64")) add("mips64")
                if (MIPS_32_REGEX.containsMatchIn(rawAbi)) add("mips")
            }
            if (listedExplicitAbis.isNotEmpty() && deviceAbis.isNotEmpty()) {
                val hasOverlap = listedExplicitAbis.any { abi ->
                    abi in deviceAbis || (abi == "armeabi" && "armeabi-v7a" in deviceAbis)
                }
                if (!hasOverlap) {
                    return VersionCompatibilityStatus.INCOMPATIBLE_ABI
                }
            } else {
                val bitLabel = formatBitArchitecture(rawAbi)
                if (bitLabel == "32-bit" && supported32BitAbis.isEmpty()) {
                    return VersionCompatibilityStatus.INCOMPATIBLE_ABI
                }
                if (bitLabel == "64-bit" && supported64BitAbis.isEmpty()) {
                    return VersionCompatibilityStatus.INCOMPATIBLE_ABI
                }
            }
        }

        // 3. Android 14+ (API 34+) blocks apps targeting below Android 6.0 (API 23);
        //    on 64-bit-only devices, pre-2016 builds are also 32-bit-only and cannot install.
        val isLegacyReleaseYear = resolvedYear != null && resolvedYear in 2008..2015
        val isUndatedLegacySdk = resolvedYear == null && item.minSdk in 1..19
        if (deviceSdkInt >= 34 && (isLegacyReleaseYear || isUndatedLegacySdk)) {
            return if (supported32BitAbis.isEmpty()) {
                VersionCompatibilityStatus.INCOMPATIBLE_ABI
            } else {
                VersionCompatibilityStatus.LIKELY_TOO_OLD_FOR_DEVICE
            }
        }

        return VersionCompatibilityStatus.COMPATIBLE
    }

    private fun normalizeVersionKey(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V").trim()
        return trimmed.lowercase(Locale.ROOT)
    }

    private fun extractNumericSegments(raw: String): List<Long> {
        val base = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (base.isEmpty()) return emptyList()
        return DIGITS_REGEX.findAll(base).mapNotNull { it.value.toLongOrNull() }.toList()
    }

    private fun isPreRelease(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        return lower.contains("-alpha") ||
            lower.contains("-beta") ||
            lower.contains("-rc") ||
            lower.contains("alpha") ||
            lower.contains("beta") ||
            lower.contains("preview")
    }

    internal fun compareVersionNames(a: String, b: String): Int {
        val segA = extractNumericSegments(a)
        val segB = extractNumericSegments(b)
        if (segA.isEmpty() || segB.isEmpty()) return 0
        val maxLen = maxOf(segA.size, segB.size)
        for (i in 0 until maxLen) {
            val va = segA.getOrElse(i) { 0L }
            val vb = segB.getOrElse(i) { 0L }
            if (va != vb) return va.compareTo(vb)
        }
        val preA = isPreRelease(a)
        val preB = isPreRelease(b)
        if (preA != preB) return if (preA) -1 else 1
        return 0
    }

    private fun applySanityFilters(
        items: List<AppVersionHistoryItem>,
        liveApp: AppInfo,
        installedVersionName: String?
    ): List<AppVersionHistoryItem> {
        if (items.isEmpty()) return emptyList()

        val validMajors = items.mapNotNull { extractNumericSegments(it.versionName).firstOrNull() }
            .filter { it in 1L..99_999L }
            .sorted()
        val medianMajor = validMajors.getOrNull(validMajors.size / 2) ?: 0L
        val referenceMajor = extractNumericSegments(liveApp.versionName).firstOrNull()
            ?: installedVersionName?.let { extractNumericSegments(it).firstOrNull() }
            ?: medianMajor

        val positiveSizes = items.mapNotNull { it.sizeBytes.takeIf { s -> s > 0L } }.sorted()
        val medianSize = positiveSizes.getOrNull(positiveSizes.size / 2) ?: 0L
        val referenceSize = when {
            liveApp.sizeBytes >= 10L * 1024L * 1024L -> liveApp.sizeBytes
            medianSize >= 10L * 1024L * 1024L -> medianSize
            else -> 0L
        }

        return items.filter { item ->
            val major = extractNumericSegments(item.versionName).firstOrNull()
            if (major != null && referenceMajor in 1L..99L) {
                val maxReasonable = maxOf(referenceMajor * 3L, referenceMajor + 25L)
                if (major >= 500L || major > maxReasonable) {
                    return@filter false
                }
            }
            if (referenceSize >= 10L * 1024L * 1024L && item.sizeBytes > 0L) {
                val stubCap = minOf(referenceSize / 20L, 2L * 1024L * 1024L)
                if (item.sizeBytes < stubCap) {
                    return@filter false
                }
            }
            true
        }
    }

    private fun deduplicateAndSort(raw: List<AppVersionHistoryItem>): List<AppVersionHistoryItem> {
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        val grouped = LinkedHashMap<String, AppVersionHistoryItem>()
        for (item in raw) {
            val key = normalizeVersionKey(item.versionName)
                .ifEmpty { "vc:${item.versionCode}" }
            val existing = grouped[key]
            if (existing == null || isBetterVariant(item, existing, primaryAbi)) {
                grouped[key] = item
            }
        }
        return grouped.values.sortedWith(
            Comparator { a, b ->
                val verCmp = compareVersionNames(b.versionName, a.versionName)
                if (verCmp != 0) return@Comparator verCmp
                if (a.versionCode > 0L && b.versionCode > 0L && a.versionCode != b.versionCode) {
                    return@Comparator b.versionCode.compareTo(a.versionCode)
                }
                b.releaseTimeMs.compareTo(a.releaseTimeMs)
            }
        )
    }

    private fun isBetterVariant(
        candidate: AppVersionHistoryItem,
        existing: AppVersionHistoryItem,
        primaryAbi: String
    ): Boolean {
        val candScore = itemQualityScore(candidate, primaryAbi)
        val existScore = itemQualityScore(existing, primaryAbi)
        if (candScore != existScore) return candScore > existScore
        if (candidate.versionCode != existing.versionCode) {
            return candidate.versionCode > existing.versionCode
        }
        if (candidate.sizeBytes != existing.sizeBytes) {
            return candidate.sizeBytes > existing.sizeBytes
        }
        return candidate.releaseTimeMs > existing.releaseTimeMs
    }

    private fun itemQualityScore(item: AppVersionHistoryItem, primaryAbi: String): Int {
        var score = 0
        if (primaryAbi.isNotBlank()) {
            val abiLower = item.abiTag.lowercase(Locale.ROOT)
            when {
                abiLower.contains(primaryAbi.lowercase(Locale.ROOT)) -> score += 100
                abiLower.isBlank() || abiLower.contains("universal") -> score += 70
            }
        }
        if (item.downloadUrl.isNotBlank()) score += 40
        if (item.isDateReliableForYearFilter && item.releaseTimeMs > 0L) score += 25
        if (item.hasExactTime) score += 5
        if (item.sizeBytes > 0L) score += 10
        if (item.versionCode > 0L) score += 10
        if (item.abiTag.isNotBlank()) score += 6
        if (item.minSdk > 0) score += 4
        if (item.sha256.isNotBlank()) score += 10
        if (item.fileExtension.equals("apk", ignoreCase = true)) score += 6
        return score
    }

    private fun extractYearFromMillis(ms: Long): Int? {
        if (ms <= 0L) return null
        val year = runCatching {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).year
        }.getOrNull() ?: return null
        return year.takeIf { it in 2008..2100 }
    }

    private fun extractYearFromItem(item: AppVersionHistoryItem): Int? =
        resolveReleaseDate(item.copy(isDateReliableForYearFilter = true)).year

    /**
     * Applies sanity filters, deduplicates per `(sourceLabel, normalizedVersionName)`
     * so each mirror keeps its own versions, sanitizes Aptoide re-upload date anomalies,
     * and sorts chronologically (newest release date first, with SemVer/versionCode tiebreakers).
     */
    private fun processAndAnnotateVersions(
        raw: List<AppVersionHistoryItem>,
        liveApp: AppInfo,
        installedVersionName: String?
    ): List<AppVersionHistoryItem> {
        val filtered = applySanityFilters(raw, liveApp, installedVersionName)
        if (filtered.isEmpty()) return emptyList()

        val perSource = deduplicatePerSource(filtered)
        val sanitized = sanitizeReuploadDates(perSource)
        return sortChronologically(sanitized)
    }

    /**
     * Collapses cross-mirror duplicates by normalized `versionName` for the `All` view,
     * preferring entries with reliable dates, primary ABI match, and direct download URLs.
     */
    fun collapseCrossMirrorDuplicates(items: List<AppVersionHistoryItem>): List<AppVersionHistoryItem> {
        if (items.size <= 1) return items
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        val grouped = LinkedHashMap<String, AppVersionHistoryItem>(items.size)
        for (item in items) {
            val key = normalizeVersionKey(item.versionName)
                .ifEmpty { "vc:${item.versionCode}" }
            val existing = grouped[key]
            if (existing == null || isBetterVariant(item, existing, primaryAbi)) {
                grouped[key] = item
            }
        }
        return sortChronologically(grouped.values.toList())
    }

    private fun deduplicatePerSource(raw: List<AppVersionHistoryItem>): List<AppVersionHistoryItem> {
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
        val grouped = LinkedHashMap<String, AppVersionHistoryItem>(raw.size)
        for (item in raw) {
            val verKey = normalizeVersionKey(item.versionName)
                .ifEmpty { "vc:${item.versionCode}" }
            val srcKey = item.sourceLabel.trim().lowercase(Locale.ROOT)
            val key = "$srcKey|$verKey"
            val existing = grouped[key]
            if (existing == null || isBetterVariant(item, existing, primaryAbi)) {
                grouped[key] = item
            }
        }
        return grouped.values.toList()
    }

    /**
     * Strips misleading mirror re-upload/re-scan timestamps (Aptoide, Uptodown, APKPure)
     * that are newer than strictly higher semantic versions with reliable older dates,
     * or legacy Android 4.x builds claiming recent years when newer builds require Android 6.0+.
     */
    private fun sanitizeReuploadDates(items: List<AppVersionHistoryItem>): List<AppVersionHistoryItem> {
        val bySemVer = items.sortedWith(
            Comparator { a, b ->
                val verCmp = compareVersionNames(b.versionName, a.versionName)
                if (verCmp != 0) return@Comparator verCmp
                b.versionCode.compareTo(a.versionCode)
            }
        )
        val out = ArrayList<AppVersionHistoryItem>(bySemVer.size)
        var minReliableTimeMs: Long? = null
        var refVersionForMinTime: String? = null
        var maxNewerMinSdk = 0

        for (item in bySemVer) {
            val year = extractYearFromItem(item)
            val itemTimeMs = item.releaseTimeMs.takeIf { it > 0L }
                ?: parseLooseDateMs(item.dateText).takeIf { it > 0L }
                ?: 0L
            val minMs = minReliableTimeMs
            val refVer = refVersionForMinTime
            val isMirrorEntry = item.mirrorSource == DownloadSourceId.APTOIDE ||
                item.mirrorSource == DownloadSourceId.UPTODOWN ||
                item.mirrorSource == DownloadSourceId.APKPURE
            val isStrictlyOlderSemVer = refVer != null &&
                compareVersionNames(item.versionName, refVer) < 0

            val isChronologyInversion = isMirrorEntry &&
                itemTimeMs > 0L &&
                minMs != null &&
                isStrictlyOlderSemVer &&
                itemTimeMs > minMs + 21L * 86_400_000L

            val isLegacySdkRecentYear = isMirrorEntry &&
                isStrictlyOlderSemVer &&
                item.minSdk in 1..19 &&
                maxNewerMinSdk >= 23 &&
                year != null &&
                year >= 2023

            if (isChronologyInversion || isLegacySdkRecentYear) {
                out += item.copy(
                    dateText = "",
                    releaseTimeMs = 0L,
                    hasExactTime = false,
                    releaseYear = null,
                    isDateReliableForYearFilter = false
                )
            } else {
                val resolved = resolveReleaseDate(item.copy(isDateReliableForYearFilter = true))
                out += item.copy(
                    dateText = resolved.dateText,
                    releaseYear = resolved.year,
                    isDateReliableForYearFilter = resolved.year != null
                )
                if (item.minSdk > maxNewerMinSdk) {
                    maxNewerMinSdk = item.minSdk
                }
                if (itemTimeMs > 0L && (minMs == null || itemTimeMs < minMs)) {
                    minReliableTimeMs = itemTimeMs
                    refVersionForMinTime = item.versionName
                }
            }
        }
        return out
    }

    /**
     * Sorts dated entries primarily by release timestamp descending (newest year/date at top),
     * breaking ties by semantic version and versionCode. Undated/sanitized entries are inserted
     * by semantic version relative to surrounding entries so they never float to the top.
     */
    private fun sortChronologically(items: List<AppVersionHistoryItem>): List<AppVersionHistoryItem> {
        if (items.size <= 1) return items
        val dated = items.filter { it.releaseTimeMs > 0L && it.isDateReliableForYearFilter }
            .sortedWith(
                Comparator { a, b ->
                    val timeCmp = b.releaseTimeMs.compareTo(a.releaseTimeMs)
                    if (timeCmp != 0) return@Comparator timeCmp
                    val verCmp = compareVersionNames(b.versionName, a.versionName)
                    if (verCmp != 0) return@Comparator verCmp
                    b.versionCode.compareTo(a.versionCode)
                }
            )
            .toMutableList()

        val undated = items.filter { !(it.releaseTimeMs > 0L && it.isDateReliableForYearFilter) }
            .sortedWith(
                Comparator { a, b ->
                    val verCmp = compareVersionNames(b.versionName, a.versionName)
                    if (verCmp != 0) return@Comparator verCmp
                    b.versionCode.compareTo(a.versionCode)
                }
            )

        if (dated.isEmpty()) return undated
        for (u in undated) {
            // Place after the last dated entry that has a higher or equal semantic version.
            var insertIdx = dated.size
            for (i in dated.indices) {
                if (compareVersionNames(u.versionName, dated[i].versionName) > 0 && i > 0) {
                    insertIdx = i
                    break
                }
            }
            dated.add(insertIdx, u)
        }
        return dated
    }

    private fun fetchApkPureApiVersions(pkg: String): List<AppVersionHistoryItem>? {
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "arm64-v8a"
        val primaryResult = fetchApkPureApiVersionsWithAbis(pkg, listOf(primaryAbi))
        if (!primaryResult.isNullOrEmpty()) return primaryResult
        val allAbis = Build.SUPPORTED_ABIS?.toList()?.takeIf { it.isNotEmpty() }
            ?: listOf("arm64-v8a", "armeabi-v7a")
        if (allAbis.size == 1 && allAbis[0] == primaryAbi) return primaryResult
        return fetchApkPureApiVersionsWithAbis(pkg, allAbis) ?: primaryResult
    }

    private fun fetchApkPureApiVersionsWithAbis(
        pkg: String,
        abis: List<String>
    ): List<AppVersionHistoryItem>? {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val abisJson = JSONArray().apply {
            abis.forEach { put(it) }
        }
        val deviceHeader = JSONObject().apply {
            put(
                "device_info",
                JSONObject().apply {
                    put("os_ver", Build.VERSION.SDK_INT.toString())
                    put("abis", abisJson)
                }
            )
        }.toString()

        val req = Request.Builder()
            .url("$APKPURE_HISTORY_URL?package_name=$encoded&hl=en")
            .header("User-Agent", APKPURE_UA)
            .header("Ual-Access-Businessid", "projecta")
            .header("Ual-Access-ProjectA", deviceHeader)
            .header("Accept", "application/json")
            .build()

        val root = try {
            NetworkModule.baseOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body.string().trim()
                if (!body.startsWith("{")) return null
                JSONObject(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } ?: return null

        val listArr = root.optJSONArray("version_list") ?: return emptyList()
        val out = ArrayList<AppVersionHistoryItem>(listArr.length())
        for (i in 0 until listArr.length()) {
            val node = listArr.optJSONObject(i) ?: continue
            val verName = node.optString("version_name").trim()
            if (verName.isBlank()) continue
            if (MOD_REJECT_TOKENS.any { verName.lowercase(Locale.ROOT).contains(it) }) continue

            val verCode = node.optString("version_code").trim().toLongOrNull()
                ?: node.optLong("version_code", 0L).coerceAtLeast(0L)
            val asset = node.optJSONObject("asset") ?: continue
            val url = asset.optString("url").trim()
            if (url.isBlank()) continue

            val sizeBytes = asset.optLong("size", 0L).coerceAtLeast(0L)
            val assetType = asset.optString("type").trim()
            val ext = if (assetType.equals("XAPK", ignoreCase = true) || url.contains("/XAPK/", true)) {
                "xapk"
            } else {
                "apk"
            }

            val rawDate = node.optString("update_date").trim()
                .ifBlank { node.optString("create_date").trim() }
            val timeMs = parseIsoTimestampMs(rawDate)
            val abisArr = node.optJSONArray("native_code")
            val abiTag = if (abisArr != null && abisArr.length() > 0) {
                (0 until abisArr.length())
                    .mapNotNull { abisArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
                    .joinToString(", ")
            } else {
                ""
            }

            out += AppVersionHistoryItem(
                versionName = verName,
                versionCode = verCode,
                dateText = rawDate.take(10),
                releaseTimeMs = timeMs,
                hasExactTime = timeMs > 0L,
                sizeBytes = sizeBytes,
                abiTag = abiTag,
                minSdk = node.optString("min_sdk_version").trim().toIntOrNull()
                    ?: node.optInt("min_sdk_version", 0),
                sourceLabel = DownloadSourceId.APKPURE.displayName,
                mirrorSource = DownloadSourceId.APKPURE,
                downloadUrl = url,
                fileExtension = ext
            )
        }
        return out
    }

    private data class AptoidePageResult(
        val items: List<AppVersionHistoryItem>,
        val hasMore: Boolean,
        val nextOffset: Int,
        val trustedSig: String?
    )

    private fun fetchAptoideVersionsPage(
        pkg: String,
        installedSigSha1: String?,
        offset: Int,
        includeMeta: Boolean
    ): AptoidePageResult? {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val out = ArrayList<AppVersionHistoryItem>()
        var anyResponse = false
        var rawListCount = 0
        var trustedRefSig: String? = installedSigSha1

        for (host in APTOIDE_HOSTS) {
            if (includeMeta) {
                // Fetch getMeta first to obtain the primary trusted signature and direct file.path.
                val metaUrl = "$host/api/7/app/getMeta?package_name=$encoded"
                val metaJson = fetchJson(metaUrl)
                if (metaJson != null) {
                    anyResponse = true
                    metaJson.optJSONObject("data")?.let { node ->
                        parseAptoideAppNode(node, pkg)?.let { parsed ->
                            if (trustedRefSig.isNullOrBlank() && parsed.signatureSha1.isNotBlank()) {
                                trustedRefSig = parsed.signatureSha1
                            }
                            out += parsed
                        }
                    }
                }
            }

            val listUrl = "$host/api/7/listAppVersions/package_name=$encoded/limit=$APTOIDE_PAGE_LIMIT/offset=$offset"
            val listJson = fetchJson(listUrl)
            if (listJson != null) {
                anyResponse = true
                val listArr = listJson.optJSONArray("list")
                    ?: listJson.optJSONObject("datalist")?.optJSONArray("list")
                if (listArr != null) {
                    rawListCount = listArr.length()
                    for (i in 0 until listArr.length()) {
                        val node = listArr.optJSONObject(i) ?: continue
                        parseAptoideAppNode(node, pkg)?.let { out += it }
                    }
                }
            }

            if (anyResponse) break
        }

        val verified = if (!trustedRefSig.isNullOrBlank()) {
            out.filter { it.signatureSha1.isBlank() || it.signatureSha1.equals(trustedRefSig, ignoreCase = true) }
        } else {
            out
        }
        return if (anyResponse) {
            AptoidePageResult(
                items = verified,
                hasMore = rawListCount >= APTOIDE_PAGE_LIMIT,
                nextOffset = offset + rawListCount.coerceAtLeast(APTOIDE_PAGE_LIMIT),
                trustedSig = trustedRefSig
            )
        } else {
            null
        }
    }

    private fun parseAptoideAppNode(node: JSONObject, expectedPkg: String): AppVersionHistoryItem? {
        val pkgName = node.optString("package").trim()
        if (pkgName.isNotEmpty() && !pkgName.equals(expectedPkg, ignoreCase = true)) return null
        val appName = node.optString("name").lowercase(Locale.ROOT)
        if (MOD_REJECT_TOKENS.any { appName.contains(it) }) return null

        val fileObj = node.optJSONObject("file") ?: return null
        val malwareRank = fileObj.optJSONObject("malware")?.optString("rank").orEmpty().trim()
        if (!malwareRank.equals("TRUSTED", ignoreCase = true)) return null

        val sigSha1 = normalizeHexSignature(fileObj.optJSONObject("signature")?.optString("sha1").orEmpty())
        val verName = fileObj.optString("vername").trim()
        if (verName.isBlank()) return null
        if (MOD_REJECT_TOKENS.any { verName.lowercase(Locale.ROOT).contains(it) }) return null

        val verCode = fileObj.optLong("vercode", 0L).coerceAtLeast(0L)
        val sizeBytes = fileObj.optLong("filesize", node.optLong("size", 0L)).coerceAtLeast(0L)
        val directPath = fileObj.optString("path").trim()
            .ifBlank { fileObj.optString("path_alt").trim() }
        val appId = node.optLong("id", 0L)
        if (directPath.isBlank() && appId <= 0L) return null

        // Prefer `modified` (actual build upload date) over `updated` (server re-scan date)
        // and `added` (initial store listing creation date).
        val rawTimestamp = node.optString("modified").trim()
            .ifBlank { node.optString("added").trim() }
            .ifBlank { node.optString("updated").trim() }
        val (timeMs, hasTime) = parseAptoideTimestamp(rawTimestamp)

        val hwObj = fileObj.optJSONObject("hardware")
        val cpusArr = hwObj?.optJSONArray("cpus")
        val abiTag = if (cpusArr != null && cpusArr.length() > 0) {
            (0 until cpusArr.length())
                .mapNotNull { cpusArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
                .joinToString(", ")
        } else {
            ""
        }

        return AppVersionHistoryItem(
            versionName = verName,
            versionCode = verCode,
            dateText = rawTimestamp.take(10),
            releaseTimeMs = timeMs,
            hasExactTime = hasTime,
            sizeBytes = sizeBytes,
            abiTag = abiTag,
            minSdk = hwObj?.optInt("sdk", 0) ?: 0,
            sourceLabel = DownloadSourceId.APTOIDE.displayName,
            mirrorSource = DownloadSourceId.APTOIDE,
            downloadUrl = directPath,
            pageUrl = if (directPath.isBlank() && appId > 0L) "$APTOIDE_APP_ID_PREFIX$appId" else "",
            signatureSha1 = sigSha1
        )
    }

    private fun normalizeHexSignature(raw: String): String =
        raw.replace(":", "").trim().lowercase(Locale.US)

    private fun getInstalledVersionName(context: Context, packageName: String): String? =
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            info.versionName?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private fun getInstalledSigningSha1(context: Context, packageName: String): String? =
        runCatching {
            val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo ?: return@runCatching null
                val signers = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                signers?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return@runCatching null

            val digest = MessageDigest.getInstance("SHA-1").digest(sigBytes)
            digest.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
        }.getOrNull()

    private fun fetchUptodownVersions(pkg: String): List<AppVersionHistoryItem>? {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val searchHtml = fetchHtml(
            "https://en.uptodown.com/android/search/$encoded",
            referer = "https://en.uptodown.com/"
        ) ?: return null
        if (searchHtml.contains("data-list-name=\"empty-search\"", ignoreCase = true)) return emptyList()
        val appPageUrl = Regex("""https://[a-z0-9-]+\.en\.uptodown\.com/android""", RegexOption.IGNORE_CASE)
            .find(searchHtml)?.value ?: return emptyList()
        val versionsHtml = fetchHtml("$appPageUrl/versions", referer = appPageUrl) ?: return emptyList()
        val itemRegex = Regex(
            """data-url=["'](https://[a-z0-9-]+\.en\.uptodown\.com/android/download/\d+)["'][\s\S]{0,600}?class=["']version["'][^>]*>([^<]+)<""",
            RegexOption.IGNORE_CASE
        )
        val dateRegex = Regex("""class=["']date["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        val out = ArrayList<AppVersionHistoryItem>()
        for (match in itemRegex.findAll(versionsHtml).take(20)) {
            val pageUrl = match.groupValues[1].trim()
            val versionName = match.groupValues[2].trim()
            if (pageUrl.isBlank() || versionName.isBlank()) continue
            val tailWindow = versionsHtml.substring(
                match.range.last.coerceAtMost(versionsHtml.length),
                (match.range.last + 360).coerceAtMost(versionsHtml.length)
            )
            val dateText = dateRegex.find(tailWindow)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val parsedMs = parseLooseDateMs(dateText)
            out += AppVersionHistoryItem(
                versionName = versionName,
                versionCode = 0L,
                dateText = dateText,
                releaseTimeMs = parsedMs,
                hasExactTime = false,
                sizeBytes = 0L,
                abiTag = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                minSdk = 0,
                sourceLabel = DownloadSourceId.UPTODOWN.displayName,
                mirrorSource = DownloadSourceId.UPTODOWN,
                downloadUrl = "",
                pageUrl = pageUrl
            )
        }
        return out
    }

    private fun parseIsoTimestampMs(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty()) return 0L
        return runCatching { OffsetDateTime.parse(clean).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(clean).toEpochMilli() }
            .getOrDefault(0L)
    }

    private fun parseAptoideTimestamp(raw: String): Pair<Long, Boolean> {
        val clean = raw.trim()
        if (clean.isEmpty()) return 0L to false
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss" to true,
            "yyyy-MM-dd'T'HH:mm:ss" to true,
            "yyyy-MM-dd" to false
        )
        for ((pattern, hasTime) in patterns) {
            val ms = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(clean)?.time ?: 0L
            }.getOrDefault(0L)
            if (ms > 0L) return ms to hasTime
        }
        return 0L to false
    }

    private fun parseLooseDateMs(raw: String): Long {
        val clean = raw.trim()
        if (clean.isEmpty()) return 0L
        val patterns = listOf(
            "MMM d, yyyy",
            "MMM dd, yyyy",
            "MMMM d, yyyy",
            "d MMM yyyy",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            val ms = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(clean)?.time ?: 0L
            }.getOrDefault(0L)
            if (ms > 0L) return ms
        }
        return 0L
    }

    private fun fetchJson(url: String): JSONObject? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", CHROME_UA)
                .header("Accept", "application/json")
                .build()
            NetworkModule.baseOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body.string().trim()
                if (!text.startsWith("{")) return null
                JSONObject(text)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun fetchHtml(url: String, referer: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", CHROME_UA)
                .header("Referer", referer)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            NetworkModule.baseOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }
}
