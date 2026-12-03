package com.ios27.appstore.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.BatterySaverActivationReason
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.BatterySaverSettings
import com.ios27.appstore.ui.theme.LocalAppColors
import kotlin.math.roundToInt

/**
 * Full customizable Battery Saver settings screen inside Account Settings.
 * Zero extra Android permissions: relies on ACTION_BATTERY_CHANGED and PowerManager state.
 */
@Composable
fun BatterySaverSettingsScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val canvasBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val surfaceColor = if (isDark) Color(0xFF1C1C1E) else Color.White

    val runtime by BatterySaverManager.state.collectAsState()
    val settings = runtime.settings

    val statusTint = if (runtime.isActive) {
        if (isDark) Color(0xFFFFD60A) else Color(0xFFFF9F0A)
    } else if (runtime.isCharging) {
        colors.green
    } else {
        colors.blue
    }

    val statusTitle = if (runtime.isActive) {
        stringResource(R.string.battery_saver_status_active)
    } else {
        stringResource(R.string.battery_saver_status_standby)
    }

    val reasonText = when (runtime.activationReason) {
        BatterySaverActivationReason.MANUAL ->
            stringResource(R.string.battery_saver_reason_manual)
        BatterySaverActivationReason.LOW_BATTERY ->
            stringResource(R.string.battery_saver_reason_low_battery_fmt, settings.thresholdPercent)
        BatterySaverActivationReason.SYSTEM_POWER_SAVE ->
            stringResource(R.string.battery_saver_reason_system)
        BatterySaverActivationReason.NONE -> if (runtime.isCharging) {
            stringResource(R.string.battery_saver_status_charging_fmt, runtime.batteryPercent)
        } else if (settings.autoEnabled) {
            stringResource(R.string.battery_saver_status_auto_ready_fmt, runtime.batteryPercent, settings.thresholdPercent)
        } else {
            stringResource(R.string.battery_saver_status_off_fmt, runtime.batteryPercent)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground)
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        // Live Status Card
        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(statusTint.copy(alpha = if (isDark) 0.22f else 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (runtime.isCharging) {
                            Icons.Rounded.BatteryChargingFull
                        } else {
                            Icons.Rounded.BatterySaver
                        },
                        contentDescription = null,
                        tint = statusTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = reasonText,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(statusTint.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${runtime.batteryPercent}%",
                        color = statusTint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Activation section
        IosSettingsSectionTitle(stringResource(R.string.battery_saver_activation_section))
        IosSettingsCard {
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_manual_title),
                subtitle = stringResource(R.string.battery_saver_manual_sub),
                checked = settings.manualEnabled,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(manualEnabled = enabled) }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_auto_title),
                subtitle = stringResource(R.string.battery_saver_auto_sub),
                checked = settings.autoEnabled,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(autoEnabled = enabled) }
                }
            )
            IosSettingsDivider()

            // Threshold RTL-safe slider (5%..50% in 5% steps, default 20%)
            var draftThreshold by remember(settings.thresholdPercent) {
                mutableIntStateOf(settings.thresholdPercent)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.battery_saver_threshold_title),
                        color = if (settings.autoEnabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$draftThreshold%",
                        color = if (settings.autoEnabled) {
                            colors.blue
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(6.dp))
                IosLiquidGlassSlider(
                    value = draftThreshold.toFloat(),
                    onValueChange = { raw ->
                        val snapped = BatterySaverSettings.clampThreshold(raw.roundToInt())
                        if (snapped != draftThreshold) {
                            draftThreshold = snapped
                            BatterySaverManager.updateSettings(context) {
                                it.copy(thresholdPercent = snapped)
                            }
                        }
                    },
                    valueRange = BatterySaverSettings.MIN_THRESHOLD_PERCENT.toFloat()..
                        BatterySaverSettings.MAX_THRESHOLD_PERCENT.toFloat(),
                    enabled = settings.autoEnabled,
                    defaultValue = BatterySaverSettings.DEFAULT_THRESHOLD_PERCENT.toFloat(),
                    surfaceColor = surfaceColor
                )
            }

            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_follow_system_title),
                subtitle = stringResource(R.string.battery_saver_follow_system_sub),
                checked = settings.followSystemBatterySaver,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(followSystemBatterySaver = enabled) }
                }
            )
        }
        IosSettingsSectionFooter(stringResource(R.string.battery_saver_activation_footer))

        Spacer(Modifier.height(14.dp))

        // Granular Actions section
        IosSettingsSectionTitle(stringResource(R.string.battery_saver_actions_section))
        IosSettingsCard {
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_disable_blur_title),
                subtitle = stringResource(R.string.battery_saver_disable_blur_sub),
                checked = settings.disableLiquidGlassBlur,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(disableLiquidGlassBlur = enabled) }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_disable_droplet_title),
                subtitle = stringResource(R.string.battery_saver_disable_droplet_sub),
                checked = settings.disableDropletAndChromaticEffects,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) {
                        it.copy(disableDropletAndChromaticEffects = enabled)
                    }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_disable_video_title),
                subtitle = stringResource(R.string.battery_saver_disable_video_sub),
                checked = settings.disableVideoAutoplay,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(disableVideoAutoplay = enabled) }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_reduce_anim_title),
                subtitle = stringResource(R.string.battery_saver_reduce_anim_sub),
                checked = settings.reduceAnimations,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(reduceAnimations = enabled) }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_limit_downloads_title),
                subtitle = stringResource(R.string.battery_saver_limit_downloads_sub),
                checked = settings.limitConcurrentDownloadsToOne,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) {
                        it.copy(limitConcurrentDownloadsToOne = enabled)
                    }
                }
            )
            IosSettingsDivider()
            BatterySaverToggleRow(
                title = stringResource(R.string.battery_saver_pause_bg_title),
                subtitle = stringResource(R.string.battery_saver_pause_bg_sub),
                checked = settings.pauseBackgroundChecks,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    BatterySaverManager.updateSettings(context) { it.copy(pauseBackgroundChecks = enabled) }
                }
            )
        }
        IosSettingsSectionFooter(stringResource(R.string.battery_saver_actions_footer))
    }
}

@Composable
private fun BatterySaverToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
        }
        Spacer(Modifier.width(12.dp))
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
