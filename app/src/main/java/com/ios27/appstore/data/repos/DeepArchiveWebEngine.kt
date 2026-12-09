package com.ios27.appstore.data.repos

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.ios27.appstore.data.settings.DownloadSourceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

object DeepArchiveWebEngine {

    private const val PAGE_TIMEOUT_MS = 10_000L
    private const val DOWNLOAD_TIMEOUT_MS = 14_000L
    private const val POLL_INTERVAL_MS = 350L
    private const val HEADER_TTL_MS = 30 * 60 * 1000L
    private const val MAX_HEADER_ENTRIES = 120
    private const val INITIAL_UPTODOWN_PAGES = 6
    private const val MORE_UPTODOWN_PAGES = 8
    private const val UPTODOWN_CONCURRENT_BATCH = 2

    private val webViewMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    private data class CachedDownloadHeaders(
        val headers: Map<String, String>,
        val savedAtMs: Long
    )

    private data class UptodownCandidate(
        val slug: String,
        val appIdHint: String
    )

    private data class VerifiedUptodownApp(
        val slug: String,
        val appId: String
    )

    private sealed class UptodownAjaxResult {
        data class Success(val items: List<AppVersionHistoryItem>, val rawCount: Int) : UptodownAjaxResult()
        data object TransientError : UptodownAjaxResult()
    }

    data class UptodownCursor(
        val slug: String,
        val appId: String,
        val nextPage: Int,
        val hasMore: Boolean
    )

    data class ApkPureWebCursor(
        val nextPageUrl: String?,
        val hasMore: Boolean
    )

    data class DeepArchivePage(
        val items: List<AppVersionHistoryItem>,
        val uptodownCursor: UptodownCursor? = null,
        val apkPureCursor: ApkPureWebCursor? = null
    )

    private val verifiedSlugCache = ConcurrentHashMap<String, VerifiedUptodownApp>()
    private val downloadHeadersCache = ConcurrentHashMap<String, CachedDownloadHeaders>()

    fun ensureContext(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    fun registerDownloadHeaders(url: String, headers: Map<String, String>) {
        if (url.isBlank() || headers.isEmpty()) return
        if (downloadHeadersCache.size >= MAX_HEADER_ENTRIES) {
            val cutoff = System.currentTimeMillis() - HEADER_TTL_MS
            downloadHeadersCache.entries.removeIf { it.value.savedAtMs < cutoff }
            if (downloadHeadersCache.size >= MAX_HEADER_ENTRIES) {
                downloadHeadersCache.clear()
            }
        }
        downloadHeadersCache[url] = CachedDownloadHeaders(headers, System.currentTimeMillis())
    }

    fun getHeadersForUrl(url: String): Map<String, String>? {
        val entry = downloadHeadersCache[url] ?: return null
        if (System.currentTimeMillis() - entry.savedAtMs > HEADER_TTL_MS) {
            downloadHeadersCache.remove(url)
            return null
        }
        return entry.headers
    }

    suspend fun fetchInitialArchive(
        context: Context,
        client: OkHttpClient,
        packageName: String,
        appTitle: String
    ): DeepArchivePage {
        ensureContext(context)
        val pkg = packageName.trim()
        if (pkg.isBlank()) return DeepArchivePage(emptyList())

        val combined = mutableListOf<AppVersionHistoryItem>()
        var uptodownCursor: UptodownCursor? = null
        var apkPureCursor: ApkPureWebCursor? = null

        // Primary deep archive: Uptodown over pure HTTP (fast, multi-year, 20 items/page)
        try {
            val utd = fetchUptodownInitial(client, pkg, appTitle)
            combined.addAll(utd.items)
            uptodownCursor = utd.uptodownCursor
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }

        // Only fall back to APKPure Web offscreen extraction if Uptodown had no versions
        if (combined.isEmpty()) {
            try {
                val apkp = fetchApkPureWebInitial(pkg)
                combined.addAll(apkp.items)
                apkPureCursor = apkp.apkPureCursor
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }

        return DeepArchivePage(
            items = combined,
            uptodownCursor = uptodownCursor,
            apkPureCursor = apkPureCursor
        )
    }

    suspend fun fetchMoreArchive(
        context: Context,
        client: OkHttpClient,
        packageName: String,
        uptodownCursor: UptodownCursor?,
        apkPureCursor: ApkPureWebCursor?
    ): DeepArchivePage {
        ensureContext(context)
        val combined = mutableListOf<AppVersionHistoryItem>()
        var nextUtd = uptodownCursor
        var nextApkp = apkPureCursor

        if (uptodownCursor != null && uptodownCursor.hasMore) {
            try {
                val res = fetchUptodownAjaxBatches(
                    client = client,
                    slug = uptodownCursor.slug,
                    appId = uptodownCursor.appId,
                    startPage = uptodownCursor.nextPage,
                    totalPages = MORE_UPTODOWN_PAGES
                )
                combined.addAll(res.items)
                nextUtd = res.uptodownCursor
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }

        val apkPureNextUrl = apkPureCursor?.nextPageUrl
        if (apkPureCursor?.hasMore == true && !apkPureNextUrl.isNullOrBlank()) {
            try {
                val res = fetchApkPureWebMorePages(
                    packageName = packageName.trim(),
                    startUrl = apkPureNextUrl,
                    maxPages = 2
                )
                combined.addAll(res.items)
                nextApkp = res.apkPureCursor
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }

        return DeepArchivePage(
            items = combined,
            uptodownCursor = nextUtd,
            apkPureCursor = nextApkp
        )
    }

    suspend fun resolveDirectDownload(
        item: AppVersionHistoryItem,
        client: OkHttpClient? = null
    ): String? {
        val ctx = appContext ?: return null
        val targetPage = item.pageUrl.trim().ifBlank { item.downloadUrl.trim() }
        if (targetPage.isBlank()) return null

        if (isBinaryDownloadUrl(targetPage)) {
            return targetPage
        }

        if (item.mirrorSource == DownloadSourceId.UPTODOWN && client != null) {
            val fastUrl = tryResolveUptodownFastHttp(client, targetPage)
            if (!fastUrl.isNullOrBlank()) {
                return fastUrl
            }
        }

        return when (item.mirrorSource) {
            DownloadSourceId.UPTODOWN -> resolveViaOffscreenDownload(
                ctx = ctx,
                pageUrl = targetPage,
                hookJs = UPTODOWN_HOOK_JS,
                triggerJs = UPTODOWN_TRIGGER_DOWNLOAD_JS
            )
            DownloadSourceId.APKPURE -> resolveViaOffscreenDownload(
                ctx = ctx,
                pageUrl = targetPage,
                hookJs = null,
                triggerJs = APKPURE_TRIGGER_DOWNLOAD_JS
            )
            else -> null
        }
    }

    private suspend fun tryResolveUptodownFastHttp(
        client: OkHttpClient,
        pageUrl: String
    ): String? = withContext(Dispatchers.IO) {
        val ua = cleanChromeUserAgent()
        val html = httpGetText(client, pageUrl, referer = "https://en.uptodown.com/") ?: return@withContext null

        val directMatch = Regex(
            """https://dw\.uptodown\.(?:com|net)/dwn/[^\s"'<>]+""",
            RegexOption.IGNORE_CASE
        ).find(html)?.value?.trim()
        if (!directMatch.isNullOrBlank()) {
            registerDownloadHeaders(
                url = directMatch,
                headers = mapOf("User-Agent" to ua, "Referer" to pageUrl)
            )
            return@withContext directMatch
        }

        val btnTag = Regex(
            """<[^>]*id=["']detail-download-button["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.value.orEmpty()
        val dataUrl = Regex(
            """data-url=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(btnTag)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (dataUrl.isNotBlank()) {
            val built = normalizeUptodownDwnUrl(dataUrl)
            if (built != null) {
                registerDownloadHeaders(
                    url = built,
                    headers = mapOf("User-Agent" to ua, "Referer" to pageUrl)
                )
                return@withContext built
            }
        }
        null
    }

    private fun normalizeUptodownDwnUrl(raw: String): String? {
        val clean = raw.trim()
        if (clean.isBlank() || clean == "null" || clean == "undefined") return null
        return when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> {
                if (isBinaryDownloadUrl(clean)) clean else null
            }
            clean.startsWith("//") -> {
                val full = "https:$clean"
                if (isBinaryDownloadUrl(full)) full else null
            }
            clean.length >= 12 && !clean.contains(" ") && !clean.startsWith("javascript:") -> {
                "https://dw.uptodown.com/dwn/${clean.trimStart('/')}"
            }
            else -> null
        }
    }

    // -------------------------------------------------------------------------
    // Uptodown Pure-HTTP Search, Package Verification & Multi-Year AJAX Paging
    // -------------------------------------------------------------------------

    private suspend fun fetchUptodownInitial(
        client: OkHttpClient,
        packageName: String,
        appTitle: String
    ): DeepArchivePage = withContext(Dispatchers.IO) {
        val verified = resolveVerifiedUptodownApp(client, packageName, appTitle)
            ?: return@withContext DeepArchivePage(emptyList())

        val allItems = mutableListOf<AppVersionHistoryItem>()

        // Fetch Page 1 via AJAX first; fall back to parsing /android/versions HTML if needed
        val page1Ajax = fetchSingleUptodownAjaxPage(client, verified.slug, verified.appId, 1)
        val page1Items = when (page1Ajax) {
            is UptodownAjaxResult.Success -> if (page1Ajax.items.isNotEmpty()) {
                page1Ajax.items
            } else {
                fetchUptodownVersionsHtmlPage1(client, verified.slug)
            }
            UptodownAjaxResult.TransientError -> fetchUptodownVersionsHtmlPage1(client, verified.slug)
        }
        allItems.addAll(page1Items)

        if (page1Items.isEmpty()) {
            return@withContext DeepArchivePage(emptyList())
        }

        val rest = fetchUptodownAjaxBatches(
            client = client,
            slug = verified.slug,
            appId = verified.appId,
            startPage = 2,
            totalPages = (INITIAL_UPTODOWN_PAGES - 1).coerceAtLeast(1)
        )
        allItems.addAll(rest.items)

        DeepArchivePage(
            items = allItems,
            uptodownCursor = rest.uptodownCursor
        )
    }

    private suspend fun resolveVerifiedUptodownApp(
        client: OkHttpClient,
        packageName: String,
        appTitle: String
    ): VerifiedUptodownApp? = withContext(Dispatchers.IO) {
        val pkgLower = packageName.lowercase(Locale.US)
        verifiedSlugCache[pkgLower]?.let { return@withContext it }

        val queries = buildSearchQueries(packageName, appTitle)
        val checkedSlugs = HashSet<String>()

        for (query in queries) {
            val candidates = searchUptodownCandidates(client, query)
                .filter { checkedSlugs.add(it.slug) }
                .take(4)
            if (candidates.isEmpty()) continue

            val verified = coroutineScope {
                candidates.map { candidate ->
                    async(Dispatchers.IO) {
                        verifyUptodownCandidate(client, candidate, pkgLower)
                    }
                }.awaitAll().firstOrNull { it != null }
            }

            if (verified != null) {
                verifiedSlugCache[pkgLower] = verified
                return@withContext verified
            }
        }

        null
    }

    private fun buildSearchQueries(packageName: String, appTitle: String): List<String> {
        val list = LinkedHashSet<String>()
        list.add(packageName.trim())

        val cleanTitle = appTitle.trim()
        if (cleanTitle.isNotBlank() && !cleanTitle.equals(packageName, ignoreCase = true)) {
            list.add(cleanTitle)
            val baseTitle = cleanTitle
                .substringBefore(" - ")
                .substringBefore(" – ")
                .substringBefore(": ")
                .substringBefore(" | ")
                .substringBefore(" (")
                .trim()
            if (baseTitle.length >= 2 && !baseTitle.equals(cleanTitle, ignoreCase = true)) {
                list.add(baseTitle)
            }
        }
        return list.toList()
    }

    private fun searchUptodownCandidates(
        client: OkHttpClient,
        query: String
    ): List<UptodownCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://en.uptodown.com/android/search?query=$encoded"
        val html = httpGetText(client, url, referer = "https://en.uptodown.com/android") ?: return emptyList()

        val markerIdx = html.indexOf("data-origin=\"search\"", ignoreCase = true)
        val searchSection = if (markerIdx >= 0) html.substring(markerIdx) else html

        val seen = LinkedHashMap<String, UptodownCandidate>()

        // Primary pattern: .item card carrying both location.href and data-code
        val cardRegex = Regex(
            """onclick="[^"]*https://([a-z0-9-]+)\.en\.uptodown\.com/android[^"]*"[^>]{0,200}?data-code=["'](\d+)["']""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        for (m in cardRegex.findAll(searchSection)) {
            val slug = m.groupValues[1].lowercase(Locale.US)
            val code = m.groupValues[2].trim()
            if (isValidUptodownSlug(slug) && !seen.containsKey(slug)) {
                seen[slug] = UptodownCandidate(slug, code)
            }
            if (seen.size >= 6) break
        }

        // Secondary pattern: reversed attribute order (data-code before onclick) or anchor links
        if (seen.size < 4) {
            val linkRegex = Regex(
                """https://([a-z0-9-]+)\.en\.uptodown\.com/android(?=['"/?#;\s])""",
                RegexOption.IGNORE_CASE
            )
            for (m in linkRegex.findAll(searchSection)) {
                val slug = m.groupValues[1].lowercase(Locale.US)
                if (isValidUptodownSlug(slug) && !seen.containsKey(slug)) {
                    seen[slug] = UptodownCandidate(slug, "")
                }
                if (seen.size >= 6) break
            }
        }

        return seen.values.toList()
    }

    private fun verifyUptodownCandidate(
        client: OkHttpClient,
        candidate: UptodownCandidate,
        expectedPkgLower: String
    ): VerifiedUptodownApp? {
        val url = "https://${candidate.slug}.en.uptodown.com/android"
        val html = httpGetText(client, url, referer = "https://en.uptodown.com/android") ?: return null

        val extractedPkg = Regex(
            """<th[^>]*>\s*Package\s+Name\s*</th>\s*<td[^>]*>\s*([^<\s]+)\s*</td>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.groupValues?.getOrNull(1)?.trim()?.lowercase(Locale.US)

        val exactMatch = if (!extractedPkg.isNullOrBlank()) {
            extractedPkg == expectedPkgLower
        } else {
            Regex(
                """<td[^>]*>\s*${Regex.escape(expectedPkgLower)}\s*</td>""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(html)
        }
        if (!exactMatch) return null

        val appId = Regex(
            """id=["']detail-app-name["'][^>]*?data-code=["'](\d+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex(
                """data-code=["'](\d+)["'][^>]*?id=["']detail-app-name["']""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: candidate.appIdHint.takeIf { it.isNotBlank() }
            ?: Regex("""data-code=["'](\d+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: return null

        return VerifiedUptodownApp(slug = candidate.slug, appId = appId)
    }

    private fun fetchUptodownVersionsHtmlPage1(
        client: OkHttpClient,
        slug: String
    ): List<AppVersionHistoryItem> {
        val url = "https://$slug.en.uptodown.com/android/versions"
        val html = httpGetText(client, url, referer = "https://$slug.en.uptodown.com/android")
            ?: return emptyList()

        val listIdx = html.indexOf("id=\"versions-items-list\"", ignoreCase = true)
        val section = if (listIdx >= 0) html.substring(listIdx) else html

        val rowRegex = Regex(
            """<div\b[^>]*?data-url=["']([^"']+)["'][^>]*?data-version-id=["'](\d+)["'][^>]*?>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val verRegex = Regex("""class=["'][^"']*\bversion\b[^"']*["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        val dateRegex = Regex("""class=["'][^"']*\bdate\b[^"']*["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        val sdkRegex = Regex("""class=["'][^"']*\bsdkVersion\b[^"']*["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        val typeRegex = Regex("""class=["'][^"']*\btype\b[^"']*["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)

        val out = ArrayList<AppVersionHistoryItem>()
        for (m in rowRegex.findAll(section)) {
            val baseUrl = m.groupValues[1].trim().trimEnd('/')
            val versionId = m.groupValues[2].trim()
            val inner = m.groupValues[3]
            val versionName = verRegex.find(inner)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (versionName.isBlank() || versionId.isBlank()) continue

            val dateRaw = dateRegex.find(inner)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val releaseMs = parseDateToMillis(dateRaw)
            val (formattedDate, year) = formatDateAndYear(releaseMs)
            val sdkRaw = sdkRegex.find(inner)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val minSdk = parseAndroidOsToApiLevel(sdkRaw)
            val typeRaw = typeRegex.find(inner)?.groupValues?.getOrNull(1)?.trim().orEmpty().lowercase(Locale.US)
            val ext = if (typeRaw.contains("xapk")) "xapk" else "apk"
            val detailUrl = "$baseUrl/download/$versionId"

            out += AppVersionHistoryItem(
                versionName = versionName,
                versionCode = 0L,
                dateText = formattedDate,
                releaseTimeMs = releaseMs,
                hasExactTime = false,
                sizeBytes = 0L,
                abiTag = "",
                minSdk = minSdk,
                sourceLabel = DownloadSourceId.UPTODOWN.displayName,
                mirrorSource = DownloadSourceId.UPTODOWN,
                downloadUrl = "",
                pageUrl = detailUrl,
                sha256 = "",
                fileExtension = ext,
                signatureSha1 = "",
                releaseYear = year,
                isDateReliableForYearFilter = releaseMs > 0L
            )
        }
        return out
    }

    private suspend fun fetchUptodownAjaxBatches(
        client: OkHttpClient,
        slug: String,
        appId: String,
        startPage: Int,
        totalPages: Int
    ): DeepArchivePage = withContext(Dispatchers.IO) {
        val collected = mutableListOf<AppVersionHistoryItem>()
        var currentPage = startPage
        var remaining = totalPages
        var hasMore = true

        while (remaining > 0 && hasMore) {
            val batchSize = minOf(remaining, UPTODOWN_CONCURRENT_BATCH)
            val pagesToFetch = (currentPage until (currentPage + batchSize)).toList()

            val batchResults = coroutineScope {
                pagesToFetch.map { p ->
                    async(Dispatchers.IO) {
                        p to fetchSingleUptodownAjaxPage(client, slug, appId, p)
                    }
                }.awaitAll()
            }.sortedBy { it.first }

            var advanced = 0
            var hitTransientError = false
            for ((_, res) in batchResults) {
                when (res) {
                    is UptodownAjaxResult.TransientError -> {
                        hitTransientError = true
                        break
                    }
                    is UptodownAjaxResult.Success -> {
                        if (res.rawCount == 0 || res.items.isEmpty()) {
                            hasMore = false
                            break
                        }
                        collected.addAll(res.items)
                        advanced += 1
                        if (res.rawCount < 5) {
                            hasMore = false
                            break
                        }
                    }
                }
            }

            currentPage += advanced
            remaining -= batchSize
            if (hitTransientError) {
                break
            }
            if (advanced < batchSize) {
                hasMore = false
            }
        }

        DeepArchivePage(
            items = collected,
            uptodownCursor = UptodownCursor(
                slug = slug,
                appId = appId,
                nextPage = currentPage,
                hasMore = hasMore
            )
        )
    }

    private suspend fun fetchSingleUptodownAjaxPage(
        client: OkHttpClient,
        slug: String,
        appId: String,
        page: Int
    ): UptodownAjaxResult {
        val url = "https://$slug.en.uptodown.com/android/apps/$appId/versions/$page"
        for (attempt in 0..1) {
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://$slug.en.uptodown.com/android/versions")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("User-Agent", cleanChromeUserAgent())
                .build()

            val body = try {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        return UptodownAjaxResult.Success(emptyList(), 0)
                    }
                    if (!resp.isSuccessful) null else resp.body.string()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }

            if (body != null) {
                val (items, rawCount) = parseUptodownAjaxResponse(body, slug)
                return UptodownAjaxResult.Success(items, rawCount)
            }

            if (attempt == 0) {
                delay(350L)
            }
        }
        return UptodownAjaxResult.TransientError
    }

    private fun parseUptodownAjaxResponse(body: String, slug: String): Pair<List<AppVersionHistoryItem>, Int> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList<AppVersionHistoryItem>() to 0
        val dataNode = root.opt("data") ?: return emptyList<AppVersionHistoryItem>() to 0
        if (dataNode !is JSONArray) return emptyList<AppVersionHistoryItem>() to 0

        val rawCount = dataNode.length()
        val results = ArrayList<AppVersionHistoryItem>(rawCount)
        for (i in 0 until rawCount) {
            val obj = dataNode.optJSONObject(i) ?: continue
            val versionName = obj.optString("version", "")
                .ifBlank { obj.optString("versionName", "") }
                .trim()
            if (versionName.isBlank()) continue

            val dateRaw = obj.optString("lastUpdate", "")
                .ifBlank { obj.optString("date", "") }
                .trim()
            val releaseMs = parseDateToMillis(dateRaw)
            val (formattedDate, year) = formatDateAndYear(releaseMs)

            val sizeRaw = obj.optString("size", "").trim()
            val sizeBytes = obj.optLong("sizeBytes", 0L).takeIf { it > 0L }
                ?: parseSizeBytes(sizeRaw)

            val kind = obj.optString("kindFile", "")
                .ifBlank { obj.optString("titleKindFile", "") }
                .ifBlank { obj.optString("type", "") }
                .lowercase(Locale.US)
            val ext = if (kind.contains("xapk")) "xapk" else "apk"

            val detailUrl = extractUptodownVersionUrl(obj, slug)
            if (detailUrl.isBlank()) continue

            val versionCode = obj.optLong("versionCode", 0L).coerceAtLeast(0L)
            val minSdkRaw = obj.optString("minSDK", "")
                .ifBlank { obj.optString("sdkVersion", "") }
                .trim()
            val minSdk = parseAndroidOsToApiLevel(minSdkRaw)

            val abiArr = obj.optJSONArray("abis") ?: obj.optJSONArray("architectures")
            val abiTag = if (abiArr != null && abiArr.length() > 0) {
                (0 until abiArr.length())
                    .mapNotNull { abiArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
                    .joinToString(", ")
            } else {
                obj.optString("abi", "")
                    .ifBlank { obj.optString("arch", "") }
                    .ifBlank { obj.optString("architecture", "") }
                    .trim()
            }

            results += AppVersionHistoryItem(
                versionName = versionName,
                versionCode = versionCode,
                dateText = formattedDate,
                releaseTimeMs = releaseMs,
                hasExactTime = false,
                sizeBytes = sizeBytes,
                abiTag = abiTag,
                minSdk = minSdk,
                sourceLabel = DownloadSourceId.UPTODOWN.displayName,
                mirrorSource = DownloadSourceId.UPTODOWN,
                downloadUrl = "",
                pageUrl = detailUrl,
                sha256 = "",
                fileExtension = ext,
                signatureSha1 = "",
                releaseYear = year,
                isDateReliableForYearFilter = releaseMs > 0L
            )
        }
        return results to rawCount
    }

    private fun extractUptodownVersionUrl(obj: JSONObject, slug: String): String {
        val versionUrlObj = obj.optJSONObject("versionURL")
        if (versionUrlObj != null) {
            val base = versionUrlObj.optString("url", "").trim().trimEnd('/')
            val extra = versionUrlObj.optString("extraURL", "download").trim().trim('/')
            val versionId = versionUrlObj.opt("versionID")?.toString()?.trim().orEmpty()
                .takeIf { it.isNotBlank() && it != "null" && it != "0" }
            if (base.startsWith("http") && versionId != null) {
                return if (extra.isNotBlank()) "$base/$extra/$versionId" else "$base/download/$versionId"
            }
        } else {
            val rawStr = obj.optString("versionURL", "").trim()
            if (rawStr.startsWith("http")) return rawStr
        }

        val fileId = obj.opt("fileID")?.toString()?.trim().orEmpty()
            .takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: obj.opt("versionID")?.toString()?.trim().orEmpty()
                .takeIf { it.isNotBlank() && it != "null" && it != "0" }

        return if (fileId != null) {
            "https://$slug.en.uptodown.com/android/download/$fileId"
        } else {
            ""
        }
    }

    private fun httpGetText(client: OkHttpClient, url: String, referer: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", cleanChromeUserAgent())
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun isValidUptodownSlug(slug: String): Boolean {
        if (slug.length < 2) return false
        return slug != "www" && slug != "en" && slug != "dw" && slug != "img" && slug != "static"
    }

    // -------------------------------------------------------------------------
    // APKPure Web Fallback Extractor (Strict Package Filter — Blocks Promo App)
    // -------------------------------------------------------------------------

    private suspend fun fetchApkPureWebInitial(packageName: String): DeepArchivePage {
        val ctx = appContext ?: return DeepArchivePage(emptyList())
        val encodedPkg = URLEncoder.encode(packageName, "UTF-8")
        val startUrl = "https://apkpure.com/x/$encodedPkg/versions"

        val page1 = fetchSingleApkPureWebPage(ctx, packageName, startUrl)
            ?: return DeepArchivePage(emptyList())

        val allItems = mutableListOf<AppVersionHistoryItem>()
        allItems.addAll(page1.items)

        var nextCursor = page1.apkPureCursor
        val nextUrl = nextCursor?.nextPageUrl
        if (nextCursor?.hasMore == true && !nextUrl.isNullOrBlank()) {
            val extra = fetchApkPureWebMorePages(
                packageName = packageName,
                startUrl = nextUrl,
                maxPages = 1
            )
            allItems.addAll(extra.items)
            nextCursor = extra.apkPureCursor
        }

        return DeepArchivePage(items = allItems, apkPureCursor = nextCursor)
    }

    private suspend fun fetchApkPureWebMorePages(
        packageName: String,
        startUrl: String,
        maxPages: Int
    ): DeepArchivePage {
        val ctx = appContext ?: return DeepArchivePage(emptyList())
        val collected = mutableListOf<AppVersionHistoryItem>()
        var currentUrl: String? = startUrl
        var hasMore = false

        for (step in 0 until maxPages) {
            val url = currentUrl?.takeIf { it.isNotBlank() } ?: break
            val page = fetchSingleApkPureWebPage(ctx, packageName, url) ?: break
            if (page.items.isEmpty()) {
                hasMore = false
                currentUrl = null
                break
            }
            collected.addAll(page.items)
            currentUrl = page.apkPureCursor?.nextPageUrl
            hasMore = page.apkPureCursor?.hasMore == true && !currentUrl.isNullOrBlank()
            if (!hasMore) break
        }

        return DeepArchivePage(
            items = collected,
            apkPureCursor = ApkPureWebCursor(nextPageUrl = currentUrl, hasMore = hasMore)
        )
    }

    private suspend fun fetchSingleApkPureWebPage(
        ctx: Context,
        packageName: String,
        url: String
    ): DeepArchivePage? {
        val pkgLower = packageName.lowercase(Locale.US)
        val extracted = runOffscreenExtract(
            ctx = ctx,
            url = url,
            readyJs = buildApkPureReadyJs(pkgLower),
            extractJs = buildApkPureExtractJs(pkgLower)
        ) ?: return null

        val json = runCatching { JSONObject(extracted) }.getOrNull() ?: return null
        val pageHref = json.optString("href", "").lowercase(Locale.US)
        if (pageHref.isNotBlank() && !pageHref.contains(pkgLower)) {
            return null
        }

        val items = parseExtractedItems(
            array = json.optJSONArray("items"),
            sourceLabel = DownloadSourceId.APKPURE.displayName,
            mirrorSource = DownloadSourceId.APKPURE
        )
        val nextUrl = json.optString("nextUrl", "").trim().takeIf { it.startsWith("http") }

        return DeepArchivePage(
            items = items,
            apkPureCursor = ApkPureWebCursor(
                nextPageUrl = nextUrl,
                hasMore = nextUrl != null
            )
        )
    }

    // -------------------------------------------------------------------------
    // Offscreen WebView Execution (Download Capture & APKPure Fallback)
    // -------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runOffscreenExtract(
        ctx: Context,
        url: String,
        readyJs: String,
        extractJs: String,
        timeoutMs: Long = PAGE_TIMEOUT_MS
    ): String? = webViewMutex.withLock {
        var webView: WebView? = null
        try {
            val ua = cleanChromeUserAgent(ctx)
            val created = withContext(Dispatchers.Main) {
                runCatching {
                    createConfiguredWebView(ctx, ua).also { wv ->
                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString().orEmpty()
                            if (shouldBlockNonEssentialResource(reqUrl)) {
                                return WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    ByteArrayInputStream(ByteArray(0))
                                )
                            }
                            return super.shouldInterceptRequest(view, request)
                        }
                    }
                    wv.loadUrl(url)
                }
                }.getOrNull()
            } ?: return@withLock null
            webView = created

            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    delay(POLL_INTERVAL_MS)
                    val isReady = evaluateJs(created, readyJs)
                    if (isReady == "true") {
                        return@withTimeoutOrNull evaluateJs(created, extractJs)
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                destroyWebViewSafely(webView)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun resolveViaOffscreenDownload(
        ctx: Context,
        pageUrl: String,
        hookJs: String?,
        triggerJs: String
    ): String? = webViewMutex.withLock {
        var webView: WebView? = null
        try {
            val ua = cleanChromeUserAgent(ctx)
            val captured = CompletableDeferred<String>()

            fun captureDownloadUrl(rawUrl: String, effectiveUa: String) {
                val normalized = normalizeUptodownDwnUrl(rawUrl)
                    ?: rawUrl.trim().takeIf { isBinaryDownloadUrl(it) }
                    ?: return
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                val cookies = cm?.getCookie(normalized).orEmpty()
                    .ifBlank { cm?.getCookie(pageUrl).orEmpty() }
                registerDownloadHeaders(
                    url = normalized,
                    headers = buildMap {
                        put("User-Agent", effectiveUa.ifBlank { ua })
                        put("Referer", pageUrl)
                        if (cookies.isNotBlank()) put("Cookie", cookies)
                    }
                )
                captured.complete(normalized)
            }

            val created = withContext(Dispatchers.Main) {
                runCatching {
                    createConfiguredWebView(ctx, ua).also { wv ->
                        wv.setDownloadListener { dlUrl, userAgent, _, _, _ ->
                            if (!dlUrl.isNullOrBlank()) {
                                captureDownloadUrl(dlUrl, userAgent ?: ua)
                            }
                        }

                        wv.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (!hookJs.isNullOrBlank() && view != null) {
                                    runCatching { view.evaluateJavascript(hookJs, null) }
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (isBinaryDownloadUrl(reqUrl)) {
                                    captureDownloadUrl(reqUrl, ua)
                                    return true
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (isBinaryDownloadUrl(reqUrl)) {
                                    captureDownloadUrl(reqUrl, ua)
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                if (shouldBlockNonEssentialResource(reqUrl)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        wv.loadUrl(pageUrl)
                    }
                }.getOrNull()
            } ?: return@withLock null
            webView = created

            withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                var hookInstalled = false
                var clickCount = 0
                var ticksSinceLastClick = 0
                while (!captured.isCompleted) {
                    delay(320L)
                    if (!hookInstalled && !hookJs.isNullOrBlank()) {
                        val hookState = evaluateJs(created, hookJs)
                        if (hookState == "hooked") {
                            hookInstalled = true
                        }
                    }
                    ticksSinceLastClick += 1
                    val shouldAttemptTrigger = clickCount == 0 || (clickCount < 5 && ticksSinceLastClick >= 5)
                    if (shouldAttemptTrigger) {
                        val triggerRes = evaluateJs(created, triggerJs)
                        if (triggerRes == "clicked") {
                            clickCount += 1
                            ticksSinceLastClick = 0
                        } else if (!triggerRes.isNullOrBlank()) {
                            captureDownloadUrl(triggerRes, ua)
                        }
                    } else if (!hookJs.isNullOrBlank()) {
                        val hookedUrl = evaluateJs(created, "window.__appndroidDwnUrl || ''")
                        if (!hookedUrl.isNullOrBlank()) {
                            captureDownloadUrl(hookedUrl, ua)
                        }
                    }
                }
                captured.await()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                destroyWebViewSafely(webView)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(ctx: Context, userAgent: String): WebView {
        val wv = WebView(ctx)
        wv.setLayerType(View.LAYER_TYPE_NONE, null)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
        wv.measure(widthSpec, heightSpec)
        wv.layout(0, 0, 360, 640)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = false
            loadsImagesAutomatically = false
            blockNetworkImage = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = userAgent
        }

        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, true)
        }
        return wv
    }

    private fun destroyWebViewSafely(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.onPause()
            webView.setDownloadListener(null)
            webView.webViewClient = WebViewClient()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.removeAllViews()
            webView.destroy()
        }
    }

    private suspend fun evaluateJs(webView: WebView, script: String): String? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { raw ->
                    if (cont.isActive) {
                        cont.resume(unquoteJsResult(raw))
                    }
                }
            }
        }

    private fun unquoteJsResult(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") return null
        return runCatching {
            when (val parsed = JSONTokener(raw).nextValue()) {
                is String -> parsed
                JSONObject.NULL -> null
                else -> parsed?.toString()
            }
        }.getOrNull()
    }

    private fun cleanChromeUserAgent(ctx: Context? = appContext): String {
        val fallback =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        val base = if (ctx != null) {
            runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrDefault(fallback)
        } else {
            fallback
        }
        return base
            .replace("; wv)", ")")
            .replace("Version/4.0 ", "")
    }

    // -------------------------------------------------------------------------
    // Parsing Helpers (Android OS -> API Level, Strict Date/Year, Binary URLs)
    // -------------------------------------------------------------------------

    private fun parseAndroidOsToApiLevel(raw: String): Int {
        if (raw.isBlank()) return 0
        val match = Regex("""(\d+)(?:\.(\d+))?""").find(raw) ?: return 0
        val major = match.groupValues[1].toIntOrNull() ?: return 0
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        // If the source already gave a raw SDK API level (e.g. 21..36) without a dot
        if (match.groupValues[2].isEmpty() && major in 19..40) return major
        return when (major) {
            4 -> when {
                minor >= 4 -> 19
                minor == 3 -> 18
                minor == 2 -> 17
                minor == 1 -> 16
                else -> 14
            }
            5 -> if (minor >= 1) 22 else 21
            6 -> 23
            7 -> if (minor >= 1) 25 else 24
            8 -> if (minor >= 1) 27 else 26
            9 -> 28
            10 -> 29
            11 -> 30
            12 -> if (minor >= 1) 32 else 31
            13 -> 33
            14 -> 34
            15 -> 35
            16 -> 36
            else -> 0
        }
    }

    private fun parseExtractedItems(
        array: JSONArray?,
        sourceLabel: String,
        mirrorSource: DownloadSourceId
    ): List<AppVersionHistoryItem> {
        if (array == null || array.length() == 0) return emptyList()
        val out = mutableListOf<AppVersionHistoryItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val versionName = obj.optString("versionName", "")
                .trim()
                .removePrefix("v")
                .removePrefix("V")
                .trim()
            if (versionName.isBlank()) continue

            val pageUrl = obj.optString("pageUrl", "").trim()
            val directUrl = obj.optString("downloadUrl", "").trim()
            if (pageUrl.isBlank() && directUrl.isBlank()) continue

            val versionCode = obj.optLong("versionCode", 0L).coerceAtLeast(0L)
            val releaseMs = parseDateToMillis(obj.optString("dateText", "").trim())
            val (formattedDate, year) = formatDateAndYear(releaseMs)
            val sizeBytes = obj.optLong("sizeBytes", 0L).takeIf { it > 0L }
                ?: parseSizeBytes(obj.optString("sizeText", ""))
            val extRaw = obj.optString("fileExtension", "apk").lowercase(Locale.US)
            val ext = if (extRaw.contains("xapk")) "xapk" else "apk"
            val minSdk = obj.optInt("minSdk", 0).coerceAtLeast(0)

            out.add(
                AppVersionHistoryItem(
                    versionName = versionName,
                    versionCode = versionCode,
                    dateText = formattedDate,
                    releaseTimeMs = releaseMs,
                    hasExactTime = false,
                    sizeBytes = sizeBytes,
                    abiTag = "",
                    minSdk = minSdk,
                    sourceLabel = sourceLabel,
                    mirrorSource = mirrorSource,
                    downloadUrl = directUrl,
                    pageUrl = pageUrl,
                    sha256 = "",
                    fileExtension = ext,
                    signatureSha1 = "",
                    releaseYear = year,
                    isDateReliableForYearFilter = releaseMs > 0L
                )
            )
        }
        return out
    }

    private fun isBinaryDownloadUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase(Locale.US)
        val path = lower.substringBefore('?')
        if (path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".png") ||
            path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ||
            path.endsWith(".svg") || path.endsWith(".woff") || path.endsWith(".woff2") ||
            path.endsWith(".ico")
        ) {
            return false
        }
        return lower.contains("uptodown.com/dwn/") ||
            lower.contains("uptodown.net/dwn/") ||
            lower.contains("winudf.com/b/") ||
            lower.contains("d.apkpure.com/b/") ||
            lower.contains("d.apkpure.net/b/") ||
            lower.contains("download.apkpure.com/") ||
            path.endsWith(".apk") ||
            path.endsWith(".xapk") ||
            path.endsWith(".apks") ||
            path.endsWith(".apkm")
    }

    private fun shouldBlockNonEssentialResource(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase(Locale.US)
        val path = lower.substringBefore('?')
        if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
            path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".svg") ||
            path.endsWith(".ico") || path.endsWith(".woff") || path.endsWith(".woff2") ||
            path.endsWith(".ttf") || path.endsWith(".css") || path.endsWith(".mp4")
        ) {
            return true
        }
        val host = runCatching { Uri.parse(lower).host.orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        if (host.contains("doubleclick") ||
            host.contains("googlesyndication") ||
            host.contains("googleadservices") ||
            host.contains("googletagmanager") ||
            host.contains("google-analytics") ||
            host.contains("adservice") ||
            host.contains("taboola") ||
            host.contains("outbrain") ||
            host.contains("amazon-adsystem") ||
            host.contains("facebook.net") ||
            host.contains("criteo") ||
            host.contains("pubmatic") ||
            host.contains("rubiconproject")
        ) {
            return true
        }
        val allowed = host.endsWith("uptodown.com") ||
            host.endsWith("uptodown.net") ||
            host.endsWith("utdstc.com") ||
            host.endsWith("apkpure.com") ||
            host.endsWith("apkpure.net") ||
            host.endsWith("winudf.com") ||
            host.endsWith("cloudflare.com") ||
            host.endsWith("challenges.cloudflare.com") ||
            host.endsWith("hcaptcha.com") ||
            host.endsWith("turnstile.com") ||
            host.endsWith("recaptcha.net") ||
            host.endsWith("gstatic.com") ||
            host.endsWith("google.com")
        return !allowed
    }

    private fun parseDateToMillis(raw: String): Long {
        if (raw.isBlank()) return 0L
        val cleaned = raw
            .replace(Regex("\\s+"), " ")
            .replace(Regex("(?i)(updated|released|on)\\s*:?\\s*"), "")
            .replace(Regex("(?i)\\bSept\\.?\\b"), "Sep")
            .trim()

        val lower = cleaned.lowercase(Locale.US)
        if (lower == "today" || lower.contains("hour") || lower.contains("minute") || lower.contains("just now")) {
            return System.currentTimeMillis()
        }
        if (lower == "yesterday") {
            return System.currentTimeMillis() - 86_400_000L
        }

        val patterns = listOf(
            "MMM d, yyyy",
            "MMMM d, yyyy",
            "yyyy-MM-dd",
            "yyyy/MM/dd",
            "d MMM yyyy",
            "MMM d yyyy",
            "MM/dd/yyyy",
            "dd/MM/yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(cleaned)
                if (parsed != null) {
                    return parsed.time + 12L * 3600L * 1000L
                }
            } catch (_: Throwable) {
            }
        }
        return 0L
    }

    private fun formatDateAndYear(millis: Long): Pair<String, Int?> {
        if (millis <= 0L) return "" to null
        val zoned = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val yr = zoned.year.takeIf { it in 2008..2100 } ?: return "" to null
        val text = String.format(Locale.US, "%04d/%02d/%02d", yr, zoned.monthValue, zoned.dayOfMonth)
        return text to yr
    }

    private fun parseSizeBytes(raw: String): Long {
        if (raw.isBlank()) return 0L
        val match = Regex("([0-9]+(?:[.,][0-9]+)?)\\s*(GB|MB|KB|B)", RegexOption.IGNORE_CASE)
            .find(raw) ?: return 0L
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
        val multiplier = when (match.groupValues[2].uppercase(Locale.US)) {
            "GB" -> 1024.0 * 1024.0 * 1024.0
            "MB" -> 1024.0 * 1024.0
            "KB" -> 1024.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    // -------------------------------------------------------------------------
    // JavaScript Scripts (Download Triggers & Package-Verified APKPure Fallback)
    // -------------------------------------------------------------------------

    private const val NOT_INTERSTITIAL_CHECK =
        "(document.title||'').toLowerCase().indexOf('just a moment')===-1 && " +
        "(document.title||'').toLowerCase().indexOf('attention required')===-1"

    private const val UPTODOWN_HOOK_JS =
        """(function(){
            if (window.__appndroidHooked) return 'hooked';
            window.__appndroidHooked = true;
            window.__appndroidDwnUrl = '';
            function normDwn(v) {
                if (!v || typeof v !== 'string') return '';
                v = v.trim();
                if (!v) return '';
                if (v.indexOf('http') === 0) return v;
                if (v.indexOf('//') === 0) return 'https:' + v;
                return 'https://dw.uptodown.com/dwn/' + v.replace(/^\/+/, '');
            }
            function inspectText(t) {
                if (!t || typeof t !== 'string') return;
                if (t.indexOf('downloadURL') !== -1) {
                    try {
                        var j = JSON.parse(t);
                        var raw = j.downloadURL || (j.data && j.data.downloadURL) || '';
                        if (raw) window.__appndroidDwnUrl = normDwn(raw);
                    } catch (e) {}
                }
            }
            if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function() {
                    return origFetch.apply(this, arguments).then(function(resp) {
                        try { resp.clone().text().then(inspectText).catch(function(){}); } catch (e) {}
                        return resp;
                    });
                };
            }
            if (window.XMLHttpRequest) {
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function() {
                    this.addEventListener('load', function() {
                        try { inspectText(this.responseText); } catch (e) {}
                    });
                    return origSend.apply(this, arguments);
                };
            }
            if (window.HTMLAnchorElement) {
                var origClick = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function() {
                    try {
                        if (this.href && this.href.indexOf('/dwn/') !== -1) {
                            window.__appndroidDwnUrl = this.href;
                        }
                    } catch (e) {}
                    return origClick.apply(this, arguments);
                };
            }
            return 'hooked';
        })()"""

    private const val UPTODOWN_TRIGGER_DOWNLOAD_JS =
        """(function(){
            if (window.__appndroidDwnUrl) return window.__appndroidDwnUrl;
            var direct = document.querySelector('a[href*="uptodown.com/dwn/"], a[href*="uptodown.net/dwn/"]');
            if (direct && direct.href) return direct.href;
            var btn = document.querySelector('#detail-download-button, button.button.download, a.button.download');
            if (btn) {
                var dataUrl = (btn.getAttribute('data-url') || '').trim();
                if (dataUrl) {
                    if (dataUrl.indexOf('http') === 0) return dataUrl;
                    return 'https://dw.uptodown.com/dwn/' + dataUrl.replace(/^\/+/, '');
                }
                if (document.readyState !== 'loading') {
                    btn.click();
                    return 'clicked';
                }
            }
            return '';
        })()"""

    private fun buildApkPureReadyJs(pkgLower: String): String {
        val escaped = JSONObject.quote(pkgLower)
        return "(function(){ var p=$escaped; return ($NOT_INTERSTITIAL_CHECK && document.readyState!=='loading' && " +
            "Array.from(document.querySelectorAll('a[href*=\"'+p+'\"]')).some(function(a){ " +
            "return a.getAttribute('data-dt-version') || a.classList.contains('ver_download_link'); })) ? 'true' : 'false'; })()"
    }

    private fun buildApkPureExtractJs(pkgLower: String): String {
        val escaped = JSONObject.quote(pkgLower)
        return """(function(){
            var targetPkg = $escaped;
            var items = [];
            var seen = {};
            var anchors = Array.from(document.querySelectorAll('a[data-dt-version], .ver-wrap li a.ver_download_link'));
            for (var i = 0; i < anchors.length; i++) {
                var a = anchors[i];
                var href = (a.href || '').trim();
                var hrefLow = href.toLowerCase();
                var dtApp = (a.getAttribute('data-dt-app') || '').toLowerCase();
                if (dtApp === 'com.apkpure.aegon' || hrefLow.indexOf('com.apkpure.aegon') !== -1) continue;
                if (dtApp && dtApp !== targetPkg) continue;
                if (!dtApp && hrefLow.indexOf(targetPkg) === -1) continue;
                var container = a.closest('li') || a.parentElement || a;
                var v = (a.getAttribute('data-dt-version') || '').trim();
                if (!v) {
                    var vn = container.querySelector('.ver-item-n');
                    if (vn) v = vn.innerText.replace(/^V/i, '').trim();
                }
                var vc = parseInt(a.getAttribute('data-dt-versioncode') || '0', 10) || 0;
                var sz = parseInt(a.getAttribute('data-dt-filesize') || '0', 10) || 0;
                var sEl = container.querySelector('.ver-item-s');
                var dEl = container.querySelector('.update-on, .ver-item-date');
                var tEl = container.querySelector('.ver-item-t, .ver-item-type');
                var key = v + '|' + vc;
                if (v && href && !seen[key]) {
                    seen[key] = true;
                    items.push({
                        versionName: v,
                        versionCode: vc,
                        dateText: dEl ? dEl.innerText.trim() : '',
                        sizeBytes: sz,
                        sizeText: sEl ? sEl.innerText.trim() : '',
                        fileExtension: (tEl && tEl.innerText.toLowerCase().indexOf('xapk') !== -1) ? 'xapk' : 'apk',
                        pageUrl: href,
                        downloadUrl: ''
                    });
                }
            }
            var nextEl = document.querySelector('a.next, a[rel="next"], .paging a[href*="page="]');
            var nextUrl = (nextEl && nextEl.href) ? nextEl.href : '';
            return JSON.stringify({ href: window.location.href || '', items: items, nextUrl: nextUrl });
        })()"""
    }

    private const val APKPURE_TRIGGER_DOWNLOAD_JS =
        """(function(){
            var direct = document.querySelector('a[href*="d.apkpure.com/b/"], a[href*="d.apkpure.net/b/"], a[href*="winudf.com/b/"], a#download_link[href^="http"]');
            if (direct && direct.href) return direct.href;
            var btn = document.querySelector('a.download-start-btn, a.da, a#download_link');
            if (btn) {
                btn.click();
                return 'clicked';
            }
            return '';
        })()"""
}
