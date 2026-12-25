package com.ios27.appstore.data.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.ios27.appstore.R
import java.util.Locale

enum class GlassFallbackTier {
    NONE,
    FROSTED_ONLY,
    SOLID_ONLY
}

@Immutable
data class DeviceGlassCapabilities(
    val sdkInt: Int,
    val isLowRamDevice: Boolean,
    val totalRamBytes: Long,
    val cpuCores: Int,
    val supportsAgsl: Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU,
    val supportsRenderEffectBlur: Boolean = sdkInt >= Build.VERSION_CODES.S,
    val fallbackTier: GlassFallbackTier = computeFallbackTier(
        sdkInt = sdkInt,
        isLowRamDevice = isLowRamDevice,
        totalRamBytes = totalRamBytes,
        cpuCores = cpuCores
    ),
    val reasonLabel: String = buildFallbackReasonLabel(
        sdkInt = sdkInt,
        isLowRamDevice = isLowRamDevice,
        totalRamBytes = totalRamBytes,
        cpuCores = cpuCores,
        tier = fallbackTier
    )
) {
    val isWeakOrLegacyDevice: Boolean
        get() = fallbackTier != GlassFallbackTier.NONE

    fun formatHardwareSummary(context: Context? = null): String {
        val localized = context?.let { AppLanguageManager.createLocalizedContext(it) }
        val releaseLabel = androidVersionLabel(sdkInt)
        val ramLabel = if (totalRamBytes > 0L) {
            String.format(Locale.US, "%.1f GB RAM", totalRamBytes / 1_000_000_000.0)
        } else {
            localized?.getString(R.string.glass_cap_unknown_ram) ?: "Unknown RAM"
        }
        val coresLabel = if (localized != null) {
            if (cpuCores == 1) {
                localized.getString(R.string.glass_cap_cores_one, cpuCores)
            } else {
                localized.getString(R.string.glass_cap_cores_many, cpuCores)
            }
        } else {
            if (cpuCores == 1) "1 core" else "$cpuCores cores"
        }
        return if (localized != null) {
            localized.getString(
                R.string.glass_cap_hardware_summary,
                releaseLabel,
                sdkInt,
                ramLabel,
                coresLabel
            )
        } else {
            "Android $releaseLabel (API $sdkInt) · $ramLabel · $coresLabel"
        }
    }

    companion object {
        private const val SOLID_RAM_THRESHOLD_BYTES = 2_400_000_000L
        private const val FROSTED_RAM_THRESHOLD_BYTES = 3_200_000_000L

        fun detect(context: Context): DeviceGlassCapabilities {
            val appContext = context.applicationContext
            val sdkInt = Build.VERSION.SDK_INT
            val activityManager = runCatching {
                appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            }.getOrNull()
            val isLowRamDevice = runCatching {
                activityManager?.isLowRamDevice == true
            }.getOrDefault(false)
            val totalRamBytes = runCatching {
                if (activityManager == null) {
                    0L
                } else {
                    val info = ActivityManager.MemoryInfo()
                    activityManager.getMemoryInfo(info)
                    info.totalMem.coerceAtLeast(0L)
                }
            }.getOrDefault(0L)
            val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val fallbackTier = computeFallbackTier(
                sdkInt = sdkInt,
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = totalRamBytes,
                cpuCores = cpuCores
            )
            val localized = AppLanguageManager.createLocalizedContext(context)
            return DeviceGlassCapabilities(
                sdkInt = sdkInt,
                isLowRamDevice = isLowRamDevice,
                totalRamBytes = totalRamBytes,
                cpuCores = cpuCores,
                fallbackTier = fallbackTier,
                reasonLabel = buildFallbackReasonLabel(
                    sdkInt = sdkInt,
                    isLowRamDevice = isLowRamDevice,
                    totalRamBytes = totalRamBytes,
                    cpuCores = cpuCores,
                    tier = fallbackTier,
                    context = localized
                )
            )
        }

        fun computeFallbackTier(
            sdkInt: Int,
            isLowRamDevice: Boolean,
            totalRamBytes: Long,
            cpuCores: Int
        ): GlassFallbackTier {
            if (sdkInt < Build.VERSION_CODES.S ||
                isLowRamDevice ||
                (totalRamBytes > 0L && totalRamBytes < SOLID_RAM_THRESHOLD_BYTES)
            ) {
                return GlassFallbackTier.SOLID_ONLY
            }
            if (sdkInt < Build.VERSION_CODES.TIRAMISU ||
                (totalRamBytes in SOLID_RAM_THRESHOLD_BYTES until FROSTED_RAM_THRESHOLD_BYTES) ||
                (cpuCores in 1..2)
            ) {
                return GlassFallbackTier.FROSTED_ONLY
            }
            return GlassFallbackTier.NONE
        }

        fun buildFallbackReasonLabel(
            sdkInt: Int,
            isLowRamDevice: Boolean,
            totalRamBytes: Long,
            cpuCores: Int,
            tier: GlassFallbackTier,
            context: Context? = null
        ): String {
            val localized = context?.let { AppLanguageManager.createLocalizedContext(it) }
            if (tier == GlassFallbackTier.NONE) {
                return localized?.getString(R.string.glass_cap_full_supported)
                    ?: "Full Liquid Glass supported"
            }
            val factors = buildList {
                when (tier) {
                    GlassFallbackTier.SOLID_ONLY -> {
                        if (sdkInt < Build.VERSION_CODES.S) {
                            add(localized?.getString(R.string.glass_cap_android_lt_12) ?: "Android < 12")
                        }
                        if (isLowRamDevice) {
                            add(localized?.getString(R.string.glass_cap_low_ram) ?: "Low-RAM device")
                        }
                        if (totalRamBytes in 1L until SOLID_RAM_THRESHOLD_BYTES) add("< 2.4 GB RAM")
                    }
                    GlassFallbackTier.FROSTED_ONLY -> {
                        if (sdkInt < Build.VERSION_CODES.TIRAMISU) {
                            add(localized?.getString(R.string.glass_cap_no_agsl) ?: "Android 12 (no AGSL)")
                        }
                        if (totalRamBytes in SOLID_RAM_THRESHOLD_BYTES until FROSTED_RAM_THRESHOLD_BYTES) {
                            add("< 3.2 GB RAM")
                        }
                        if (cpuCores in 1..2) {
                            val cpuText = if (localized != null) {
                                if (cpuCores == 1) {
                                    localized.getString(R.string.glass_cap_cpu_core_one, cpuCores)
                                } else {
                                    localized.getString(R.string.glass_cap_cpu_core_many, cpuCores)
                                }
                            } else {
                                "$cpuCores CPU ${if (cpuCores == 1) "core" else "cores"}"
                            }
                            add(cpuText)
                        }
                    }
                    GlassFallbackTier.NONE -> Unit
                }
            }
            val prefix = when (tier) {
                GlassFallbackTier.SOLID_ONLY ->
                    localized?.getString(R.string.glass_cap_solid_mode) ?: "Solid mode"
                GlassFallbackTier.FROSTED_ONLY ->
                    localized?.getString(R.string.glass_cap_frosted_mode) ?: "Frosted mode"
                GlassFallbackTier.NONE -> ""
            }
            return if (factors.isEmpty()) prefix else "$prefix (${factors.joinToString(" · ")})"
        }

        private fun androidVersionLabel(sdkInt: Int): String = when (sdkInt) {
            Build.VERSION_CODES.Q -> "10"
            Build.VERSION_CODES.R -> "11"
            Build.VERSION_CODES.S -> "12"
            Build.VERSION_CODES.S_V2 -> "12L"
            Build.VERSION_CODES.TIRAMISU -> "13"
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> "14"
            Build.VERSION_CODES.VANILLA_ICE_CREAM -> "15"
            36 -> "16"
            37 -> "17"
            else -> if (sdkInt == Build.VERSION.SDK_INT && !Build.VERSION.RELEASE.isNullOrBlank()) {
                Build.VERSION.RELEASE
            } else {
                sdkInt.toString()
            }
        }
    }
}

@Immutable
data class EffectiveLiquidGlassConfig(
    val storedConfig: LiquidGlassConfig = LiquidGlassConfig.Default,
    val navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    val buttonsAndPillsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val popupsAndMenusStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val controlsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val cardsAndToolbarsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val interactiveDragEnabled: Boolean = true,
    val metaballContactEnabled: Boolean = true,
    val isFallbackActive: Boolean = false,
    val fallbackReason: String? = null,
    val isBatterySaverOverrideActive: Boolean = false,
    val performanceMode: PerformanceMode = PerformanceMode.QUALITY,
    val advancedCustomizationEnabled: Boolean = false,
    val applyBarTuningToAll: Boolean = false,
    val syncedBarTuning: LiquidGlassNavBarConfig? = null,
    val customButtonsTuning: GlassSurfaceOpticalTuning? = null,
    val customPopupsTuning: GlassSurfaceOpticalTuning? = null,
    val customControlsTuning: GlassSurfaceOpticalTuning? = null,
    val customCardsTuning: GlassSurfaceOpticalTuning? = null
) {
    val effectiveSyncedBarTuning: LiquidGlassNavBarConfig?
        get() = if (advancedCustomizationEnabled && applyBarTuningToAll) syncedBarTuning else null

    fun customTuningFor(section: GlassSurfaceSection): GlassSurfaceOpticalTuning? = when (section) {
        GlassSurfaceSection.BUTTONS -> customButtonsTuning
        GlassSurfaceSection.POPUPS -> customPopupsTuning
        GlassSurfaceSection.CONTROLS -> customControlsTuning
        GlassSurfaceSection.CARDS -> customCardsTuning
    }

    fun effectiveOpticalTuningFor(section: GlassSurfaceSection): GlassSurfaceOpticalTuning? {
        if (!advancedCustomizationEnabled) return null
        customTuningFor(section)?.let { return it }
        val bar = effectiveSyncedBarTuning ?: return null
        return GlassSurfaceOpticalTuning.fromNavBar(bar)
    }
    val effectiveHazePerformanceMode: dev.chrisbanes.haze.HazePerformanceMode
        get() = when (performanceMode) {
            PerformanceMode.QUALITY -> dev.chrisbanes.haze.HazePerformanceMode.Quality
            PerformanceMode.BALANCED -> dev.chrisbanes.haze.HazePerformanceMode.Balanced
            PerformanceMode.PERFORMANCE -> dev.chrisbanes.haze.HazePerformanceMode.Performance
        }

    val allowFeedAutoplayVideos: Boolean
        get() = performanceMode == PerformanceMode.QUALITY

    val allowContinuousMarqueeAnimations: Boolean
        get() = performanceMode == PerformanceMode.QUALITY

    val allowAnimatedTabTransitions: Boolean
        get() = performanceMode != PerformanceMode.PERFORMANCE

    val isPerformanceModeOverrideActive: Boolean
        get() = performanceMode == PerformanceMode.PERFORMANCE

    val needsNavBarScreenBackdrop: Boolean
        get() = navBarConfig.styleMode != NavBarGlassStyle.SOLID

    val needsButtonsLiveBackdrop: Boolean
        get() = buttonsAndPillsStyle != GlassSurfaceStyle.SOLID

    val needsPopupsLiveBackdrop: Boolean
        get() = popupsAndMenusStyle != GlassSurfaceStyle.SOLID

    val cardsAndToolbarsBlurEnabled: Boolean
        get() = cardsAndToolbarsStyle != GlassSurfaceStyle.SOLID

    val needsScreenHazeSource: Boolean
        get() = cardsAndToolbarsBlurEnabled ||
            buttonsAndPillsStyle == GlassSurfaceStyle.FROSTED ||
            popupsAndMenusStyle == GlassSurfaceStyle.FROSTED ||
            buttonsAndPillsStyle == GlassSurfaceStyle.LIQUID_GLASS

    companion object {
        val Default = EffectiveLiquidGlassConfig()
    }
}

/**
 * Resolves the active Liquid Glass runtime configuration from stored user preferences,
 * detected device capabilities, and runtime [BatterySaverRuntimeState], preserving stored
 * preferences untouched when fallback or battery saver overrides apply.
 */
fun resolveEffectiveLiquidGlassConfig(
    stored: LiquidGlassConfig,
    navBar: LiquidGlassNavBarConfig,
    capabilities: DeviceGlassCapabilities,
    batterySaverState: BatterySaverRuntimeState = BatterySaverRuntimeState(),
    performanceMode: PerformanceMode = PerformanceMode.QUALITY
): EffectiveLiquidGlassConfig {
    val hardwareResolved = if (!stored.autoPerformanceFallback || capabilities.fallbackTier == GlassFallbackTier.NONE) {
        EffectiveLiquidGlassConfig(
            storedConfig = stored,
            navBarConfig = navBar,
            buttonsAndPillsStyle = stored.buttonsAndPillsStyle,
            popupsAndMenusStyle = stored.popupsAndMenusStyle,
            controlsStyle = stored.controlsStyle,
            cardsAndToolbarsStyle = stored.cardsAndToolbarsStyle,
            interactiveDragEnabled = stored.interactiveDragEnabled,
            metaballContactEnabled = stored.metaballContactEnabled,
            isFallbackActive = false,
            fallbackReason = null
        )
    } else {
        when (capabilities.fallbackTier) {
            GlassFallbackTier.NONE -> EffectiveLiquidGlassConfig(
                storedConfig = stored,
                navBarConfig = navBar,
                buttonsAndPillsStyle = stored.buttonsAndPillsStyle,
                popupsAndMenusStyle = stored.popupsAndMenusStyle,
                controlsStyle = stored.controlsStyle,
                cardsAndToolbarsStyle = stored.cardsAndToolbarsStyle,
                interactiveDragEnabled = stored.interactiveDragEnabled,
                metaballContactEnabled = stored.metaballContactEnabled,
                isFallbackActive = false,
                fallbackReason = null
            )

            GlassFallbackTier.FROSTED_ONLY -> {
                val downgrade: (GlassSurfaceStyle) -> GlassSurfaceStyle = { style ->
                    if (style == GlassSurfaceStyle.LIQUID_GLASS) GlassSurfaceStyle.FROSTED else style
                }
                val effectiveNavBarStyle = if (
                    navBar.styleMode == NavBarGlassStyle.LIQUID ||
                    navBar.styleMode == NavBarGlassStyle.CLEAR
                ) {
                    NavBarGlassStyle.FROSTED
                } else {
                    navBar.styleMode
                }
                EffectiveLiquidGlassConfig(
                    storedConfig = stored,
                    navBarConfig = navBar.copy(
                        styleMode = effectiveNavBarStyle,
                        chromaticAberration = false,
                        depthEffect = false,
                        glassGlow = false
                    ),
                    buttonsAndPillsStyle = downgrade(stored.buttonsAndPillsStyle),
                    popupsAndMenusStyle = downgrade(stored.popupsAndMenusStyle),
                    controlsStyle = downgrade(stored.controlsStyle),
                    cardsAndToolbarsStyle = downgrade(stored.cardsAndToolbarsStyle),
                    interactiveDragEnabled = stored.interactiveDragEnabled,
                    metaballContactEnabled = stored.metaballContactEnabled,
                    isFallbackActive = true,
                    fallbackReason = capabilities.reasonLabel
                )
            }

            GlassFallbackTier.SOLID_ONLY -> {
                EffectiveLiquidGlassConfig(
                    storedConfig = stored,
                    navBarConfig = navBar.copy(
                        styleMode = NavBarGlassStyle.SOLID,
                        chromaticAberration = false,
                        depthEffect = false,
                        glassGlow = false,
                        liquidSelection = false
                    ),
                    buttonsAndPillsStyle = GlassSurfaceStyle.SOLID,
                    popupsAndMenusStyle = GlassSurfaceStyle.SOLID,
                    controlsStyle = GlassSurfaceStyle.SOLID,
                    cardsAndToolbarsStyle = GlassSurfaceStyle.SOLID,
                    interactiveDragEnabled = stored.interactiveDragEnabled,
                    metaballContactEnabled = stored.metaballContactEnabled,
                    isFallbackActive = true,
                    fallbackReason = capabilities.reasonLabel
                )
            }
        }
    }

    fun clampCustomOptical(
        tuning: GlassSurfaceOpticalTuning?,
        isSolidForced: Boolean,
        isFrostedForced: Boolean
    ): GlassSurfaceOpticalTuning? {
        if (tuning == null) return null
        if (isSolidForced) {
            return tuning.copy(
                blurRadiusDp = 0f,
                refractionHeightDp = 0f,
                refractionAmountDp = 0f,
                glassGlow = false,
                chromaticAberration = false,
                depthEffect = false,
                vibrancy = false
            )
        }
        var clamped = tuning
        if (performanceMode == PerformanceMode.BALANCED) {
            clamped = clamped.copy(
                blurRadiusDp = clamped.blurRadiusDp.coerceAtMost(18f),
                refractionHeightDp = clamped.refractionHeightDp.coerceAtMost(24f),
                refractionAmountDp = clamped.refractionAmountDp.coerceAtMost(32f)
            )
        }
        if (isFrostedForced) {
            clamped = clamped.copy(
                refractionHeightDp = 0f,
                refractionAmountDp = 0f,
                chromaticAberration = false,
                depthEffect = false,
                glassGlow = false
            )
        }
        return clamped
    }

    fun attachOpticalTunings(
        base: EffectiveLiquidGlassConfig,
        isSolidForced: Boolean,
        isFrostedForced: Boolean
    ): EffectiveLiquidGlassConfig = base.copy(
        advancedCustomizationEnabled = stored.advancedCustomizationEnabled,
        applyBarTuningToAll = stored.applyBarTuningToAll,
        syncedBarTuning = if (stored.advancedCustomizationEnabled && stored.applyBarTuningToAll) {
            base.navBarConfig
        } else {
            null
        },
        customButtonsTuning = clampCustomOptical(stored.customButtonsTuning, isSolidForced, isFrostedForced),
        customPopupsTuning = clampCustomOptical(stored.customPopupsTuning, isSolidForced, isFrostedForced),
        customControlsTuning = clampCustomOptical(stored.customControlsTuning, isSolidForced, isFrostedForced),
        customCardsTuning = clampCustomOptical(stored.customCardsTuning, isSolidForced, isFrostedForced)
    )

    val hardwareSolidForced = stored.autoPerformanceFallback &&
        capabilities.fallbackTier == GlassFallbackTier.SOLID_ONLY
    val hardwareFrostedForced = stored.autoPerformanceFallback &&
        capabilities.fallbackTier == GlassFallbackTier.FROSTED_ONLY

    val disableBlur = batterySaverState.shouldDisableLiquidGlassBlur
    val disableDroplet = batterySaverState.shouldDisableDropletAndChromaticEffects
    var adjusted = hardwareResolved.copy(performanceMode = performanceMode)

    if (performanceMode == PerformanceMode.PERFORMANCE) {
        val perfAdjusted = adjusted.copy(
            navBarConfig = adjusted.navBarConfig.copy(
                styleMode = NavBarGlassStyle.SOLID,
                blurRadiusDp = 0f,
                refractionHeightDp = 0f,
                refractionAmountDp = 0f,
                glassGlow = false,
                chromaticAberration = false,
                depthEffect = false,
                vibrancy = false,
                liquidSelection = false
            ),
            buttonsAndPillsStyle = GlassSurfaceStyle.SOLID,
            popupsAndMenusStyle = GlassSurfaceStyle.SOLID,
            controlsStyle = GlassSurfaceStyle.SOLID,
            cardsAndToolbarsStyle = GlassSurfaceStyle.SOLID,
            interactiveDragEnabled = false,
            metaballContactEnabled = false
        )
        return attachOpticalTunings(perfAdjusted, isSolidForced = true, isFrostedForced = false)
    }

    if (!disableBlur && !disableDroplet) {
        return attachOpticalTunings(
            adjusted,
            isSolidForced = hardwareSolidForced,
            isFrostedForced = hardwareFrostedForced
        )
    }
    if (disableDroplet) {
        val downgradeRefraction: (GlassSurfaceStyle) -> GlassSurfaceStyle = { style ->
            if (style == GlassSurfaceStyle.LIQUID_GLASS) GlassSurfaceStyle.FROSTED else style
        }
        val safeNavStyle = if (
            adjusted.navBarConfig.styleMode == NavBarGlassStyle.LIQUID ||
            adjusted.navBarConfig.styleMode == NavBarGlassStyle.CLEAR
        ) {
            NavBarGlassStyle.FROSTED
        } else {
            adjusted.navBarConfig.styleMode
        }
        adjusted = adjusted.copy(
            navBarConfig = adjusted.navBarConfig.copy(
                styleMode = safeNavStyle,
                chromaticAberration = false,
                depthEffect = false,
                glassGlow = false,
                liquidSelection = false
            ),
            buttonsAndPillsStyle = downgradeRefraction(adjusted.buttonsAndPillsStyle),
            popupsAndMenusStyle = downgradeRefraction(adjusted.popupsAndMenusStyle),
            controlsStyle = downgradeRefraction(adjusted.controlsStyle),
            cardsAndToolbarsStyle = downgradeRefraction(adjusted.cardsAndToolbarsStyle),
            interactiveDragEnabled = false,
            metaballContactEnabled = false,
            isBatterySaverOverrideActive = true
        )
    }

    if (disableBlur) {
        adjusted = adjusted.copy(
            navBarConfig = adjusted.navBarConfig.copy(
                styleMode = NavBarGlassStyle.SOLID,
                blurRadiusDp = 0f,
                refractionHeightDp = 0f,
                refractionAmountDp = 0f,
                glassGlow = false,
                chromaticAberration = false,
                depthEffect = false,
                vibrancy = false,
                liquidSelection = false
            ),
            buttonsAndPillsStyle = GlassSurfaceStyle.SOLID,
            popupsAndMenusStyle = GlassSurfaceStyle.SOLID,
            controlsStyle = GlassSurfaceStyle.SOLID,
            cardsAndToolbarsStyle = GlassSurfaceStyle.SOLID,
            isBatterySaverOverrideActive = true
        )
    }

    return attachOpticalTunings(
        adjusted,
        isSolidForced = hardwareSolidForced || disableBlur,
        isFrostedForced = hardwareFrostedForced || disableDroplet
    )
}
