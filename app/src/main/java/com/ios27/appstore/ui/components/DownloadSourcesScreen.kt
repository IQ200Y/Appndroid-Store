package com.ios27.appstore.ui.components

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.SourceHealthResult
import com.ios27.appstore.data.settings.SourceTestStatus

/**
 * Pure text-only iOS 27 Download Sources sub-page with Auto switching,
 * manual source checkmarks, and live reachability testing.
 */
@Composable
internal fun DownloadSourcesScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    autoMode: Boolean,
    enabledSources: Set<DownloadSourceId>,
    sourceHealth: Map<DownloadSourceId, SourceHealthResult>,
    isTestingSources: Boolean,
    onSetAutoMode: (Boolean) -> Unit,
    onToggleSource: (DownloadSourceId) -> Unit,
    onTestSources: () -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val sourcesAlpha by animateFloatAsState(
        targetValue = if (autoMode) 0.55f else 1f,
        label = "downloadSourcesListAlpha"
    )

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
        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Clickable ONLY on the label column so taps/drags on IosLiquidGlassSwitch never double-toggle.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(interactionSource = null, indication = null) {
                            onSetAutoMode(!autoMode)
                        }
                        .padding(vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.common_auto),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                }
                Spacer(Modifier.width(10.dp))
                IosLiquidGlassSwitch(
                    checked = autoMode,
                    onCheckedChange = onSetAutoMode
                )
            }
        }

        IosSettingsSectionFooter(stringResource(R.string.settings_sources_footer))

        Spacer(Modifier.height(14.dp))

        IosSettingsSectionTitle(stringResource(R.string.settings_sources))
        IosSettingsCard(
            modifier = Modifier.alpha(sourcesAlpha)
        ) {
            val allSources = DownloadSourceId.entries
            allSources.forEachIndexed { index, source ->
                val isSelected = source in enabledSources
                val health = sourceHealth[source]
                val sourceSubtitle = when (source) {
                    DownloadSourceId.GOOGLE_PLAY -> stringResource(R.string.settings_source_google_play_sub)
                    DownloadSourceId.APKPURE -> stringResource(R.string.settings_source_apkpure_sub)
                    DownloadSourceId.UPTODOWN -> stringResource(R.string.settings_source_uptodown_sub)
                    DownloadSourceId.APKCOMBO -> stringResource(R.string.settings_source_apkcombo_sub)
                    DownloadSourceId.APTOIDE -> stringResource(R.string.settings_source_aptoide_sub)
                    DownloadSourceId.FDROID -> stringResource(R.string.settings_source_fdroid_sub)
                    DownloadSourceId.IZZYONDROID -> stringResource(R.string.settings_source_izzyondroid_sub)
                    DownloadSourceId.APKMIRROR -> stringResource(R.string.settings_source_apkmirror_sub)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!autoMode && isSelected && enabledSources.size <= 1) {
                                LiquidGlassNotificationManager.show(
                                    message = context.getString(R.string.settings_sources_at_least_one),
                                    type = LiquidGlassNotificationType.Warning
                                )
                            } else {
                                onToggleSource(source)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = source.displayName,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (health != null && health.status != SourceTestStatus.IDLE) {
                                SourceHealthInlineBadge(health = health)
                            }
                        }
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = sourceSubtitle,
                            color = mutedColor,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.width(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.settings_sources_enabled),
                                tint = IosBlue,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
                if (index < allSources.lastIndex) {
                    IosSettingsDivider()
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isTestingSources) { onTestSources() }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isTestingSources) {
                    CircularProgressIndicator(
                        color = IosBlue,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_testing_sources),
                        color = IosBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        text = stringResource(R.string.settings_test_sources),
                        color = IosBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        RepositoriesSourcesSections()
    }
}

@Composable
private fun SourceHealthInlineBadge(health: SourceHealthResult) {
    val (label, tint) = when (health.status) {
        SourceTestStatus.VERIFIED -> stringResource(R.string.settings_verified) to IosGreen
        SourceTestStatus.REACHABLE -> stringResource(R.string.settings_reachable) to IosGreen
        SourceTestStatus.UNREACHABLE -> stringResource(R.string.settings_unreachable) to IosRed
        SourceTestStatus.TESTING -> stringResource(R.string.settings_testing_sources) to IosBlue
        SourceTestStatus.IDLE -> return
    }
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.14f))
                .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
            Text(
                text = label,
                color = tint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        if (health.latencyMs > 0L && health.status != SourceTestStatus.TESTING) {
            Text(
                text = "${health.latencyMs}ms",
                color = mutedColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
