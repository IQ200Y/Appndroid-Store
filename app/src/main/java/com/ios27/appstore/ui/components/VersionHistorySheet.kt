package com.ios27.appstore.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repos.AppVersionHistoryItem
import com.ios27.appstore.data.repos.AppVersionHistoryRepository
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.ResolvedBackend
import kotlinx.coroutines.launch

/**
 * Phone & Tablet dialog sheet displaying available historical versions of an app
 * with safe downgrade handling for Standard, Shizuku, and Root backends.
 */
@Composable
fun VersionHistoryDialogSheet(
    app: AppInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installerStatus by InstallerEngine.status.collectAsState()
    val isDark = MaterialTheme.colorScheme.background.red < 0.5f
    val sheetBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val cardBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    var isLoading by remember(app.packageName) { mutableStateOf(true) }
    var versions by remember(app.packageName) { mutableStateOf<List<AppVersionHistoryItem>>(emptyList()) }
    var pendingDowngradeItem by remember { mutableStateOf<AppVersionHistoryItem?>(null) }
    var resolvingUrlFor by remember { mutableStateOf<String?>(null) }

    val installedInfo = remember(app.packageName) {
        runCatching {
            val info = context.packageManager.getPackageInfo(app.packageName, 0)
            val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
            vc to info.versionName.orEmpty()
        }.getOrNull()
    }

    LaunchedEffect(app.packageName) {
        isLoading = true
        versions = runCatching {
            AppVersionHistoryRepository.fetchHistory(context, app)
        }.getOrDefault(emptyList())
        isLoading = false
    }

    fun startVersionInstall(item: AppVersionHistoryItem, allowDowngrade: Boolean) {
        scope.launch {
            resolvingUrlFor = item.versionName
            val url = AppVersionHistoryRepository.resolveDownloadUrl(item)
            resolvingUrlFor = null
            if (url.isNullOrBlank()) {
                LiquidGlassNotificationManager.show(
                    message = context.getString(R.string.version_history_resolve_failed),
                    type = LiquidGlassNotificationType.Error
                )
                return@launch
            }
            val sourcePrefix = when {
                item.sourceLabel.startsWith("GitHub", true) -> GitHubReleasesRepository.SOURCE_PREFIX + item.sourceLabel.substringAfter("·").trim()
                else -> "fdroid_repo:version_history"
            }
            val targetApp = app.copy(
                versionName = item.versionName,
                versionCode = item.versionCode,
                sizeBytes = item.sizeBytes,
                apkUrl = url,
                apkName = "${app.packageName}_${item.versionName}.apk",
                source = sourcePrefix
            )
            InstallManager.startDownload(targetApp, allowDowngrade = allowDowngrade)
            onDismiss()
        }
    }

    fun isOlderThanInstalled(item: AppVersionHistoryItem): Boolean {
        val (instCode, instName) = installedInfo ?: return false
        if (item.versionCode > 0L && instCode > 0L) {
            return item.versionCode < instCode
        }
        if (instName.isNotBlank() && item.versionName.isNotBlank()) {
            return GitHubReleasesRepository.compareSemVer(item.versionName, instName) < 0
        }
        return false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(sheetBg)
                .border(
                    width = 0.75.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(26.dp)
                )
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = IosBlue,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.version_history_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (installedInfo != null) {
                        Text(
                            text = stringResource(R.string.version_history_installed_fmt, installedInfo.second.ifBlank { installedInfo.first.toString() }),
                            color = mutedColor,
                            fontSize = 12.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(cardBg)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = mutedColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = IosBlue, strokeWidth = 2.5.dp)
                    }
                }
                versions.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.version_history_empty),
                            color = mutedColor,
                            fontSize = 14.sp
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(
                            items = versions,
                            key = { "${it.sourceLabel}|${it.versionName}|${it.versionCode}|${it.downloadUrl}|${it.pageUrl}" },
                            contentType = { "version-history-row" }
                        ) { item ->
                            val isDowngrade = isOlderThanInstalled(item)
                            val isIncompatible = item.minSdk > Build.VERSION.SDK_INT
                            val isBusy = resolvingUrlFor == item.versionName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(cardBg)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "v${item.versionName}",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = buildList {
                                        add(item.sourceLabel)
                                        if (item.versionCode > 0L) add("(${item.versionCode})")
                                        if (item.dateText.isNotBlank()) add(item.dateText)
                                        if (item.sizeBytes > 0L) add(InstalledAppsRepository.formatApkSize(item.sizeBytes))
                                        if (item.abiTag.isNotBlank()) add(item.abiTag)
                                    }
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        color = mutedColor,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isIncompatible) mutedColor.copy(alpha = 0.25f) else IosBlue)
                                        .clickable(enabled = !isIncompatible && resolvingUrlFor == null) {
                                            if (isDowngrade) {
                                                pendingDowngradeItem = item
                                            } else {
                                                startVersionInstall(item, allowDowngrade = false)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    } else {
                                        Text(
                                            text = if (isDowngrade) {
                                                stringResource(R.string.version_history_downgrade)
                                            } else {
                                                stringResource(R.string.action_install)
                                            },
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDowngradeItem?.let { item ->
        val supportsInPlaceDowngrade = installerStatus.activeBackend == ResolvedBackend.ROOT ||
            installerStatus.activeBackend == ResolvedBackend.SHIZUKU
        AlertDialog(
            onDismissRequest = { pendingDowngradeItem = null },
            title = { Text(stringResource(R.string.downgrade_confirm_title_fmt, item.versionName)) },
            text = {
                Text(
                    text = if (supportsInPlaceDowngrade) {
                        stringResource(R.string.downgrade_confirm_privileged_msg)
                    } else {
                        stringResource(R.string.downgrade_confirm_standard_msg)
                    },
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDowngradeItem = null
                        if (supportsInPlaceDowngrade) {
                            startVersionInstall(item, allowDowngrade = true)
                        } else {
                            // Standard mode: uninstall current version first, then start download.
                            runCatching {
                                val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                                    data = Uri.parse("package:${app.packageName}")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(uninstallIntent)
                            }
                            startVersionInstall(item, allowDowngrade = false)
                        }
                    }
                ) {
                    Text(
                        text = if (supportsInPlaceDowngrade) {
                            stringResource(R.string.version_history_downgrade)
                        } else {
                            stringResource(R.string.downgrade_uninstall_and_install)
                        },
                        color = IosRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDowngradeItem = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}
