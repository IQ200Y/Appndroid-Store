package com.ios27.appstore.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.MirrorPingStatus
import com.ios27.appstore.data.settings.MirrorProbeResult
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu
import com.ios27.appstore.ui.components.IosMorphMenuAnchor
import com.ios27.appstore.ui.components.MorphMenuAlignment
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors

private val MIRROR_ROW_HIGHLIGHT_SHAPE = RoundedCornerShape(16.dp)
private val MIRROR_BADGE_SHAPE = RoundedCornerShape(8.dp)

/**
 * Compact anchored iOS 27 Control-Centre morphing Liquid Glass dropdown allowing per-app
 * download mirror selection (`Auto` or any [DownloadSourceId]) with live latency ping badges.
 */
@Composable
fun MirrorPickerPopup(
    expanded: Boolean,
    selectedMirror: DownloadSourceId?,
    probes: Map<DownloadSourceId, MirrorProbeResult>,
    isProbing: Boolean,
    onSelectMirror: (DownloadSourceId?) -> Unit,
    onRefreshProbes: () -> Unit,
    onDismissRequest: () -> Unit,
    anchor: IosMorphMenuAnchor? = null
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val blue = Color(0xFF007AFF)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 14.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.Start
    ) { maxHeightDp ->
        val cappedMaxHeight = minOf((maxHeightDp - 4.dp).coerceAtLeast(160.dp), 320.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 282.dp, max = 312.dp)
                .heightIn(max = cappedMaxHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.download_mirror),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                val refreshRotation = if (isProbing) {
                    val transition = rememberInfiniteTransition(label = "mirrorPingSpin")
                    val angle by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 850, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "mirrorPingAngle"
                    )
                    angle
                } else {
                    0f
                }

                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(primaryText.copy(alpha = if (isDark) 0.12f else 0.06f))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.mirror_refresh_pings_cd),
                            onClick = onRefreshProbes
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.mirror_refresh_pings),
                        tint = if (isProbing) blue else secondaryText,
                        modifier = Modifier
                            .size(13.dp)
                            .graphicsLayer { rotationZ = refreshRotation }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(hairline)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                MirrorOptionRow(
                    title = stringResource(R.string.common_auto),
                    source = null,
                    isSelected = selectedMirror == null,
                    probe = null,
                    isAutoOption = true,
                    isProbing = isProbing,
                    isDark = isDark,
                    primaryText = primaryText,
                    secondaryText = secondaryText,
                    blue = blue,
                    onClick = {
                        onSelectMirror(null)
                        onDismissRequest()
                    }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                        .height(0.5.dp)
                        .background(hairline)
                )

                DownloadSourceId.entries.forEach { source ->
                    MirrorOptionRow(
                        title = source.displayName,
                        source = source,
                        isSelected = selectedMirror == source,
                        probe = probes[source],
                        isAutoOption = false,
                        isProbing = isProbing,
                        isDark = isDark,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        blue = blue,
                        onClick = {
                            onSelectMirror(source)
                            onDismissRequest()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MirrorOptionRow(
    title: String,
    source: DownloadSourceId?,
    isSelected: Boolean,
    probe: MirrorProbeResult?,
    isAutoOption: Boolean,
    isProbing: Boolean,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    blue: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowBg = when {
        pressed -> if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        isSelected -> if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(MIRROR_ROW_HIGHLIGHT_SHAPE)
            .background(rowBg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = primaryText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (!isAutoOption) {
            Spacer(Modifier.width(8.dp))
            MirrorPingBadge(
                source = source,
                probe = probe,
                isProbing = isProbing,
                isDark = isDark,
                secondaryText = secondaryText
            )
        }

        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier.size(16.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.common_selected),
                    tint = blue,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun MirrorPingBadge(
    source: DownloadSourceId?,
    probe: MirrorProbeResult?,
    isProbing: Boolean,
    isDark: Boolean,
    secondaryText: Color
) {
    val green = if (isDark) Color(0xFF30D158) else Color(0xFF34C759)
    val amber = Color(0xFFFF9500)
    val deepOrange = Color(0xFFFF6B35)
    val red = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)

    val (label, textColor, bgColor) = when {
        probe == null ->
            Triple(if (isProbing) stringResource(R.string.mirror_checking) else "—", secondaryText, secondaryText.copy(alpha = 0.14f))
        probe.status == MirrorPingStatus.CHECKING ->
            Triple(stringResource(R.string.mirror_checking), secondaryText, secondaryText.copy(alpha = 0.14f))
        probe.reachable && probe.pingMs != null -> {
            val ms = probe.pingMs
            val color = when {
                ms <= 800 -> green
                ms <= 1800 -> amber
                else -> deepOrange
            }
            val latencyText = "\u200E${ms} ms"
            Triple(latencyText, color, color.copy(alpha = 0.18f))
        }
        probe.reachable -> {
            val color = if (probe.status == MirrorPingStatus.SLOW) amber else green
            Triple(stringResource(R.string.mirror_available), color, color.copy(alpha = 0.18f))
        }
        (source == DownloadSourceId.FDROID || source == DownloadSourceId.IZZYONDROID) &&
            (probe.detail?.contains("404") == true || probe.detail == "Not on F-Droid" || probe.detail == "Not listed") ->
            Triple(stringResource(R.string.mirror_status_not_listed), secondaryText, secondaryText.copy(alpha = 0.14f))
        else ->
            Triple(stringResource(R.string.mirror_unavailable), red, red.copy(alpha = 0.18f))
    }

    Box(
        modifier = Modifier
            .clip(MIRROR_BADGE_SHAPE)
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false
        )
    }
}
