package com.ios27.appstore.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdateOriginWarning
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.ui.theme.LocalAppColors

internal fun triggerUpdatesRefresh(
    context: Context,
    isChecking: Boolean,
    updates: List<AppUpdateItem>,
    versionHistoryPackages: Set<String>
) {
    if (!NetworkMonitor.refreshNow()) {
        InstallManager.notifyUser(context.getString(R.string.download_blocked_offline))
    } else if (!isChecking) {
        InstallManager.clearStaleSuccessForPackages(
            updates.map { it.packageName } + versionHistoryPackages
        )
        UpdatesRepository.checkForUpdates(context, force = true)
    }
}

internal data class AvailableUpdatesUiData(
    val updates: List<AppUpdateItem>,
    val versionHistoryPackages: Set<String>,
    val effectiveVersionHistoryPackages: Set<String>,
    val regularUpdates: List<AppUpdateItem>,
    val versionHistoryUpdates: List<AppUpdateItem>,
    val allRegularCount: Int,
    val allVersionHistoryCount: Int,
    val isChecking: Boolean,
    val isOnline: Boolean,
    val expandedNotesPackages: Set<String>,
    val onToggleNotes: (String) -> Unit,
    val versionsSectionExpanded: Boolean,
    val onToggleVersionsSection: () -> Unit
)

@Composable
internal fun rememberAvailableUpdatesUiData(
    active: Boolean,
    searchQuery: String = ""
): AvailableUpdatesUiData {
    val context = LocalContext.current
    val rawUpdates by UpdatesRepository.availableUpdates.collectAsState()
    val updates = remember(rawUpdates) {
        rawUpdates.distinctBy { it.packageName }
    }
    val versionHistoryPackages by InstallSourceTracker.versionHistoryPackages.collectAsState()
    val archivedDelistedPackages by InstallSourceTracker.archivedDelistedPackages.collectAsState()
    val regionalPackages by InstallSourceTracker.regionalPackages.collectAsState()
    val effectiveVersionHistoryPackages = remember(
        versionHistoryPackages,
        archivedDelistedPackages,
        regionalPackages
    ) {
        versionHistoryPackages - archivedDelistedPackages - regionalPackages
    }
    val installedApps by InstalledAppsRepository.installedApps.collectAsState()
    val installedVersions by InstalledPackageMonitor.installedVersions.collectAsState()

    val allRegularUpdates = remember(updates, effectiveVersionHistoryPackages, archivedDelistedPackages) {
        updates.filterNot {
            it.packageName in effectiveVersionHistoryPackages ||
                it.packageName in archivedDelistedPackages
        }
    }
    val allVersionHistoryUpdates by androidx.compose.runtime.produceState<List<AppUpdateItem>>(
        initialValue = emptyList(),
        updates,
        effectiveVersionHistoryPackages,
        installedApps,
        installedVersions
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            buildVersionHistoryUpdateItems(
                context = context,
                updates = updates,
                versionHistoryPackages = effectiveVersionHistoryPackages,
                installedApps = installedApps,
                installedVersions = installedVersions
            )
        }
    }
    val query = searchQuery.trim()
    val regularUpdates = remember(allRegularUpdates, query) {
        if (query.isBlank()) allRegularUpdates
        else allRegularUpdates.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }
    val versionHistoryUpdates = remember(allVersionHistoryUpdates, query) {
        if (query.isBlank()) allVersionHistoryUpdates
        else allVersionHistoryUpdates.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }
    val isChecking by UpdatesRepository.isChecking.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()

    var expandedNotesPackages by remember { mutableStateOf(setOf<String>()) }
    var versionsSectionExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (active) {
            InstallSourceTracker.hydrateVersionHistory(context)
            InstallSourceTracker.hydrateArchivedAndRegional(context)
            InstalledAppsRepository.ensureStarted(context)
            InstalledPackageMonitor.ensureStarted(context)
            UpdatesRepository.ensureStarted(context)
            InstallManager.clearStaleSuccessForPackages(
                updates.map { it.packageName } + InstallSourceTracker.versionHistoryPackages.value
            )
        } else {
            expandedNotesPackages = emptySet()
            versionsSectionExpanded = false
        }
    }

    return AvailableUpdatesUiData(
        updates = updates,
        versionHistoryPackages = versionHistoryPackages,
        effectiveVersionHistoryPackages = effectiveVersionHistoryPackages,
        regularUpdates = regularUpdates,
        versionHistoryUpdates = versionHistoryUpdates,
        allRegularCount = allRegularUpdates.size,
        allVersionHistoryCount = allVersionHistoryUpdates.size,
        isChecking = isChecking,
        isOnline = isOnline,
        expandedNotesPackages = expandedNotesPackages,
        onToggleNotes = { pkg ->
            expandedNotesPackages = if (pkg in expandedNotesPackages) {
                expandedNotesPackages - pkg
            } else {
                expandedNotesPackages + pkg
            }
        },
        versionsSectionExpanded = versionsSectionExpanded,
        onToggleVersionsSection = { versionsSectionExpanded = !versionsSectionExpanded }
    )
}

@Composable
private fun InlineUpdatesRefreshButton(
    isChecking: Boolean,
    onClick: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val bg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA).copy(alpha = 0.85f)
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg)
            .pressScale(0.94f)
            .clickable(enabled = !isChecking, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isChecking) {
            CircularProgressIndicator(
                color = IosBlue,
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.updates_check_button),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

internal fun LazyListScope.availableUpdatesListItems(
    data: AvailableUpdatesUiData,
    context: Context,
    searchQuery: String = "",
    showInlineRefreshButton: Boolean = false,
    embeddedInScrollList: Boolean = false,
    onDismiss: () -> Unit,
    onOpenApp: (AppInfo) -> Unit
) {
    val regularUpdates = data.regularUpdates
    val versionHistoryUpdates = data.versionHistoryUpdates
    val isChecking = data.isChecking
    val isOnline = data.isOnline

    if (regularUpdates.isEmpty() && versionHistoryUpdates.isEmpty()) {
        item(key = "updates-empty-state", contentType = "updates-empty-state") {
            val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
            val hasUnfilteredUpdates = data.allRegularCount > 0 || data.allVersionHistoryCount > 0
            if (searchQuery.isNotBlank() && hasUnfilteredUpdates) {
                IosSettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.installed_no_matching),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.installed_no_matching_desc),
                            color = mutedColor,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (!isOnline && !isChecking) {
                OfflineStateView(
                    onRetry = { UpdatesRepository.checkForUpdates(context, force = true) },
                    topClearance = if (embeddedInScrollList) 24.dp else 0.dp,
                    bottomClearance = if (embeddedInScrollList) 24.dp else 0.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 16.dp,
                            vertical = if (embeddedInScrollList) 44.dp else 72.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isChecking) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = IosBlue,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.updates_checking),
                                color = mutedColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = IosGreen,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.updates_all_up_to_date),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.updates_all_up_to_date_desc),
                                color = mutedColor,
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(18.dp))
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(IosBlue)
                                    .pressScale(0.96f)
                                    .clickable(role = Role.Button) {
                                        triggerUpdatesRefresh(
                                            context = context,
                                            isChecking = isChecking,
                                            updates = data.updates,
                                            versionHistoryPackages = data.versionHistoryPackages
                                        )
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.updates_check_button),
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (versionHistoryUpdates.isNotEmpty()) {
        item(key = "updates-version-history-collapsible", contentType = "updates-version-history-collapsible") {
            val isDark = LocalAppColors.current.isDark
            val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
            val headerBg = if (isDark) Color(0xFF1C1C1E) else Color.White
            val headerBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
            val chevronRotation by animateFloatAsState(
                targetValue = if (data.versionsSectionExpanded) 180f else 0f,
                label = "versionsSectionChevron"
            )
            val headerShape = RoundedCornerShape(14.dp)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(headerShape)
                        .background(headerBg)
                        .border(0.5.dp, headerBorder, headerShape)
                        .clickable(role = Role.Button) {
                            data.onToggleVersionsSection()
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.updates_installed_from_versions)} · ${versionHistoryUpdates.size}",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (regularUpdates.isEmpty() && isChecking) {
                            CircularProgressIndicator(
                                color = IosBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showInlineRefreshButton && regularUpdates.isEmpty()) {
                            InlineUpdatesRefreshButton(
                                isChecking = isChecking,
                                onClick = {
                                    triggerUpdatesRefresh(
                                        context = context,
                                        isChecking = isChecking,
                                        updates = data.updates,
                                        versionHistoryPackages = data.versionHistoryPackages
                                    )
                                }
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronRotation }
                        )
                    }
                }

                AnimatedVisibility(
                    visible = data.versionsSectionExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        versionHistoryUpdates.forEachIndexed { index, item ->
                            val isExpanded = item.packageName in data.expandedNotesPackages
                            IosGroupedCardRow(
                                index = index,
                                totalCount = versionHistoryUpdates.size,
                                dividerStartPadding = 79.dp
                            ) {
                                val canSkipVersion = item.newVersionName.isNotBlank() ||
                                    item.playApp.installState == InstallState.UPDATE
                                AvailableUpdateRow(
                                    item = item,
                                    notesExpanded = isExpanded,
                                    onToggleNotes = { data.onToggleNotes(item.packageName) },
                                    onSkipThisUpdate = if (canSkipVersion) {
                                        {
                                            UpdatesRepository.skipUpdateVersion(context, item)
                                            val skippedVer = item.newVersionName.ifBlank {
                                                item.playApp.versionName.ifBlank {
                                                    item.playApp.versionCode.toString()
                                                }
                                            }
                                            LiquidGlassNotificationManager.show(
                                                message = context.getString(
                                                    R.string.updates_skipped_toast_fmt,
                                                    item.title,
                                                    skippedVer
                                                ),
                                                type = LiquidGlassNotificationType.Info,
                                                actionLabel = context.getString(R.string.common_undo),
                                                onAction = {
                                                    UpdatesRepository.unskipUpdateVersion(
                                                        context,
                                                        item.packageName
                                                    )
                                                }
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onIgnoreUpdate = {
                                        UpdatesRepository.ignoreUpdate(
                                            context = context,
                                            packageName = item.packageName,
                                            title = item.title,
                                            iconUrl = item.iconUrl ?: item.playApp.iconUrl
                                        )
                                    },
                                    onOpen = {
                                        runCatching {
                                            onDismiss()
                                            onOpenApp(item.playApp)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (regularUpdates.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }

    if (regularUpdates.isNotEmpty()) {
        item(key = "updates-header-bar", contentType = "updates-header-bar") {
            val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.updates_available_count, regularUpdates.size),
                        color = mutedColor,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isChecking && !showInlineRefreshButton) {
                        CircularProgressIndicator(
                            color = IosBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showInlineRefreshButton) {
                        InlineUpdatesRefreshButton(
                            isChecking = isChecking,
                            onClick = {
                                triggerUpdatesRefresh(
                                    context = context,
                                    isChecking = isChecking,
                                    updates = data.updates,
                                    versionHistoryPackages = data.versionHistoryPackages
                                )
                            }
                        )
                    }

                    val hasSafeBulkUpdates = regularUpdates.any {
                        it.originWarning == UpdateOriginWarning.NONE
                    }
                    if (hasSafeBulkUpdates) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(IosBlue)
                                .pressScale(0.95f)
                                .clickable(role = Role.Button) {
                                    UpdatesRepository.updateAll(excludePackages = data.effectiveVersionHistoryPackages)
                                }
                                .padding(horizontal = 15.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.action_update_all),
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        itemsIndexed(
            items = regularUpdates,
            key = { _, item -> item.packageName },
            contentType = { _, _ -> "available-update-row" }
        ) { index, item ->
            val isExpanded = item.packageName in data.expandedNotesPackages
            IosGroupedCardRow(
                index = index,
                totalCount = regularUpdates.size,
                dividerStartPadding = 79.dp
            ) {
                val canSkipVersion = item.newVersionName.isNotBlank() || item.playApp.versionCode > 0L
                AvailableUpdateRow(
                    item = item,
                    notesExpanded = isExpanded,
                    onToggleNotes = { data.onToggleNotes(item.packageName) },
                    onSkipThisUpdate = if (canSkipVersion) {
                        {
                            UpdatesRepository.skipUpdateVersion(context, item)
                            val skippedVer = item.newVersionName.ifBlank {
                                item.playApp.versionName.ifBlank {
                                    item.playApp.versionCode.toString()
                                }
                            }
                            LiquidGlassNotificationManager.show(
                                message = context.getString(
                                    R.string.updates_skipped_toast_fmt,
                                    item.title,
                                    skippedVer
                                ),
                                type = LiquidGlassNotificationType.Info,
                                actionLabel = context.getString(R.string.common_undo),
                                onAction = {
                                    UpdatesRepository.unskipUpdateVersion(
                                        context,
                                        item.packageName
                                    )
                                }
                            )
                        }
                    } else {
                        null
                    },
                    onIgnoreUpdate = {
                        UpdatesRepository.ignoreUpdate(
                            context = context,
                            packageName = item.packageName,
                            title = item.title,
                            iconUrl = item.iconUrl ?: item.playApp.iconUrl
                        )
                    },
                    onOpen = {
                        runCatching {
                            onDismiss()
                            onOpenApp(item.playApp)
                        }
                    }
                )
            }
        }
    }
}

@Composable
internal fun AvailableUpdatesContent(
    active: Boolean,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    listState: LazyListState,
    onDismiss: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    searchQuery: String = "",
    showInlineRefreshButton: Boolean = false,
    updatesData: AvailableUpdatesUiData = rememberAvailableUpdatesUiData(active = active, searchQuery = searchQuery)
) {
    val context = LocalContext.current
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(active) {
        if (active) {
            listState.scrollToItem(0, 0)
        }
    }

    // Prevent Jetpack Compose's key-anchoring from pushing "Installed from Versions"
    // underneath the floating header when it populates asynchronously above "Available".
    val hasVersionHistorySection = updatesData.versionHistoryUpdates.isNotEmpty()
    LaunchedEffect(active, hasVersionHistorySection) {
        if (active &&
            hasVersionHistorySection &&
            !listState.isScrollInProgress &&
            listState.firstVisibleItemIndex <= 1
        ) {
            listState.scrollToItem(0, 0)
        }
    }

    if (updatesData.regularUpdates.isEmpty() && updatesData.versionHistoryUpdates.isEmpty() && searchQuery.isBlank()) {
        if (!updatesData.isOnline && !updatesData.isChecking) {
            OfflineStateView(
                onRetry = { UpdatesRepository.checkForUpdates(context, force = true) },
                topClearance = topContentPadding,
                bottomClearance = bottomContentPadding
            )
        } else {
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
                if (updatesData.isChecking) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = IosBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.updates_checking),
                            color = mutedColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = IosGreen,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.updates_all_up_to_date),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.updates_all_up_to_date_desc),
                            color = mutedColor,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(IosBlue)
                                .pressScale(0.96f)
                                .clickable(role = Role.Button) {
                                    triggerUpdatesRefresh(
                                        context = context,
                                        isChecking = updatesData.isChecking,
                                        updates = updatesData.updates,
                                        versionHistoryPackages = updatesData.versionHistoryPackages
                                    )
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.updates_check_button),
                                color = Color.White,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = topContentPadding.coerceAtLeast(64.dp) + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
        ) {
            availableUpdatesListItems(
                data = updatesData,
                context = context,
                searchQuery = searchQuery,
                showInlineRefreshButton = showInlineRefreshButton,
                embeddedInScrollList = false,
                onDismiss = onDismiss,
                onOpenApp = onOpenApp
            )
        }
    }
}

/**
 * In-window expandable iOS 27 sheet listing available app updates from [UpdatesRepository]
 * with manual refresh, Update All, expandable release notes, and unified [IosAppActionButton].
 */
@Composable
fun AvailableUpdatesSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val updatesData = rememberAvailableUpdatesUiData(active = visible)
    val listState = rememberLazyListState()
    val blurReveal = rememberProgressiveBlurRevealState(listState)

    IosExpandableSheetOverlay(
        visible = visible,
        title = stringResource(R.string.settings_updates),
        onDismiss = onDismiss,
        onExitAnimationFinished = onExitAnimationFinished,
        modifier = modifier,
        scrollReveal = blurReveal,
        leadingAction = { backdrop ->
            IosSheetGlassCircleButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.updates_check_button),
                backdrop = backdrop,
                isActive = visible,
                onClick = {
                    triggerUpdatesRefresh(
                        context = context,
                        isChecking = updatesData.isChecking,
                        updates = updatesData.updates,
                        versionHistoryPackages = updatesData.versionHistoryPackages
                    )
                }
            )
        }
    ) { topContentPadding, bottomContentPadding ->
        AvailableUpdatesContent(
            active = visible,
            topContentPadding = topContentPadding,
            bottomContentPadding = bottomContentPadding,
            listState = listState,
            onDismiss = onDismiss,
            onOpenApp = onOpenApp,
            updatesData = updatesData
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AvailableUpdateRow(
    item: AppUpdateItem,
    notesExpanded: Boolean,
    onToggleNotes: () -> Unit,
    onSkipThisUpdate: (() -> Unit)? = null,
    onIgnoreUpdate: () -> Unit,
    onOpen: () -> Unit
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var showOverflowMenu by remember(item.packageName) { mutableStateOf(false) }
    val overflowAnchor = rememberIosMorphMenuAnchor()
    val metaTextStyle = remember { TextStyle(fontFeatureSettings = "tnum") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 15.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InstalledUpdateAppIcon(
                packageName = item.packageName,
                url = item.iconUrl ?: item.playApp.iconUrl,
                name = item.title,
                size = 52.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        if (item.installedVersionName.isNotBlank() && item.newVersionName.isNotBlank()) {
                            Text(
                                text = "v${item.installedVersionName}",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                style = metaTextStyle,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = "→ v${item.newVersionName}",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                style = metaTextStyle,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else if (item.newVersionName.isNotBlank()) {
                            Text(
                                text = "v${item.newVersionName}",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                style = metaTextStyle,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else if (item.installedVersionName.isNotBlank()) {
                            Text(
                                text = "v${item.installedVersionName}",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                style = metaTextStyle,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.updates_available_status),
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (item.sizeFormatted.isNotBlank()) {
                            Text(
                                text = "· ${item.sizeFormatted}",
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                style = metaTextStyle,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (item.originWarning != UpdateOriginWarning.NONE) {
                    val warningColor = if (LocalAppColors.current.isDark) {
                        Color(0xFFFFB340)
                    } else {
                        Color(0xFFB25E00)
                    }
                    val warningRes = when (item.originWarning) {
                        UpdateOriginWarning.CONFIRMED_MODDED -> R.string.updates_warning_confirmed_modded
                        UpdateOriginWarning.SIDELOADED_MAYBE_MODDED -> R.string.updates_warning_sideloaded_maybe_modded
                        UpdateOriginWarning.NONE -> 0
                    }
                    if (warningRes != 0) {
                        Text(
                            text = stringResource(warningRes),
                            color = warningColor,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            IosAppActionButton(
                app = item.playApp,
                modifier = Modifier.wrapContentWidth(unbounded = false),
                variant = IosActionButtonVariant.SECONDARY_PILL
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .morphMenuAnchor(overflowAnchor)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { showOverflowMenu = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.updates_more_actions_cd),
                    tint = mutedColor,
                    modifier = Modifier.size(18.dp)
                )
                IosLiquidGlassMorphMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false },
                    anchor = overflowAnchor,
                    anchorCornerRadiusDp = 15.dp,
                    targetCornerRadiusDp = 18.dp,
                    horizontalAlignment = MorphMenuAlignment.End
                ) {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .widthIn(min = 196.dp, max = 256.dp)
                    ) {
                        if (onSkipThisUpdate != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        showOverflowMenu = false
                                        onSkipThisUpdate()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = null,
                                    tint = IosBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.updates_skip_this_action),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = if (LocalAppColors.current.isDark) {
                                    Color.White.copy(alpha = 0.12f)
                                } else {
                                    Color.Black.copy(alpha = 0.10f)
                                }
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    showOverflowMenu = false
                                    onIgnoreUpdate()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = IosRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.updates_ignore_action),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (item.whatsNew.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
            ) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onToggleNotes)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.detail_whats_new),
                        color = IosBlue,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = if (notesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (notesExpanded) {
                            stringResource(R.string.updates_hide_whats_new)
                        } else {
                            stringResource(R.string.updates_show_whats_new)
                        },
                        tint = IosBlue,
                        modifier = Modifier.size(16.dp)
                    )
                }

                if (notesExpanded) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.whatsNew.trim(),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

private val UPDATE_ICON_SHAPE = RoundedCornerShape(percent = 22)

@Composable
private fun InstalledUpdateAppIcon(
    packageName: String,
    url: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val highResUrl = remember(url) {
        url?.trim()?.takeIf { it.isNotEmpty() }?.let { upgradePlayImageUrl(it, 256) }
    }
    var remoteFailed by remember(packageName, highResUrl) { mutableStateOf(false) }
    var localIcon by remember(packageName) {
        mutableStateOf(InstalledAppIconLoader.peekCached(packageName))
    }

    LaunchedEffect(packageName) {
        if (localIcon == null) {
            localIcon = InstalledAppIconLoader.load(context, packageName)
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(UPDATE_ICON_SHAPE)
            .background(
                if (localIcon?.isFullBleed == false && (highResUrl == null || remoteFailed)) {
                    if (isDark) Color(0xFF1C1C1E) else Color.White
                } else {
                    if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                }
            )
            .then(
                if (localIcon != null || (highResUrl != null && !remoteFailed)) {
                    Modifier.iosLiquidGlassIconRim(
                        shape = UPDATE_ICON_SHAPE,
                        isDarkTheme = isDark,
                        strokeWidth = 0.85.dp
                    )
                } else {
                    Modifier
                }
            )
            .pressScale(),
        contentAlignment = Alignment.Center
    ) {
        localIcon?.let { resolved ->
            Image(
                bitmap = resolved.imageBitmap,
                contentDescription = name,
                contentScale = if (resolved.isFullBleed) ContentScale.Crop else ContentScale.Fit,
                modifier = if (resolved.isFullBleed) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().padding(4.dp)
                }
            )
        }
        if (highResUrl != null && !remoteFailed) {
            AsyncImage(
                model = remember(context, highResUrl) {
                    ImageRequest.Builder(context)
                        .data(highResUrl)
                        .crossfade(false)
                        .build()
                },
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = { remoteFailed = true },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun buildVersionHistoryUpdateItems(
    context: Context,
    updates: List<AppUpdateItem>,
    versionHistoryPackages: Set<String>,
    installedApps: List<InstalledAppItem>,
    installedVersions: Map<String, Long>
): List<AppUpdateItem> {
    if (versionHistoryPackages.isEmpty()) return emptyList()
    val updatesByPkg = updates.associateBy { it.packageName }
    val installedByPkg = installedApps.associateBy { it.packageName }
    val pm = context.packageManager
    val out = ArrayList<AppUpdateItem>(versionHistoryPackages.size)
    for (pkg in versionHistoryPackages) {
        if (pkg.isBlank()) continue
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
        }.getOrNull() ?: continue

        val discovered = updatesByPkg[pkg]
        if (discovered != null) {
            out += discovered
            continue
        }

        val installed = installedByPkg[pkg]
        val liveVersionCode = installedVersions[pkg] ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val liveVersionName = pkgInfo.versionName?.trim()?.takeIf { it.isNotBlank() }
            ?: installed?.versionName?.takeIf { it.isNotBlank() }
            ?: liveVersionCode.toString()
        val appName = installed?.appName?.takeIf { it.isNotBlank() }
            ?: runCatching { pkgInfo.applicationInfo?.loadLabel(pm)?.toString() }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: pkg
        val sizeFormatted = installed?.sizeFormatted.orEmpty()
        out += AppUpdateItem(
            packageName = pkg,
            title = appName,
            iconUrl = null,
            installedVersionName = liveVersionName,
            newVersionName = "",
            whatsNew = "",
            sizeFormatted = sizeFormatted,
            playApp = AppInfo(
                packageName = pkg,
                name = appName,
                versionName = liveVersionName,
                versionCode = liveVersionCode,
                sizeBytes = installed?.apkSizeBytes ?: 0L,
                source = "play",
                isInstalled = true,
                installState = InstallState.OPEN,
                isFree = true
            )
        )
    }
    return out.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
}
