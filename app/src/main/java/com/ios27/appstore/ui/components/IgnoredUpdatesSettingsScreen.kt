package com.ios27.appstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.IgnoredUpdateEntry
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.ui.theme.LocalAppColors

/**
 * Settings sub-page listing apps excluded from Available Updates & Auto-Updates,
 * compatible with both Phone expandable sheets and Tablet form sheets.
 */
@Composable
internal fun IgnoredUpdatesSettingsScreen(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark
    val entries by IgnoredUpdatesManager.entries.collectAsState()

    LaunchedEffect(Unit) {
        IgnoredUpdatesManager.init(context)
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
        if (entries.isEmpty()) {
            item(key = "ignored-updates-empty") {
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
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.ignored_updates_empty_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.ignored_updates_empty_subtitle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            itemsIndexed(
                items = entries,
                key = { _, item -> item.packageName }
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
    }
}

@Composable
internal fun IgnoredUpdateAppRow(
    entry: IgnoredUpdateEntry,
    onRestore: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isDark = LocalAppColors.current.isDark

    var localIcon by remember(entry.packageName) {
        mutableStateOf<ImageBitmap?>(InstalledAppsRepository.peekCachedIcon(entry.packageName))
    }
    LaunchedEffect(entry.packageName) {
        if (localIcon == null) {
            localIcon = InstalledAppsRepository.loadAppIcon(context, entry.packageName)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val iconShape = RoundedCornerShape(11.dp)
        if (localIcon != null) {
            Image(
                bitmap = localIcon!!,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                modifier = Modifier
                    .size(46.dp)
                    .clip(iconShape)
            )
        } else {
            SquircleAppIcon(
                url = entry.iconUrl,
                name = entry.title,
                size = 46.dp
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = entry.packageName,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .widthIn(min = 74.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7))
                .pressScale(0.95f)
                .clickable(role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRestore()
                }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.ignored_updates_restore),
                color = IosBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
