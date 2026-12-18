package com.ios27.appstore.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ios27.appstore.R
import com.ios27.appstore.data.repos.FdroidRepoEntity
import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.data.repos.GitHubApkAsset
import com.ios27.appstore.data.repos.GitHubFetchError
import com.ios27.appstore.data.repos.GitHubFetchResult
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repos.TrackedGitHubApp
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlinx.coroutines.launch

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
    val hasPat by GitHubReleasesRepository.hasPersonalAccessToken.collectAsState()
    val settingsState by SettingsRepository.settings.collectAsState()
    val hasTrackedGitHubRepos = trackedGitHub.isNotEmpty()

    var showAddRepoDialog by remember { mutableStateOf(false) }
    var showAddGitHubDialog by remember { mutableStateOf(false) }
    var showPatDialog by remember { mutableStateOf(false) }
    var showPatInfoMorph by remember { mutableStateOf(false) }
    var assetPickerApp by remember { mutableStateOf<TrackedGitHubApp?>(null) }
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

    // ---- Section 2: Tracked GitHub Releases ----
    IosSettingsSectionTitle(stringResource(R.string.repos_github_section))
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
                GitHubTrackedRow(
                    app = ghApp,
                    isRefreshing = refreshingGitHubSlug == ghApp.repoSlug,
                    mutedColor = mutedColor,
                    onInstall = {
                        if (ghApp.assets.size > 1) {
                            assetPickerApp = ghApp
                        } else {
                            val best = GitHubReleasesRepository.selectBestApkAsset(ghApp.assets)
                            if (best != null) {
                                val info = GitHubReleasesRepository.buildAppInfoForAsset(ghApp, best)
                                InstallerEngine.startDownload(info)
                                LiquidGlassNotificationManager.show(
                                    message = context.getString(R.string.repos_github_downloading_fmt, best.name),
                                    type = LiquidGlassNotificationType.Info
                                )
                            }
                        }
                    },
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
        IosSettingsDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showPatDialog = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = mutedColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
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

    if (showAddRepoDialog) {
        AddCustomFdroidRepoDialog(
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
    }

    if (showAddGitHubDialog) {
        AddGitHubRepoDialog(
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
    }

    if (showPatDialog) {
        GitHubPatDialog(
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
    }

    assetPickerApp?.let { targetApp ->
        GitHubAssetPickerDialog(
            app = targetApp,
            onDismiss = { assetPickerApp = null },
            onSelectAsset = { asset ->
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
private fun IosHighContrastModalCard(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val surface = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val border = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(surface)
                .border(0.75.dp, border, RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun IosModalActionButtons(
    primaryLabel: String,
    primaryEnabled: Boolean = true,
    onPrimary: () -> Unit,
    cancelLabel: String,
    onCancel: () -> Unit,
    destructiveLabel: String? = null,
    onDestructive: (() -> Unit)? = null
) {
    val isDark = LocalAppColors.current.isDark
    val secondaryBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val secondaryFg = MaterialTheme.colorScheme.onSurface
    Spacer(Modifier.height(14.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(CircleShape)
                .background(secondaryBg)
                .clickable(role = Role.Button, onClick = onCancel),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = cancelLabel,
                color = secondaryFg,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(CircleShape)
                .background(if (primaryEnabled) IosBlue else IosBlue.copy(alpha = 0.4f))
                .clickable(enabled = primaryEnabled, role = Role.Button, onClick = onPrimary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = primaryLabel,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
    if (destructiveLabel != null && onDestructive != null) {
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(CircleShape)
                .background(IosRed.copy(alpha = 0.14f))
                .clickable(role = Role.Button, onClick = onDestructive),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = destructiveLabel,
                color = IosRed,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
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
    isRefreshing: Boolean,
    mutedColor: Color,
    onInstall: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.displayName.ifBlank { app.repoSlug.substringAfter('/') },
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${app.repoSlug} · ${app.latestTag.ifBlank { "—" }}",
                color = mutedColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val best = GitHubReleasesRepository.selectBestApkAsset(app.assets)
            if (best != null) {
                Text(
                    text = "${best.name} (${best.abiHint})",
                    color = IosBlue,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        if (app.assets.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onInstall),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.action_get),
                    tint = IosBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        if (isRefreshing) {
            CircularProgressIndicator(
                color = IosBlue,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
        } else {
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
}

@Composable
private fun AddCustomFdroidRepoDialog(
    onDismiss: () -> Unit,
    onAdd: (url: String, name: String, fingerprint: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    IosHighContrastModalCard(onDismiss = onDismiss) {
        Text(
            text = stringResource(R.string.repos_add_custom_fdroid),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.repos_url_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.repos_name_optional_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = fingerprint,
                onValueChange = { fingerprint = it },
                label = { Text(stringResource(R.string.repos_fingerprint_optional_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        IosModalActionButtons(
            primaryLabel = stringResource(R.string.common_add),
            primaryEnabled = url.isNotBlank(),
            onPrimary = { onAdd(url, name, fingerprint) },
            cancelLabel = stringResource(R.string.common_cancel),
            onCancel = onDismiss
        )
    }
}

@Composable
private fun AddGitHubRepoDialog(
    onDismiss: () -> Unit,
    onAdd: (input: String, onDone: () -> Unit) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    IosHighContrastModalCard(onDismiss = { if (!isLoading) onDismiss() }) {
        Text(
            text = stringResource(R.string.repos_github_add),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text(stringResource(R.string.repos_github_slug_hint)) },
            singleLine = true,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth()
        )
        if (isLoading) {
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(color = IosBlue, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text(
                    text = stringResource(R.string.repos_github_fetching),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
        IosModalActionButtons(
            primaryLabel = stringResource(R.string.common_add),
            primaryEnabled = !isLoading && input.isNotBlank(),
            onPrimary = {
                isLoading = true
                onAdd(input) { isLoading = false }
            },
            cancelLabel = stringResource(R.string.common_cancel),
            onCancel = { if (!isLoading) onDismiss() }
        )
    }
}

@Composable
private fun GitHubPatDialog(
    hasExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var token by remember { mutableStateOf("") }
    IosHighContrastModalCard(onDismiss = onDismiss) {
        Text(
            text = stringResource(R.string.repos_github_pat_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.repos_github_pat_dialog_desc),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("ghp_... / github_pat_...") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        IosModalActionButtons(
            primaryLabel = stringResource(R.string.common_save),
            primaryEnabled = token.isNotBlank(),
            onPrimary = { onSave(token) },
            cancelLabel = stringResource(R.string.common_cancel),
            onCancel = onDismiss,
            destructiveLabel = if (hasExisting) stringResource(R.string.common_clear) else null,
            onDestructive = if (hasExisting) { { onSave("") } } else null
        )
    }
}

@Composable
private fun GitHubAssetPickerDialog(
    app: TrackedGitHubApp,
    onDismiss: () -> Unit,
    onSelectAsset: (GitHubApkAsset) -> Unit
) {
    val recommended = remember(app.assets) { GitHubReleasesRepository.selectBestApkAsset(app.assets) }
    val isDark = LocalAppColors.current.isDark
    val rowBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    IosHighContrastModalCard(onDismiss = onDismiss) {
        Text(
            text = stringResource(R.string.repos_github_choose_apk),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            app.assets.forEach { asset ->
                val isBest = asset == recommended
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isBest) IosBlue.copy(alpha = 0.14f) else rowBg)
                        .clickable { onSelectAsset(asset) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.5.sp,
                            fontWeight = if (isBest) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sizeTxt = if (asset.sizeBytes > 0L) {
                            InstalledAppsRepository.formatApkSize(asset.sizeBytes)
                        } else {
                            ""
                        }
                        Text(
                            text = listOfNotNull(
                                asset.abiHint,
                                sizeTxt.takeIf { it.isNotBlank() },
                                if (isBest) stringResource(R.string.repos_github_recommended_abi) else null
                            ).joinToString(" · "),
                            fontSize = 11.5.sp,
                            color = if (isBest) IosBlue else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(CircleShape)
                .background(rowBg)
                .clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.common_cancel),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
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
