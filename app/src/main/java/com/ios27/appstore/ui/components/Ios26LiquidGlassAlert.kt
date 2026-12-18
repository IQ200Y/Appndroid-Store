package com.ios27.appstore.ui.components

import android.os.Build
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig

enum class Ios26AlertActionRole {
    DEFAULT,
    PRIMARY,
    DESTRUCTIVE
}

@Immutable
data class Ios26AlertAction(
    val label: String,
    val role: Ios26AlertActionRole = Ios26AlertActionRole.DEFAULT,
    val onClick: () -> Unit
)

/**
 * Authentic Apple iOS 26 Liquid Glass centered modal alert.
 *
 * Preserves the existing in-window [IosLiquidGlassMorphMenu] live backdrop blur
 * pipeline while applying concentric `36.dp` geometry, luminous frosted surface
 * tinting, angled specular glass rim, start-aligned typography, and frosted
 * `CircleShape` capsule buttons.
 */
@Composable
fun Ios26LiquidGlassAlert(
    expanded: Boolean,
    title: String,
    message: String,
    actions: List<Ios26AlertAction>,
    onDismissRequest: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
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

    val titleColor = if (isDark) Color.White else Color(0xFF000000)
    val messageColor = if (isDark) {
        Color.White.copy(alpha = 0.78f)
    } else {
        Color(0xFF000000).copy(alpha = 0.68f)
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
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
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp)
        ) {
            // Start-aligned title & scrollable message with optical inner margin
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = title,
                    color = titleColor,
                    fontSize = 17.5.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = message,
                    color = messageColor,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Start,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                )
            }

            Spacer(Modifier.height(22.dp))

            // Frosted Glass Capsule Action Buttons
            val useSideBySide = actions.size == 2 &&
                actions.all { it.label.trim().length <= 10 }

            if (useSideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    actions.forEach { action ->
                        Ios26AlertGlassPillButton(
                            action = action,
                            isDark = isDark,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    actions.forEach { action ->
                        Ios26AlertGlassPillButton(
                            action = action,
                            isDark = isDark,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Ios26AlertGlassPillButton(
    action: Ios26AlertAction,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "ios26AlertPillScale"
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

    val labelColor = when (action.role) {
        Ios26AlertActionRole.DESTRUCTIVE -> if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
        Ios26AlertActionRole.PRIMARY -> if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
        Ios26AlertActionRole.DEFAULT -> if (isDark) Color.White else Color(0xFF000000)
    }

    Box(
        modifier = modifier
            .height(48.dp)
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
                onClick = action.onClick
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = action.label,
            color = labelColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
