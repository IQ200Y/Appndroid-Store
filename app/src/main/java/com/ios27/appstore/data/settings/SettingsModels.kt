package com.ios27.appstore.data.settings

import androidx.compose.runtime.Immutable
import com.ios27.appstore.data.model.AppInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class ThemeMode {
    LIGHT,
    DARK
}

enum class NavBarGlassStyle(val displayName: String) {
    LIQUID("Liquid"),
    FROSTED("Frosted"),
    CLEAR("Clear"),
    SOLID("Solid")
}

enum class NavBarPosition {
    AUTO,
    TOP,
    BOTTOM,
    SIDE
}

enum class SideNavBarEdge {
    LEFT,
    RIGHT
}

enum class FoldInnerLayoutMode {
    DUAL_TAB,
    SINGLE_TAB
}

enum class FoldDualTabDetailMode {
    SAME_HALF,
    OPPOSITE_HALF,
    FULL_SCREEN
}

enum class NavBarDisplayMode {
    AUTO,
    ICONS_AND_LABELS,
    ICONS_ONLY,
    LABELS_ONLY
}

enum class GlassSurfaceStyle(val displayName: String, val description: String) {
    LIQUID_GLASS("Liquid Glass", "Live refractive lens blur, specular rim & chromatic dispersion"),
    FROSTED("Frosted", "Lightweight translucent blur without edge refraction"),
    SOLID("Solid", "Opaque surface with zero GPU backdrop blur")
}

enum class AppTab(val id: Int, val label: String) {
    TODAY(0, "Today"),
    GAMES(1, "Games"),
    APPS(2, "Apps"),
    ARCADE(3, "Arcade"),
    SEARCH(4, "Search");

    companion object {
        val DefaultOrder: List<AppTab> = listOf(TODAY, GAMES, APPS, ARCADE, SEARCH)
        fun fromId(id: Int): AppTab = entries.firstOrNull { it.id == id } ?: TODAY
    }
}

enum class StoreRegionMode(val displayName: String, val shortLabel: String) {
    ACCOUNT_REGION("Account Region", "Account Region"),
    ALL_REGIONS_GLOBAL("All Regions (Global)", "All Regions")
}

enum class SpeedUnit(val label: String) {
    MB_PER_SEC("MB/s"),
    KB_PER_SEC("KB/s")
}

enum class DownloadNetworkMode {
    ANY_NETWORK,
    WIFI_ONLY,
    MOBILE_DATA_ONLY
}

enum class AutoUpdateScope {
    ALL_APPS,
    SELECTED_APPS
}

enum class ExternalStoreTarget(val storageKey: String, val displayName: String) {
    GOOGLE_PLAY("google_play", "Google Play"),
    AURORA_STORE("aurora_store", "Aurora Store"),
    APKPURE("apkpure", "APKPure"),
    APKCOMBO("apkcombo", "APKCombo"),
    APKMIRROR("apkmirror", "APKMirror"),
    UPTODOWN("uptodown", "Uptodown"),
    APTOIDE("aptoide", "Aptoide");

    companion object {
        fun fromStorageKey(raw: String?): ExternalStoreTarget =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: GOOGLE_PLAY
    }
}

enum class DownloadSourceId(val displayName: String, val subtitle: String) {
    GOOGLE_PLAY("Google Play", "Official Store"),
    APKPURE("APKPure", "Direct CDN Mirror"),
    UPTODOWN("Uptodown", "Official Direct APK"),
    APKCOMBO("APKCombo", "Direct CDN Mirror"),
    APTOIDE("Aptoide", "Mirror Repository"),
    FDROID("F-Droid", "Open-Source Apps"),
    IZZYONDROID("IzzyOnDroid", "F-Droid Repo"),
    APKMIRROR("APKMirror", "Signed Official APK")
}

enum class SourceTestStatus {
    IDLE,
    TESTING,
    VERIFIED,
    REACHABLE,
    UNREACHABLE
}

enum class MirrorPingStatus {
    CHECKING,
    AVAILABLE,
    SLOW,
    UNAVAILABLE
}

@Immutable
data class MirrorProbeResult(
    val source: DownloadSourceId,
    val pingMs: Int? = null,
    val status: MirrorPingStatus = MirrorPingStatus.CHECKING,
    val detail: String? = null,
    val reachable: Boolean = false
)

@Immutable
data class SourceHealthResult(
    val status: SourceTestStatus = SourceTestStatus.IDLE,
    val detail: String? = null,
    val latencyMs: Long = 0L
)

enum class StoreCurrencyMode(val displayName: String) {
    GOOGLE_PLAY_DEFAULT("Google Play Currency"),
    USD("US Dollar (USD)"),
    CUSTOM("Custom Currency")
}

@Immutable
data class CurrencyInfo(
    val code: String,
    val name: String,
    val symbol: String,
    val primaryCountry: String,
    val countries: List<String>,
    val fractionDigits: Int = 2
)

@Immutable
data class CurrencyRatesState(
    val usdRates: Map<String, Double>,
    val updatedAtMs: Long = 0L,
    val isLive: Boolean = false,
    val isRefreshing: Boolean = false
)

@Immutable
data class StoredPlayAccount(
    val accountId: String,
    val email: String,
    val gsfId: String,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val countryCode: String = "US",
    val countryName: String = "United States"
)

@Immutable
data class LiquidGlassNavBarConfig(
    val styleMode: NavBarGlassStyle = NavBarGlassStyle.LIQUID,
    val blurRadiusDp: Float = 5f,
    val refractionHeightDp: Float = 14f,
    val refractionAmountDp: Float = 26f,
    val tintOpacity: Float = 0.24f,
    val glassGlow: Boolean = true,
    val edgeHighlight: Boolean = true,
    val chromaticAberration: Boolean = true,
    val depthEffect: Boolean = true,
    val vibrancy: Boolean = true,
    val shadowEnabled: Boolean = true,
    val liquidSelection: Boolean = true,
    val defaultIconColor: Boolean = false,
    val barPosition: NavBarPosition = NavBarPosition.AUTO,
    val displayMode: NavBarDisplayMode = NavBarDisplayMode.AUTO,
    val barWidthLevel: Int = DEFAULT_BAR_WIDTH_LEVEL
) {
    val clampedBarWidthLevel: Int
        get() = barWidthLevel.coerceIn(MIN_BAR_WIDTH_LEVEL, MAX_BAR_WIDTH_LEVEL)

    val barWidthScale: Float
        get() = widthScaleForLevel(clampedBarWidthLevel)

    companion object {
        const val MIN_BAR_WIDTH_LEVEL = 1
        const val DEFAULT_BAR_WIDTH_LEVEL = 4
        const val MAX_BAR_WIDTH_LEVEL = 7

        /** Proportional scale factor: 1->0.82, 2->0.88, 3->0.94, 4->1.00 (default), 5->1.06, 6->1.12, 7->1.18. */
        fun widthScaleForLevel(level: Int): Float =
            1f + (level.coerceIn(MIN_BAR_WIDTH_LEVEL, MAX_BAR_WIDTH_LEVEL) - DEFAULT_BAR_WIDTH_LEVEL) * 0.06f

        val Default = LiquidGlassNavBarConfig()
    }
}

enum class GlassSurfaceSection {
    BUTTONS,
    POPUPS,
    CONTROLS,
    CARDS
}

@Immutable
data class GlassSurfaceOpticalTuning(
    val blurRadiusDp: Float = 5f,
    val refractionHeightDp: Float = 14f,
    val refractionAmountDp: Float = 26f,
    val tintOpacity: Float = 0.24f,
    val glassGlow: Boolean = true,
    val edgeHighlight: Boolean = true,
    val chromaticAberration: Boolean = true,
    val depthEffect: Boolean = true,
    val vibrancy: Boolean = true,
    val shadowEnabled: Boolean = true
) {
    companion object {
        val Default = GlassSurfaceOpticalTuning()

        fun fromNavBar(bar: LiquidGlassNavBarConfig): GlassSurfaceOpticalTuning =
            GlassSurfaceOpticalTuning(
                blurRadiusDp = bar.blurRadiusDp,
                refractionHeightDp = bar.refractionHeightDp,
                refractionAmountDp = bar.refractionAmountDp,
                tintOpacity = bar.tintOpacity,
                glassGlow = bar.glassGlow,
                edgeHighlight = bar.edgeHighlight,
                chromaticAberration = bar.chromaticAberration,
                depthEffect = bar.depthEffect,
                vibrancy = bar.vibrancy,
                shadowEnabled = bar.shadowEnabled
            )
    }
}

@Immutable
data class LiquidGlassConfig(
    val buttonsAndPillsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val popupsAndMenusStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val controlsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val cardsAndToolbarsStyle: GlassSurfaceStyle = GlassSurfaceStyle.LIQUID_GLASS,
    val interactiveDragEnabled: Boolean = true,
    val metaballContactEnabled: Boolean = true,
    val autoPerformanceFallback: Boolean = true,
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

    fun withCustomTuning(
        section: GlassSurfaceSection,
        tuning: GlassSurfaceOpticalTuning?
    ): LiquidGlassConfig = when (section) {
        GlassSurfaceSection.BUTTONS -> copy(customButtonsTuning = tuning)
        GlassSurfaceSection.POPUPS -> copy(customPopupsTuning = tuning)
        GlassSurfaceSection.CONTROLS -> copy(customControlsTuning = tuning)
        GlassSurfaceSection.CARDS -> copy(customCardsTuning = tuning)
    }

    fun effectiveOpticalTuningFor(section: GlassSurfaceSection): GlassSurfaceOpticalTuning? {
        if (!advancedCustomizationEnabled) return null
        customTuningFor(section)?.let { return it }
        val bar = effectiveSyncedBarTuning ?: return null
        return GlassSurfaceOpticalTuning.fromNavBar(bar)
    }

    companion object {
        val Default = LiquidGlassConfig()
    }
}

@Immutable
data class AvatarConfig(
    val googlePlayAvatarUrl: String? = null,
    val customAvatarPath: String? = null,
    val displayName: String? = null,
    val customAvatarExists: Boolean = false
) {
    val hasCustomPhoto: Boolean
        get() = customAvatarExists && !customAvatarPath.isNullOrBlank()

    val effectiveAvatarModel: Any?
        get() = if (customAvatarExists && !customAvatarPath.isNullOrBlank()) {
            java.io.File(customAvatarPath)
        } else {
            googlePlayAvatarUrl?.takeIf { it.isNotBlank() }
        }
}

@Immutable
data class AppSettingsState(
    val isDarkMode: Boolean = false,
    val navBarConfig: LiquidGlassNavBarConfig = LiquidGlassNavBarConfig.Default,
    val liquidGlassConfig: LiquidGlassConfig = LiquidGlassConfig.Default,
    val tabOrder: List<AppTab> = AppTab.DefaultOrder,
    val avatarConfig: AvatarConfig = AvatarConfig(),
    val storeRegionMode: StoreRegionMode = StoreRegionMode.ACCOUNT_REGION,
    val appLanguageTag: String = "",
    val isSpeedLimitEnabled: Boolean = false,
    val speedLimitValue: Float = 2f,
    val speedLimitUnit: SpeedUnit = SpeedUnit.MB_PER_SEC,
    val speedKbps: Long = -1L,
    val downloadSourceAutoMode: Boolean = true,
    val enabledDownloadSources: Set<DownloadSourceId> = DownloadSourceId.entries.toSet(),
    val downloadNetworkMode: DownloadNetworkMode = DownloadNetworkMode.ANY_NETWORK,
    val currencyMode: StoreCurrencyMode = StoreCurrencyMode.GOOGLE_PLAY_DEFAULT,
    val customCurrencyCode: String = "IQD",
    val preferredTranslateLangCode: String = "ar",
    val favoriteTranslateLangCodes: Set<String> = setOf("ar", "en"),
    val showGoToPlayButton: Boolean = true,
    val externalStoreTarget: ExternalStoreTarget = ExternalStoreTarget.GOOGLE_PLAY,
    val showAppMirrorSelector: Boolean = true,
    val showVersionsButton: Boolean = true,
    val showGitHubQuickButton: Boolean = false,
    val mergeUpdatesWithInstalled: Boolean = false,
    val moveInstalledAppsToSettings: Boolean = false,
    val autoFocusSearchOnTabTap: Boolean = true,
    val showAppPageBanners: Boolean = true,
    val showDownloadTimeRemaining: Boolean = false,
    val advancedGlassCustomization: Boolean = false,
    val sideNavBarEdge: SideNavBarEdge = SideNavBarEdge.RIGHT,
    val sideNavBarVerticalBias: Float = 0.80f,
    val isFoldableDeviceDetected: Boolean = false,
    val foldInnerLayoutMode: FoldInnerLayoutMode = FoldInnerLayoutMode.DUAL_TAB,
    val foldDualTabDetailMode: FoldDualTabDetailMode = FoldDualTabDetailMode.SAME_HALF,
    val enableArchivedApps: Boolean = true,
    val downloadNotificationsEnabled: Boolean = true,
    val recommendationNotificationsEnabled: Boolean = true,
    val updateNotificationsEnabled: Boolean = true,
    val autoUpdateAppsEnabled: Boolean = false,
    val autoUpdateScope: AutoUpdateScope = AutoUpdateScope.ALL_APPS,
    val autoUpdateSelectedPackages: Set<String> = emptySet(),
    val includeSideloadedUpdates: Boolean = false,
    val autoDeleteApksAfterInstall: Boolean = true,
    val maxConcurrentDownloads: Int = 3,
    val performanceMode: PerformanceMode = PerformanceMode.QUALITY
) {
    /** Canonical speed cap in kilobytes/second (`100..102_400` KB/s = `100 MB/s`). */
    val resolvedSpeedKbps: Long
        get() {
            if (speedKbps > 0L) return speedKbps.coerceIn(100L, 102_400L)
            val safeValue = if (speedLimitValue.isFinite()) speedLimitValue else 2f
            return when (speedLimitUnit) {
                SpeedUnit.MB_PER_SEC -> (safeValue * 1024f).roundToLong()
                SpeedUnit.KB_PER_SEC -> safeValue.roundToLong()
            }.coerceIn(100L, 102_400L)
        }

    val maxDownloadBytesPerSecond: Long
        get() {
            if (!isSpeedLimitEnabled) return 0L
            if (speedKbps > 0L) {
                return speedKbps.coerceIn(100L, 102_400L) * 1024L
            }
            val safeValue = if (speedLimitValue.isFinite()) speedLimitValue else 2f
            return when (speedLimitUnit) {
                SpeedUnit.MB_PER_SEC -> (safeValue.coerceAtLeast(0.05f) * 1024f * 1024f).toLong()
                SpeedUnit.KB_PER_SEC -> (safeValue.coerceAtLeast(1f) * 1024f).toLong()
            }
        }

    val speedLimitSummary: String
        get() {
            if (!isSpeedLimitEnabled) return "Unlimited"
            if (speedKbps > 0L) {
                val clampedKbps = speedKbps.coerceIn(100L, 102_400L)
                val displayValue = when (speedLimitUnit) {
                    SpeedUnit.MB_PER_SEC -> clampedKbps.toFloat() / 1024f
                    SpeedUnit.KB_PER_SEC -> clampedKbps.toFloat()
                }
                return "${formatSpeedNumber(displayValue)} ${speedLimitUnit.label}"
            }
            val safeValue = if (speedLimitValue.isFinite()) speedLimitValue else 2f
            val clamped = when (speedLimitUnit) {
                SpeedUnit.MB_PER_SEC -> safeValue.coerceAtLeast(0.05f)
                SpeedUnit.KB_PER_SEC -> safeValue.coerceAtLeast(1f)
            }
            val formatted = formatSpeedNumber(clamped)
            return "$formatted ${speedLimitUnit.label}"
        }

    val downloadSourcesSummary: String
        get() = if (downloadSourceAutoMode) "Auto" else "${enabledDownloadSources.size} Selected"

    val storeCurrencySummary: String
        get() = when (currencyMode) {
            StoreCurrencyMode.GOOGLE_PLAY_DEFAULT -> "Google Play"
            StoreCurrencyMode.USD -> "USD ($)"
            StoreCurrencyMode.CUSTOM -> customCurrencyCode.ifBlank { "IQD" }
        }

    val liquidGlassSummary: String
        get() = when {
            liquidGlassConfig.buttonsAndPillsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
                liquidGlassConfig.popupsAndMenusStyle == GlassSurfaceStyle.LIQUID_GLASS &&
                liquidGlassConfig.controlsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
                liquidGlassConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.LIQUID_GLASS &&
                navBarConfig.styleMode == NavBarGlassStyle.LIQUID -> "Liquid Glass"

            liquidGlassConfig.buttonsAndPillsStyle == GlassSurfaceStyle.FROSTED &&
                liquidGlassConfig.popupsAndMenusStyle == GlassSurfaceStyle.FROSTED &&
                liquidGlassConfig.controlsStyle == GlassSurfaceStyle.FROSTED &&
                liquidGlassConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.FROSTED &&
                navBarConfig.styleMode == NavBarGlassStyle.FROSTED -> "Frosted"

            liquidGlassConfig.buttonsAndPillsStyle == GlassSurfaceStyle.SOLID &&
                liquidGlassConfig.popupsAndMenusStyle == GlassSurfaceStyle.SOLID &&
                liquidGlassConfig.controlsStyle == GlassSurfaceStyle.SOLID &&
                liquidGlassConfig.cardsAndToolbarsStyle == GlassSurfaceStyle.SOLID &&
                navBarConfig.styleMode == NavBarGlassStyle.SOLID -> "Solid"

            else -> "Custom"
        }

    private companion object {
        fun formatSpeedNumber(value: Float): String {
            val roundedInt = value.roundToInt()
            if (abs(value - roundedInt.toFloat()) < 0.005f) {
                return roundedInt.toString()
            }
            val raw = String.format(Locale.US, "%.2f", value)
            return raw.trimEnd('0').trimEnd('.')
        }
    }
}

enum class PerformanceMode {
    QUALITY,
    BALANCED,
    PERFORMANCE
}

@Immutable
data class PurchasedAppItem(
    val packageName: String,
    val title: String,
    val developer: String,
    val iconUrl: String? = null,
    val price: String = "",
    val purchaseDate: String? = null,
    val isInstalled: Boolean = false,
    val appInfo: AppInfo
)

@Immutable
data class PurchasesUiState(
    val items: List<PurchasedAppItem> = emptyList(),
    val ownedPackages: Set<String> = emptySet(),
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)
