package com.ios27.appstore.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.ios27.appstore.data.remote.archive.ArchiveMetadataCache
import com.ios27.appstore.data.settings.ExternalStoreTarget
import com.ios27.appstore.ui.components.openPlayListing
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure zero-network resolver and launcher for the customizable external store
 * button on App Detail pages.
 *
 * Never issues HTTP, OkHttp, or scraping requests. Only reads local PackageManager
 * state or in-memory archive metadata (<2ms on IO).
 */
object ExternalStoreLinkResolver {

    const val AURORA_PACKAGE_STABLE = "com.aurora.store"
    const val AURORA_PACKAGE_NIGHTLY = "com.aurora.store.nightly"

    fun findInstalledAuroraPackage(context: Context): String? {
        val pm = context.packageManager
        val candidates = listOf(AURORA_PACKAGE_STABLE, AURORA_PACKAGE_NIGHTLY)
        for (pkg in candidates) {
            val installed = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    fun isTargetDimmed(
        target: ExternalStoreTarget,
        isGooglePlayUnavailable: Boolean,
        isAuroraInstalled: Boolean
    ): Boolean = when (target) {
        ExternalStoreTarget.GOOGLE_PLAY -> isGooglePlayUnavailable
        ExternalStoreTarget.AURORA_STORE -> isGooglePlayUnavailable || !isAuroraInstalled
        ExternalStoreTarget.APKPURE,
        ExternalStoreTarget.APKCOMBO,
        ExternalStoreTarget.APKMIRROR,
        ExternalStoreTarget.UPTODOWN,
        ExternalStoreTarget.APTOIDE -> false
    }

    fun buildWebTargetUrl(
        target: ExternalStoreTarget,
        packageName: String,
        appName: String,
        cachedDirectUrl: String? = null
    ): String {
        val direct = cachedDirectUrl?.trim()?.takeIf { isValidDirectUrlForTarget(target, it) }
        if (direct != null) return direct

        val pkg = packageName.trim()
        val name = appName.trim()
        val encodedPkg = encodeQueryParam(pkg)
        val encodedName = encodeQueryParam(name)

        return when (target) {
            ExternalStoreTarget.GOOGLE_PLAY ->
                "https://play.google.com/store/apps/details?id=$encodedPkg"
            ExternalStoreTarget.AURORA_STORE ->
                "https://play.google.com/store/apps/details?id=$encodedPkg"
            ExternalStoreTarget.APKPURE ->
                "https://apkpure.net/p/$encodedPkg"
            ExternalStoreTarget.APKCOMBO ->
                "https://apkcombo.com/app/$encodedPkg/"
            ExternalStoreTarget.APKMIRROR ->
                "https://www.apkmirror.com/?post_type=app_release&searchtype=app&s=$encodedPkg"
            ExternalStoreTarget.UPTODOWN ->
                "https://en.uptodown.com/android/search?query=${if (name.isNotBlank()) encodedName else encodedPkg}"
            ExternalStoreTarget.APTOIDE ->
                "https://en.aptoide.com/search?query=$encodedPkg"
        }
    }

    suspend fun resolveAndLaunch(
        context: Context,
        target: ExternalStoreTarget,
        packageName: String,
        appName: String,
        cachedApkUrl: String? = null
    ) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return

        when (target) {
            ExternalStoreTarget.GOOGLE_PLAY -> {
                withContext(Dispatchers.Main.immediate) {
                    openPlayListing(context, pkg)
                }
            }

            ExternalStoreTarget.AURORA_STORE -> {
                val auroraPkg = withContext(Dispatchers.IO) {
                    findInstalledAuroraPackage(context)
                } ?: return
                withContext(Dispatchers.Main.immediate) {
                    launchAuroraStore(context, auroraPkg, pkg)
                }
            }

            ExternalStoreTarget.APKPURE,
            ExternalStoreTarget.APKCOMBO,
            ExternalStoreTarget.APKMIRROR,
            ExternalStoreTarget.UPTODOWN,
            ExternalStoreTarget.APTOIDE -> {
                val localDirectUrl = withContext(Dispatchers.IO) {
                    peekLocalDirectUrl(
                        target = target,
                        packageName = pkg,
                        cachedApkUrl = cachedApkUrl
                    )
                }
                val targetUrl = buildWebTargetUrl(
                    target = target,
                    packageName = pkg,
                    appName = appName,
                    cachedDirectUrl = localDirectUrl
                )
                withContext(Dispatchers.Main.immediate) {
                    launchBrowserUrl(context, targetUrl)
                }
            }
        }
    }

    private fun launchAuroraStore(context: Context, auroraPkg: String, packageName: String) {
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=$packageName")
        ).setPackage(auroraPkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val launchedMarket = runCatching {
            if (marketIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(marketIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (launchedMarket) return

        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        ).setPackage(auroraPkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching {
            context.startActivity(webIntent)
        }
    }

    private fun launchBrowserUrl(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!launched) {
            runCatching {
                Toast.makeText(context, url, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun peekLocalDirectUrl(
        target: ExternalStoreTarget,
        packageName: String,
        cachedApkUrl: String?
    ): String? = when (target) {
        ExternalStoreTarget.UPTODOWN -> {
            val candidates = listOfNotNull(
                ArchiveMetadataCache.get(packageName)?.detailPageUrl,
                cachedApkUrl
            )
            candidates.firstOrNull { isValidUptodownAppPageUrl(it) }
        }

        else -> null
    }

    private fun isValidUptodownAppPageUrl(url: String): Boolean {
        val trimmed = url.trim()
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        if (!host.endsWith(".en.uptodown.com") || host == "en.uptodown.com") return false
        val path = parsed.path?.trimEnd('/') ?: return false
        return path == "/android"
    }

    internal fun isValidDirectUrlForTarget(target: ExternalStoreTarget, url: String): Boolean {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https" && scheme != "http") return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        return when (target) {
            ExternalStoreTarget.GOOGLE_PLAY,
            ExternalStoreTarget.AURORA_STORE ->
                host == "play.google.com"
            ExternalStoreTarget.APKPURE ->
                host == "apkpure.net" || host.endsWith(".apkpure.net") ||
                    host == "apkpure.com" || host.endsWith(".apkpure.com")
            ExternalStoreTarget.APKCOMBO ->
                host == "apkcombo.com" || host.endsWith(".apkcombo.com")
            ExternalStoreTarget.APKMIRROR ->
                host == "apkmirror.com" || host.endsWith(".apkmirror.com")
            ExternalStoreTarget.UPTODOWN ->
                host == "uptodown.com" || host.endsWith(".uptodown.com")
            ExternalStoreTarget.APTOIDE ->
                host == "aptoide.com" || host.endsWith(".aptoide.com")
        }
    }

    private fun encodeQueryParam(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
}
