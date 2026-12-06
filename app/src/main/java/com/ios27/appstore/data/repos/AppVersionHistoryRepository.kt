package com.ios27.appstore.data.repos

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.NetworkModule
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

@Immutable
data class AppVersionHistoryItem(
    val versionName: String,
    val versionCode: Long = 0L,
    val dateText: String = "",
    val sizeBytes: Long = 0L,
    val abiTag: String = "",
    val minSdk: Int = 0,
    val sourceLabel: String,
    val downloadUrl: String,
    val pageUrl: String = "",
    val sha256: String = ""
)

/**
 * Fetches available historical versions for an app from enabled F-Droid repos,
 * tracked GitHub Releases, and Uptodown version archives.
 */
object AppVersionHistoryRepository {
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    suspend fun fetchHistory(
        context: Context,
        app: AppInfo
    ): List<AppVersionHistoryItem> = withContext(Dispatchers.IO) {
        val pkg = app.packageName.trim()
        if (pkg.isBlank()) return@withContext emptyList()
        val results = ArrayList<AppVersionHistoryItem>()

        // 1. Enabled F-Droid repositories (instant Room query)
        runCatching {
            val fdroidVersions = FdroidRepositoryManager.getVersionHistory(context, pkg)
            val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            for ((repoName, entry) in fdroidVersions) {
                val abiTag = if (entry.abis.isEmpty()) "universal" else entry.abis.joinToString(", ")
                val dateText = if (entry.addedMs > 0L) dateFmt.format(Date(entry.addedMs)) else ""
                results += AppVersionHistoryItem(
                    versionName = entry.versionName,
                    versionCode = entry.versionCode,
                    dateText = dateText,
                    sizeBytes = entry.sizeBytes,
                    abiTag = abiTag,
                    minSdk = entry.minSdk,
                    sourceLabel = repoName,
                    downloadUrl = entry.apkUrl,
                    sha256 = entry.sha256
                )
            }
        }

        // 2. Tracked GitHub Releases (if tracked for this package)
        runCatching {
            val tracked = GitHubReleasesRepository.findTrackedByPackage(pkg)
            if (tracked != null && NetworkMonitor.isOnline.value) {
                val releases = GitHubReleasesRepository.fetchReleaseHistory(context, tracked.repoSlug, limit = 10)
                for (rel in releases) {
                    val best = GitHubReleasesRepository.selectBestApkAsset(rel.assets) ?: continue
                    results += AppVersionHistoryItem(
                        versionName = rel.versionName,
                        versionCode = 0L,
                        dateText = rel.publishedAt.take(10),
                        sizeBytes = best.sizeBytes,
                        abiTag = best.abiHint,
                        minSdk = 0,
                        sourceLabel = "GitHub · ${tracked.repoSlug}",
                        downloadUrl = best.downloadUrl
                    )
                }
            }
        }

        // 3. Uptodown Old Versions (when online and not exclusively F-Droid/GitHub)
        if (NetworkMonitor.isOnline.value && results.size < 4) {
            runCatching {
                results += fetchUptodownVersions(pkg)
            }
        }

        results.distinctBy {
            "${it.sourceLabel.lowercase(Locale.ROOT)}|${it.versionName.lowercase(Locale.ROOT)}|${it.versionCode}"
        }
    }

    /** Resolves an Uptodown version detail page into a direct CDN download URL if needed. */
    suspend fun resolveDownloadUrl(item: AppVersionHistoryItem): String? = withContext(Dispatchers.IO) {
        if (item.downloadUrl.isNotBlank()) return@withContext item.downloadUrl
        if (item.pageUrl.isBlank()) return@withContext null
        val html = fetchHtml(item.pageUrl, referer = "https://en.uptodown.com/") ?: return@withContext null
        val directCdnRegex = Regex("""https://dw\.uptodown\.com/dwn/[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        directCdnRegex.find(html)?.value
            ?: Regex("""data-url=["'](https://dw\.uptodown\.com/[^"']+)["']""")
                .find(html)?.groupValues?.getOrNull(1)
    }

    private fun fetchUptodownVersions(pkg: String): List<AppVersionHistoryItem> {
        val encoded = URLEncoder.encode(pkg, "UTF-8")
        val searchHtml = fetchHtml(
            "https://en.uptodown.com/android/search/$encoded",
            referer = "https://en.uptodown.com/"
        ) ?: return emptyList()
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
        for (match in itemRegex.findAll(versionsHtml).take(12)) {
            val pageUrl = match.groupValues[1].trim()
            val versionName = match.groupValues[2].trim()
            if (pageUrl.isBlank() || versionName.isBlank()) continue
            val tailWindow = versionsHtml.substring(
                match.range.last.coerceAtMost(versionsHtml.length),
                (match.range.last + 300).coerceAtMost(versionsHtml.length)
            )
            val dateText = dateRegex.find(tailWindow)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            out += AppVersionHistoryItem(
                versionName = versionName,
                versionCode = 0L,
                dateText = dateText,
                sizeBytes = 0L,
                abiTag = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                minSdk = 0,
                sourceLabel = "Uptodown",
                downloadUrl = "",
                pageUrl = pageUrl
            )
        }
        return out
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
