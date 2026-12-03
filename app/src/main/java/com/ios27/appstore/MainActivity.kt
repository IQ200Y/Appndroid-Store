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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.repository.RepositoryProvider
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.BatterySaverManager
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
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.ios27.appstore.ui.theme.ProvideAppWindowLayout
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
        if (resources.configuration.smallestScreenWidthDp >= 600) {
            runCatching { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER }
        }
        requestHighestRefreshRate()
        SettingsRepository.init(applicationContext)
        NetworkMonitor.init(applicationContext)
        AppVisibilityManager.init(applicationContext)
        BatterySaverManager.init(applicationContext)
        initialDetailPackage = extractPackage(intent)
        if (savedInstanceState == null && shouldOpenUpdatesSheet(intent)) {
            openUpdatesSheetToken += 1L
        }
        val repository = RepositoryProvider.repository(applicationContext)

        setContent {
            val themeMode by SettingsRepository.themeModeFlow.collectAsState()
            val storedGlassConfig by SettingsRepository.liquidGlassFlow.collectAsState()
            val navBarConfig by SettingsRepository.glassNavBarFlow.collectAsState()
            val batterySaverState by BatterySaverManager.state.collectAsState()
            val languageTag by AppLanguageManager.currentLanguageTagFlow.collectAsState()
            val capabilities = remember(applicationContext) {
                DeviceGlassCapabilities.detect(applicationContext)
            }
            val effectiveGlassConfig = remember(storedGlassConfig, navBarConfig, capabilities, batterySaverState) {
                resolveEffectiveLiquidGlassConfig(
                    stored = storedGlassConfig,
                    navBar = navBarConfig,
                    capabilities = capabilities,
                    batterySaverState = batterySaverState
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
            LaunchedEffect(Unit) {
                NotificationPermissionHelper.permissionRequests.collect {
                    requestPostNotificationsPermission()
                }
            }
            LaunchedEffect(isDarkMode) {
                WindowCompat.getInsetsController(window, window.decorView)?.apply {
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
                    ProvideAppWindowLayout(navBarConfig = effectiveGlassConfig.navBarConfig) {
                        AppNavigation(
                            repository = repository,
                            initialDetailPackage = initialDetailPackage,
                            deepLinkVersion = deepLinkToken,
                            openUpdatesSheetVersion = openUpdatesSheetToken,
                        )
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.smallestScreenWidthDp >= 600 &&
            requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        ) {
            runCatching { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER }
        }
        if (AppLanguageManager.currentLanguageTag.isEmpty()) {
            systemConfigVersion += 1L
        }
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
        }
        if (shouldOpenUpdatesSheet(intent)) {
            openUpdatesSheetToken += 1L
        }
    }

    companion object {

        const val EXTRA_OPEN_PACKAGE_NAME = NotificationPermissionHelper.EXTRA_OPEN_PACKAGE_NAME
        const val EXTRA_OPEN_UPDATES_SHEET = NotificationPermissionHelper.EXTRA_OPEN_UPDATES_SHEET
        private const val PLAY_HOST = "play.google.com"

        /** Returns `true` when [intent] was launched from a grouped updates notification. */
        @JvmStatic
        fun shouldOpenUpdatesSheet(intent: Intent?): Boolean =
            intent?.getBooleanExtra(EXTRA_OPEN_UPDATES_SHEET, false) == true

        /**
         * Extracts a target package name from [EXTRA_OPEN_PACKAGE_NAME] (notification taps)
         * or the `id` query parameter of a supported store link.
         * Returns null for unrelated intents, malformed data, or links with no
         * package id, so callers can simply ignore the result.
         */
        @JvmStatic
        fun extractPackage(intent: Intent?): String? {
            val directPkg = intent?.getStringExtra(EXTRA_OPEN_PACKAGE_NAME)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (directPkg != null) return directPkg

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

            return data.getQueryParameter("id")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    }
}
