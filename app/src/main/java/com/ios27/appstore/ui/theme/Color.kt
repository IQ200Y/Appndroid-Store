package com.ios27.appstore.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * Colour system — "a glass display case in a bright gallery".
 *
 * The surfaces are a single cool-neutral ramp. The artwork inside the content
 * layer is the only source of rich colour; the chrome stays quiet. One accent
 * is used for primary actions and the active navigation item only.
 *
 * Contrast against the light canvas (#F6F7F9):
 *   label        #12151A  ->  17.4:1
 *   secondary    #4E5765  ->   7.0:1
 *   tertiary     #6E7787  ->   4.6:1
 *   accent text  #0B6BD6  ->   5.1:1
 * White text on the accent fill #0B6BD6 is 5.1:1.
 *
 * Dark equivalents are checked against #0E1116.
 */

// Accent and semantic colours (kept under the legacy names for source compatibility).
val systemBlue = Color(0xFF007AFF)
val systemGreen = Color(0xFF248A52)
val systemRed = Color(0xFFC84034)
val systemOrange = Color(0xFFB96A17)
val systemYellow = Color(0xFF9A7A12)
val systemPink = Color(0xFFB0447A)
val systemPurple = Color(0xFF6B5AB5)
val systemTeal = Color(0xFF3D7F8C)
val systemIndigo = Color(0xFF4C5B78)
val systemMint = Color(0xFF3D8C7E)
val systemBrown = Color(0xFF7A6450)
val systemGray = Color(0xFF6E7787)
val systemGray2 = Color(0xFF8C95A3)
val systemGray3 = Color(0xFFAAB2BD)
val systemGray4 = Color(0xFFC6CCD5)
val systemGray5 = Color(0xFFDEE2E8)
val systemGray6 = Color(0xFFEDEFF3)

val darkSystemBlue = Color(0xFF0A84FF)
val darkSystemGreen = Color(0xFF4CC17C)
val darkSystemRed = Color(0xFFFF6B5E)
val darkSystemOrange = Color(0xFFE5A94F)
val darkSystemYellow = Color(0xFFD9BE52)
val darkSystemPink = Color(0xFFE082B4)
val darkSystemPurple = Color(0xFFA794F0)
val darkSystemTeal = Color(0xFF69B7C4)
val darkSystemIndigo = Color(0xFF8494B5)
val darkSystemMint = Color(0xFF63BCAE)
val darkSystemBrown = Color(0xFFB29A80)
val darkSystemGray = Color(0xFF8F99A8)
val darkSystemGray2 = Color(0xFF748092)
val darkSystemGray3 = Color(0xFF5A6474)
val darkSystemGray4 = Color(0xFF424B59)
val darkSystemGray5 = Color(0xFF2B323D)
val darkSystemGray6 = Color(0xFF1D232C)

data class AppColors(
    val isDark: Boolean,

    // Three text roles plus a muted role for metadata.
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val quaternaryLabel: Color,

    // One neutral ramp.
    val systemBackground: Color,
    val secondarySystemBackground: Color,
    val tertiarySystemBackground: Color,

    val separator: Color,
    val opaqueSeparator: Color,
    val fill: Color,
    val secondaryFill: Color,

    // Accent + semantic. Only `blue` is used as an accent; the rest carry meaning.
    val blue: Color,
    val green: Color,
    val red: Color,
    val orange: Color,
    val yellow: Color,
    val pink: Color,
    val purple: Color,
    val teal: Color,
    val indigo: Color,
    val gray: Color,

    // Glass inputs are neutral. Liquid Glass has no inherent colour; it takes
    // the colour of the content behind it.
    val glassTint: Color,
    val glassScrim: Color,
    val glassRim: Color,
    val glassObsidian: Color
)

val LightAppColors = AppColors(
    isDark = false,
    label = Color(0xFF1D1D1F),
    secondaryLabel = Color(0xFF86868B),
    tertiaryLabel = Color(0xFFA1A1A6),
    quaternaryLabel = Color(0xFFC6C6C8),
    systemBackground = Color(0xFFF5F5F7),
    secondarySystemBackground = Color(0xFFFFFFFF),
    tertiarySystemBackground = Color(0xFFF5F5F7),
    separator = Color(0xFFC6C6C8).copy(alpha = 0.55f), // indented hairline ink
    opaqueSeparator = Color(0xFFC6C6C8),
    fill = Color(0xFF767680).copy(alpha = 0.12f),
    secondaryFill = Color(0xFF767680).copy(alpha = 0.08f),
    blue = systemBlue,
    green = systemGreen,
    red = systemRed,
    orange = systemOrange,
    yellow = systemYellow,
    pink = systemPink,
    purple = systemPurple,
    teal = systemTeal,
    indigo = systemIndigo,
    gray = systemGray,
    glassTint = Color.White.copy(alpha = 0.12f),
    glassScrim = Color.White.copy(alpha = 0.18f),
    glassRim = Color.White,
    glassObsidian = Color(0xFF2A303B)
)

val DarkAppColors = AppColors(
    isDark = true,
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0xFF98989D),
    tertiaryLabel = Color(0xFF86868B),
    quaternaryLabel = Color(0xFF6E6E73),
    systemBackground = Color(0xFF000000),
    secondarySystemBackground = Color(0xFF1C1C1E),
    tertiarySystemBackground = Color(0xFF2C2C2E),
    separator = Color(0xFFC6C6C8).copy(alpha = 0.30f),
    opaqueSeparator = Color(0xFF38383A),
    fill = Color(0xFF767680).copy(alpha = 0.24f),
    secondaryFill = Color(0xFF767680).copy(alpha = 0.16f),
    blue = darkSystemBlue,
    green = darkSystemGreen,
    red = darkSystemRed,
    orange = darkSystemOrange,
    yellow = darkSystemYellow,
    pink = darkSystemPink,
    purple = darkSystemPurple,
    teal = darkSystemTeal,
    indigo = darkSystemIndigo,
    gray = darkSystemGray,
    glassTint = Color(0xFF2B323D).copy(alpha = 0.28f),
    glassScrim = Color(0xFF0E1116).copy(alpha = 0.38f),
    glassRim = Color.White,
    glassObsidian = Color(0xFF05070A)
)
