package com.ios27.appstore

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.RepositoryProvider
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.DeviceGlassCapabilities
import com.ios27.appstore.data.settings.LocalBatterySaverState
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.ThemeMode
import com.ios27.appstore.data.settings.resolveEffectiveLiquidGlassConfig
import com.ios27.appstore.navigation.AppNavigation
import com.ios27.appstore.notifications.DownloadNotificationHelper
import com.ios27.appstore.notifications.NotificationPermissionHelper
import com.ios27.appstore.notifications.UpdateNotificationScheduler
import com.ios27.appstore.ui.theme.AppTheme
import com.ios27.appstore.ui.theme.FoldableWindowState
import com.ios27.appstore.ui.theme.HingeGeometryDp
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.ProvideAppWindowLayout
import com.ios27.appstore.ui.theme.buildDeviceFingerprint
import com.ios27.appstore.ui.theme.evaluateFoldableWindowState
import com.ios27.appstore.ui.theme.hasHingeFeatureFlag
import com.ios27.appstore.ui.theme.hasHingeSensorHardware
import com.ios27.appstore.ui.theme.hasLargeBuiltInSecondaryDisplay
import java.util.Locale

/**
 * Single activity of the app.
 *
 * Owns the Compose host and translates incoming store deep links
 * (`market://details?id=<pkg>` and
 * `https://play.google.com/store/apps/details?id=<pkg>`) into the initial
 * detail route. New intents delivered while the activity is already alive are
 * handled through [onNewIntent]; a monotonically increasing token is used so
 * that even a repeated link for the same package re-seeds navigation.
 */
class MainActivity : ComponentActivity() {

    private var initialDetailPackage by mutableStateOf<String?>(null)
    private var deepLinkToken by mutableLongStateOf(0L)
    private var initialSearchQuery by mutableStateOf<String?>(null)
    private var searchDeepLinkToken by mutableLongStateOf(0L)
    private var openUpdatesSheetToken by mutableLongStateOf(0L)
    private var systemConfigVersion by mutableLongStateOf(0L)

    private val postNotificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            DownloadNotificationHelper.syncActiveNotificationsOnPermissionGranted(applicationContext)
            UpdateNotificationScheduler.onPermissionGranted(applicationContext)
        }
    }

    /**
     * Prompts for Android 13+ notification permission when not yet granted.
     * Safe to invoke from settings toggles or app-level permission triggers.
     */
    fun requestPostNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // True edge-to-edge: transparent system bars, content flows behind them.
        // Screens/overlays opt back in with statusBarsPadding()/navigationBarsPadding().
        enableEdgeToEdge()
        if (resources.configuration.smallestScreenWidthDp >= 580) {
            runCatching { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER }
        }
        requestHighestRefreshRate()
        SettingsRepository.init(applicationContext)
        NetworkMonitor.init(applicationContext)
        AppVisibilityManager.init(applicationContext)
        IgnoredUpdatesManager.init(applicationContext)
        BatterySaverManager.init(applicationContext)
        initialDetailPackage = extractPackage(intent)
        if (initialDetailPackage == null) {
            val q = extractSearchQuery(intent)
            if (!q.isNullOrBlank()) {
                initialSearchQuery = q
                searchDeepLinkToken += 1L
            }
        }
        if (savedInstanceState == null && shouldOpenUpdatesSheet(intent)) {
            openUpdatesSheetToken += 1L
        }
        val repository = RepositoryProvider.repository(applicationContext)

        setContent {
            val appSettings by SettingsRepository.settings.collectAsState()
            val themeMode by SettingsRepository.themeModeFlow.collectAsState()
            val storedGlassConfig by SettingsRepository.liquidGlassFlow.collectAsState()
            val navBarConfig by SettingsRepository.glassNavBarFlow.collectAsState()
            val batterySaverState by BatterySaverManager.state.collectAsState()
            val languageTag by AppLanguageManager.currentLanguageTagFlow.collectAsState()
            val capabilities = remember(applicationContext) {
                DeviceGlassCapabilities.detect(applicationContext)
            }
            val effectiveGlassConfig = remember(
                storedGlassConfig,
                navBarConfig,
                capabilities,
                batterySaverState,
                appSettings.performanceMode
            ) {
                resolveEffectiveLiquidGlassConfig(
                    stored = storedGlassConfig,
                    navBar = navBarConfig,
                    capabilities = capabilities,
                    batterySaverState = batterySaverState,
                    performanceMode = appSettings.performanceMode
                )
            }
            val localizedContext = remember(this@MainActivity, languageTag, systemConfigVersion) {
                AppLanguageManager.createLocalizedContext(this@MainActivity, languageTag)
            }
            val effectiveLocale = remember(localizedContext, languageTag, systemConfigVersion) {
                AppLanguageManager.effectiveLocale(localizedContext, languageTag)
            }
            val isRtl = remember(languageTag, effectiveLocale) {
                AppLanguageManager.isRtl(languageTag, effectiveLocale)
            }
            val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val isDarkMode = themeMode == ThemeMode.DARK
            val density = LocalDensity.current
            val hasHingeFeature = remember(applicationContext) { hasHingeFeatureFlag(applicationContext) }
            val hasHingeSensorHw = remember(applicationContext) { hasHingeSensorHardware(applicationContext) }
            val hasHingeSensor = hasHingeFeature || hasHingeSensorHw
            val deviceFingerprint = remember { buildDeviceFingerprint() }
            val hasLargeSecondaryDisplay = remember(applicationContext) {
                hasLargeBuiltInSecondaryDisplay(applicationContext)
            }
            var liveFoldingFeature by remember { mutableStateOf<FoldingFeature?>(null) }
            LaunchedEffect(this@MainActivity) {
                runCatching {
                    WindowInfoTracker.getOrCreate(this@MainActivity)
                        .windowLayoutInfo(this@MainActivity)
                        .collect { layoutInfo ->
                            liveFoldingFeature = layoutInfo.displayFeatures
                                .filterIsInstance<FoldingFeature>()
                                .firstOrNull()
                        }
                }
            }
            val liveHingeDp = remember(liveFoldingFeature, density) {
                liveFoldingFeature?.let { feature ->
                    val b = feature.bounds
                    with(density) {
                        HingeGeometryDp(
                            leftDp = b.left.toDp(),
                            rightDp = b.right.toDp(),
                            widthDp = b.width().toDp(),
                            isVertical = feature.orientation == FoldingFeature.Orientation.VERTICAL,
                            isSeparating = feature.isSeparating
                        )
                    }
                }
            }
            val foldableStateResolver = remember(
                appSettings.isFoldableDeviceDetected,
                hasHingeSensor,
                deviceFingerprint,
                hasLargeSecondaryDisplay,
                liveHingeDp
            ) {
                { liveWidthDp: androidx.compose.ui.unit.Dp, liveHeightDp: androidx.compose.ui.unit.Dp ->
                    evaluateFoldableWindowState(
                        persistedFoldableDetected = appSettings.isFoldableDeviceDetected,
                        hasHingeSensor = hasHingeSensor,
                        deviceFingerprint = deviceFingerprint,
                        windowWidthDp = liveWidthDp,
                        windowHeightDp = liveHeightDp,
                        hasLargeSecondaryDisplay = hasLargeSecondaryDisplay,
                        liveHinge = liveHingeDp
                    )
                }
            }
            LaunchedEffect(Unit) {
                NotificationPermissionHelper.permissionRequests.collect {
                    requestPostNotificationsPermission()
                }
            }
            LaunchedEffect(isDarkMode) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDarkMode
                    isAppearanceLightNavigationBars = !isDarkMode
                }
            }
            CompositionLocalProvider(
                LocalLiquidGlassConfig provides effectiveGlassConfig,
                LocalBatterySaverState provides batterySaverState,
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalLayoutDirection provides layoutDirection
            ) {
                AppTheme(darkTheme = isDarkMode) {
                    ProvideAppWindowLayout(
                        navBarConfig = effectiveGlassConfig.navBarConfig,
                        sideNavBarEdge = appSettings.sideNavBarEdge,
                        sideNavBarVerticalBias = appSettings.sideNavBarVerticalBias,
                        foldableStateResolver = foldableStateResolver,
                        onFoldableStateChanged = { state, liveW, liveH ->
                            android.util.Log.d(
                                "FoldableDetect",
                                "hingeFeature=$hasHingeFeature hingeSensor=$hasHingeSensorHw " +
                                    "wideDisp=$hasLargeSecondaryDisplay feature=${liveHingeDp != null} " +
                                    "w=$liveW h=$liveH bookFold=${state.isBookFoldableDevice} " +
                                    "unfolded=${state.isUnfoldedInnerDisplay}"
                            )
                            if (state.isBookFoldableDevice && !appSettings.isFoldableDeviceDetected) {
                                SettingsRepository.onBookFoldableDetected(applicationContext)
                            }
                        },
                        foldInnerLayoutMode = appSettings.foldInnerLayoutMode,
                        foldDualTabDetailMode = appSettings.foldDualTabDetailMode
                    ) {
                        AppNavigation(
                            repository = repository,
                            initialDetailPackage = initialDetailPackage,
                            deepLinkVersion = deepLinkToken,
                            initialSearchQuery = initialSearchQuery,
                            searchDeepLinkVersion = searchDeepLinkToken,
                            openUpdatesSheetVersion = openUpdatesSheetToken,
                        )
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.smallestScreenWidthDp >= 580 &&
            requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        ) {
            runCatching { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER }
        }
        systemConfigVersion += 1L
    }

    override fun onResume() {
        super.onResume()
        com.ios27.appstore.installer.root.InstallResultReceiver.onActivityResumed(this)
    }

    override fun onPause() {
        com.ios27.appstore.installer.root.InstallResultReceiver.onActivityPaused(this)
        super.onPause()
    }

    override fun onDestroy() {
        com.ios27.appstore.installer.root.InstallResultReceiver.onActivityPaused(this)
        super.onDestroy()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestHighestRefreshRate()
    }

    /**
     * Selects the display mode matching the current physical resolution with the
     * highest supported refresh rate (e.g. 120Hz) so adaptive panels do not
     * stay throttled at 60Hz.
     */
    private fun requestHighestRefreshRate() {
        val activeDisplay = window.decorView.display ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return
        val currentMode = activeDisplay.mode
        val bestMode = activeDisplay.supportedModes
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: return
        if (window.attributes.preferredDisplayModeId != bestMode.modeId) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pkg = extractPackage(intent)
        if (!pkg.isNullOrBlank()) {
            initialDetailPackage = pkg
            deepLinkToken += 1L
        } else {
            val query = extractSearchQuery(intent)
            if (!query.isNullOrBlank()) {
                initialSearchQuery = query
                searchDeepLinkToken += 1L
            }
        }
        if (shouldOpenUpdatesSheet(intent)) {
            openUpdatesSheetToken += 1L
        }
    }

    companion object {

        const val EXTRA_OPEN_PACKAGE_NAME = NotificationPermissionHelper.EXTRA_OPEN_PACKAGE_NAME
        const val EXTRA_OPEN_UPDATES_SHEET = NotificationPermissionHelper.EXTRA_OPEN_UPDATES_SHEET
        private const val PLAY_HOST = "play.google.com"
        private val VALID_PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

        private fun sanitizePackageName(raw: String?): String? {
            val clean = raw?.trim().orEmpty()
            if (clean.length !in 3..180) return null
            return clean.takeIf { VALID_PACKAGE_REGEX.matches(it) }
        }

        private fun sanitizeSearchQuery(raw: String?): String? {
            val clean = raw?.trim()
                ?.replace(Regex("[\\p{Cntrl}]+"), " ")
                ?.replace(Regex("\\s+"), " ")
                ?.take(120)
                ?.trim()
                .orEmpty()
            return clean.takeIf { it.isNotEmpty() }
        }

        /** Returns `true` when [intent] was launched from a grouped updates notification. */
        @JvmStatic
        fun shouldOpenUpdatesSheet(intent: Intent?): Boolean =
            intent?.getBooleanExtra(EXTRA_OPEN_UPDATES_SHEET, false) == true

        /**
         * Extracts a sanitized package name from [EXTRA_OPEN_PACKAGE_NAME] or supported
         * `market://` / `play.google.com` links (`details?id=` or `search?q=pname:`).
         */
        @JvmStatic
        fun extractPackage(intent: Intent?): String? {
            sanitizePackageName(intent?.getStringExtra(EXTRA_OPEN_PACKAGE_NAME))?.let { return it }

            val data: Uri = intent?.data ?: return null
            val scheme = data.scheme?.lowercase(Locale.ROOT)
            val host = data.host?.lowercase(Locale.ROOT)

            val isMarket = scheme == "market" &&
                (host == "details" || host == "apps" || host == "search")
            val isPlay = (scheme == "https" || scheme == "http") && host == PLAY_HOST
            val raw = data.toString()
            val isStringMatch = raw.startsWith("market://", ignoreCase = true) ||
                raw.contains("$PLAY_HOST/store/apps/details", ignoreCase = true)

            if (!isMarket && !isPlay && !isStringMatch) return null

            sanitizePackageName(data.getQueryParameter("id"))?.let { return it }

            // Handle market://search?q=pname:<packageName> links as direct app detail targets.
            val q = data.getQueryParameter("q")?.trim().orEmpty()
            if (q.startsWith("pname:", ignoreCase = true)) {
                return sanitizePackageName(q.substringAfter(':'))
            }
            return null
        }

        /**
         * Extracts a sanitized search query from `market://search?q=` or
         * `https://play.google.com/store/search?q=`.
         */
        @JvmStatic
        fun extractSearchQuery(intent: Intent?): String? {
            val data: Uri = intent?.data ?: return null
            val scheme = data.scheme?.lowercase(Locale.ROOT)
            val host = data.host?.lowercase(Locale.ROOT)
            val path = data.path?.lowercase(Locale.ROOT).orEmpty()

            val isMarketSearch = scheme == "market" && host == "search"
            val isPlaySearch = (scheme == "https" || scheme == "http") &&
                host == PLAY_HOST &&
                path.startsWith("/store/search")

            if (!isMarketSearch && !isPlaySearch) return null
            val rawQ = data.getQueryParameter("q")?.trim().orEmpty()
            if (rawQ.startsWith("pname:", ignoreCase = true)) return null
            val stripped = if (rawQ.startsWith("pub:", ignoreCase = true)) {
                rawQ.substringAfter(':').trim()
            } else {
                rawQ
            }
            return sanitizeSearchQuery(stripped)
        }
    }
}
