package com.ios27.appstore.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.installer.root.InstallerMode
import com.ios27.appstore.installer.root.InstallerStatus
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors

private data class InstallerGuideSpec(
    @StringRes val overviewRes: Int,
    @StringRes val sectionTitleRes: Int,
    val stepResIds: List<Int>
)

private data class InstallerStatusPill(
    @StringRes val labelRes: Int,
    val color: Color
)

/**
 * Compact Control-Centre smoked Liquid Glass guide content rendered inside an
 * anchored [IosLiquidGlassMorphMenu] morphing out of each `(i)` button in Settings.
 */
@Composable
internal fun InstallerInfoMorphCardContent(
    mode: InstallerMode,
    status: InstallerStatus,
    onDismiss: () -> Unit,
    maxHeightDp: Dp = 480.dp
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val mutedColor = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val dividerColor = if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    val guide = remember(mode) { resolveInstallerGuide(mode) }
    val statusPill = remember(mode, status) { resolveStatusPill(mode, status) }
    val cappedMaxHeight = (maxHeightDp - 4.dp).coerceAtLeast(180.dp)

    Column(
        modifier = Modifier
            .widthIn(min = 248.dp, max = 296.dp)
            .heightIn(max = cappedMaxHeight)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 15.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = mode.localizedDisplayLabel(),
                color = primaryText,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Text(
                text = stringResource(statusPill.labelRes),
                color = statusPill.color,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(guide.overviewRes),
            color = mutedColor,
            fontSize = 12.5.sp,
            lineHeight = 17.5.sp
        )

        Spacer(Modifier.height(11.dp))
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        Spacer(Modifier.height(10.dp))

        Text(
            text = stringResource(guide.sectionTitleRes),
            color = IosBlue,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )

        Spacer(Modifier.height(7.dp))

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            guide.stepResIds.forEachIndexed { index, stepRes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "${index + 1}.",
                        color = IosBlue,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        modifier = Modifier.widthIn(min = 18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(stepRes),
                        color = primaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(Modifier.height(13.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .pressScale(0.97f)
                .clip(CircleShape)
                .background(IosBlue)
                .clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.installer_guide_got_it),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
internal fun InstallerMode.localizedDisplayLabel(): String = when (this) {
    InstallerMode.AUTO -> stringResource(R.string.installer_mode_auto)
    InstallerMode.SHIZUKU -> stringResource(R.string.installer_mode_shizuku)
    InstallerMode.DHIZUKU -> stringResource(R.string.installer_mode_dhizuku)
    InstallerMode.ROOT -> stringResource(R.string.installer_mode_root)
    InstallerMode.STANDARD -> stringResource(R.string.installer_mode_standard)
}

private fun resolveStatusPill(
    mode: InstallerMode,
    status: InstallerStatus
): InstallerStatusPill = when (mode) {
    InstallerMode.AUTO -> when {
        status.rootGranted -> InstallerStatusPill(R.string.installer_status_using_root, IosGreen)
        status.shizukuRunning && status.shizukuGranted -> InstallerStatusPill(R.string.installer_status_shizuku_ready, IosGreen)
        status.dhizukuRunning && status.dhizukuGranted -> InstallerStatusPill(R.string.installer_dhizuku_ready, IosGreen)
        status.shizukuRunning && !status.shizukuGranted -> InstallerStatusPill(R.string.installer_status_permission_needed, IosOrange)
        status.dhizukuRunning && !status.dhizukuGranted -> InstallerStatusPill(R.string.installer_status_permission_needed, IosOrange)
        else -> InstallerStatusPill(R.string.installer_status_fallback_standard, Color(0xFF8E8E93))
    }
    InstallerMode.SHIZUKU -> when {
        status.shizukuRunning && status.shizukuGranted -> InstallerStatusPill(R.string.installer_status_shizuku_ready, IosGreen)
        status.shizukuRunning && !status.shizukuGranted -> InstallerStatusPill(R.string.installer_status_permission_needed, IosOrange)
        else -> InstallerStatusPill(R.string.installer_status_not_running, IosRed)
    }
    InstallerMode.DHIZUKU -> when {
        status.dhizukuRunning && status.dhizukuGranted -> InstallerStatusPill(R.string.installer_dhizuku_ready, IosGreen)
        status.dhizukuRunning && !status.dhizukuGranted -> InstallerStatusPill(R.string.installer_status_permission_needed, IosOrange)
        else -> InstallerStatusPill(R.string.installer_dhizuku_not_running, IosRed)
    }
    InstallerMode.ROOT -> when {
        status.rootGranted -> InstallerStatusPill(R.string.installer_status_using_root, IosGreen)
        status.checkingRoot -> InstallerStatusPill(R.string.installer_status_checking, Color(0xFF8E8E93))
        else -> InstallerStatusPill(R.string.installer_status_not_running, IosRed)
    }
    InstallerMode.STANDARD -> InstallerStatusPill(R.string.installer_status_always_available, IosBlue)
}

private fun resolveInstallerGuide(mode: InstallerMode): InstallerGuideSpec = when (mode) {
    InstallerMode.AUTO -> InstallerGuideSpec(
        overviewRes = R.string.installer_guide_auto_overview,
        sectionTitleRes = R.string.installer_guide_how_it_works,
        stepResIds = listOf(
            R.string.installer_guide_auto_step1,
            R.string.installer_guide_auto_step2,
            R.string.installer_guide_auto_step3
        )
    )
    InstallerMode.SHIZUKU -> InstallerGuideSpec(
        overviewRes = R.string.installer_guide_shizuku_overview,
        sectionTitleRes = R.string.installer_guide_how_to_set_up,
        stepResIds = listOf(
            R.string.installer_guide_shizuku_step1,
            R.string.installer_guide_shizuku_step2,
            R.string.installer_guide_shizuku_step3,
            R.string.installer_guide_shizuku_step4
        )
    )
    InstallerMode.DHIZUKU -> InstallerGuideSpec(
        overviewRes = R.string.installer_guide_dhizuku_overview,
        sectionTitleRes = R.string.installer_guide_how_to_set_up,
        stepResIds = listOf(
            R.string.installer_guide_dhizuku_step1,
            R.string.installer_guide_dhizuku_step2,
            R.string.installer_guide_dhizuku_step3,
            R.string.installer_guide_dhizuku_step4
        )
    )
    InstallerMode.ROOT -> InstallerGuideSpec(
        overviewRes = R.string.installer_guide_root_overview,
        sectionTitleRes = R.string.installer_guide_how_to_set_up,
        stepResIds = listOf(
            R.string.installer_guide_root_step1,
            R.string.installer_guide_root_step2,
            R.string.installer_guide_root_step3
        )
    )
    InstallerMode.STANDARD -> InstallerGuideSpec(
        overviewRes = R.string.installer_guide_standard_overview,
        sectionTitleRes = R.string.installer_guide_how_it_works,
        stepResIds = listOf(
            R.string.installer_guide_standard_step1,
            R.string.installer_guide_standard_step2,
            R.string.installer_guide_standard_step3
        )
    )
}
