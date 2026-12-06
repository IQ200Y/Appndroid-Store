package com.ios27.appstore.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine

/**
 * True when an app comes from Google Play. Cell 4 stores `source = "play"` on
 * Play-backed Room rows; `metadataSource` is checked as a defensive fallback.
 */
internal fun isPlaySourced(app: AppInfo): Boolean =
    app.source.equals("play", ignoreCase = true) ||
        app.metadataSource.contains("play", ignoreCase = true)

/**
 * Platform gate for installing APKs. Bypassed automatically when a silent
 * privileged backend (Root or Shizuku) is active for the selected mode.
 */
internal fun canInstallPackages(context: Context): Boolean =
    InstallerEngine.canSkipUnknownSourcesGate(context) ||
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
        context.packageManager.canRequestPackageInstalls()

/** Sends the user straight to "Install unknown apps" for this store. */
internal fun requestInstallPermission(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

/**
 * Single install entry point for the store UI.
 *
 * Every tap goes through the two-tier resolver in [InstallManager.installSmart]:
 * anonymous Play F-DFE delivery first, then public F-Droid/Izzy APIs. The GET
 * button checks [canInstallPackages] first and launches the system permission
 * screen when needed. Progress/cancel continue to flow through
 * [InstallManager.progress]; failures surface as a Snackbar.
 */
internal fun startAppInstall(app: AppInfo) {
    InstallManager.installSmart(app)
}

/**
 * Single entry point for handing an app off to the official Google Play store.
 * Used by both the paid price pill on [com.ios27.appstore.ui.components.GetButton]
 * and the secondary "Get on Google Play" action on the detail screen so the two
 * paths are byte-for-byte identical.
 *
 * Deep-links into the Play app with an explicit package. When the Play app is not
 * installed (no Activity can handle the market:// URI) it falls back to the real
 * Play web listing. Both failures are caught — a missing handler never crashes the UI.
 */
internal fun openPlayListing(context: Context, packageName: String) {
    if (packageName.isBlank()) return
    val encodedId = Uri.encode(packageName)
    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$encodedId"))
        .setPackage("com.android.vending")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(marketIntent)
        return
    } catch (_: Throwable) {
        // Play app not available — fall through to the web listing.
    }
    val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$encodedId")
    val webIntent = Intent(Intent.ACTION_VIEW, webUri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val resolvedPkg = runCatching {
        context.packageManager.resolveActivity(webIntent, 0)?.activityInfo?.packageName
    }.getOrNull()
    if (resolvedPkg == null || resolvedPkg == context.packageName) {
        // Avoid routing the fallback Play web link back into our own Activity.
        val browserTarget = runCatching {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            context.packageManager.queryIntentActivities(probe, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .firstOrNull { it != context.packageName }
        }.getOrNull()
        if (browserTarget != null) webIntent.setPackage(browserTarget)
    }
    try {
        context.startActivity(webIntent)
    } catch (_: Throwable) {
        LiquidGlassNotificationManager.show(
            message = "Google Play is not available.",
            type = LiquidGlassNotificationType.Error
        )
    }
}
