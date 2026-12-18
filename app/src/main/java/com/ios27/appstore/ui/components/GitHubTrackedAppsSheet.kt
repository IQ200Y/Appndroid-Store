package com.ios27.appstore.ui.components

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.ios27.appstore.R
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repos.GitHubApkAsset
import com.ios27.appstore.data.repos.GitHubFetchResult
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repos.TrackedGitHubApp
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-window expandable iOS 27 sheet listing the user's tracked GitHub repositories
 * and installed GitHub-sourced apps with direct Open / Update / Install actions.
 */
@Composable
fun GitHubTrackedAppsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val trackedRepos by GitHubReleasesRepository.trackedApps.collectAsState()
    val installedApps by InstalledAppsRepository.installedApps.collectAsState()
    val availableUpdates by UpdatesRepository.availableUpdates.collectAsState()
    val progressByPackage by InstallManager.progressByPackage.collectAsState()

    val installedByPkg = remember(installedApps) {
        installedApps.associateBy { it.packageName }
    }
    val updatesByPkg = remember(availableUpdates) {
        availableUpdates.associateBy { it.packageName }
    }

    var isRefreshingAll by remember { mutableStateOf(false) }
    var assetPickerApp by remember { mutableStateOf<TrackedGitHubApp?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            GitHubReleasesRepository.init(context)
            InstalledAppsRepository.ensureStarted(context)
            InstalledAppsRepository.refreshInstalledApps(context)
        } else {
            assetPickerApp = null
        }
    }

    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12
        }
    }

    fun triggerGitHubDownload(ghApp: TrackedGitHubApp, asset: GitHubApkAsset) {
        val info = GitHubReleasesRepository.buildAppInfoForAsset(ghApp, asset)
        InstallerEngine.startDownload(info)
        LiquidGlassNotificationManager.show(
            message = context.getString(R.string.repos_github_downloading_fmt, asset.name),
            type = LiquidGlassNotificationType.Info
        )
    }

    IosExpandableSheetOverlay(
        visible = visible,
        title = stringResource(R.string.github_apps_sheet_title),
        onDismiss = onDismiss,
        onExitAnimationFinished = onExitAnimationFinished,
        modifier = modifier,
        isScrolled = isScrolled,
        leadingAction = { backdrop ->
            IosSheetGlassCircleButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.repos_refresh_cd),
                backdrop = backdrop,
                isActive = visible,
                onClick = {
                    if (!NetworkMonitor.refreshNow()) {
                        InstallManager.notifyUser(context.getString(R.string.download_blocked_offline))
                    } else if (!isRefreshingAll && trackedRepos.isNotEmpty()) {
                        scope.launch {
                            isRefreshingAll = true
                            try {
                                var latestTag: String? = null
                                for (repo in trackedRepos) {
                                    val res = GitHubReleasesRepository.refreshRepo(context, repo.repoSlug)
                                    if (res is GitHubFetchResult.Success) {
                                        latestTag = res.app.latestVersionName
                                    }
                                }
                                UpdatesRepository.checkForUpdates(context, force = true)
                                if (!latestTag.isNullOrBlank() && trackedRepos.size == 1) {
                                    LiquidGlassNotificationManager.show(
                                        message = context.getString(R.string.repos_github_updated_fmt, latestTag),
                                        type = LiquidGlassNotificationType.Success
                                    )
                                }
                            } finally {
                                isRefreshingAll = false
                            }
                        }
                    }
                }
            )
        }
    ) { topContentPadding, bottomContentPadding ->
        if (trackedRepos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = topContentPadding,
                        start = 24.dp,
                        end = 24.dp,
                        bottom = bottomContentPadding
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_github_mark),
                        contentDescription = null,
                        tint = mutedColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.github_apps_empty_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.github_apps_empty_subtitle),
                        color = mutedColor,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topContentPadding + 6.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding
                )
            ) {
                if (isRefreshingAll) {
                    item(key = "github-refresh-banner", contentType = "github-refresh") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = IosBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.repos_github_fetching),
                                color = mutedColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }

                itemsIndexed(
                    items = trackedRepos,
                    key = { _, item -> item.repoSlug },
                    contentType = { _, _ -> "github-tracked-row" }
                ) { index, ghApp ->
                    val pkg = ghApp.packageName.trim()
                    val installedItem: InstalledAppItem? = pkg.takeIf { it.isNotEmpty() }?.let { installedByPkg[it] }
                    val hasUpdate = pkg.isNotEmpty() && updatesByPkg.containsKey(pkg)
                    val activeProgress = pkg.takeIf { it.isNotEmpty() }?.let { progressByPackage[it] }

                    IosGroupedCardRow(
                        index = index,
                        totalCount = trackedRepos.size,
                        dividerStartPadding = 79.dp
                    ) {
                        GitHubQuickSheetRow(
                            ghApp = ghApp,
                            installedItem = installedItem,
                            hasUpdate = hasUpdate,
                            activePhase = activeProgress?.phase,
                            activeProgressFraction = activeProgress?.progress ?: 0f,
                            onActionClick = {
                                when {
                                    installedItem != null && !hasUpdate -> {
                                        val launchIntent = context.packageManager
                                            .getLaunchIntentForPackage(installedItem.packageName)
                                        if (launchIntent != null) {
                                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            runCatching { context.startActivity(launchIntent) }
                                        }
                                    }
                                    ghApp.assets.size > 1 -> {
                                        assetPickerApp = ghApp
                                    }
                                    else -> {
                                        val best = GitHubReleasesRepository.selectBestApkAsset(ghApp.assets)
                                        if (best != null) {
                                            triggerGitHubDownload(ghApp, best)
                                        } else {
                                            LiquidGlassNotificationManager.show(
                                                message = context.getString(R.string.repos_github_err_no_apk),
                                                type = LiquidGlassNotificationType.Warning
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    val pickerTarget = assetPickerApp
    if (pickerTarget != null) {
        val recommended = remember(pickerTarget) {
            GitHubReleasesRepository.selectBestApkAsset(pickerTarget.assets)?.name
        }
        AlertDialog(
            onDismissRequest = { assetPickerApp = null },
            title = {
                Text(
                    text = stringResource(R.string.repos_github_choose_apk),
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pickerTarget.assets.forEach { asset ->
                        val isRec = asset.name == recommended
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .clickable {
                                    assetPickerApp = null
                                    triggerGitHubDownload(pickerTarget, asset)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = asset.name,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sizeLabel = if (asset.sizeBytes > 0L) {
                                    InstalledAppsRepository.formatApkSize(asset.sizeBytes)
                                } else {
                                    asset.abiHint
                                }
                                Text(
                                    text = if (isRec) {
                                        "${stringResource(R.string.repos_github_recommended_abi)} · $sizeLabel"
                                    } else {
                                        sizeLabel
                                    },
                                    color = if (isRec) IosBlue else mutedColor,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { assetPickerApp = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun GitHubQuickSheetRow(
    ghApp: TrackedGitHubApp,
    installedItem: InstalledAppItem?,
    hasUpdate: Boolean,
    activePhase: InstallPhase?,
    activeProgressFraction: Float,
    onActionClick: () -> Unit
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val isDark = LocalAppColors.current.isDark
    val metaTextStyle = remember { TextStyle(fontFeatureSettings = "tnum") }

    val displayTitle = installedItem?.appName?.trim()?.takeIf { it.isNotEmpty() }
        ?: ghApp.displayName.trim().takeIf { it.isNotEmpty() }
        ?: ghApp.repoSlug.substringAfter('/')

    val isBusy = activePhase == InstallPhase.QUEUED ||
        activePhase == InstallPhase.DOWNLOADING ||
        activePhase == InstallPhase.INSTALLING

    val actionLabel = when {
        isBusy -> when (activePhase) {
            InstallPhase.INSTALLING -> stringResource(R.string.notif_installing)
            InstallPhase.QUEUED -> stringResource(R.string.download_queue_queued_label)
            else -> "${(activeProgressFraction * 100f).toInt().coerceIn(0, 100)}%"
        }
        installedItem != null && hasUpdate -> stringResource(R.string.action_update)
        installedItem != null -> stringResource(R.string.action_open)
        else -> stringResource(R.string.action_install)
    }

    val isPrimaryAction = !isBusy && (installedItem == null || hasUpdate)
    val pillBg = when {
        isPrimaryAction -> IosBlue
        isDark -> Color.White.copy(alpha = 0.14f)
        else -> Color(0xFFE5E5EA)
    }
    val pillTextColor = if (isPrimaryAction) Color.White else IosBlue

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GitHubTrackedAppIcon(
            packageName = installedItem?.packageName,
            size = 50.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = ghApp.repoSlug,
                    color = mutedColor,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            val latestClean = ghApp.latestVersionName.trim().ifBlank { ghApp.latestTag.trim() }
            val statusText = when {
                installedItem != null && hasUpdate && latestClean.isNotBlank() ->
                    "v${installedItem.versionName} → $latestClean"
                installedItem != null ->
                    "${stringResource(R.string.version_history_installed_label)} · v${installedItem.versionName}"
                latestClean.isNotBlank() ->
                    "${stringResource(R.string.github_apps_not_installed)} · $latestClean"
                else ->
                    stringResource(R.string.github_apps_not_installed)
            }
            Text(
                text = statusText,
                color = if (hasUpdate) IosBlue else mutedColor,
                fontSize = 12.sp,
                style = metaTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .widthIn(min = 74.dp)
                .clip(CircleShape)
                .background(pillBg)
                .pressScale(0.95f)
                .clickable(enabled = !isBusy, role = Role.Button, onClick = onActionClick)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = actionLabel,
                color = pillTextColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun GitHubTrackedAppIcon(
    packageName: String?,
    size: Dp
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val iconShape = RoundedCornerShape(12.dp)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)

    val installedBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = packageName) {
        value = if (packageName.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    drawable.toBitmap(width = 144, height = 144).asImageBitmap()
                }.getOrNull()
            }
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(iconShape)
            .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
            .border(0.5.dp, borderColor, iconShape),
        contentAlignment = Alignment.Center
    ) {
        val bmp = installedBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_github_mark),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}
