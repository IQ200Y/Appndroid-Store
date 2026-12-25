package com.ios27.appstore.data.remote.archive

import android.content.Context
import android.text.Html
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.model.Restriction
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.play.PlayClientProvider
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Isolated dual-mirror search & metadata enricher for Archived / Delisted Apps:
 * - Mirror 1: Uptodown (clean official builds with verified real Android packageName)
 * - Mirror 2: Aptoide (clean JSON REST API `ws75.aptoide.com/api/7/apps/search` & `app/getMeta`)
 *
 * Enforces:
 * 1) Strict word-boundary anti-mod / clean-only filtering across both mirrors.
 * 2) Strict query-relevance filtering & spam/null-developer rejection.
 * 3) Valid Android packageName enforcement (never synthetic slug IDs).
 * 4) Google Play liveness exclusion so active Play Store apps do not leak into Archive.
 */
object ArchiveAppsClient {

    const val SOURCE_PREFIX = "archive:"
    const val SOURCE_UPTODOWN = "archive:uptodown"
    const val SOURCE_APTOIDE = "archive:aptoide"

    private const val MIRROR_TIMEOUT_MS = 9_500L
    private const val DETAIL_TIMEOUT_MS = 10_000L
    private const val PREVIEW_TIMEOUT_MS = 7_500L
    private const val LIVENESS_TIMEOUT_MS = 5_000L
    private const val MAX_UPTODOWN_CANDIDATES = 10
    private const val APTOIDE_PAGE_LIMIT = 50
    private const val APTOIDE_SECOND_PAGE_THRESHOLD = 20

    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val VALID_PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

    private val MOD_REJECT_REGEX = Regex(
        pattern = """(?i)\b(mod|mods|hack|hacks|hacked|cheat|cheats|cracked|crack|unlocked|unlimited|mod\s+menu|private\s+server|happymod|liteapks|rexdl|an1|apkdone|5play)\b"""
    )

    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")

    private val INVALID_UPTODOWN_SLUGS = setOf(
        "en", "www", "m", "blog", "support", "developers", "android", "windows", "mac", "dw", "img"
    )

    internal fun isValidPackageName(pkg: String): Boolean =
        pkg.length in 4..180 && VALID_PACKAGE_REGEX.matches(pkg)

    internal fun isCleanEntry(
        title: String,
        packageName: String = "",
        storeName: String = "",
        summary: String = ""
    ): Boolean {
        if (MOD_REJECT_REGEX.containsMatchIn(title)) return false
        if (packageName.isNotBlank() && MOD_REJECT_REGEX.containsMatchIn(packageName.replace('.', ' '))) return false
        if (storeName.isNotBlank() && MOD_REJECT_REGEX.containsMatchIn(storeName)) return false
        if (summary.isNotBlank() && MOD_REJECT_REGEX.containsMatchIn(summary)) return false
        return true
    }

    internal fun matchesQueryRelevance(
        query: String,
        title: String,
        packageName: String,
        developer: String
    ): Boolean {
        val normQuery = query.lowercase(Locale.ROOT).trim()
        if (normQuery.isEmpty()) return false

        val tokens = NON_ALNUM_REGEX.split(normQuery)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()

        val haystack = buildString {
            append(title.lowercase(Locale.ROOT))
            append(' ')
            append(packageName.lowercase(Locale.ROOT).replace('.', ' ').replace('_', ' '))
            append(' ')
            append(developer.lowercase(Locale.ROOT))
        }
        val compactHaystack = NON_ALNUM_REGEX.replace(haystack, "")
        val compactQuery = NON_ALNUM_REGEX.replace(normQuery, "")

        if (compactQuery.length >= 3 && compactHaystack.contains(compactQuery)) {
            return true
        }
        if (tokens.isEmpty()) {
            return haystack.contains(normQuery)
        }
        return tokens.all { token -> haystack.contains(token) }
    }

    private fun relevanceRankScore(query: String, app: AppInfo, trusted: Boolean): Int {
        val normQuery = query.lowercase(Locale.ROOT).trim()
        val normTitle = app.name.lowercase(Locale.ROOT).trim()
        var score = 0
        when {
            normTitle == normQuery -> score += 1000
            normTitle.startsWith(normQuery) -> score += 600
            normTitle.contains(normQuery) -> score += 350
        }
        if (app.source == SOURCE_UPTODOWN) score += 120
        if (trusted) score += 150
        score += when {
            app.downloadCount >= 10_000_000L -> 120
            app.downloadCount >= 1_000_000L -> 90
            app.downloadCount >= 100_000L -> 60
            app.downloadCount >= 10_000L -> 30
            else -> 0
        }
        return score
    }

    internal fun upgradeUptodownImageUrl(url: String?, isIcon: Boolean): String? {
        val raw = url?.trim()?.trimEnd(',', ';') ?: return null
        if (raw.isEmpty()) return null
        if (!raw.contains("img.utdstc.com/", ignoreCase = true)) return raw
        val cleaned = raw.replace(Regex(":\\d+$"), "")
        return if (isIcon) "$cleaned:400" else "$cleaned:800"
    }

    internal fun upgradeAptoideImageUrl(url: String?): String? {
        val raw = url?.trim() ?: return null
        if (raw.isEmpty()) return null
        // Preserve canonical Aptoide CDN filenames like *_icon.png (stripping _icon causes HTTP 404).
        // Only upgrade http:// to https:// and strip tiny query-string downscale params (?w=96).
        val httpsUrl = if (raw.startsWith("http://", ignoreCase = true)) {
            "https://" + raw.removePrefix("http://").removePrefix("HTTP://")
        } else {
            raw
        }
        return httpsUrl.replace(Regex("""([?&])w=\d{1,3}(?=&|$)""", RegexOption.IGNORE_CASE), "$1")
            .trimEnd('?', '&')
    }

    fun isArchiveSource(source: String?): Boolean =
        source?.startsWith(SOURCE_PREFIX, ignoreCase = true) == true

    internal fun isValidArchiveDownloadUrl(url: String?): Boolean {
        val clean = url?.trim() ?: return false
        if (!clean.startsWith("http://", ignoreCase = true) &&
            !clean.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.contains("play.google.com/store/apps") ||
            lower.contains("uptodown-android") ||
            lower.contains("uptodown-app-store") ||
            lower.contains("com.uptodown")
        ) {
            return false
        }
        val path = lower.substringBefore('?')
        if (path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".js") || path.endsWith(".css")) {
            return false
        }
        return lower.contains("dw.uptodown.com/dwn/") ||
            lower.contains("dw.uptodown.net/dwn/") ||
            lower.contains(".aptoide.com/") ||
            lower.contains("winudf.com/b/") ||
            lower.contains("d.apkpure.") ||
            path.endsWith(".apk") ||
            path.endsWith(".xapk") ||
            path.endsWith(".apks") ||
            path.endsWith(".apkm")
    }

    data class ArchiveSearchPage(
        val apps: List<AppInfo>,
        val nextAptoideOffset: Int,
        val hasMore: Boolean
    )

    /**
     * Paginated Archive/Regional search:
     * - Page 0 (`aptoideOffset <= 0`): runs Uptodown + Aptoide page 1 concurrently, merges & ranks.
     * - Page N (`aptoideOffset > 0`): fetches the next Aptoide page at `aptoideOffset` with strict
     *   clean-entry and query-relevance filtering.
     */
    suspend fun searchPage(
        query: String,
        aptoideOffset: Int = 0
    ): ArchiveSearchPage = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            return@withContext ArchiveSearchPage(emptyList(), nextAptoideOffset = 0, hasMore = false)
        }

        if (aptoideOffset <= 0) {
            coroutineScope {
                val uptodownDeferred = async {
                    withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                        runCatchingNonCancel { searchUptodownVerified(trimmed) }.orEmpty()
                    }.orEmpty()
                }
                val aptoideDeferred = async {
                    withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                        runCatchingNonCancel {
                            fetchAptoideSearchPage(
                                query = trimmed,
                                offset = 0,
                                limit = APTOIDE_PAGE_LIMIT,
                                requireQueryRelevance = true
                            )
                        }
                    } ?: AptoidePageResult(emptyList(), 0)
                }

                val uptodownApps = uptodownDeferred.await()
                val page1 = aptoideDeferred.await()

                data class ScoredEntry(val app: AppInfo, val trusted: Boolean)
                val merged = LinkedHashMap<String, ScoredEntry>(uptodownApps.size + page1.items.size)

                for (utdApp in uptodownApps) {
                    if (!isValidPackageName(utdApp.packageName)) continue
                    merged[utdApp.packageName] = ScoredEntry(utdApp, trusted = true)
                }

                for (entry in page1.items) {
                    val pkg = entry.app.packageName
                    if (!isValidPackageName(pkg)) continue
                    val existing = merged[pkg]
                    if (existing == null) {
                        merged[pkg] = ScoredEntry(entry.app, entry.trusted)
                    } else {
                        val combinedApp = mergeEnrichedDetails(existing.app, entry.app)
                        merged[pkg] = ScoredEntry(combinedApp, trusted = true)
                        if (!entry.app.apkUrl.isNullOrBlank()) {
                            ArchiveMetadataCache.put(
                                ArchiveCompatibilityMeta(
                                    packageName = pkg,
                                    mirrorName = "Uptodown",
                                    fallbackApkUrl = entry.app.apkUrl
                                )
                            )
                        }
                    }
                }

                val ranked = merged.values
                    .sortedWith(
                        compareByDescending<ScoredEntry> { relevanceRankScore(trimmed, it.app, it.trusted) }
                            .thenByDescending { it.app.downloadCount }
                    )
                    .map { it.app }

                ranked.forEach { ArchiveMetadataCache.putArchivedApp(it) }
                ArchiveSearchPage(
                    apps = ranked,
                    nextAptoideOffset = page1.nextOffset,
                    hasMore = page1.nextOffset > 0 && page1.rawCount > 0
                )
            }
        } else {
            val nextPage = withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                runCatchingNonCancel {
                    fetchAptoideSearchPage(
                        query = trimmed,
                        offset = aptoideOffset,
                        limit = APTOIDE_PAGE_LIMIT,
                        requireQueryRelevance = true
                    )
                }
            } ?: AptoidePageResult(emptyList(), 0, 0)

            val filteredEntries = nextPage.items.filter { entry ->
                val app = entry.app
                isValidPackageName(app.packageName) &&
                    isCleanEntry(title = app.name, packageName = app.packageName, summary = app.summary) &&
                    matchesQueryRelevance(trimmed, app.name, app.packageName, app.developer)
            }

            val ranked = filteredEntries
                .distinctBy { it.app.packageName }
                .sortedWith(
                    compareByDescending<AptoideSearchEntry> { relevanceRankScore(trimmed, it.app, it.trusted) }
                        .thenByDescending { it.app.downloadCount }
                )
                .map { it.app }

            ranked.forEach { ArchiveMetadataCache.putArchivedApp(it) }
            val validNext = if (nextPage.nextOffset > aptoideOffset) nextPage.nextOffset else 0
            ArchiveSearchPage(
                apps = ranked,
                nextAptoideOffset = validNext,
                hasMore = validNext > 0 && nextPage.rawCount > 0
            )
        }
    }

    /**
     * Searches Uptodown (resolving verified real Android packageNames) and clean-filtered
     * Aptoide concurrently, enforces strict relevance & anti-mod/anti-spam filtering,
     * deduplicates by real packageName, and smart-ranks authentic results first.
     */
    suspend fun search(query: String): List<AppInfo> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        coroutineScope {
            val uptodownDeferred = async {
                withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                    runCatchingNonCancel { searchUptodownVerified(trimmed) }.orEmpty()
                }.orEmpty()
            }
            val aptoideDeferred = async {
                withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                    runCatchingNonCancel { searchAptoideDeep(trimmed) }.orEmpty()
                }.orEmpty()
            }

            val uptodownApps = uptodownDeferred.await()
            val aptoideEntries = aptoideDeferred.await()

            data class ScoredEntry(val app: AppInfo, val trusted: Boolean)
            val merged = LinkedHashMap<String, ScoredEntry>(uptodownApps.size + aptoideEntries.size)

            for (utdApp in uptodownApps) {
                if (!isValidPackageName(utdApp.packageName)) continue
                merged[utdApp.packageName] = ScoredEntry(utdApp, trusted = true)
            }

            for (entry in aptoideEntries) {
                val pkg = entry.app.packageName
                if (!isValidPackageName(pkg)) continue
                val existing = merged[pkg]
                if (existing == null) {
                    merged[pkg] = ScoredEntry(entry.app, entry.trusted)
                } else {
                    val combinedApp = mergeEnrichedDetails(existing.app, entry.app)
                    merged[pkg] = ScoredEntry(combinedApp, trusted = true)
                    if (!entry.app.apkUrl.isNullOrBlank()) {
                        ArchiveMetadataCache.put(
                            ArchiveCompatibilityMeta(
                                packageName = pkg,
                                mirrorName = "Uptodown",
                                fallbackApkUrl = entry.app.apkUrl
                            )
                        )
                    }
                }
            }

            val ranked = merged.values
                .sortedWith(
                    compareByDescending<ScoredEntry> { relevanceRankScore(trimmed, it.app, it.trusted) }
                        .thenByDescending { it.app.downloadCount }
                )
                .map { it.app }

            for (app in ranked) {
                ArchiveMetadataCache.putApp(app)
            }
            ranked
        }
    }

    /**
     * Filters out any candidate package that is positively confirmed as live/available
     * on Google Play, failing safely on network errors without emptying the list.
     */
    suspend fun filterOutLivePlayApps(
        context: Context,
        candidates: List<AppInfo>,
        livePlayPackagesHint: Set<String> = emptySet()
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext emptyList()

        val initialFiltered = if (livePlayPackagesHint.isNotEmpty()) {
            candidates.filterNot { it.packageName in livePlayPackagesHint }
        } else {
            candidates
        }
        if (initialFiltered.isEmpty()) return@withContext emptyList()

        val manager = runCatching { PlayClientProvider.get(context.applicationContext) }.getOrNull()
            ?: return@withContext initialFiltered

        val liveConfirmed = HashSet<String>()
        val pkgsToCheck = initialFiltered.map { it.packageName }.distinct().take(35)

        withTimeoutOrNull(LIVENESS_TIMEOUT_MS) {
            runCatchingNonCancel {
                val playApps = manager.withRetry { client ->
                    client.apps.details(
                        pkgsToCheck,
                        ItemFields.of(AppField.VERSION, AppField.RESTRICTION)
                    )
                }
                for (playApp in playApps) {
                    if (playApp.versionCode > 0L && playApp.restriction == Restriction.AVAILABLE) {
                        liveConfirmed.add(playApp.packageName)
                    }
                }
            }
        }

        if (liveConfirmed.isEmpty()) {
            initialFiltered
        } else {
            initialFiltered.filterNot { it.packageName in liveConfirmed }
        }
    }

    /**
     * Lightweight cached preview enricher called progressively for visible Archive search cards.
     * Fetches up to 3 screenshots, real category, and real first-line description.
     */
    suspend fun fetchPreviewMedia(app: AppInfo): ArchivePreviewMedia? = withContext(Dispatchers.IO) {
        val pkg = app.packageName.trim()
        if (!isValidPackageName(pkg)) return@withContext null

        ArchiveMetadataCache.getPreview(pkg)?.let { return@withContext it }

        val preview = withTimeoutOrNull(PREVIEW_TIMEOUT_MS) {
            val detailUrl = ArchiveMetadataCache.get(pkg)?.detailPageUrl
            if (app.source.equals(SOURCE_UPTODOWN, ignoreCase = true) && !detailUrl.isNullOrBlank()) {
                val utd = runCatchingNonCancel { fetchUptodownPreviewMedia(app, detailUrl) }
                if (utd != null && utd.screenshots.isNotEmpty() && !utd.iconUrl.isNullOrBlank()) {
                    utd
                } else {
                    val apt = runCatchingNonCancel { fetchAptoidePreviewMedia(app) }
                    if (utd == null) {
                        apt
                    } else if (apt == null) {
                        utd
                    } else {
                        utd.copy(
                            screenshots = utd.screenshots.ifEmpty { apt.screenshots },
                            iconUrl = utd.iconUrl ?: apt.iconUrl,
                            bannerUrl = apt.bannerUrl ?: utd.bannerUrl,
                            category = utd.category.ifBlank { apt.category },
                            shortDescription = utd.shortDescription.ifBlank { apt.shortDescription },
                            developer = utd.developer.ifBlank { apt.developer },
                            apkUrl = utd.apkUrl ?: apt.apkUrl
                        )
                    }
                }
            } else {
                runCatchingNonCancel { fetchAptoidePreviewMedia(app) }
            }
        }

        if (preview != null) {
            ArchiveMetadataCache.putPreview(preview)
            val updatedApp = app.copy(
                iconUrl = preview.iconUrl ?: app.iconUrl,
                featureGraphicUrl = preview.bannerUrl ?: app.featureGraphicUrl,
                screenshots = preview.screenshots.ifEmpty { app.screenshots },
                category = preview.category.ifBlank { app.category },
                summary = preview.shortDescription.ifBlank { app.summary },
                developer = preview.developer.ifBlank { app.developer },
                apkUrl = preview.apkUrl ?: app.apkUrl
            )
            ArchiveMetadataCache.putArchivedApp(updatedApp)
        }
        preview
    }

    /**
     * Lazily enriches an archive [AppInfo] with full screenshots, full description,
     * developer, category, ABI/SDK compatibility metadata, and a direct APK download URL.
     */
    suspend fun fetchFullArchiveDetails(app: AppInfo): AppInfo? = withContext(Dispatchers.IO) {
        val pkg = app.packageName.trim()
        if (!isValidPackageName(pkg)) return@withContext null

        val meta = ArchiveMetadataCache.get(pkg)
        val enriched = when {
            app.source.equals(SOURCE_APTOIDE, ignoreCase = true) || meta?.detailPageUrl.isNullOrBlank() -> {
                withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    runCatchingNonCancel { fetchAptoideMeta(app) }
                } ?: withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    meta?.detailPageUrl?.let { url ->
                        runCatchingNonCancel { fetchUptodownDetailPage(app, url) }
                    }
                }
            }
            else -> {
                val detailUrl = meta.detailPageUrl
                val fromUptodown = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    runCatchingNonCancel { fetchUptodownDetailPage(app, detailUrl) }
                }
                if (fromUptodown != null &&
                    fromUptodown.screenshots.isNotEmpty() &&
                    !fromUptodown.iconUrl.isNullOrBlank() &&
                    !fromUptodown.apkUrl.isNullOrBlank() &&
                    !fromUptodown.featureGraphicUrl.isNullOrBlank()
                ) {
                    fromUptodown
                } else {
                    val base = fromUptodown ?: app
                    val fromAptoide = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                        runCatchingNonCancel { fetchAptoideMeta(base) }
                    }
                    // Prefer Aptoide's original 1024x500 Play Feature Graphic (`graphic`) when available.
                    val merged = mergeEnrichedDetails(base, fromAptoide)
                    if (!fromAptoide?.featureGraphicUrl.isNullOrBlank()) {
                        merged.copy(featureGraphicUrl = fromAptoide.featureGraphicUrl)
                    } else {
                        merged
                    }
                }
            }
        }

        if (enriched != null) {
            ArchiveMetadataCache.putApp(enriched)
        }
        enriched
    }

    /* ---------------------------------------------------------------------- *
     * Mirror 1: Uptodown Pure-HTTP Search + Real Package Verification
     * ---------------------------------------------------------------------- */

    private data class UptodownSearchStub(
        val slug: String,
        val pageUrl: String,
        val title: String,
        val summary: String,
        val iconUrl: String?
    )

    private suspend fun searchUptodownVerified(query: String): List<AppInfo> = coroutineScope {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val searchUrl = "https://en.uptodown.com/android/search?query=$encoded"
        val html = httpGet(searchUrl, referer = "https://en.uptodown.com/android") ?: return@coroutineScope emptyList()
        if (html.contains("Just a moment...", ignoreCase = true) ||
            html.contains("cf-browser-verification", ignoreCase = true)
        ) {
            return@coroutineScope emptyList()
        }

        val markerIdx = html.indexOf("data-origin=\"search\"", ignoreCase = true)
        val searchSection = if (markerIdx >= 0) html.substring(markerIdx) else html

        val stubs = mutableListOf<UptodownSearchStub>()
        val seenSlugs = HashSet<String>()

        val parts = searchSection.split(Regex("""<div[^>]*class=["'][^"']*\bitem\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE))
        for (idx in 1 until parts.size) {
            if (stubs.size >= MAX_UPTODOWN_CANDIDATES) break
            val block = parts[idx].take(2500)

            val linkMatch = Regex(
                """https://([a-z0-9-]+)\.en\.uptodown\.com/android(?=['"/?#;\s])""",
                RegexOption.IGNORE_CASE
            ).find(block) ?: continue
            val slug = linkMatch.groupValues[1].lowercase(Locale.US)
            if (slug in INVALID_UPTODOWN_SLUGS || !seenSlugs.add(slug)) continue
            val pageUrl = "https://$slug.en.uptodown.com/android"

            val title = Regex(
                """<div[^>]*class=["'][^"']*name[^"']*["'][^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)</a>""",
                RegexOption.IGNORE_CASE
            ).find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: Regex("""title=["']([^"']{2,100})["']""", RegexOption.IGNORE_CASE)
                    .find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim()
                ?: slug.replace('-', ' ').replaceFirstChar { it.titlecase(Locale.US) }

            val summary = Regex(
                """<div[^>]*class=["'][^"']*description[^"']*["'][^>]*>([\s\S]*?)</div>""",
                RegexOption.IGNORE_CASE
            ).find(block)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim().orEmpty()

            if (!isCleanEntry(title = title, summary = summary)) continue
            if (!matchesQueryRelevance(query = query, title = title, packageName = slug, developer = "")) continue

            val rawIconUrl = Regex(
                """(?:data-src|data-original|src)=["'](https://img\.utdstc\.com/icon/[^"'\s,]+)["']""",
                RegexOption.IGNORE_CASE
            ).find(block)?.groupValues?.getOrNull(1)?.trim()
            val iconUrl = upgradeUptodownImageUrl(rawIconUrl, isIcon = true)

            stubs.add(UptodownSearchStub(slug, pageUrl, title, summary, iconUrl))
        }

        if (stubs.isEmpty()) return@coroutineScope emptyList()

        // Concurrently resolve real Android packageName + screenshots + developer from each detail page.
        val sem = Semaphore(4)
        stubs.map { stub ->
            async(Dispatchers.IO) {
                sem.acquire()
                try {
                    withTimeoutOrNull(4_500L) {
                        resolveUptodownStubToRealApp(stub)
                    }
                } finally {
                    sem.release()
                }
            }
        }.awaitAll().filterNotNull()
    }

    private fun resolveUptodownStubToRealApp(stub: UptodownSearchStub): AppInfo? {
        val html = httpGet(stub.pageUrl, referer = "https://en.uptodown.com/android") ?: return null
        if (html.contains("Just a moment...", ignoreCase = true)) return null

        val realPkg = extractUptodownPackageName(html) ?: return null
        if (!isValidPackageName(realPkg)) return null

        val developer = extractUptodownDeveloper(html)
        val category = extractUptodownCategory(html)
        val description = extractUptodownDescription(html).ifBlank { stub.summary }
        val summary = firstCleanSummaryLine(description).ifBlank { stub.summary }
        val screenshots = extractUptodownScreenshots(html).take(6)
        val rawDetailIcon = extractUptodownIconUrl(html) ?: stub.iconUrl
        val iconUrl = upgradeUptodownImageUrl(rawDetailIcon, isIcon = true)
        val versionName = Regex(
            """<div[^>]*class=["'][^"']*version[^"']*["'][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 32 }.orEmpty()

        if (!isCleanEntry(title = stub.title, packageName = realPkg, summary = summary)) return null

        ArchiveMetadataCache.put(
            ArchiveCompatibilityMeta(
                packageName = realPkg,
                mirrorName = "Uptodown",
                detailPageUrl = stub.pageUrl
            )
        )
        if (screenshots.isNotEmpty() || category.isNotBlank() || summary.isNotBlank() || !iconUrl.isNullOrBlank()) {
            ArchiveMetadataCache.putPreview(
                ArchivePreviewMedia(
                    packageName = realPkg,
                    screenshots = screenshots.take(3),
                    category = category,
                    shortDescription = summary,
                    developer = developer,
                    iconUrl = iconUrl
                )
            )
        }

        return AppInfo(
            packageName = realPkg,
            name = stub.title,
            developer = developer,
            iconUrl = iconUrl,
            screenshots = screenshots,
            summary = summary,
            description = description,
            category = category,
            versionName = versionName,
            apkName = "$realPkg.apk",
            source = SOURCE_UPTODOWN,
            metadataSource = "Uptodown",
            isFree = true
        )
    }

    private fun fetchUptodownPreviewMedia(seed: AppInfo, detailPageUrl: String): ArchivePreviewMedia? {
        val html = httpGet(detailPageUrl, referer = "https://en.uptodown.com/android") ?: return null
        if (html.contains("Just a moment...", ignoreCase = true)) return null

        val screenshots = extractUptodownScreenshots(html).take(3)
        val developer = extractUptodownDeveloper(html).ifBlank { seed.developer }
        val category = extractUptodownCategory(html)
        val description = extractUptodownDescription(html)
        val firstLine = firstCleanSummaryLine(description).ifBlank { seed.summary }
        val iconUrl = upgradeUptodownImageUrl(extractUptodownIconUrl(html) ?: seed.iconUrl, isIcon = true)

        return ArchivePreviewMedia(
            packageName = seed.packageName,
            screenshots = screenshots,
            category = category,
            shortDescription = firstLine,
            developer = developer,
            iconUrl = iconUrl
        )
    }

    private fun fetchUptodownDetailPage(seed: AppInfo, detailPageUrl: String): AppInfo? {
        val html = httpGet(detailPageUrl, referer = "https://en.uptodown.com/android") ?: return null
        if (html.contains("Just a moment...", ignoreCase = true)) return null

        val title = Regex("""<h1[^>]*id=["']detail-app-name["'][^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim()
            ?.takeIf { it.isNotBlank() } ?: seed.name

        val developer = extractUptodownDeveloper(html).ifBlank { seed.developer }
        val category = extractUptodownCategory(html).ifBlank { seed.category }
        val description = extractUptodownDescription(html).ifBlank { seed.description }
        val summary = firstCleanSummaryLine(description).ifBlank { seed.summary }
        val iconUrl = upgradeUptodownImageUrl(extractUptodownIconUrl(html) ?: seed.iconUrl, isIcon = true)
        val uptodownBanner = extractUptodownCoverBannerUrl(html, iconUrl)
        val screenshots = extractUptodownScreenshots(html).take(6)
        val versionName = Regex(
            """<div[^>]*class=["'][^"']*version[^"']*["'][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim()
            ?.takeIf { it.isNotBlank() && it.length <= 32 } ?: seed.versionName

        val downloadPageUrl = "${detailPageUrl.trimEnd('/')}/download"
        val downloadHtml = httpGet(downloadPageUrl, referer = detailPageUrl)
        val directApkUrl = downloadHtml?.let { dHtml ->
            val btnTag = Regex(
                """<[^>]*id=["']detail-download-button["'][^>]*>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(dHtml)?.value.orEmpty()
            val candidate = Regex(
                """https://dw\.uptodown\.(?:com|net)/dwn/[^\s"'<>]+""",
                RegexOption.IGNORE_CASE
            ).find(btnTag)?.value
                ?: Regex("""data-url=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(btnTag)?.groupValues?.getOrNull(1)?.trim()?.let { raw ->
                        when {
                            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                            raw.startsWith("//") -> "https:$raw"
                            raw.length >= 24 && !raw.contains(' ') -> "https://dw.uptodown.net/dwn/${raw.trimStart('/')}"
                            else -> null
                        }
                    }
            candidate?.takeIf(::isValidArchiveDownloadUrl)
        }

        ArchiveMetadataCache.put(
            ArchiveCompatibilityMeta(
                packageName = seed.packageName,
                mirrorName = "Uptodown",
                fallbackApkUrl = directApkUrl,
                detailPageUrl = detailPageUrl
            )
        )

        return seed.copy(
            name = title,
            developer = developer,
            iconUrl = iconUrl,
            featureGraphicUrl = seed.featureGraphicUrl ?: uptodownBanner,
            screenshots = screenshots.ifEmpty { seed.screenshots },
            summary = summary,
            description = description,
            category = category,
            versionName = versionName,
            apkUrl = directApkUrl ?: seed.apkUrl,
            source = SOURCE_UPTODOWN,
            metadataSource = "Uptodown",
            isFree = true
        )
    }

    private fun extractUptodownCoverBannerUrl(html: String, iconUrl: String?): String? {
        val raw = Regex(
            """<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex(
                """<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: return null
        if (!raw.startsWith("http", ignoreCase = true)) return null
        val lower = raw.lowercase(Locale.US)
        val rejectedTokens = listOf("uptodown", "apkpure", "logo", "default", "placeholder", "favicon", "avatar", "/icon/")
        if (rejectedTokens.any { lower.contains(it) }) return null
        if (!iconUrl.isNullOrBlank() && raw.substringBefore('?') == iconUrl.substringBefore('?')) return null
        return upgradeUptodownImageUrl(raw, isIcon = false)
    }

    private fun extractUptodownPackageName(html: String): String? =
        Regex(
            """<th[^>]*>\s*Package\s+Name\s*</th>\s*<td[^>]*>\s*([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)\s*</td>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex(
                """<td[^>]*>\s*Package\s+Name\s*</td>\s*<td[^>]*>\s*([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)\s*</td>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("""data-package=["']([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)["']""")
                .find(html)?.groupValues?.getOrNull(1)?.trim()

    private fun extractUptodownDeveloper(html: String): String =
        Regex("""<a[^>]*id=["']author-link["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim().orEmpty()

    private fun extractUptodownCategory(html: String): String =
        Regex(
            """<th[^>]*>\s*Category\s*</th>\s*<td[^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)?.groupValues?.getOrNull(1)?.let(::stripHtml)?.trim().orEmpty()

    private fun extractUptodownDescription(html: String): String =
        Regex(
            """<div[^>]*class=["'][^"']*text-description[^"']*["'][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.let(::stripHtmlPreservingParagraphs)?.trim().orEmpty()

    private fun extractUptodownIconUrl(html: String): String? =
        Regex(
            """<img[^>]*id=["']detail-app-icon["'][^>]*(?:data-src|data-original|src)=["'](https://[^"'\s,]+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex(
                """https://img\.utdstc\.com/icon/[a-zA-Z0-9/_-]+(?:\.(?:jpg|jpeg|png|webp))?(?::\d+)?""",
                RegexOption.IGNORE_CASE
            ).find(html)?.value?.trim()

    private fun extractUptodownScreenshots(html: String): List<String> {
        val seenBases = LinkedHashSet<String>()
        val results = ArrayList<String>(6)
        // Match modern hash-based Uptodown CDN screen URLs (with or without file extension)
        // across src, data-src, data-original, srcset, and <picture><source>.
        val screenRegex = Regex(
            """https://img\.utdstc\.com/screen/[a-zA-Z0-9/_-]+(?:\.(?:jpg|jpeg|png|webp))?(?::\d+)?""",
            RegexOption.IGNORE_CASE
        )
        for (match in screenRegex.findAll(html)) {
            val raw = match.value.trim().trimEnd(',', ';')
            val base = raw.replace(Regex(":\\d+$"), "")
            if (base.length < 36) continue
            if (seenBases.add(base)) {
                results.add("$base:800")
                if (results.size >= 6) break
            }
        }
        return results
    }

    /* ---------------------------------------------------------------------- *
     * Mirror 2: Aptoide Clean JSON REST API (No Cloudflare, Deeper Pagination)
     * ---------------------------------------------------------------------- */

    private data class AptoideSearchEntry(
        val app: AppInfo,
        val trusted: Boolean
    )

    private fun searchAptoideDeep(query: String): List<AptoideSearchEntry> {
        val page1 = fetchAptoideSearchPage(
            query = query,
            offset = 0,
            limit = APTOIDE_PAGE_LIMIT,
            requireQueryRelevance = true
        )
        val combined = LinkedHashMap<String, AptoideSearchEntry>(page1.items.size * 2)
        for (entry in page1.items) {
            combined[entry.app.packageName] = entry
        }

        if (combined.size < APTOIDE_SECOND_PAGE_THRESHOLD && page1.nextOffset > 0) {
            val page2 = fetchAptoideSearchPage(
                query = query,
                offset = page1.nextOffset,
                limit = APTOIDE_PAGE_LIMIT,
                requireQueryRelevance = true
            )
            for (entry in page2.items) {
                combined.putIfAbsent(entry.app.packageName, entry)
            }
        }
        return combined.values.toList()
    }

    private data class AptoidePageResult(
        val items: List<AptoideSearchEntry>,
        val nextOffset: Int,
        val rawCount: Int = 0
    )

    private fun fetchAptoideSearchPage(
        query: String,
        offset: Int,
        limit: Int,
        requireQueryRelevance: Boolean
    ): AptoidePageResult {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = "https://ws75.aptoide.com/api/7/apps/search?query=$encoded&limit=$limit&offset=$offset&mature=false"
        val body = httpGet(url, referer = "https://en.aptoide.com/") ?: return AptoidePageResult(emptyList(), 0)
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return AptoidePageResult(emptyList(), 0)
        val datalist = root.optJSONObject("datalist") ?: return AptoidePageResult(emptyList(), 0)
        val list = datalist.optJSONArray("list") ?: return AptoidePageResult(emptyList(), 0)
        val nextOffset = datalist.optInt("next", 0)

        val candidates = mutableListOf<AptoideSearchEntry>()

        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val pkg = item.optCleanString("package")
            val name = item.optCleanString("name")
            if (!isValidPackageName(pkg) || name.isEmpty()) continue

            val storeName = item.optJSONObject("store")?.optCleanString("name").orEmpty()
            val rawDev = item.optJSONObject("developer")?.optCleanString("name").orEmpty()
            val developer = rawDev.ifBlank { storeName }

            val fileObj = item.optJSONObject("file") ?: continue
            val malwareRank = fileObj.optJSONObject("malware")?.optCleanString("rank")
                ?.uppercase(Locale.ROOT).orEmpty()
            if (malwareRank == "CRITICAL" || malwareRank == "WARNING") continue

            val statsObj = item.optJSONObject("stats")
            val downloads = statsObj?.optLong("downloads", 0L) ?: 0L
            val trusted = malwareRank == "TRUSTED"

            // Reject obvious spam/clone uploads with blank/null developer and minimal downloads.
            if (developer.isBlank() && !trusted) continue
            if (rawDev.isBlank() && downloads < 500L && !trusted) continue

            if (!isCleanEntry(title = name, packageName = pkg, storeName = storeName)) continue
            if (requireQueryRelevance &&
                !matchesQueryRelevance(query = query, title = name, packageName = pkg, developer = developer)
            ) {
                continue
            }

            val apkUrl = fileObj.optCleanString("path").takeIf { it.startsWith("http") }
            val verName = fileObj.optCleanString("vername")
            val verCode = fileObj.optLong("vercode", 0L)
            val fileSize = fileObj.optLong("filesize", 0L)
            val iconUrl = upgradeAptoideImageUrl(item.optCleanString("icon").takeIf { it.startsWith("http") })
            val graphicUrl = upgradeAptoideImageUrl(
                item.optCleanString("graphic").takeIf { it.startsWith("http") && it != iconUrl }
            )

            val hardwareObj = fileObj.optJSONObject("hardware")
            val minSdk = hardwareObj?.optInt("sdk", 0)?.takeIf { it > 0 }
            val cpusArray = hardwareObj?.optJSONArray("cpus")
            val abis = buildList {
                if (cpusArray != null) {
                    for (c in 0 until cpusArray.length()) {
                        val cpu = cpusArray.optString(c).trim()
                        if (cpu.isNotEmpty() && !cpu.equals("null", ignoreCase = true)) add(cpu)
                    }
                }
            }

            val ratingObj = statsObj?.optJSONObject("rating")
            val avgRating = ratingObj?.optDouble("avg", 0.0)?.toFloat()?.coerceIn(0f, 5f) ?: 0f
            val ratingTotal = ratingObj?.optLong("total", 0L) ?: 0L

            ArchiveMetadataCache.put(
                ArchiveCompatibilityMeta(
                    packageName = pkg,
                    mirrorName = "Aptoide",
                    targetSdk = null,
                    minSdk = minSdk,
                    supportedAbis = abis,
                    fallbackApkUrl = apkUrl
                )
            )

            val initialShots = if (!graphicUrl.isNullOrBlank()) listOf(graphicUrl) else emptyList()

            val app = AppInfo(
                packageName = pkg,
                name = name,
                developer = developer,
                iconUrl = iconUrl,
                featureGraphicUrl = graphicUrl,
                screenshots = initialShots,
                summary = "",
                description = "",
                category = "",
                versionName = verName,
                versionCode = verCode,
                sizeBytes = fileSize,
                rating = avgRating,
                ratingCount = ratingTotal,
                downloadCount = downloads,
                hasRealRatings = ratingTotal > 0L && avgRating > 0f,
                apkUrl = apkUrl,
                apkName = "$pkg.apk",
                source = SOURCE_APTOIDE,
                metadataSource = "Aptoide",
                isFree = true
            )
            candidates.add(AptoideSearchEntry(app = app, trusted = trusted))
        }

        return AptoidePageResult(items = candidates, nextOffset = nextOffset, rawCount = list.length())
    }

    private fun fetchAptoidePreviewMedia(seed: AppInfo): ArchivePreviewMedia? {
        val encoded = URLEncoder.encode(seed.packageName, StandardCharsets.UTF_8.name())
        val url = "https://ws75.aptoide.com/api/7/app/getMeta?package_name=$encoded"
        val body = httpGet(url, referer = "https://en.aptoide.com/") ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: return null

        val fileObj = data.optJSONObject("file")
        val malwareRank = fileObj?.optJSONObject("malware")?.optCleanString("rank")
            ?.uppercase(Locale.ROOT).orEmpty()
        if (malwareRank == "CRITICAL" || malwareRank == "WARNING") return null

        val mediaObj = data.optJSONObject("media")
        val screenshots = buildList {
            val arr = mediaObj?.optJSONArray("screenshots")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    if (size >= 3) break
                    val shotUrl = upgradeAptoideImageUrl(arr.optJSONObject(i)?.optCleanString("url")).orEmpty()
                    if (shotUrl.startsWith("http")) add(shotUrl)
                }
            }
        }
        val rawDesc = mediaObj?.optCleanString("description")?.let(::stripHtmlPreservingParagraphs)?.trim().orEmpty()
        val rawSummary = mediaObj?.optCleanString("summary")?.let(::stripHtml)?.trim().orEmpty()
        val shortDesc = rawSummary.ifBlank { firstCleanSummaryLine(rawDesc) }
        val category = extractAptoideCategory(data)
        val devName = data.optJSONObject("developer")?.optCleanString("name").orEmpty()
        val iconUrl = upgradeAptoideImageUrl(data.optCleanString("icon").takeIf { it.startsWith("http") })
        val apkUrl = fileObj?.optCleanString("path")?.takeIf { it.startsWith("http") }

        val hardwareObj = fileObj?.optJSONObject("hardware")
        val minSdk = hardwareObj?.optInt("sdk", 0)?.takeIf { it > 0 }
        val targetSdk = fileObj?.optJSONObject("flags")?.optInt("targetSdk", 0)?.takeIf { it > 0 }
        val cpusArray = hardwareObj?.optJSONArray("cpus")
        val abis = buildList {
            if (cpusArray != null) {
                for (c in 0 until cpusArray.length()) {
                    val cpu = cpusArray.optString(c).trim()
                    if (cpu.isNotEmpty() && !cpu.equals("null", ignoreCase = true)) add(cpu)
                }
            }
        }
        ArchiveMetadataCache.put(
            ArchiveCompatibilityMeta(
                packageName = seed.packageName,
                mirrorName = "Aptoide",
                targetSdk = targetSdk,
                minSdk = minSdk,
                supportedAbis = abis,
                fallbackApkUrl = apkUrl
            )
        )

        return ArchivePreviewMedia(
            packageName = seed.packageName,
            screenshots = screenshots,
            category = category,
            shortDescription = shortDesc,
            developer = devName,
            apkUrl = apkUrl,
            iconUrl = iconUrl,
            bannerUrl = upgradeAptoideImageUrl(
                data.optCleanString("graphic").takeIf { it.startsWith("http") && it != iconUrl }
            ) ?: seed.featureGraphicUrl
        )
    }

    private fun fetchAptoideMeta(seed: AppInfo): AppInfo? {
        val encoded = URLEncoder.encode(seed.packageName, StandardCharsets.UTF_8.name())
        val url = "https://ws75.aptoide.com/api/7/app/getMeta?package_name=$encoded"
        val body = httpGet(url, referer = "https://en.aptoide.com/") ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: return null

        val fileObj = data.optJSONObject("file")
        val malwareRank = fileObj?.optJSONObject("malware")?.optCleanString("rank")
            ?.uppercase(Locale.ROOT).orEmpty()
        if (malwareRank == "CRITICAL" || malwareRank == "WARNING") return null

        val mediaObj = data.optJSONObject("media")
        val description = mediaObj?.optCleanString("description")?.let(::stripHtmlPreservingParagraphs)?.trim()
            ?.takeIf { it.isNotBlank() } ?: seed.description
        val summary = mediaObj?.optCleanString("summary")?.let(::stripHtml)?.trim()
            ?.takeIf { it.isNotBlank() } ?: firstCleanSummaryLine(description).ifBlank { seed.summary }
        val category = extractAptoideCategory(data).ifBlank { seed.category }

        val screenshots = buildList {
            val arr = mediaObj?.optJSONArray("screenshots")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    if (size >= 6) break
                    val shotUrl = upgradeAptoideImageUrl(arr.optJSONObject(i)?.optCleanString("url")).orEmpty()
                    if (shotUrl.startsWith("http")) add(shotUrl)
                }
            }
        }

        val devName = data.optJSONObject("developer")?.optCleanString("name")
            ?.takeIf { it.isNotBlank() } ?: seed.developer
        val iconUrl = upgradeAptoideImageUrl(data.optCleanString("icon").takeIf { it.startsWith("http") }) ?: seed.iconUrl
        val graphicUrl = upgradeAptoideImageUrl(data.optCleanString("graphic").takeIf { it.startsWith("http") }) ?: seed.featureGraphicUrl
        val apkUrl = fileObj?.optCleanString("path")?.takeIf { it.startsWith("http") } ?: seed.apkUrl
        val verName = fileObj?.optCleanString("vername")?.takeIf { it.isNotBlank() } ?: seed.versionName
        val verCode = fileObj?.optLong("vercode", 0L)?.takeIf { it > 0L } ?: seed.versionCode
        val sizeBytes = fileObj?.optLong("filesize", 0L)?.takeIf { it > 0L } ?: seed.sizeBytes

        val hardwareObj = fileObj?.optJSONObject("hardware")
        val minSdk = hardwareObj?.optInt("sdk", 0)?.takeIf { it > 0 }
        val targetSdk = fileObj?.optJSONObject("flags")?.optInt("targetSdk", 0)?.takeIf { it > 0 }
        val cpusArray = hardwareObj?.optJSONArray("cpus")
        val abis = buildList {
            if (cpusArray != null) {
                for (c in 0 until cpusArray.length()) {
                    val cpu = cpusArray.optString(c).trim()
                    if (cpu.isNotEmpty() && !cpu.equals("null", ignoreCase = true)) add(cpu)
                }
            }
        }

        ArchiveMetadataCache.put(
            ArchiveCompatibilityMeta(
                packageName = seed.packageName,
                mirrorName = "Aptoide",
                targetSdk = targetSdk,
                minSdk = minSdk,
                supportedAbis = abis,
                fallbackApkUrl = apkUrl
            )
        )

        return seed.copy(
            developer = devName,
            iconUrl = iconUrl,
            featureGraphicUrl = graphicUrl,
            screenshots = screenshots.ifEmpty { seed.screenshots },
            summary = summary,
            description = description,
            category = category,
            versionName = verName,
            versionCode = verCode,
            sizeBytes = sizeBytes,
            apkUrl = apkUrl,
            apkName = "${seed.packageName}.apk",
            isFree = true
        )
    }

    private fun extractAptoideCategory(data: JSONObject): String {
        val groups = data.optJSONObject("groups")?.optJSONArray("list")
        if (groups != null) {
            for (i in 0 until groups.length()) {
                val g = groups.optJSONObject(i) ?: continue
                val title = g.optCleanString("title")
                if (title.isNotBlank() &&
                    !title.equals("Applications", ignoreCase = true) &&
                    !title.equals("Games", ignoreCase = true)
                ) {
                    return title
                }
            }
            for (i in 0 until groups.length()) {
                val title = groups.optJSONObject(i)?.optCleanString("title").orEmpty()
                if (title.isNotBlank()) return title
            }
        }
        return ""
    }

    private fun mergeEnrichedDetails(primary: AppInfo, secondary: AppInfo?): AppInfo {
        if (secondary == null) return primary
        return primary.copy(
            developer = primary.developer.ifBlank { secondary.developer },
            iconUrl = primary.iconUrl ?: secondary.iconUrl,
            featureGraphicUrl = primary.featureGraphicUrl ?: secondary.featureGraphicUrl,
            screenshots = primary.screenshots.ifEmpty { secondary.screenshots },
            summary = primary.summary.ifBlank { secondary.summary },
            category = primary.category.ifBlank { secondary.category },
            description = if (primary.description.length >= secondary.description.length) {
                primary.description
            } else {
                secondary.description
            },
            versionName = primary.versionName.ifBlank { secondary.versionName },
            versionCode = if (primary.versionCode > 0L) primary.versionCode else secondary.versionCode,
            sizeBytes = if (primary.sizeBytes > 0L) primary.sizeBytes else secondary.sizeBytes,
            apkUrl = primary.apkUrl ?: secondary.apkUrl
        )
    }

    private fun firstCleanSummaryLine(description: String): String {
        if (description.isBlank()) return ""
        val firstLine = description.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.length >= 6 }
            .orEmpty()
        return if (firstLine.length > 96) firstLine.take(93).trimEnd() + "…" else firstLine
    }

    private fun JSONObject.optCleanString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val v = optString(key, "").trim()
        if (v.isEmpty() ||
            v.equals("null", ignoreCase = true) ||
            v.equals("n/a", ignoreCase = true) ||
            v.equals("none", ignoreCase = true)
        ) {
            return ""
        }
        return v
    }

    private fun httpGet(url: String, referer: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Referer", referer)
            .get()
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body.string()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun stripHtml(raw: String): String {
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun stripHtmlPreservingParagraphs(raw: String): String {
        return Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private inline fun <T> runCatchingNonCancel(block: () -> T): T? {
        return try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }
}
