package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.AppTypography

@Composable
fun SectionHeader(title: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = AppTypography.title2,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!actionLabel.isNullOrBlank()) {
            Text(
                text = actionLabel,
                style = AppTypography.subheadline,
                fontWeight = FontWeight.SemiBold,
                color = ComponentTokens.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .pressScale()
                    .clickable { onAction() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/** Play returns uppercase enum-style categories; render them as plain language. */
fun displayCategory(name: String): String = name
    .lowercase()
    .replace('_', ' ')
    .split(' ')
    .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
    .replace("And ", "& ")

@Composable
fun CategoryPills(categories: List<String>, selected: String, onSelect: (String) -> Unit) {
    if (categories.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = categories,
            key = { it },
            contentType = { "category-pill" }
        ) { category ->
            val isSelected = category == selected
            val background = if (isSelected) {
                Modifier
                    .background(ComponentTokens.Accent, RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
            } else {
                // Cheap frosted look for a high-frequency scrolling row: a
                // translucent tint + specular hairline, no per-pixel blur, so
                // the category strip stays locked at 120fps.
                Modifier
                    .background(Color.White.copy(alpha = 0.20f), RoundedCornerShape(17.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(17.dp))
            }
            Box(
                modifier = background
                    .height(34.dp)
                    .pressScale()
                    .clickable { onSelect(category) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = displayCategory(category),
                    style = AppTypography.subheadline,
                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
