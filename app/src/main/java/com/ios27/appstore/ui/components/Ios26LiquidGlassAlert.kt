package com.ios27.appstore.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.ui.theme.IosFontFamily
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
    val enabled: Boolean = true,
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
    val synced = if (liveBlurAvailable) {
        resolveRoleSurfaceTuning(
            glassConfig = glassConfig,
            sectionStyle = glassConfig.popupsAndMenusStyle,
            role = GlassSurfaceRole.POPUP_MENU,
            isDark = isDark
        )
    } else {
        null
    }

    val surfaceTint = synced?.surfaceColor ?: when {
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
                    if (synced == null || synced.topSheen) {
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
                }
                .then(
                    if (synced == null || synced.edgeHighlight) {
                        Modifier.border(width = 1.dp, brush = rimBrush, shape = outerShape)
                    } else {
                        Modifier
                    }
                )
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
internal fun Ios26LiquidGlassModal(
    expanded: Boolean,
    title: String,
    subtitle: String? = null,
    actions: List<Ios26AlertAction>,
    onDismissRequest: () -> Unit,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    body: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val glassConfig = LocalLiquidGlassConfig.current
    val liveBlurAvailable = glassConfig.popupsAndMenusStyle != GlassSurfaceStyle.SOLID &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val synced = if (liveBlurAvailable) {
        resolveRoleSurfaceTuning(
            glassConfig = glassConfig,
            sectionStyle = glassConfig.popupsAndMenusStyle,
            role = GlassSurfaceRole.POPUP_MENU,
            isDark = isDark
        )
    } else {
        null
    }

    val surfaceTint = synced?.surfaceColor ?: when {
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
    val subtitleColor = if (isDark) {
        Color.White.copy(alpha = 0.74f)
    } else {
        Color(0xFF000000).copy(alpha = 0.64f)
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = null,
        targetCornerRadiusDp = 36.dp,
        edgeMarginDp = 24.dp,
        dismissOnClickOutside = dismissOnClickOutside,
        dismissOnBackPress = dismissOnBackPress,
        surfaceTintColor = surfaceTint,
        rimAlpha = 0f
    ) { maxHeightDp ->
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 340.dp)
                .heightIn(max = maxHeightDp.coerceAtLeast(200.dp))
                .clip(outerShape)
                .drawBehind {
                    if (synced == null || synced.topSheen) {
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
                }
                .then(
                    if (synced == null || synced.edgeHighlight) {
                        Modifier.border(width = 1.dp, brush = rimBrush, shape = outerShape)
                    } else {
                        Modifier
                    }
                )
                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp)
        ) {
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
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = subtitle,
                        color = subtitleColor,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 2.dp),
                content = body
            )

            if (actions.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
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
}

@Composable
internal fun Ios26LiquidGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isPassword: Boolean = false
) {
    val isDark = LocalAppColors.current.isDark
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val fillColor = if (isDark) {
        Color.White.copy(alpha = 0.09f)
    } else {
        Color.Black.copy(alpha = 0.055f)
    }
    val unfocusedBorder = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused && enabled) IosBlue else unfocusedBorder,
        label = "ios26FieldBorder"
    )
    val textColor = if (isDark) Color.White else Color(0xFF000000)
    val placeholderColor = if (isDark) {
        Color.White.copy(alpha = 0.45f)
    } else {
        Color(0xFF000000).copy(alpha = 0.42f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillColor)
            .border(width = 0.75.dp, color = borderColor, shape = shape)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(IosBlue),
            textStyle = TextStyle(
                fontFamily = IosFontFamily,
                color = if (enabled) textColor else textColor.copy(alpha = 0.55f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused },
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = placeholderColor,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                innerTextField()
            }
        )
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
        targetValue = if (isPressed && action.enabled) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "ios26AlertPillScale"
    )

    val fillColor = when {
        isDark && isPressed && action.enabled -> Color.White.copy(alpha = 0.22f)
        isDark -> Color.White.copy(alpha = 0.14f)
        isPressed && action.enabled -> Color.Black.copy(alpha = 0.14f)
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
                alpha = if (action.enabled) 1f else 0.42f
            }
            .clip(CircleShape)
            .background(fillColor)
            .border(width = 0.75.dp, brush = pillRimBrush, shape = CircleShape)
            .clickable(
                enabled = action.enabled,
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
