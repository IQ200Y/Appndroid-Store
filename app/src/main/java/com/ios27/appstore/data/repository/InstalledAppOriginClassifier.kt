package com.ios27.appstore.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.ios27.appstore.installer.root.InstallSourceTracker
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Shared, off-main classifier for detecting modded or sideloaded installed apps.
 * Results are cached in memory by `(packageName, longVersionCode, lastUpdateTime, storeManaged, conflict)`
 * so repeated UI reads never re-query [PackageManager] or re-parse X.509 certificates.
 */
object InstalledAppOriginClassifier {

    private val OFFICIAL_STORE_INSTALLERS = setOf(
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.amazon.venezia",
        "com.huawei.appmarket",
        "com.xiaomi.market",
        "com.oppo.market",
        "com.vivo.appstore",
        "org.fdroid.fdroid",
        "org.fdroid.basic",
        "com.aurora.store"
    )

    private val MODDED_CERT_MARKERS = listOf(
        "android debug",
        "androiddebugkey",
        "revanced",
        "lucky patcher",
        "mt manager",
        "np manager",
        "testkey",
        "test-keys",
        "apktool",
        "patched",
        "modded"
    )

    private data class CacheKey(
        val packageName: String,
        val versionCode: Long,
        val lastUpdateTime: Long,
        val isStoreManaged: Boolean,
        val isConflict: Boolean
    )

    private data class CachedEntry(
        val key: CacheKey,
        val warning: UpdateOriginWarning
    )

    private val cache = ConcurrentHashMap<String, CachedEntry>()
    private val _warningsByPackage = MutableStateFlow<Map<String, UpdateOriginWarning>>(emptyMap())
    val warningsByPackage: StateFlow<Map<String, UpdateOriginWarning>> = _warningsByPackage.asStateFlow()

    /** Pure in-memory lookup safe to call synchronously on the main thread during composition. */
    fun getCached(packageName: String): UpdateOriginWarning? = cache[packageName]?.warning

    /**
     * Classifies [packageName] strictly off the main thread on [Dispatchers.IO].
     */
    suspend fun classify(
        context: Context,
        packageName: String,
        storeManagedPackages: Set<String>? = null,
        versionHistoryPackages: Set<String>? = null,
        conflictPackages: Set<String>? = null
    ): UpdateOriginWarning {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return UpdateOriginWarning.NONE
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            try {
                classifySyncOffMain(
                    context = appContext,
                    packageName = pkg,
                    storeManagedPackages = storeManagedPackages,
                    versionHistoryPackages = versionHistoryPackages,
                    conflictPackages = conflictPackages
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                UpdateOriginWarning.NONE
            }
        }
    }

    /**
     * Synchronous classification for callers already running on a background/IO thread
     * (e.g. [UpdatesRepository]). Updates the shared in-memory cache and [warningsByPackage].
     */
    internal fun classifySyncOffMain(
        context: Context,
        packageName: String,
        storeManagedPackages: Set<String>? = null,
        versionHistoryPackages: Set<String>? = null,
        conflictPackages: Set<String>? = null
    ): UpdateOriginWarning {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return UpdateOriginWarning.NONE
        val appContext = context.applicationContext

        val info = queryPackageInfoWithSignatures(appContext, pkg)
        if (info == null) {
            removeCached(pkg)
            return UpdateOriginWarning.NONE
        }

        val versionCode = extractLongVersionCode(info)
        val lastUpdateTime = info.lastUpdateTime
        val managed = storeManagedPackages ?: InstallSourceTracker.getStoreManagedPackages(appContext)
        val versionHistory = versionHistoryPackages ?: run {
            InstallSourceTracker.hydrateVersionHistory(appContext)
            InstallSourceTracker.versionHistoryPackages.value
        }
        val conflicts = conflictPackages ?: InstallSourceTracker.getSignatureConflictPackages(appContext)
        val isStoreManaged = pkg in managed || pkg in versionHistory
        val isConflict = pkg in conflicts

        val key = CacheKey(
            packageName = pkg,
            versionCode = versionCode,
            lastUpdateTime = lastUpdateTime,
            isStoreManaged = isStoreManaged,
            isConflict = isConflict
        )
        cache[pkg]?.let { existing ->
            if (existing.key == key) {
                return existing.warning
            }
        }

        val warning = evaluateOriginWarning(
            context = appContext,
            packageName = pkg,
            info = info,
            isStoreManaged = isStoreManaged,
            isConflict = isConflict
        )
        putCached(pkg, CachedEntry(key = key, warning = warning))
        return warning
    }

    private fun evaluateOriginWarning(
        context: Context,
        packageName: String,
        info: PackageInfo,
        isStoreManaged: Boolean,
        isConflict: Boolean
    ): UpdateOriginWarning {
        val appFlags = info.applicationInfo?.flags ?: 0
        val isSystemOrUpdatedSystem = (appFlags and
            (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        if (isSystemOrUpdatedSystem) return UpdateOriginWarning.NONE

        if (isConflict) {
            return UpdateOriginWarning.CONFIRMED_MODDED
        }

        if (hasModdedSigningCertificate(info)) {
            return UpdateOriginWarning.CONFIRMED_MODDED
        }

        if (isStoreManaged) {
            return UpdateOriginWarning.NONE
        }

        val installer = resolveSystemInstallerPackage(context, packageName)
        val isOfficialStore = installer != null &&
            (installer == context.packageName || installer in OFFICIAL_STORE_INSTALLERS)
        return if (!isOfficialStore) {
            UpdateOriginWarning.SIDELOADED_MAYBE_MODDED
        } else {
            UpdateOriginWarning.NONE
        }
    }

    private fun queryPackageInfoWithSignatures(context: Context, packageName: String): PackageInfo? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun extractLongVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun resolveSystemInstallerPackage(context: Context, packageName: String): String? =
        runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun hasModdedSigningCertificate(info: PackageInfo): Boolean {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
                ?: info.signingInfo?.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return false

        val factory = runCatching { CertificateFactory.getInstance("X.509") }.getOrNull() ?: return false
        for (sig in signatures) {
            val cert = runCatching {
                factory.generateCertificate(ByteArrayInputStream(sig.toByteArray())) as? X509Certificate
            }.getOrNull() ?: continue
            val dn = "${cert.subjectX500Principal?.name.orEmpty()} ${cert.issuerX500Principal?.name.orEmpty()}"
                .lowercase(Locale.ROOT)
            if (MODDED_CERT_MARKERS.any { marker -> dn.contains(marker) }) {
                return true
            }
        }
        return false
    }

    private fun putCached(packageName: String, entry: CachedEntry) {
        val previous = cache.put(packageName, entry)
        if (previous?.warning != entry.warning || _warningsByPackage.value[packageName] != entry.warning) {
            _warningsByPackage.value = cache.mapValues { it.value.warning }
        }
    }

    private fun removeCached(packageName: String) {
        if (cache.remove(packageName) != null) {
            _warningsByPackage.value = cache.mapValues { it.value.warning }
        }
    }
}
