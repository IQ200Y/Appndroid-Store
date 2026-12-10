package com.ios27.appstore.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.InstalledAppOriginClassifier
import com.ios27.appstore.data.repository.UpdateOriginWarning
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Mirrors [IosAppActionButton]'s `hasPendingUpdate` state so warnings only appear when
 * an installed app currently displays an `UPDATE` button.
 */
@Composable
fun rememberAppHasPendingUpdate(app: AppInfo): Boolean {
    val pkg = app.packageName
    if (pkg.isBlank()) return false

    val installedNow by remember(pkg, app.isInstalled) {
        InstalledPackageMonitor.launchablePackages
            .map { packages ->
                if (!InstalledPackageMonitor.isLoaded) app.isInstalled
                else pkg in packages
            }
            .distinctUntilChanged()
    }.collectAsState(
        initial = if (!InstalledPackageMonitor.isLoaded) app.isInstalled
        else pkg in InstalledPackageMonitor.launchablePackages.value
    )

    val isKnownUpdate by remember(pkg) {
        UpdatesRepository.availableUpdatePackages
            .map { pkg in it }
            .distinctUntilChanged()
    }.collectAsState(initial = pkg in UpdatesRepository.availableUpdatePackages.value)

    val installedVersionCode by remember(pkg) {
        InstalledPackageMonitor.installedVersions
            .map { versions -> versions[pkg] }
            .distinctUntilChanged()
    }.collectAsState(
        initial = InstalledPackageMonitor.currentInstalledVersions()?.get(pkg)
    )

    val isPackageInstalled = installedNow || installedVersionCode != null
    val appHasNewerStoreVersion = app.versionCode > 0L &&
        installedVersionCode != null &&
        installedVersionCode!! < app.versionCode
    val legacyFlaggedUpdate = app.installState == InstallState.UPDATE &&
        (app.versionCode <= 0L || installedVersionCode == null || installedVersionCode!! < app.versionCode)
    return isPackageInstalled && (isKnownUpdate || appHasNewerStoreVersion || legacyFlaggedUpdate)
}

/**
 * Reads the cached [UpdateOriginWarning] synchronously and triggers an off-main
 * [InstalledAppOriginClassifier.classify] lookup only when [isUpdateAvailable] is true.
 */
@Composable
fun rememberAppOriginWarning(
    packageName: String,
    isUpdateAvailable: Boolean
): UpdateOriginWarning {
    if (!isUpdateAvailable || packageName.isBlank()) return UpdateOriginWarning.NONE

    val context = LocalContext.current
    val installedVersionCode by remember(packageName) {
        InstalledPackageMonitor.installedVersions
            .map { versions -> versions[packageName] }
            .distinctUntilChanged()
    }.collectAsState(
        initial = InstalledPackageMonitor.currentInstalledVersions()?.get(packageName)
    )

    val initialWarning = remember(packageName) {
        InstalledAppOriginClassifier.getCached(packageName)
            ?: UpdatesRepository.availableUpdates.value
                .firstOrNull { it.packageName == packageName }
                ?.originWarning
            ?: UpdateOriginWarning.NONE
    }

    val warning by remember(packageName) {
        InstalledAppOriginClassifier.warningsByPackage
            .map { it[packageName] }
            .distinctUntilChanged()
    }.collectAsState(initial = InstalledAppOriginClassifier.getCached(packageName))

    LaunchedEffect(packageName, isUpdateAvailable, installedVersionCode) {
        if (isUpdateAvailable) {
            InstalledAppOriginClassifier.classify(context, packageName)
        }
    }

    return warning ?: initialWarning
}

/**
 * Compact amber warning label matching `AvailableUpdateRow` in the Updates sheet.
 */
@Composable
fun AppOriginWarningText(
    warning: UpdateOriginWarning,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    fontSize: TextUnit = 11.5.sp,
    lineHeight: TextUnit = 15.sp
) {
    if (warning == UpdateOriginWarning.NONE) return
    val warningRes = when (warning) {
        UpdateOriginWarning.CONFIRMED_MODDED -> R.string.updates_warning_confirmed_modded
        UpdateOriginWarning.SIDELOADED_MAYBE_MODDED -> R.string.updates_warning_sideloaded_maybe_modded
        UpdateOriginWarning.NONE -> return
    }
    val warningColor = if (LocalAppColors.current.isDark) {
        Color(0xFFFFB340)
    } else {
        Color(0xFFB25E00)
    }
    Text(
        text = stringResource(warningRes),
        color = warningColor,
        fontSize = fontSize,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}
