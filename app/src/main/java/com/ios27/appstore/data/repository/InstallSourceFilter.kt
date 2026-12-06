package com.ios27.appstore.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Resolves the authoritative install source for installed packages across Android 8.0–17
 * and enforces the default Play-compatible store allowlist to prevent signature conflicts
 * with FOSS, Galaxy Store, or arbitrary sideloaded APKs.
 */
object InstallSourceFilter {

    /** Mainstream Play-compatible store package names allowed by default for update checks. */
    val DEFAULT_ALLOWED_INSTALLERS: Set<String> = setOf(
        "com.android.vending",          // Google Play
        "com.aurora.store",             // Aurora Store
        "com.aurora.store.nightly",     // Aurora Store Nightly
        "com.apkpure.aegon",            // APKPure
        "cm.aptoide.pt",                // Aptoide
        "com.uptodown",                 // Uptodown
        "com.apkmirror.helper.prod"     // APKMirror Installer
    )

    /** Generic system/shell installers that should fall back to initiating package or local registry. */
    val GENERIC_SYSTEM_INSTALLERS: Set<String> = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.shell"
    )

    /**
     * Resolves the authoritative installer package for [packageName].
     * Must be called off the main thread (`Dispatchers.IO`).
     */
    fun resolveAuthoritativeInstaller(
        pm: PackageManager,
        ownPackage: String,
        packageName: String,
        storeManagedPackages: Set<String>
    ): String? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val info = runCatching { pm.getInstallSourceInfo(pkg) }.getOrNull()
            return resolveApi30Installer(
                installingPackageName = info?.installingPackageName,
                initiatingPackageName = info?.initiatingPackageName,
                ownPackage = ownPackage,
                packageName = pkg,
                storeManagedPackages = storeManagedPackages
            )
        }

        @Suppress("DEPRECATION")
        val legacyInstaller = runCatching { pm.getInstallerPackageName(pkg) }.getOrNull()
        return resolveLegacyInstaller(
            installerPackageName = legacyInstaller,
            ownPackage = ownPackage,
            packageName = pkg,
            storeManagedPackages = storeManagedPackages
        )
    }

    internal fun resolveApi30Installer(
        installingPackageName: String?,
        initiatingPackageName: String?,
        ownPackage: String,
        packageName: String,
        storeManagedPackages: Set<String>
    ): String? {
        val installing = installingPackageName?.trim()?.takeIf { it.isNotEmpty() }
        val initiating = initiatingPackageName?.trim()?.takeIf { it.isNotEmpty() }

        // Authoritative last updater: prevents Play -> F-Droid/Discoverium updated apps from leaking.
        if (installing != null && installing !in GENERIC_SYSTEM_INSTALLERS) {
            return installing
        }
        if (initiating != null && initiating !in GENERIC_SYSTEM_INSTALLERS) {
            return initiating
        }
        if (packageName in storeManagedPackages) {
            return ownPackage
        }
        return initiating ?: installing
    }

    internal fun resolveLegacyInstaller(
        installerPackageName: String?,
        ownPackage: String,
        packageName: String,
        storeManagedPackages: Set<String>
    ): String? {
        val legacy = installerPackageName?.trim()?.takeIf { it.isNotEmpty() }
        if (legacy != null && legacy !in GENERIC_SYSTEM_INSTALLERS) {
            return legacy
        }
        if (packageName in storeManagedPackages) {
            return ownPackage
        }
        return legacy
    }

    fun isInstallerAllowed(
        authoritativeInstaller: String?,
        ownPackage: String,
        includeSideloaded: Boolean
    ): Boolean {
        if (includeSideloaded) return true
        val normalized = authoritativeInstaller?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return normalized == ownPackage || normalized in DEFAULT_ALLOWED_INSTALLERS
    }

    fun isPackageAllowedForUpdates(
        context: Context,
        packageName: String,
        includeSideloaded: Boolean,
        storeManagedPackages: Set<String>
    ): Boolean {
        if (includeSideloaded) return true
        val appContext = context.applicationContext
        val installer = resolveAuthoritativeInstaller(
            pm = appContext.packageManager,
            ownPackage = appContext.packageName,
            packageName = packageName,
            storeManagedPackages = storeManagedPackages
        )
        return isInstallerAllowed(
            authoritativeInstaller = installer,
            ownPackage = appContext.packageName,
            includeSideloaded = false
        )
    }
}
