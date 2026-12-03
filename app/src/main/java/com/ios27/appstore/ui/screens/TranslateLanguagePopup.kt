package com.ios27.appstore.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.ui.components.IosLiquidGlassMorphMenu
import com.ios27.appstore.ui.components.IosMorphMenuAnchor
import com.ios27.appstore.ui.components.MorphMenuAlignment
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import java.util.Locale

private val FAVORITE_GOLD = Color(0xFFFF9500)
private val LANG_ROW_HIGHLIGHT_SHAPE = RoundedCornerShape(16.dp)

/**
 * Compact anchored iOS 27 Control-Centre morphing Liquid Glass target-language picker
 * with pinned search pill, starred favorites section, lazy scrollable 60+ language list,
 * IME keyboard avoidance, and instant single-tap selection.
 */
@Composable
fun TranslateLanguagePopup(
    expanded: Boolean,
    selectedLangCode: String,
    favoriteLangCodes: Set<String>,
    onSelectLanguage: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismissRequest: () -> Unit,
    anchor: IosMorphMenuAnchor? = null
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val blue = Color(0xFF007AFF)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 8.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End
    ) { maxHeightDp ->
        var query by rememberSaveable { mutableStateOf("") }
        val listState = rememberLazyListState()
        LaunchedEffect(query) {
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                listState.scrollToItem(0)
            }
        }

        val allLanguages = remember { TranslationRepository.ALL_LANGUAGES }
        val filteredLanguages = remember(allLanguages, query) {
            val q = query.trim().lowercase(Locale.US)
            if (q.isEmpty()) {
                allLanguages
            } else {
                allLanguages.filter { lang ->
                    lang.name.lowercase(Locale.US).contains(q) ||
                        lang.nativeName.lowercase(Locale.US).contains(q) ||
                        lang.code.lowercase(Locale.US).contains(q)
                }
            }
        }
        val favoriteLanguages = remember(filteredLanguages, favoriteLangCodes) {
            if (favoriteLangCodes.isEmpty()) {
                emptyList()
            } else {
                filteredLanguages.filter { lang ->
                    favoriteLangCodes.any { fav -> fav.equals(lang.code, ignoreCase = true) }
                }
            }
        }
        val nonFavoriteLanguages = remember(filteredLanguages, favoriteLangCodes) {
            if (favoriteLangCodes.isEmpty()) {
                filteredLanguages
            } else {
                filteredLanguages.filterNot { lang ->
                    favoriteLangCodes.any { fav -> fav.equals(lang.code, ignoreCase = true) }
                }
            }
        }

        // Reserve space for pinned search pill + hairline divider while keeping
        // the LazyColumn in [180.dp, 230.dp] unless viewport maxHeightDp is tighter (e.g. IME open).
        val outerMaxDp = maxHeightDp.coerceAtLeast(140.dp)
        val availableListDp = (outerMaxDp - 48.dp).coerceAtLeast(86.dp)
        val listMaxDp = availableListDp.coerceAtMost(230.dp)
        val listMinDp = minOf(180.dp, listMaxDp)

        Column(
            modifier = Modifier
                .width(232.dp)
                .heightIn(max = outerMaxDp)
        ) {
            LanguageSearchPillBar(
                query = query,
                onQueryChange = { query = it },
                isDark = isDark,
                primaryText = primaryText,
                secondaryText = secondaryText,
                blue = blue,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(hairline)
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = listMinDp, max = listMaxDp),
                contentPadding = PaddingValues(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (filteredLanguages.isEmpty()) {
                    item(key = "lang-empty", contentType = "lang-empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.translate_no_matches),
                                fontSize = 13.5.sp,
                                color = secondaryText,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    if (favoriteLanguages.isNotEmpty()) {
                        item(key = "header-fav", contentType = "lang-header") {
                            LanguageSectionHeader(
                                title = stringResource(R.string.translate_favorites),
                                color = secondaryText
                            )
                        }
                        items(
                            items = favoriteLanguages,
                            key = { "fav_${it.code}" },
                            contentType = { "lang-row" }
                        ) { lang ->
                            TranslateLanguageRow(
                                language = lang,
                                isSelected = lang.code.equals(selectedLangCode, ignoreCase = true),
                                isFavorite = true,
                                isDark = isDark,
                                primaryText = primaryText,
                                secondaryText = secondaryText,
                                blue = blue,
                                onSelect = {
                                    onSelectLanguage(lang.code)
                                    onDismissRequest()
                                },
                                onToggleFavorite = { onToggleFavorite(lang.code) }
                            )
                        }
                        if (nonFavoriteLanguages.isNotEmpty()) {
                            item(key = "fav-divider", contentType = "lang-divider") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .height(0.5.dp)
                                        .background(hairline)
                                )
                            }
                        }
                    }

                    if (nonFavoriteLanguages.isNotEmpty()) {
                        item(key = "header-all", contentType = "lang-header") {
                            LanguageSectionHeader(
                                title = stringResource(R.string.translate_all_languages),
                                color = secondaryText
                            )
                        }
                        items(
                            items = nonFavoriteLanguages,
                            key = { "all_${it.code}" },
                            contentType = { "lang-row" }
                        ) { lang ->
                            TranslateLanguageRow(
                                language = lang,
                                isSelected = lang.code.equals(selectedLangCode, ignoreCase = true),
                                isFavorite = false,
                                isDark = isDark,
                                primaryText = primaryText,
                                secondaryText = secondaryText,
                                blue = blue,
                                onSelect = {
                                    onSelectLanguage(lang.code)
                                    onDismissRequest()
                                },
                                onToggleFavorite = { onToggleFavorite(lang.code) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageSearchPillBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    blue: Color,
    modifier: Modifier = Modifier
) {
    val fieldBg = if (isDark) {
        Color.White.copy(alpha = 0.12f)
    } else {
        Color(0xFF767680).copy(alpha = 0.13f)
    }
    val borderColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.06f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(CircleShape)
            .background(fieldBg)
            .border(0.5.dp, borderColor, CircleShape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = secondaryText,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.translate_search_hint),
                    color = secondaryText.copy(alpha = 0.84f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = IosFontFamily,
                    color = primaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(blue),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(secondaryText.copy(alpha = 0.30f))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.search_clear_search_cd)
                    ) { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.common_clear),
                    tint = if (isDark) Color.Black else Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
private fun LanguageSectionHeader(
    title: String,
    color: Color
) {
    Text(
        text = title,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
        color = color,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun TranslateLanguageRow(
    language: TranslateLanguage,
    isSelected: Boolean,
    isFavorite: Boolean,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    blue: Color,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowBg = when {
        pressed -> if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        isSelected -> if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(LANG_ROW_HIGHLIGHT_SHAPE)
            .background(rowBg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onSelect
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (isFavorite) {
                        stringResource(R.string.translate_remove_favorite_cd, language.name)
                    } else {
                        stringResource(R.string.translate_add_favorite_cd, language.name)
                    },
                    onClick = onToggleFavorite
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = if (isFavorite) {
                    stringResource(R.string.translate_starred)
                } else {
                    stringResource(R.string.translate_not_starred)
                },
                tint = if (isFavorite) FAVORITE_GOLD else secondaryText,
                modifier = Modifier.size(15.dp)
            )
        }

        Spacer(Modifier.width(4.dp))

        Text(
            text = "${language.name} · ${language.nativeName}",
            fontSize = 14.5.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = IosFontFamily, textDirection = TextDirection.ContentOrLtr),
            modifier = Modifier.weight(1f)
        )

        if (isSelected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.common_selected),
                tint = blue,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
