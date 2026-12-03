package com.ios27.appstore.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ios27.appstore.R
import com.ios27.appstore.ui.theme.LocalAppColors

private val IconTileShape = RoundedCornerShape(percent = 22)

/**
 * Icon-only 3-column picker for the 8 launcher icons. Intentionally has ZERO text labels
 * under the icons; only a single secondary helper caption sits below the grid.
 */
@Composable
internal fun AppIconPickerScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scrollState: ScrollState = rememberScrollState()
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isDark = LocalAppColors.current.isDark
    val selected by AppIconManager.current.collectAsState()
    val title = stringResource(R.string.app_icon_title)
    val columns = if (com.ios27.appstore.ui.theme.LocalAppWindowLayout.current.isTablet) 4 else 3

    LaunchedEffect(Unit) { AppIconManager.refresh(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 14.dp,
                start = 20.dp,
                end = 20.dp,
                bottom = bottomContentPadding
            )
    ) {
        AppIconOption.entries.chunked(columns).forEachIndexed { rowIndex, rowOptions ->
            if (rowIndex > 0) Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                rowOptions.forEach { option ->
                    Box(modifier = Modifier.weight(1f)) {
                        AppIconTile(
                            option = option,
                            isSelected = option == selected,
                            isDark = isDark,
                            contentDescription = "$title ${option.ordinal + 1}",
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                AppIconManager.setAppIcon(context, option)
                            }
                        )
                    }
                }
                // Keep the last row's tiles the same width as full rows.
                repeat((columns - rowOptions.size).coerceAtLeast(0)) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        IosSettingsSectionFooter(text = stringResource(R.string.app_icon_footer_hint))
    }
}

@Composable
private fun AppIconTile(
    option: AppIconOption,
    isSelected: Boolean,
    isDark: Boolean,
    contentDescription: String,
    onClick: () -> Unit
) {
    val ringScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.9f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "appIconRing"
    )
    val badgeScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "appIconBadge"
    )
    val ringAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        label = "appIconRingAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        // Selection ring (2.5.dp iOS blue) with a 3.dp gap around the icon.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .scale(ringScale)
                .border(
                    width = 2.5.dp,
                    color = IosBlue.copy(alpha = ringAlpha),
                    shape = RoundedCornerShape(percent = 24)
                )
        )

        val iconModifier = Modifier
            .fillMaxSize()
            .padding(5.5.dp)
            .iosCardShadow(cornerRadius = 18.dp, isDark = isDark, blurRadius = 14.dp, offsetY = 5.dp, alpha = 0.18f)
            .clip(IconTileShape)
            .then(
                if (isDark) {
                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.14f), IconTileShape)
                } else {
                    Modifier
                }
            )
        Image(
            painter = painterResource(option.previewRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = iconModifier
        )

        if (badgeScale > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 2.dp, bottom = 2.dp)
                    .scale(badgeScale)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(IosBlue)
                    .border(1.5.dp, if (isDark) Color(0xFF000000) else Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
