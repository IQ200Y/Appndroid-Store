package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import com.kyant.backdrop.Backdrop

private val DROPLET_SIZE = 38.dp
private val DROPLET_SPACING = 9.dp
private val DROPLET_MAX_DRAG = 20.dp
private val DROPLET_BADGE_RED = Color(0xFFFF3B30)

internal data class TopBarDropletRouting(
    val showUpdatesDroplet: Boolean,
    val showInstalledDroplet: Boolean,
    val updatesBadgeCount: Int,
    val installedBadgeCount: Int,
    val accountBadgeCount: Int
)

internal fun computeTopBarDropletRouting(
    updatesCount: Int,
    mergeUpdatesWithInstalled: Boolean,
    moveInstalledAppsToSettings: Boolean
): TopBarDropletRouting {
    val safeCount = updatesCount.coerceAtLeast(0)
    val showUpdatesDroplet = safeCount > 0 && !mergeUpdatesWithInstalled
    val showInstalledDroplet = !moveInstalledAppsToSettings
    val updatesBadgeCount = if (showUpdatesDroplet) safeCount else 0
    val installedBadgeCount = if (mergeUpdatesWithInstalled && !moveInstalledAppsToSettings) safeCount else 0
    val accountBadgeCount = if (mergeUpdatesWithInstalled && moveInstalledAppsToSettings) safeCount else 0
    return TopBarDropletRouting(
        showUpdatesDroplet = showUpdatesDroplet,
        showInstalledDroplet = showInstalledDroplet,
        updatesBadgeCount = updatesBadgeCount,
        installedBadgeCount = installedBadgeCount,
        accountBadgeCount = accountBadgeCount
    )
}

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.DropletCountBadge(
    count: Int,
    canvasBackground: Color
) {
    if (count <= 0) return
    val badgeText = if (count > 99) "99+" else count.toString()
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .offset(x = 4.dp, y = (-3).dp)
            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
            .clip(CircleShape)
            .background(DROPLET_BADGE_RED)
            .border(1.5.dp, canvasBackground, CircleShape)
            .padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = badgeText,
            color = Color.White,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

/**
 * Interactive Today top-right Liquid Glass droplet cluster (`Updates`, `GitHub`,
 * `Installed`, and `Account`), powered by [LiquidGlassMetaballGroup] so dragging
 * adjacent droplets within `6.dp` fuses them through one unified AGSL SDF
 * backdrop lens with 0% idle GPU overhead.
 */
@Composable
fun LiquidDropletCluster(
    updatesCount: Int,
    canvasBackground: Color,
    backdrop: Backdrop?,
    isGlassActive: Boolean,
    onOpenAvailableUpdates: () -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
    showGitHubQuickButton: Boolean = false,
    onOpenGitHubApps: () -> Unit = {},
    mergeUpdatesWithInstalled: Boolean = false,
    moveInstalledAppsToSettings: Boolean = false
) {
    val colors = LocalAppColors.current
    val routing = computeTopBarDropletRouting(
        updatesCount = updatesCount,
        mergeUpdatesWithInstalled = mergeUpdatesWithInstalled,
        moveInstalledAppsToSettings = moveInstalledAppsToSettings
    )
    val visibleCount = 1 +
        (if (routing.showUpdatesDroplet) 1 else 0) +
        (if (showGitHubQuickButton) 1 else 0) +
        (if (routing.showInstalledDroplet) 1 else 0)
    val effectiveSpacing = if (visibleCount >= 4) 7.dp else DROPLET_SPACING

    LiquidGlassMetaballGroup(
        backdrop = backdrop,
        isGlassActive = isGlassActive,
        mergeThreshold = 6.dp,
        maxDragDisplacement = DROPLET_MAX_DRAG,
        spacing = effectiveSpacing,
        modifier = modifier
    ) {
        AnimatedVisibility(
            visible = routing.showUpdatesDroplet,
            enter = fadeIn() + expandHorizontally(clip = false),
            exit = fadeOut() + shrinkHorizontally(clip = false)
        ) {
            CircleMember(
                key = "droplet_updates",
                size = DROPLET_SIZE,
                contentDescription = stringResource(R.string.settings_available_updates),
                onClick = onOpenAvailableUpdates,
                overlayBadge = {
                    DropletCountBadge(
                        count = routing.updatesBadgeCount,
                        canvasBackground = canvasBackground
                    )
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowCircleDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(20.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = showGitHubQuickButton,
            enter = fadeIn() + expandHorizontally(clip = false),
            exit = fadeOut() + shrinkHorizontally(clip = false)
        ) {
            CircleMember(
                key = "droplet_github",
                size = DROPLET_SIZE,
                contentDescription = stringResource(R.string.github_apps_sheet_title),
                onClick = onOpenGitHubApps
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_github_mark),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(20.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = routing.showInstalledDroplet,
            enter = fadeIn() + expandHorizontally(clip = false),
            exit = fadeOut() + shrinkHorizontally(clip = false)
        ) {
            CircleMember(
                key = "droplet_installed",
                size = DROPLET_SIZE,
                contentDescription = stringResource(
                    if (mergeUpdatesWithInstalled) R.string.settings_installed_and_updates
                    else R.string.settings_installed
                ),
                onClick = onOpenInstalledApps,
                overlayBadge = if (routing.installedBadgeCount > 0) {
                    {
                        DropletCountBadge(
                            count = routing.installedBadgeCount,
                            canvasBackground = canvasBackground
                        )
                    }
                } else {
                    null
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(20.dp)
                )
            }
        }

        CircleMember(
            key = "droplet_account",
            size = DROPLET_SIZE,
            contentDescription = stringResource(R.string.settings_account),
            onClick = onOpenAccount,
            overlayBadge = if (routing.accountBadgeCount > 0) {
                {
                    DropletCountBadge(
                        count = routing.accountBadgeCount,
                        canvasBackground = canvasBackground
                    )
                }
            } else {
                null
            }
        ) {
            ProfileAvatarContent(
                avatarModel = LocalUserAvatarModel.current,
                tint = colors.blue,
                iconSize = 18.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
            )
        }
    }
}
