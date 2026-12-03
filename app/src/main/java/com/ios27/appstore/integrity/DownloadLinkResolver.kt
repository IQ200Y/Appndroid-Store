package com.ios27.appstore.integrity

import android.content.Context
import android.util.Log
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.ApkDownloadRepository
import com.ios27.appstore.data.repository.ResolvedDownload
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Populates `apkUrl` on list/search results from the available adapters.
 *
 * The URL is obtained from metadata resolvers only — no APK bytes are
 * downloaded here. Warming is bounded and cached so a debounced search never
 * blocks on a slow mirror; the GET button still runs the full resolver chain
 * (including the integrity gate) at tap time.
 */
object DownloadLinkResolver {

    private val links = ConcurrentHashMap<String, String>()
    @Volatile private var publicEngine: PackageSourceEngine? = null

    private fun publicSources(): PackageSourceEngine =
        publicEngine ?: synchronized(this) {
            publicEngine ?: PackageSourceEngine().also { publicEngine = it }
        }

    /** Resolve a direct download URL without downloading the package. */
    suspend fun resolve(context: Context, app: AppInfo): String? {
        if (!app.apkUrl.isNullOrBlank() && isUrlAllowedBySourceSettings(app.apkUrl, app.source)) {
            return app.apkUrl
        }
        links[app.packageName]?.let { cachedUrl ->
            if (isUrlAllowedBySourceSettings(cachedUrl, app.source)) return cachedUrl
        }

        // Fast metadata adapters (F-Droid / Aptoide). A 1.5s cap keeps debounced search responsive.
        val url = withTimeoutOrNull(1_500L) {
            withContext(Dispatchers.IO) {
                publicSources().resolve(app.packageName)?.downloadUrl
            }
        }
        if (url.isNullOrBlank()) {
            Log.d(TAG, "no adapter link for ${app.packageName}")
            return null
        }
        links[app.packageName] = url
        Log.d(TAG, "link ${app.packageName} -> ${url.take(90)}")
        return url
    }

    /**
     * Fast metadata-only link lookup: F-Droid / Aptoide adapters, no mirror
     * fan-out, no Play DFE. Used by debounced search warming to keep load low.
     */
    suspend fun resolveFast(context: Context, app: AppInfo): String? {
        if (!app.apkUrl.isNullOrBlank() && isUrlAllowedBySourceSettings(app.apkUrl, app.source)) {
            return app.apkUrl
        }
        links[app.packageName]?.let { cachedUrl ->
            if (isUrlAllowedBySourceSettings(cachedUrl, app.source)) return cachedUrl
        }
        val url = withTimeoutOrNull(1_500L) {
            withContext(Dispatchers.IO) { publicSources().resolve(app.packageName)?.downloadUrl }
        }
        if (url.isNullOrBlank()) return null
        links[app.packageName] = url
        Log.d(TAG, "fast link ${app.packageName} -> ${url.take(90)}")
        return url
    }

    fun clearCache() {
        links.clear()
    }

    private fun isUrlAllowedBySourceSettings(url: String, source: String): Boolean {
        val lower = url.lowercase(java.util.Locale.ROOT)
        return when {
            lower.contains("izzysoft.de") || source.equals("izzyondroid", ignoreCase = true) ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.IZZYONDROID)
            lower.contains("f-droid.org") || source.equals("fdroid", ignoreCase = true) ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.FDROID)
            lower.contains("uptodown") ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.UPTODOWN)
            lower.contains("apkcombo") ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.APKCOMBO)
            lower.contains("apkmirror") ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.APKMIRROR)
            lower.contains("aptoide") ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.APTOIDE)
            lower.contains("apkpure") || lower.contains("winudf") ->
                SettingsRepository.isSourceEnabled(DownloadSourceId.APKPURE)
            else -> SettingsRepository.isSourceEnabled(DownloadSourceId.FDROID)
        }
    }

    /**
     * Bounded warm-up for visible list items. Uses only the fast public
     * adapters, capped at [limit] and run in parallel; failures are swallowed
     * so search/category lists never go empty or stall.
     */
    suspend fun warm(context: Context, apps: List<AppInfo>, limit: Int = 4) = coroutineScope {
        apps.filter { it.apkUrl.isNullOrBlank() && (it.isFree || it.isFullDiscountFree) }
            .distinctBy { it.packageName }
            .take(limit)
            .map { app -> async { runCatching { resolveFast(context, app) } } }
            .awaitAll()
    }

    /** Already-resolved URL for a package, if any. */
    fun cached(packageName: String): String? = links[packageName]

    /** Full resolver (Play -> mirrors) for callers that want the actual source. */
    suspend fun resolveSource(context: Context, app: AppInfo): ResolvedDownload =
        withContext(Dispatchers.IO) { ApkDownloadRepository(context).resolve(app) }

    private const val TAG = "DownloadLinkResolver"
}
