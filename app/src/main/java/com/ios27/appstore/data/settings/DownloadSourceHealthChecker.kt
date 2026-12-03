package com.ios27.appstore.data.settings

import android.content.Context
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.R
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.OkHttpPlayHttpClient
import com.ios27.appstore.data.remote.play.PlayClientProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Runs concurrent 4-second-timeout HTTP reachability & session checks against
 * all 4 working [DownloadSourceId] endpoints so Download Sources reflects real
 * network/session status.
 */
object DownloadSourceHealthChecker {

    private const val TIMEOUT_MS = 4_000L
    private const val PROBE_PACKAGE = "com.whatsapp"
    private const val FDROID_PROBE_PACKAGE = "org.fdroid.fdroid"
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36"

    private val probeClient: OkHttpClient by lazy {
        NetworkModule.fastOkHttpClient.newBuilder()
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .build()
    }

    suspend fun testAllSources(context: Context): Map<DownloadSourceId, SourceHealthResult> =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val localizedContext = AppLanguageManager.createLocalizedContext(appContext)
            coroutineScope {
                DownloadSourceId.entries.map { source ->
                    async {
                        val result = runCatching {
                            withTimeoutOrNull(TIMEOUT_MS) {
                                when (source) {
                                    DownloadSourceId.GOOGLE_PLAY -> testGooglePlay(appContext, localizedContext)
                                    DownloadSourceId.APKPURE -> testApkPure()
                                    DownloadSourceId.UPTODOWN -> testUptodown()
                                    DownloadSourceId.APKCOMBO -> testApkCombo()
                                    DownloadSourceId.APTOIDE -> testAptoide()
                                    DownloadSourceId.FDROID -> testFdroid()
                                    DownloadSourceId.IZZYONDROID -> testIzzyOnDroid()
                                    DownloadSourceId.APKMIRROR -> testApkMirror()
                                }
                            } ?: SourceHealthResult(
                                status = SourceTestStatus.UNREACHABLE,
                                detail = localizedContext.getString(R.string.mirror_timed_out),
                                latencyMs = TIMEOUT_MS
                            )
                        }.getOrElse { err ->
                            if (err is CancellationException) throw err
                            SourceHealthResult(
                                status = SourceTestStatus.UNREACHABLE,
                                detail = err.message?.take(40) ?: err::class.java.simpleName,
                                latencyMs = 0L
                            )
                        }
                        source to result
                    }
                }.awaitAll().toMap()
            }
        }

    private suspend fun testGooglePlay(
        context: Context,
        localizedContext: Context
    ): SourceHealthResult {
        val started = System.currentTimeMillis()
        // 1) Try signed-in Play session first if present.
        val signedSession = runCatching {
            GooglePlayAuthManager.refreshSessionIfNeeded(context, force = false).getOrNull()
                ?: GooglePlayAuthManager.currentAuthenticatedSession(context)
        }.getOrNull()
        if (signedSession != null) {
            val verified = runCatching {
                val client = PlayClient(
                    engine = OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient),
                    sessions = PlaySessions { signedSession }
                )
                val app = client.apps.details(PROBE_PACKAGE, ItemFields.of(AppField.VERSION))
                app.packageName.isNotBlank() || app.versionCode > 0L
            }.getOrDefault(false)
            if (verified) {
                return SourceHealthResult(
                    status = SourceTestStatus.VERIFIED,
                    detail = localizedContext.getString(R.string.mirror_session_verified),
                    latencyMs = elapsed(started)
                )
            }
        }

        // 2) Try anonymous F-DFE Play client.
        val anonVerified = runCatching {
            val manager = PlayClientProvider.get(context)
            manager.withRetry { client ->
                val app = client.apps.details(PROBE_PACKAGE, ItemFields.of(AppField.VERSION))
                app.packageName.isNotBlank() || app.versionCode > 0L
            }
        }.getOrDefault(false)
        if (anonVerified) {
            return SourceHealthResult(
                status = SourceTestStatus.VERIFIED,
                detail = localizedContext.getString(R.string.mirror_anonymous_verified),
                latencyMs = elapsed(started)
            )
        }

        // 3) Fallback to Play web storefront reachability.
        return probeHttp(
            url = "https://play.google.com/store/apps/details?id=$PROBE_PACKAGE&hl=en&gl=US",
            userAgent = CHROME_UA,
            acceptRedirects = true,
            startedAtMs = started
        )
    }

    private fun testApkPure(): SourceHealthResult {
        val started = System.currentTimeMillis()
        val url = "https://d.apkpure.net/b/APK/$PROBE_PACKAGE?version=latest"
        return runCatching {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", CHROME_UA)
                .header("Referer", "https://apkpure.com/")
                .build()
            probeClient.newCall(headReq).execute().use { resp ->
                if (resp.code in 200..399) {
                    return SourceHealthResult(
                        status = SourceTestStatus.REACHABLE,
                        detail = "HTTP ${resp.code}",
                        latencyMs = elapsed(started)
                    )
                }
                if (resp.code != 405) {
                    return SourceHealthResult(
                        status = SourceTestStatus.UNREACHABLE,
                        detail = "HTTP ${resp.code}",
                        latencyMs = elapsed(started)
                    )
                }
            }
            val getReq = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", CHROME_UA)
                .header("Referer", "https://apkpure.com/")
                .header("Range", "bytes=0-0")
                .build()
            probeClient.newCall(getReq).execute().use { resp ->
                val ok = resp.code in 200..399
                SourceHealthResult(
                    status = if (ok) SourceTestStatus.REACHABLE else SourceTestStatus.UNREACHABLE,
                    detail = "HTTP ${resp.code}",
                    latencyMs = elapsed(started)
                )
            }
        }.getOrElse { err ->
            SourceHealthResult(
                status = SourceTestStatus.UNREACHABLE,
                detail = err.message?.take(40) ?: err::class.java.simpleName,
                latencyMs = elapsed(started)
            )
        }
    }

    private fun testUptodown(): SourceHealthResult = probeHttp(
        url = "https://en.uptodown.com/android",
        userAgent = CHROME_UA,
        acceptRedirects = true,
        startedAtMs = System.currentTimeMillis()
    )

    private fun testApkCombo(): SourceHealthResult = probeHttp(
        url = "https://apkcombo.com/",
        userAgent = CHROME_UA,
        acceptRedirects = true,
        startedAtMs = System.currentTimeMillis()
    )

    private fun testAptoide(): SourceHealthResult = probeHttp(
        url = "https://ws75.aptoide.com/api/7/app/getMeta?package_name=$PROBE_PACKAGE",
        userAgent = "Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Pro Build/UQ1A.240205.004)",
        acceptRedirects = false,
        startedAtMs = System.currentTimeMillis()
    )

    private fun testFdroid(): SourceHealthResult = probeHttp(
        url = "https://f-droid.org/api/v1/packages/$FDROID_PROBE_PACKAGE",
        userAgent = "iOS27AppStore/1.0 (Android)",
        acceptRedirects = false,
        startedAtMs = System.currentTimeMillis()
    )

    private fun testIzzyOnDroid(): SourceHealthResult = probeHttp(
        url = "https://apt.izzysoft.de/fdroid/api/v1/packages/",
        userAgent = "iOS27AppStore/1.0 (Android)",
        acceptRedirects = true,
        startedAtMs = System.currentTimeMillis()
    )

    private fun testApkMirror(): SourceHealthResult = probeHttp(
        url = "https://www.apkmirror.com/",
        userAgent = CHROME_UA,
        acceptRedirects = true,
        startedAtMs = System.currentTimeMillis()
    )

    private fun probeHttp(
        url: String,
        userAgent: String,
        acceptRedirects: Boolean,
        startedAtMs: Long
    ): SourceHealthResult = runCatching {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .build()
        probeClient.newCall(req).execute().use { resp ->
            val ok = if (acceptRedirects) resp.code in 200..399 else resp.isSuccessful
            SourceHealthResult(
                status = if (ok) SourceTestStatus.REACHABLE else SourceTestStatus.UNREACHABLE,
                detail = "HTTP ${resp.code}",
                latencyMs = elapsed(startedAtMs)
            )
        }
    }.getOrElse { err ->
        SourceHealthResult(
            status = SourceTestStatus.UNREACHABLE,
            detail = err.message?.take(40) ?: err::class.java.simpleName,
            latencyMs = elapsed(startedAtMs)
        )
    }

    private fun elapsed(startedAtMs: Long): Long =
        (System.currentTimeMillis() - startedAtMs).coerceAtLeast(1L)
}
