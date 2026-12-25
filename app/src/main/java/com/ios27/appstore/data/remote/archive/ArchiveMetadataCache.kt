package com.ios27.appstore.data.remote.archive

import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class ArchiveCompatibilityMeta(
    val packageName: String,
    val mirrorName: String, // "Uptodown" or "Aptoide"
    val targetSdk: Int? = null,
    val minSdk: Int? = null,
    val supportedAbis: List<String> = emptyList(),
    val fallbackApkUrl: String? = null,
    val detailPageUrl: String? = null
)

@Immutable
data class ArchivePreviewMedia(
    val packageName: String,
    val screenshots: List<String> = emptyList(),
    val category: String = "",
    val shortDescription: String = "",
    val developer: String = "",
    val apkUrl: String? = null,
    val iconUrl: String? = null,
    val bannerUrl: String? = null
)

/**
 * Strictly isolated, thread-safe in-memory store for Archive-only metadata,
 * preview media, and archived [AppInfo] snapshots.
 *
 * Completely separated from Google Play's shared caches so Archive items can
 * NEVER overwrite or poison normal Google Play, F-Droid, or GitHub app pages.
 */
object ArchiveMetadataCache {

    private val metaByPackage = ConcurrentHashMap<String, ArchiveCompatibilityMeta>()
    private val archiveAppsByPkg = ConcurrentHashMap<String, AppInfo>()
    private val previewByPackage = ConcurrentHashMap<String, ArchivePreviewMedia>()

    @Volatile
    private var pendingArchiveTapPackage: String? = null

    fun markPendingArchiveTap(packageName: String) {
        val pkg = packageName.trim()
        pendingArchiveTapPackage = pkg.ifEmpty { null }
    }

    fun clearPendingArchiveTap() {
        pendingArchiveTapPackage = null
    }

    fun consumePendingArchiveTap(packageName: String): Boolean {
        val pkg = packageName.trim()
        val matches = pkg.isNotEmpty() && pendingArchiveTapPackage == pkg
        pendingArchiveTapPackage = null
        return matches
    }

    fun put(meta: ArchiveCompatibilityMeta) {
        val pkg = meta.packageName.trim()
        if (pkg.isEmpty()) return
        metaByPackage.compute(pkg) { _, prev ->
            if (prev == null) {
                meta.copy(packageName = pkg)
            } else {
                prev.copy(
                    mirrorName = meta.mirrorName.ifBlank { prev.mirrorName },
                    targetSdk = meta.targetSdk ?: prev.targetSdk,
                    minSdk = meta.minSdk ?: prev.minSdk,
                    supportedAbis = meta.supportedAbis.ifEmpty { prev.supportedAbis },
                    fallbackApkUrl = meta.fallbackApkUrl ?: prev.fallbackApkUrl,
                    detailPageUrl = meta.detailPageUrl ?: prev.detailPageUrl
                )
            }
        }
    }

    fun get(packageName: String): ArchiveCompatibilityMeta? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        return metaByPackage[pkg]
    }

    fun putArchivedApp(app: AppInfo) {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return
        archiveAppsByPkg[pkg] = app
    }

    fun getArchivedApp(packageName: String): AppInfo? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        return archiveAppsByPkg[pkg]
    }

    fun putApp(app: AppInfo) = putArchivedApp(app)

    fun getApp(packageName: String): AppInfo? = getArchivedApp(packageName)

    fun putPreview(preview: ArchivePreviewMedia) {
        val pkg = preview.packageName.trim()
        if (pkg.isEmpty()) return
        previewByPackage[pkg] = preview.copy(packageName = pkg)
    }

    fun getPreview(packageName: String): ArchivePreviewMedia? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        return previewByPackage[pkg]
    }
}
