package com.ios27.appstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.ui.shaders.frostedGlass
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Full-screen search experience: a floating glass search field (auto-focused,
 * pinned above the keyboard), instant category chips and live local filtering
 * that supplements the caller's [results].
 */
@Composable
fun SearchOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<AppInfo>,
    onDismiss: () -> Unit,
    onAppClick: (AppInfo) -> Unit,
    categories: List<String>,
    isActive: Boolean = true
) {
    var selectedCategory by rememberSaveable { mutableStateOf("") }
    val isDark = LocalAppColors.current.isDark
    val searchTint = if (isDark) Color.White.copy(alpha = 0.12f)
                     else Color(0xFF767680).copy(alpha = 0.12f)
    val fieldContentColor = if (isDark) Color.White else Color(0xFF1C1C1E)
    val placeholderColor = if (isDark) Color.White.copy(alpha = 0.85f)
                           else Color(0xFF3C3C43)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var wasActive by remember { mutableStateOf(false) }
    LaunchedEffect(isActive) {
        if (isActive) {
            wasActive = true
            focusRequester.requestFocus()
            keyboardController?.show()
        } else if (wasActive) {
            wasActive = false
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val filtered = remember(query, results, selectedCategory) {
        val q = query.trim()
        results.filter { app ->
            val matchesQuery = q.isBlank() ||
                app.name.contains(q, true) ||
                app.packageName.contains(q, true) ||
                app.developer.contains(q, true) ||
                app.summary.contains(q, true) ||
                app.category.contains(q, true)
            val matchesCategory = selectedCategory.isBlank() ||
                app.category.equals(selectedCategory, true)
            matchesQuery && matchesCategory
        }
    }

    val searchHaze = rememberHazeState()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hairline = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) Color(0xFF000000) else Color(0xFFF5F5F7))
            .then(if (isActive) Modifier.imePadding() else Modifier)
            .clickable(enabled = isActive, interactionSource = null, indication = null) { onDismiss() }
    ) {
        // Full-bleed scrolling results recorded into searchHaze so rows visibly
        // blur behind the pinned search header and system status bar.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isActive && LocalLiquidGlassConfig.current.cardsAndToolbarsBlurEnabled) {
                        Modifier.hazeSource(searchHaze)
                    } else {
                        Modifier
                    }
                )
                .clickable(enabled = isActive, interactionSource = null, indication = null) {},
            contentPadding = PaddingValues(top = statusBarTop + 76.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            if (categories.isNotEmpty()) {
                item(key = "search-categories", contentType = "search-categories") {
                    CategoryPills(
                        categories = categories,
                        selected = selectedCategory,
                        onSelect = { selectedCategory = if (it == selectedCategory) "" else it }
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
            items(
                items = filtered,
                key = { it.packageName },
                contentType = { "search-result-row" }
            ) { app ->
                SearchResultRow(app = app, onClick = { onAppClick(app) })
            }
        }

        // Haze 24.dp translucent header covering the status bar and blurring
        // live search results scrolling underneath.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .frostedGlass(
                    cornerRadius = 0.dp,
                    tint = if (isDark) Color(0xFF1C1C1E).copy(alpha = 0.72f)
                           else Color.White.copy(alpha = 0.72f),
                    blurRadius = 24.dp,
                    rimIntensity = 0f,
                    hazeStateOverride = searchHaze
                )
                .drawBehind {
                    drawLine(
                        color = hairline,
                        start = androidx.compose.ui.geometry.Offset(0f, size.height),
                        end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                        strokeWidth = 0.5.dp.toPx()
                    )
                }
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clickable(interactionSource = null, indication = null) {},
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                // Crisp light-gray pill — no dimmed overlay behind it.
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(22.dp))
                        .background(searchTint)
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchGlyph(Modifier.size(18.dp), fieldContentColor)
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                        singleLine = true,
                        cursorBrush = SolidColor(ComponentTokens.Accent),
                        textStyle = TextStyle(
                            fontFamily = IosFontFamily,
                            color = fieldContentColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_apps_and_games_hint),
                                    color = placeholderColor,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            inner()
                        }
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.action_cancel),
                color = ComponentTokens.Accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .pressScale()
                    .clickable { onDismiss() }
                    .padding(horizontal = 6.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun SearchResultRow(app: AppInfo, onClick: () -> Unit) {
    val isDark = LocalAppColors.current.isDark
    val rowBackground = if (isDark) Color(0xFF1C1C1E) else Color.White
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .clickable { onClick() }
            .pressScale()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .appleRowDivider(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SquircleAppIcon(url = app.iconUrl, name = app.name, size = 56.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.name,
                color = MaterialTheme.colorScheme.onSurface,
                style = AppTypography.subheadline,
                maxLines = 2
            )
            Text(
                text = app.summary.ifBlank { app.developer },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = AppTypography.footnote,
                maxLines = 1
            )
            val hasPendingUpdate = rememberAppHasPendingUpdate(app)
            val originWarning = rememberAppOriginWarning(
                packageName = app.packageName,
                isUpdateAvailable = hasPendingUpdate
            )
            AppOriginWarningText(
                warning = originWarning,
                maxLines = 2,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        GetButton(app = app)
    }
}
