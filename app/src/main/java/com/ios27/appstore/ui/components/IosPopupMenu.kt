package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors

@Immutable
data class IosPopupMenuItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val icon: ImageVector? = null,
    val selected: Boolean = false,
    val destructive: Boolean = false
)

private val CONTROL_CENTRE_ROW_SHAPE = RoundedCornerShape(12.dp)

/**
 * Authentic iOS 27 Control-Centre Smoked Liquid Glass context / dropdown menu
 * rendered in-window via [IosLiquidGlassMorphMenu] over the host [LayerBackdrop].
 */
@Composable
fun IosGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<IosPopupMenuItem>,
    onSelect: (IosPopupMenuItem) -> Unit,
    modifier: Modifier = Modifier,
    leadingCheckmark: Boolean = false,
    compactIosStyle: Boolean = false,
    anchor: LiquidGlassDropdownAnchor? = null,
    horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Start,
    morphAnchor: IosMorphMenuAnchor? = null,
    morphAlignment: MorphMenuAlignment? = null,
    anchorCornerRadiusDp: Dp = 16.dp,
    preferAbove: Boolean = false,
    overlapAnchor: Boolean = true
) {
    IosGlassDropdownMenuImpl(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        items = items,
        onSelect = onSelect,
        modifier = modifier,
        leadingCheckmark = leadingCheckmark,
        compactIosStyle = compactIosStyle,
        resolvedAnchor = morphAnchor ?: anchor?.morphAnchor,
        resolvedAlignment = morphAlignment ?: horizontalAlignment.toMorphMenuAlignment(),
        anchorCornerRadiusDp = anchorCornerRadiusDp,
        preferAbove = preferAbove,
        overlapAnchor = overlapAnchor
    )
}

@Composable
fun IosGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<IosPopupMenuItem>,
    onSelect: (IosPopupMenuItem) -> Unit,
    anchor: IosMorphMenuAnchor,
    modifier: Modifier = Modifier,
    leadingCheckmark: Boolean = false,
    compactIosStyle: Boolean = false,
    horizontalAlignment: DropdownHorizontalAlignment = DropdownHorizontalAlignment.Start,
    anchorCornerRadiusDp: Dp = 16.dp,
    preferAbove: Boolean = false,
    overlapAnchor: Boolean = true
) {
    IosGlassDropdownMenuImpl(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        items = items,
        onSelect = onSelect,
        modifier = modifier,
        leadingCheckmark = leadingCheckmark,
        compactIosStyle = compactIosStyle,
        resolvedAnchor = anchor,
        resolvedAlignment = horizontalAlignment.toMorphMenuAlignment(),
        anchorCornerRadiusDp = anchorCornerRadiusDp,
        preferAbove = preferAbove,
        overlapAnchor = overlapAnchor
    )
}

@Composable
fun IosGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<IosPopupMenuItem>,
    onSelect: (IosPopupMenuItem) -> Unit,
    anchor: IosMorphMenuAnchor,
    horizontalAlignment: MorphMenuAlignment,
    modifier: Modifier = Modifier,
    leadingCheckmark: Boolean = false,
    compactIosStyle: Boolean = false,
    anchorCornerRadiusDp: Dp = 16.dp,
    preferAbove: Boolean = false,
    overlapAnchor: Boolean = true
) {
    IosGlassDropdownMenuImpl(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        items = items,
        onSelect = onSelect,
        modifier = modifier,
        leadingCheckmark = leadingCheckmark,
        compactIosStyle = compactIosStyle,
        resolvedAnchor = anchor,
        resolvedAlignment = horizontalAlignment,
        anchorCornerRadiusDp = anchorCornerRadiusDp,
        preferAbove = preferAbove,
        overlapAnchor = overlapAnchor
    )
}

@Composable
private fun IosGlassDropdownMenuImpl(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<IosPopupMenuItem>,
    onSelect: (IosPopupMenuItem) -> Unit,
    modifier: Modifier,
    leadingCheckmark: Boolean,
    compactIosStyle: Boolean,
    resolvedAnchor: IosMorphMenuAnchor?,
    resolvedAlignment: MorphMenuAlignment,
    anchorCornerRadiusDp: Dp,
    preferAbove: Boolean,
    overlapAnchor: Boolean
) {
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val sectionDividerColor = if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    val anySelected = remember(items) { items.any { it.selected } }
    val useLeadingCheckmark = leadingCheckmark || (compactIosStyle && anySelected)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        anchor = resolvedAnchor,
        anchorCornerRadiusDp = anchorCornerRadiusDp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = resolvedAlignment,
        preferAbove = preferAbove,
        overlapAnchor = overlapAnchor
    ) {
        Box(
            modifier = Modifier.widthIn(
                min = 210.dp,
                max = 228.dp
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp)
            ) {
                items.forEachIndexed { index, item ->
                    val prev = items.getOrNull(index - 1)
                    if (prev != null && !prev.destructive && item.destructive) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            thickness = 0.5.dp,
                            color = sectionDividerColor
                        )
                    }
                    IosGlassMenuRow(
                        item = item,
                        reserveCheckmarkSlot = anySelected,
                        leadingCheckmark = useLeadingCheckmark,
                        compactIosStyle = compactIosStyle,
                        isDark = isDark,
                        onClick = {
                            onSelect(item)
                            onDismissRequest()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun IosGlassMenuRow(
    item: IosPopupMenuItem,
    reserveCheckmarkSlot: Boolean,
    leadingCheckmark: Boolean,
    compactIosStyle: Boolean,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalAppColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val destructiveColor = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val accentBlue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val contentColor = if (item.destructive) destructiveColor else colors.label

    val rowHighlightColor = when {
        pressed -> if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        item.selected -> if (isDark) Color.White.copy(alpha = 0.10f) else accentBlue.copy(alpha = 0.09f)
        else -> Color.Transparent
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(CONTROL_CENTRE_ROW_SHAPE)
            .background(rowHighlightColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(
                horizontal = 14.dp,
                vertical = 8.dp
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingCheckmark) {
                Box(
                    modifier = Modifier.size(width = 20.dp, height = 18.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (item.selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = if (item.destructive) {
                                destructiveColor
                            } else if (compactIosStyle) {
                                colors.label
                            } else {
                                accentBlue
                            },
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            if (!compactIosStyle && item.icon != null) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = if (item.selected && !item.destructive) accentBlue else contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = AppTypography.subheadline.copy(
                        fontSize = 14.5.sp,
                        fontWeight = if (item.selected && !compactIosStyle) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        }
                    ),
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!compactIosStyle && !item.subtitle.isNullOrBlank()) {
                    Text(
                        text = item.subtitle,
                        style = AppTypography.caption1.copy(fontSize = 11.5.sp),
                        color = if (item.destructive) {
                            destructiveColor.copy(alpha = 0.8f)
                        } else {
                            colors.secondaryLabel
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!leadingCheckmark && (reserveCheckmarkSlot || item.selected)) {
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.size(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = accentBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
