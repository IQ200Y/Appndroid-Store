package com.ios27.appstore.ui.components

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.FilteredAppEntry
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.SkippedUpdateEntry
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
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class HiddenAppsTab(@StringRes val labelRes: Int) {
    HIDDEN(R.string.hidden_apps_tab_hidden),
    MUTED(R.string.hidden_apps_tab_muted),
    IGNORED(R.string.hidden_apps_tab_ignored)
}

@Composable
internal fun HiddenAppsSettingsScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    selectedTab: HiddenAppsTab,
    onSelectTab: (HiddenAppsTab) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val visibility by AppVisibilityManager.state.collectAsState()
    val ignoredEntries by IgnoredUpdatesManager.entries.collectAsState()
    val skippedEntries by IgnoredUpdatesManager.skippedEntries.collectAsState()

    LaunchedEffect(Unit) {
        IgnoredUpdatesManager.init(context)
    }

    val entries = when (selectedTab) {
        HiddenAppsTab.HIDDEN -> visibility.hiddenApps
        HiddenAppsTab.MUTED -> visibility.mutedApps
        HiddenAppsTab.IGNORED -> emptyList()
    }
    val isEmptyForTab = if (selectedTab == HiddenAppsTab.IGNORED) {
        ignoredEntries.isEmpty() && skippedEntries.isEmpty()
    } else {
        entries.isEmpty()
    }
    val dateFormatter = remember(Locale.getDefault()) {
        DateFormat.getDateInstance(DateFormat.MEDIUM)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 8.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding
        )
    ) {
        item(key = "hidden-apps-segmented-filter") {
            HiddenAppsSegmentedControl(
                selected = selectedTab,
                onSelect = onSelectTab
            )
            Spacer(Modifier.height(16.dp))
        }

        if (isEmptyForTab) {
            item(key = "hidden-apps-empty-${selectedTab.name}") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selectedTab == HiddenAppsTab.IGNORED) {
                                Icons.Rounded.NotificationsOff
                            } else {
                                Icons.Rounded.VisibilityOff
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = when (selectedTab) {
                            HiddenAppsTab.HIDDEN -> stringResource(R.string.hidden_apps_empty_hidden_title)
                            HiddenAppsTab.MUTED -> stringResource(R.string.hidden_apps_empty_muted_title)
                            HiddenAppsTab.IGNORED -> stringResource(R.string.ignored_updates_empty_title)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when (selectedTab) {
                            HiddenAppsTab.HIDDEN -> stringResource(R.string.hidden_apps_empty_hidden_subtitle)
                            HiddenAppsTab.MUTED -> stringResource(R.string.hidden_apps_empty_muted_subtitle)
                            HiddenAppsTab.IGNORED -> stringResource(R.string.ignored_updates_empty_subtitle)
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (selectedTab == HiddenAppsTab.IGNORED) {
            if (ignoredEntries.isNotEmpty()) {
                itemsIndexed(
                    items = ignoredEntries,
                    key = { _, item -> "IGNORED:${item.packageName}" }
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == ignoredEntries.lastIndex
                    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
                    val shape = when {
                        isFirst && isLast -> RoundedCornerShape(22.dp)
                        isFirst -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                        isLast -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                        else -> RoundedCornerShape(0.dp)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(cardBg)
                    ) {
                        IgnoredUpdateAppRow(
                            entry = item,
                            onRestore = {
                                UpdatesRepository.unignoreUpdate(context, item.packageName)
                            }
                        )
                        if (!isLast) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
                            )
                        }
                    }
                }
            }
            if (ignoredEntries.isNotEmpty() && skippedEntries.isNotEmpty()) {
                item(key = "ignored-skipped-spacer") {
                    Spacer(Modifier.height(14.dp))
                }
            }
            if (skippedEntries.isNotEmpty()) {
                itemsIndexed(
                    items = skippedEntries,
                    key = { _, item -> "SKIPPED:${item.packageName}" }
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == skippedEntries.lastIndex
                    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
                    val shape = when {
                        isFirst && isLast -> RoundedCornerShape(22.dp)
                        isFirst -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                        isLast -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                        else -> RoundedCornerShape(0.dp)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(cardBg)
                    ) {
                        SkippedUpdateAppRow(
                            entry = item,
                            onRestore = {
                                UpdatesRepository.unskipUpdateVersion(context, item.packageName)
                            }
                        )
                        if (!isLast) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
                            )
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                items = entries,
                key = { _, item -> "${selectedTab.name}:${item.packageName}" }
            ) { index, item ->
                val isFirst = index == 0
                val isLast = index == entries.lastIndex
                val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
                val shape = when {
                    isFirst && isLast -> RoundedCornerShape(22.dp)
                    isFirst -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                    isLast -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                    else -> RoundedCornerShape(0.dp)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(cardBg)
                ) {
                    HiddenFilteredAppRow(
                        entry = item,
                        formattedDate = if (item.timestampMs > 0L) {
                            dateFormatter.format(Date(item.timestampMs))
                        } else {
                            ""
                        },
                        onRestore = {
                            when (selectedTab) {
                                HiddenAppsTab.HIDDEN -> AppVisibilityManager.restoreHidden(context, item.packageName)
                                HiddenAppsTab.MUTED -> AppVisibilityManager.restoreMuted(context, item.packageName)
                                HiddenAppsTab.IGNORED -> Unit
                            }
                        }
                    )
                    if (!isLast) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                            thickness = 0.5.dp,
                            color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkippedUpdateAppRow(
    entry: SkippedUpdateEntry,
    onRestore: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val versionLabel = entry.skippedVersionName.ifBlank {
        entry.skippedVersionCode.takeIf { it > 0L }?.toString().orEmpty()
    }
    val subtitle = if (versionLabel.isNotBlank()) {
        stringResource(R.string.updates_skipped_version_label_fmt, versionLabel)
    } else {
        entry.packageName
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = entry.iconUrl,
            name = entry.title,
            size = 46.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(textDirection = TextDirection.ContentOrLtr)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .widthIn(min = 74.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                .clickable(role = Role.Button, onClick = onRestore)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.action_restore),
                color = IosBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HiddenFilteredAppRow(
    entry: FilteredAppEntry,
    formattedDate: String,
    onRestore: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val subtitle = if (formattedDate.isNotBlank()) {
        "${entry.packageName} · $formattedDate"
    } else {
        entry.packageName
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(
            url = entry.iconUrl,
            name = entry.title,
            size = 46.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(textDirection = TextDirection.ContentOrLtr)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(textDirection = TextDirection.Ltr)
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .widthIn(min = 74.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                .clickable(role = Role.Button, onClick = onRestore)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.action_restore),
                color = IosBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HiddenAppsSegmentedControl(
    selected: HiddenAppsTab,
    onSelect: (HiddenAppsTab) -> Unit
) {
    val controlsStyle = LocalLiquidGlassConfig.current.controlsStyle
    val controlsStyleState = rememberUpdatedState(controlsStyle)
    val isDark = LocalAppColors.current.isDark
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentIsRtl by rememberUpdatedState(isRtl)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val segBackdrop = rememberLayerBackdrop()

    val trackColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
    val borderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val options = HiddenAppsTab.entries
    val maxIndex = (options.size - 1).coerceAtLeast(1)
    val selectedIndex = options.indexOf(selected).coerceIn(0, maxIndex)
    val targetPhysicalIndex = logicalToPhysicalSegmentIndex(selectedIndex, options.size, isRtl)

    val dropletPosition = remember { Animatable(targetPhysicalIndex.toFloat()) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var velocityX by remember { mutableFloatStateOf(0f) }
    var lastDragUptimeMs by remember { mutableLongStateOf(0L) }
    var lastHapticSegment by remember { mutableStateOf(targetPhysicalIndex) }

    val springSpec = remember { spring<Float>(dampingRatio = 0.78f, stiffness = 460f) }
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)

    LaunchedEffect(isRtl) {
        val snapPhysical = logicalToPhysicalSegmentIndex(
            options.indexOf(currentSelected).coerceIn(0, maxIndex),
            options.size,
            isRtl
        )
        lastHapticSegment = snapPhysical
        dropletPosition.snapTo(snapPhysical.toFloat())
    }

    LaunchedEffect(targetPhysicalIndex, isDragging) {
        if (!isDragging) {
            lastHapticSegment = targetPhysicalIndex
            dropletPosition.animateTo(
                targetValue = targetPhysicalIndex.toFloat(),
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
        targetValue = if (isPressed || isDragging) 1f else 0f,
        animationSpec = springSpec,
        label = "hiddenSegMorph"
    )
    val animatedVelNorm by animateFloatAsState(
        targetValue = (velocityX / 1200f).coerceIn(-1f, 1f),
        animationSpec = springSpec,
        label = "hiddenSegVelNorm"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
    ) {
        val inset = 3.dp
        val segmentWidth = (maxWidth - inset * 2) / options.size
        val pillHeight = maxHeight - inset * 2
        val insetPx = with(density) { inset.toPx() }
        val segmentWidthPx = with(density) { segmentWidth.toPx() }
        val pos = dropletPosition.value.coerceIn(0f, maxIndex.toFloat())
        val isLiquidGlass = controlsStyle == GlassSurfaceStyle.LIQUID_GLASS
        val isFrosted = controlsStyle == GlassSurfaceStyle.FROSTED
        val captureBackdrop = morphProgress > 0.01f && isLiquidGlass

        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .then(if (captureBackdrop) Modifier.layerBackdrop(segBackdrop) else Modifier)
                .background(trackColor)
                .border(0.5.dp, borderColor, CircleShape)
        ) {
            if (!captureBackdrop) {
                val pillFillColor = if (isFrosted) {
                    Color.White.copy(alpha = if (isDark) 0.20f else 0.85f)
                } else {
                    if (isDark) Color(0xFF3A3A3C) else Color.White
                }
                val pillRimColor = Color.White.copy(alpha = if (isDark) 0.28f else 0.95f)
                Box(
                    modifier = Modifier
                        .align(AbsoluteAlignment.TopLeft)
                        .graphicsLayer {
                            val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                            translationX = insetPx + segmentWidthPx * pos
                            translationY = insetPx
                            if (controlsStyleState.value != GlassSurfaceStyle.LIQUID_GLASS && morphProgress > 0.01f) {
                                scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                                scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                            }
                        }
                        .width(segmentWidth)
                        .height(pillHeight)
                        .shadow(
                            elevation = if (isDark) 0.dp else 2.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
                        )
                        .clip(CircleShape)
                        .background(pillFillColor, CircleShape)
                        .then(
                            if (isFrosted) Modifier.border(0.75.dp, pillRimColor, CircleShape)
                            else Modifier
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inset),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { idx, option ->
                    val physicalSlotIdx = logicalToPhysicalSegmentIndex(idx, options.size, isRtl)
                    val isActiveSegment = pos.roundToInt().coerceIn(0, maxIndex) == physicalSlotIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .padding(horizontal = 6.dp)
                                .semantics {
                                    role = Role.Tab
                                    this.selected = option == selected
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(option.labelRes),
                                color = if (isActiveSegment) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.5.sp,
                                fontWeight = if (isActiveSegment) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                }
            }
        }

        if (captureBackdrop) {
            Box(
                modifier = Modifier
                    .align(AbsoluteAlignment.TopLeft)
                    .graphicsLayer {
                        val stretch = abs(animatedVelNorm) * 0.03f * morphProgress
                        translationX = insetPx + segmentWidthPx * pos
                        translationY = insetPx
                        scaleX = (1f + 0.04f * morphProgress + stretch).coerceIn(1f, 1.07f)
                        scaleY = (1f - stretch * 1.4f).coerceIn(0.95f, 1.0f)
                    }
                    .width(segmentWidth)
                    .height(pillHeight)
                    .drawBackdrop(
                        backdrop = segBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val minDim = minOf(size.width, size.height)
                            if (minDim > 1f) {
                                vibrancy()
                                if (controlsStyleState.value == GlassSurfaceStyle.FROSTED) {
                                    blur(8.dp.toPx())
                                } else {
                                    val safeRefH = (10.dp.toPx() * morphProgress)
                                        .coerceIn(0f, (minDim * 0.34f).coerceAtLeast(0f))
                                    val safeRefA = (16.dp.toPx() * morphProgress).coerceAtLeast(0f)
                                    if (safeRefH >= 0.75f && safeRefA >= 0.75f) {
                                        lens(
                                            refractionHeight = safeRefH,
                                            refractionAmount = safeRefA,
                                            depthEffect = true,
                                            chromaticAberration = true
                                        )
                                    }
                                }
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

        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(options.size, segmentWidthPx, insetPx, isRtl) {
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
                        val initialLogical = options.indexOf(currentSelected).coerceIn(0, maxIndex)
                        lastHapticSegment = logicalToPhysicalSegmentIndex(initialLogical, options.size, currentIsRtl)

                        val dragSlop = viewConfiguration.touchSlop * 0.4f
                        val safeSegWidth = segmentWidthPx.coerceAtLeast(1f)
                        val startNorm = ((downPos.x - insetPx - safeSegWidth * 0.5f) / safeSegWidth)
                            .coerceIn(0f, maxIndex.toFloat())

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
                                    val initPos = (startNorm + totalDx / safeSegWidth)
                                        .coerceIn(0f, maxIndex.toFloat())
                                    val snapped = initPos.roundToInt().coerceIn(0, maxIndex)
                                    if (snapped != lastHapticSegment) {
                                        lastHapticSegment = snapped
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

                                    val nextPos = (dropletPosition.value + dragDeltaX / safeSegWidth)
                                        .coerceIn(0f, maxIndex.toFloat())
                                    val hovered = nextPos.roundToInt().coerceIn(0, maxIndex)
                                    if (hovered != lastHapticSegment) {
                                        lastHapticSegment = hovered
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
                                val revertLogical = options.indexOf(currentSelected).coerceIn(0, maxIndex)
                                val revertPhysical = logicalToPhysicalSegmentIndex(revertLogical, options.size, currentIsRtl)
                                scope.launch { dropletPosition.animateTo(revertPhysical.toFloat(), springSpec) }
                            }
                        }

                        if (releasedCleanly) {
                            if (!hasDragged) {
                                val tappedPhysical = ((lastPos.x - insetPx) / safeSegWidth)
                                    .toInt()
                                    .coerceIn(0, maxIndex)
                                val tappedLogical = physicalToLogicalSegmentIndex(tappedPhysical, options.size, currentIsRtl)
                                val tappedOption = options[tappedLogical]
                                scope.launch { dropletPosition.animateTo(tappedPhysical.toFloat(), springSpec) }
                                if (tappedOption != currentSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(tappedOption)
                                }
                            } else {
                                val targetPhysical = dropletPosition.value.roundToInt().coerceIn(0, maxIndex)
                                val targetLogical = physicalToLogicalSegmentIndex(targetPhysical, options.size, currentIsRtl)
                                val target = options[targetLogical]
                                scope.launch { dropletPosition.animateTo(targetPhysical.toFloat(), springSpec) }
                                if (target != currentSelected) {
                                    currentOnSelect(target)
                                }
                            }
                        }
                    }
                }
        )
    }
}
