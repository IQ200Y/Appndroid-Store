package com.ios27.appstore.data.repos

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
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
import java.lang.ref.WeakReference
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

object DeepArchiveWebEngine {

    private const val PAGE_TIMEOUT_MS = 10_000L
    private const val DOWNLOAD_TIMEOUT_MS = 22_000L
    private const val APKCOMBO_TIMEOUT_MS = 35_000L
    private const val POLL_INTERVAL_MS = 350L
    private const val HEADER_TTL_MS = 30 * 60 * 1000L
    private const val MAX_HEADER_ENTRIES = 120
    private const val INITIAL_UPTODOWN_PAGES = 6
    private const val MORE_UPTODOWN_PAGES = 8
    private const val UPTODOWN_CONCURRENT_BATCH = 2

    private val webViewMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    @Volatile
    var lastResolveDiagnostic: String = ""

    private class NonInteractiveWebView(context: Context) : WebView(context) {
        override fun dispatchTouchEvent(ev: MotionEvent?): Boolean = false
        override fun onTouchEvent(event: MotionEvent?): Boolean = false
    }

    private class DownloadCaptureBridge(
        private val onUrlCaptured: (String) -> Unit
    ) {
        @JavascriptInterface
        fun onDownloadUrl(url: String?) {
            if (!url.isNullOrBlank()) {
                onUrlCaptured(url)
            }
        }
    }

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

    data class ApkComboResolvedDownload(
        val url: String,
        val isBundle: Boolean
    )

    private val verifiedSlugCache = ConcurrentHashMap<String, VerifiedUptodownApp>()
    private val downloadHeadersCache = ConcurrentHashMap<String, CachedDownloadHeaders>()

    fun ensureContext(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        findActivity(context)?.let { act ->
            if (!act.isFinishing && !act.isDestroyed) {
                activityRef = WeakReference(act)
            }
        }
    }

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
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

    suspend fun resolveVerifiedUptodownSlug(
        client: OkHttpClient,
        packageName: String,
        appTitle: String
    ): String? {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null
        return runCatching {
            resolveVerifiedUptodownApp(client, pkg, appTitle)?.slug
        }.getOrNull()
    }

    suspend fun resolveUptodownDownloadPage(
        context: Context,
        downloadPageUrl: String,
        client: OkHttpClient? = null
    ): String? {
        ensureContext(context)
        val targetPage = downloadPageUrl.trim()
        if (targetPage.isBlank()) return null

        if (isBinaryDownloadUrl(targetPage)) {
            return targetPage
        }

        if (client != null) {
            val fastUrl = tryResolveUptodownFastHttp(client, targetPage)
            if (!fastUrl.isNullOrBlank()) {
                return fastUrl
            }
        }

        val ctx = appContext ?: context.applicationContext
        return resolveViaOffscreenDownload(
            ctx = ctx,
            pageUrl = targetPage,
            hookJs = UPTODOWN_HOOK_JS,
            triggerJs = UPTODOWN_TRIGGER_DOWNLOAD_JS,
            isUptodown = true
        )
    }

    suspend fun resolveApkComboDownload(
        context: Context?,
        packageName: String,
        client: OkHttpClient? = null
    ): ApkComboResolvedDownload? {
        if (context != null) ensureContext(context)
        val pkg = packageName.trim()
        if (pkg.isBlank()) return null

        val supportedAbis = runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
        val primaryAbi = supportedAbis.firstOrNull().orEmpty()
        var initialCatalogUrl: String? = null
        var catalogBundleHint = false

        if (client != null) {
            val fast = tryResolveApkComboFastHttp(client, pkg, primaryAbi, supportedAbis)
            when (fast) {
                is ApkComboFastResult.Direct -> return fast.download
                is ApkComboFastResult.CatalogPage -> {
                    initialCatalogUrl = fast.pageUrl
                    catalogBundleHint = fast.isBundle
                }
                ApkComboFastResult.TerminalNotFound -> return null
                ApkComboFastResult.NeedsWebView -> Unit
            }
        }

        val ctx = appContext ?: context?.applicationContext ?: return null
        return resolveApkComboViaWebView(
            ctx = ctx,
            pkg = pkg,
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            initialCatalogUrl = initialCatalogUrl,
            initialCatalogBundleHint = catalogBundleHint
        )
    }

    private sealed class ApkComboFastResult {
        data class Direct(val download: ApkComboResolvedDownload) : ApkComboFastResult()
        data class CatalogPage(val pageUrl: String, val isBundle: Boolean) : ApkComboFastResult()
        data object TerminalNotFound : ApkComboFastResult()
        data object NeedsWebView : ApkComboFastResult()
    }

    private suspend fun tryResolveApkComboFastHttp(
        client: OkHttpClient,
        pkg: String,
        primaryAbi: String,
        supportedAbis: List<String>
    ): ApkComboFastResult = withContext(Dispatchers.IO) {
        val ua = cleanChromeUserAgent()
        val encodedPkg = URLEncoder.encode(pkg, "UTF-8")
        val encodedAbi = URLEncoder.encode(primaryAbi, "UTF-8")
        val apiUrl = "https://apkcombo.com/wp-json/apkcombo/v1/ajax" +
            "?action=apkcombo_dl&package=$encodedPkg&ui=en&lang=&device=phone&arches=$encodedAbi"
        val referer = "https://apkcombo.com/apk-downloader/"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", ua)
            .header("Accept", "application/json")
            .header("Referer", referer)
            .build()
        val body = try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext ApkComboFastResult.NeedsWebView
                resp.body.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return@withContext ApkComboFastResult.NeedsWebView
        }

        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: return@withContext ApkComboFastResult.NeedsWebView
        val status = root.optString("status", "").lowercase(Locale.US)
        when (status) {
            "ready" -> {
                val files = root.optJSONArray("files")
                val picked = pickBestApkComboFile(files, supportedAbis)
                if (picked != null) {
                    registerDownloadHeaders(
                        url = picked.url,
                        headers = mapOf("User-Agent" to ua, "Referer" to referer)
                    )
                    ApkComboFastResult.Direct(picked)
                } else {
                    ApkComboFastResult.NeedsWebView
                }
            }
            "catalog" -> {
                val cat = root.optJSONObject("catalog")
                val dl = cat?.optString("download", "")?.trim().orEmpty()
                val typeStr = cat?.optString("type", "")?.lowercase(Locale.US).orEmpty()
                val isBundle = typeStr.contains("xapk") || typeStr.contains("apks") || dl.contains(".xapk", true)
                if (dl.startsWith("http", true) && !isApkComboInstallerUrl(dl)) {
                    if (isApkComboDirectBinaryUrl(dl)) {
                        registerDownloadHeaders(
                            url = dl,
                            headers = mapOf("User-Agent" to ua, "Referer" to referer)
                        )
                        ApkComboFastResult.Direct(ApkComboResolvedDownload(dl, isBundle))
                    } else {
                        ApkComboFastResult.CatalogPage(dl, isBundle)
                    }
                } else {
                    ApkComboFastResult.NeedsWebView
                }
            }
            "failed" -> {
                val err = root.optString("error", "").lowercase(Locale.US)
                if (err == "not_found" || err == "blocked" || err == "too_large" || err == "invalid") {
                    ApkComboFastResult.TerminalNotFound
                } else {
                    ApkComboFastResult.NeedsWebView
                }
            }
            else -> ApkComboFastResult.NeedsWebView
        }
    }

    private fun pickBestApkComboFile(
        files: JSONArray?,
        supportedAbis: List<String>
    ): ApkComboResolvedDownload? {
        if (files == null || files.length() == 0) return null
        val abiPriority = if (supportedAbis.isNotEmpty()) {
            supportedAbis.map { it.lowercase(Locale.US) }
        } else {
            listOf("arm64-v8a", "armeabi-v7a")
        }

        var bestUrl = ""
        var bestBundle = false
        var bestScore = Int.MIN_VALUE

        for (i in 0 until files.length()) {
            val obj = files.optJSONObject(i) ?: continue
            val url = obj.optString("url", "").trim()
            if (!url.startsWith("http", true) || isApkComboInstallerUrl(url)) continue
            val archRaw = obj.optString("arch", "").lowercase(Locale.US)
            val typeRaw = obj.optString("type", "").lowercase(Locale.US)
            val isBundle = typeRaw.contains("xapk") || typeRaw.contains("apks") ||
                url.contains(".xapk", true) || url.contains(".apks", true)

            var score = 0
            val archParts = archRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (archParts.isEmpty() || archRaw.contains("universal")) {
                score += 50
            } else {
                val matchIdx = abiPriority.indexOfFirst { abi -> archParts.any { it == abi } }
                if (matchIdx == 0) score += 100
                else if (matchIdx > 0) score += 70 - matchIdx * 10
                else score -= 50
            }
            if (typeRaw == "apk") score += 10
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
                bestBundle = isBundle
            }
        }
        return if (bestUrl.isNotBlank()) ApkComboResolvedDownload(bestUrl, bestBundle) else null
    }

    private fun isApkComboInstallerUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("com.apkcombo.installer") || lower.contains("apkcombo-installer")
    }

    private fun isApkComboDirectBinaryUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        if (isApkComboInstallerUrl(url)) return false
        val lower = url.lowercase(Locale.US)
        val path = lower.substringBefore('?')
        if (path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".png") ||
            path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ||
            path.endsWith(".svg") || path.endsWith(".woff") || path.endsWith(".woff2") ||
            path.endsWith(".ico") || path.endsWith(".html") ||
            lower.contains("/wp-json/") || lower.contains("/wp-content/") ||
            lower.contains("challenges.cloudflare.com")
        ) {
            return false
        }
        return path.endsWith(".apk") ||
            path.endsWith(".xapk") ||
            path.endsWith(".apks") ||
            path.endsWith(".apkm") ||
            lower.contains("r2.apkcombo.com/") ||
            lower.contains("download.apkcombo.com/") ||
            lower.contains(".r2.cloudflarestorage.com/") ||
            lower.contains(".gvt1.com/") ||
            (lower.contains("apkcombo.com/") && (lower.contains("/d/") || lower.contains("download=") || lower.contains("file=")))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun resolveApkComboViaWebView(
        ctx: Context,
        pkg: String,
        primaryAbi: String,
        supportedAbis: List<String>,
        initialCatalogUrl: String? = null,
        initialCatalogBundleHint: Boolean = false
    ): ApkComboResolvedDownload? = webViewMutex.withLock {
        var webView: WebView? = null
        val encodedPkg = URLEncoder.encode(pkg, "UTF-8")
        val encodedAbi = URLEncoder.encode(primaryAbi, "UTF-8")
        val startUrl = initialCatalogUrl?.takeIf { it.startsWith("http", true) }
            ?: buildString {
                append("https://apkcombo.com/apk-downloader/#package=").append(encodedPkg)
                if (encodedAbi.isNotBlank()) append("&arches=").append(encodedAbi)
            }
        val activePageUrl = AtomicReference(startUrl)
        val bundleHint = AtomicBoolean(initialCatalogBundleHint)
        val hookJs = buildApkComboHookJs(supportedAbis)
        try {
            val ua = cleanChromeUserAgent(ctx)
            val captured = CompletableDeferred<ApkComboResolvedDownload>()

            fun captureApkComboUrl(rawUrl: String, effectiveUa: String, isBundleOverride: Boolean? = null) {
                val clean = rawUrl.trim()
                    .replace("\\/", "/")
                    .replace("\\u0026", "&")
                    .replace("&amp;", "&")
                if (!clean.startsWith("http", true) || isApkComboInstallerUrl(clean)) return
                if (!isLikelyTrustedDownloadUrl(clean)) return
                if (clean.contains("/wp-json/", true) || clean.contains("/apk-downloader/", true)) return
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                val currentRef = activePageUrl.get()
                val mergedCookies = collectMergedCookies(cm, currentRef, clean)
                registerDownloadHeaders(
                    url = clean,
                    headers = buildMap {
                        put("User-Agent", effectiveUa.ifBlank { ua })
                        put("Referer", currentRef)
                        if (mergedCookies.isNotBlank()) put("Cookie", mergedCookies)
                    }
                )
                val isBundle = isBundleOverride ?: (
                    bundleHint.get() ||
                        clean.contains(".xapk", true) ||
                        clean.contains(".apks", true)
                    )
                captured.complete(ApkComboResolvedDownload(clean, isBundle))
            }

            val created = withContext(Dispatchers.Main) {
                runCatching {
                    createConfiguredWebView(ctx, ua, forDownloadResolution = true).also { wv ->
                        wv.addJavascriptInterface(
                            DownloadCaptureBridge { payload ->
                                val parsed = runCatching { JSONObject(payload) }.getOrNull()
                                if (parsed != null) {
                                    val u = parsed.optString("url", "")
                                    val t = parsed.optString("type", "").lowercase(Locale.US)
                                    captureApkComboUrl(u, ua, t.contains("xapk") || t.contains("apks"))
                                } else {
                                    captureApkComboUrl(payload, ua)
                                }
                            },
                            "__appndroidBridge"
                        )

                        wv.setDownloadListener { dlUrl, userAgent, contentDisposition, mimeType, _ ->
                            if (!dlUrl.isNullOrBlank()) {
                                val disp = contentDisposition.orEmpty().lowercase(Locale.US)
                                val mime = mimeType.orEmpty().lowercase(Locale.US)
                                val isBundle = bundleHint.get() ||
                                    disp.contains(".xapk") || disp.contains(".apks") ||
                                    dlUrl.contains(".xapk", true) || dlUrl.contains(".apks", true) ||
                                    mime.contains("xapk")
                                captureApkComboUrl(dlUrl, userAgent ?: ua, isBundle)
                            }
                        }

                        wv.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: android.graphics.Bitmap?
                            ) {
                                super.onPageStarted(view, url, favicon)
                                if (view != null) {
                                    runCatching { view.evaluateJavascript(hookJs, null) }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (view != null) {
                                    runCatching { view.evaluateJavascript(hookJs, null) }
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (isApkComboDirectBinaryUrl(reqUrl)) {
                                    captureApkComboUrl(reqUrl, ua)
                                    return true
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (isApkComboDirectBinaryUrl(reqUrl)) {
                                    captureApkComboUrl(reqUrl, ua)
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                if (shouldBlockOnlyAdsAndTrackers(reqUrl)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        wv.loadUrl(startUrl)
                    }
                }.getOrNull()
            } ?: return@withLock null
            webView = created

            withTimeoutOrNull(APKCOMBO_TIMEOUT_MS) {
                var navigatedToCatalog = initialCatalogUrl != null
                var catalogClickSent = false

                while (!captured.isCompleted) {
                    delay(350L)
                    if (captured.isCompleted) break

                    evaluateJs(created, hookJs)

                    val directJson = evaluateJs(created, "window.__appndroidAkReady || ''")
                    if (!directJson.isNullOrBlank()) {
                        val obj = runCatching { JSONObject(directJson) }.getOrNull()
                        val u = obj?.optString("url", "").orEmpty()
                        val t = obj?.optString("type", "").orEmpty().lowercase(Locale.US)
                        if (u.startsWith("http", true)) {
                            captureApkComboUrl(u, ua, t.contains("xapk") || t.contains("apks"))
                            if (captured.isCompleted) break
                        }
                    }

                    val failErr = evaluateJs(created, "window.__appndroidAkFail || ''")
                    if (!failErr.isNullOrBlank()) {
                        return@withTimeoutOrNull null
                    }

                    if (!navigatedToCatalog) {
                        val catJson = evaluateJs(created, "window.__appndroidAkCatalog || ''")
                        if (!catJson.isNullOrBlank()) {
                            val obj = runCatching { JSONObject(catJson) }.getOrNull()
                            val catUrl = obj?.optString("download", "").orEmpty().trim()
                            val catType = obj?.optString("type", "").orEmpty().lowercase(Locale.US)
                            if (catType.contains("xapk") || catType.contains("apks")) {
                                bundleHint.set(true)
                            }
                            if (catUrl.startsWith("http", true) && !isApkComboInstallerUrl(catUrl)) {
                                if (isApkComboDirectBinaryUrl(catUrl)) {
                                    captureApkComboUrl(catUrl, ua, bundleHint.get())
                                    if (captured.isCompleted) break
                                } else {
                                    navigatedToCatalog = true
                                    activePageUrl.set(catUrl)
                                    withContext(Dispatchers.Main) {
                                        runCatching { created.loadUrl(catUrl) }
                                    }
                                    continue
                                }
                            }
                        }
                    } else if (!catalogClickSent) {
                        val clickRes = evaluateJs(created, APKCOMBO_CATALOG_CLICK_JS)
                        when {
                            clickRes == "clicked" -> catalogClickSent = true
                            clickRes != null && clickRes.startsWith("http", true) -> {
                                captureApkComboUrl(clickRes, ua, bundleHint.get())
                            }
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
                triggerJs = UPTODOWN_TRIGGER_DOWNLOAD_JS,
                isUptodown = true
            )
            DownloadSourceId.APKPURE -> resolveViaOffscreenDownload(
                ctx = ctx,
                pageUrl = targetPage,
                hookJs = null,
                triggerJs = APKPURE_TRIGGER_DOWNLOAD_JS,
                isUptodown = false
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

        val btnTagFirst = Regex(
            """<[^>]*id=["']detail-download-button["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.value.orEmpty()
        val directMatch = Regex(
            """https://dw\.uptodown\.(?:com|net)/dwn/[^\s"'<>]+""",
            RegexOption.IGNORE_CASE
        ).find(btnTagFirst)?.value?.trim()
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

    private fun normalizeUptodownDwnUrl(raw: String, allowAnyHttpDownload: Boolean = false): String? {
        val clean = raw.trim()
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")
        if (clean.isBlank() || clean == "null" || clean == "undefined") return null
        return when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> {
                if (isBinaryDownloadUrl(clean) || (allowAnyHttpDownload && isLikelyTrustedDownloadUrl(clean))) {
                    clean
                } else {
                    null
                }
            }
            clean.startsWith("//") -> {
                val full = "https:$clean"
                if (isBinaryDownloadUrl(full) || (allowAnyHttpDownload && isLikelyTrustedDownloadUrl(full))) {
                    full
                } else {
                    null
                }
            }
            clean.length >= 12 && !clean.contains(" ") && !clean.startsWith("javascript:") -> {
                "https://dw.uptodown.com/dwn/${clean.trimStart('/')}"
            }
            else -> null
        }
    }

    private fun isLikelyTrustedDownloadUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = lower.substringBefore('?')
        if (path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".png") ||
            path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ||
            path.endsWith(".svg") || path.endsWith(".woff") || path.endsWith(".woff2") ||
            path.endsWith(".ico") || path.endsWith(".html")
        ) {
            return false
        }
        return !lower.contains("challenges.cloudflare.com") &&
            !lower.contains("/download-url") &&
            !lower.endsWith("/android/download")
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
    // Offscreen WebView Execution (Attached Invisible Surface for Turnstile)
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
                    createConfiguredWebView(ctx, ua, forDownloadResolution = false).also { wv ->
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
        triggerJs: String,
        isUptodown: Boolean = false
    ): String? = webViewMutex.withLock {
        var webView: WebView? = null
        val diagEvents = java.util.Collections.synchronizedList(mutableListOf<String>())
        val attachedActivity = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed } != null
        lastResolveDiagnostic = ""
        val versionedUtdMatch = if (isUptodown) {
            Regex("""^(https://[a-z0-9-]+\.en\.uptodown\.com/android/download)/(\d+)/?$""", RegexOption.IGNORE_CASE)
                .find(pageUrl.trim())
        } else {
            null
        }
        val fallbackBaseDownloadUrl = versionedUtdMatch?.groupValues?.getOrNull(1)
        val requestedUtdFileId = versionedUtdMatch?.groupValues?.getOrNull(2).orEmpty()
        val activePageUrl = AtomicReference(pageUrl)
        val mainFrameHttp404 = AtomicBoolean(false)
        try {
            val ua = cleanChromeUserAgent(ctx)
            val captured = CompletableDeferred<String>()

            fun captureDownloadUrl(
                rawUrl: String,
                effectiveUa: String,
                fromTrustedHook: Boolean = false
            ) {
                val normalized = normalizeUptodownDwnUrl(rawUrl, allowAnyHttpDownload = fromTrustedHook)
                    ?: rawUrl.trim().takeIf {
                        isBinaryDownloadUrl(it) || (fromTrustedHook && isLikelyTrustedDownloadUrl(it))
                    }
                    ?: return
                val cm = runCatching { CookieManager.getInstance() }.getOrNull()
                val currentPageUrl = activePageUrl.get()
                val mergedCookies = collectMergedCookies(cm, currentPageUrl, normalized)
                registerDownloadHeaders(
                    url = normalized,
                    headers = buildMap {
                        put("User-Agent", effectiveUa.ifBlank { ua })
                        put("Referer", currentPageUrl)
                        if (mergedCookies.isNotBlank()) put("Cookie", mergedCookies)
                    }
                )
                captured.complete(normalized)
            }

            val created = withContext(Dispatchers.Main) {
                runCatching {
                    createConfiguredWebView(ctx, ua, forDownloadResolution = true).also { wv ->
                        if (!hookJs.isNullOrBlank()) {
                            wv.addJavascriptInterface(
                                DownloadCaptureBridge { foundUrl ->
                                    captureDownloadUrl(foundUrl, ua, fromTrustedHook = true)
                                },
                                "__appndroidBridge"
                            )
                        }

                        wv.setDownloadListener { dlUrl, userAgent, _, _, _ ->
                            if (!dlUrl.isNullOrBlank()) {
                                captureDownloadUrl(dlUrl, userAgent ?: ua, fromTrustedHook = true)
                            }
                        }

                        wv.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: android.graphics.Bitmap?
                            ) {
                                super.onPageStarted(view, url, favicon)
                                if (!hookJs.isNullOrBlank() && view != null) {
                                    runCatching { view.evaluateJavascript(hookJs, null) }
                                }
                            }

                            override fun onLoadResource(view: WebView?, url: String?) {
                                super.onLoadResource(view, url)
                                if (!hookJs.isNullOrBlank() && view != null && !url.isNullOrBlank()) {
                                    if (url.contains("download", ignoreCase = true) ||
                                        url.contains("turnstile", ignoreCase = true)
                                    ) {
                                        runCatching { view.evaluateJavascript(hookJs, null) }
                                    }
                                }
                            }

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
                                if (shouldBlockOnlyAdsAndTrackers(reqUrl)) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: android.webkit.WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    diagEvents.add("mainErr=${error?.errorCode}:${error?.description}")
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                val u = request?.url?.toString().orEmpty()
                                val code = errorResponse?.statusCode ?: 0
                                if (request?.isForMainFrame == true && code == 404) {
                                    mainFrameHttp404.set(true)
                                }
                                if (request?.isForMainFrame == true || u.contains("download-url") || u.contains("turnstile")) {
                                    diagEvents.add("http$code@${u.substringAfter("://").take(38)}")
                                }
                            }
                        }

                        wv.loadUrl(pageUrl)
                    }
                }.getOrNull()
            } ?: return@withLock null
            webView = created

            var hookInstalled = false
            var clickCount = 0
            var fallbackZeroTriggered = false
            var fallbackBaseLoaded = false
            var lastTriggerRes = ""
            var terminalFailureReason = ""
            val resolved = withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                var ticksSinceLastClick = 0
                var startedAtMs = System.currentTimeMillis()

                while (!captured.isCompleted) {
                    delay(320L)
                    if (captured.isCompleted) break

                    if (isUptodown && mainFrameHttp404.get()) {
                        if (!fallbackBaseLoaded && !fallbackBaseDownloadUrl.isNullOrBlank()) {
                            fallbackBaseLoaded = true
                            mainFrameHttp404.set(false)
                            activePageUrl.set(fallbackBaseDownloadUrl)
                            hookInstalled = false
                            clickCount = 0
                            fallbackZeroTriggered = false
                            ticksSinceLastClick = 0
                            startedAtMs = System.currentTimeMillis()
                            diagEvents.add("fb->base")
                            withContext(Dispatchers.Main) {
                                runCatching { created.loadUrl(fallbackBaseDownloadUrl) }
                            }
                            continue
                        } else {
                            terminalFailureReason = "HTTP 404 (version page unavailable on Uptodown)"
                            return@withTimeoutOrNull null
                        }
                    }

                    if (!hookInstalled && !hookJs.isNullOrBlank()) {
                        val hookState = evaluateJs(created, hookJs)
                        if (hookState == "hooked") {
                            hookInstalled = true
                        }
                    }

                    if (!hookJs.isNullOrBlank()) {
                        val hookedUrl = evaluateJs(created, "window.__appndroidDwnUrl || ''")
                        if (!hookedUrl.isNullOrBlank()) {
                            captureDownloadUrl(hookedUrl, ua, fromTrustedHook = true)
                            if (captured.isCompleted) break
                        }
                        if (isUptodown) {
                            val postFail = evaluateJs(created, "window.__appndroidPostFailed || ''")
                            if (!postFail.isNullOrBlank()) {
                                delay(900L)
                                if (captured.isCompleted) break
                                return@withTimeoutOrNull null
                            }
                            if (clickCount > 0) {
                                // Auto-confirm PEGI-18 / download alert dialog injected asynchronously by /ajax/app/{id}/pop-ups
                                val popupRes = evaluateJs(created, UPTODOWN_CONFIRM_POPUP_JS)
                                if (popupRes == "popup_confirmed") {
                                    ticksSinceLastClick = 0
                                }
                            }
                        }
                    }

                    ticksSinceLastClick += 1
                    val elapsedMs = System.currentTimeMillis() - startedAtMs

                    var forceFallbackClick = false
                    if (isUptodown && !fallbackZeroTriggered && clickCount > 0) {
                        val needFallback = evaluateJs(created, "window.__appndroidFallbackZero ? '1' : '0'")
                        if (needFallback == "1") {
                            fallbackZeroTriggered = true
                            // Allow download.js's `ke` finally block (`we = false`) to settle before re-clicking
                            delay(550L)
                            if (captured.isCompleted) break
                            forceFallbackClick = true
                        }
                    }

                    val shouldAttemptTrigger = if (isUptodown) {
                        forceFallbackClick ||
                            (clickCount == 0) ||
                            (clickCount == 1 && !fallbackZeroTriggered && ticksSinceLastClick >= 22)
                    } else {
                        clickCount == 0 || (clickCount < 4 && ticksSinceLastClick >= 6)
                    }

                    if (shouldAttemptTrigger) {
                        val effectiveTrigger = if (isUptodown) {
                            val fileIdToInject = if (fallbackBaseLoaded) requestedUtdFileId else ""
                            triggerJs
                                .replace("__ELAPSED_MS__", elapsedMs.toString())
                                .replace("__OVERRIDE_FILE_ID__", JSONObject.quote(fileIdToInject))
                        } else {
                            triggerJs
                        }
                        val triggerRes = evaluateJs(created, effectiveTrigger)
                        lastTriggerRes = triggerRes.orEmpty()
                        when {
                            triggerRes == "page_404" -> {
                                if (isUptodown && !fallbackBaseLoaded && !fallbackBaseDownloadUrl.isNullOrBlank()) {
                                    fallbackBaseLoaded = true
                                    mainFrameHttp404.set(false)
                                    activePageUrl.set(fallbackBaseDownloadUrl)
                                    hookInstalled = false
                                    clickCount = 0
                                    fallbackZeroTriggered = false
                                    ticksSinceLastClick = 0
                                    startedAtMs = System.currentTimeMillis()
                                    diagEvents.add("js404->base")
                                    withContext(Dispatchers.Main) {
                                        runCatching { created.loadUrl(fallbackBaseDownloadUrl) }
                                    }
                                } else {
                                    terminalFailureReason = "Uptodown 404 (removed/unavailable)"
                                    return@withTimeoutOrNull null
                                }
                            }
                            triggerRes == "external_gplay" -> {
                                terminalFailureReason = "Google Play redirect only on Uptodown"
                                return@withTimeoutOrNull null
                            }
                            triggerRes == "btn_inactive" -> {
                                terminalFailureReason = "Download disabled on Uptodown"
                                return@withTimeoutOrNull null
                            }
                            triggerRes == "clicked" || triggerRes == "clicked_1" || triggerRes == "clicked_0" -> {
                                clickCount += 1
                                ticksSinceLastClick = 0
                            }
                            triggerRes == "popup_confirmed" -> {
                                ticksSinceLastClick = 0
                            }
                            triggerRes == "waiting" || triggerRes.isNullOrBlank() -> Unit
                            else -> {
                                captureDownloadUrl(triggerRes, ua, fromTrustedHook = true)
                            }
                        }
                    }
                }
                captured.await()
            }
            if (resolved.isNullOrBlank() && isUptodown) {
                val jsDiag = withTimeoutOrNull(1_500L) {
                    evaluateJs(created, UPTODOWN_DIAG_SNAPSHOT_JS)
                }.orEmpty()
                val summary = if (terminalFailureReason.isNotBlank()) {
                    terminalFailureReason
                } else if (jsDiag.isNotBlank()) {
                    jsDiag
                } else {
                    buildString {
                        append("act=").append(if (attachedActivity) "1" else "0")
                        append(" clk=").append(clickCount)
                        append(" tr=").append(lastTriggerRes.take(14))
                        if (diagEvents.isNotEmpty()) {
                            append(" wv=").append(diagEvents.takeLast(2).joinToString(","))
                        }
                    }
                }
                lastResolveDiagnostic = summary
                runCatching { Log.e("DeepArchiveDiag", "UPTODOWN_FAIL: $summary") }
            }
            resolved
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

    private fun collectMergedCookies(
        cm: CookieManager?,
        pageUrl: String,
        downloadUrl: String
    ): String {
        if (cm == null) return ""
        val cookieMap = LinkedHashMap<String, String>()
        val urls = buildList {
            if (pageUrl.contains("uptodown.", ignoreCase = true) ||
                downloadUrl.contains("uptodown.", ignoreCase = true)
            ) {
                add("https://en.uptodown.com/")
                add("https://uptodown.com/")
            }
            if (pageUrl.contains("apkcombo.", ignoreCase = true) ||
                downloadUrl.contains("apkcombo.", ignoreCase = true)
            ) {
                add("https://apkcombo.com/")
            }
            add(pageUrl)
            add(downloadUrl)
        }
        for (u in urls) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            for (part in raw.split(';')) {
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    val key = trimmed.substring(0, eq).trim()
                    val value = trimmed.substring(eq + 1).trim()
                    if (key.isNotEmpty()) {
                        cookieMap[key] = value
                    }
                }
            }
        }
        return cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        ctx: Context,
        userAgent: String,
        forDownloadResolution: Boolean
    ): WebView {
        val liveActivity = if (forDownloadResolution) {
            activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        } else {
            null
        }
        val webViewContext = liveActivity ?: ctx
        val wv: WebView = if (forDownloadResolution) {
            NonInteractiveWebView(webViewContext)
        } else {
            WebView(webViewContext)
        }

        if (forDownloadResolution && liveActivity != null) {
            val decor = liveActivity.window?.decorView as? ViewGroup
            if (decor != null) {
                wv.alpha = 0.001f
                wv.visibility = View.VISIBLE
                wv.isFocusable = false
                wv.isFocusableInTouchMode = false
                wv.isClickable = false
                wv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                decor.addView(
                    wv,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            } else {
                layoutDetachedWebView(wv, 1080, 1920)
            }
        } else {
            wv.setLayerType(View.LAYER_TYPE_NONE, null)
            layoutDetachedWebView(wv, 360, 640)
        }

        wv.webChromeClient = WebChromeClient()
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = forDownloadResolution
            loadsImagesAutomatically = forDownloadResolution
            blockNetworkImage = !forDownloadResolution
            useWideViewPort = forDownloadResolution
            loadWithOverviewMode = forDownloadResolution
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
        runCatching {
            wv.onResume()
            wv.resumeTimers()
        }
        return wv
    }

    private fun layoutDetachedWebView(wv: WebView, widthPx: Int, heightPx: Int) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        wv.measure(widthSpec, heightSpec)
        wv.layout(0, 0, widthPx, heightPx)
    }

    private fun destroyWebViewSafely(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.onPause()
            webView.setDownloadListener(null)
            webView.removeJavascriptInterface("__appndroidBridge")
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            (webView.parent as? ViewGroup)?.removeView(webView)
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
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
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
        if (lower.contains("uptodown-android") || lower.contains("uptodown-app-store") || lower.contains("com.uptodown")) {
            return false
        }
        return lower.contains("uptodown.com/dwn/") ||
            lower.contains("uptodown.net/dwn/") ||
            lower.contains("://dw.uptodown.") ||
            lower.contains("winudf.com/b/") ||
            lower.contains("d.apkpure.com/b/") ||
            lower.contains("d.apkpure.net/b/") ||
            lower.contains("download.apkpure.com/") ||
            path.endsWith(".apk") ||
            path.endsWith(".xapk") ||
            path.endsWith(".apks") ||
            path.endsWith(".apkm")
    }

    private fun shouldBlockOnlyAdsAndTrackers(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase(Locale.US)
        val host = runCatching { Uri.parse(lower).host.orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        return host.contains("doubleclick") ||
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
            host.contains("rubiconproject") ||
            host.contains("scorecardresearch") ||
            host.contains("quantserve")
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
        if (shouldBlockOnlyAdsAndTrackers(lower)) {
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
            window.__appndroidPostInFlight = false;
            window.__appndroidPostFailed = '';
            window.__appndroidReqInfo = '';
            window.__appndroidAttemptMode = '1';
            window.__appndroidFallbackZero = false;
            window.__appndroidDiag = { posts: [], errs: [] };
            window.addEventListener('error', function(e) {
                try { window.__appndroidDiag.errs.push(String(e.message || 'err').slice(0, 48)); } catch (_) {}
            });
            function isStorePromoUrl(u) {
                var low = String(u || '').toLowerCase();
                return low.indexOf('uptodown-android') !== -1 ||
                    low.indexOf('uptodown-app-store') !== -1 ||
                    low.indexOf('com.uptodown') !== -1;
            }
            function summarizeReqBody(body) {
                if (!body) return 'empty';
                try {
                    if (typeof body === 'string') {
                        var t = body.trim();
                        if (t.charCodeAt(0) === 123) {
                            var o = JSON.parse(t);
                            var tok = o.token || o.turnstileToken || o.cfToken || '';
                            var ox = (typeof o.onlyXapk !== 'undefined') ? String(o.onlyXapk) : 'na';
                            return 'j:' + Object.keys(o).join(',') + ':tk' + String(tok).length + ':ox=' + ox;
                        }
                        return 's:' + t.slice(0, 36);
                    }
                    if (typeof FormData !== 'undefined' && body instanceof FormData) {
                        var parts = [];
                        body.forEach(function(v, k) {
                            parts.push(k + '=' + (k.toLowerCase().indexOf('tok') !== -1 ? ('len' + String(v).length) : String(v).slice(0, 12)));
                        });
                        return 'fd:' + parts.join(',');
                    }
                    if (typeof URLSearchParams !== 'undefined' && body instanceof URLSearchParams) {
                        return 'usp:' + body.toString().slice(0, 36);
                    }
                    return typeof body;
                } catch (e) {
                    return 'err';
                }
            }
            function emitUrl(u) {
                if (!u || typeof u !== 'string') return;
                u = u.trim().replace(/\\\//g, '/');
                if (!u || isStorePromoUrl(u)) return;
                if (u.indexOf('//') === 0) u = 'https:' + u;
                if (u.indexOf('http') !== 0) {
                    u = 'https://dw.uptodown.com/dwn/' + u.replace(/^\/+/, '');
                }
                if (isStorePromoUrl(u)) return;
                window.__appndroidDwnUrl = u;
                try {
                    if (window.__appndroidBridge && window.__appndroidBridge.onDownloadUrl) {
                        window.__appndroidBridge.onDownloadUrl(u);
                    }
                } catch (e) {}
            }
            function recordDwnFailure(tag) {
                window.__appndroidDiag.posts.push(tag);
                if (window.__appndroidAttemptMode === '1' && !window.__appndroidFallbackZero) {
                    window.__appndroidFallbackZero = true;
                } else {
                    window.__appndroidPostFailed = tag;
                }
            }
            function recordDwnResponse(kind, status, txt) {
                var rawTxt = String(txt || '');
                try {
                    var j = JSON.parse(rawTxt);
                    var url = j.downloadURL || j.downloadUrl ||
                        (j.data && (j.data.downloadURL || j.data.downloadUrl || j.data.url)) ||
                        (typeof j.data === 'string' && j.data.indexOf('/dwn/') !== -1 ? j.data : '') || '';
                    if (url) {
                        emitUrl(url);
                        return;
                    }
                    if (status >= 400 || j.success === 0 || j.errorCode) {
                        var msg = String(j.errorMsg || j.message || j.error || rawTxt).slice(0, 64);
                        var code = (typeof j.errorCode !== 'undefined') ? ('(' + j.errorCode + ')') : '';
                        recordDwnFailure(kind + status + code + ':' + msg);
                        return;
                    }
                } catch (e) {}
                inspectText(rawTxt);
                if (status >= 400 && !window.__appndroidDwnUrl) {
                    recordDwnFailure(kind + status + ':' + rawTxt.slice(0, 64));
                }
            }
            function inspectText(t) {
                if (!t || typeof t !== 'string') return;
                var unescaped = t.replace(/\\\//g, '/');
                if (unescaped.indexOf('downloadURL') !== -1 || unescaped.indexOf('downloadUrl') !== -1 || unescaped.indexOf('/dwn/') !== -1) {
                    try {
                        var j = JSON.parse(t);
                        var raw = j.downloadURL || j.downloadUrl ||
                            (j.data && (j.data.downloadURL || j.data.downloadUrl || j.data.url)) ||
                            (typeof j.data === 'string' && j.data.indexOf('/dwn/') !== -1 ? j.data : '') || '';
                        if (raw) {
                            emitUrl(raw);
                            return;
                        }
                    } catch (e) {}
                    var m = unescaped.match(/https?:\/\/dw\.uptodown\.(?:com|net)\/dwn\/[^\s"'<>\\]+/i);
                    if (m && m[0]) {
                        emitUrl(m[0]);
                    }
                }
            }
            if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                    var reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : '');
                    var isDwnEndpoint = reqUrl && reqUrl.indexOf('download-url') !== -1;
                    if (isDwnEndpoint) {
                        window.__appndroidPostInFlight = true;
                        window.__appndroidReqInfo = summarizeReqBody(init && init.body);
                    }
                    return origFetch.apply(this, arguments).then(function(resp) {
                        if (isDwnEndpoint) window.__appndroidPostInFlight = false;
                        try {
                            var st = resp.status;
                            resp.clone().text().then(function(txt) {
                                if (isDwnEndpoint) {
                                    recordDwnResponse('F', st, txt);
                                } else {
                                    inspectText(txt);
                                }
                            }).catch(function(){});
                        } catch (e) {}
                        return resp;
                    }, function(err) {
                        if (isDwnEndpoint) {
                            window.__appndroidPostInFlight = false;
                            recordDwnFailure('FERR:' + String(err).slice(0, 48));
                        }
                        throw err;
                    });
                };
            }
            if (window.XMLHttpRequest) {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this.__appndroidUrl = url || '';
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function(body) {
                    var isDwnEndpoint = this.__appndroidUrl && String(this.__appndroidUrl).indexOf('download-url') !== -1;
                    if (isDwnEndpoint) {
                        window.__appndroidPostInFlight = true;
                        window.__appndroidReqInfo = summarizeReqBody(body);
                    }
                    this.addEventListener('load', function() {
                        if (isDwnEndpoint) {
                            window.__appndroidPostInFlight = false;
                            recordDwnResponse('X', this.status, this.responseText);
                        } else {
                            try { inspectText(this.responseText); } catch (e) {}
                        }
                    });
                    this.addEventListener('error', function() {
                        if (isDwnEndpoint) {
                            window.__appndroidPostInFlight = false;
                            recordDwnFailure('XERR');
                        }
                    });
                    return origSend.apply(this, arguments);
                };
            }
            if (window.HTMLAnchorElement) {
                var origClick = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function() {
                    try {
                        if (this.href && (this.href.indexOf('/dwn/') !== -1 || this.href.indexOf('dw.uptodown.') !== -1)) {
                            emitUrl(this.href);
                        }
                    } catch (e) {}
                    return origClick.apply(this, arguments);
                };
            }
            return 'hooked';
        })()"""

    private const val UPTODOWN_CONFIRM_POPUP_JS =
        """(function(){
            var dlg = document.querySelector('#pop-up-download-alerts[open], dialog#pop-up-download-alerts');
            if (!dlg) return '';
            var okBtn = dlg.querySelector('#primary-button-pop-up');
            if (okBtn && !okBtn.__appndroidClicked) {
                okBtn.__appndroidClicked = true;
                okBtn.click();
                return 'popup_confirmed';
            }
            return '';
        })()"""

    private const val UPTODOWN_TRIGGER_DOWNLOAD_JS =
        """(function(){
            var elapsed = __ELAPSED_MS__;
            var overrideFileId = __OVERRIDE_FILE_ID__;
            if (window.__appndroidDwnUrl) return window.__appndroidDwnUrl;
            var titleLow = String(document.title || '').toLowerCase();
            if (titleLow.indexOf('404') !== -1 && document.readyState !== 'loading') {
                return 'page_404';
            }
            var consent = document.querySelector('#onetrust-accept-btn-handler, #didomi-notice-agree-button');
            if (consent && consent.offsetParent !== null) {
                try { consent.click(); } catch (e) {}
            }
            var dlg = document.querySelector('#pop-up-download-alerts[open], dialog#pop-up-download-alerts');
            if (dlg) {
                var okBtn = dlg.querySelector('#primary-button-pop-up');
                if (okBtn && !okBtn.__appndroidClicked) {
                    okBtn.__appndroidClicked = true;
                    okBtn.click();
                    return 'popup_confirmed';
                }
            }
            if (window.__appndroidPostInFlight) return 'waiting';
            var btn = document.querySelector('#detail-download-button');
            if (!btn) {
                var candidates = document.querySelectorAll('button.button.download, a.button.download');
                for (var i = 0; i < candidates.length; i++) {
                    var c = candidates[i];
                    var href = (c.getAttribute('href') || '').toLowerCase();
                    var txt = (c.innerText || '').toLowerCase();
                    if (href.indexOf('uptodown-android') !== -1 || txt.indexOf('uptodown app store') !== -1) continue;
                    if (c.getAttribute('data-file-id') || c.getAttribute('data-app-id')) {
                        btn = c;
                        break;
                    }
                }
            }
            if (!btn) {
                if (document.readyState === 'complete') {
                    if (document.querySelector('#btn-inactive')) return 'btn_inactive';
                    if (document.querySelector('#gplay-button, #gplay-url')) return 'external_gplay';
                }
                return 'waiting';
            }
            var dataUrl = (btn.getAttribute('data-url') || '').trim();
            if (dataUrl && dataUrl.toLowerCase().indexOf('uptodown-android') === -1) {
                if (dataUrl.indexOf('http') === 0) return dataUrl;
                return 'https://dw.uptodown.com/dwn/' + dataUrl.replace(/^\/+/, '');
            }
            var dataUrlExt = (btn.getAttribute('data-url-ext') || '').trim().toLowerCase();
            if (dataUrlExt && !btn.getAttribute('data-file-id') && !dataUrl) {
                if (dataUrlExt.indexOf('play.google.com') !== -1) return 'external_gplay';
            }
            if (document.readyState !== 'complete' && elapsed < 5000) return 'waiting';
            var turnstileLoaded = (typeof window.turnstile === 'object' && window.turnstile !== null);
            if (!turnstileLoaded && elapsed < 6000) {
                return 'waiting';
            }
            // When falling back from a 404 /android/download/<fileId> page to base /android/download,
            // target the exact historical fileID via download.js's native be(btn) attributes.
            if (overrideFileId && btn.getAttribute('data-app-id')) {
                btn.setAttribute('data-file-id', overrideFileId);
                btn.setAttribute('data-download-version', overrideFileId);
            }
            // Per Uptodown download.js: be(btn) reads data-only-xapk ("0" or "1") natively.
            // Request "1" first so XAPK apps return the real XAPK instead of com.uptodown store wrapper;
            // automatically fall back to "0" if server rejects "1" on plain APK files.
            var mode = window.__appndroidFallbackZero ? '0' : '1';
            if (btn.hasAttribute('data-only-xapk') || btn.getAttribute('data-file-id')) {
                btn.setAttribute('data-only-xapk', mode);
            }
            window.__appndroidAttemptMode = mode;
            try { btn.scrollIntoView({block: 'center'}); } catch (e) {}
            btn.click();
            return mode === '1' ? 'clicked_1' : 'clicked_0';
        })()"""

    private const val UPTODOWN_DIAG_SNAPSHOT_JS =
        """(function(){
            try {
                var fail = window.__appndroidPostFailed || '';
                var req = window.__appndroidReqInfo || '';
                var hasTs = (typeof window.turnstile === 'object' && window.turnstile !== null);
                var tsWidget = document.getElementById('download-turnstile-widget');
                var isInter = !!(tsWidget && tsWidget.classList && tsWidget.classList.contains('interactive'));
                if (fail) {
                    return fail + (req ? (' | ' + req) : '');
                }
                var cfFrames = document.querySelectorAll('iframe[src*="challenges.cloudflare.com"], iframe[src*="turnstile"]').length;
                var d = window.__appndroidDiag || {};
                var errs = (d.errs && d.errs.length) ? d.errs.slice(-1).join(';') : '';
                return 'noPost ts=' + (hasTs ? '1' : '0') +
                    ' cf=' + cfFrames +
                    ' inter=' + (isInter ? '1' : '0') +
                    ' rs=' + document.readyState.slice(0, 4) +
                    ' t=' + String(document.title || '').slice(0, 20) +
                    (errs ? ' e=' + errs : '');
            } catch (e) {
                return 'diagErr=' + String(e);
            }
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

    private fun buildApkComboHookJs(supportedAbis: List<String>): String {
        val abisJson = JSONArray(
            if (supportedAbis.isNotEmpty()) supportedAbis.map { it.lowercase(Locale.US) }
            else listOf("arm64-v8a", "armeabi-v7a")
        ).toString()
        return """(function(){
            if (window.__appndroidAkHooked) return 'hooked';
            window.__appndroidAkHooked = true;
            window.__appndroidAkReady = '';
            window.__appndroidAkCatalog = '';
            window.__appndroidAkFail = '';
            var abiPriority = $abisJson;
            function pickBest(files) {
                if (!Array.isArray(files) || !files.length) return null;
                var best = null, bestScore = -999;
                for (var i = 0; i < files.length; i++) {
                    var f = files[i];
                    if (!f || !f.url || String(f.url).toLowerCase().indexOf('apkcombo-installer') !== -1) continue;
                    var archRaw = String(f.arch || '').toLowerCase();
                    var typeRaw = String(f.type || '').toLowerCase();
                    var parts = archRaw.split(',').map(function(x){ return x.trim(); }).filter(Boolean);
                    var score = 0;
                    if (!parts.length || archRaw.indexOf('universal') !== -1) {
                        score += 50;
                    } else {
                        var idx = -1;
                        for (var a = 0; a < abiPriority.length; a++) {
                            if (parts.indexOf(abiPriority[a]) !== -1) { idx = a; break; }
                        }
                        if (idx === 0) score += 100;
                        else if (idx > 0) score += 70 - idx * 10;
                        else score -= 50;
                    }
                    if (typeRaw === 'apk') score += 10;
                    if (score > bestScore) { bestScore = score; best = f; }
                }
                return best;
            }
            function handlePayload(txt) {
                try {
                    var j = JSON.parse(txt);
                    if (!j || !j.status) return;
                    if (j.status === 'ready' && Array.isArray(j.files) && j.files.length) {
                        var best = pickBest(j.files);
                        if (best && best.url) {
                            var payload = JSON.stringify({ url: best.url, type: best.type || 'APK' });
                            window.__appndroidAkReady = payload;
                            if (window.__appndroidBridge && window.__appndroidBridge.onDownloadUrl) {
                                window.__appndroidBridge.onDownloadUrl(payload);
                            }
                        }
                    } else if (j.status === 'catalog' && j.catalog && j.catalog.download) {
                        window.__appndroidAkCatalog = JSON.stringify({
                            download: j.catalog.download,
                            type: j.catalog.type || 'APK'
                        });
                    } else if (j.status === 'failed' && j.error && j.error !== 'verify') {
                        window.__appndroidAkFail = String(j.error);
                    }
                } catch (e) {}
            }
            if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                    var reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : '');
                    var isAk = reqUrl && reqUrl.indexOf('action=apkcombo_dl') !== -1 && reqUrl.indexOf('apkcombo_dl_search') === -1 && reqUrl.indexOf('apkcombo_dl_tsfail') === -1;
                    return origFetch.apply(this, arguments).then(function(resp) {
                        if (isAk) {
                            try { resp.clone().text().then(handlePayload).catch(function(){}); } catch (e) {}
                        }
                        return resp;
                    });
                };
            }
            return 'hooked';
        })()"""
    }

    private const val APKCOMBO_CATALOG_CLICK_JS =
        """(function(){
            if (document.readyState === 'loading') return '';
            var direct = document.querySelector('a.akdl-row[href^="http"], a[data-download-cta][href^="http"]');
            if (direct && direct.href && direct.href.toLowerCase().indexOf('apkcombo-installer') === -1) {
                var low = direct.href.toLowerCase();
                if (low.indexOf('.apk') !== -1 || low.indexOf('.xapk') !== -1 || low.indexOf('r2.') !== -1 || low.indexOf('gvt1.com') !== -1) {
                    return direct.href;
                }
                direct.click();
                return 'clicked';
            }
            var form = document.querySelector('form.nu-direct-download-form, form.nu-download-request, form.nu-download-variant-form');
            if (form) {
                var btn = form.querySelector('button[type="submit"], [data-download-cta], button');
                if (btn) {
                    btn.click();
                    return 'clicked';
                }
                if (form.requestSubmit) {
                    form.requestSubmit();
                    return 'clicked';
                }
                form.submit();
                return 'clicked';
            }
            return '';
        })()"""

}
