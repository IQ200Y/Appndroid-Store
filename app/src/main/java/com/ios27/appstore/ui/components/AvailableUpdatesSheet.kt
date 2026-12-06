package com.ios27.appstore.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.AppUpdateItem
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.installer.root.InstallManager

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
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val rawUpdates by UpdatesRepository.availableUpdates.collectAsState()
    val updates = remember(rawUpdates) {
        rawUpdates.distinctBy { it.packageName }
    }
    val isChecking by UpdatesRepository.isChecking.collectAsState()
    val isOnline by NetworkMonitor.isOnline.collectAsState()

    var expandedNotesPackages by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(visible) {
        if (visible) {
            UpdatesRepository.ensureStarted(context)
        } else {
            expandedNotesPackages = emptySet()
        }
    }

    val listState = rememberLazyListState()
    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 12
        }
    }

    IosExpandableSheetOverlay(
        visible = visible,
        title = stringResource(R.string.settings_updates),
        onDismiss = onDismiss,
        onExitAnimationFinished = onExitAnimationFinished,
        modifier = modifier,
        isScrolled = isScrolled,
        leadingAction = { backdrop ->
            IosSheetGlassCircleButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.updates_check_button),
                backdrop = backdrop,
                isActive = visible,
                onClick = {
                    if (!NetworkMonitor.refreshNow()) {
                        InstallManager.notifyUser(context.getString(R.string.download_blocked_offline))
                    } else if (!isChecking) {
                        UpdatesRepository.checkForUpdates(context, force = true)
                    }
                }
            )
        }
    ) { topContentPadding, bottomContentPadding ->
        if (updates.isEmpty()) {
            if (!isOnline && !isChecking) {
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
                                        if (NetworkMonitor.refreshNow()) {
                                            UpdatesRepository.checkForUpdates(context, force = true)
                                        } else {
                                            InstallManager.notifyUser(context.getString(R.string.download_blocked_offline))
                                        }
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
                    top = topContentPadding + 6.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding
                )
            ) {
                item(key = "updates-header-bar", contentType = "updates-header-bar") {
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
                                text = stringResource(R.string.updates_available_count, updates.size),
                                color = mutedColor,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isChecking) {
                                CircularProgressIndicator(
                                    color = IosBlue,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(IosBlue)
                                .pressScale(0.95f)
                                .clickable(role = Role.Button) { UpdatesRepository.updateAll() }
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
                    Spacer(Modifier.height(10.dp))
                }

                itemsIndexed(
                    items = updates,
                    key = { _, item -> item.packageName },
                    contentType = { _, _ -> "available-update-row" }
                ) { index, item ->
                    val isExpanded = item.packageName in expandedNotesPackages

                    IosGroupedCardRow(
                        index = index,
                        totalCount = updates.size,
                        dividerStartPadding = 79.dp
                    ) {
                        AvailableUpdateRow(
                            item = item,
                            notesExpanded = isExpanded,
                            onToggleNotes = {
                                expandedNotesPackages = if (isExpanded) {
                                    expandedNotesPackages - item.packageName
                                } else {
                                    expandedNotesPackages + item.packageName
                                }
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
    }
}

@Composable
private fun AvailableUpdateRow(
    item: AppUpdateItem,
    notesExpanded: Boolean,
    onToggleNotes: () -> Unit,
    onIgnoreUpdate: () -> Unit,
    onOpen: () -> Unit
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var showOverflowMenu by remember(item.packageName) { mutableStateOf(false) }
    val overflowAnchor = rememberIosMorphMenuAnchor()
    val versionSummary = buildString {
        if (item.installedVersionName.isNotBlank() && item.newVersionName.isNotBlank()) {
            append("v${item.installedVersionName} → v${item.newVersionName}")
        } else if (item.newVersionName.isNotBlank()) {
            append("v${item.newVersionName}")
        } else {
            append(stringResource(R.string.updates_available_status))
        }
        if (item.sizeFormatted.isNotBlank()) {
            append(" · ${item.sizeFormatted}")
        }
    }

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
            SquircleAppIcon(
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
                Text(
                    text = versionSummary,
                    color = mutedColor,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
                    Row(
                        modifier = Modifier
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
                            maxLines = 1
                        )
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
