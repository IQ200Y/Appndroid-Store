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

/**
 * Interactive Today top-right Liquid Glass droplet cluster (`Updates` when
 * `updatesCount > 0`, `Installed`, and `Account`), powered by [LiquidGlassMetaballGroup]
 * so dragging adjacent droplets within `6.dp` fuses them through one unified
 * AGSL SDF backdrop lens with 0% idle GPU overhead.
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
    onOpenGitHubApps: () -> Unit = {}
) {
    val colors = LocalAppColors.current
    val showUpdates = updatesCount > 0
    val effectiveSpacing = if (showUpdates && showGitHubQuickButton) 7.dp else DROPLET_SPACING

    LiquidGlassMetaballGroup(
        backdrop = backdrop,
        isGlassActive = isGlassActive,
        mergeThreshold = 6.dp,
        maxDragDisplacement = DROPLET_MAX_DRAG,
        spacing = effectiveSpacing,
        modifier = modifier
    ) {
        AnimatedVisibility(
            visible = showUpdates,
            enter = fadeIn() + expandHorizontally(clip = false),
            exit = fadeOut() + shrinkHorizontally(clip = false)
        ) {
            val badgeText = if (updatesCount > 99) "99+" else updatesCount.toString()
            CircleMember(
                key = "droplet_updates",
                size = DROPLET_SIZE,
                contentDescription = stringResource(R.string.settings_available_updates),
                onClick = onOpenAvailableUpdates,
                overlayBadge = {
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

        CircleMember(
            key = "droplet_installed",
            size = DROPLET_SIZE,
            contentDescription = stringResource(R.string.settings_installed),
            onClick = onOpenInstalledApps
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

        CircleMember(
            key = "droplet_account",
            size = DROPLET_SIZE,
            contentDescription = stringResource(R.string.settings_account),
            onClick = onOpenAccount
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
