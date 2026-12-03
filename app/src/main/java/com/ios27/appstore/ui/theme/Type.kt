package com.ios27.appstore.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Typography modelled on the iOS text style hierarchy (SF Pro + SF Arabic metrics).
 *
 * Font family: uses [IosFontFamily] (composite variable SF Pro + SF Arabic + system
 * sans-serif fallback on API 29+, [FontFamily.SansSerif] on API < 29 and JVM tests).
 * All sizes, weights, tracking and leading below follow SF Pro's published metrics.
 *
 * Tabular figures: `TextStyle.fontFeatureSettings` is public (since Compose 1.0,
 * no opt-in), so [AppTypographyBundle.tabularFigures] applies the OpenType
 * `tnum` feature. Use that style for metrics, counters and chart labels.
 */

val AppFontFamily: FontFamily = IosFontFamily

val AppTypography = AppTypographyBundle()

/** Alias so callers can use `Typography.largeTitle` within the theme package. */
val Typography get() = AppTypography

class AppTypographyBundle internal constructor() {
    val largeTitle = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 41.sp,
        letterSpacing = (-0.4).sp
    )

    val title1 = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    )

    val title2 = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp
    )

    val title3 = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.4).sp
    )

    val headline = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.4).sp
    )

    val body = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.em
    )

    val callout = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.em
    )

    val subheadline = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.em
    )

    val footnote = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.em
    )

    val caption1 = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.0.em
    )

    val caption2 = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.0.em
    )

    /** Compact tabular figures for metrics bars, counters and chart labels. */
    val tabularFigures = body.copy(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    )

    /** Editorial label: "App of the day", "Top charts", ... */
    val sectionHeader = caption1.copy(
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.01.em
    )

    /** Editorial eyebrow tag on large Today hero cards. */
    val eyebrow = TextStyle(
        fontFamily = AppFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        letterSpacing = 1.2.sp
    )
}
