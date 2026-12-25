package com.ios27.appstore.ui.components

import androidx.compose.ui.platform.LocalContext
import com.ios27.appstore.data.download.DownloadEtaFormatter
import com.ios27.appstore.data.download.DownloadEtaRegistry
import com.ios27.appstore.data.settings.SettingsRepository
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale

private data class SpeedSample(val bytes: Long, val timeMs: Long, val bytesPerSec: Long)

internal fun isFinishedQueuePhase(phase: InstallPhase): Boolean =
    phase == InstallPhase.SUCCESS ||
        phase == InstallPhase.CANCELLED ||
        phase == InstallPhase.FAILED

/**
 * Settings sub-page showing active, queued, paused, failed, and completed downloads
 * with real-time progress, speed, downloaded/total bytes, and Pause/Resume/Retry/Cancel/Dismiss.
 */
@Composable
internal fun DownloadQueueScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    maxConcurrentDownloads: Int = 3,
    onSetMaxConcurrentDownloads: (Int) -> Unit = {},
    scrollState: ScrollState = rememberScrollState()
) {
    val progressMap by InstallManager.progressByPackage.collectAsState()
    val pausedMap by InstallManager.pausedDownloads.collectAsState()
    val settingsState by SettingsRepository.settings.collectAsState()
    val etaMap by DownloadEtaRegistry.etaByPackage.collectAsState()
    val showEta = settingsState.showDownloadTimeRemaining
    LaunchedEffect(Unit) { DownloadEtaRegistry.ensureStarted() }
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val speedSamples = remember { mutableStateMapOf<String, SpeedSample>() }

    LaunchedEffect(progressMap) {
        val now = System.currentTimeMillis()
        for ((pkg, prog) in progressMap) {
            if (prog.phase == InstallPhase.DOWNLOADING && prog.bytesDownloaded > 0L) {
                val prev = speedSamples[pkg]
                if (prev == null) {
                    speedSamples[pkg] = SpeedSample(prog.bytesDownloaded, now, 0L)
                } else {
                    val dt = now - prev.timeMs
                    val db = prog.bytesDownloaded - prev.bytes
                    if (dt >= 400L && db >= 0L) {
                        val bps = (db * 1000L) / dt.coerceAtLeast(1L)
                        val smoothed = if (prev.bytesPerSec > 0L) (prev.bytesPerSec * 2 + bps) / 3 else bps
                        speedSamples[pkg] = SpeedSample(prog.bytesDownloaded, now, smoothed)
                    }
                }
            } else {
                speedSamples.remove(pkg)
            }
        }
    }

    val allEntries = remember(progressMap, pausedMap) {
        combineQueueEntries(progressMap, pausedMap)
    }

    val activeItems = remember(allEntries) {
        allEntries.filterNot { isFinishedQueuePhase(it.phase) }
    }
    val finishedItems = remember(allEntries) {
        allEntries.filter { isFinishedQueuePhase(it.phase) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        if (allEntries.isEmpty()) {
            IosSettingsCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = mutedColor.copy(alpha = 0.6f),
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.download_queue_empty_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.download_queue_empty_subtitle),
                        color = mutedColor,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (activeItems.isNotEmpty()) {
            IosSettingsSectionTitle(stringResource(R.string.download_queue_active_section))
            IosSettingsCard {
                activeItems.forEachIndexed { idx, item ->
                    DownloadQueueItemRow(
                        progress = item,
                        speedBps = speedSamples[item.packageName]?.bytesPerSec ?: 0L,
                        etaSeconds = if (showEta && item.phase == InstallPhase.DOWNLOADING) etaMap[item.packageName] else null,
                        mutedColor = mutedColor
                    )
                    if (idx < activeItems.lastIndex) IosSettingsDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (finishedItems.isNotEmpty()) {
            IosSettingsSectionTitle(stringResource(R.string.download_queue_recent_section))
            IosSettingsCard {
                finishedItems.forEachIndexed { idx, item ->
                    DownloadQueueItemRow(
                        progress = item,
                        speedBps = 0L,
                        mutedColor = mutedColor
                    )
                    if (idx < finishedItems.lastIndex) IosSettingsDivider()
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Dedicated full-width Max Concurrent Downloads section at the bottom of Download Queue
        var optimisticLimit by remember { androidx.compose.runtime.mutableIntStateOf(maxConcurrentDownloads) }
        LaunchedEffect(maxConcurrentDownloads) {
            optimisticLimit = maxConcurrentDownloads
        }
        IosSettingsSectionTitle(stringResource(R.string.settings_max_concurrent_downloads))
        IosSettingsCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_max_concurrent_downloads),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.settings_max_concurrent_downloads_subtitle),
                    color = mutedColor,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(12.dp))
                val limitOptions = remember { listOf("1", "2", "3", "4", "5") }
                IosLiquidGlassSegmentedControl(
                    items = limitOptions,
                    selectedIndex = (optimisticLimit - 1).coerceIn(0, 4),
                    onSelectIndex = { idx ->
                        val nextCount = (idx + 1).coerceIn(1, 5)
                        if (optimisticLimit != nextCount) {
                            optimisticLimit = nextCount
                            onSetMaxConcurrentDownloads(nextCount)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 40.dp
                )
            }
        }
    }
}

/**
 * Compact frosted Liquid Glass Download Queue card rendered inside [IosLiquidGlassMorphMenu],
 * matching the exact proportions, frosted backdrop transparency, hairline dividers, and visual
 * density of [com.ios27.appstore.ui.screens.MirrorPickerPopup].
 */
@Composable
fun DownloadQueueMorphCardContent(
    onDismiss: () -> Unit,
    maxHeightDp: Dp = 336.dp
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val progressMap by InstallManager.progressByPackage.collectAsState()
    val pausedMap by InstallManager.pausedDownloads.collectAsState()
    val settingsState by SettingsRepository.settings.collectAsState()
    val etaMap by DownloadEtaRegistry.etaByPackage.collectAsState()
    val showEta = settingsState.showDownloadTimeRemaining
    LaunchedEffect(Unit) { DownloadEtaRegistry.ensureStarted() }

    val entries = remember(progressMap, pausedMap) {
        combineQueueEntries(progressMap, pausedMap)
    }
    val hasFinished = remember(entries) {
        entries.any { isFinishedQueuePhase(it.phase) }
    }
    val cappedMaxHeight = minOf((maxHeightDp - 4.dp).coerceAtLeast(160.dp), 336.dp)

    Column(
        modifier = Modifier
            .widthIn(min = 282.dp, max = 314.dp)
            .heightIn(max = cappedMaxHeight)
    ) {
        // Sleek compact header matching Download Mirror / Translate popups
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.download_queue_title),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hasFinished) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(IosRed.copy(alpha = if (isDark) 0.16f else 0.12f))
                        .clickable(role = Role.Button) { InstallManager.clearFinishedDownloads() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = stringResource(R.string.common_clear),
                        color = IosRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(primaryText.copy(alpha = if (isDark) 0.12f else 0.06f))
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = secondaryText,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(hairline)
        )

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.download_queue_empty_title),
                    color = secondaryText,
                    fontSize = 13.sp
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp)
            ) {
                entries.forEachIndexed { idx, item ->
                    DownloadQueueCompactMorphRow(
                        progress = item,
                        etaSeconds = if (showEta && item.phase == InstallPhase.DOWNLOADING) etaMap[item.packageName] else null,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        isDark = isDark
                    )
                    if (idx < entries.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .height(0.5.dp)
                                .background(hairline)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadQueueCompactMorphRow(
    progress: InstallProgress,
    etaSeconds: Long? = null,
    primaryText: Color,
    secondaryText: Color,
    isDark: Boolean
) {
    val appMeta = remember(progress.packageName) { InstallManager.appMetadataFor(progress.packageName) }
    val title = appMeta?.name?.takeIf { it.isNotBlank() } ?: progress.packageName
    val isQueued = progress.phase == InstallPhase.QUEUED
    val isActiveDownload = progress.phase == InstallPhase.DOWNLOADING ||
        progress.phase == InstallPhase.CONNECTING
    val isPaused = progress.phase == InstallPhase.PAUSED
    val isFailed = progress.phase == InstallPhase.FAILED || progress.phase == InstallPhase.CANCELLED
    val isDone = progress.phase == InstallPhase.SUCCESS

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusLine = buildStatusLine(progress, speedBps = 0L, etaSeconds = etaSeconds)
                Text(
                    text = statusLine,
                    color = when {
                        isFailed -> IosRed
                        isDone -> IosGreen
                        isQueued -> IosOrange
                        else -> secondaryText
                    },
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                isQueued -> {
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        isDark = isDark,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isActiveDownload -> {
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Pause,
                        cd = stringResource(R.string.notif_action_pause),
                        tint = IosBlue,
                        isDark = isDark,
                        filledSolid = true
                    ) {
                        InstallManager.pause(progress.packageName)
                    }
                    Spacer(Modifier.width(5.dp))
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        isDark = isDark,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isPaused -> {
                    CompactQueueActionButton(
                        icon = Icons.Rounded.PlayArrow,
                        cd = stringResource(R.string.download_queue_resume),
                        tint = IosBlue,
                        isDark = isDark,
                        filledSolid = true
                    ) {
                        val resumeApp = appMeta ?: InstallManager.pausedDownloads.value[progress.packageName]?.app
                        if (resumeApp != null) {
                            InstallManager.resume(resumeApp)
                        }
                    }
                    Spacer(Modifier.width(5.dp))
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        isDark = isDark,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isFailed -> {
                    if (appMeta != null) {
                        CompactQueueActionButton(
                            icon = Icons.Rounded.Refresh,
                            cd = stringResource(R.string.common_retry),
                            tint = IosBlue,
                            isDark = isDark
                        ) {
                            InstallManager.installSmart(appMeta, forcedSource = progress.forcedSource)
                        }
                        Spacer(Modifier.width(5.dp))
                    }
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_clear),
                        tint = secondaryText,
                        isDark = isDark
                    ) {
                        InstallManager.dismissFinishedDownload(progress.packageName)
                    }
                }
                isDone -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = IosGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    CompactQueueActionButton(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_clear),
                        tint = secondaryText,
                        isDark = isDark
                    ) {
                        InstallManager.dismissFinishedDownload(progress.packageName)
                    }
                }
            }
        }

        if (isActiveDownload || isPaused || progress.phase == InstallPhase.INSTALLING) {
            Spacer(Modifier.height(5.dp))
            val trackColor = primaryText.copy(alpha = if (isDark) 0.14f else 0.10f)
            if (progress.progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress.progress.coerceIn(0f, 1f) },
                    color = if (isPaused) IosOrange else IosBlue,
                    trackColor = trackColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                )
            } else {
                LinearProgressIndicator(
                    color = IosBlue,
                    trackColor = trackColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun CompactQueueActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    cd: String,
    tint: Color,
    isDark: Boolean,
    filledSolid: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(
                if (filledSolid) tint else tint.copy(alpha = if (isDark) 0.18f else 0.12f)
            )
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = cd,
            tint = if (filledSolid) Color.White else tint,
            modifier = Modifier.size(13.5.dp)
        )
    }
}

/**
 * In-window anchored overlay that expands smoothly downward directly from the
 * active-downloads pill coordinates (TransformOrigin(0.5f, 0f)), with a subtle
 * tap-outside scrim and a Clear button for finished/cancelled/failed history.
 */
@Composable
fun AnchoredDownloadQueueOverlay(
    visible: Boolean,
    anchorBottomPx: Int,
    onDismiss: () -> Unit
) {
    val expandAnim = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            expandAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f)
            )
        } else {
            expandAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 160)
            )
        }
    }
    if (!visible && expandAnim.value <= 0.01f) return

    val isDark = MaterialTheme.colorScheme.background.red < 0.5f
    val sheetBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val cardBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val progressMap by InstallManager.progressByPackage.collectAsState()
    val pausedMap by InstallManager.pausedDownloads.collectAsState()
    val settingsState by SettingsRepository.settings.collectAsState()
    val etaMap by DownloadEtaRegistry.etaByPackage.collectAsState()
    val showEta = settingsState.showDownloadTimeRemaining
    LaunchedEffect(Unit) { DownloadEtaRegistry.ensureStarted() }

    val entries = remember(progressMap, pausedMap) {
        combineQueueEntries(progressMap, pausedMap)
    }
    val hasFinished = remember(entries) {
        entries.any { isFinishedQueuePhase(it.phase) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Tap-outside scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f * expandAnim.value))
                .clickable(interactionSource = null, indication = null) {
                    if (visible) onDismiss()
                }
        )

        // Anchored popup expanding directly out of the pill's position
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, anchorBottomPx) }
                .padding(horizontal = 16.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .graphicsLayer {
                    val p = expandAnim.value.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = 0.82f + 0.18f * p
                    scaleY = 0.72f + 0.28f * p
                    alpha = p
                }
                .shadow(
                    elevation = 20.dp,
                    shape = RoundedCornerShape(24.dp),
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.26f),
                    spotColor = Color.Black.copy(alpha = 0.26f)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(sheetBg)
                .border(
                    width = 0.75.dp,
                    color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(24.dp)
                )
                .clickable(interactionSource = null, indication = null) {}
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = IosBlue,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.download_queue_title),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasFinished) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(IosRed.copy(alpha = 0.14f))
                            .clickable { InstallManager.clearFinishedDownloads() }
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.common_clear),
                            color = IosRed,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(cardBg)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = mutedColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.download_queue_empty_title),
                        color = mutedColor,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(
                        items = entries,
                        key = { it.packageName },
                        contentType = { "download-queue-row" }
                    ) { item ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardBg)
                        ) {
                            DownloadQueueItemRow(
                                progress = item,
                                speedBps = 0L,
                                etaSeconds = if (showEta && item.phase == InstallPhase.DOWNLOADING) etaMap[item.packageName] else null,
                                mutedColor = mutedColor
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun queueSortPriority(phase: InstallPhase): Int = when (phase) {
    InstallPhase.DOWNLOADING,
    InstallPhase.CONNECTING,
    InstallPhase.INSTALLING,
    InstallPhase.PAUSED -> 0
    InstallPhase.QUEUED -> 1
    InstallPhase.SUCCESS,
    InstallPhase.FAILED,
    InstallPhase.CANCELLED -> 2
    InstallPhase.IDLE -> 3
}

private fun combineQueueEntries(
    progressMap: Map<String, InstallProgress>,
    pausedMap: Map<String, com.ios27.appstore.installer.root.PausedDownloadState>
): List<InstallProgress> {
    val combined = LinkedHashMap<String, InstallProgress>(progressMap)
    for ((pkg, paused) in pausedMap) {
        if (pkg !in combined) {
            combined[pkg] = InstallProgress(
                packageName = pkg,
                phase = InstallPhase.PAUSED,
                progress = paused.progress,
                message = "Paused",
                bytesDownloaded = paused.bytesDownloaded,
                totalBytes = paused.totalBytes
            )
        }
    }
    return combined.values
        .filter { it.packageName.isNotBlank() && it.phase != InstallPhase.IDLE }
        .sortedBy { queueSortPriority(it.phase) }
}

@Composable
private fun DownloadQueueItemRow(
    progress: InstallProgress,
    speedBps: Long,
    etaSeconds: Long? = null,
    mutedColor: Color
) {
    val appMeta = remember(progress.packageName) { InstallManager.appMetadataFor(progress.packageName) }
    val title = appMeta?.name?.takeIf { it.isNotBlank() } ?: progress.packageName
    val isQueued = progress.phase == InstallPhase.QUEUED
    val isActiveDownload = progress.phase == InstallPhase.DOWNLOADING ||
        progress.phase == InstallPhase.CONNECTING
    val isPaused = progress.phase == InstallPhase.PAUSED
    val isFailed = progress.phase == InstallPhase.FAILED || progress.phase == InstallPhase.CANCELLED
    val isDone = progress.phase == InstallPhase.SUCCESS

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusLine = buildStatusLine(progress, speedBps, etaSeconds)
                Text(
                    text = statusLine,
                    color = when {
                        isFailed -> IosRed
                        isDone -> IosGreen
                        isQueued -> IosOrange
                        else -> mutedColor
                    },
                    fontSize = 12.sp,
                    maxLines = if (isFailed) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                isQueued -> {
                    QueueActionCircle(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isActiveDownload -> {
                    QueueActionCircle(
                        icon = Icons.Rounded.Pause,
                        cd = stringResource(R.string.notif_action_pause),
                        tint = IosBlue,
                        filledSolid = true
                    ) {
                        InstallManager.pause(progress.packageName)
                    }
                    Spacer(Modifier.width(6.dp))
                    QueueActionCircle(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isPaused -> {
                    QueueActionCircle(
                        icon = Icons.Rounded.PlayArrow,
                        cd = stringResource(R.string.download_queue_resume),
                        tint = IosBlue,
                        filledSolid = true
                    ) {
                        val resumeApp = appMeta ?: InstallManager.pausedDownloads.value[progress.packageName]?.app
                        if (resumeApp != null) {
                            InstallManager.resume(resumeApp)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    QueueActionCircle(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_cancel),
                        tint = IosRed,
                        filledSolid = true
                    ) {
                        InstallManager.cancel(progress.packageName)
                    }
                }
                isFailed -> {
                    if (appMeta != null) {
                        QueueActionCircle(
                            icon = Icons.Rounded.Refresh,
                            cd = stringResource(R.string.common_retry),
                            tint = IosBlue
                        ) {
                            InstallManager.installSmart(appMeta, forcedSource = progress.forcedSource)
                        }
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = IosRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    QueueActionCircle(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_clear),
                        tint = mutedColor
                    ) {
                        InstallManager.dismissFinishedDownload(progress.packageName)
                    }
                }
                isDone -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = IosGreen,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    QueueActionCircle(
                        icon = Icons.Rounded.Close,
                        cd = stringResource(R.string.common_clear),
                        tint = mutedColor
                    ) {
                        InstallManager.dismissFinishedDownload(progress.packageName)
                    }
                }
            }
        }

        if (isActiveDownload || isPaused || progress.phase == InstallPhase.INSTALLING) {
            Spacer(Modifier.height(8.dp))
            if (progress.progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress.progress.coerceIn(0f, 1f) },
                    color = if (isPaused) IosOrange else IosBlue,
                    trackColor = mutedColor.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            } else {
                LinearProgressIndicator(
                    color = IosBlue,
                    trackColor = mutedColor.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun QueueActionCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    cd: String,
    tint: Color,
    filledSolid: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (filledSolid) tint else tint.copy(alpha = 0.14f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = cd,
            tint = if (filledSolid) Color.White else tint,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun buildStatusLine(
    progress: InstallProgress,
    speedBps: Long,
    etaSeconds: Long? = null
): String {
    val context = LocalContext.current
    val pct = (progress.progress.coerceIn(0f, 1f) * 100f).toInt()
    val bytesPart = when {
        progress.totalBytes > 0L && progress.bytesDownloaded > 0L ->
            "${InstalledAppsRepository.formatApkSize(progress.bytesDownloaded)} / ${InstalledAppsRepository.formatApkSize(progress.totalBytes)}"
        progress.bytesDownloaded > 0L ->
            InstalledAppsRepository.formatApkSize(progress.bytesDownloaded)
        else -> ""
    }
    val speedPart = if (speedBps > 0L) formatSpeedBps(speedBps) else ""
    val etaPart = if (etaSeconds != null && etaSeconds > 0L) {
        DownloadEtaFormatter.formatCompact(context, etaSeconds)
    } else {
        ""
    }
    return when (progress.phase) {
        InstallPhase.DOWNLOADING -> listOfNotNull(
            "$pct%",
            bytesPart.takeIf { it.isNotBlank() },
            speedPart.takeIf { it.isNotBlank() },
            etaPart.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        InstallPhase.PAUSED -> listOfNotNull(
            stringResource(R.string.notif_paused),
            "$pct%",
            bytesPart.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        InstallPhase.QUEUED -> stringResource(R.string.download_queue_queued_label)
        InstallPhase.CONNECTING -> stringResource(R.string.notif_connecting)
        InstallPhase.INSTALLING -> stringResource(R.string.notif_installing)
        InstallPhase.SUCCESS -> stringResource(R.string.notif_installed_success)
        InstallPhase.CANCELLED -> stringResource(R.string.notif_cancelled)
        InstallPhase.FAILED -> progress.message.ifBlank { stringResource(R.string.notif_install_failed) }
        InstallPhase.IDLE -> ""
    }
}

private fun formatSpeedBps(bps: Long): String {
    return if (bps >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB/s", bps.toDouble() / (1024.0 * 1024.0))
    } else {
        "${(bps / 1024L).coerceAtLeast(1L)} KB/s"
    }
}
