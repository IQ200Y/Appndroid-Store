package com.ios27.appstore.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.OkHttpPlayHttpClient
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.integrity.DownloadLinkResolver
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Persistent process-wide settings store backed by synchronous [SharedPreferences]
 * reads on cold start so Frame 1 launches with the saved Light/Dark theme and
 * Liquid Glass navigation bar configuration with zero flicker.
 */
object SettingsRepository {
    private const val TAG = "SettingsRepository"
    private const val PREFS_NAME = "ios27_app_settings_v1"

    private const val KEY_IS_DARK_MODE = "is_dark_mode"
    private const val KEY_NAV_STYLE = "nav_style"
    private const val KEY_NAV_BLUR_DP = "nav_blur_dp"
    private const val KEY_NAV_REFRACTION_HEIGHT_DP = "nav_refraction_height_dp"
    private const val KEY_NAV_REFRACTION_AMOUNT_DP = "nav_refraction_amount_dp"
    private const val KEY_NAV_TINT_OPACITY = "nav_tint_opacity"
    private const val KEY_NAV_GLASS_GLOW = "nav_glass_glow"
    private const val KEY_NAV_EDGE_HIGHLIGHT = "nav_edge_highlight"
    private const val KEY_NAV_CHROMATIC_ABERRATION = "nav_chromatic_aberration"
    private const val KEY_NAV_DEPTH_EFFECT = "nav_depth_effect"
    private const val KEY_NAV_VIBRANCY = "nav_vibrancy"
    private const val KEY_NAV_SHADOW_ENABLED = "nav_shadow_enabled"
    private const val KEY_NAV_LIQUID_SELECTION = "nav_liquid_selection"
    private const val KEY_NAV_DEFAULT_ICON_COLOR = "nav_default_icon_color"
    private const val KEY_NAV_BAR_POSITION = "nav_bar_position"
    private const val KEY_NAV_BAR_WIDTH_LEVEL = "nav_bar_width_level"
    private const val KEY_NAV_DISPLAY_MODE = "nav_display_mode"
    private const val KEY_SIDE_NAV_BAR_EDGE = "side_nav_bar_edge"
    private const val KEY_SIDE_NAV_BAR_VERTICAL_BIAS = "side_nav_bar_vertical_bias"
    private const val KEY_FOLDABLE_DETECTED = "foldable_device_detected"
    private const val KEY_FOLD_AUTO_SIDE_APPLIED = "fold_auto_side_applied"
    private const val KEY_FOLD_INNER_LAYOUT_MODE = "fold_inner_layout_mode"
    private const val KEY_FOLD_DUAL_TAB_DETAIL_MODE = "fold_dual_tab_detail_mode"
    const val DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS = 0.80f
    private const val KEY_GLASS_BUTTONS_STYLE = "glass_buttons_style"
    private const val KEY_GLASS_POPUPS_STYLE = "glass_popups_style"
    private const val KEY_GLASS_CONTROLS_STYLE = "glass_controls_style"
    private const val KEY_GLASS_CARDS_STYLE = "glass_cards_style"
    private const val KEY_GLASS_INTERACTIVE_DRAG = "glass_interactive_drag"
    private const val KEY_GLASS_METABALL_CONTACT = "glass_metaball_contact"
    private const val KEY_GLASS_AUTO_FALLBACK = "glass_auto_fallback"
    private const val KEY_GLASS_APPLY_BAR_TUNING_TO_ALL = "lg_apply_bar_tuning_to_all"
    private const val KEY_ADVANCED_GLASS_CUSTOMIZATION = "advanced_glass_customization"
    private const val KEY_GLASS_CUSTOM_BUTTONS_TUNING = "lg_custom_buttons_tuning"
    private const val KEY_GLASS_CUSTOM_POPUPS_TUNING = "lg_custom_popups_tuning"
    private const val KEY_GLASS_CUSTOM_CONTROLS_TUNING = "lg_custom_controls_tuning"
    private const val KEY_GLASS_CUSTOM_CARDS_TUNING = "lg_custom_cards_tuning"
    private const val KEY_TAB_ORDER = "tab_order"
    private const val KEY_AVATAR_GOOGLE_URL = "avatar_google_url"
    private const val KEY_AVATAR_CUSTOM_PATH = "avatar_custom_path"
    private const val KEY_AVATAR_DISPLAY_NAME = "avatar_display_name"
    private const val KEY_STORE_REGION_MODE = "store_region_mode"
    private const val KEY_APP_LANGUAGE_TAG = AppLanguageManager.KEY_APP_LANGUAGE_TAG
    private const val KEY_SPEED_LIMIT_ENABLED = "speed_limit_enabled"
    private const val KEY_SPEED_LIMIT_VALUE = "speed_limit_value"
    private const val KEY_SPEED_LIMIT_UNIT = "speed_limit_unit"
    private const val KEY_SPEED_LIMIT_KBPS = "speed_limit_kbps"
    private const val MIN_SPEED_KBPS = 100L
    private const val MAX_SPEED_KBPS = 102_400L
    private const val DEFAULT_SPEED_KBPS = 2_048L
    private const val KEY_DOWNLOAD_SOURCE_AUTO = "download_source_auto_mode"
    private const val KEY_DOWNLOAD_SOURCES_ENABLED = "download_sources_enabled"
    private const val KEY_DOWNLOAD_NETWORK_MODE = "download_network_mode"
    private const val KEY_CURRENCY_MODE = "store_currency_mode"
    private const val KEY_CUSTOM_CURRENCY_CODE = "store_custom_currency_code"
    private const val KEY_PREFERRED_TRANSLATE_LANG_CODE = "preferred_translate_lang_code"
    private const val KEY_FAVORITE_TRANSLATE_LANG_CODES = "favorite_translate_lang_codes"
    private const val KEY_SHOW_GO_TO_PLAY_BUTTON = "show_go_to_play_button"
    private const val KEY_EXTERNAL_STORE_TARGET = "external_store_target"
    private const val KEY_SHOW_APP_MIRROR_SELECTOR = "show_app_mirror_selector"
    private const val KEY_SHOW_VERSIONS_BUTTON = "show_versions_button"
    private const val KEY_SHOW_GITHUB_QUICK_BUTTON = "show_github_quick_button"
    private const val KEY_MERGE_UPDATES_WITH_INSTALLED = "merge_updates_with_installed"
    private const val KEY_MOVE_INSTALLED_APPS_TO_SETTINGS = "move_installed_apps_to_settings"
    private const val KEY_AUTO_FOCUS_SEARCH_ON_TAB_TAP = "auto_focus_search_on_tab_tap"
    private const val KEY_SHOW_APP_PAGE_BANNERS = "show_app_page_banners"
    private const val KEY_SHOW_DOWNLOAD_TIME_REMAINING = "show_download_time_remaining"
    private const val KEY_ENABLE_ARCHIVED_APPS = "enable_archived_apps"
    private const val KEY_PERFORMANCE_MODE = "performance_mode"
    private const val KEY_DOWNLOAD_NOTIFICATIONS_ENABLED = "download_notifications_enabled"
    private const val KEY_RECOMMENDATION_NOTIFICATIONS_ENABLED = "recommendation_notifications_enabled"
    private const val KEY_UPDATE_NOTIFICATIONS_ENABLED = "update_notifications_enabled"
    private const val KEY_AUTO_UPDATE_APPS_ENABLED = "auto_update_apps_enabled"
    private const val KEY_AUTO_UPDATE_SCOPE = "auto_update_scope"
    private const val KEY_AUTO_UPDATE_SELECTED_PACKAGES = "auto_update_selected_packages"
    private const val KEY_INCLUDE_SIDELOADED_UPDATES = "include_sideloaded_updates"
    private const val KEY_AUTO_DELETE_APKS_AFTER_INSTALL = "auto_delete_apks_after_install"
    private const val KEY_MAX_CONCURRENT_DOWNLOADS = "max_concurrent_downloads"
    private const val DEFAULT_PREFERRED_TRANSLATE_LANG = "ar"
    private val DEFAULT_FAVORITE_TRANSLATE_LANGS = setOf("ar", "en")

    private const val AVATAR_MAX_DIMENSION_PX = 512
    private const val AVATAR_RAW_MAX_BYTES = 10L * 1024L * 1024L

    private val initLock = Any()
    private val stateLock = Any()
    private val avatarSyncMutex = Mutex()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    private val _settings = MutableStateFlow(AppSettingsState())
    val settings: StateFlow<AppSettingsState> = _settings.asStateFlow()

    private val _themeModeFlow = MutableStateFlow(ThemeMode.LIGHT)
    val themeModeFlow: StateFlow<ThemeMode> = _themeModeFlow.asStateFlow()

    private val _tabOrderFlow = MutableStateFlow(AppTab.DefaultOrder)
    val tabOrderFlow: StateFlow<List<AppTab>> = _tabOrderFlow.asStateFlow()

    private val _glassNavBarFlow = MutableStateFlow(LiquidGlassNavBarConfig.Default)
    val glassNavBarFlow: StateFlow<LiquidGlassNavBarConfig> = _glassNavBarFlow.asStateFlow()

    private val _liquidGlassFlow = MutableStateFlow(LiquidGlassConfig.Default)
    val liquidGlassFlow: StateFlow<LiquidGlassConfig> = _liquidGlassFlow.asStateFlow()

    private val _avatarModelFlow = MutableStateFlow<Any?>(null)
    val avatarModelFlow: StateFlow<Any?> = _avatarModelFlow.asStateFlow()

    private val _regionChangeCounter = MutableStateFlow(0)
    val regionChangeCounter: StateFlow<Int> = _regionChangeCounter.asStateFlow()

    private val _downloadNetworkModeFlow = MutableStateFlow(DownloadNetworkMode.ANY_NETWORK)
    val downloadNetworkModeFlow: StateFlow<DownloadNetworkMode> = _downloadNetworkModeFlow.asStateFlow()

    private val _autoUpdateAppsEnabledFlow = MutableStateFlow(false)
    val autoUpdateAppsEnabledFlow: StateFlow<Boolean> = _autoUpdateAppsEnabledFlow.asStateFlow()

    private val _includeSideloadedUpdatesFlow = MutableStateFlow(false)
    val includeSideloadedUpdatesFlow: StateFlow<Boolean> = _includeSideloadedUpdatesFlow.asStateFlow()

    private val _autoDeleteApksAfterInstallFlow = MutableStateFlow(true)
    val autoDeleteApksAfterInstallFlow: StateFlow<Boolean> = _autoDeleteApksAfterInstallFlow.asStateFlow()

    val appLanguageTagFlow: StateFlow<String> = AppLanguageManager.currentLanguageTagFlow

    @Volatile
    var recommendationSettingListener: ((Context, Boolean) -> Unit)? = null

    @Volatile
    var downloadNotificationSettingListener: ((Context, Boolean) -> Unit)? = null

    @Volatile
    var updateNotificationSettingListener: ((Context, Boolean) -> Unit)? = null

    @Volatile
    var autoUpdateSettingListener: ((Context, Boolean) -> Unit)? = null

    @Volatile
    var includeSideloadedUpdatesListener: ((Context, Boolean) -> Unit)? = null

    @Volatile
    var downloadNetworkModeListener: ((Context, DownloadNetworkMode) -> Unit)? = null

    @Volatile
    internal var recommendationSettingChangeHookForTest: ((Boolean) -> Unit)? = null

    @Volatile
    internal var downloadNotificationSettingChangeHookForTest: ((Boolean) -> Unit)? = null

    @Volatile
    internal var updateNotificationSettingChangeHookForTest: ((Boolean) -> Unit)? = null

    @Volatile
    internal var autoUpdateSettingChangeHookForTest: ((Boolean) -> Unit)? = null

    private fun applySettings(next: AppSettingsState) {
        _settings.value = next
        val nextTheme = if (next.isDarkMode) ThemeMode.DARK else ThemeMode.LIGHT
        if (_themeModeFlow.value != nextTheme) {
            _themeModeFlow.value = nextTheme
        }
        if (_tabOrderFlow.value != next.tabOrder) {
            _tabOrderFlow.value = next.tabOrder
        }
        if (_glassNavBarFlow.value != next.navBarConfig) {
            _glassNavBarFlow.value = next.navBarConfig
        }
        if (_liquidGlassFlow.value != next.liquidGlassConfig) {
            _liquidGlassFlow.value = next.liquidGlassConfig
        }
        val nextAvatar = next.avatarConfig.effectiveAvatarModel
        if (_avatarModelFlow.value != nextAvatar) {
            _avatarModelFlow.value = nextAvatar
        }
        if (_downloadNetworkModeFlow.value != next.downloadNetworkMode) {
            _downloadNetworkModeFlow.value = next.downloadNetworkMode
        }
        if (_autoUpdateAppsEnabledFlow.value != next.autoUpdateAppsEnabled) {
            _autoUpdateAppsEnabledFlow.value = next.autoUpdateAppsEnabled
        }
        if (_includeSideloadedUpdatesFlow.value != next.includeSideloadedUpdates) {
            _includeSideloadedUpdatesFlow.value = next.includeSideloadedUpdates
        }
        if (_autoDeleteApksAfterInstallFlow.value != next.autoDeleteApksAfterInstall) {
            _autoDeleteApksAfterInstallFlow.value = next.autoDeleteApksAfterInstall
        }
    }

    private inline fun updateSettings(transform: (AppSettingsState) -> AppSettingsState) {
        applySettings(transform(_settings.value))
    }

    /**
     * Synchronously hydrates settings from [SharedPreferences] so Frame 1 renders
     * with the user's saved theme, tab order, avatar, region, and glass settings.
     */
    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        synchronized(initLock) {
            if (initialized) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val systemDark = runCatching {
                (appContext.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }.getOrDefault(false)

            runCatching { RegionManager.initDeviceFallback(appContext) }
            runCatching { AppLanguageManager.init(appContext) }
            val customAvatarPath = hydrateFromPreferences(prefs, systemDark)
            initialized = true
            if (customAvatarPath != null) {
                repoScope.launch {
                    val exists = runCatching {
                        File(customAvatarPath).let { it.exists() && it.length() > 0L }
                    }.getOrDefault(false)
                    synchronized(stateLock) {
                        val currentAvatar = _settings.value.avatarConfig
                        if (currentAvatar.customAvatarPath == customAvatarPath) {
                            if (exists) {
                                updateSettings { state ->
                                    state.copy(avatarConfig = currentAvatar.copy(customAvatarExists = true))
                                }
                            } else {
                                prefs(appContext).edit().remove(KEY_AVATAR_CUSTOM_PATH).apply()
                                updateSettings { state ->
                                    state.copy(
                                        avatarConfig = currentAvatar.copy(
                                            customAvatarPath = null,
                                            customAvatarExists = false
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun hydrateFromPreferences(
        prefs: SharedPreferences,
        systemDark: Boolean = false
    ): String? {
        val isDarkMode = if (prefs.contains(KEY_IS_DARK_MODE)) {
            prefs.getBoolean(KEY_IS_DARK_MODE, systemDark)
        } else {
            systemDark
        }

        val defaults = LiquidGlassNavBarConfig.Default
        val styleName = prefs.getString(KEY_NAV_STYLE, defaults.styleMode.name)
        val styleMode = NavBarGlassStyle.entries.firstOrNull { it.name == styleName }
            ?: defaults.styleMode
        val positionName = prefs.getString(KEY_NAV_BAR_POSITION, defaults.barPosition.name)
        val barPosition = NavBarPosition.entries.firstOrNull { it.name == positionName }
            ?: defaults.barPosition
        val displayModeName = prefs.getString(KEY_NAV_DISPLAY_MODE, defaults.displayMode.name)
        val displayMode = NavBarDisplayMode.entries.firstOrNull { it.name == displayModeName }
            ?: defaults.displayMode
        val sideEdgeName = prefs.getString(KEY_SIDE_NAV_BAR_EDGE, SideNavBarEdge.RIGHT.name)
        val sideNavBarEdge = SideNavBarEdge.entries.firstOrNull { it.name == sideEdgeName }
            ?: SideNavBarEdge.RIGHT
        val rawSideBias = prefs.getFloat(
            KEY_SIDE_NAV_BAR_VERTICAL_BIAS,
            DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS
        )
        val sideNavBarVerticalBias = clampSideNavBarVerticalBias(rawSideBias)

        val navConfig = clampNavBarConfig(
            LiquidGlassNavBarConfig(
                styleMode = styleMode,
                blurRadiusDp = prefs.getFloat(KEY_NAV_BLUR_DP, defaults.blurRadiusDp),
                refractionHeightDp = prefs.getFloat(
                    KEY_NAV_REFRACTION_HEIGHT_DP,
                    defaults.refractionHeightDp
                ),
                refractionAmountDp = prefs.getFloat(
                    KEY_NAV_REFRACTION_AMOUNT_DP,
                    defaults.refractionAmountDp
                ),
                tintOpacity = prefs.getFloat(KEY_NAV_TINT_OPACITY, defaults.tintOpacity),
                glassGlow = prefs.getBoolean(KEY_NAV_GLASS_GLOW, defaults.glassGlow),
                edgeHighlight = prefs.getBoolean(KEY_NAV_EDGE_HIGHLIGHT, defaults.edgeHighlight),
                chromaticAberration = prefs.getBoolean(
                    KEY_NAV_CHROMATIC_ABERRATION,
                    defaults.chromaticAberration
                ),
                depthEffect = prefs.getBoolean(KEY_NAV_DEPTH_EFFECT, defaults.depthEffect),
                vibrancy = prefs.getBoolean(KEY_NAV_VIBRANCY, defaults.vibrancy),
                shadowEnabled = prefs.getBoolean(KEY_NAV_SHADOW_ENABLED, defaults.shadowEnabled),
                liquidSelection = prefs.getBoolean(
                    KEY_NAV_LIQUID_SELECTION,
                    defaults.liquidSelection
                ),
                defaultIconColor = prefs.getBoolean(
                    KEY_NAV_DEFAULT_ICON_COLOR,
                    defaults.defaultIconColor
                ),
                barPosition = barPosition,
                displayMode = displayMode,
                barWidthLevel = prefs.getInt(KEY_NAV_BAR_WIDTH_LEVEL, defaults.barWidthLevel)
            )
        )

        val glassDefaults = LiquidGlassConfig.Default
        val liquidGlassConfig = LiquidGlassConfig(
            buttonsAndPillsStyle = parseGlassSurfaceStyle(
                prefs.getString(KEY_GLASS_BUTTONS_STYLE, glassDefaults.buttonsAndPillsStyle.name)
            ),
            popupsAndMenusStyle = parseGlassSurfaceStyle(
                prefs.getString(KEY_GLASS_POPUPS_STYLE, glassDefaults.popupsAndMenusStyle.name)
            ),
            controlsStyle = parseGlassSurfaceStyle(
                prefs.getString(KEY_GLASS_CONTROLS_STYLE, glassDefaults.controlsStyle.name)
            ),
            cardsAndToolbarsStyle = parseGlassSurfaceStyle(
                prefs.getString(KEY_GLASS_CARDS_STYLE, glassDefaults.cardsAndToolbarsStyle.name)
            ),
            interactiveDragEnabled = prefs.getBoolean(
                KEY_GLASS_INTERACTIVE_DRAG,
                glassDefaults.interactiveDragEnabled
            ),
            metaballContactEnabled = prefs.getBoolean(
                KEY_GLASS_METABALL_CONTACT,
                glassDefaults.metaballContactEnabled
            ),
            autoPerformanceFallback = prefs.getBoolean(
                KEY_GLASS_AUTO_FALLBACK,
                glassDefaults.autoPerformanceFallback
            ),
            advancedCustomizationEnabled = prefs.getBoolean(
                KEY_ADVANCED_GLASS_CUSTOMIZATION,
                false
            ),
            applyBarTuningToAll = prefs.getBoolean(
                KEY_GLASS_APPLY_BAR_TUNING_TO_ALL,
                glassDefaults.applyBarTuningToAll
            ),
            customButtonsTuning = parseOpticalTuningJson(
                prefs.getString(KEY_GLASS_CUSTOM_BUTTONS_TUNING, null)
            ),
            customPopupsTuning = parseOpticalTuningJson(
                prefs.getString(KEY_GLASS_CUSTOM_POPUPS_TUNING, null)
            ),
            customControlsTuning = parseOpticalTuningJson(
                prefs.getString(KEY_GLASS_CUSTOM_CONTROLS_TUNING, null)
            ),
            customCardsTuning = parseOpticalTuningJson(
                prefs.getString(KEY_GLASS_CUSTOM_CARDS_TUNING, null)
            )
        )

        val rawTabOrder = prefs.getString(KEY_TAB_ORDER, null)
        val tabOrder = parseTabOrder(rawTabOrder)

        val googleAvatarUrl = prefs.getString(KEY_AVATAR_GOOGLE_URL, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val customAvatarPath = prefs.getString(KEY_AVATAR_CUSTOM_PATH, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val displayName = prefs.getString(KEY_AVATAR_DISPLAY_NAME, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val regionName = prefs.getString(KEY_STORE_REGION_MODE, null)
        val regionMode = StoreRegionMode.entries.firstOrNull { it.name == regionName }
            ?: StoreRegionMode.ACCOUNT_REGION
        val appLanguageTag = AppLanguageManager.hydrateFromPreferences(prefs)

        val speedLimitEnabled = prefs.getBoolean(KEY_SPEED_LIMIT_ENABLED, false)
        val speedUnitName = prefs.getString(KEY_SPEED_LIMIT_UNIT, null)
        val speedLimitUnit = SpeedUnit.entries.firstOrNull { it.name == speedUnitName }
            ?: SpeedUnit.MB_PER_SEC
        val storedKbps = prefs.getLong(KEY_SPEED_LIMIT_KBPS, -1L)
        val rawSpeedVal = prefs.getFloat(KEY_SPEED_LIMIT_VALUE, 2f)
        val resolvedKbps = if (storedKbps in MIN_SPEED_KBPS..MAX_SPEED_KBPS) {
            storedKbps
        } else {
            val safeLegacy = if (rawSpeedVal.isFinite()) rawSpeedVal else 2f
            when (speedLimitUnit) {
                SpeedUnit.MB_PER_SEC -> Math.round(safeLegacy * 1024.0)
                SpeedUnit.KB_PER_SEC -> Math.round(safeLegacy.toDouble())
            }.coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
        }
        val speedLimitValue = kbpsToDisplayValue(resolvedKbps, speedLimitUnit)

        val downloadSourceAutoMode = prefs.getBoolean(KEY_DOWNLOAD_SOURCE_AUTO, true)
        val enabledDownloadSources = parseEnabledDownloadSources(
            prefs.getString(KEY_DOWNLOAD_SOURCES_ENABLED, null)
        )
        val downloadNetworkModeName = prefs.getString(KEY_DOWNLOAD_NETWORK_MODE, null)
        val downloadNetworkMode = DownloadNetworkMode.entries.firstOrNull {
            it.name == downloadNetworkModeName
        } ?: DownloadNetworkMode.ANY_NETWORK
        val currencyModeName = prefs.getString(KEY_CURRENCY_MODE, null)
        val currencyMode = StoreCurrencyMode.entries.firstOrNull { it.name == currencyModeName }
            ?: StoreCurrencyMode.GOOGLE_PLAY_DEFAULT
        val rawCustomCurrency = prefs.getString(KEY_CUSTOM_CURRENCY_CODE, null)
        val customCurrencyCode = rawCustomCurrency
            ?.let { CurrencyCatalog.findByCode(it)?.code }
            ?: "IQD"

        val rawPreferredTranslateLang = prefs.getString(KEY_PREFERRED_TRANSLATE_LANG_CODE, null)
        val preferredTranslateLangCode = rawPreferredTranslateLang
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { TranslationRepository.findLanguage(it).code }
            ?: DEFAULT_PREFERRED_TRANSLATE_LANG
        val favoriteTranslateLangCodes = if (prefs.contains(KEY_FAVORITE_TRANSLATE_LANG_CODES)) {
            parseFavoriteTranslateLangCodes(
                prefs.getString(KEY_FAVORITE_TRANSLATE_LANG_CODES, null)
            )
        } else {
            DEFAULT_FAVORITE_TRANSLATE_LANGS
        }
        val showGoToPlayButton = prefs.getBoolean(KEY_SHOW_GO_TO_PLAY_BUTTON, true)
        val externalStoreTarget = ExternalStoreTarget.fromStorageKey(
            prefs.getString(KEY_EXTERNAL_STORE_TARGET, null)
        )
        val showAppMirrorSelector = prefs.getBoolean(KEY_SHOW_APP_MIRROR_SELECTOR, true)
        val showVersionsButton = prefs.getBoolean(KEY_SHOW_VERSIONS_BUTTON, true)
        val showGitHubQuickButton = prefs.getBoolean(KEY_SHOW_GITHUB_QUICK_BUTTON, false)
        val mergeUpdatesWithInstalled = prefs.getBoolean(KEY_MERGE_UPDATES_WITH_INSTALLED, false)
        val moveInstalledAppsToSettings = prefs.getBoolean(KEY_MOVE_INSTALLED_APPS_TO_SETTINGS, false)
        val autoFocusSearchOnTabTap = prefs.getBoolean(KEY_AUTO_FOCUS_SEARCH_ON_TAB_TAP, true)
        val showAppPageBanners = prefs.getBoolean(KEY_SHOW_APP_PAGE_BANNERS, true)
        val showDownloadTimeRemaining = prefs.getBoolean(KEY_SHOW_DOWNLOAD_TIME_REMAINING, false)
        val advancedGlassCustomization = prefs.getBoolean(KEY_ADVANCED_GLASS_CUSTOMIZATION, false)
        val enableArchivedApps = prefs.getBoolean(KEY_ENABLE_ARCHIVED_APPS, true)
        val performanceMode = runCatching {
            val raw = prefs.getString(KEY_PERFORMANCE_MODE, PerformanceMode.QUALITY.name)
            if (raw.isNullOrBlank()) PerformanceMode.QUALITY else PerformanceMode.valueOf(raw)
        }.getOrDefault(PerformanceMode.QUALITY)
        val downloadNotificationsEnabled = prefs.getBoolean(KEY_DOWNLOAD_NOTIFICATIONS_ENABLED, true)
        val recommendationNotificationsEnabled =
            prefs.getBoolean(KEY_RECOMMENDATION_NOTIFICATIONS_ENABLED, true)
        val updateNotificationsEnabled = prefs.getBoolean(KEY_UPDATE_NOTIFICATIONS_ENABLED, true)
        val autoUpdateAppsEnabled = prefs.getBoolean(KEY_AUTO_UPDATE_APPS_ENABLED, false)
        val autoUpdateScope = runCatching {
            val raw = prefs.getString(KEY_AUTO_UPDATE_SCOPE, AutoUpdateScope.ALL_APPS.name)
            if (raw.isNullOrBlank()) AutoUpdateScope.ALL_APPS else AutoUpdateScope.valueOf(raw)
        }.getOrDefault(AutoUpdateScope.ALL_APPS)
        val autoUpdateSelectedPackages = prefs.getStringSet(KEY_AUTO_UPDATE_SELECTED_PACKAGES, emptySet())
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        val includeSideloadedUpdates = prefs.getBoolean(KEY_INCLUDE_SIDELOADED_UPDATES, false)
        val autoDeleteApksAfterInstall = prefs.getBoolean(KEY_AUTO_DELETE_APKS_AFTER_INSTALL, true)
        val maxConcurrentDownloads = prefs.getInt(KEY_MAX_CONCURRENT_DOWNLOADS, 3).coerceIn(1, 5)
        val isFoldableDeviceDetected = prefs.getBoolean(KEY_FOLDABLE_DETECTED, false)
        val foldInnerLayoutName = prefs.getString(
            KEY_FOLD_INNER_LAYOUT_MODE,
            FoldInnerLayoutMode.DUAL_TAB.name
        )
        val foldInnerLayoutMode = FoldInnerLayoutMode.entries.firstOrNull { it.name == foldInnerLayoutName }
            ?: FoldInnerLayoutMode.DUAL_TAB
        val foldDualTabDetailName = prefs.getString(
            KEY_FOLD_DUAL_TAB_DETAIL_MODE,
            FoldDualTabDetailMode.SAME_HALF.name
        )
        val foldDualTabDetailMode = FoldDualTabDetailMode.entries.firstOrNull { it.name == foldDualTabDetailName }
            ?: FoldDualTabDetailMode.SAME_HALF

        RegionManager.setMode(regionMode)
        synchronized(stateLock) {
            applySettings(
                AppSettingsState(
                    isDarkMode = isDarkMode,
                    navBarConfig = navConfig,
                    liquidGlassConfig = liquidGlassConfig,
                    tabOrder = tabOrder,
                    avatarConfig = AvatarConfig(
                        googlePlayAvatarUrl = googleAvatarUrl,
                        customAvatarPath = customAvatarPath,
                        displayName = displayName,
                        customAvatarExists = false
                    ),
                    storeRegionMode = regionMode,
                    appLanguageTag = appLanguageTag,
                    isSpeedLimitEnabled = speedLimitEnabled,
                    speedLimitValue = speedLimitValue,
                    speedLimitUnit = speedLimitUnit,
                    speedKbps = resolvedKbps,
                    downloadSourceAutoMode = downloadSourceAutoMode,
                    enabledDownloadSources = enabledDownloadSources,
                    downloadNetworkMode = downloadNetworkMode,
                    currencyMode = currencyMode,
                    customCurrencyCode = customCurrencyCode,
                    preferredTranslateLangCode = preferredTranslateLangCode,
                    favoriteTranslateLangCodes = favoriteTranslateLangCodes,
                    showGoToPlayButton = showGoToPlayButton,
                    externalStoreTarget = externalStoreTarget,
                    showAppMirrorSelector = showAppMirrorSelector,
                    showVersionsButton = showVersionsButton,
                    showGitHubQuickButton = showGitHubQuickButton,
                    mergeUpdatesWithInstalled = mergeUpdatesWithInstalled,
                    moveInstalledAppsToSettings = moveInstalledAppsToSettings,
                    autoFocusSearchOnTabTap = autoFocusSearchOnTabTap,
                    showAppPageBanners = showAppPageBanners,
                    showDownloadTimeRemaining = showDownloadTimeRemaining,
                    advancedGlassCustomization = advancedGlassCustomization,
                    sideNavBarEdge = sideNavBarEdge,
                    sideNavBarVerticalBias = sideNavBarVerticalBias,
                    isFoldableDeviceDetected = isFoldableDeviceDetected,
                    foldInnerLayoutMode = foldInnerLayoutMode,
                    foldDualTabDetailMode = foldDualTabDetailMode,
                    enableArchivedApps = enableArchivedApps,
                    performanceMode = performanceMode,
                    downloadNotificationsEnabled = downloadNotificationsEnabled,
                    recommendationNotificationsEnabled = recommendationNotificationsEnabled,
                    updateNotificationsEnabled = updateNotificationsEnabled,
                    autoUpdateAppsEnabled = autoUpdateAppsEnabled,
                    autoUpdateScope = autoUpdateScope,
                    autoUpdateSelectedPackages = autoUpdateSelectedPackages,
                    includeSideloadedUpdates = includeSideloadedUpdates,
                    autoDeleteApksAfterInstall = autoDeleteApksAfterInstall,
                    maxConcurrentDownloads = maxConcurrentDownloads
                )
            )
        }
        return customAvatarPath
    }

    internal fun resetForTesting() {
        synchronized(initLock) {
            initialized = false
            recommendationSettingListener = null
            downloadNotificationSettingListener = null
            updateNotificationSettingListener = null
            autoUpdateSettingListener = null
            includeSideloadedUpdatesListener = null
            downloadNetworkModeListener = null
            recommendationSettingChangeHookForTest = null
            downloadNotificationSettingChangeHookForTest = null
            updateNotificationSettingChangeHookForTest = null
            autoUpdateSettingChangeHookForTest = null
            AppLanguageManager.resetForTesting()
            synchronized(stateLock) {
                applySettings(AppSettingsState())
            }
        }
    }

    fun setDarkMode(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(stateLock) {
            if (_settings.value.isDarkMode == enabled) return
            updateSettings { it.copy(isDarkMode = enabled) }
            prefs(appContext).edit().putBoolean(KEY_IS_DARK_MODE, enabled).apply()
        }
    }

    fun updateNavBarConfig(
        context: Context,
        transform: (LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig
    ) {
        val appContext = context.applicationContext
        init(appContext)
        updateNavBarConfigInPrefs(prefs(appContext), transform)
    }

    internal fun updateNavBarConfigInPrefs(
        prefs: SharedPreferences,
        transform: (LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig
    ) {
        synchronized(stateLock) {
            val updated = clampNavBarConfig(transform(_settings.value.navBarConfig))
            if (updated == _settings.value.navBarConfig) return
            updateSettings { it.copy(navBarConfig = updated) }
            prefs.edit().apply {
                putNavBarConfig(updated)
            }.apply()
        }
    }

    fun setSideNavBarEdge(context: Context, edge: SideNavBarEdge) {
        val appContext = context.applicationContext
        init(appContext)
        setSideNavBarEdgeInPrefs(prefs(appContext), edge)
    }

    internal fun setSideNavBarEdgeInPrefs(
        prefs: SharedPreferences,
        edge: SideNavBarEdge
    ): Boolean {
        synchronized(stateLock) {
            if (_settings.value.sideNavBarEdge == edge) return false
            updateSettings { it.copy(sideNavBarEdge = edge) }
        }
        prefs.edit().putString(KEY_SIDE_NAV_BAR_EDGE, edge.name).apply()
        return true
    }

    fun setSideNavBarVerticalBias(context: Context, bias: Float) {
        val appContext = context.applicationContext
        init(appContext)
        setSideNavBarVerticalBiasInPrefs(prefs(appContext), bias)
    }

    fun onBookFoldableDetected(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        onBookFoldableDetectedInPrefs(prefs(appContext))
    }

    internal fun onBookFoldableDetectedInPrefs(sharedPrefs: SharedPreferences) {
        synchronized(stateLock) {
            val alreadyAppliedAutoSide = sharedPrefs.getBoolean(KEY_FOLD_AUTO_SIDE_APPLIED, false)
            val alreadyDetected = _settings.value.isFoldableDeviceDetected
            val shouldAutoSwitchSide = !alreadyAppliedAutoSide && !sharedPrefs.contains(KEY_NAV_BAR_POSITION)
            if (alreadyDetected && alreadyAppliedAutoSide) return

            val nextNav = if (shouldAutoSwitchSide) {
                _settings.value.navBarConfig.copy(barPosition = NavBarPosition.SIDE)
            } else {
                _settings.value.navBarConfig
            }
            updateSettings {
                it.copy(
                    isFoldableDeviceDetected = true,
                    navBarConfig = nextNav
                )
            }
            sharedPrefs.edit().apply {
                putBoolean(KEY_FOLDABLE_DETECTED, true)
                putBoolean(KEY_FOLD_AUTO_SIDE_APPLIED, true)
                if (shouldAutoSwitchSide) {
                    putString(KEY_NAV_BAR_POSITION, NavBarPosition.SIDE.name)
                }
            }.apply()
        }
    }

    fun setFoldInnerLayoutMode(context: Context, mode: FoldInnerLayoutMode) {
        val appContext = context.applicationContext
        init(appContext)
        setFoldInnerLayoutModeInPrefs(prefs(appContext), mode)
    }

    internal fun setFoldInnerLayoutModeInPrefs(sharedPrefs: SharedPreferences, mode: FoldInnerLayoutMode) {
        synchronized(stateLock) {
            if (_settings.value.foldInnerLayoutMode == mode) return
            updateSettings { it.copy(foldInnerLayoutMode = mode) }
            sharedPrefs.edit().putString(KEY_FOLD_INNER_LAYOUT_MODE, mode.name).apply()
        }
    }

    fun setFoldDualTabDetailMode(context: Context, mode: FoldDualTabDetailMode) {
        val appContext = context.applicationContext
        init(appContext)
        setFoldDualTabDetailModeInPrefs(prefs(appContext), mode)
    }

    internal fun setFoldDualTabDetailModeInPrefs(sharedPrefs: SharedPreferences, mode: FoldDualTabDetailMode) {
        synchronized(stateLock) {
            if (_settings.value.foldDualTabDetailMode == mode) return
            updateSettings { it.copy(foldDualTabDetailMode = mode) }
            sharedPrefs.edit().putString(KEY_FOLD_DUAL_TAB_DETAIL_MODE, mode.name).apply()
        }
    }

    internal fun setSideNavBarVerticalBiasInPrefs(
        prefs: SharedPreferences,
        bias: Float
    ): Boolean {
        val clamped = clampSideNavBarVerticalBias(bias)
        synchronized(stateLock) {
            if (_settings.value.sideNavBarVerticalBias == clamped) return false
            updateSettings { it.copy(sideNavBarVerticalBias = clamped) }
        }
        prefs.edit().putFloat(KEY_SIDE_NAV_BAR_VERTICAL_BIAS, clamped).apply()
        return true
    }

    internal fun clampSideNavBarVerticalBias(raw: Float): Float =
        if (raw.isFinite()) raw.coerceIn(0f, 1f) else DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS

    fun resetNavBarDefaults(context: Context) {
        updateNavBarConfig(context) { LiquidGlassNavBarConfig.Default }
    }

    fun updateLiquidGlassConfig(
        context: Context,
        transform: (LiquidGlassConfig) -> LiquidGlassConfig
    ) {
        val appContext = context.applicationContext
        init(appContext)
        updateLiquidGlassConfigInPrefs(prefs(appContext), transform)
    }

    internal fun updateLiquidGlassConfigInPrefs(
        prefs: SharedPreferences,
        transform: (LiquidGlassConfig) -> LiquidGlassConfig
    ) {
        synchronized(stateLock) {
            val updated = transform(_settings.value.liquidGlassConfig)
            if (updated == _settings.value.liquidGlassConfig) return
            updateSettings { it.copy(liquidGlassConfig = updated) }
            prefs.edit().apply {
                putLiquidGlassConfig(updated)
            }.apply()
        }
    }

    fun setApplyBarTuningToAll(context: Context, enabled: Boolean) {
        updateLiquidGlassConfig(context) { it.copy(applyBarTuningToAll = enabled) }
    }

    internal fun setApplyBarTuningToAllInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        updateLiquidGlassConfigInPrefs(prefs) { it.copy(applyBarTuningToAll = enabled) }
    }

    fun setAdvancedGlassCustomization(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setAdvancedGlassCustomizationInPrefs(prefs(appContext), enabled)
    }

    internal fun setAdvancedGlassCustomizationInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            val current = _settings.value
            if (current.advancedGlassCustomization == enabled &&
                current.liquidGlassConfig.advancedCustomizationEnabled == enabled
            ) {
                return
            }
            updateSettings {
                it.copy(
                    advancedGlassCustomization = enabled,
                    liquidGlassConfig = it.liquidGlassConfig.copy(
                        advancedCustomizationEnabled = enabled
                    )
                )
            }
            prefs.edit().putBoolean(KEY_ADVANCED_GLASS_CUSTOMIZATION, enabled).apply()
        }
    }

    fun setCustomSurfaceTuning(
        context: Context,
        section: GlassSurfaceSection,
        tuning: GlassSurfaceOpticalTuning?
    ) {
        val appContext = context.applicationContext
        init(appContext)
        setCustomSurfaceTuningInPrefs(prefs(appContext), section, tuning)
    }

    internal fun setCustomSurfaceTuningInPrefs(
        prefs: SharedPreferences,
        section: GlassSurfaceSection,
        tuning: GlassSurfaceOpticalTuning?
    ) {
        val clamped = tuning?.let { clampOpticalTuning(it) }
        updateLiquidGlassConfigInPrefs(prefs) { it.withCustomTuning(section, clamped) }
    }

    fun applyGlassPreset(context: Context, style: GlassSurfaceStyle) {
        val appContext = context.applicationContext
        init(appContext)
        applyGlassPresetInPrefs(prefs(appContext), style)
    }

    internal fun applyGlassPresetInPrefs(prefs: SharedPreferences, style: GlassSurfaceStyle) {
        val navStyle = when (style) {
            GlassSurfaceStyle.LIQUID_GLASS -> NavBarGlassStyle.LIQUID
            GlassSurfaceStyle.FROSTED -> NavBarGlassStyle.FROSTED
            GlassSurfaceStyle.SOLID -> NavBarGlassStyle.SOLID
        }
        synchronized(stateLock) {
            val current = _settings.value
            val updatedGlass = current.liquidGlassConfig.copy(
                buttonsAndPillsStyle = style,
                popupsAndMenusStyle = style,
                controlsStyle = style,
                cardsAndToolbarsStyle = style
            )
            val updatedNav = current.navBarConfig.copy(styleMode = navStyle)
            if (updatedGlass == current.liquidGlassConfig && updatedNav == current.navBarConfig) {
                return
            }
            updateSettings {
                it.copy(
                    liquidGlassConfig = updatedGlass,
                    navBarConfig = updatedNav
                )
            }
            prefs.edit().apply {
                putLiquidGlassConfig(updatedGlass)
                putNavBarConfig(updatedNav)
            }.apply()
        }
    }

    fun resetAllGlassDefaults(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        resetAllGlassDefaultsInPrefs(prefs(appContext))
    }

    internal fun resetAllGlassDefaultsInPrefs(prefs: SharedPreferences) {
        synchronized(stateLock) {
            val current = _settings.value
            val defaultGlass = LiquidGlassConfig.Default.copy(
                advancedCustomizationEnabled = current.advancedGlassCustomization
            )
            val defaultNav = LiquidGlassNavBarConfig.Default
            val defaultEdge = SideNavBarEdge.RIGHT
            val defaultBias = DEFAULT_SIDE_NAV_BAR_VERTICAL_BIAS
            if (current.liquidGlassConfig == defaultGlass &&
                current.navBarConfig == defaultNav &&
                current.sideNavBarEdge == defaultEdge &&
                current.sideNavBarVerticalBias == defaultBias
            ) {
                return
            }
            updateSettings {
                it.copy(
                    liquidGlassConfig = defaultGlass,
                    navBarConfig = defaultNav,
                    sideNavBarEdge = defaultEdge,
                    sideNavBarVerticalBias = defaultBias
                )
            }
            prefs.edit().apply {
                putLiquidGlassConfig(defaultGlass)
                putNavBarConfig(defaultNav)
                putString(KEY_SIDE_NAV_BAR_EDGE, defaultEdge.name)
                putFloat(KEY_SIDE_NAV_BAR_VERTICAL_BIAS, defaultBias)
            }.apply()
        }
    }

    fun setTabOrder(context: Context, order: List<AppTab>) {
        val appContext = context.applicationContext
        init(appContext)
        val normalized = normalizeTabOrder(order)
        synchronized(stateLock) {
            if (_settings.value.tabOrder == normalized) return
            updateSettings { it.copy(tabOrder = normalized) }
            prefs(appContext).edit()
                .putString(KEY_TAB_ORDER, normalized.joinToString(",") { it.id.toString() })
                .apply()
        }
    }

    fun moveTab(context: Context, fromIndex: Int, toIndex: Int) {
        val appContext = context.applicationContext
        init(appContext)
        val current = normalizeTabOrder(_settings.value.tabOrder)
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return
        }
        val mutable = current.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        setTabOrder(appContext, mutable)
    }

    fun resetTabOrder(context: Context) {
        setTabOrder(context, AppTab.DefaultOrder)
    }

    fun setStoreRegionMode(context: Context, mode: StoreRegionMode) {
        val appContext = context.applicationContext
        init(appContext)
        var changed = false
        synchronized(stateLock) {
            if (_settings.value.storeRegionMode != mode) {
                changed = true
                RegionManager.setMode(mode)
                updateSettings { it.copy(storeRegionMode = mode) }
                prefs(appContext).edit()
                    .putString(KEY_STORE_REGION_MODE, mode.name)
                    .apply()
            }
        }
        if (changed) {
            notifyStoreContextChanged()
        }
    }

    fun setAppLanguageTag(context: Context, languageTag: String) {
        val appContext = context.applicationContext
        init(appContext)
        val normalized = AppLanguageManager.normalizeTag(languageTag)
        var changed = false
        synchronized(stateLock) {
            val managerChanged = AppLanguageManager.setLanguage(appContext, normalized)
            if (managerChanged || _settings.value.appLanguageTag != normalized) {
                changed = true
                updateSettings { it.copy(appLanguageTag = normalized) }
            }
        }
        if (changed) {
            notifyStoreContextChanged()
        }
    }

    fun notifyStoreContextChanged() {
        runCatching { WebPlaySource.invalidateCaches() }
        _regionChangeCounter.update { it + 1 }
    }

    fun setSpeedLimitEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(stateLock) {
            val current = _settings.value
            if (current.isSpeedLimitEnabled == enabled && current.speedKbps in MIN_SPEED_KBPS..MAX_SPEED_KBPS) {
                return
            }
            val validKbps = current.resolvedSpeedKbps.coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
            val displayVal = kbpsToDisplayValue(validKbps, current.speedLimitUnit)
            updateSettings {
                it.copy(
                    isSpeedLimitEnabled = enabled,
                    speedKbps = validKbps,
                    speedLimitValue = displayVal
                )
            }
            prefs(appContext).edit()
                .putBoolean(KEY_SPEED_LIMIT_ENABLED, enabled)
                .putLong(KEY_SPEED_LIMIT_KBPS, validKbps)
                .putFloat(KEY_SPEED_LIMIT_VALUE, displayVal)
                .apply()
        }
    }

    /** Atomically updates canonical [kbps] (and optional display [unit]) with zero drift or reversion. */
    fun setSpeedLimitKbps(context: Context, kbps: Long, unit: SpeedUnit? = null) {
        val appContext = context.applicationContext
        init(appContext)
        val clampedKbps = kbps.coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
        synchronized(stateLock) {
            val current = _settings.value
            val targetUnit = unit ?: current.speedLimitUnit
            val displayVal = kbpsToDisplayValue(clampedKbps, targetUnit)
            if (current.speedKbps == clampedKbps &&
                current.speedLimitUnit == targetUnit &&
                current.speedLimitValue == displayVal
            ) {
                return
            }
            updateSettings {
                it.copy(
                    speedKbps = clampedKbps,
                    speedLimitValue = displayVal,
                    speedLimitUnit = targetUnit
                )
            }
            prefs(appContext).edit()
                .putLong(KEY_SPEED_LIMIT_KBPS, clampedKbps)
                .putFloat(KEY_SPEED_LIMIT_VALUE, displayVal)
                .putString(KEY_SPEED_LIMIT_UNIT, targetUnit.name)
                .apply()
        }
    }

    /** Atomically converts and switches display unit while preserving exact [speedKbps]. */
    fun switchSpeedLimitUnit(context: Context, targetUnit: SpeedUnit, overrideKbps: Long? = null) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(stateLock) {
            val current = _settings.value
            val canonicalKbps = (overrideKbps ?: current.resolvedSpeedKbps)
                .coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
            val convertedDisplay = kbpsToDisplayValue(canonicalKbps, targetUnit)
            if (current.speedKbps == canonicalKbps &&
                current.speedLimitUnit == targetUnit &&
                current.speedLimitValue == convertedDisplay
            ) {
                return
            }
            updateSettings {
                it.copy(
                    speedKbps = canonicalKbps,
                    speedLimitValue = convertedDisplay,
                    speedLimitUnit = targetUnit
                )
            }
            prefs(appContext).edit()
                .putLong(KEY_SPEED_LIMIT_KBPS, canonicalKbps)
                .putFloat(KEY_SPEED_LIMIT_VALUE, convertedDisplay)
                .putString(KEY_SPEED_LIMIT_UNIT, targetUnit.name)
                .apply()
        }
    }

    fun setSpeedLimitValue(context: Context, value: Float) {
        if (!value.isFinite()) return
        val appContext = context.applicationContext
        init(appContext)
        val targetUnit = synchronized(stateLock) { _settings.value.speedLimitUnit }
        val kbps = when (targetUnit) {
            SpeedUnit.MB_PER_SEC -> Math.round(value * 1024.0)
            SpeedUnit.KB_PER_SEC -> Math.round(value.toDouble())
        }.coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
        setSpeedLimitKbps(appContext, kbps, targetUnit)
    }

    fun setSpeedLimitUnit(context: Context, unit: SpeedUnit) {
        switchSpeedLimitUnit(context, unit)
    }

    private fun kbpsToDisplayValue(kbps: Long, unit: SpeedUnit): Float {
        val clamped = kbps.coerceIn(MIN_SPEED_KBPS, MAX_SPEED_KBPS)
        return when (unit) {
            SpeedUnit.MB_PER_SEC -> clamped.toFloat() / 1024f
            SpeedUnit.KB_PER_SEC -> clamped.toFloat()
        }
    }

    fun setDownloadSourceAutoMode(context: Context, auto: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        var changed = false
        synchronized(stateLock) {
            val current = _settings.value
            val normalizedSources = current.enabledDownloadSources.ifEmpty {
                DownloadSourceId.entries.toSet()
            }
            if (current.downloadSourceAutoMode != auto || normalizedSources != current.enabledDownloadSources) {
                changed = true
                updateSettings {
                    it.copy(
                        downloadSourceAutoMode = auto,
                        enabledDownloadSources = normalizedSources
                    )
                }
                prefs(appContext).edit()
                    .putBoolean(KEY_DOWNLOAD_SOURCE_AUTO, auto)
                    .putString(
                        KEY_DOWNLOAD_SOURCES_ENABLED,
                        normalizedSources.joinToString(",") { it.name }
                    )
                    .apply()
            }
        }
        if (changed) {
            DownloadLinkResolver.clearCache()
        }
    }

    fun setEnabledDownloadSources(context: Context, sources: Set<DownloadSourceId>) {
        if (sources.isEmpty()) return
        val appContext = context.applicationContext
        init(appContext)
        var changed = false
        synchronized(stateLock) {
            val current = _settings.value
            if (current.enabledDownloadSources != sources) {
                changed = true
                updateSettings { it.copy(enabledDownloadSources = sources) }
                prefs(appContext).edit()
                    .putString(
                        KEY_DOWNLOAD_SOURCES_ENABLED,
                        sources.joinToString(",") { it.name }
                    )
                    .apply()
            }
        }
        if (changed) {
            DownloadLinkResolver.clearCache()
        }
    }

    fun toggleDownloadSource(context: Context, source: DownloadSourceId) {
        val appContext = context.applicationContext
        init(appContext)
        var changed = false
        synchronized(stateLock) {
            val current = _settings.value
            val (nextAuto, nextEnabled) = computeToggledSources(
                currentAutoMode = current.downloadSourceAutoMode,
                currentEnabled = current.enabledDownloadSources,
                target = source
            )
            if (nextAuto != current.downloadSourceAutoMode || nextEnabled != current.enabledDownloadSources) {
                changed = true
                updateSettings {
                    it.copy(
                        downloadSourceAutoMode = nextAuto,
                        enabledDownloadSources = nextEnabled
                    )
                }
                prefs(appContext).edit()
                    .putBoolean(KEY_DOWNLOAD_SOURCE_AUTO, nextAuto)
                    .putString(
                        KEY_DOWNLOAD_SOURCES_ENABLED,
                        nextEnabled.joinToString(",") { it.name }
                    )
                    .apply()
            }
        }
        if (changed) {
            DownloadLinkResolver.clearCache()
        }
    }

    fun isSourceEnabled(source: DownloadSourceId): Boolean {
        val state = _settings.value
        if (state.downloadSourceAutoMode) return true
        return source in state.enabledDownloadSources
    }

    fun setDownloadNetworkMode(context: Context, mode: DownloadNetworkMode) {
        val appContext = context.applicationContext
        init(appContext)
        if (setDownloadNetworkModeInPrefs(prefs(appContext), mode)) {
            runCatching { downloadNetworkModeListener?.invoke(appContext, mode) }
        }
    }

    internal fun setDownloadNetworkModeInPrefs(
        prefs: SharedPreferences,
        mode: DownloadNetworkMode
    ): Boolean {
        synchronized(stateLock) {
            if (_settings.value.downloadNetworkMode == mode) return false
            updateSettings { it.copy(downloadNetworkMode = mode) }
            prefs.edit().putString(KEY_DOWNLOAD_NETWORK_MODE, mode.name).apply()
            return true
        }
    }

    fun setShowGoToPlayButton(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowGoToPlayButtonInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowGoToPlayButtonInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showGoToPlayButton == enabled) return
            updateSettings { it.copy(showGoToPlayButton = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_GO_TO_PLAY_BUTTON, enabled).apply()
        }
    }

    fun setExternalStoreTarget(context: Context, target: ExternalStoreTarget) {
        val appContext = context.applicationContext
        init(appContext)
        setExternalStoreTargetInPrefs(prefs(appContext), target)
    }

    internal fun setExternalStoreTargetInPrefs(
        prefs: SharedPreferences,
        target: ExternalStoreTarget
    ) {
        synchronized(stateLock) {
            if (_settings.value.externalStoreTarget == target) return
            updateSettings { it.copy(externalStoreTarget = target) }
            prefs.edit().putString(KEY_EXTERNAL_STORE_TARGET, target.storageKey).apply()
        }
    }

    fun setShowAppMirrorSelector(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowAppMirrorSelectorInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowAppMirrorSelectorInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showAppMirrorSelector == enabled) return
            updateSettings { it.copy(showAppMirrorSelector = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_APP_MIRROR_SELECTOR, enabled).apply()
        }
    }

    fun setShowVersionsButton(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowVersionsButtonInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowVersionsButtonInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showVersionsButton == enabled) return
            updateSettings { it.copy(showVersionsButton = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_VERSIONS_BUTTON, enabled).apply()
        }
    }

    fun setShowGitHubQuickButton(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowGitHubQuickButtonInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowGitHubQuickButtonInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showGitHubQuickButton == enabled) return
            updateSettings { it.copy(showGitHubQuickButton = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_GITHUB_QUICK_BUTTON, enabled).apply()
        }
    }

    fun setMergeUpdatesWithInstalled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setMergeUpdatesWithInstalledInPrefs(prefs(appContext), enabled)
    }

    internal fun setMergeUpdatesWithInstalledInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.mergeUpdatesWithInstalled == enabled) return
            updateSettings { it.copy(mergeUpdatesWithInstalled = enabled) }
            prefs.edit().putBoolean(KEY_MERGE_UPDATES_WITH_INSTALLED, enabled).apply()
        }
    }

    fun setMoveInstalledAppsToSettings(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setMoveInstalledAppsToSettingsInPrefs(prefs(appContext), enabled)
    }

    internal fun setMoveInstalledAppsToSettingsInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.moveInstalledAppsToSettings == enabled) return
            updateSettings { it.copy(moveInstalledAppsToSettings = enabled) }
            prefs.edit().putBoolean(KEY_MOVE_INSTALLED_APPS_TO_SETTINGS, enabled).apply()
        }
    }

    fun setAutoFocusSearchOnTabTap(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setAutoFocusSearchOnTabTapInPrefs(prefs(appContext), enabled)
    }

    internal fun setAutoFocusSearchOnTabTapInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.autoFocusSearchOnTabTap == enabled) return
            updateSettings { it.copy(autoFocusSearchOnTabTap = enabled) }
            prefs.edit().putBoolean(KEY_AUTO_FOCUS_SEARCH_ON_TAB_TAP, enabled).apply()
        }
    }

    fun setShowAppPageBanners(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowAppPageBannersInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowAppPageBannersInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showAppPageBanners == enabled) return
            updateSettings { it.copy(showAppPageBanners = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_APP_PAGE_BANNERS, enabled).apply()
        }
    }

    fun setShowDownloadTimeRemaining(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setShowDownloadTimeRemainingInPrefs(prefs(appContext), enabled)
    }

    internal fun setShowDownloadTimeRemainingInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.showDownloadTimeRemaining == enabled) return
            updateSettings { it.copy(showDownloadTimeRemaining = enabled) }
            prefs.edit().putBoolean(KEY_SHOW_DOWNLOAD_TIME_REMAINING, enabled).apply()
        }
    }

    fun setEnableArchivedApps(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        setEnableArchivedAppsInPrefs(prefs(appContext), enabled)
    }

    internal fun setEnableArchivedAppsInPrefs(prefs: SharedPreferences, enabled: Boolean) {
        synchronized(stateLock) {
            if (_settings.value.enableArchivedApps == enabled) return
            updateSettings { it.copy(enableArchivedApps = enabled) }
            prefs.edit().putBoolean(KEY_ENABLE_ARCHIVED_APPS, enabled).apply()
        }
    }

    fun setPerformanceMode(context: Context, mode: PerformanceMode) {
        val appContext = context.applicationContext
        init(appContext)
        setPerformanceModeInPrefs(prefs(appContext), mode)
    }

    internal fun setPerformanceModeInPrefs(prefs: SharedPreferences, mode: PerformanceMode) {
        synchronized(stateLock) {
            if (_settings.value.performanceMode == mode) return
            updateSettings { it.copy(performanceMode = mode) }
            prefs.edit().putString(KEY_PERFORMANCE_MODE, mode.name).apply()
        }
    }

    fun setDownloadNotificationsEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        if (setDownloadNotificationsEnabledInPrefs(prefs(appContext), enabled)) {
            runCatching { downloadNotificationSettingListener?.invoke(appContext, enabled) }
        }
    }

    internal fun setDownloadNotificationsEnabledInPrefs(
        prefs: SharedPreferences,
        enabled: Boolean
    ): Boolean {
        val changed = updateBooleanSettingInPrefs(
            prefs = prefs,
            key = KEY_DOWNLOAD_NOTIFICATIONS_ENABLED,
            enabled = enabled,
            currentValue = { it.downloadNotificationsEnabled },
            updateState = { state, value -> state.copy(downloadNotificationsEnabled = value) }
        )
        if (changed) {
            runCatching { downloadNotificationSettingChangeHookForTest?.invoke(enabled) }
        }
        return changed
    }

    fun setRecommendationNotificationsEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        if (setRecommendationNotificationsEnabledInPrefs(prefs(appContext), enabled)) {
            runCatching { recommendationSettingListener?.invoke(appContext, enabled) }
        }
    }

    internal fun setRecommendationNotificationsEnabledInPrefs(
        prefs: SharedPreferences,
        enabled: Boolean
    ): Boolean {
        val changed = updateBooleanSettingInPrefs(
            prefs = prefs,
            key = KEY_RECOMMENDATION_NOTIFICATIONS_ENABLED,
            enabled = enabled,
            currentValue = { it.recommendationNotificationsEnabled },
            updateState = { state, value -> state.copy(recommendationNotificationsEnabled = value) }
        )
        if (changed) {
            runCatching { recommendationSettingChangeHookForTest?.invoke(enabled) }
        }
        return changed
    }

    fun setUpdateNotificationsEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        if (setUpdateNotificationsEnabledInPrefs(prefs(appContext), enabled)) {
            runCatching { updateNotificationSettingListener?.invoke(appContext, enabled) }
        }
    }

    internal fun setUpdateNotificationsEnabledInPrefs(
        prefs: SharedPreferences,
        enabled: Boolean
    ): Boolean {
        val changed = updateBooleanSettingInPrefs(
            prefs = prefs,
            key = KEY_UPDATE_NOTIFICATIONS_ENABLED,
            enabled = enabled,
            currentValue = { it.updateNotificationsEnabled },
            updateState = { state, value -> state.copy(updateNotificationsEnabled = value) }
        )
        if (changed) {
            runCatching { updateNotificationSettingChangeHookForTest?.invoke(enabled) }
        }
        return changed
    }

    fun setAutoUpdateAppsEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        if (setAutoUpdateAppsEnabledInPrefs(prefs(appContext), enabled)) {
            runCatching { autoUpdateSettingListener?.invoke(appContext, enabled) }
        }
    }

    internal fun setAutoUpdateAppsEnabledInPrefs(
        prefs: SharedPreferences,
        enabled: Boolean
    ): Boolean {
        val changed = updateBooleanSettingInPrefs(
            prefs = prefs,
            key = KEY_AUTO_UPDATE_APPS_ENABLED,
            enabled = enabled,
            currentValue = { it.autoUpdateAppsEnabled },
            updateState = { state, value -> state.copy(autoUpdateAppsEnabled = value) }
        )
        if (changed) {
            runCatching { autoUpdateSettingChangeHookForTest?.invoke(enabled) }
        }
        return changed
    }

    fun setAutoUpdateScope(context: Context, scope: AutoUpdateScope) {
        val appContext = context.applicationContext
        init(appContext)
        setAutoUpdateScopeInPrefs(prefs(appContext), scope)
    }

    internal fun setAutoUpdateScopeInPrefs(
        prefs: SharedPreferences,
        scope: AutoUpdateScope
    ): Boolean {
        synchronized(stateLock) {
            if (_settings.value.autoUpdateScope == scope) return false
            updateSettings { it.copy(autoUpdateScope = scope) }
        }
        prefs.edit().putString(KEY_AUTO_UPDATE_SCOPE, scope.name).apply()
        return true
    }

    fun toggleAutoUpdatePackage(context: Context, packageName: String) {
        val appContext = context.applicationContext
        init(appContext)
        toggleAutoUpdatePackageInPrefs(prefs(appContext), packageName)
    }

    internal fun toggleAutoUpdatePackageInPrefs(
        prefs: SharedPreferences,
        packageName: String
    ): Boolean {
        val clean = packageName.trim()
        if (clean.isEmpty()) return false
        val updated = synchronized(stateLock) {
            val current = _settings.value.autoUpdateSelectedPackages
            val next = if (clean in current) current - clean else current + clean
            updateSettings { it.copy(autoUpdateSelectedPackages = next) }
            next
        }
        prefs.edit().putStringSet(KEY_AUTO_UPDATE_SELECTED_PACKAGES, HashSet(updated)).apply()
        return true
    }

    fun setAutoUpdateSelectedPackages(context: Context, packages: Set<String>) {
        val appContext = context.applicationContext
        init(appContext)
        setAutoUpdateSelectedPackagesInPrefs(prefs(appContext), packages)
    }

    internal fun setAutoUpdateSelectedPackagesInPrefs(
        prefs: SharedPreferences,
        packages: Set<String>
    ): Boolean {
        val clean = packages.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        synchronized(stateLock) {
            if (_settings.value.autoUpdateSelectedPackages == clean) return false
            updateSettings { it.copy(autoUpdateSelectedPackages = clean) }
        }
        prefs.edit().putStringSet(KEY_AUTO_UPDATE_SELECTED_PACKAGES, HashSet(clean)).apply()
        return true
    }

    fun setAutoDeleteApksAfterInstall(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        updateBooleanSettingInPrefs(
            prefs = prefs(appContext),
            key = KEY_AUTO_DELETE_APKS_AFTER_INSTALL,
            enabled = enabled,
            currentValue = { it.autoDeleteApksAfterInstall },
            updateState = { state, value -> state.copy(autoDeleteApksAfterInstall = value) }
        )
    }

    fun setMaxConcurrentDownloads(context: Context, maxConcurrent: Int) {
        val appContext = context.applicationContext
        init(appContext)
        val clamped = maxConcurrent.coerceIn(1, 5)
        synchronized(stateLock) {
            if (_settings.value.maxConcurrentDownloads == clamped) return
            updateSettings { it.copy(maxConcurrentDownloads = clamped) }
            prefs(appContext).edit().putInt(KEY_MAX_CONCURRENT_DOWNLOADS, clamped).apply()
        }
        runCatching { com.ios27.appstore.installer.root.InstallManager.onConcurrencyLimitChanged() }
    }

    fun setIncludeSideloadedUpdates(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        init(appContext)
        if (setIncludeSideloadedUpdatesInPrefs(prefs(appContext), enabled)) {
            runCatching { includeSideloadedUpdatesListener?.invoke(appContext, enabled) }
        }
    }

    internal fun setIncludeSideloadedUpdatesInPrefs(
        prefs: SharedPreferences,
        enabled: Boolean
    ): Boolean = updateBooleanSettingInPrefs(
        prefs = prefs,
        key = KEY_INCLUDE_SIDELOADED_UPDATES,
        enabled = enabled,
        currentValue = { it.includeSideloadedUpdates },
        updateState = { state, value -> state.copy(includeSideloadedUpdates = value) }
    )

    private inline fun updateBooleanSettingInPrefs(
        prefs: SharedPreferences,
        key: String,
        enabled: Boolean,
        currentValue: (AppSettingsState) -> Boolean,
        updateState: (AppSettingsState, Boolean) -> AppSettingsState
    ): Boolean = synchronized(stateLock) {
        if (currentValue(_settings.value) == enabled) {
            false
        } else {
            updateSettings { updateState(it, enabled) }
            prefs.edit().putBoolean(key, enabled).apply()
            true
        }
    }

    fun setCurrencyMode(context: Context, mode: StoreCurrencyMode) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(stateLock) {
            if (_settings.value.currencyMode == mode) return
            updateSettings { it.copy(currencyMode = mode) }
            prefs(appContext).edit()
                .putString(KEY_CURRENCY_MODE, mode.name)
                .apply()
        }
    }

    fun setCustomCurrencyCode(context: Context, code: String) {
        val appContext = context.applicationContext
        init(appContext)
        val resolved = CurrencyCatalog.findByCode(code) ?: return
        synchronized(stateLock) {
            val current = _settings.value
            if (current.currencyMode == StoreCurrencyMode.CUSTOM &&
                current.customCurrencyCode == resolved.code
            ) {
                return
            }
            updateSettings {
                it.copy(
                    currencyMode = StoreCurrencyMode.CUSTOM,
                    customCurrencyCode = resolved.code
                )
            }
            prefs(appContext).edit()
                .putString(KEY_CURRENCY_MODE, StoreCurrencyMode.CUSTOM.name)
                .putString(KEY_CUSTOM_CURRENCY_CODE, resolved.code)
                .apply()
        }
    }

    fun setPreferredTranslateLanguage(context: Context, code: String) {
        val appContext = context.applicationContext
        init(appContext)
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        val canonical = TranslationRepository.findLanguage(trimmed).code
        synchronized(stateLock) {
            if (_settings.value.preferredTranslateLangCode == canonical) return
            updateSettings { it.copy(preferredTranslateLangCode = canonical) }
            prefs(appContext).edit()
                .putString(KEY_PREFERRED_TRANSLATE_LANG_CODE, canonical)
                .apply()
        }
    }

    fun toggleFavoriteTranslateLanguage(context: Context, code: String) {
        val appContext = context.applicationContext
        init(appContext)
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        val canonical = TranslationRepository.findLanguage(trimmed).code
        synchronized(stateLock) {
            val current = _settings.value.favoriteTranslateLangCodes
            val next = if (canonical in current) {
                current - canonical
            } else {
                current + canonical
            }
            if (next == current) return
            updateSettings { it.copy(favoriteTranslateLangCodes = next) }
            prefs(appContext).edit()
                .putString(KEY_FAVORITE_TRANSLATE_LANG_CODES, next.joinToString(","))
                .apply()
        }
    }

    fun syncActiveAccountAvatar(context: Context, account: StoredPlayAccount?) {
        val appContext = context.applicationContext
        init(appContext)
        val nextUrl = account?.avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
        val nextName = account?.displayName?.trim()?.takeIf { it.isNotEmpty() }
        synchronized(stateLock) {
            updateSettings { state ->
                state.copy(
                    avatarConfig = state.avatarConfig.copy(
                        googlePlayAvatarUrl = nextUrl,
                        displayName = nextName
                    )
                )
            }
            prefs(appContext).edit().apply {
                if (nextUrl != null) putString(KEY_AVATAR_GOOGLE_URL, nextUrl)
                else remove(KEY_AVATAR_GOOGLE_URL)
                if (nextName != null) putString(KEY_AVATAR_DISPLAY_NAME, nextName)
                else remove(KEY_AVATAR_DISPLAY_NAME)
            }.apply()
        }
    }

    /**
     * Fetches the signed-in Google Play user's profile artwork and display name,
     * reading `session.userProfile` first and refreshing via `PlayClient.profile.me()`.
     */
    suspend fun syncGooglePlayAvatar(context: Context): Result<String?> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        init(appContext)
        avatarSyncMutex.withLock {
            try {
                val activeIdAtStart = GooglePlayAuthManager.activeAccountId.value
                val session = GooglePlayAuthManager.currentAuthenticatedSession(appContext)
                    ?: return@withLock Result.failure(
                        IllegalStateException("Sign in with Google to sync your profile photo.")
                    )

                var avatarUrl = session.userProfile?.artwork?.url
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                var displayName = session.userProfile?.name
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }

                val freshProfile = try {
                    val client = PlayClient(
                        engine = OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient),
                        sessions = PlaySessions { session }
                    )
                    client.profile.me()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PlayException) {
                    val isAuthRejection = e is PlayException.Unauthorized ||
                        (e is PlayException.AppNotPurchased && e.code == 403)
                    if (!isAuthRejection) throw e
                    val refreshed = GooglePlayAuthManager.refreshSessionIfNeeded(appContext, force = true)
                        .getOrNull()
                    if (refreshed != null) {
                        val retryClient = PlayClient(
                            engine = OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient),
                            sessions = PlaySessions { refreshed }
                        )
                        runCatching { retryClient.profile.me() }.getOrNull()
                    } else {
                        null
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "profile.me() failed", t)
                    null
                }

                freshProfile?.artwork?.url?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    avatarUrl = it
                }
                freshProfile?.name?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    displayName = it
                }

                val upgradedUrl = avatarUrl?.let { upgradePlayImageUrl(it, 256) }
                val targetAccountId = GooglePlayAuthManager.computeAccountId(session.email, session.gsfId)
                GooglePlayAuthManager.updateAccountMetadata(
                    context = appContext,
                    accountId = targetAccountId,
                    displayName = displayName,
                    avatarUrl = upgradedUrl
                )

                if (activeIdAtStart != null && GooglePlayAuthManager.activeAccountId.value != activeIdAtStart) {
                    return@withLock Result.success(upgradedUrl)
                }

                synchronized(stateLock) {
                    val existing = _settings.value.avatarConfig
                    val nextUrl = upgradedUrl ?: existing.googlePlayAvatarUrl
                    val nextName = displayName ?: existing.displayName
                    updateSettings { state ->
                        state.copy(
                            avatarConfig = state.avatarConfig.copy(
                                googlePlayAvatarUrl = nextUrl,
                                displayName = nextName
                            )
                        )
                    }
                    prefs(appContext).edit().apply {
                        if (nextUrl != null) putString(KEY_AVATAR_GOOGLE_URL, nextUrl)
                        else remove(KEY_AVATAR_GOOGLE_URL)
                        if (nextName != null) putString(KEY_AVATAR_DISPLAY_NAME, nextName)
                        else remove(KEY_AVATAR_DISPLAY_NAME)
                    }.apply()
                }
                Result.success(upgradedUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "syncGooglePlayAvatar failed", t)
                Result.failure(t)
            }
        }
    }

    /**
     * Copies/downsamples a user-picked image from [sourceUri] into internal app
     * storage (`files/avatars/custom_avatar_*.jpg`), cleans stale avatar files,
     * and activates it as the custom profile avatar.
     */
    suspend fun setCustomAvatarFromUri(context: Context, sourceUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            init(appContext)
            var destFile: File? = null
            try {
                val avatarsDir = File(appContext.filesDir, "avatars")
                if (!avatarsDir.exists() && !avatarsDir.mkdirs()) {
                    throw IOException("Unable to create avatars directory")
                }
                val target = File(avatarsDir, "custom_avatar_${System.currentTimeMillis()}.jpg")
                destFile = target

                val encoded = decodeAndWriteJpeg(appContext, sourceUri, target)
                if (!encoded) {
                    copyRawImageBytes(appContext, sourceUri, target)
                }

                if (!target.exists() || target.length() <= 0L) {
                    runCatching { target.delete() }
                    throw IOException("Selected image file is empty")
                }

                synchronized(stateLock) {
                    updateSettings { state ->
                        state.copy(
                            avatarConfig = state.avatarConfig.copy(
                                customAvatarPath = target.absolutePath,
                                customAvatarExists = true
                            )
                        )
                    }
                    prefs(appContext).edit()
                        .putString(KEY_AVATAR_CUSTOM_PATH, target.absolutePath)
                        .apply()
                }

                avatarsDir.listFiles()?.forEach { existing ->
                    if (existing.absolutePath != target.absolutePath) {
                        runCatching { existing.delete() }
                    }
                }
                Result.success(target.absolutePath)
            } catch (e: CancellationException) {
                destFile?.let { runCatching { it.delete() } }
                throw e
            } catch (t: Throwable) {
                destFile?.let { runCatching { it.delete() } }
                Log.w(TAG, "setCustomAvatarFromUri failed", t)
                Result.failure(t)
            }
        }

    fun removeCustomAvatar(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        val oldPath: String?
        synchronized(stateLock) {
            oldPath = _settings.value.avatarConfig.customAvatarPath
            updateSettings { state ->
                state.copy(
                    avatarConfig = state.avatarConfig.copy(
                        customAvatarPath = null,
                        customAvatarExists = false
                    )
                )
            }
            prefs(appContext).edit().remove(KEY_AVATAR_CUSTOM_PATH).apply()
        }
        repoScope.launch {
            if (!oldPath.isNullOrBlank()) {
                runCatching { File(oldPath).delete() }
            }
            runCatching {
                File(appContext.filesDir, "avatars").listFiles()?.forEach { it.delete() }
            }
        }
    }

    fun clearGooglePlayAvatar(context: Context) {
        val appContext = context.applicationContext
        init(appContext)
        synchronized(stateLock) {
            updateSettings { state ->
                state.copy(
                    avatarConfig = state.avatarConfig.copy(
                        googlePlayAvatarUrl = null,
                        displayName = null
                    )
                )
            }
            prefs(appContext).edit()
                .remove(KEY_AVATAR_GOOGLE_URL)
                .remove(KEY_AVATAR_DISPLAY_NAME)
                .apply()
        }
    }

    private fun decodeAndWriteJpeg(context: Context, sourceUri: Uri, target: File): Boolean {
        val bitmap: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, sourceUri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val width = info.size.width
                    val height = info.size.height
                    if (width > AVATAR_MAX_DIMENSION_PX || height > AVATAR_MAX_DIMENSION_PX) {
                        val scale = AVATAR_MAX_DIMENSION_PX.toFloat() / maxOf(width, height).toFloat()
                        decoder.setTargetSize(
                            (width * scale).toInt().coerceAtLeast(1),
                            (height * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
        } else {
            decodeWithBitmapFactory(context, sourceUri)
        }

        if (bitmap == null) return false
        return try {
            target.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.flush()
            }
            target.exists() && target.length() > 0L
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeWithBitmapFactory(context: Context, sourceUri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > AVATAR_MAX_DIMENSION_PX * 2 ||
            bounds.outHeight / sample > AVATAR_MAX_DIMENSION_PX * 2
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, opts)
        }
    }.getOrNull()

    private fun copyRawImageBytes(context: Context, sourceUri: Uri, target: File) {
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IOException("Cannot open selected image URI")
        var copied = 0L
        input.use { source ->
            target.outputStream().use { out ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read == -1) break
                    copied += read
                    if (copied > AVATAR_RAW_MAX_BYTES) {
                        throw IOException("Selected image exceeds maximum allowed size")
                    }
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
        }
        if (copied <= 0L) throw IOException("Selected image stream was empty")
    }

    private fun clampNavBarConfig(config: LiquidGlassNavBarConfig): LiquidGlassNavBarConfig {
        val defaults = LiquidGlassNavBarConfig.Default
        fun safeFloat(value: Float, fallback: Float, range: ClosedFloatingPointRange<Float>): Float =
            (if (value.isFinite()) value else fallback).coerceIn(range.start, range.endInclusive)

        return config.copy(
            blurRadiusDp = safeFloat(config.blurRadiusDp, defaults.blurRadiusDp, 0f..32f),
            refractionHeightDp = safeFloat(
                config.refractionHeightDp,
                defaults.refractionHeightDp,
                0f..48f
            ),
            refractionAmountDp = safeFloat(
                config.refractionAmountDp,
                defaults.refractionAmountDp,
                0f..64f
            ),
            tintOpacity = safeFloat(config.tintOpacity, defaults.tintOpacity, 0f..1f),
            barWidthLevel = config.barWidthLevel.coerceIn(
                LiquidGlassNavBarConfig.MIN_BAR_WIDTH_LEVEL,
                LiquidGlassNavBarConfig.MAX_BAR_WIDTH_LEVEL
            )
        )
    }

    internal fun clampOpticalTuning(tuning: GlassSurfaceOpticalTuning): GlassSurfaceOpticalTuning {
        val defaults = GlassSurfaceOpticalTuning.Default
        fun safeFloat(value: Float, fallback: Float, range: ClosedFloatingPointRange<Float>): Float =
            (if (value.isFinite()) value else fallback).coerceIn(range.start, range.endInclusive)

        return tuning.copy(
            blurRadiusDp = safeFloat(tuning.blurRadiusDp, defaults.blurRadiusDp, 0f..32f),
            refractionHeightDp = safeFloat(tuning.refractionHeightDp, defaults.refractionHeightDp, 0f..48f),
            refractionAmountDp = safeFloat(tuning.refractionAmountDp, defaults.refractionAmountDp, 0f..64f),
            tintOpacity = safeFloat(tuning.tintOpacity, defaults.tintOpacity, 0f..1f)
        )
    }

    internal fun serializeOpticalTuningJson(tuning: GlassSurfaceOpticalTuning): String {
        val c = clampOpticalTuning(tuning)
        return buildString(192) {
            append('{')
            append("\"blurRadiusDp\":").append(c.blurRadiusDp).append(',')
            append("\"refractionHeightDp\":").append(c.refractionHeightDp).append(',')
            append("\"refractionAmountDp\":").append(c.refractionAmountDp).append(',')
            append("\"tintOpacity\":").append(c.tintOpacity).append(',')
            append("\"glassGlow\":").append(c.glassGlow).append(',')
            append("\"edgeHighlight\":").append(c.edgeHighlight).append(',')
            append("\"chromaticAberration\":").append(c.chromaticAberration).append(',')
            append("\"depthEffect\":").append(c.depthEffect).append(',')
            append("\"vibrancy\":").append(c.vibrancy).append(',')
            append("\"shadowEnabled\":").append(c.shadowEnabled)
            append('}')
        }
    }

    internal fun parseOpticalTuningJson(raw: String?): GlassSurfaceOpticalTuning? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
            val body = trimmed.substring(1, trimmed.length - 1).trim()
            if (body.isEmpty()) return null
            val fields = HashMap<String, String>(12)
            for (entry in body.split(',')) {
                val sep = entry.indexOf(':')
                if (sep <= 0) continue
                val key = entry.substring(0, sep).trim().trim('"')
                val value = entry.substring(sep + 1).trim().trim('"')
                if (key.isNotEmpty()) fields[key] = value
            }
            if (fields.isEmpty()) return null
            val d = GlassSurfaceOpticalTuning.Default
            clampOpticalTuning(
                GlassSurfaceOpticalTuning(
                    blurRadiusDp = fields["blurRadiusDp"]?.toFloatOrNull() ?: d.blurRadiusDp,
                    refractionHeightDp = fields["refractionHeightDp"]?.toFloatOrNull() ?: d.refractionHeightDp,
                    refractionAmountDp = fields["refractionAmountDp"]?.toFloatOrNull() ?: d.refractionAmountDp,
                    tintOpacity = fields["tintOpacity"]?.toFloatOrNull() ?: d.tintOpacity,
                    glassGlow = fields["glassGlow"]?.toBooleanStrictOrNull() ?: d.glassGlow,
                    edgeHighlight = fields["edgeHighlight"]?.toBooleanStrictOrNull() ?: d.edgeHighlight,
                    chromaticAberration = fields["chromaticAberration"]?.toBooleanStrictOrNull() ?: d.chromaticAberration,
                    depthEffect = fields["depthEffect"]?.toBooleanStrictOrNull() ?: d.depthEffect,
                    vibrancy = fields["vibrancy"]?.toBooleanStrictOrNull() ?: d.vibrancy,
                    shadowEnabled = fields["shadowEnabled"]?.toBooleanStrictOrNull() ?: d.shadowEnabled
                )
            )
        }.getOrNull()
    }

    private fun parseTabOrder(raw: String?): List<AppTab> {
        if (raw.isNullOrBlank()) return AppTab.DefaultOrder
        val parsed = raw.split(',')
            .mapNotNull { token ->
                val id = token.trim().toIntOrNull() ?: return@mapNotNull null
                AppTab.entries.firstOrNull { it.id == id }
            }
        return normalizeTabOrder(parsed)
    }

    private fun normalizeTabOrder(order: List<AppTab>): List<AppTab> {
        val seen = LinkedHashSet<AppTab>(AppTab.DefaultOrder.size)
        for (tab in order) {
            seen.add(tab)
        }
        for (tab in AppTab.DefaultOrder) {
            seen.add(tab)
        }
        return seen.toList()
    }

    private fun SharedPreferences.Editor.putNavBarConfig(config: LiquidGlassNavBarConfig) {
        putString(KEY_NAV_STYLE, config.styleMode.name)
        putFloat(KEY_NAV_BLUR_DP, config.blurRadiusDp)
        putFloat(KEY_NAV_REFRACTION_HEIGHT_DP, config.refractionHeightDp)
        putFloat(KEY_NAV_REFRACTION_AMOUNT_DP, config.refractionAmountDp)
        putFloat(KEY_NAV_TINT_OPACITY, config.tintOpacity)
        putBoolean(KEY_NAV_GLASS_GLOW, config.glassGlow)
        putBoolean(KEY_NAV_EDGE_HIGHLIGHT, config.edgeHighlight)
        putBoolean(KEY_NAV_CHROMATIC_ABERRATION, config.chromaticAberration)
        putBoolean(KEY_NAV_DEPTH_EFFECT, config.depthEffect)
        putBoolean(KEY_NAV_VIBRANCY, config.vibrancy)
        putBoolean(KEY_NAV_SHADOW_ENABLED, config.shadowEnabled)
        putBoolean(KEY_NAV_LIQUID_SELECTION, config.liquidSelection)
        putBoolean(KEY_NAV_DEFAULT_ICON_COLOR, config.defaultIconColor)
        putString(KEY_NAV_BAR_POSITION, config.barPosition.name)
        putString(KEY_NAV_DISPLAY_MODE, config.displayMode.name)
        putInt(KEY_NAV_BAR_WIDTH_LEVEL, config.clampedBarWidthLevel)
    }

    private fun SharedPreferences.Editor.putLiquidGlassConfig(config: LiquidGlassConfig) {
        putString(KEY_GLASS_BUTTONS_STYLE, config.buttonsAndPillsStyle.name)
        putString(KEY_GLASS_POPUPS_STYLE, config.popupsAndMenusStyle.name)
        putString(KEY_GLASS_CONTROLS_STYLE, config.controlsStyle.name)
        putString(KEY_GLASS_CARDS_STYLE, config.cardsAndToolbarsStyle.name)
        putBoolean(KEY_GLASS_INTERACTIVE_DRAG, config.interactiveDragEnabled)
        putBoolean(KEY_GLASS_METABALL_CONTACT, config.metaballContactEnabled)
        putBoolean(KEY_GLASS_AUTO_FALLBACK, config.autoPerformanceFallback)
        putBoolean(KEY_GLASS_APPLY_BAR_TUNING_TO_ALL, config.applyBarTuningToAll)
        fun putOptionalTuning(key: String, tuning: GlassSurfaceOpticalTuning?) {
            if (tuning == null) remove(key) else putString(key, serializeOpticalTuningJson(tuning))
        }
        putOptionalTuning(KEY_GLASS_CUSTOM_BUTTONS_TUNING, config.customButtonsTuning)
        putOptionalTuning(KEY_GLASS_CUSTOM_POPUPS_TUNING, config.customPopupsTuning)
        putOptionalTuning(KEY_GLASS_CUSTOM_CONTROLS_TUNING, config.customControlsTuning)
        putOptionalTuning(KEY_GLASS_CUSTOM_CARDS_TUNING, config.customCardsTuning)
    }

    internal fun parseGlassSurfaceStyle(raw: String?): GlassSurfaceStyle {
        val trimmed = raw?.trim() ?: return GlassSurfaceStyle.LIQUID_GLASS
        return GlassSurfaceStyle.entries.firstOrNull {
            it.name.equals(trimmed, ignoreCase = true)
        } ?: GlassSurfaceStyle.LIQUID_GLASS
    }

    fun computeToggledSources(
        currentAutoMode: Boolean,
        currentEnabled: Set<DownloadSourceId>,
        target: DownloadSourceId
    ): Pair<Boolean, Set<DownloadSourceId>> {
        val base = currentEnabled.ifEmpty { DownloadSourceId.entries.toSet() }
        if (currentAutoMode) {
            val next = if (target in base) {
                if (base.size > 1) base - target else base
            } else {
                base + target
            }
            return false to next
        }
        val next = if (target in base) {
            if (base.size <= 1) base else base - target
        } else {
            base + target
        }
        return false to next
    }

    internal fun parseEnabledDownloadSources(raw: String?): Set<DownloadSourceId> {
        if (raw.isNullOrBlank()) return DownloadSourceId.entries.toSet()
        val parsed = raw.split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                DownloadSourceId.entries.firstOrNull { it.name == trimmed }
            }
            .toSet()
        return parsed.ifEmpty { DownloadSourceId.entries.toSet() }
    }

    internal fun parseFavoriteTranslateLangCodes(raw: String?): Set<String> {
        if (raw == null) return DEFAULT_FAVORITE_TRANSLATE_LANGS
        if (raw.isBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null else TranslationRepository.findLanguage(trimmed).code
            }
            .toCollection(LinkedHashSet())
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
