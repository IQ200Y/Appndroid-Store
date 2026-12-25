package com.ios27.appstore.data.settings

import android.content.Context
import android.os.Build
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.OkHttpPlayHttpClient
import com.ios27.appstore.data.remote.play.PlayClientProvider
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import com.google.gson.JsonParser

/**
 * On-demand concurrent mirror latency and package availability prober.
 *
 * Probes all 4 real [DownloadSourceId] mirrors (`GOOGLE_PLAY`, `APKPURE`, `APTOIDE`, `FDROID`)
 * concurrently on [Dispatchers.IO] with a 3,500ms timeout per mirror. Never runs automatically
 * in the background — only triggered explicitly when the user opens or refreshes the Mirror Picker.
 */
object MirrorPingService {

    internal const val PER_MIRROR_TIMEOUT_MS = 6_500L
    internal const val SLOW_THRESHOLD_MS = 801
    internal const val PROBE_CACHE_TTL_MS = 60_000L

    private data class CachedProbeEntry(
        val results: Map<DownloadSourceId, MirrorProbeResult>,
        val cachedAtMs: Long
    )

    private val probeCache = ConcurrentHashMap<String, CachedProbeEntry>()

    fun getCachedProbeResults(packageName: String): Map<DownloadSourceId, MirrorProbeResult>? {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return null
        val entry = probeCache[cleanPkg] ?: return null
        if (System.currentTimeMillis() - entry.cachedAtMs > PROBE_CACHE_TTL_MS) {
            probeCache.remove(cleanPkg, entry)
            return null
        }
        return entry.results
    }

    /** Clears a cached probe entry when a mirror previously marked Unavailable is actively selected/used. */
    fun invalidateCachedUnavailable(packageName: String, source: DownloadSourceId) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return
        val entry = probeCache[cleanPkg] ?: return
        if (entry.results[source]?.reachable == false) {
            probeCache.remove(cleanPkg, entry)
        }
    }

    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36"
    private const val APTOIDE_UA =
        "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Pro Build/UQ1A.240205.004)"
    private const val STORE_UA = "iOS27AppStore/1.0 (Android)"

    private const val DEFAULT_PLAY_STOREFRONT_BASE = "https://play.google.com/store/apps/details"
    private const val DEFAULT_APKPURE_BASE = "https://d.apkpure.net"
    private const val DEFAULT_UPTODOWN_SEARCH_BASE = "https://en.uptodown.com/android/search?query="
    private const val DEFAULT_APKCOMBO_DOWNLOADER_BASE = "https://apkcombo.com/downloader?package="
    private const val DEFAULT_APTOIDE_GETMETA_BASE =
        "https://ws75.aptoide.com/api/7/app/getMeta?package_name="
    private const val DEFAULT_APTOIDE_CACHE_GETMETA_BASE =
        "https://ws75-cache.aptoide.com/api/7/app/getMeta?package_name="
    private const val DEFAULT_APTOIDE_SEARCH_BASE =
        "https://ws75.aptoide.com/api/7/apps/search?query="
    private val DEFAULT_FDROID_API_BASES = listOf(
        "https://f-droid.org/api/v1/packages/" to "HTTP 200"
    )
    private const val DEFAULT_IZZYONDROID_API_BASE =
        "https://apt.izzysoft.de/fdroid/api/v1/packages/"
    private const val DEFAULT_APKMIRROR_BASE = "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s="
    private val UPTODOWN_APP_LINK_REGEX =
        Regex("""https://[a-z0-9-]+\.en\.uptodown\.com/android""", RegexOption.IGNORE_CASE)
    private val UPTODOWN_EXCLUDED_SLUGS = setOf(
        "uptodown-android",
        "uptodown-app-store",
        "www",
        "en",
        "dw",
        "img",
        "static"
    )
    private val APKMIRROR_RELEASE_LINK_REGEX =
        Regex("""href=["'](/apk/[^"']+-android-apk-download/)["']""", RegexOption.IGNORE_CASE)

    private val probeClient: OkHttpClient by lazy {
        NetworkModule.fastOkHttpClient.newBuilder()
            .connectTimeout(PER_MIRROR_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PER_MIRROR_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(PER_MIRROR_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PER_MIRROR_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .build()
    }

    internal data class ProbeConfig(
        val httpClient: OkHttpClient,
        val playDetailsProber: (suspend (String) -> MirrorProbeResult?)? = null,
        val playStorefrontBaseUrl: String = DEFAULT_PLAY_STOREFRONT_BASE,
        val apkPureBaseUrl: String = DEFAULT_APKPURE_BASE,
        val uptodownSearchBaseUrl: String = DEFAULT_UPTODOWN_SEARCH_BASE,
        val apkComboBaseUrl: String = DEFAULT_APKCOMBO_DOWNLOADER_BASE,
        val aptoideGetMetaBaseUrl: String = DEFAULT_APTOIDE_GETMETA_BASE,
        val aptoideCacheGetMetaBaseUrl: String? = null,
        val aptoideSearchBaseUrl: String? = null,
        val fdroidApiBases: List<Pair<String, String>> = DEFAULT_FDROID_API_BASES,
        val izzyOnDroidApiBase: String = DEFAULT_IZZYONDROID_API_BASE,
        val apkMirrorBaseUrl: String = DEFAULT_APKMIRROR_BASE,
        val timeoutMs: Long = PER_MIRROR_TIMEOUT_MS
    )

    suspend fun probeMirrorsForApp(
        context: Context,
        packageName: String,
        forceRefresh: Boolean = false
    ): Map<DownloadSourceId, MirrorProbeResult> = withContext(Dispatchers.IO) {
        val cleanPkg = packageName.trim()
        if (!forceRefresh) {
            getCachedProbeResults(cleanPkg)?.let { return@withContext it }
        }
        val appContext = context.applicationContext
        val config = ProbeConfig(
            httpClient = probeClient,
            playDetailsProber = { pkg -> probePlayApis(appContext, pkg) },
            aptoideCacheGetMetaBaseUrl = DEFAULT_APTOIDE_CACHE_GETMETA_BASE,
            aptoideSearchBaseUrl = DEFAULT_APTOIDE_SEARCH_BASE
        )
        val results = probeMirrorsWithConfig(cleanPkg, config)
        if (cleanPkg.isNotEmpty()) {
            probeCache[cleanPkg] = CachedProbeEntry(results, System.currentTimeMillis())
        }
        results
    }

    internal suspend fun probeMirrorsWithConfig(
        packageName: String,
        config: ProbeConfig
    ): Map<DownloadSourceId, MirrorProbeResult> = withContext(Dispatchers.IO) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) {
            return@withContext DownloadSourceId.entries.associateWith { source ->
                unavailableResult(source, "Invalid package")
            }
        }

        coroutineScope {
            DownloadSourceId.entries.map { source ->
                async {
                    val result = try {
                        withTimeoutOrNull(config.timeoutMs) {
                            when (source) {
                                DownloadSourceId.GOOGLE_PLAY -> probeGooglePlay(cleanPkg, config)
                                DownloadSourceId.APKPURE -> probeApkPure(cleanPkg, config)
                                DownloadSourceId.UPTODOWN -> probeUptodown(cleanPkg, config)
                                DownloadSourceId.APKCOMBO -> probeApkCombo(cleanPkg, config)
                                DownloadSourceId.APTOIDE -> probeAptoide(cleanPkg, config)
                                DownloadSourceId.FDROID -> probeFdroid(cleanPkg, config)
                                DownloadSourceId.IZZYONDROID -> probeIzzyOnDroid(cleanPkg, config)
                                DownloadSourceId.APKMIRROR -> probeApkMirror(cleanPkg, config)
                            }
                        } ?: unavailableResult(source, "Timed out")
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        unavailableResult(source, t.message?.take(48) ?: t::class.java.simpleName)
                    }
                    source to result
                }
            }.awaitAll().toMap()
        }
    }

    private suspend fun probeGooglePlay(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val storefrontUrl = "${config.playStorefrontBaseUrl}?id=$packageName&hl=en&gl=US"
        val storefrontOutcome = runCatching {
            val started = System.currentTimeMillis()
            val headReq = Request.Builder()
                .url(storefrontUrl)
                .head()
                .header("User-Agent", CHROME_UA)
                .build()
            val headResult = config.httpClient.executeCancellable(headReq) { resp ->
                val ping = elapsedMs(started)
                when {
                    resp.code in 200..399 ->
                        reachableResult(DownloadSourceId.GOOGLE_PLAY, ping, "HTTP ${resp.code}")
                    resp.code == 405 -> null
                    else -> unavailableResult(DownloadSourceId.GOOGLE_PLAY, "HTTP ${resp.code}")
                }
            }
            if (headResult != null) {
                headResult
            } else {
                val rangeStarted = System.currentTimeMillis()
                val getReq = Request.Builder()
                    .url(storefrontUrl)
                    .get()
                    .header("User-Agent", CHROME_UA)
                    .header("Range", "bytes=0-0")
                    .build()
                config.httpClient.executeCancellable(getReq) { resp ->
                    val ping = elapsedMs(rangeStarted)
                    if (resp.code in 200..399) {
                        reachableResult(DownloadSourceId.GOOGLE_PLAY, ping, "HTTP ${resp.code}")
                    } else {
                        unavailableResult(DownloadSourceId.GOOGLE_PLAY, "HTTP ${resp.code}")
                    }
                }
            }
        }.onFailure { if (it is CancellationException) throw it }

        val directResult = storefrontOutcome.getOrNull()
        if (directResult != null && directResult.reachable) {
            return directResult
        }

        config.playDetailsProber?.let { apiProber ->
            val apiResult = runCatching { apiProber(packageName) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (apiResult != null) return apiResult
        }

        return directResult ?: throw (storefrontOutcome.exceptionOrNull()
            ?: IOException("Play storefront unavailable"))
    }

    private suspend fun probePlayApis(
        context: Context,
        packageName: String
    ): MirrorProbeResult? {
        // 1) Authenticated Play session
        val signedSession = runCatching {
            GooglePlayAuthManager.refreshSessionIfNeeded(context, force = false).getOrNull()
                ?: GooglePlayAuthManager.currentAuthenticatedSession(context)
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()

        if (signedSession != null) {
            val started = System.currentTimeMillis()
            val ok = runCatching {
                val client = PlayClient(
                    engine = OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient),
                    sessions = PlaySessions { signedSession }
                )
                val app = client.apps.details(packageName, ItemFields.of(AppField.VERSION))
                app.packageName.isNotBlank() || app.versionCode > 0L
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
            if (ok) {
                return reachableResult(
                    DownloadSourceId.GOOGLE_PLAY,
                    elapsedMs(started),
                    "Session verified"
                )
            }
        }

        // 2) Anonymous PlayClientProvider
        val anonStarted = System.currentTimeMillis()
        val anonOk = runCatching {
            val manager = PlayClientProvider.get(context)
            manager.withRetry { client ->
                val app = client.apps.details(packageName, ItemFields.of(AppField.VERSION))
                app.packageName.isNotBlank() || app.versionCode > 0L
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
        if (anonOk) {
            return reachableResult(
                DownloadSourceId.GOOGLE_PLAY,
                elapsedMs(anonStarted),
                "Anonymous verified"
            )
        }
        return null
    }

    private suspend fun probeApkPure(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val base = config.apkPureBaseUrl.trimEnd('/')
        val kinds = listOf("APK", "XAPK")
        var lastFailure: MirrorProbeResult? = null
        for (kind in kinds) {
            val url = "$base/b/$kind/$packageName?version=latest"
            val started = System.currentTimeMillis()
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", CHROME_UA)
                .header("Referer", "https://apkpure.com/")
                .build()
            val headOutcome = config.httpClient.executeCancellable(headReq) { resp ->
                val ping = elapsedMs(started)
                when {
                    isValidApkPureProbeResponse(
                        code = resp.code,
                        contentType = resp.header("Content-Type"),
                        location = resp.header("Location")
                    ) -> reachableResult(DownloadSourceId.APKPURE, ping, "$kind HTTP ${resp.code}")
                    resp.code in 200..399 ->
                        unavailableResult(DownloadSourceId.APKPURE, "Non-binary HTTP ${resp.code}")
                    resp.code == 405 -> null
                    resp.code == 404 && kind == "APK" -> SENTINEL_TRY_NEXT_KIND
                    else -> unavailableResult(DownloadSourceId.APKPURE, "HTTP ${resp.code}")
                }
            }
            if (headOutcome === SENTINEL_TRY_NEXT_KIND) continue
            if (headOutcome != null) {
                if (headOutcome.reachable) return headOutcome
                lastFailure = headOutcome
                break
            }

            // HEAD returned 405 — fall back to 1-byte Range GET on the same endpoint.
            val getReq = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", CHROME_UA)
                .header("Referer", "https://apkpure.com/")
                .header("Range", "bytes=0-0")
                .build()
            val getOutcome = config.httpClient.executeCancellable(getReq) { resp ->
                val ping = elapsedMs(started)
                when {
                    isValidApkPureProbeResponse(
                        code = resp.code,
                        contentType = resp.header("Content-Type"),
                        location = resp.header("Location")
                    ) -> reachableResult(DownloadSourceId.APKPURE, ping, "$kind HTTP ${resp.code}")
                    resp.code in 200..399 ->
                        unavailableResult(DownloadSourceId.APKPURE, "Non-binary HTTP ${resp.code}")
                    resp.code == 404 && kind == "APK" -> SENTINEL_TRY_NEXT_KIND
                    else -> unavailableResult(DownloadSourceId.APKPURE, "HTTP ${resp.code}")
                }
            }
            if (getOutcome === SENTINEL_TRY_NEXT_KIND) continue
            if (getOutcome.reachable) return getOutcome
            lastFailure = getOutcome
            break
        }

        // Fast CDN shortcut failed: check Versions cache or lightweight APKPure API before
        // reporting Unavailable (handles apps like Canva that serve via APKPure's version API).
        if (base == DEFAULT_APKPURE_BASE) {
            val fallbackStarted = System.currentTimeMillis()
            val availableViaApi = runCatching {
                com.ios27.appstore.data.repos.AppVersionHistoryRepository
                    .probeApkPureApiAvailable(packageName)
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
            if (availableViaApi) {
                return reachableResult(
                    DownloadSourceId.APKPURE,
                    elapsedMs(fallbackStarted),
                    "APKPure API"
                )
            }
        }
        return lastFailure ?: unavailableResult(DownloadSourceId.APKPURE, "HTTP 404")
    }

    private suspend fun probeAptoide(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val primaryResult = runCatching {
            probeAptoideGetMeta("${config.aptoideGetMetaBaseUrl}$packageName", config)
        }.onFailure { if (it is CancellationException) throw it }

        val primary = primaryResult.getOrNull()
        if (primary != null && primary.reachable) return primary

        val cacheBase = config.aptoideCacheGetMetaBaseUrl
        var bestFailure = primary
        if (cacheBase != null && (primary == null || primary.detail != "HTTP 404")) {
            val cacheResult = runCatching {
                probeAptoideGetMeta("$cacheBase$packageName", config)
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (cacheResult != null && cacheResult.reachable) return cacheResult
            if (cacheResult != null) bestFailure = cacheResult
        }

        val searchBase = config.aptoideSearchBaseUrl
        if (searchBase != null) {
            val encoded = java.net.URLEncoder.encode(packageName, "UTF-8")
            val searchUrl = "$searchBase$encoded&limit=3"
            val searchResult = runCatching {
                probeAptoideSearch(packageName, searchUrl, config)
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (searchResult != null && searchResult.reachable) return searchResult
        }

        return bestFailure ?: throw (primaryResult.exceptionOrNull() ?: IOException("Aptoide unavailable"))
    }

    private suspend fun probeAptoideGetMeta(
        url: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val started = System.currentTimeMillis()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", APTOIDE_UA)
            .header("Accept", "application/json")
            .build()
        return config.httpClient.executeCancellable(req) { resp ->
            val ping = elapsedMs(started)
            if (!resp.isSuccessful) {
                return@executeCancellable unavailableResult(DownloadSourceId.APTOIDE, "HTTP ${resp.code}")
            }
            val bodyText = resp.body.string()
            if (bodyText.isBlank()) {
                return@executeCancellable unavailableResult(DownloadSourceId.APTOIDE, "Empty response")
            }
            val parsedPath = runCatching {
                val root = JsonParser.parseString(bodyText).asJsonObject
                val file = root.getAsJsonObject("nodes")
                    ?.getAsJsonObject("meta")
                    ?.getAsJsonObject("data")
                    ?.getAsJsonObject("file")
                    ?: root.getAsJsonObject("data")?.getAsJsonObject("file")
                val primary = file?.get("path")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                primary ?: file?.get("path_alt")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (parsedPath != null) {
                reachableResult(DownloadSourceId.APTOIDE, ping, "HTTP ${resp.code}")
            } else {
                unavailableResult(DownloadSourceId.APTOIDE, "No APK path")
            }
        }
    }

    private suspend fun probeAptoideSearch(
        packageName: String,
        url: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val started = System.currentTimeMillis()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", APTOIDE_UA)
            .header("Accept", "application/json")
            .build()
        return config.httpClient.executeCancellable(req) { resp ->
            val ping = elapsedMs(started)
            if (!resp.isSuccessful) {
                return@executeCancellable unavailableResult(DownloadSourceId.APTOIDE, "HTTP ${resp.code}")
            }
            val bodyText = resp.body.string()
            if (bodyText.isBlank()) {
                return@executeCancellable unavailableResult(DownloadSourceId.APTOIDE, "Empty response")
            }
            val matched = runCatching {
                val list = JsonParser.parseString(bodyText).asJsonObject
                    .getAsJsonObject("datalist")
                    ?.getAsJsonArray("list")
                    ?: return@runCatching false
                (0 until list.size()).any { i ->
                    val item = list[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: return@any false
                    val pkgEl = item.get("package")
                    val pkgMatch = pkgEl != null && !pkgEl.isJsonNull && pkgEl.isJsonPrimitive &&
                        pkgEl.asString.equals(packageName, ignoreCase = true)
                    if (!pkgMatch) return@any false
                    val file = item.getAsJsonObject("file") ?: return@any false
                    val primary = file.get("path")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                        ?.asString?.isNotBlank() == true
                    val alt = file.get("path_alt")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                        ?.asString?.isNotBlank() == true
                    primary || alt
                }
            }.getOrDefault(false)
            if (matched) {
                reachableResult(DownloadSourceId.APTOIDE, ping, "Search HTTP ${resp.code}")
            } else {
                unavailableResult(DownloadSourceId.APTOIDE, "Not found")
            }
        }
    }

    private suspend fun probeFdroid(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val bases = config.fdroidApiBases
        if (bases.isEmpty()) return unavailableResult(DownloadSourceId.FDROID, "No F-Droid endpoint")
        for ((index, entry) in bases.withIndex()) {
            val (apiBase, okLabel) = entry
            val url = "${apiBase.trimEnd('/')}/$packageName"
            val started = System.currentTimeMillis()
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", STORE_UA)
                .build()
            val headResult = config.httpClient.executeCancellable(headReq) { resp ->
                val ping = elapsedMs(started)
                when {
                    resp.code == 200 -> reachableResult(DownloadSourceId.FDROID, ping, okLabel)
                    resp.code == 405 -> null
                    resp.code == 404 && index < bases.lastIndex -> SENTINEL_TRY_NEXT_KIND
                    else -> unavailableResult(DownloadSourceId.FDROID, "HTTP ${resp.code}")
                }
            }
            if (headResult === SENTINEL_TRY_NEXT_KIND) continue
            if (headResult != null) return headResult

            // HEAD returned 405 — fall back to 1-byte Range GET and close without reading body.
            val rangeStarted = System.currentTimeMillis()
            val getReq = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", STORE_UA)
                .header("Range", "bytes=0-0")
                .build()
            val getResult = config.httpClient.executeCancellable(getReq) { resp ->
                val ping = elapsedMs(rangeStarted)
                when {
                    resp.code in 200..299 -> reachableResult(DownloadSourceId.FDROID, ping, okLabel)
                    resp.code == 404 && index < bases.lastIndex -> SENTINEL_TRY_NEXT_KIND
                    else -> unavailableResult(DownloadSourceId.FDROID, "HTTP ${resp.code}")
                }
            }
            if (getResult === SENTINEL_TRY_NEXT_KIND) continue
            return getResult
        }
        return unavailableResult(DownloadSourceId.FDROID, "HTTP 404")
    }

    private suspend fun probeIzzyOnDroid(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult = probeSimpleEndpoint(
        source = DownloadSourceId.IZZYONDROID,
        url = "${config.izzyOnDroidApiBase.trimEnd('/')}/$packageName",
        userAgent = STORE_UA,
        okDetail = "HTTP 200",
        config = config
    )

    private suspend fun probeUptodown(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val encoded = java.net.URLEncoder.encode(packageName, "UTF-8")
        val base = config.uptodownSearchBaseUrl
        val url = if (base.contains("?")) "$base$encoded" else "${base.trimEnd('/')}/$encoded"
        val started = System.currentTimeMillis()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "https://en.uptodown.com/android")
            .build()
        val searchResult = config.httpClient.executeCancellable(req) { resp ->
            when {
                resp.code in 300..399 -> resp.header("Location")?.trim()
                resp.code !in 200..299 -> null
                else -> {
                    val body = resp.body.string()
                    if (body.contains("data-list-name=\"empty-search\"", ignoreCase = true)) {
                        null
                    } else {
                        val searchIdx = body.indexOf("data-origin=\"search\"", ignoreCase = true)
                        val searchScope = if (searchIdx >= 0) body.substring(searchIdx) else body
                        UPTODOWN_APP_LINK_REGEX.findAll(searchScope)
                            .map { it.value }
                            .firstOrNull { link ->
                                val slug = link
                                    .removePrefix("https://")
                                    .substringBefore(".en.uptodown.com")
                                    .lowercase(java.util.Locale.ROOT)
                                slug !in UPTODOWN_EXCLUDED_SLUGS
                            }
                    }
                }
            }
        } ?: return unavailableResult(DownloadSourceId.UPTODOWN, "Not found")

        // Verify the resolved Uptodown app page matches the target packageName before trusting /download.
        var packageVerified = base != DEFAULT_UPTODOWN_SEARCH_BASE
        val appPageUrl = searchResult.removeSuffix("/download").trimEnd('/')
        if (!packageVerified) {
            val infoReq = Request.Builder()
                .url(appPageUrl)
                .get()
                .header("User-Agent", CHROME_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Referer", url)
                .build()
            packageVerified = runCatching {
                config.httpClient.executeCancellable(infoReq) { resp ->
                    if (resp.code !in 200..299) false
                    else resp.body.string().contains(packageName, ignoreCase = true)
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
        }

        // Verify the resolved Uptodown download page actually hosts a downloadable file
        // (not a Google-Play-only redirect like #gplay-button or #btn-inactive).
        var dlUrl = if (searchResult.endsWith("/download", ignoreCase = true)) {
            searchResult
        } else {
            "${searchResult.trimEnd('/')}/download"
        }
        var referer = searchResult
        for (hop in 0..2) {
            val dlReq = Request.Builder()
                .url(dlUrl)
                .get()
                .header("User-Agent", CHROME_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Referer", referer)
                .build()
            val hopOutcome = config.httpClient.executeCancellable(dlReq) { resp ->
                val ping = elapsedMs(started)
                when {
                    resp.code in 300..399 -> {
                        val loc = resp.header("Location")?.trim().orEmpty()
                        if (loc.startsWith("http", ignoreCase = true)) {
                            loc to null
                        } else {
                            null to unavailableResult(DownloadSourceId.UPTODOWN, "HTTP ${resp.code}")
                        }
                    }
                    resp.code !in 200..299 ->
                        null to unavailableResult(DownloadSourceId.UPTODOWN, "HTTP ${resp.code}")
                    else -> {
                        val dlBody = resp.body.string()
                        if (!packageVerified && dlBody.contains(packageName, ignoreCase = true)) {
                            packageVerified = true
                        }
                        if (!packageVerified) {
                            return@executeCancellable null to unavailableResult(
                                DownloadSourceId.UPTODOWN,
                                "Package mismatch"
                            )
                        }
                        val hasFileId = dlBody.contains("data-file-id=", ignoreCase = true)
                        val hasDirectCdn = dlBody.contains("dw.uptodown", ignoreCase = true)
                        val isInactive = dlBody.contains("id=\"btn-inactive\"", ignoreCase = true) ||
                            dlBody.contains("id='btn-inactive'", ignoreCase = true)
                        val isPlayOnly = dlBody.contains("gplay-button", ignoreCase = true) && !hasFileId
                        val result = if ((hasFileId || hasDirectCdn) && !isInactive && !isPlayOnly) {
                            reachableResult(DownloadSourceId.UPTODOWN, ping, "Uptodown HTTP ${resp.code}")
                        } else {
                            unavailableResult(DownloadSourceId.UPTODOWN, "No direct file")
                        }
                        null to result
                    }
                }
            }
            val (nextLoc, finalRes) = hopOutcome
            if (finalRes != null) return finalRes
            if (nextLoc != null && hop < 2) {
                referer = dlUrl
                dlUrl = nextLoc
            } else {
                break
            }
        }
        return unavailableResult(DownloadSourceId.UPTODOWN, "Unavailable")
    }

    private suspend fun probeApkCombo(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val encoded = java.net.URLEncoder.encode(packageName, "UTF-8")
        if (config.apkComboBaseUrl != DEFAULT_APKCOMBO_DOWNLOADER_BASE) {
            return probeSimpleEndpoint(
                source = DownloadSourceId.APKCOMBO,
                url = "${config.apkComboBaseUrl}$encoded",
                userAgent = CHROME_UA,
                okDetail = "APKCombo",
                acceptRedirects = true,
                config = config
            )
        }
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "arm64-v8a"
        val encodedAbi = java.net.URLEncoder.encode(primaryAbi, "UTF-8")
        val ajaxUrl = "https://apkcombo.com/wp-json/apkcombo/v1/ajax" +
            "?action=apkcombo_dl&package=$encoded&ui=en&device=phone&arches=$encodedAbi"
        val started = System.currentTimeMillis()
        val req = Request.Builder()
            .url(ajaxUrl)
            .get()
            .header("User-Agent", CHROME_UA)
            .header("Accept", "application/json")
            .header("Referer", "https://apkcombo.com/")
            .build()
        val primaryCheck = config.httpClient.executeCancellable(req) { resp ->
            val ping = elapsedMs(started)
            if (!resp.isSuccessful) {
                return@executeCancellable false to unavailableResult(
                    DownloadSourceId.APKCOMBO,
                    "HTTP ${resp.code}"
                )
            }
            val body = resp.body.string()
            val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                ?: return@executeCancellable false to unavailableResult(
                    DownloadSourceId.APKCOMBO,
                    "Invalid JSON"
                )
            val status = root.get("status")?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase().orEmpty()
            val error = root.get("error")?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase().orEmpty()
            when {
                status == "ready" || status == "catalog" || status == "queued" ->
                    false to reachableResult(DownloadSourceId.APKCOMBO, ping, "APKCombo $status")
                status == "failed" && error == "verify" ->
                    true to null
                status == "failed" && error in setOf("not_found", "blocked", "too_large", "invalid") ->
                    false to unavailableResult(DownloadSourceId.APKCOMBO, error)
                else ->
                    false to unavailableResult(DownloadSourceId.APKCOMBO, error.ifBlank { status.ifBlank { "Unavailable" } })
            }
        }
        val (needsSearchCrossCheck, directResult) = primaryCheck
        if (!needsSearchCrossCheck && directResult != null) return directResult

        val searchUrl = "https://apkcombo.com/wp-json/apkcombo/v1/ajax?action=apkcombo_dl_search&q=$encoded"
        val searchReq = Request.Builder()
            .url(searchUrl)
            .get()
            .header("User-Agent", CHROME_UA)
            .header("Accept", "application/json")
            .header("Referer", "https://apkcombo.com/")
            .build()
        return config.httpClient.executeCancellable(searchReq) { resp ->
            val ping = elapsedMs(started)
            if (!resp.isSuccessful) {
                return@executeCancellable unavailableResult(DownloadSourceId.APKCOMBO, "HTTP ${resp.code}")
            }
            val body = resp.body.string()
            val matched = runCatching {
                val results = JsonParser.parseString(body).asJsonObject
                    .getAsJsonArray("results") ?: return@runCatching false
                (0 until results.size()).any { i ->
                    val item = results[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: return@any false
                    val pkgEl = item.get("package")
                    pkgEl != null && !pkgEl.isJsonNull && pkgEl.isJsonPrimitive &&
                        pkgEl.asString.equals(packageName, ignoreCase = true)
                }
            }.getOrDefault(false)
            if (matched) {
                reachableResult(DownloadSourceId.APKCOMBO, ping, "APKCombo verified")
            } else {
                unavailableResult(DownloadSourceId.APKCOMBO, "Not found")
            }
        }
    }

    private suspend fun probeApkMirror(
        packageName: String,
        config: ProbeConfig
    ): MirrorProbeResult {
        val encoded = java.net.URLEncoder.encode(packageName, "UTF-8")
        val started = System.currentTimeMillis()
        val searchUrl = "${config.apkMirrorBaseUrl}$encoded"
        val req = Request.Builder()
            .url(searchUrl)
            .get()
            .header("User-Agent", CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "https://www.apkmirror.com/")
            .build()
        val candidatePath = config.httpClient.executeCancellable(req) { resp ->
            if (resp.code !in 200..299) {
                return@executeCancellable null
            }
            val body = resp.body.string()
            extractApkMirrorSearchResultPath(body)
        } ?: return unavailableResult(DownloadSourceId.APKMIRROR, "Not found")

        // Verify the matched release page actually belongs to the requested packageName
        // (prevents unrelated search results or sidebar links from reporting AVAILABLE).
        val origin = runCatching {
            val u = java.net.URL(config.apkMirrorBaseUrl)
            val portPart = if (u.port > 0 && u.port != u.defaultPort) ":${u.port}" else ""
            "${u.protocol}://${u.host}$portPart"
        }.getOrDefault("https://www.apkmirror.com")
        val releaseUrl = if (candidatePath.startsWith("http", ignoreCase = true)) {
            candidatePath
        } else {
            "$origin$candidatePath"
        }
        val releaseReq = Request.Builder()
            .url(releaseUrl)
            .get()
            .header("User-Agent", CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", searchUrl)
            .build()
        return config.httpClient.executeCancellable(releaseReq) { resp ->
            val ping = elapsedMs(started)
            if (resp.code !in 200..299) {
                return@executeCancellable unavailableResult(DownloadSourceId.APKMIRROR, "Not found")
            }
            val releaseBody = resp.body.string()
            val matchesPackage = releaseBody.contains(packageName, ignoreCase = true) ||
                releaseBody.contains("id=$packageName", ignoreCase = true)
            if (matchesPackage) {
                reachableResult(DownloadSourceId.APKMIRROR, ping, "APKMirror verified")
            } else {
                unavailableResult(DownloadSourceId.APKMIRROR, "Package mismatch")
            }
        }
    }

    /**
     * Validates an APKPure CDN HEAD/GET probe response:
     * - 200..299 must NOT serve `text/html` (Cloudflare/interstitial false positive).
     * - 300..399 must redirect to an actual binary download host/path (e.g. `winudf.com`, `.apk`/`.xapk`).
     */
    internal fun isValidApkPureProbeResponse(
        code: Int,
        contentType: String?,
        location: String?
    ): Boolean {
        if (code in 200..299) {
            val ct = contentType?.lowercase(java.util.Locale.ROOT).orEmpty()
            return !ct.contains("text/html")
        }
        if (code in 300..399) {
            val loc = location?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
            if (loc.isBlank()) return false
            val isBinaryHostOrPath = loc.contains("winudf.com") ||
                loc.contains("d.apkpure.net") ||
                loc.contains("d.apkpure.com") ||
                loc.contains("r2.") ||
                loc.contains(".apk") ||
                loc.contains(".xapk") ||
                loc.contains(".apks")
            return isBinaryHostOrPath
        }
        return false
    }

    /**
     * Extracts the first release path strictly from APKMirror's main search-results container
     * (excluding sidebar "Latest Uploads" / "Popular Apps" links and rejecting empty searches).
     */
    internal fun extractApkMirrorSearchResultPath(html: String): String? {
        if (html.isBlank()) return null
        val isCloudflareChallenge =
            html.contains("Just a moment", ignoreCase = true) ||
                html.contains("Attention Required", ignoreCase = true) ||
                html.contains("cf-browser-verification", ignoreCase = true)
        if (isCloudflareChallenge) return null
        if (html.contains("No results found", ignoreCase = true) ||
            html.contains("Nothing Found", ignoreCase = true)
        ) {
            return null
        }
        val mainStart = listOf(
            html.indexOf("id=\"content\"", ignoreCase = true),
            html.indexOf("id='content'", ignoreCase = true),
            html.indexOf("id=\"primary\"", ignoreCase = true),
            html.indexOf("class=\"listWidget", ignoreCase = true)
        ).filter { it >= 0 }.minOrNull() ?: 0
        val scopedFromStart = html.substring(mainStart)
        val sidebarCutoff = listOf(
            scopedFromStart.indexOf("id=\"sidebar\"", ignoreCase = true),
            scopedFromStart.indexOf("id='sidebar'", ignoreCase = true),
            scopedFromStart.indexOf("class=\"sidebar", ignoreCase = true),
            scopedFromStart.indexOf("<aside", ignoreCase = true),
            scopedFromStart.indexOf("Latest Uploads", ignoreCase = true),
            scopedFromStart.indexOf("Popular Apps", ignoreCase = true)
        ).filter { it >= 0 }.minOrNull()
        val mainResultsOnly = if (sidebarCutoff != null) {
            scopedFromStart.substring(0, sidebarCutoff)
        } else {
            scopedFromStart
        }
        return APKMIRROR_RELEASE_LINK_REGEX.find(mainResultsOnly)?.groupValues?.getOrNull(1)
    }

    private suspend fun probeSimpleEndpoint(
        source: DownloadSourceId,
        url: String,
        userAgent: String,
        okDetail: String,
        config: ProbeConfig,
        acceptRedirects: Boolean = false
    ): MirrorProbeResult {
        val started = System.currentTimeMillis()
        val headReq = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", userAgent)
            .build()
        val headResult = config.httpClient.executeCancellable(headReq) { resp ->
            val ping = elapsedMs(started)
            when {
                resp.code == 200 || (acceptRedirects && resp.code in 200..399) ->
                    reachableResult(source, ping, "$okDetail HTTP ${resp.code}")
                resp.code == 405 || resp.code == 403 -> null
                else -> unavailableResult(source, "HTTP ${resp.code}")
            }
        }
        if (headResult != null) return headResult

        val getStarted = System.currentTimeMillis()
        val getReq = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Range", "bytes=0-0")
            .build()
        return config.httpClient.executeCancellable(getReq) { resp ->
            val ping = elapsedMs(getStarted)
            val ok = if (acceptRedirects) resp.code in 200..399 else resp.code in 200..299
            if (ok) {
                reachableResult(source, ping, "$okDetail HTTP ${resp.code}")
            } else {
                unavailableResult(source, "HTTP ${resp.code}")
            }
        }
    }

    private val SENTINEL_TRY_NEXT_KIND = MirrorProbeResult(
        source = DownloadSourceId.APKPURE,
        pingMs = null,
        status = MirrorPingStatus.UNAVAILABLE,
        detail = null,
        reachable = false
    )

    internal fun statusForPing(pingMs: Int): MirrorPingStatus =
        if (pingMs < SLOW_THRESHOLD_MS) MirrorPingStatus.AVAILABLE else MirrorPingStatus.SLOW

    private fun reachableResult(
        source: DownloadSourceId,
        pingMs: Int,
        detail: String
    ): MirrorProbeResult = MirrorProbeResult(
        source = source,
        pingMs = pingMs,
        status = statusForPing(pingMs),
        detail = detail,
        reachable = true
    )

    private fun unavailableResult(
        source: DownloadSourceId,
        detail: String
    ): MirrorProbeResult = MirrorProbeResult(
        source = source,
        pingMs = null,
        status = MirrorPingStatus.UNAVAILABLE,
        detail = detail,
        reachable = false
    )

    private fun elapsedMs(startedAtMs: Long): Int =
        (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L).toInt()

    private suspend inline fun <T> OkHttpClient.executeCancellable(
        request: Request,
        crossinline handler: (Response) -> T
    ): T = suspendCancellableCoroutine { cont ->
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use { handler(it) }
                    if (cont.isActive) cont.resumeWith(Result.success(result))
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWith(Result.failure(t))
                }
            }
        })
    }
}
