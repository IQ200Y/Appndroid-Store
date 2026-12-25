package com.ios27.appstore.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.ios27.appstore.data.settings.EffectiveLiquidGlassConfig
import com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning
import com.ios27.appstore.data.settings.GlassSurfaceSection
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassConfig
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig

enum class GlassSurfaceRole {
    /** Exact 1:1 nav-bar optical parity (Back, Share, Today droplets, Search pill, etc.). */
    BUTTON_OR_PILL,

    /** Full optical sync + gentle readability tint floor so popup/menu text stays legible. */
    POPUP_MENU,

    /** Full optical sync + tighter lens clamp for small switch thumbs, sliders, and segments. */
    CONTROL_SWITCH,

    /** Tier-2 ONLY: blur + tint + edgeHighlight (strictly ZERO AGSL lens refraction!). */
    CARD_OR_TOOLBAR
}

fun GlassSurfaceRole.toSection(): GlassSurfaceSection = when (this) {
    GlassSurfaceRole.BUTTON_OR_PILL -> GlassSurfaceSection.BUTTONS
    GlassSurfaceRole.POPUP_MENU -> GlassSurfaceSection.POPUPS
    GlassSurfaceRole.CONTROL_SWITCH -> GlassSurfaceSection.CONTROLS
    GlassSurfaceRole.CARD_OR_TOOLBAR -> GlassSurfaceSection.CARDS
}

fun defaultSeedOpticalTuning(section: GlassSurfaceSection): GlassSurfaceOpticalTuning = when (section) {
    GlassSurfaceSection.BUTTONS -> GlassSurfaceOpticalTuning(
        blurRadiusDp = 5f,
        refractionHeightDp = 14f,
        refractionAmountDp = 26f,
        tintOpacity = 0.24f,
        glassGlow = true,
        edgeHighlight = true,
        chromaticAberration = true,
        depthEffect = true,
        vibrancy = true,
        shadowEnabled = true
    )
    GlassSurfaceSection.POPUPS -> GlassSurfaceOpticalTuning(
        blurRadiusDp = 14f,
        refractionHeightDp = 14f,
        refractionAmountDp = 22f,
        tintOpacity = 0.36f,
        glassGlow = true,
        edgeHighlight = true,
        chromaticAberration = true,
        depthEffect = true,
        vibrancy = true,
        shadowEnabled = true
    )
    GlassSurfaceSection.CONTROLS -> GlassSurfaceOpticalTuning(
        blurRadiusDp = 6f,
        refractionHeightDp = 12f,
        refractionAmountDp = 20f,
        tintOpacity = 0.24f,
        glassGlow = true,
        edgeHighlight = true,
        chromaticAberration = true,
        depthEffect = true,
        vibrancy = true,
        shadowEnabled = true
    )
    GlassSurfaceSection.CARDS -> GlassSurfaceOpticalTuning(
        blurRadiusDp = 16f,
        refractionHeightDp = 0f,
        refractionAmountDp = 0f,
        tintOpacity = 0.34f,
        glassGlow = false,
        edgeHighlight = true,
        chromaticAberration = false,
        depthEffect = false,
        vibrancy = true,
        shadowEnabled = false
    )
}

@Immutable
data class ResolvedGlassSurfaceTuning(
    val surfaceColor: Color,
    val blurRadiusDp: Float,
    val refractionHeightDp: Float,
    val refractionAmountDp: Float,
    val vibrancy: Boolean,
    val depthEffect: Boolean,
    val chromaticAberration: Boolean,
    val edgeHighlight: Boolean,
    val glassGlow: Boolean,
    val shadowEnabled: Boolean,
    val role: GlassSurfaceRole,
    val isDark: Boolean = false
) {
    val dropShadow: Boolean get() = shadowEnabled
    val topSheen: Boolean get() = glassGlow
    val highlightAlpha: Float get() = if (edgeHighlight) (if (isDark) 0.72f else 0.90f) else 0f
    val shadowColor: Color get() = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)
    val agslRefractionScale: Float
        get() = if (refractionAmountDp <= 0f || refractionHeightDp <= 0f) {
            0f
        } else {
            (refractionAmountDp / 24f).coerceIn(0f, 1.5f)
        }
    val agslCaScale: Float get() = if (chromaticAberration && agslRefractionScale > 0f) 1f else 0f
    val agslRimScale: Float get() = if (edgeHighlight) 1f else 0f
    val agslShadowScale: Float get() = if (shadowEnabled) 1f else 0f
    val agslSheenScale: Float get() = if (glassGlow) 1f else 0f

    /**
     * Safely clamps pixel lens refraction strictly to [minDimensionPx] so small circular buttons,
     * switches, and sliders never fold opposite bevels at the centerline.
     * Returns `(0f, 0f)` when lens refraction is disabled or below the `0.75px` threshold.
     */
    fun clampLensForSize(minDimensionPx: Float, density: Float): Pair<Float, Float> {
        if (refractionHeightDp <= 0f || refractionAmountDp <= 0f || minDimensionPx <= 0f || density <= 0f) {
            return 0f to 0f
        }
        val refHPx = refractionHeightDp * density
        val refAPx = refractionAmountDp * density
        val isCompactControl = role == GlassSurfaceRole.CONTROL_SWITCH || minDimensionPx < 32f * density
        val maxHFraction = if (isCompactControl) 0.26f else 0.30f
        val maxAFraction = if (isCompactControl) 0.36f else 0.42f
        val safeH = refHPx.coerceAtMost(minDimensionPx * maxHFraction)
        val safeA = refAPx.coerceAtMost(minDimensionPx * maxAFraction)
        return if (safeH >= 0.75f && safeA >= 0.75f) safeH to safeA else 0f to 0f
    }
}

private fun lerpFloatTuning(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/**
 * Resolves optical parameters into per-role surface tuning with 1:1 nav-bar tint/blur parity,
 * popup readability floors, and strict zero-lens guarantees for `SOLID`, `FROSTED`, and
 * `CARD_OR_TOOLBAR`.
 */
fun resolveSurfaceTuning(
    optical: GlassSurfaceOpticalTuning,
    sectionStyle: GlassSurfaceStyle,
    role: GlassSurfaceRole,
    isDark: Boolean
): ResolvedGlassSurfaceTuning {
    val rawTint = optical.tintOpacity.coerceIn(0f, 1f)

    val surfaceColor: Color = if (sectionStyle == GlassSurfaceStyle.SOLID) {
        if (isDark) {
            lerp(Color(0xFF1C1C1E), Color(0xFF2C2C2E), rawTint)
        } else {
            lerp(Color(0xFFE9E9EE), Color(0xFFF2F2F7), rawTint)
        }
    } else {
        val effectiveAlpha = when (sectionStyle) {
            GlassSurfaceStyle.FROSTED -> when (role) {
                GlassSurfaceRole.POPUP_MENU ->
                    lerpFloatTuning(if (isDark) 0.56f else 0.68f, 0.94f, rawTint)
                GlassSurfaceRole.BUTTON_OR_PILL,
                GlassSurfaceRole.CONTROL_SWITCH,
                GlassSurfaceRole.CARD_OR_TOOLBAR ->
                    rawTint.coerceAtLeast(0.42f)
            }
            GlassSurfaceStyle.LIQUID_GLASS -> when (role) {
                GlassSurfaceRole.BUTTON_OR_PILL,
                GlassSurfaceRole.CONTROL_SWITCH -> rawTint
                GlassSurfaceRole.POPUP_MENU ->
                    lerpFloatTuning(if (isDark) 0.30f else 0.42f, 0.94f, rawTint)
                GlassSurfaceRole.CARD_OR_TOOLBAR ->
                    rawTint.coerceIn(0.08f, 0.90f)
            }
            GlassSurfaceStyle.SOLID -> 1f
        }
        if (isDark) {
            val base = lerp(Color(0xFF48484C), Color(0xFF1C1C1E), effectiveAlpha)
            base.copy(alpha = (effectiveAlpha * 0.92f).coerceIn(0f, 0.94f))
        } else {
            Color.White.copy(alpha = (effectiveAlpha * 0.94f).coerceIn(0f, 0.94f))
        }
    }

    val blurRadiusDp = when (sectionStyle) {
        GlassSurfaceStyle.SOLID -> 0f
        GlassSurfaceStyle.FROSTED -> maxOf(optical.blurRadiusDp, 16f).coerceIn(16f, 32f)
        GlassSurfaceStyle.LIQUID_GLASS -> when (role) {
            GlassSurfaceRole.CARD_OR_TOOLBAR -> optical.blurRadiusDp.coerceIn(0f, 28f)
            else -> optical.blurRadiusDp.coerceIn(0f, 32f)
        }
    }

    val allowLens = sectionStyle == GlassSurfaceStyle.LIQUID_GLASS && role != GlassSurfaceRole.CARD_OR_TOOLBAR
    val refractionHeightDp = if (allowLens) optical.refractionHeightDp.coerceIn(0f, 48f) else 0f
    val refractionAmountDp = if (allowLens) optical.refractionAmountDp.coerceIn(0f, 64f) else 0f

    return ResolvedGlassSurfaceTuning(
        surfaceColor = surfaceColor,
        blurRadiusDp = blurRadiusDp,
        refractionHeightDp = refractionHeightDp,
        refractionAmountDp = refractionAmountDp,
        vibrancy = optical.vibrancy && sectionStyle != GlassSurfaceStyle.SOLID,
        depthEffect = optical.depthEffect && allowLens,
        chromaticAberration = optical.chromaticAberration && allowLens,
        edgeHighlight = optical.edgeHighlight,
        glassGlow = optical.glassGlow && sectionStyle != GlassSurfaceStyle.SOLID,
        shadowEnabled = optical.shadowEnabled,
        role = role,
        isDark = isDark
    )
}

fun resolveSyncedSurfaceTuning(
    bar: LiquidGlassNavBarConfig,
    sectionStyle: GlassSurfaceStyle,
    role: GlassSurfaceRole,
    isDark: Boolean
): ResolvedGlassSurfaceTuning = resolveSurfaceTuning(
    optical = GlassSurfaceOpticalTuning.fromNavBar(bar),
    sectionStyle = sectionStyle,
    role = role,
    isDark = isDark
)

fun resolveRoleSurfaceTuning(
    glassConfig: LiquidGlassConfig,
    sectionStyle: GlassSurfaceStyle,
    role: GlassSurfaceRole,
    isDark: Boolean
): ResolvedGlassSurfaceTuning? =
    glassConfig.effectiveOpticalTuningFor(role.toSection())?.let { optical ->
        resolveSurfaceTuning(optical, sectionStyle, role, isDark)
    }

fun resolveRoleSurfaceTuning(
    glassConfig: EffectiveLiquidGlassConfig,
    sectionStyle: GlassSurfaceStyle,
    role: GlassSurfaceRole,
    isDark: Boolean
): ResolvedGlassSurfaceTuning? =
    glassConfig.effectiveOpticalTuningFor(role.toSection())?.let { optical ->
        resolveSurfaceTuning(optical, sectionStyle, role, isDark)
    }
