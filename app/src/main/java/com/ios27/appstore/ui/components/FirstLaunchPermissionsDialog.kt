package com.ios27.appstore.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.notifications.UpdateNotificationScheduler
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import kotlinx.coroutines.delay
import java.io.File

private const val DISMISSED_MARKER_FILE = "first_launch_permissions_dismissed_v1"
private val IOS_BLUE = Color(0xFF0A84FF)
private val IOS_GREEN = Color(0xFF30D158)

private fun dismissedMarkerFile(context: Context): File =
    File(context.applicationContext.noBackupFilesDir, DISMISSED_MARKER_FILE)

private fun markDismissed(context: Context) {
    runCatching {
        val file = dismissedMarkerFile(context)
        file.parentFile?.mkdirs()
        if (!file.exists()) file.createNewFile()
    }
}

private fun checkNotificationsGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context.applicationContext,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

private fun checkInstallUnknownGranted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    return runCatching {
        context.applicationContext.packageManager.canRequestPackageInstalls()
    }.getOrDefault(false)
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

private fun openAppNotificationSettings(context: Context) {
    val pkg = context.packageName
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        openAppDetailsSettings(context)
    }
}

private fun openInstallUnknownAppsSettings(context: Context) {
    val pkg = context.packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:$pkg")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    openAppDetailsSettings(context)
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

/**
 * Apple-minimalist first-launch permissions dialog for `POST_NOTIFICATIONS` (API 33+)
 * and `REQUEST_INSTALL_PACKAGES` (API 26+).
 *
 * Dismissal is stored strictly inside `context.noBackupFilesDir`, making it immune to
 * Android Auto-Backup so every fresh install prompts reliably whenever a permission is missing.
 */
@Composable
fun FirstLaunchPermissionsDialog() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalAppColors.current

    var hasNotifications by remember { mutableStateOf(checkNotificationsGranted(context)) }
    var hasInstallUnknown by remember { mutableStateOf(checkInstallUnknownGranted(context)) }
    var hasRequestedNotificationsOnce by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val alreadyDismissed = dismissedMarkerFile(context).exists()
        val notifOk = checkNotificationsGranted(context)
        val installOk = checkInstallUnknownGranted(context)
        hasNotifications = notifOk
        hasInstallUnknown = installOk
        if ((!notifOk || !installOk) && !alreadyDismissed) {
            // Gentle 450ms delay so instant-cache Today UI paints first with zero stutter
            delay(450L)
            val recheckNotif = checkNotificationsGranted(context)
            val recheckInstall = checkInstallUnknownGranted(context)
            hasNotifications = recheckNotif
            hasInstallUnknown = recheckInstall
            if (!recheckNotif || !recheckInstall) {
                visible = true
            }
        }
    }

    // Live ON_RESUME refresh when returning from Android Settings or system dialog
    DisposableEffect(lifecycleOwner, visible) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val notifOk = checkNotificationsGranted(context)
                val installOk = checkInstallUnknownGranted(context)
                hasNotifications = notifOk
                hasInstallUnknown = installOk
                if (notifOk) {
                    runCatching {
                        UpdateNotificationScheduler.onPermissionGranted(context.applicationContext)
                    }
                }
                if (visible && notifOk && installOk) {
                    markDismissed(context)
                    visible = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val notifOk = granted || checkNotificationsGranted(context)
        hasNotifications = notifOk
        if (notifOk) {
            runCatching {
                UpdateNotificationScheduler.onPermissionGranted(context.applicationContext)
            }
        }
        val installOk = checkInstallUnknownGranted(context)
        hasInstallUnknown = installOk
        if (notifOk && installOk) {
            markDismissed(context)
            visible = false
        }
    }

    val isDark = colors.isDark
    val glassConfig = LocalLiquidGlassConfig.current
    val liveBlurAvailable = glassConfig.popupsAndMenusStyle != GlassSurfaceStyle.SOLID &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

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
    val iosBlue = if (isDark) IOS_BLUE else Color(0xFF007AFF)
    val iosGreen = if (isDark) IOS_GREEN else Color(0xFF34C759)

    val onDismissDialog: () -> Unit = {
        markDismissed(context)
        visible = false
    }

    IosLiquidGlassMorphMenu(
        expanded = visible,
        onDismissRequest = onDismissDialog,
        anchor = null,
        targetCornerRadiusDp = 36.dp,
        edgeMarginDp = 24.dp,
        surfaceTintColor = surfaceTint,
        rimAlpha = 0f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .widthIn(min = 296.dp, max = 380.dp)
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
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.permissions_first_launch_title),
                    color = primaryInk,
                    fontSize = 18.5.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.permissions_first_launch_subtitle),
                    color = secondaryInk,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PermissionSetupRow(
                        icon = Icons.Rounded.Notifications,
                        title = stringResource(R.string.permissions_notifications_title),
                        subtitle = stringResource(R.string.permissions_notifications_subtitle),
                        granted = hasNotifications,
                        isDark = isDark,
                        primaryInk = primaryInk,
                        secondaryInk = secondaryInk,
                        iosBlue = iosBlue,
                        iosGreen = iosGreen,
                        onAllowClick = {
                            val activity = context.findHostActivity()
                            val permanentlyDenied = hasRequestedNotificationsOnce &&
                                activity != null &&
                                !ActivityCompat.shouldShowRequestPermissionRationale(
                                    activity,
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            if (permanentlyDenied) {
                                openAppNotificationSettings(context)
                            } else {
                                hasRequestedNotificationsOnce = true
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    PermissionSetupRow(
                        icon = Icons.Rounded.DownloadForOffline,
                        title = stringResource(R.string.permissions_install_unknown_title),
                        subtitle = stringResource(R.string.permissions_install_unknown_subtitle),
                        granted = hasInstallUnknown,
                        isDark = isDark,
                        primaryInk = primaryInk,
                        secondaryInk = secondaryInk,
                        iosBlue = iosBlue,
                        iosGreen = iosGreen,
                        onAllowClick = {
                            openInstallUnknownAppsSettings(context)
                        }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            PermissionsGlassDismissButton(
                label = stringResource(R.string.permissions_action_not_now),
                labelColor = primaryInk,
                isDark = isDark,
                onClick = onDismissDialog
            )
        }
    }
}

@Composable
private fun PermissionSetupRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    isDark: Boolean,
    primaryInk: Color,
    secondaryInk: Color,
    iosBlue: Color,
    iosGreen: Color,
    onAllowClick: () -> Unit
) {
    val rowShape = RoundedCornerShape(22.dp)
    val rowFill = if (isDark) {
        Color.White.copy(alpha = 0.09f)
    } else {
        Color.Black.copy(alpha = 0.05f)
    }
    val rowRimBrush = remember(isDark) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.05f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.65f),
                    Color.Black.copy(alpha = 0.06f)
                )
            )
        }
    }
    val allowRimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.06f)
            )
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowFill)
            .border(width = 0.8.dp, brush = rowRimBrush, shape = rowShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background((if (granted) iosGreen else iosBlue).copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) iosGreen else iosBlue,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = primaryInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = secondaryInk,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        if (granted) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(iosGreen.copy(alpha = 0.16f))
                    .border(0.75.dp, iosGreen.copy(alpha = 0.36f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = stringResource(R.string.permissions_status_allowed),
                    tint = iosGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(iosBlue)
                    .border(0.75.dp, allowRimBrush, CircleShape)
                    .clickable(role = Role.Button, onClick = onAllowClick)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.permissions_action_allow),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun PermissionsGlassDismissButton(
    label: String,
    labelColor: Color,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "permissionsGlassDismissScale"
    )
    val fillColor = when {
        isDark && isPressed -> Color.White.copy(alpha = 0.22f)
        isDark -> Color.White.copy(alpha = 0.14f)
        isPressed -> Color.Black.copy(alpha = 0.14f)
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
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(fillColor)
            .border(width = 0.75.dp, brush = pillRimBrush, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
