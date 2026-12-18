package com.ios27.appstore.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ios27.appstore.R
import com.ios27.appstore.data.availability.AppAvailabilityWatchlistStore
import com.ios27.appstore.data.availability.WatchStatus
import com.ios27.appstore.data.availability.WatchedAppEntry
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout

/**
 * Full-screen native iOS Settings sub-page for monitoring watched unreleased apps,
 * toggling periodic background checks, running manual checks, and opening available apps.
 */
@Composable
internal fun AvailabilityAlertsScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scrollState: ScrollState,
    isCheckingNow: Boolean,
    onOpenApp: (AppInfo) -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val isTablet = LocalAppWindowLayout.current.isTablet
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(Unit) {
        AppAvailabilityWatchlistStore.init(context)
    }

    val rawEntries by AppAvailabilityWatchlistStore.entries.collectAsState()
    val backgroundChecksEnabled by AppAvailabilityWatchlistStore.backgroundChecksEnabled.collectAsState()

    val sortedEntries = remember(rawEntries) {
        rawEntries.sortedWith(
            compareBy<WatchedAppEntry> { if (it.status == WatchStatus.AVAILABLE) 0 else 1 }
                .thenByDescending { it.addedAtMs }
        )
    }

    var hasNotificationPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var askedPermissionOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        askedPermissionOnce = true
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isTablet) Modifier.widthIn(max = 640.dp) else Modifier)
                .verticalScroll(scrollState)
                .padding(
                    top = topContentPadding + 8.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding + 24.dp
                )
        ) {
            // Optional API 33+ notification permission banner (only when denied and watchlist non-empty)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasNotificationPermission &&
                sortedEntries.isNotEmpty()
            ) {
                IosSettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(IosOrange.copy(alpha = if (isDark) 0.22f else 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = IosOrange,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.availability_notif_perm_banner),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(IosBlue)
                                .clickable(role = Role.Button) {
                                    if (!askedPermissionOnce) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.availability_notif_perm_enable),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // Background Checks Toggle Card
            IosSettingsCard {
                val toggleBgChecks: (Boolean) -> Unit = { enabled ->
                    AppAvailabilityWatchlistStore.setBackgroundChecksEnabled(context, enabled)
                    if (enabled &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !hasNotificationPermission
                    ) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toggleBgChecks(!backgroundChecksEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.availability_bg_toggle_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.availability_bg_toggle_subtitle),
                            color = mutedColor,
                            fontSize = 12.5.sp,
                            lineHeight = 16.5.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    IosLiquidGlassSwitch(
                        checked = backgroundChecksEnabled,
                        onCheckedChange = toggleBgChecks
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            if (sortedEntries.isEmpty()) {
                // Empty State
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDark) Color.White.copy(alpha = 0.08f)
                                else Color.Black.copy(alpha = 0.06f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.availability_empty_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.availability_empty_body),
                        color = mutedColor,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                IosSettingsCard {
                    sortedEntries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            IosSettingsDivider(indented = true)
                        }
                        WatchedAppRow(
                            entry = entry,
                            isDark = isDark,
                            mutedColor = mutedColor,
                            onClick = {
                                onOpenApp(
                                    AppInfo(
                                        packageName = entry.packageName,
                                        name = entry.appName,
                                        developer = entry.developer,
                                        iconUrl = entry.iconUrl.ifBlank { null }
                                    )
                                )
                            },
                            onRemove = {
                                AppAvailabilityWatchlistStore.remove(context, entry.packageName)
                            }
                        )
                    }
                }
            }

            if (isCheckingNow && sortedEntries.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = IosBlue
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.availability_checking),
                        color = mutedColor,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchedAppRow(
    entry: WatchedAppEntry,
    isDark: Boolean,
    mutedColor: Color,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val isAvailable = entry.status == WatchStatus.AVAILABLE
    val lastCheckedText = if (entry.lastCheckedAtMs > 0L) {
        val rel = remember(entry.lastCheckedAtMs) {
            DateUtils.getRelativeTimeSpanString(
                entry.lastCheckedAtMs,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE
            ).toString()
        }
        stringResource(R.string.availability_last_checked, rel)
    } else {
        stringResource(R.string.availability_not_checked_yet)
    }

    val statusColor = if (isAvailable) {
        if (isDark) Color(0xFF30D158) else Color(0xFF34C759)
    } else {
        mutedColor
    }
    val removeInteraction = remember { MutableInteractionSource() }
    val removePressed by removeInteraction.collectIsPressedAsState()
    val removeScale by animateFloatAsState(
        targetValue = if (removePressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "availabilityRemovePillScale"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = entry.iconUrl.ifBlank { null },
            name = entry.appName,
            size = 44.dp
        )

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.appName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.developer.isNotBlank()) {
                Text(
                    text = entry.developer,
                    color = mutedColor,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = lastCheckedText,
                color = mutedColor.copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Text(
            text = stringResource(
                if (isAvailable) R.string.availability_status_available
                else R.string.availability_status_waiting
            ),
            color = statusColor,
            fontSize = 13.sp,
            fontWeight = if (isAvailable) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )

        Spacer(Modifier.width(10.dp))

        Box(
            modifier = Modifier
                .width(40.dp)
                .height(28.dp)
                .graphicsLayer {
                    scaleX = removeScale
                    scaleY = removeScale
                }
                .clip(CircleShape)
                .background(Color(0xFFFF3B30))
                .clickable(
                    interactionSource = removeInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = onRemove
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.availability_remove_watch),
                tint = Color.White,
                modifier = Modifier.size(15.5.dp)
            )
        }
    }
}

@Composable
internal fun AvailabilityAlertsLeadingIcon(
    hasAvailable: Boolean,
    modifier: Modifier = Modifier
) {
    val isDark = LocalAppColors.current.isDark
    val tint = if (hasAvailable) IosGreen else IosBlue
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(tint.copy(alpha = if (isDark) 0.22f else 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(17.dp)
        )
    }
}
