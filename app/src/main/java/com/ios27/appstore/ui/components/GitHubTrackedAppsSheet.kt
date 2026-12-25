package com.ios27.appstore.ui.components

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repos.GitHubApkAsset
import com.ios27.appstore.data.repos.GitHubFetchResult
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repos.TrackedGitHubApp
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale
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

    val updatesByPkg = remember(availableUpdates) {
        availableUpdates.associateBy { it.packageName }
    }

    var isRefreshingAll by remember { mutableStateOf(false) }
    var assetPickerApp by remember { mutableStateOf<TrackedGitHubApp?>(null) }
    var lastPickerTarget by remember { mutableStateOf<TrackedGitHubApp?>(null) }
    if (assetPickerApp != null) {
        lastPickerTarget = assetPickerApp
    }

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
    val blurReveal = rememberProgressiveBlurRevealState(listState)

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
        scrollReveal = blurReveal,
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
                    val installedItem: InstalledAppItem? = remember(ghApp, installedApps) {
                        GitHubReleasesRepository.resolveInstalledPackageForTrackedRepo(
                            context = context,
                            ghApp = ghApp,
                            installedApps = installedApps
                        )
                    }
                    val resolvedPkg = installedItem?.packageName?.takeIf { it.isNotBlank() }
                        ?: ghApp.packageName.trim().ifBlank {
                            "github.${ghApp.repoSlug.replace('/', '.').lowercase(Locale.ROOT)}"
                        }
                    val normalizedGhApp = if (ghApp.packageName == resolvedPkg) {
                        ghApp
                    } else {
                        ghApp.copy(packageName = resolvedPkg)
                    }
                    val hasUpdate = updatesByPkg.containsKey(resolvedPkg)
                    val displayTitle = installedItem?.appName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: normalizedGhApp.displayName.trim().takeIf { it.isNotEmpty() }
                        ?: normalizedGhApp.repoSlug.substringAfter('/')
                    val actionApp = remember(normalizedGhApp, installedItem, hasUpdate, displayTitle) {
                        val bestAsset = GitHubReleasesRepository.selectBestApkAsset(normalizedGhApp.assets)
                        val base = bestAsset?.let {
                            GitHubReleasesRepository.buildAppInfoForAsset(normalizedGhApp, it)
                        } ?: AppInfo(
                            packageName = resolvedPkg,
                            name = displayTitle,
                            source = "${GitHubReleasesRepository.SOURCE_PREFIX}${normalizedGhApp.repoSlug}",
                            metadataSource = "GitHub Releases"
                        )
                        base.copy(
                            packageName = resolvedPkg,
                            name = displayTitle,
                            isInstalled = installedItem != null,
                            installState = when {
                                installedItem != null && hasUpdate -> InstallState.UPDATE
                                installedItem != null -> InstallState.OPEN
                                else -> InstallState.GET
                            },
                            isFree = true
                        )
                    }

                    val installedBitmap by produceState<ImageBitmap?>(
                        initialValue = null,
                        key1 = installedItem?.packageName
                    ) {
                        val pkgName = installedItem?.packageName
                        value = if (pkgName.isNullOrBlank()) {
                            null
                        } else {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    val drawable = context.packageManager.getApplicationIcon(pkgName)
                                    drawable.toBitmap(width = 144, height = 144).asImageBitmap()
                                }.getOrNull()
                            }
                        }
                    }
                    val remoteIconUrl = ghApp.iconUrl.trim()
                    val remotePainter = if (installedBitmap == null && remoteIconUrl.isNotBlank()) {
                        rememberAsyncImagePainter(
                            model = remember(remoteIconUrl, context) {
                                ImageRequest.Builder(context)
                                    .data(remoteIconUrl)
                                    .crossfade(true)
                                    .build()
                            }
                        )
                    } else {
                        null
                    }
                    val hasRealIcon = installedBitmap != null ||
                        (remotePainter != null && remotePainter.state !is AsyncImagePainter.State.Error)

                    IosGroupedCardRow(
                        index = index,
                        totalCount = trackedRepos.size,
                        dividerStartPadding = if (hasRealIcon) 77.dp else 16.dp
                    ) {
                        GitHubQuickSheetRow(
                            ghApp = normalizedGhApp,
                            actionApp = actionApp,
                            installedItem = installedItem,
                            installedBitmap = installedBitmap,
                            remotePainter = remotePainter,
                            hasRealIcon = hasRealIcon,
                            hasUpdate = hasUpdate,
                            onOpenAssetPicker = { assetPickerApp = normalizedGhApp }
                        )
                    }
                }
            }
        }
    }

    val isDark = LocalAppColors.current.isDark
    val pickerRowBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val pickerTarget = lastPickerTarget
    val recommended = remember(pickerTarget) {
        pickerTarget?.let { GitHubReleasesRepository.selectBestApkAsset(it.assets)?.name }
    }
    Ios26LiquidGlassModal(
        expanded = assetPickerApp != null && pickerTarget != null,
        title = stringResource(R.string.repos_github_choose_apk),
        onDismissRequest = { assetPickerApp = null },
        actions = listOf(
            Ios26AlertAction(
                label = stringResource(R.string.common_cancel),
                role = Ios26AlertActionRole.DEFAULT,
                onClick = { assetPickerApp = null }
            )
        )
    ) {
        if (pickerTarget != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pickerTarget.assets.forEach { asset ->
                    val isRec = asset.name == recommended
                    val knownAbi = asset.abiHint
                        .trim()
                        .takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                    val sizeLabel = if (asset.sizeBytes > 0L) {
                        InstalledAppsRepository.formatApkSize(asset.sizeBytes)
                    } else {
                        null
                    }
                    val metaParts = listOfNotNull(
                        if (isRec) stringResource(R.string.repos_github_recommended_abi) else null,
                        sizeLabel,
                        knownAbi
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isRec) IosBlue.copy(alpha = 0.16f) else pickerRowBg)
                            .clickable(role = Role.Button) {
                                assetPickerApp = null
                                triggerGitHubDownload(pickerTarget, asset)
                            }
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.name,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = if (isRec) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (metaParts.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = metaParts.joinToString(" · "),
                                    color = if (isRec) IosBlue else mutedColor,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GitHubQuickSheetRow(
    ghApp: TrackedGitHubApp,
    actionApp: AppInfo,
    installedItem: InstalledAppItem?,
    installedBitmap: ImageBitmap?,
    remotePainter: AsyncImagePainter?,
    hasRealIcon: Boolean,
    hasUpdate: Boolean,
    onOpenAssetPicker: () -> Unit
) {
    val context = LocalContext.current
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val metaTextStyle = remember { TextStyle(fontFeatureSettings = "tnum") }

    val displayTitle = installedItem?.appName?.trim()?.takeIf { it.isNotEmpty() }
        ?: ghApp.displayName.trim().takeIf { it.isNotEmpty() }
        ?: ghApp.repoSlug.substringAfter('/')

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasRealIcon) {
            GitHubRealAppIcon(
                installedBitmap = installedBitmap,
                remotePainter = remotePainter,
                size = 50.dp
            )
            Spacer(Modifier.width(12.dp))
        }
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
        IosAppActionButton(
            app = actionApp,
            variant = if (installedItem != null && !hasUpdate) {
                IosActionButtonVariant.SECONDARY_PILL
            } else {
                IosActionButtonVariant.PRIMARY_BLUE
            },
            compact = false,
            enableMicroDrag = true,
            onInterceptStartClick = when {
                ghApp.assets.size > 1 -> onOpenAssetPicker
                ghApp.assets.isEmpty() -> {
                    {
                        LiquidGlassNotificationManager.show(
                            message = context.getString(R.string.repos_github_err_no_apk),
                            type = LiquidGlassNotificationType.Warning
                        )
                    }
                }
                else -> null
            }
        )
    }
}

@Composable
private fun GitHubRealAppIcon(
    installedBitmap: ImageBitmap?,
    remotePainter: AsyncImagePainter?,
    size: Dp
) {
    val isDark = LocalAppColors.current.isDark
    val iconShape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .size(size)
            .clip(iconShape)
            .then(
                if (installedBitmap != null || remotePainter != null) {
                    Modifier.iosLiquidGlassIconRim(
                        shape = iconShape,
                        isDarkTheme = isDark,
                        strokeWidth = 0.85.dp
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (installedBitmap != null) {
            Image(
                bitmap = installedBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (remotePainter != null) {
            Image(
                painter = remotePainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
