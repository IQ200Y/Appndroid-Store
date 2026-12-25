package com.ios27.appstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.ios27.appstore.R
import com.ios27.appstore.data.repos.FdroidRepoEntity
import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.data.repos.GitHubApkAsset
import com.ios27.appstore.data.repos.GitHubFetchError
import com.ios27.appstore.data.repos.GitHubFetchResult
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repos.TrackedGitHubApp
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reusable F-Droid Repositories and Tracked GitHub Releases sections rendered
 * at the bottom of [DownloadSourcesScreen].
 */
@Composable
internal fun RepositoriesSourcesSections() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val reposFlow = remember(context) { FdroidRepositoryManager.observeRepos(context) }
    val repos by reposFlow.collectAsState(initial = emptyList())
    val syncingIds by FdroidRepositoryManager.syncingRepoIds.collectAsState()
    val trackedGitHub by GitHubReleasesRepository.trackedApps.collectAsState()
    val installedApps by InstalledAppsRepository.installedApps.collectAsState()
    val availableUpdates by UpdatesRepository.availableUpdates.collectAsState()
    val updatesByPkg = remember(availableUpdates) {
        availableUpdates.associateBy { it.packageName }
    }
    val hasPat by GitHubReleasesRepository.hasPersonalAccessToken.collectAsState()
    val settingsState by SettingsRepository.settings.collectAsState()
    val hasTrackedGitHubRepos = trackedGitHub.isNotEmpty()

    LaunchedEffect(Unit) {
        InstalledAppsRepository.ensureStarted(context)
    }

    var showAddRepoDialog by remember { mutableStateOf(false) }
    var showAddGitHubDialog by remember { mutableStateOf(false) }
    var showPatDialog by remember { mutableStateOf(false) }
    var showPatInfoMorph by remember { mutableStateOf(false) }
    var assetPickerApp by remember { mutableStateOf<TrackedGitHubApp?>(null) }
    var lastAssetPickerApp by remember { mutableStateOf<TrackedGitHubApp?>(null) }
    if (assetPickerApp != null) {
        lastAssetPickerApp = assetPickerApp
    }
    var refreshingGitHubSlug by remember { mutableStateOf<String?>(null) }
    val patInfoAnchor = rememberIosMorphMenuAnchor()

    // ---- Section 1: F-Droid Repositories ----
    IosSettingsSectionTitle(stringResource(R.string.repos_fdroid_section))
    IosSettingsCard {
        repos.forEachIndexed { index, repo ->
            val isSyncing = repo.id in syncingIds
            FdroidRepoRow(
                repo = repo,
                isSyncing = isSyncing,
                mutedColor = mutedColor,
                onToggle = { enabled ->
                    scope.launch { FdroidRepositoryManager.toggleRepo(context, repo.id, enabled) }
                },
                onRefresh = {
                    scope.launch {
                        val res = FdroidRepositoryManager.syncRepo(context, repo.id, force = true)
                        val (msg, type) = res.fold(
                            onSuccess = { count -> context.getString(R.string.repos_synced_count_fmt, count) to LiquidGlassNotificationType.Success },
                            onFailure = { context.getString(R.string.repos_sync_failed) to LiquidGlassNotificationType.Error }
                        )
                        LiquidGlassNotificationManager.show(message = msg, type = type)
                    }
                },
                onDelete = if (!repo.isBuiltIn) {
                    { scope.launch { FdroidRepositoryManager.deleteRepo(context, repo.id) } }
                } else null
            )
            if (index < repos.lastIndex) {
                IosSettingsDivider()
            }
        }
        if (repos.isNotEmpty()) {
            IosSettingsDivider()
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAddRepoDialog = true }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = IosBlue,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = stringResource(R.string.repos_add_custom_fdroid),
                color = IosBlue,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
    IosSettingsSectionFooter(stringResource(R.string.repos_fdroid_footer))

    Spacer(Modifier.height(18.dp))

    // ---- Section 2: Tracked GitHub Releases (Two-Card Hierarchy) ----
    IosSettingsSectionTitle(stringResource(R.string.repos_github_section))

    // Card 1: Tracked repositories list + Add repository action
    IosSettingsCard {
        if (trackedGitHub.isEmpty()) {
            Text(
                text = stringResource(R.string.repos_github_empty),
                color = mutedColor,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
        } else {
            trackedGitHub.forEachIndexed { index, ghApp ->
                val installedMatch = remember(ghApp, installedApps) {
                    GitHubReleasesRepository.resolveInstalledPackageForTrackedRepo(context, ghApp, installedApps)
                }
                val resolvedPkg = installedMatch?.packageName?.takeIf { it.isNotBlank() }
                    ?: ghApp.packageName.trim().ifBlank {
                        "github.${ghApp.repoSlug.replace('/', '.').lowercase(Locale.ROOT)}"
                    }
                val normalizedGhApp = if (ghApp.packageName == resolvedPkg) {
                    ghApp
                } else {
                    ghApp.copy(packageName = resolvedPkg)
                }
                val hasUpdate = updatesByPkg.containsKey(resolvedPkg)
                val displayTitle = installedMatch?.appName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: normalizedGhApp.displayName.trim().takeIf { it.isNotEmpty() }
                    ?: normalizedGhApp.repoSlug.substringAfter('/')
                val actionApp = remember(normalizedGhApp, installedMatch, hasUpdate, displayTitle) {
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
                        isInstalled = installedMatch != null,
                        installState = when {
                            installedMatch != null && hasUpdate -> InstallState.UPDATE
                            installedMatch != null -> InstallState.OPEN
                            else -> InstallState.GET
                        },
                        isFree = true
                    )
                }
                GitHubTrackedRow(
                    app = normalizedGhApp,
                    actionApp = actionApp,
                    installedMatch = installedMatch,
                    hasUpdate = hasUpdate,
                    isRefreshing = refreshingGitHubSlug == ghApp.repoSlug,
                    mutedColor = mutedColor,
                    onChooseApk = { assetPickerApp = normalizedGhApp },
                    onRefresh = {
                        scope.launch {
                            refreshingGitHubSlug = ghApp.repoSlug
                            val res = GitHubReleasesRepository.refreshRepo(context, ghApp.repoSlug)
                            refreshingGitHubSlug = null
                            val (msg, type) = when (res) {
                                is GitHubFetchResult.Success -> context.getString(
                                    R.string.repos_github_updated_fmt,
                                    res.app.latestVersionName
                                ) to LiquidGlassNotificationType.Success
                                is GitHubFetchResult.Error -> formatGitHubError(context, res.kind) to LiquidGlassNotificationType.Error
                            }
                            LiquidGlassNotificationManager.show(message = msg, type = type)
                        }
                    },
                    onDelete = {
                        GitHubReleasesRepository.removeRepo(context, ghApp.repoSlug)
                    }
                )
                if (index < trackedGitHub.lastIndex) {
                    IosSettingsDivider()
                }
            }
        }
        IosSettingsDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAddGitHubDialog = true }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = IosBlue,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = stringResource(R.string.repos_github_add),
                color = IosBlue,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    // Card 2: GitHub Configuration (PAT + Quick Button)
    IosSettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showPatDialog = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val keyBadgeTint = if (hasPat) IosGreen else IosBlue
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(keyBadgeTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = keyBadgeTint,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.repos_github_pat_title),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.5.sp
                )
                Text(
                    text = if (hasPat) {
                        stringResource(R.string.repos_github_pat_configured)
                    } else {
                        stringResource(R.string.repos_github_pat_optional)
                    },
                    color = if (hasPat) IosGreen else mutedColor,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .morphMenuAnchor(patInfoAnchor)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { showPatInfoMorph = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.repos_github_pat_guide_title),
                    tint = IosBlue,
                    modifier = Modifier.size(20.dp)
                )

                IosLiquidGlassMorphMenu(
                    expanded = showPatInfoMorph,
                    onDismissRequest = { showPatInfoMorph = false },
                    anchor = patInfoAnchor,
                    anchorCornerRadiusDp = 18.dp,
                    targetCornerRadiusDp = 22.dp,
                    horizontalAlignment = MorphMenuAlignment.End
                ) { maxHeightDp ->
                    GitHubPatInfoMorphCardContent(
                        onDismiss = { showPatInfoMorph = false },
                        maxHeightDp = maxHeightDp
                    )
                }
            }
        }
        IosSettingsDivider()
        val quickBtnEnabled = hasTrackedGitHubRepos
        val quickBtnChecked = settingsState.showGitHubQuickButton && hasTrackedGitHubRepos
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (quickBtnEnabled) 1f else 0.45f)
                .graphicsLayer { clip = false }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (quickBtnEnabled) {
                            Modifier.clickable(interactionSource = null, indication = null) {
                                SettingsRepository.setShowGitHubQuickButton(context, !quickBtnChecked)
                            }
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 2.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_github_quick_button),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = if (quickBtnEnabled) {
                        stringResource(R.string.settings_github_quick_button_sub_active)
                    } else {
                        stringResource(R.string.settings_github_quick_button_sub_empty)
                    },
                    color = mutedColor,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            IosLiquidGlassSwitch(
                checked = quickBtnChecked,
                onCheckedChange = { enabled ->
                    if (quickBtnEnabled) {
                        SettingsRepository.setShowGitHubQuickButton(context, enabled)
                    }
                },
                enabled = quickBtnEnabled
            )
        }
    }
    IosSettingsSectionFooter(stringResource(R.string.repos_github_footer))

    Spacer(Modifier.height(22.dp))

    IosSettingsSectionTitle(stringResource(R.string.settings_archived_apps_title))
    IosSettingsCard {
        val archivedEnabled = settingsState.enableArchivedApps
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { clip = false }
                .clickable(interactionSource = null, indication = null) {
                    SettingsRepository.setEnableArchivedApps(context, !archivedEnabled)
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_archived_apps_title),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_archived_apps_subtitle),
                    color = mutedColor,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            val isDark = LocalAppColors.current.isDark
            val betaText = if (isDark) Color(0xFFFFB340) else Color(0xFFB85D00)
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.archive_beta_badge),
                    color = betaText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                IosLiquidGlassSwitch(
                    checked = archivedEnabled,
                    onCheckedChange = { enabled ->
                        SettingsRepository.setEnableArchivedApps(context, enabled)
                    }
                )
            }
        }
    }

    AddCustomFdroidRepoDialog(
        expanded = showAddRepoDialog,
        onDismiss = { showAddRepoDialog = false },
        onAdd = { url, name, fp ->
            scope.launch {
                val res = FdroidRepositoryManager.addCustomRepo(context, url, name, fp, enabled = true)
                if (res.isSuccess) {
                    showAddRepoDialog = false
                    LiquidGlassNotificationManager.show(
                        message = context.getString(R.string.repos_custom_added),
                        type = LiquidGlassNotificationType.Success
                    )
                } else {
                    LiquidGlassNotificationManager.show(
                        message = context.getString(R.string.repos_invalid_url),
                        type = LiquidGlassNotificationType.Error
                    )
                }
            }
        }
    )

    AddGitHubRepoDialog(
        expanded = showAddGitHubDialog,
        onDismiss = { showAddGitHubDialog = false },
        onAdd = { input, onDone ->
            scope.launch {
                val res = GitHubReleasesRepository.addAndRefreshRepo(context, input)
                onDone()
                when (res) {
                    is GitHubFetchResult.Success -> {
                        showAddGitHubDialog = false
                        LiquidGlassNotificationManager.show(
                            message = context.getString(R.string.repos_github_added_fmt, res.app.repoSlug),
                            type = LiquidGlassNotificationType.Success
                        )
                    }
                    is GitHubFetchResult.Error -> {
                        LiquidGlassNotificationManager.show(
                            message = formatGitHubError(context, res.kind),
                            type = LiquidGlassNotificationType.Error,
                            durationMs = 3600L
                        )
                    }
                }
            }
        }
    )

    GitHubPatDialog(
        expanded = showPatDialog,
        hasExisting = hasPat,
        onDismiss = { showPatDialog = false },
        onSave = { token ->
            GitHubReleasesRepository.setPersonalAccessToken(context, token)
            showPatDialog = false
            LiquidGlassNotificationManager.show(
                message = if (token.isBlank()) context.getString(R.string.repos_github_pat_cleared)
                else context.getString(R.string.repos_github_pat_saved),
                type = LiquidGlassNotificationType.Success
            )
        }
    )

    GitHubAssetPickerDialog(
        expanded = assetPickerApp != null,
        app = lastAssetPickerApp,
        onDismiss = { assetPickerApp = null },
        onSelectAsset = { targetApp, asset ->
            assetPickerApp = null
            val info = GitHubReleasesRepository.buildAppInfoForAsset(targetApp, asset)
            InstallerEngine.startDownload(info)
            LiquidGlassNotificationManager.show(
                message = context.getString(R.string.repos_github_downloading_fmt, asset.name),
                type = LiquidGlassNotificationType.Info
            )
        }
    )
}

/**
 * Morphing `(i)` guide card matching [InstallerInfoMorphCardContent] 1:1:
 * bold title + Optional pill badge, summary, uppercase section label, 4 blue
 * circular step badges, and a full-width blue Got It button.
 */
@Composable
private fun GitHubPatInfoMorphCardContent(
    onDismiss: () -> Unit,
    maxHeightDp: Dp = 480.dp
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val mutedColor = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val cappedMaxHeight = (maxHeightDp - 4.dp).coerceAtLeast(180.dp)

    val steps = listOf(
        R.string.repos_github_pat_step_1_clean,
        R.string.repos_github_pat_step_2_clean,
        R.string.repos_github_pat_step_3_clean,
        R.string.repos_github_pat_step_4_clean
    )

    Column(
        modifier = Modifier
            .widthIn(min = 256.dp, max = 308.dp)
            .heightIn(max = cappedMaxHeight)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 15.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.repos_github_pat_card_title),
                color = primaryText,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.repos_github_pat_badge_optional),
                color = mutedColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.repos_github_pat_guide_note),
            color = mutedColor,
            fontSize = 12.5.sp,
            lineHeight = 17.5.sp
        )

        Spacer(Modifier.height(11.dp))
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        Spacer(Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.repos_github_pat_steps_header),
            color = IosBlue,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )

        Spacer(Modifier.height(7.dp))

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            steps.forEachIndexed { index, stepRes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "${index + 1}.",
                        color = IosBlue,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = androidx.compose.ui.text.TextStyle(
                            fontFamily = com.ios27.appstore.ui.theme.IosFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        modifier = Modifier.widthIn(min = 18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(stepRes),
                        color = primaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(Modifier.height(13.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(CircleShape)
                .background(IosBlue)
                .clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.installer_guide_got_it),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun FdroidRepoRow(
    repo: FdroidRepoEntity,
    isSyncing: Boolean,
    mutedColor: Color,
    onToggle: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { clip = false }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = repo.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = repo.baseUrl,
                color = mutedColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val statusText = when {
                isSyncing -> stringResource(R.string.repos_syncing)
                !repo.lastError.isNullOrBlank() -> repo.lastError
                repo.appCount > 0 -> stringResource(R.string.repos_indexed_apps_fmt, repo.appCount)
                else -> stringResource(R.string.repos_not_synced_yet)
            }
            Text(
                text = statusText,
                color = if (!repo.lastError.isNullOrBlank()) IosRed else mutedColor,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (repo.fingerprint.isNotBlank()) {
                Text(
                    text = "SHA-256: ${repo.fingerprint.take(16)}…",
                    color = mutedColor.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        if (isSyncing) {
            CircularProgressIndicator(
                color = IosBlue,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        } else if (repo.enabled) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRefresh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.repos_refresh_cd),
                    tint = IosBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.repos_delete_cd),
                    tint = IosRed,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        IosLiquidGlassSwitch(
            checked = repo.enabled,
            onCheckedChange = onToggle
        )
    }
}

@Composable
private fun GitHubTrackedRow(
    app: TrackedGitHubApp,
    actionApp: AppInfo,
    installedMatch: InstalledAppItem?,
    hasUpdate: Boolean,
    isRefreshing: Boolean,
    mutedColor: Color,
    onChooseApk: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val metaTextStyle = remember { TextStyle(fontFeatureSettings = "tnum") }
    var showOverflowMenu by remember(app.repoSlug) { mutableStateOf(false) }
    val overflowAnchor = rememberIosMorphMenuAnchor()

    val resolvedPkg = installedMatch?.packageName ?: app.packageName.trim().takeIf { it.isNotEmpty() }
    val localBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = resolvedPkg) {
        value = if (resolvedPkg.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = context.packageManager.getApplicationIcon(resolvedPkg)
                    drawable.toBitmap(width = 120, height = 120).asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val remoteIconUrl = app.iconUrl.trim()
    val remotePainter = if (localBitmap == null && remoteIconUrl.isNotBlank()) {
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
    val hasRemoteIcon = remotePainter != null && remotePainter.state !is AsyncImagePainter.State.Error
    val hasRealIcon = localBitmap != null || hasRemoteIcon

    val best = remember(app.assets) { GitHubReleasesRepository.selectBestApkAsset(app.assets) }
    val knownAbi = best?.abiHint
        ?.trim()
        ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
    val sizeText = best?.sizeBytes
        ?.takeIf { it > 0L }
        ?.let { InstalledAppsRepository.formatApkSize(it) }
    val metadataLine = remember(app.repoSlug, app.latestTag, sizeText, knownAbi) {
        listOfNotNull(
            app.repoSlug,
            app.latestTag.trim().takeIf { it.isNotBlank() },
            sizeText,
            knownAbi
        ).joinToString(" · ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasRealIcon) {
            val iconShape = RoundedCornerShape(10.dp)
            val iconBorder = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(iconShape)
                    .border(0.5.dp, iconBorder, iconShape),
                contentAlignment = Alignment.Center
            ) {
                if (localBitmap != null) {
                    Image(
                        bitmap = localBitmap!!,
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
            Spacer(Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.displayName.ifBlank { app.repoSlug.substringAfter('/') },
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = metadataLine,
                color = mutedColor,
                fontSize = 12.5.sp,
                style = metaTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(10.dp))

        if (isRefreshing) {
            CircularProgressIndicator(
                color = IosBlue,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
        } else {
            IosAppActionButton(
                app = actionApp,
                variant = if (installedMatch != null && !hasUpdate) {
                    IosActionButtonVariant.SECONDARY_PILL
                } else {
                    IosActionButtonVariant.PRIMARY_BLUE
                },
                compact = false,
                enableMicroDrag = true,
                onInterceptStartClick = when {
                    app.assets.size > 1 -> onChooseApk
                    app.assets.isEmpty() -> {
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
            Spacer(Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .morphMenuAnchor(overflowAnchor)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { showOverflowMenu = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.updates_more_actions_cd),
                    tint = mutedColor,
                    modifier = Modifier.size(19.dp)
                )

                IosLiquidGlassMorphMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false },
                    anchor = overflowAnchor,
                    anchorCornerRadiusDp = 16.dp,
                    targetCornerRadiusDp = 18.dp,
                    horizontalAlignment = MorphMenuAlignment.End
                ) {
                    val menuDividerColor = if (isDark) {
                        Color.White.copy(alpha = 0.10f)
                    } else {
                        Color.Black.copy(alpha = 0.08f)
                    }
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .widthIn(min = 180.dp, max = 236.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    showOverflowMenu = false
                                    onRefresh()
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = IosBlue,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = stringResource(R.string.repos_refresh_cd),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (app.assets.size > 1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(menuDividerColor)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        showOverflowMenu = false
                                        onChooseApk()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = IosBlue,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = stringResource(R.string.repos_github_choose_apk),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(menuDividerColor)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    showOverflowMenu = false
                                    onDelete()
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = IosRed,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = stringResource(R.string.repos_delete_cd),
                                color = IosRed,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomFdroidRepoDialog(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAdd: (url: String, name: String, fingerprint: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    LaunchedEffect(expanded) {
        if (expanded) {
            url = ""
            name = ""
            fingerprint = ""
        }
    }
    Ios26LiquidGlassModal(
        expanded = expanded,
        title = stringResource(R.string.repos_add_custom_fdroid),
        onDismissRequest = onDismiss,
        actions = listOf(
            Ios26AlertAction(
                label = stringResource(R.string.common_cancel),
                role = Ios26AlertActionRole.DEFAULT,
                onClick = onDismiss
            ),
            Ios26AlertAction(
                label = stringResource(R.string.common_add),
                role = Ios26AlertActionRole.PRIMARY,
                enabled = url.isNotBlank(),
                onClick = { onAdd(url, name, fingerprint) }
            )
        )
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Ios26LiquidGlassTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = stringResource(R.string.repos_url_hint)
            )
            Ios26LiquidGlassTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.repos_name_optional_hint)
            )
            Ios26LiquidGlassTextField(
                value = fingerprint,
                onValueChange = { fingerprint = it },
                placeholder = stringResource(R.string.repos_fingerprint_optional_hint)
            )
        }
    }
}

@Composable
private fun AddGitHubRepoDialog(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAdd: (input: String, onDone: () -> Unit) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) {
            input = ""
            isLoading = false
        }
    }
    Ios26LiquidGlassModal(
        expanded = expanded,
        title = stringResource(R.string.repos_github_add),
        onDismissRequest = { if (!isLoading) onDismiss() },
        dismissOnClickOutside = !isLoading,
        dismissOnBackPress = !isLoading,
        actions = listOf(
            Ios26AlertAction(
                label = stringResource(R.string.common_cancel),
                role = Ios26AlertActionRole.DEFAULT,
                enabled = !isLoading,
                onClick = { if (!isLoading) onDismiss() }
            ),
            Ios26AlertAction(
                label = stringResource(R.string.common_add),
                role = Ios26AlertActionRole.PRIMARY,
                enabled = !isLoading && input.isNotBlank(),
                onClick = {
                    isLoading = true
                    onAdd(input) { isLoading = false }
                }
            )
        )
    ) {
        Ios26LiquidGlassTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = stringResource(R.string.repos_github_slug_hint),
            enabled = !isLoading
        )
        if (isLoading) {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                CircularProgressIndicator(
                    color = IosBlue,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.repos_github_fetching),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun GitHubPatDialog(
    expanded: Boolean,
    hasExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    LaunchedEffect(expanded) {
        if (expanded) {
            token = ""
        }
    }
    val actions = buildList {
        add(
            Ios26AlertAction(
                label = stringResource(R.string.common_save),
                role = Ios26AlertActionRole.PRIMARY,
                enabled = token.isNotBlank(),
                onClick = { onSave(token) }
            )
        )
        if (hasExisting) {
            add(
                Ios26AlertAction(
                    label = stringResource(R.string.common_clear),
                    role = Ios26AlertActionRole.DESTRUCTIVE,
                    onClick = { onSave("") }
                )
            )
        }
        add(
            Ios26AlertAction(
                label = stringResource(R.string.common_cancel),
                role = Ios26AlertActionRole.DEFAULT,
                onClick = onDismiss
            )
        )
    }
    Ios26LiquidGlassModal(
        expanded = expanded,
        title = stringResource(R.string.repos_github_pat_title),
        subtitle = stringResource(R.string.repos_github_pat_dialog_desc),
        onDismissRequest = onDismiss,
        actions = actions
    ) {
        Ios26LiquidGlassTextField(
            value = token,
            onValueChange = { token = it },
            placeholder = "ghp_... / github_pat_...",
            isPassword = true
        )
    }
}

@Composable
private fun GitHubAssetPickerDialog(
    expanded: Boolean,
    app: TrackedGitHubApp?,
    onDismiss: () -> Unit,
    onSelectAsset: (TrackedGitHubApp, GitHubApkAsset) -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val rowBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val recommended = remember(app?.assets) {
        app?.assets?.let { GitHubReleasesRepository.selectBestApkAsset(it) }
    }
    Ios26LiquidGlassModal(
        expanded = expanded && app != null,
        title = stringResource(R.string.repos_github_choose_apk),
        onDismissRequest = onDismiss,
        actions = listOf(
            Ios26AlertAction(
                label = stringResource(R.string.common_cancel),
                role = Ios26AlertActionRole.DEFAULT,
                onClick = onDismiss
            )
        )
    ) {
        if (app != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                app.assets.forEach { asset ->
                    val isBest = asset == recommended
                    val knownAbi = asset.abiHint
                        .trim()
                        .takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                    val sizeTxt = if (asset.sizeBytes > 0L) {
                        InstalledAppsRepository.formatApkSize(asset.sizeBytes)
                    } else {
                        null
                    }
                    val subtitleParts = listOfNotNull(
                        knownAbi,
                        sizeTxt,
                        if (isBest) stringResource(R.string.repos_github_recommended_abi) else null
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isBest) IosBlue.copy(alpha = 0.16f) else rowBg)
                            .clickable(role = Role.Button) { onSelectAsset(app, asset) }
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.name,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = if (isBest) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subtitleParts.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitleParts.joinToString(" · "),
                                    fontSize = 11.5.sp,
                                    color = if (isBest) IosBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatGitHubError(context: android.content.Context, kind: GitHubFetchError): String = when (kind) {
    GitHubFetchError.OFFLINE -> context.getString(R.string.download_blocked_offline)
    GitHubFetchError.RATE_LIMITED -> context.getString(R.string.repos_github_err_rate_limit)
    GitHubFetchError.NOT_FOUND -> context.getString(R.string.repos_github_err_not_found)
    GitHubFetchError.NO_APK_ASSETS -> context.getString(R.string.repos_github_err_no_apk)
    GitHubFetchError.NETWORK_ERROR -> context.getString(R.string.repos_github_err_network)
}
