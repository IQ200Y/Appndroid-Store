package com.ios27.appstore.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ios27.appstore.R
import com.ios27.appstore.data.availability.AppAvailabilityWatchlistStore
import com.ios27.appstore.data.availability.WatchedAppEntry
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig

/**
 * Authentic iOS 26 Liquid Glass centered modal alert shown exclusively inside
 * `AppDetailScreen` when a user taps GET on an app that has no downloadable APK
 * on Google Play or any fallback mirror.
 * Offers "Notify When Available" (local watchlist) and "Open in Google Play".
 */
@Composable
fun AppUnavailableSheet(
    entry: WatchedAppEntry?,
    onDismiss: () -> Unit,
    onOpenPlayStore: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val glassConfig = LocalLiquidGlassConfig.current
    val liveBlurAvailable = glassConfig.popupsAndMenusStyle != GlassSurfaceStyle.SOLID &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    LaunchedEffect(Unit) {
        AppAvailabilityWatchlistStore.init(context)
    }

    var lastEntry by remember { mutableStateOf(entry) }
    if (entry != null) {
        lastEntry = entry
    }
    val activeEntry = entry ?: lastEntry ?: return

    val watchedEntries by AppAvailabilityWatchlistStore.entries.collectAsState()
    val isWatched = remember(activeEntry.packageName, watchedEntries) {
        watchedEntries.any { it.packageName == activeEntry.packageName }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Watchlist entry is already saved regardless of permission outcome.
    }

    val surfaceTint = when {
        liveBlurAvailable && isDark -> Color(0xFF1F1F23).copy(alpha = 0.62f)
        liveBlurAvailable && !isDark -> Color.White.copy(alpha = 0.64f)
        isDark -> Color(0xFF1F1F23).copy(alpha = 0.90f)
        else -> Color.White.copy(alpha = 0.92f)
    }

    val outerShape = RoundedCornerShape(36.dp)
    val rimBrush = remember(isDark) {
        if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.34f),
                    Color.White.copy(alpha = 0.08f),
                    Color.White.copy(alpha = 0.22f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.85f),
                    Color.White.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.65f)
                )
            )
        }
    }
    val topLuminosityColor = if (isDark) {
        Color.White.copy(alpha = 0.07f)
    } else {
        Color.White.copy(alpha = 0.22f)
    }

    val primaryInk = if (isDark) Color.White else Color(0xFF000000)
    val secondaryInk = if (isDark) {
        Color.White.copy(alpha = 0.76f)
    } else {
        Color(0xFF000000).copy(alpha = 0.66f)
    }
    val mutedInk = if (isDark) {
        Color.White.copy(alpha = 0.56f)
    } else {
        Color(0xFF000000).copy(alpha = 0.52f)
    }
    val closeBg = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val iosBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val iosGreen = if (isDark) Color(0xFF30D158) else Color(0xFF34C759)
    val iosRed = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)

    IosLiquidGlassMorphMenu(
        expanded = entry != null,
        onDismissRequest = onDismiss,
        anchor = null,
        targetCornerRadiusDp = 36.dp,
        edgeMarginDp = 32.dp,
        surfaceTintColor = surfaceTint,
        rimAlpha = 0f
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 272.dp, max = 316.dp)
                .clip(outerShape)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(topLuminosityColor, Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.48f
                        ),
                        topLeft = Offset.Zero,
                        size = size
                    )
                }
                .border(width = 1.dp, brush = rimBrush, shape = outerShape)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = 0.84f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp)
        ) {
            // Compact App Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SquircleAppIcon(
                    url = activeEntry.iconUrl.ifBlank { null },
                    name = activeEntry.appName,
                    size = 36.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeEntry.appName,
                        color = primaryInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activeEntry.developer.isNotBlank()) {
                        Text(
                            text = activeEntry.developer,
                            color = mutedInk,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(closeBg)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = primaryInk.copy(alpha = 0.72f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Start-aligned Title & Message
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.availability_sheet_title),
                    color = primaryInk,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.availability_sheet_message),
                    color = secondaryInk,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(20.dp))

            // Cohesive Frosted Glass Capsule Buttons
            val notifyAccentColor by animateColorAsState(
                targetValue = if (isWatched) iosGreen else iosBlue,
                animationSpec = tween(240),
                label = "unavailableNotifyAccentColor"
            )

            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                UnavailableGlassMorphNotifyButton(
                    isWatched = isWatched,
                    accentColor = notifyAccentColor,
                    isDark = isDark,
                    onClick = if (!isWatched) {
                        {
                            AppAvailabilityWatchlistStore.addOrUpdate(context, activeEntry)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    } else null
                )

                AnimatedVisibility(
                    visible = isWatched,
                    enter = fadeIn(tween(220, delayMillis = 40)) + expandVertically(
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        expandFrom = Alignment.Top
                    ),
                    exit = fadeOut(tween(150)) + shrinkVertically(
                        animationSpec = spring(
                            dampingRatio = 0.88f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        shrinkTowards = Alignment.Top
                    )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(10.dp))
                        UnavailableGlassCapsuleButton(
                            label = stringResource(R.string.availability_remove_watch),
                            labelColor = iosRed,
                            icon = null,
                            isDark = isDark,
                            onClick = {
                                AppAvailabilityWatchlistStore.remove(context, activeEntry.packageName)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                UnavailableGlassCapsuleButton(
                    label = stringResource(R.string.availability_open_play),
                    labelColor = primaryInk,
                    icon = null,
                    isDark = isDark,
                    onClick = {
                        onDismiss()
                        onOpenPlayStore()
                    }
                )
            }
        }
    }
}

@Composable
private fun UnavailableGlassMorphNotifyButton(
    isWatched: Boolean,
    accentColor: Color,
    isDark: Boolean,
    onClick: (() -> Unit)?
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "unavailableMorphNotifyScale"
    )

    val fillColor = when {
        isDark && isPressed && onClick != null -> Color.White.copy(alpha = 0.22f)
        isDark -> Color.White.copy(alpha = 0.14f)
        isPressed && onClick != null -> Color.Black.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.08f)
    }

    val pillRimBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.06f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.50f),
                    Color.White.copy(alpha = 0.15f)
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(fillColor)
            .border(width = 0.75.dp, brush = pillRimBrush, shape = CircleShape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isWatched,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220))) togetherWith
                    (fadeOut(tween(160)) + scaleOut(targetScale = 0.92f, animationSpec = tween(160)))
            },
            label = "unavailableNotifyMorphContent"
        ) { watched ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = stringResource(
                        if (watched) R.string.availability_notifying_active
                        else R.string.availability_notify_action
                    ),
                    color = accentColor,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun UnavailableGlassCapsuleButton(
    label: String,
    labelColor: Color,
    icon: ImageVector?,
    isDark: Boolean,
    onClick: (() -> Unit)?
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "unavailableGlassPillScale"
    )

    val fillColor = when {
        isDark && isPressed && onClick != null -> Color.White.copy(alpha = 0.22f)
        isDark -> Color.White.copy(alpha = 0.14f)
        isPressed && onClick != null -> Color.Black.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.08f)
    }

    val pillRimBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.06f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.50f),
                    Color.White.copy(alpha = 0.15f)
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(fillColor)
            .border(width = 0.75.dp, brush = pillRimBrush, shape = CircleShape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = labelColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                text = label,
                color = labelColor,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
