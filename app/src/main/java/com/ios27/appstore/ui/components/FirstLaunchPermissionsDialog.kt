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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ios27.appstore.R
import com.ios27.appstore.notifications.UpdateNotificationScheduler
import com.ios27.appstore.ui.theme.LocalAppColors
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

    if (!visible) return

    val cardBg = if (colors.isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val rowBg = if (colors.isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val borderColor = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)

    Dialog(
        onDismissRequest = {
            markDismissed(context)
            visible = false
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(cardBg)
                .border(0.75.dp, borderColor, RoundedCornerShape(26.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.permissions_first_launch_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.permissions_first_launch_subtitle),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 19.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))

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
                        rowBg = rowBg,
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
                        rowBg = rowBg,
                        onAllowClick = {
                            openInstallUnknownAppsSettings(context)
                        }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            TextButton(
                onClick = {
                    markDismissed(context)
                    visible = false
                }
            ) {
                Text(
                    text = stringResource(R.string.permissions_action_not_now),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionSetupRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    rowBg: Color,
    onAllowClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background((if (granted) IOS_GREEN else IOS_BLUE).copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) IOS_GREEN else IOS_BLUE,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        if (granted) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = stringResource(R.string.permissions_status_allowed),
                tint = IOS_GREEN,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(IOS_BLUE)
                    .clickable(onClick = onAllowClick)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.permissions_action_allow),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
