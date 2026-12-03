package com.ios27.appstore.integrity

import android.util.Log
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Unified resolver contract for legitimate package sources. */
interface PackageSourceProvider {
    val platform: SourcePlatform
    suspend fun resolve(packageName: String): CandidatePackage?
}

/**
 * Tracks per-host health so the fan-out skips dead, slow, or Cloudflare-blocked
 * mirrors instead of wasting time on every request.
 */
class MirrorHealthMonitor {
    data class Health(
        var consecutiveFailures: Int = 0,
        var lastLatencyMs: Long = 0L,
        var cloudflareBlocked: Boolean = false
    ) {
        val healthy: Boolean get() = !cloudflareBlocked && consecutiveFailures < MAX_FAILURES
    }

    private val hosts = java.util.concurrent.ConcurrentHashMap<String, Health>()

    operator fun get(host: String): Health = hosts.getOrPut(host) { Health() }

    fun isHealthy(url: String): Boolean {
        val host = runCatching { java.net.URL(url).host }.getOrNull() ?: return false
        return hosts[host]?.healthy ?: true
    }

    fun recordSuccess(url: String, latencyMs: Long) {
        val host = runCatching { java.net.URL(url).host }.getOrNull() ?: return
        hosts.compute(host) { _, h ->
            (h ?: Health()).apply { consecutiveFailures = 0; lastLatencyMs = latencyMs }
        }
    }

    fun recordFailure(url: String, cloudflare: Boolean = false) {
        val host = runCatching { java.net.URL(url).host }.getOrNull() ?: return
        hosts.compute(host) { _, h ->
            (h ?: Health()).apply {
                consecutiveFailures++
                if (cloudflare) cloudflareBlocked = true
            }
        }
        runCatching { Log.w(TAG, "mirror unhealthy: host=$host cloudflare=$cloudflare") }
    }

    private companion object {
        const val TAG = "MirrorHealth"
        const val MAX_FAILURES = 3
    }
}

abstract class HttpSourceProvider(
    protected val client: OkHttpClient,
    protected val health: MirrorHealthMonitor
) : PackageSourceProvider {

    /** Raw body fetch with health tracking, Cloudflare detection and redirects. */
    protected fun getText(url: String, userAgent: String): String? {
        if (!health.isHealthy(url)) return null
        val started = System.currentTimeMillis()
        return try {
            val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - started
                if (!response.isSuccessful) {
                    health.recordFailure(url, response.code == 403 || response.code == 503)
                    return null
                }
                val body = response.body.string()
                if (body.contains("Just a moment", true) ||
                    body.contains("cf-chl", true) ||
                    body.contains("Cloudflare", true) ||
                    body.contains("cf-error", true)
                ) {
                    health.recordFailure(url, cloudflare = true)
                    return null
                }
                health.recordSuccess(url, latency)
                body
            }
        } catch (t: Throwable) {
            health.recordFailure(url)
            runCatching { Log.w(TAG, "${platform.label} fetch failed: ${t.message}") }
            null
        }
    }

    protected fun getJson(url: String, userAgent: String): JSONObject? =
        getText(url, userAgent)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private companion object { const val TAG = "SourceAdapter" }
}

/** Aptoide public meta/search API — serves the author-published free APK. */
class AptoideProvider(client: OkHttpClient, health: MirrorHealthMonitor) :
    HttpSourceProvider(client, health) {
    override val platform = SourcePlatform.APTOIDE
    private val ua = "iOS27AppStore/1.0 (Android; integrity-gated)"

    override suspend fun resolve(packageName: String): CandidatePackage? = withContext(Dispatchers.IO) {
        val root = getJson("https://ws75.aptoide.com/api/7/app/getMeta?package_name=$packageName", ua)
            ?: getJson("https://ws75.aptoide.com/api/7/apps/search?query=$packageName&limit=3", ua)
            ?: return@withContext null
        val file = root.optJSONObject("nodes")?.optJSONObject("meta")
            ?.optJSONObject("data")?.optJSONObject("file")
            ?: root.optJSONObject("data")?.optJSONObject("file")
            ?: root.optJSONObject("datalist")?.optJSONArray("list")?.let { list ->
                (0 until list.length()).firstNotNullOfOrNull { i ->
                    val item = list.optJSONObject(i)
                    if (packageName.equals(item?.optString("package"), true)) item?.optJSONObject("file")
                    else null
                }
            } ?: return@withContext null
        val url = file.optString("path").ifBlank { file.optString("path_alt") }
            .takeIf { it.isNotBlank() } ?: return@withContext null
        CandidatePackage(
            packageName = packageName,
            displayName = file.optString("vername").ifBlank { packageName },
            version = file.optString("vername"),
            versionCode = file.optString("vercode").toLongOrNull() ?: 0L,
            sourcePlatform = platform,
            downloadUrl = url,
            expectedSha256 = file.optString("md5sum").takeIf { it.length == 32 }
        )
    }
}

/** F-Droid public API — open-source apps, fully reproducible provenance. */
class FdroidProvider(client: OkHttpClient, health: MirrorHealthMonitor) :
    HttpSourceProvider(client, health) {
    override val platform = SourcePlatform.FDROID
    private val ua = "iOS27AppStore/1.0 (Android; integrity-gated)"

    override suspend fun resolve(packageName: String): CandidatePackage? = withContext(Dispatchers.IO) {
        val root = getJson("https://f-droid.org/api/v1/packages/$packageName", ua)
            ?: return@withContext null
        val code = root.optString("suggestedVersionCode")
        val versions = root.optJSONArray("versions") ?: return@withContext null
        val chosen = (0 until versions.length()).firstNotNullOfOrNull { i ->
            val v = versions.optJSONObject(i)
            if (v?.opt("versionCode")?.toString() == code) v else null
        } ?: return@withContext null
        val apkName = chosen.optString("apkName").takeIf { it.isNotBlank() } ?: return@withContext null
        CandidatePackage(
            packageName = packageName,
            displayName = chosen.optString("version").ifBlank { packageName },
            version = chosen.optString("version"),
            versionCode = code.toLongOrNull() ?: 0L,
            sourcePlatform = platform,
            downloadUrl = "https://f-droid.org/repo/$apkName"
        )
    }
}

/**
 * Ordered fan-out. Stops at the first candidate — every candidate still has to
 * pass [ApkIntegrityGate] before it can be delivered.
 */
class PackageSourceEngine(
    private val client: OkHttpClient = NetworkModule.fastOkHttpClient,
    private val isSourceEnabled: (DownloadSourceId) -> Boolean = SettingsRepository::isSourceEnabled
) {
    val health = MirrorHealthMonitor()
    private val providers = listOf(
        FdroidProvider(client, health),   // strongest provenance first
        AptoideProvider(client, health)
    )

    suspend fun resolve(packageName: String): CandidatePackage? = withContext(Dispatchers.IO) {
        for (provider in providers) {
            if (!isProviderEnabled(provider.platform)) continue
            val candidate = provider.resolve(packageName)
            if (candidate != null) {
                Log.d(TAG, "resolved $packageName via ${provider.platform.label}")
                return@withContext candidate
            }
        }
        null
    }

    private fun isProviderEnabled(platform: SourcePlatform): Boolean = when (platform) {
        SourcePlatform.FDROID -> isSourceEnabled(DownloadSourceId.FDROID)
        SourcePlatform.IZZYONDROID -> isSourceEnabled(DownloadSourceId.IZZYONDROID)
        SourcePlatform.APKPURE -> isSourceEnabled(DownloadSourceId.APKPURE)
        SourcePlatform.UPTODOWN -> isSourceEnabled(DownloadSourceId.UPTODOWN)
        SourcePlatform.APKCOMBO -> isSourceEnabled(DownloadSourceId.APKCOMBO)
        SourcePlatform.APTOIDE -> isSourceEnabled(DownloadSourceId.APTOIDE)
        SourcePlatform.GOOGLE_PLAY -> isSourceEnabled(DownloadSourceId.GOOGLE_PLAY)
        SourcePlatform.APKMIRROR -> isSourceEnabled(DownloadSourceId.APKMIRROR)
        SourcePlatform.LITEAPKS,
        SourcePlatform.HAPPYMOD,
        SourcePlatform.MOBILISM -> false
        SourcePlatform.MIRROR, SourcePlatform.DIRECT -> true
    }

    private companion object { const val TAG = "PackageSourceEngine" }
}
