package com.ios27.appstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.settings.AutoUpdateScope
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale

private enum class AutoUpdateAppFilter {
    ALL,
    APPS,
    GAMES,
    SELECTED
}

private val AUTO_UPDATE_ICON_SHAPE = RoundedCornerShape(percent = 22)

@Composable
internal fun AutoUpdateAppsSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scope: AutoUpdateScope,
    selectedPackages: Set<String>,
    onSetScope: (AutoUpdateScope) -> Unit,
    onTogglePackage: (String) -> Unit,
    onSetSelectedPackages: (Set<String>) -> Unit,
    listState: LazyListState
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val installedApps by InstalledAppsRepository.installedApps.collectAsState()
    val ignoredPackages by IgnoredUpdatesManager.ignoredPackages.collectAsState()

    LaunchedEffect(Unit) {
        InstalledAppsRepository.ensureStarted(context)
        IgnoredUpdatesManager.init(context)
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(AutoUpdateAppFilter.ALL) }

    val selectableApps = remember(installedApps, context.packageName) {
        installedApps
            .filter { it.packageName != context.packageName }
            .sortedBy { it.appName.lowercase(Locale.ROOT) }
    }
    val selectedInstalledCount = remember(selectableApps, selectedPackages) {
        selectableApps.count { it.packageName in selectedPackages }
    }
    val filteredApps = remember(selectableApps, searchQuery, activeFilter, selectedPackages) {
        val query = searchQuery.trim()
        selectableApps.filter { app ->
            val matchesFilter = when (activeFilter) {
                AutoUpdateAppFilter.ALL -> true
                AutoUpdateAppFilter.APPS -> !app.isGame
                AutoUpdateAppFilter.GAMES -> app.isGame
                AutoUpdateAppFilter.SELECTED -> app.packageName in selectedPackages
            }
            if (!matchesFilter) return@filter false
            if (query.isEmpty()) return@filter true
            app.appName.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
        }
    }

    val scopeLabels = listOf(
        stringResource(R.string.settings_auto_update_scope_all),
        stringResource(R.string.settings_auto_update_scope_selected)
    )
    val filterLabels = listOf(
        stringResource(R.string.installed_filter_all),
        stringResource(R.string.installed_filter_apps),
        stringResource(R.string.installed_filter_games),
        stringResource(R.string.settings_auto_update_filter_selected)
    )

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 10.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding + 24.dp
        )
    ) {
        item(key = "auto-update-scope-selector", contentType = "scope-selector") {
            IosLiquidGlassSegmentedControl(
                items = scopeLabels,
                selectedIndex = if (scope == AutoUpdateScope.ALL_APPS) 0 else 1,
                onSelectIndex = { idx ->
                    onSetScope(
                        if (idx == 0) AutoUpdateScope.ALL_APPS else AutoUpdateScope.SELECTED_APPS
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
        }

        if (scope == AutoUpdateScope.ALL_APPS) {
            item(key = "auto-update-all-card", contentType = "info-card") {
                IosSettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(IosGreen.copy(alpha = if (isDark) 0.18f else 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = IosGreen,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.settings_auto_update_scope_all),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_auto_update_all_desc),
                            color = mutedColor,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            item(key = "auto-update-search-bar", contentType = "search-bar") {
                val fieldBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA).copy(alpha = 0.72f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(fieldBg)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = mutedColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.installed_search_hint),
                                color = mutedColor,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.5.sp
                            ),
                            cursorBrush = SolidColor(IosBlue),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(mutedColor.copy(alpha = 0.22f))
                                .clickable(role = Role.Button) { searchQuery = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.common_clear),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            item(key = "auto-update-filter-bar", contentType = "filter-bar") {
                IosLiquidGlassSegmentedControl(
                    items = filterLabels,
                    selectedIndex = activeFilter.ordinal,
                    onSelectIndex = { idx ->
                        activeFilter = AutoUpdateAppFilter.entries.getOrElse(idx) { AutoUpdateAppFilter.ALL }
                    },
                    height = 34.dp,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
            }

            item(key = "auto-update-bulk-header", contentType = "bulk-header") {
                val pillBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA).copy(alpha = 0.85f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_auto_update_selected_count_fmt,
                            selectedInstalledCount
                        ),
                        color = mutedColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (filteredApps.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .clickable(role = Role.Button) {
                                        val next = selectedPackages + filteredApps.map { it.packageName }
                                        onSetSelectedPackages(next)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_auto_update_select_all),
                                    color = IosBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (selectedPackages.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .clickable(role = Role.Button) {
                                        if (activeFilter == AutoUpdateAppFilter.ALL && searchQuery.isBlank()) {
                                            onSetSelectedPackages(emptySet())
                                        } else {
                                            val next = selectedPackages - filteredApps.map { it.packageName }.toSet()
                                            onSetSelectedPackages(next)
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_auto_update_clear_all),
                                    color = IosRed,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (filteredApps.isEmpty()) {
                item(key = "auto-update-empty", contentType = "empty-state") {
                    IosSettingsCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.settings_auto_update_none_selected),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.settings_auto_update_none_selected_desc),
                                color = mutedColor,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = filteredApps,
                    key = { _, item -> item.packageName },
                    contentType = { _, _ -> "auto-update-app-row" }
                ) { index, item ->
                    val isSelected = item.packageName in selectedPackages
                    val isIgnored = item.packageName in ignoredPackages

                    IosGroupedCardRow(
                        index = index,
                        totalCount = filteredApps.size,
                        dividerStartPadding = 72.dp
                    ) {
                        AutoUpdateSelectableAppRow(
                            item = item,
                            checked = isSelected,
                            isIgnored = isIgnored,
                            onToggle = { onTogglePackage(item.packageName) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoUpdateSelectableAppRow(
    item: InstalledAppItem,
    checked: Boolean,
    isIgnored: Boolean,
    onToggle: () -> Unit
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val warningColor = if (LocalAppColors.current.isDark) Color(0xFFFFB340) else Color(0xFFB25E00)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { clip = false }
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AutoUpdateAppIcon(
            packageName = item.packageName,
            name = item.appName,
            size = 44.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.appName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(textDirection = TextDirection.ContentOrLtr)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (item.versionName.isNotBlank()) "v${item.versionName}" else item.packageName,
                color = mutedColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFeatureSettings = "tnum",
                    textDirection = TextDirection.Ltr
                )
            )
            if (isIgnored) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.settings_auto_update_ignored_hint),
                    color = warningColor,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = { onToggle() }
        )
    }
}

@Composable
private fun AutoUpdateAppIcon(
    packageName: String,
    name: String,
    size: Dp
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val iosIconShape = remember(size) { RoundedCornerShape(size * 0.225f) }
    var resolvedIcon by remember(packageName) {
        mutableStateOf(InstalledAppIconLoader.peekCached(packageName))
    }

    LaunchedEffect(packageName) {
        if (resolvedIcon == null) {
            resolvedIcon = InstalledAppIconLoader.load(context, packageName)
        }
    }

    val resolved = resolvedIcon
    if (resolved == null) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(iosIconShape)
                .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA))
        )
    } else if (resolved.isFullBleed) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(iosIconShape)
                .iosLiquidGlassIconRim(
                    shape = iosIconShape,
                    isDarkTheme = isDark,
                    strokeWidth = 0.85.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = resolved.imageBitmap,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(iosIconShape)
                .background(if (isDark) Color(0xFF1C1C1E) else Color.White)
                .iosLiquidGlassIconRim(
                    shape = iosIconShape,
                    isDarkTheme = isDark,
                    strokeWidth = 0.85.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = resolved.imageBitmap,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
    }
}
