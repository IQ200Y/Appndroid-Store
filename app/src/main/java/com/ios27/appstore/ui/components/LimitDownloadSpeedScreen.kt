package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.SpeedUnit
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val MIN_KBPS = 100L
private const val MAX_KBPS = 102_400L // 100 MB/s custom typing ceiling

private const val SLIDER_MIN_MB = 1f
private const val SLIDER_MAX_MB = 50f
private const val SLIDER_DEFAULT_MB = 2f

private const val SLIDER_MIN_KB = 100f
private const val SLIDER_MAX_KB = 4096f
private const val SLIDER_DEFAULT_KB = 2048f

/**
 * Native iOS 27 Liquid Glass Limit Download Speed configuration page.
 *
 * Uses a single canonical [speedKbps] value (`100..102_400` KB/s) so toggling between
 * `MB/s` and `KB/s` always converts cleanly without reverting to prior values.
 */
@Composable
internal fun LimitDownloadSpeedScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    isSpeedLimitEnabled: Boolean,
    speedKbps: Long,
    speedLimitUnit: SpeedUnit,
    onSetSpeedLimitEnabled: (Boolean) -> Unit,
    onSetSpeedKbps: (Long) -> Unit,
    onSwitchUnit: (targetUnit: SpeedUnit, canonicalKbps: Long) -> Unit,
    scrollState: ScrollState = rememberScrollState()
) {
    val isDark = LocalAppColors.current.isDark
    val onSurface = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val inputFocusRequester = remember { FocusRequester() }

    val clampedKbps = speedKbps.coerceIn(MIN_KBPS, MAX_KBPS)
    val canonicalDisplayValue = kbpsToDisplayValue(clampedKbps, speedLimitUnit)
    val canonicalText = formatSpeedNumber(canonicalDisplayValue)

    var textValue by remember { mutableStateOf(canonicalText) }
    var isFocused by remember { mutableStateOf(false) }

    // Sync readout whenever stored KB/s or unit changes externally (never clobber active typing).
    LaunchedEffect(canonicalText, speedLimitUnit, isFocused) {
        if (!isFocused) {
            textValue = canonicalText
        }
    }

    LaunchedEffect(isSpeedLimitEnabled) {
        if (!isSpeedLimitEnabled && isFocused) {
            focusManager.clearFocus()
        }
    }

    val cardAlpha by animateFloatAsState(
        targetValue = if (isSpeedLimitEnabled) 1f else 0.35f,
        animationSpec = tween(durationMillis = 200),
        label = "speedCardAlpha"
    )

    val cardShape = RoundedCornerShape(22.dp)
    val cardSurface = if (isDark) Color(0xFF1C1C1E) else Color.White
    val cardBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    val selectionColors = remember {
        TextSelectionColors(
            handleColor = Color.Transparent,
            backgroundColor = IosBlue.copy(alpha = 0.16f)
        )
    }

    fun commitTextInput() {
        val parsed = textValue.toFloatOrNull()
        if (parsed == null || parsed <= 0f) {
            textValue = canonicalText
            return
        }
        val parsedKbps = when (speedLimitUnit) {
            SpeedUnit.MB_PER_SEC -> (parsed * 1024f).roundToLong()
            SpeedUnit.KB_PER_SEC -> parsed.roundToLong()
        }.coerceIn(MIN_KBPS, MAX_KBPS)
        onSetSpeedKbps(parsedKbps)
        textValue = formatSpeedNumber(kbpsToDisplayValue(parsedKbps, speedLimitUnit))
    }

    val sliderFraction = kbpsToLinearSliderFraction(clampedKbps, speedLimitUnit)
    val defaultFraction = when (speedLimitUnit) {
        SpeedUnit.MB_PER_SEC -> (SLIDER_DEFAULT_MB - SLIDER_MIN_MB) / (SLIDER_MAX_MB - SLIDER_MIN_MB)
        SpeedUnit.KB_PER_SEC -> (SLIDER_DEFAULT_KB - SLIDER_MIN_KB) / (SLIDER_MAX_KB - SLIDER_MIN_KB)
    }.coerceIn(0f, 1f)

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
        IosSettingsSectionTitle(stringResource(R.string.settings_mode))
        IosSettingsCard {
            IosSettingsRow(
                title = stringResource(R.string.settings_unlimited),
                showCheckmark = !isSpeedLimitEnabled,
                onClick = { onSetSpeedLimitEnabled(false) }
            )
            IosSettingsDivider()
            IosSettingsRow(
                title = stringResource(R.string.settings_limited),
                showCheckmark = isSpeedLimitEnabled,
                onClick = { onSetSpeedLimitEnabled(true) }
            )
        }

        Spacer(Modifier.height(22.dp))

        IosSettingsSectionTitle(stringResource(R.string.settings_maximum_speed))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(cardSurface)
                .border(0.5.dp, cardBorder, cardShape)
                .graphicsLayer { alpha = cardAlpha }
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            // Hero readout on start + draggable Liquid Glass unit switcher on trailing side.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isSpeedLimitEnabled) {
                                Modifier.clickable(
                                    interactionSource = null,
                                    indication = null
                                ) {
                                    inputFocusRequester.requestFocus()
                                }
                            } else {
                                Modifier
                            }
                        ),
                    verticalAlignment = Alignment.Bottom
                ) {
                    CompositionLocalProvider(LocalTextSelectionColors provides selectionColors) {
                        BasicTextField(
                            value = textValue,
                            onValueChange = { raw ->
                                if (!isSpeedLimitEnabled) return@BasicTextField
                                val sanitized = sanitizeSpeedInput(
                                    raw = raw,
                                    allowDecimal = speedLimitUnit == SpeedUnit.MB_PER_SEC
                                )
                                textValue = sanitized
                                sanitized.toFloatOrNull()?.let { parsed ->
                                    if (parsed > 0f) {
                                        val parsedKbps = when (speedLimitUnit) {
                                            SpeedUnit.MB_PER_SEC -> (parsed * 1024f).roundToLong()
                                            SpeedUnit.KB_PER_SEC -> parsed.roundToLong()
                                        }.coerceIn(MIN_KBPS, MAX_KBPS)
                                        onSetSpeedKbps(parsedKbps)
                                    }
                                }
                            },
                            enabled = isSpeedLimitEnabled,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (speedLimitUnit == SpeedUnit.MB_PER_SEC) {
                                    KeyboardType.Decimal
                                } else {
                                    KeyboardType.Number
                                },
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    commitTextInput()
                                    focusManager.clearFocus()
                                }
                            ),
                            textStyle = TextStyle(
                                fontFamily = IosFontFamily,
                                color = onSurface,
                                fontSize = 36.sp,
                                lineHeight = 40.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            cursorBrush = SolidColor(
                                if (isFocused && isSpeedLimitEnabled) IosBlue else Color.Transparent
                            ),
                            modifier = Modifier
                                .width(IntrinsicSize.Min)
                                .widthIn(min = 26.dp, max = 152.dp)
                                .focusRequester(inputFocusRequester)
                                .onFocusChanged { focusState ->
                                    val wasFocused = isFocused
                                    isFocused = focusState.isFocused
                                    if (wasFocused && !focusState.isFocused) {
                                        commitTextInput()
                                    }
                                },
                            decorationBox = { innerTextField ->
                                Column {
                                    Box(
                                        modifier = Modifier.defaultMinSize(minWidth = 26.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (textValue.isEmpty()) {
                                            Text(
                                                text = if (speedLimitUnit == SpeedUnit.MB_PER_SEC) "2" else "2048",
                                                color = mutedColor.copy(alpha = 0.35f),
                                                fontSize = 36.sp,
                                                lineHeight = 40.sp,
                                                fontWeight = FontWeight.Bold,
                                                style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum"),
                                                maxLines = 1
                                            )
                                        }
                                        innerTextField()
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.5.dp)
                                            .background(
                                                if (isFocused && isSpeedLimitEnabled) {
                                                    IosBlue.copy(alpha = 0.72f)
                                                } else {
                                                    Color.Transparent
                                                },
                                                CircleShape
                                            )
                                    )
                                }
                            }
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when (speedLimitUnit) {
                            SpeedUnit.MB_PER_SEC -> stringResource(R.string.settings_speed_unit_mb)
                            SpeedUnit.KB_PER_SEC -> stringResource(R.string.settings_speed_unit_kb)
                        },
                        color = mutedColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                LiquidGlassDraggableUnitSwitcher(
                    selectedUnit = speedLimitUnit,
                    enabled = isSpeedLimitEnabled,
                    onSelectUnit = { targetUnit ->
                        if (isFocused) focusManager.clearFocus()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSwitchUnit(targetUnit, clampedKbps)
                    }
                )
            }

            Spacer(Modifier.height(16.dp))

            // Linear Liquid Glass slider:
            // - MB/s: 1..50 MB/s (step 0.5 MB/s) so 15 MB/s sits at ~28.6%, 25 MB/s at ~49%.
            // - KB/s: 100..4096 KB/s (step 64 KB/s).
            IosLiquidGlassSlider(
                value = sliderFraction,
                onValueChange = { fraction ->
                    if (!isSpeedLimitEnabled) return@IosLiquidGlassSlider
                    if (isFocused) focusManager.clearFocus()
                    val nextKbps = linearSliderFractionToKbps(fraction, speedLimitUnit)
                    onSetSpeedKbps(nextKbps)
                    textValue = formatSpeedNumber(kbpsToDisplayValue(nextKbps, speedLimitUnit))
                },
                valueRange = 0f..1f,
                enabled = isSpeedLimitEnabled,
                defaultValue = defaultFraction,
                surfaceColor = cardSurface
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (speedLimitUnit == SpeedUnit.MB_PER_SEC) {
                        "1 ${stringResource(R.string.settings_speed_unit_mb)}"
                    } else {
                        "100 ${stringResource(R.string.settings_speed_unit_kb)}"
                    },
                    color = mutedColor.copy(alpha = 0.8f),
                    fontSize = 11.5.sp,
                    style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                )
                Text(
                    text = if (speedLimitUnit == SpeedUnit.MB_PER_SEC) {
                        "50 ${stringResource(R.string.settings_speed_unit_mb)}"
                    } else {
                        "4096 ${stringResource(R.string.settings_speed_unit_kb)}"
                    },
                    color = mutedColor.copy(alpha = 0.8f),
                    fontSize = 11.5.sp,
                    style = TextStyle(fontFamily = IosFontFamily, fontFeatureSettings = "tnum")
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        IosSettingsSectionFooter(
            text = stringResource(R.string.settings_speed_footer)
        )
    }
}

/**
 * Compact 2-segment `MB/s` | `KB/s` Liquid Glass toggle supporting both tap and
 * smooth horizontal droplet drag between segments using a local [rememberLayerBackdrop].
 */
@Composable
private fun LiquidGlassDraggableUnitSwitcher(
    selectedUnit: SpeedUnit,
    enabled: Boolean,
    onSelectUnit: (SpeedUnit) -> Unit,
    modifier: Modifier = Modifier
) {
    val controlsStyle = LocalLiquidGlassConfig.current.controlsStyle
    val controlsStyleState = rememberUpdatedState(controlsStyle)
    val isDark = LocalAppColors.current.isDark
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val unitBackdrop = rememberLayerBackdrop()

    val trackColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val trackRimColor = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)

    val dropletPosition = remember {
        Animatable(if (selectedUnit == SpeedUnit.MB_PER_SEC) 0f else 1f)
    }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }

    val springSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 460f) }
    val currentSelectedUnit by rememberUpdatedState(selectedUnit)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnSelect by rememberUpdatedState(onSelectUnit)

    LaunchedEffect(selectedUnit, isDragging) {
        if (!isDragging) {
            dropletPosition.animateTo(
                targetValue = if (selectedUnit == SpeedUnit.MB_PER_SEC) 0f else 1f,
                animationSpec = springSpec
            )
        }
    }

    LaunchedEffect(isDragging) {
        if (!isDragging) {
            velocityX = 0f
            return@LaunchedEffect
        }
        while (isDragging) {
            delay(16)
            if (SystemClock.uptimeMillis() - lastDragUptimeMs > 24L && abs(velocityX) > 10f) {
                velocityX *= 0.72f
                if (abs(velocityX) <= 10f) velocityX = 0f
            }
        }
    }

    val morphProgress by animateFloatAsState(
        targetValue = if ((isPressed || isDragging) && enabled) 1f else 0f,
        animationSpec = springSpec,
        label = "unitSwitchMorph"
    )
    val animatedVelNorm by animateFloatAsState(
        targetValue = (velocityX / 1200f).coerceIn(-1f, 1f),
        animationSpec = springSpec,
        label = "unitSwitchVelNorm"
    )

    BoxWithConstraints(
        modifier = modifier
            .width(128.dp)
            .height(38.dp)
    ) {
        val inset = 3.dp
        val slotWidth = (maxWidth - inset * 2) / 2f
        val pillHeight = maxHeight - inset * 2
        val insetPx = with(density) { inset.toPx() }
        val slotWidthPx = with(density) { slotWidth.toPx() }
        val fullWidthPx = with(density) { maxWidth.toPx() }
        val pos = dropletPosition.value.coerceIn(0f, 1f)

        val isLiquidGlass = controlsStyle == GlassSurfaceStyle.LIQUID_GLASS
        val isFrosted = controlsStyle == GlassSurfaceStyle.FROSTED
        val captureBackdrop = morphProgress > 0.01f && isLiquidGlass

        // Layer 1: Track + unit labels captured into local unitBackdrop during Liquid Glass morph.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .then(
                    if (captureBackdrop) Modifier.layerBackdrop(unitBackdrop) else Modifier
                )
                .background(trackColor)
                .border(0.5.dp, trackRimColor, CircleShape)
        ) {
            // Active pill lives behind text labels at rest and throughout Frosted/Solid press & drag.
            if (!captureBackdrop) {
                val pillFillColor = if (isFrosted) {
                    Color.White.copy(alpha = if (isDark) 0.20f else 0.85f)
                } else {
                    if (isDark) Color(0xFF48484A) else Color.White
                }
                val pillRimColor = Color.White.copy(alpha = if (isDark) 0.28f else 0.95f)
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                            translationX = insetPx + slotWidthPx * pos
                            translationY = insetPx
                            if (controlsStyleState.value != GlassSurfaceStyle.LIQUID_GLASS && morphProgress > 0.01f) {
                                scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                                scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                            }
                        }
                        .width(slotWidth)
                        .height(pillHeight)
                        .shadow(
                            elevation = if (isFrosted && isDark) 0.dp else 2.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
                        )
                        .clip(CircleShape)
                        .background(
                            color = pillFillColor,
                            shape = CircleShape
                        )
                        .then(
                            if (isFrosted) {
                                Modifier.border(0.75.dp, pillRimColor, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inset),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpeedUnit.entries.forEach { unit ->
                    val isSelected = if (unit == SpeedUnit.MB_PER_SEC) pos < 0.5f else pos >= 0.5f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                selected = unit == selectedUnit
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when (unit) {
                                SpeedUnit.MB_PER_SEC -> stringResource(R.string.settings_speed_unit_mb)
                                SpeedUnit.KB_PER_SEC -> stringResource(R.string.settings_speed_unit_kb)
                            },
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Layer 2: Crystal-clear refractive Liquid Glass droplet overlaid on press/drag
        // so "MB/s" & "KB/s" labels visibly bend and illuminate inside the moving droplet.
        if (captureBackdrop) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                        translationX = insetPx + slotWidthPx * pos
                        translationY = insetPx
                        scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                        scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                    }
                    .width(slotWidth)
                    .height(maxHeight - inset * 2)
                    .drawBackdrop(
                        backdrop = unitBackdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                blur(8.dp.toPx())
                            } else {
                                lens(
                                    refractionHeight = 10.dp.toPx() * morphProgress,
                                    refractionAmount = 16.dp.toPx() * morphProgress,
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        },
                        highlight = {
                            Highlight(
                                width = 0.75.dp,
                                alpha = 0.90f,
                                style = HighlightStyle.Default
                            )
                        },
                        shadow = {
                            Shadow(
                                radius = 6.dp,
                                offset = DpOffset(0.dp, 2.dp),
                                color = Color.Black.copy(alpha = if (isDark) 0.28f else 0.15f)
                            )
                        },
                        onDrawSurface = {
                            val surfaceAlpha = if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                (if (isDark) 0.24f else 0.56f) * morphProgress
                            } else {
                                (if (isDark) 0.10f else 0.18f) * morphProgress
                            }
                            drawRect(Color.White.copy(alpha = surfaceAlpha))
                        }
                    )
            )
        }

        // Unified pointer overlay strictly locking parent scroll/sheet gestures during tap or drag.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(enabled, slotWidthPx, fullWidthPx, insetPx) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isPressed = true
                        val downPos = down.position
                        var lastPos = downPos
                        var lastMoveX = downPos.x
                        var hasDragged = false
                        var releasedCleanly = false
                        velocityX = 0f
                        lastDragUptimeMs = SystemClock.uptimeMillis()
                        var lastHapticSlot = if (currentSelectedUnit == SpeedUnit.MB_PER_SEC) 0 else 1

                        val dragSlop = viewConfiguration.touchSlop * 0.4f
                        val safeSlotWidth = slotWidthPx.coerceAtLeast(1f)
                        val startNorm = ((downPos.x - insetPx - safeSlotWidth * 0.5f) / safeSlotWidth)
                            .coerceIn(0f, 1f)

                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    if (change != null) {
                                        lastPos = change.position
                                        change.consume()
                                        releasedCleanly = true
                                    }
                                    break
                                }
                                change.consume()
                                lastPos = change.position

                                val totalDx = lastPos.x - downPos.x
                                if (!hasDragged && abs(totalDx) > dragSlop) {
                                    hasDragged = true
                                    isDragging = true
                                    velocityX = 0f
                                    lastDragUptimeMs = SystemClock.uptimeMillis()
                                    lastMoveX = lastPos.x
                                    val initPos = (startNorm + totalDx / safeSlotWidth).coerceIn(0f, 1f)
                                    val hovered = if (initPos >= 0.5f) 1 else 0
                                    if (hovered != lastHapticSlot) {
                                        lastHapticSlot = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(initPos)
                                    }
                                } else if (hasDragged) {
                                    val dragDeltaX = lastPos.x - lastMoveX
                                    lastMoveX = lastPos.x
                                    val now = SystemClock.uptimeMillis()
                                    val dtMs = (now - lastDragUptimeMs).coerceAtLeast(1L)
                                    val instantVx = dragDeltaX / (dtMs / 1000f)
                                    velocityX = velocityX * 0.35f + instantVx * 0.65f
                                    lastDragUptimeMs = now

                                    val nextPos = (dropletPosition.value + dragDeltaX / safeSlotWidth)
                                        .coerceIn(0f, 1f)
                                    val hovered = if (nextPos >= 0.5f) 1 else 0
                                    if (hovered != lastHapticSlot) {
                                        lastHapticSlot = hovered
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        dropletPosition.snapTo(nextPos)
                                    }
                                }
                            }
                        } finally {
                            isDragging = false
                            isPressed = false
                            velocityX = 0f
                            if (!releasedCleanly) {
                                val revertPos = if (currentSelectedUnit == SpeedUnit.MB_PER_SEC) 0f else 1f
                                scope.launch { dropletPosition.animateTo(revertPos, springSpec) }
                            }
                        }

                        if (releasedCleanly && currentEnabled) {
                            if (!hasDragged) {
                                val tappedUnit = if (lastPos.x < fullWidthPx / 2f) {
                                    SpeedUnit.MB_PER_SEC
                                } else {
                                    SpeedUnit.KB_PER_SEC
                                }
                                val targetPos = if (tappedUnit == SpeedUnit.MB_PER_SEC) 0f else 1f
                                scope.launch { dropletPosition.animateTo(targetPos, springSpec) }
                                if (tappedUnit != currentSelectedUnit) {
                                    currentOnSelect(tappedUnit)
                                }
                            } else {
                                val target = if (dropletPosition.value >= 0.5f) {
                                    SpeedUnit.KB_PER_SEC
                                } else {
                                    SpeedUnit.MB_PER_SEC
                                }
                                val targetPos = if (target == SpeedUnit.MB_PER_SEC) 0f else 1f
                                scope.launch { dropletPosition.animateTo(targetPos, springSpec) }
                                if (target != currentSelectedUnit) {
                                    currentOnSelect(target)
                                }
                            }
                        }
                    }
                }
        )
    }
}

private fun kbpsToDisplayValue(kbps: Long, unit: SpeedUnit): Float {
    val clamped = kbps.coerceIn(MIN_KBPS, MAX_KBPS)
    return when (unit) {
        SpeedUnit.MB_PER_SEC -> clamped.toFloat() / 1024f
        SpeedUnit.KB_PER_SEC -> clamped.toFloat()
    }
}

internal fun kbpsToLinearSliderFraction(kbps: Long, unit: SpeedUnit): Float {
    val clamped = kbps.coerceIn(MIN_KBPS, MAX_KBPS)
    return when (unit) {
        SpeedUnit.MB_PER_SEC -> {
            val mb = clamped.toFloat() / 1024f
            ((mb - SLIDER_MIN_MB) / (SLIDER_MAX_MB - SLIDER_MIN_MB)).coerceIn(0f, 1f)
        }
        SpeedUnit.KB_PER_SEC -> {
            val kb = clamped.toFloat()
            ((kb - SLIDER_MIN_KB) / (SLIDER_MAX_KB - SLIDER_MIN_KB)).coerceIn(0f, 1f)
        }
    }
}

internal fun linearSliderFractionToKbps(fraction: Float, unit: SpeedUnit): Long {
    val f = fraction.coerceIn(0f, 1f)
    return when (unit) {
        SpeedUnit.MB_PER_SEC -> {
            val rawMb = SLIDER_MIN_MB + f * (SLIDER_MAX_MB - SLIDER_MIN_MB)
            val snappedHalfMb = ((rawMb * 2f).roundToInt() / 2f).coerceIn(SLIDER_MIN_MB, SLIDER_MAX_MB)
            (snappedHalfMb * 1024f).roundToLong().coerceIn(MIN_KBPS, MAX_KBPS)
        }
        SpeedUnit.KB_PER_SEC -> {
            val rawKb = SLIDER_MIN_KB + f * (SLIDER_MAX_KB - SLIDER_MIN_KB)
            if (rawKb <= 114f) {
                MIN_KBPS
            } else {
                ((rawKb / 64f).roundToLong() * 64L).coerceIn(MIN_KBPS, SLIDER_MAX_KB.toLong())
            }
        }
    }
}

private fun formatSpeedNumber(value: Float): String {
    val roundedInt = value.roundToInt()
    if (abs(value - roundedInt.toFloat()) < 0.005f) {
        return roundedInt.toString()
    }
    val raw = String.format(Locale.US, "%.2f", value)
    return raw.trimEnd('0').trimEnd('.')
}

private fun sanitizeSpeedInput(raw: String, allowDecimal: Boolean): String {
    val sb = StringBuilder()
    var hasDot = false
    for (ch in raw) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if (allowDecimal && (ch == '.' || ch == ',') && !hasDot) {
            sb.append('.')
            hasDot = true
        }
        if (sb.length >= 7) break
    }
    return sb.toString()
}
