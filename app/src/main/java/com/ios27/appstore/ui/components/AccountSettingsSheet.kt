package com.ios27.appstore.ui.components

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ios27.appstore.BuildConfig
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.ExternalStoreLinkResolver
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AppSettingsState
import com.ios27.appstore.data.settings.AppVisibilityManager
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.ExternalStoreTarget
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.PurchasesUiState
import com.ios27.appstore.data.settings.StoreRegionMode
import com.ios27.appstore.data.settings.StoredPlayAccount
import com.ios27.appstore.data.updates.StoreSelfUpdateManager
import com.ios27.appstore.installer.root.InstallerMode
import com.ios27.appstore.installer.root.InstallerStatus
import com.ios27.appstore.ui.screens.AccountSettingsViewModel
import com.ios27.appstore.ui.theme.AppColors
import com.ios27.appstore.ui.theme.AppTypography
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalAppWindowLayout
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SettingsRoute(val depth: Int, val titleRes: Int) {
    Main(0, R.string.settings_account),
    LiquidGlassHub(1, R.string.settings_liquid_glass_effects),
    BatterySaver(1, R.string.battery_saver_title),
    AppIcon(1, R.string.app_icon_title),
    InstalledApps(1, R.string.settings_installed),
    PurchasedApps(1, R.string.settings_purchased),
    HiddenApps(1, R.string.hidden_and_muted_apps_title),
    StoreCurrency(1, R.string.settings_region_and_currency),
    DownloadPreferences(1, R.string.settings_download_preferences),
    LimitDownloadSpeed(2, R.string.settings_limit_download_speed),
    AutoUpdateApps(2, R.string.settings_auto_update_apps_title),
    DownloadSources(1, R.string.settings_download_sources),
    DownloadQueue(1, R.string.download_queue_title),
    ApkStorage(1, R.string.settings_apk_storage),
    AppPageButtons(1, R.string.settings_app_page_buttons),
    AdvancedSettings(1, R.string.settings_advanced),
    AdvancedSources(2, R.string.settings_advanced_sources),
    AvailabilityAlerts(1, R.string.availability_screen_title),
    Credits(1, R.string.settings_credits)
}

@Composable
internal fun SettingsRoute.localizedTitle(): String = stringResource(titleRes)

internal val IosSettingsCardShape = RoundedCornerShape(22.dp)
internal val IosBlue = Color(0xFF007AFF)
internal val IosGreen = Color(0xFF34C759)
internal val IosRed = Color(0xFFFF3B30)
internal val IosOrange = Color(0xFFFF9500)

/**
 * In-window expandable iOS 27 Account & Settings hub overlay.
 *
 * Opens smoothly as a partial ~84% modal sheet with 28.dp rounded top corners
 * and expands seamlessly to 100% fullscreen edge-to-edge under the status bar
 * as the user scrolls or drags upward. Uses an in-window Compose overlay (never
 * a separate `Dialog` window) so Kyant0 Backdrop and Haze blur stay live.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun AccountSettingsSheet(
    visible: Boolean,
    updates: List<AppInfo>,
    repository: AppRepository,
    onDismiss: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    onUpdate: (AppInfo) -> Unit,
    onUpdateAll: () -> Unit,
    onOpenApp: (AppInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val owner = (context.findSettingsActivity() as? ViewModelStoreOwner)
        ?: LocalViewModelStoreOwner.current
        ?: error("No ViewModelStoreOwner available for AccountSettingsViewModel")
    val viewModelKey = remember(repository) { "account-settings-${System.identityHashCode(repository)}" }
    val viewModel: AccountSettingsViewModel = viewModel(
        viewModelStoreOwner = owner,
        key = viewModelKey,
        factory = remember(application, repository) {
            AccountSettingsViewModel.factory(application, repository)
        }
    )

    val settingsState by viewModel.settingsState.collectAsState()
    val purchasesState by viewModel.purchasesState.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val installerStatus by viewModel.installerStatus.collectAsState()
    val downloadedApksBytes by viewModel.downloadedApksBytes.collectAsState()
    val savedAccounts by viewModel.savedAccounts.collectAsState()
    val activeAccountId by viewModel.activeAccountId.collectAsState()
    val accountCountryName by viewModel.accountCountryName.collectAsState()
    val currencyRates by viewModel.currencyRates.collectAsState()
    val sourceHealth by viewModel.sourceHealth.collectAsState()
    val isTestingSources by viewModel.isTestingSources.collectAsState()

    val layout = LocalAppWindowLayout.current
    val colors = LocalAppColors.current
    val isDark = colors.isDark
    val canvasBackground = if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current

    var currentRoute by remember { mutableStateOf(SettingsRoute.Main) }
    var showSignInSheet by remember { mutableStateOf(false) }
    var renderSignInSheet by remember { mutableStateOf(false) }
    var activeInfoMode by remember { mutableStateOf<InstallerMode?>(null) }
    var showResetGlassHubConfirm by remember { mutableStateOf(false) }
    val resetGlassHubAnchor = rememberIosMorphMenuAnchor()
    val morphController = rememberIosMorphMenuController()

    val presentation = remember { Animatable(0f) }
    val expansion = remember { Animatable(0f) }
    val dismissDragPx = remember { Animatable(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(visible) {
        if (visible) {
            viewModel.refreshInstallerStatus()
            viewModel.refreshDownloadedApksSize()
            settleJob?.cancel()
            dismissDragPx.snapTo(0f)
            presentation.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = 360f
                )
            )
        } else {
            settleJob?.cancel()
            presentation.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
            )
            expansion.snapTo(0f)
            dismissDragPx.snapTo(0f)
            currentRoute = SettingsRoute.Main
            activeInfoMode = null
            showResetGlassHubConfirm = false
            showSignInSheet = false
            renderSignInSheet = false
            morphController.dismissActive()
            onExitAnimationFinished()
        }
    }

    // Auto-expand smoothly to fullscreen when entering a sub-page on phone.
    LaunchedEffect(currentRoute, layout.isTablet) {
        if (currentRoute != SettingsRoute.LiquidGlassHub && showResetGlassHubConfirm) {
            showResetGlassHubConfirm = false
        }
        if (!layout.isTablet && currentRoute != SettingsRoute.Main && expansion.value < 0.99f) {
            settleJob?.cancel()
            settleJob = scope.launch {
                expansion.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 360f)
                )
            }
        }
    }

    // Keep status-bar icon contrast matched to scrim (dark background) vs expanded Light sheet on phone.
    val expandedLightStatus = !layout.isTablet && !isDark && expansion.value >= 0.70f && visible
    LaunchedEffect(visible, layout.isTablet, isDark, expandedLightStatus) {
        if (!visible) return@LaunchedEffect
        val window = view.context.findSettingsActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = if (layout.isTablet) !isDark else expandedLightStatus
    }
    DisposableEffect(isDark) {
        onDispose {
            val window = view.context.findSettingsActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !isDark
        }
    }

    BackHandler(enabled = visible) {
        when {
            showSignInSheet -> showSignInSheet = false
            showResetGlassHubConfirm -> showResetGlassHubConfirm = false
            activeInfoMode != null -> activeInfoMode = null
            morphController.isActive -> morphController.dismissActive()
            currentRoute == SettingsRoute.LimitDownloadSpeed -> currentRoute = SettingsRoute.DownloadPreferences
            currentRoute == SettingsRoute.AutoUpdateApps -> currentRoute = SettingsRoute.DownloadPreferences
            currentRoute == SettingsRoute.AdvancedSources -> currentRoute = SettingsRoute.AdvancedSettings
            currentRoute != SettingsRoute.Main -> currentRoute = SettingsRoute.Main
            else -> onDismiss()
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val restTopPx = containerHeightPx * 0.16f // Opens at ~84% screen height
        val expandRangePx = restTopPx.coerceAtLeast(1f)
        val dismissThresholdPx = with(density) { 112.dp.toPx() }

        fun applyDragDelta(dy: Float): Float {
            if (dy == 0f) return 0f
            settleJob?.cancel()
            var consumed = 0f
            if (dy < 0f) {
                var remainingUp = -dy
                if (dismissDragPx.value > 0f) {
                    val used = minOf(remainingUp, dismissDragPx.value)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo((dismissDragPx.value - used).coerceAtLeast(0f))
                    }
                    remainingUp -= used
                    consumed -= used
                }
                if (remainingUp > 0f && expansion.value < 1f) {
                    val remainingExpandPx = (1f - expansion.value) * expandRangePx
                    val used = minOf(remainingUp, remainingExpandPx)
                    val next = (expansion.value + used / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        expansion.snapTo(next)
                    }
                    consumed -= used
                }
            } else {
                var remainingDown = dy
                if (expansion.value > 0f) {
                    val currentExpandPx = expansion.value * expandRangePx
                    val used = minOf(remainingDown, currentExpandPx)
                    val next = (expansion.value - used / expandRangePx).coerceIn(0f, 1f)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        expansion.snapTo(next)
                    }
                    remainingDown -= used
                    consumed += used
                }
                if (remainingDown > 0f) {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dismissDragPx.snapTo(dismissDragPx.value + remainingDown * 0.88f)
                    }
                    consumed += remainingDown
                }
            }
            return consumed
        }

        fun settleAfterDrag(velocityY: Float): Boolean {
            if (dismissDragPx.value > dismissThresholdPx ||
                (velocityY > 1400f && expansion.value <= 0.08f)
            ) {
                onDismiss()
                return true
            }
            if (dismissDragPx.value > 0f) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    launch {
                        dismissDragPx.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                        )
                    }
                    launch {
                        expansion.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                        )
                    }
                }
                return true
            }
            if (expansion.value in 0.001f..0.999f) {
                val targetExpand = if (expansion.value >= 0.40f || velocityY < -700f) 1f else 0f
                settleJob?.cancel()
                settleJob = scope.launch {
                    expansion.animateTo(
                        targetValue = targetExpand,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f)
                    )
                }
                return true
            }
            return false
        }

        val sheetNestedScroll = remember(expandRangePx, dismissThresholdPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && (dismissDragPx.value > 0f || expansion.value < 1f)) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    if (available.y > 0f && dismissDragPx.value > 0f) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        val consumedY = applyDragDelta(available.y)
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val shouldConsumeVelocity = settleAfterDrag(available.y)
                    return if (shouldConsumeVelocity) available else Velocity.Zero
                }
            }
        }

        val expandFraction = expansion.value.coerceIn(0f, 1f)
        val dismissFactor = (1f - (dismissDragPx.value / (containerHeightPx * 0.45f))).coerceIn(0f, 1f)
        val phoneScrimAlpha = (0.48f + 0.24f * expandFraction) * presentation.value * dismissFactor
        val scrimAlpha = if (layout.isTablet) 0.38f * presentation.value else phoneScrimAlpha

        val currentTopPx = (restTopPx * (1f - expandFraction) + dismissDragPx.value)
            .coerceIn(0f, containerHeightPx)
        val currentSheetHeightDp = with(density) { (containerHeightPx - currentTopPx).coerceAtLeast(0f).toDp() }
        val cornerDp = lerpDp(28.dp, 0.dp, expandFraction)
        val sheetShape = if (layout.isTablet) {
            RoundedCornerShape(26.dp)
        } else {
            RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp)
        }

        val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBarBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val dynamicStatusPad = if (layout.isTablet) 0.dp else lerpDp(0.dp, statusBarTopDp, expandFraction)
        val effectiveExpandFraction = if (layout.isTablet) 0f else expandFraction
        val effectiveBottomContentPadding = if (layout.isTablet) 24.dp else navBarBottomDp + 28.dp
        val modalMaxWidth = if (layout.isTablet) {
            minOf(layout.modalSheetMaxWidth, (maxWidth - 48.dp).coerceAtLeast(320.dp))
        } else {
            maxWidth
        }
        val effectiveSheetHeightDp = if (layout.isTablet) {
            val safeMaxH = (maxHeight - 32.dp).coerceAtLeast(240.dp)
            val minH = 520.dp.coerceAtMost(safeMaxH)
            val maxH = 760.dp.coerceAtLeast(minH)
            (maxHeight * 0.86f).coerceIn(minH, maxH)
        } else {
            currentSheetHeightDp
        }

        val visibility by AppVisibilityManager.state.collectAsState()
        val ignoredUpdates by IgnoredUpdatesManager.entries.collectAsState()
        val skippedUpdates by IgnoredUpdatesManager.skippedEntries.collectAsState()
        val batterySaverState by BatterySaverManager.state.collectAsState()
        var hiddenAppsTab by rememberSaveable { mutableStateOf(HiddenAppsTab.HIDDEN) }

        val mainListState = rememberLazyListState()
        val installedAppsListState = rememberLazyListState()
        val purchasedListState = rememberLazyListState()
        val hiddenAppsListState = rememberLazyListState()
        val currencyListState = rememberLazyListState()
        val autoUpdateAppsListState = rememberLazyListState()
        val liquidGlassHubScrollState = rememberScrollState()
        val batterySaverScrollState = rememberScrollState()
        val appIconScrollState = rememberScrollState()
        val downloadPreferencesScrollState = rememberScrollState()
        val speedLimitScrollState = rememberScrollState()
        val downloadSourcesScrollState = rememberScrollState()
        val downloadQueueScrollState = rememberScrollState()
        val apkStorageScrollState = rememberScrollState()
        val appPageButtonsScrollState = rememberScrollState()
        val advancedSettingsScrollState = rememberScrollState()
        val advancedSourcesScrollState = rememberScrollState()
        val availabilityAlertsScrollState = rememberScrollState()
        val creditsScrollState = rememberScrollState()
        var isCheckingAvailabilityNow by remember { mutableStateOf(false) }
        val availabilityCheckScope = rememberCoroutineScope()
        val backupScope = rememberCoroutineScope()
        val exportBackupLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                backupScope.launch {
                    val res = com.ios27.appstore.data.settings.StoreBackupManager.exportToUri(context, uri)
                    val (msg, type) = when (res) {
                        is com.ios27.appstore.data.settings.BackupOperationResult.Success ->
                            context.getString(R.string.backup_export_success) to LiquidGlassNotificationType.Success
                        is com.ios27.appstore.data.settings.BackupOperationResult.Error ->
                            context.getString(R.string.backup_export_failed) to LiquidGlassNotificationType.Error
                    }
                    LiquidGlassNotificationManager.show(message = msg, type = type)
                }
            }
        }
        val importBackupLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                backupScope.launch {
                    val res = com.ios27.appstore.data.settings.StoreBackupManager.importFromUri(context, uri)
                    val (msg, type) = when (res) {
                        is com.ios27.appstore.data.settings.BackupOperationResult.Success ->
                            context.getString(R.string.backup_import_success) to LiquidGlassNotificationType.Success
                        is com.ios27.appstore.data.settings.BackupOperationResult.Error ->
                            context.getString(R.string.backup_import_invalid) to LiquidGlassNotificationType.Error
                    }
                    LiquidGlassNotificationManager.show(message = msg, type = type, durationMs = 3600L)
                }
            }
        }

        val headerDragState = rememberDraggableState { delta ->
            applyDragDelta(delta)
        }

        val modalBackdrop = rememberLayerBackdrop()
        val effectiveGlassConfig = LocalLiquidGlassConfig.current

        IosLiquidGlassMorphMenuHost(
            backdrop = modalBackdrop,
            controller = morphController,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (morphController.isActive && effectiveGlassConfig.needsPopupsLiveBackdrop) {
                            Modifier.layerBackdrop(modalBackdrop)
                        } else {
                            Modifier
                        }
                    )
            ) {
                // Dimmed clickable backdrop behind the partial/centered modal sheet
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .clickable(interactionSource = null, indication = null) {
                            if (visible) onDismiss()
                        }
                )

                Box(
                    modifier = Modifier
                        .align(if (layout.isTablet) Alignment.Center else Alignment.BottomCenter)
                        .then(
                            if (layout.isTablet) Modifier.width(modalMaxWidth)
                            else Modifier.fillMaxWidth()
                        )
                        .height(effectiveSheetHeightDp)
                        .graphicsLayer {
                            if (layout.isTablet) {
                                val scale = 0.94f + 0.06f * presentation.value
                                scaleX = scale
                                scaleY = scale
                                alpha = presentation.value
                            } else {
                                translationY = (1f - presentation.value) * (containerHeightPx - currentTopPx).coerceAtLeast(1f)
                            }
                        }
                        .shadow(
                            elevation = if (layout.isTablet) 28.dp else lerpDp(24.dp, 0.dp, expandFraction),
                            shape = sheetShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.28f),
                            spotColor = Color.Black.copy(alpha = 0.28f)
                        )
                        .clip(sheetShape)
                        .background(canvasBackground)
                ) {
                    IosOpaqueNavigationStack(
                        currentRoute = currentRoute,
                        routeDepth = { it.depth },
                        canvasBackground = canvasBackground,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(interactionSource = null, indication = null) {}
                            .then(if (!layout.isTablet) Modifier.nestedScroll(sheetNestedScroll) else Modifier)
                    ) { route ->
                        val routeBlurReveal = when (route) {
                            SettingsRoute.Main -> rememberProgressiveBlurRevealState(mainListState)
                            SettingsRoute.LiquidGlassHub -> rememberProgressiveBlurRevealState(liquidGlassHubScrollState)
                            SettingsRoute.BatterySaver -> rememberProgressiveBlurRevealState(batterySaverScrollState)
                            SettingsRoute.AppIcon -> rememberProgressiveBlurRevealState(appIconScrollState)
                            SettingsRoute.InstalledApps -> rememberProgressiveBlurRevealState(installedAppsListState)
                            SettingsRoute.PurchasedApps -> rememberProgressiveBlurRevealState(purchasedListState)
                            SettingsRoute.HiddenApps -> rememberProgressiveBlurRevealState(hiddenAppsListState)
                            SettingsRoute.StoreCurrency -> rememberProgressiveBlurRevealState(currencyListState)
                            SettingsRoute.DownloadPreferences -> rememberProgressiveBlurRevealState(downloadPreferencesScrollState)
                            SettingsRoute.LimitDownloadSpeed -> rememberProgressiveBlurRevealState(speedLimitScrollState)
                            SettingsRoute.AutoUpdateApps -> rememberProgressiveBlurRevealState(autoUpdateAppsListState)
                            SettingsRoute.DownloadSources -> rememberProgressiveBlurRevealState(downloadSourcesScrollState)
                            SettingsRoute.DownloadQueue -> rememberProgressiveBlurRevealState(downloadQueueScrollState)
                            SettingsRoute.ApkStorage -> rememberProgressiveBlurRevealState(apkStorageScrollState)
                            SettingsRoute.AppPageButtons -> rememberProgressiveBlurRevealState(appPageButtonsScrollState)
                            SettingsRoute.AdvancedSettings -> rememberProgressiveBlurRevealState(advancedSettingsScrollState)
                            SettingsRoute.AdvancedSources -> rememberProgressiveBlurRevealState(advancedSourcesScrollState)
                            SettingsRoute.AvailabilityAlerts -> rememberProgressiveBlurRevealState(availabilityAlertsScrollState)
                            SettingsRoute.Credits -> rememberProgressiveBlurRevealState(creditsScrollState)
                        }

                        val trailingAction: (@Composable (com.kyant.backdrop.Backdrop) -> Unit)? = when (route) {
                            SettingsRoute.Main -> { backdrop ->
                                IosSheetGlassCircleButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.common_close),
                                    backdrop = backdrop,
                                    isActive = visible,
                                    onClick = onDismiss
                                )
                            }

                            SettingsRoute.LiquidGlassHub -> { backdrop ->
                                IosSheetGlassCircleButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.settings_reset_glass_title),
                                    backdrop = backdrop,
                                    isActive = visible,
                                    modifier = Modifier.morphMenuAnchor(resetGlassHubAnchor),
                                    onClick = { showResetGlassHubConfirm = true }
                                )
                            }

                            SettingsRoute.PurchasedApps -> { backdrop ->
                                IosSheetGlassCircleButton(
                                    icon = Icons.Rounded.Sync,
                                    contentDescription = stringResource(R.string.settings_sync_purchases),
                                    backdrop = backdrop,
                                    isActive = visible,
                                    onClick = {
                                        if (!purchasesState.isSyncing) {
                                            viewModel.syncPurchases(force = true)
                                        }
                                    }
                                )
                            }

                                    SettingsRoute.HiddenApps -> { _ ->
                                if (hiddenAppsTab == HiddenAppsTab.IGNORED &&
                                    (ignoredUpdates.isNotEmpty() || skippedUpdates.isNotEmpty())
                                ) {
                                    val clearInteraction = remember { MutableInteractionSource() }
                                    val clearPressed by clearInteraction.collectIsPressedAsState()
                                    Text(
                                        text = stringResource(R.string.hidden_apps_clear_all),
                                        color = IosRed.copy(alpha = if (clearPressed) 0.52f else 1f),
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .clickable(
                                                interactionSource = clearInteraction,
                                                indication = null,
                                                role = Role.Button
                                            ) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                IgnoredUpdatesManager.clearAll(context)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            SettingsRoute.AvailabilityAlerts -> { _ ->
                                val checkInteraction = remember { MutableInteractionSource() }
                                val checkPressed by checkInteraction.collectIsPressedAsState()
                                val checkTint = if (LocalAppColors.current.isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
                                Row(
                                    modifier = Modifier
                                        .clickable(
                                            interactionSource = checkInteraction,
                                            indication = null,
                                            enabled = !isCheckingAvailabilityNow
                                        ) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            availabilityCheckScope.launch {
                                                isCheckingAvailabilityNow = true
                                                try {
                                                    com.ios27.appstore.data.availability.AppAvailabilityChecker
                                                        .checkAllNow(context)
                                                } finally {
                                                    isCheckingAvailabilityNow = false
                                                }
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isCheckingAvailabilityNow) {
                                        androidx.compose.material3.CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 1.8.dp,
                                            color = checkTint
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = stringResource(
                                            if (isCheckingAvailabilityNow) R.string.availability_checking
                                            else R.string.availability_check_now
                                        ),
                                        color = checkTint.copy(alpha = if (checkPressed) 0.52f else 1f),
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            SettingsRoute.DownloadQueue -> { _ ->
                                val progressMap by com.ios27.appstore.installer.root.InstallManager.progressByPackage.collectAsState()
                                val hasFinished = remember(progressMap) {
                                    progressMap.values.any { isFinishedQueuePhase(it.phase) }
                                }
                                if (hasFinished) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(IosRed.copy(alpha = 0.14f))
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                com.ios27.appstore.installer.root.InstallManager.clearFinishedDownloads()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.common_clear),
                                            color = IosRed,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            SettingsRoute.StoreCurrency -> { backdrop ->
                                IosSheetGlassCircleButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.settings_refresh_exchange_rates_cd),
                                    backdrop = backdrop,
                                    isActive = visible,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.refreshExchangeRates()
                                    }
                                )
                            }

                            else -> null
                        }

                        IosSettingsPageFrame(
                            title = if (route == SettingsRoute.InstalledApps && settingsState.mergeUpdatesWithInstalled) {
                                stringResource(R.string.settings_installed_and_updates)
                            } else {
                                route.localizedTitle()
                            },
                            canvasBackground = canvasBackground,
                            expandFraction = effectiveExpandFraction,
                            dynamicStatusPad = dynamicStatusPad,
                            headerDragState = headerDragState,
                            onHeaderDragStopped = { velocity -> settleAfterDrag(velocity) },
                            isSheetVisible = visible,
                            showBackButton = route != SettingsRoute.Main,
                            onBackClick = {
                                currentRoute = when (currentRoute) {
                                    SettingsRoute.LimitDownloadSpeed -> SettingsRoute.DownloadPreferences
                                    SettingsRoute.AutoUpdateApps -> SettingsRoute.DownloadPreferences
                                    SettingsRoute.AdvancedSources -> SettingsRoute.AdvancedSettings
                                    else -> SettingsRoute.Main
                                }
                            },
                            scrollReveal = routeBlurReveal,
                            captureBackdrop = !morphController.isActive,
                            trailingAction = trailingAction
                        ) { topContentPadding ->
                            when (route) {
                                SettingsRoute.Main -> {
                                    AccountSettingsMainContent(
                                        listState = mainListState,
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        settingsState = settingsState,
                                        purchasesState = purchasesState,
                                        authState = authState,
                                        savedAccounts = savedAccounts,
                                        activeAccountId = activeAccountId,
                                        accountCountryName = accountCountryName,
                                        installerStatus = installerStatus,
                                        activeInfoMode = activeInfoMode,
                                        onNavigate = { nextRoute -> currentRoute = nextRoute },
                                        onSetDarkMode = { viewModel.setDarkMode(it) },
                                        onSetStoreRegionMode = { viewModel.setStoreRegionMode(it) },
                                        onSetAppLanguage = { viewModel.setAppLanguage(it) },
                                        onSetDownloadNetworkMode = { viewModel.setDownloadNetworkMode(it) },
                                        onSetAutoUpdateAppsEnabled = {
                                            viewModel.setAutoUpdateAppsEnabled(it)
                                        },
                                        onSetAutoDeleteApksAfterInstall = {
                                            viewModel.setAutoDeleteApksAfterInstall(it)
                                        },
                                        downloadedApksBytes = downloadedApksBytes,
                                        onClearDownloadedApks = {
                                            viewModel.clearDownloadedApks()
                                        },
                                        onSetShowGoToPlayButton = { viewModel.setShowGoToPlayButton(it) },
                                        onSetShowAppMirrorSelector = { viewModel.setShowAppMirrorSelector(it) },
                                        onSetShowVersionsButton = { viewModel.setShowVersionsButton(it) },
                                        onSetDownloadNotificationsEnabled = {
                                            viewModel.setDownloadNotificationsEnabled(it)
                                        },
                                        onSetUpdateNotificationsEnabled = {
                                            viewModel.setUpdateNotificationsEnabled(it)
                                        },
                                        onSetRecommendationNotificationsEnabled = {
                                            viewModel.setRecommendationNotificationsEnabled(it)
                                        },
                                        onSelectInstallerMode = { viewModel.selectInstallerMode(it) },
                                        onShowInstallerInfo = { activeInfoMode = it },
                                        onDismissInstallerInfo = { activeInfoMode = null },
                                        onGrantShizuku = { viewModel.grantShizukuPermission() },
                                        onGrantDhizuku = { viewModel.grantDhizukuPermission() },
                                        onSignInClick = {
                                            renderSignInSheet = true
                                            showSignInSheet = true
                                        },
                                        onSwitchAccount = { accountId -> viewModel.switchAccount(accountId) },
                                        onSignOut = { viewModel.signOutAccount() },
                                        onSyncGoogleAvatar = { viewModel.syncGooglePlayAvatar() },
                                        onSetCustomAvatar = { uri -> viewModel.setCustomAvatar(uri) },
                                        onRemoveCustomAvatar = { viewModel.removeCustomAvatar() },
                                        onSetFoldInnerLayoutMode = { viewModel.setFoldInnerLayoutMode(it) }
                                    )
                                }

                                SettingsRoute.LiquidGlassHub -> {
                                    LiquidGlassEffectsHubSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        storedConfig = settingsState.liquidGlassConfig,
                                        navBarConfig = settingsState.navBarConfig,
                                        effectiveConfig = effectiveGlassConfig,
                                        advancedCustomizationEnabled = settingsState.advancedGlassCustomization,
                                        tabOrder = settingsState.tabOrder,
                                        sideNavBarEdge = settingsState.sideNavBarEdge,
                                        sideNavBarVerticalBias = settingsState.sideNavBarVerticalBias,
                                        onApplyPreset = { style -> viewModel.applyGlassPreset(style) },
                                        onUpdateLiquidGlassConfig = { transform ->
                                            viewModel.updateLiquidGlassConfig(transform)
                                        },
                                        onUpdateNavBarConfig = { transform ->
                                            viewModel.updateNavBarConfig(transform)
                                        },
                                        onSetApplyBarTuningToAll = { enabled ->
                                            viewModel.setApplyBarTuningToAll(enabled)
                                        },
                                        onSetCustomSurfaceTuning = { section, tuning ->
                                            viewModel.setCustomSurfaceTuning(section, tuning)
                                        },
                                        onSetSideNavBarEdge = { edge -> viewModel.setSideNavBarEdge(edge) },
                                        onSetSideNavBarVerticalBias = { bias ->
                                            viewModel.setSideNavBarVerticalBias(bias)
                                        },
                                        onMoveTab = { from, to -> viewModel.moveTab(from, to) },
                                        onResetTabOrder = { viewModel.resetTabOrder() },
                                        scrollState = liquidGlassHubScrollState
                                    )
                                    val resetGlassToast = stringResource(R.string.settings_reset_glass_toast)
                                    MorphConfirmMenu(
                                        expanded = showResetGlassHubConfirm,
                                        title = stringResource(R.string.settings_reset_glass_title),
                                        message = stringResource(R.string.settings_reset_glass_message),
                                        confirmLabel = stringResource(R.string.common_reset),
                                        destructive = true,
                                        anchor = resetGlassHubAnchor,
                                        anchorCornerRadiusDp = 20.dp,
                                        horizontalAlignment = MorphMenuAlignment.End,
                                        preferAbove = false,
                                        onDismiss = { showResetGlassHubConfirm = false },
                                        onConfirm = {
                                            showResetGlassHubConfirm = false
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.resetAllGlassDefaults()
                                            LiquidGlassNotificationManager.show(
                                                message = resetGlassToast,
                                                type = LiquidGlassNotificationType.Success
                                            )
                                        }
                                    )
                                }

                                SettingsRoute.BatterySaver -> {
                                    BatterySaverSettingsScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scrollState = batterySaverScrollState
                                    )
                                }

                                SettingsRoute.AppIcon -> {
                                    AppIconPickerScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scrollState = appIconScrollState
                                    )
                                }

                                SettingsRoute.InstalledApps -> {
                                    InstalledAppsContent(
                                        active = visible && currentRoute == SettingsRoute.InstalledApps,
                                        mergeUpdatesEnabled = settingsState.mergeUpdatesWithInstalled,
                                        showInlineRefreshButton = true,
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        listState = installedAppsListState,
                                        onDismiss = onDismiss,
                                        onOpenApp = { app ->
                                            onDismiss()
                                            onOpenApp(app)
                                        }
                                    )
                                }

                                SettingsRoute.PurchasedApps -> {
                                    PurchasedAppsSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        purchasesState = purchasesState,
                                        authState = authState,
                                        onSyncPurchases = { viewModel.syncPurchases(force = true) },
                                        onSignInClick = {
                                            renderSignInSheet = true
                                            showSignInSheet = true
                                        },
                                        onOpenApp = { app ->
                                            onDismiss()
                                            onOpenApp(app)
                                        },
                                        listState = purchasedListState
                                    )
                                }

                                SettingsRoute.HiddenApps -> {
                                    HiddenAppsSettingsScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        selectedTab = hiddenAppsTab,
                                        onSelectTab = { hiddenAppsTab = it },
                                        listState = hiddenAppsListState
                                    )
                                }

                                SettingsRoute.StoreCurrency -> {
                                    StoreCurrencyScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        storeRegionMode = settingsState.storeRegionMode,
                                        accountRegionLabel = stringResource(
                                            R.string.settings_account_region_fmt,
                                            accountCountryName
                                        ),
                                        accountCountryName = accountCountryName,
                                        onSelectRegionMode = { viewModel.setStoreRegionMode(it) },
                                        currencyMode = settingsState.currencyMode,
                                        customCurrencyCode = settingsState.customCurrencyCode,
                                        ratesState = currencyRates,
                                        onSelectMode = { viewModel.setCurrencyMode(it) },
                                        onSelectCustomCurrency = { viewModel.setCustomCurrencyCode(it) },
                                        listState = currencyListState
                                    )
                                }

                                SettingsRoute.DownloadPreferences -> {
                                    DownloadPreferencesSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        isSpeedLimitEnabled = settingsState.isSpeedLimitEnabled,
                                        speedLimitSummary = settingsState.speedLimitSummary,
                                        downloadNetworkMode = settingsState.downloadNetworkMode,
                                        autoUpdateAppsEnabled = settingsState.autoUpdateAppsEnabled,
                                        autoUpdateScope = settingsState.autoUpdateScope,
                                        autoUpdateSelectedPackages = settingsState.autoUpdateSelectedPackages,
                                        onOpenLimitDownloadSpeed = {
                                            currentRoute = SettingsRoute.LimitDownloadSpeed
                                        },
                                        onOpenAutoUpdateApps = {
                                            currentRoute = SettingsRoute.AutoUpdateApps
                                        },
                                        onSetDownloadNetworkMode = { viewModel.setDownloadNetworkMode(it) },
                                        onSetAutoUpdateAppsEnabled = { viewModel.setAutoUpdateAppsEnabled(it) },
                                        scrollState = downloadPreferencesScrollState
                                    )
                                }

                                SettingsRoute.AutoUpdateApps -> {
                                    AutoUpdateAppsSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scope = settingsState.autoUpdateScope,
                                        selectedPackages = settingsState.autoUpdateSelectedPackages,
                                        onSetScope = { viewModel.setAutoUpdateScope(it) },
                                        onTogglePackage = { viewModel.toggleAutoUpdatePackage(it) },
                                        onSetSelectedPackages = { viewModel.setAutoUpdateSelectedPackages(it) },
                                        listState = autoUpdateAppsListState
                                    )
                                }

                                SettingsRoute.LimitDownloadSpeed -> {
                                    LimitDownloadSpeedScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        isSpeedLimitEnabled = settingsState.isSpeedLimitEnabled,
                                        speedKbps = settingsState.resolvedSpeedKbps,
                                        speedLimitUnit = settingsState.speedLimitUnit,
                                        onSetSpeedLimitEnabled = { viewModel.setSpeedLimitEnabled(it) },
                                        onSetSpeedKbps = { viewModel.setSpeedLimitKbps(it) },
                                        onSwitchUnit = { targetUnit, canonicalKbps ->
                                            viewModel.switchSpeedLimitUnit(targetUnit, canonicalKbps)
                                        },
                                        scrollState = speedLimitScrollState
                                    )
                                }

                                SettingsRoute.DownloadSources -> {
                                    DownloadSourcesScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        autoMode = settingsState.downloadSourceAutoMode,
                                        enabledSources = settingsState.enabledDownloadSources,
                                        sourceHealth = sourceHealth,
                                        isTestingSources = isTestingSources,
                                        onSetAutoMode = { viewModel.setDownloadSourceAutoMode(it) },
                                        onToggleSource = { viewModel.toggleDownloadSource(it) },
                                        onTestSources = { viewModel.testDownloadSources() },
                                        scrollState = downloadSourcesScrollState
                                    )
                                }

                                SettingsRoute.DownloadQueue -> {
                                    DownloadQueueScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        maxConcurrentDownloads = settingsState.maxConcurrentDownloads,
                                        onSetMaxConcurrentDownloads = { viewModel.setMaxConcurrentDownloads(it) },
                                        scrollState = downloadQueueScrollState
                                    )
                                }

                                SettingsRoute.ApkStorage -> {
                                    ApkStorageSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        autoDeleteApksAfterInstall = settingsState.autoDeleteApksAfterInstall,
                                        downloadedApksBytes = downloadedApksBytes,
                                        onSetAutoDeleteApksAfterInstall = {
                                            viewModel.setAutoDeleteApksAfterInstall(it)
                                        },
                                        onClearDownloadedApks = { viewModel.clearDownloadedApks() },
                                        scrollState = apkStorageScrollState
                                    )
                                }

                                SettingsRoute.AppPageButtons -> {
                                    AppPageButtonsSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        showGoToPlayButton = settingsState.showGoToPlayButton,
                                        externalStoreTarget = settingsState.externalStoreTarget,
                                        showAppMirrorSelector = settingsState.showAppMirrorSelector,
                                        showVersionsButton = settingsState.showVersionsButton,
                                        isDark = settingsState.isDarkMode,
                                        onSetShowGoToPlayButton = { viewModel.setShowGoToPlayButton(it) },
                                        onSetExternalStoreTarget = { viewModel.setExternalStoreTarget(it) },
                                        onSetShowAppMirrorSelector = { viewModel.setShowAppMirrorSelector(it) },
                                        onSetShowVersionsButton = { viewModel.setShowVersionsButton(it) },
                                        scrollState = appPageButtonsScrollState
                                    )
                                }

                                SettingsRoute.AdvancedSettings -> {
                                    AdvancedSettingsSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        includeSideloadedUpdates = settingsState.includeSideloadedUpdates,
                                        mergeUpdatesWithInstalled = settingsState.mergeUpdatesWithInstalled,
                                        moveInstalledAppsToSettings = settingsState.moveInstalledAppsToSettings,
                                        autoFocusSearchOnTabTap = settingsState.autoFocusSearchOnTabTap,
                                        showAppPageBanners = settingsState.showAppPageBanners,
                                        showDownloadTimeRemaining = settingsState.showDownloadTimeRemaining,
                                        advancedGlassCustomization = settingsState.advancedGlassCustomization,
                                        isFoldableDevice = settingsState.isFoldableDeviceDetected || layout.isFoldableDevice,
                                        foldDualTabDetailMode = settingsState.foldDualTabDetailMode,
                                        onSetIncludeSideloadedUpdates = { viewModel.setIncludeSideloadedUpdates(it) },
                                        onSetMergeUpdatesWithInstalled = { viewModel.setMergeUpdatesWithInstalled(it) },
                                        onSetMoveInstalledAppsToSettings = { viewModel.setMoveInstalledAppsToSettings(it) },
                                        onSetAutoFocusSearchOnTabTap = { viewModel.setAutoFocusSearchOnTabTap(it) },
                                        onSetShowAppPageBanners = { viewModel.setShowAppPageBanners(it) },
                                        onSetShowDownloadTimeRemaining = { viewModel.setShowDownloadTimeRemaining(it) },
                                        onSetAdvancedGlassCustomization = { viewModel.setAdvancedGlassCustomization(it) },
                                        onSetFoldDualTabDetailMode = { viewModel.setFoldDualTabDetailMode(it) },
                                        onOpenAdvancedSources = { currentRoute = SettingsRoute.AdvancedSources },
                                        onExportBackup = {
                                            runCatching { exportBackupLauncher.launch("appndroid-store-backup.json") }
                                        },
                                        onImportBackup = {
                                            runCatching {
                                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                            }
                                        },
                                        scrollState = advancedSettingsScrollState
                                    )
                                }

                                SettingsRoute.AdvancedSources -> {
                                    AdvancedSourcesSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scrollState = advancedSourcesScrollState
                                    )
                                }

                                SettingsRoute.AvailabilityAlerts -> {
                                    AvailabilityAlertsScreen(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scrollState = availabilityAlertsScrollState,
                                        isCheckingNow = isCheckingAvailabilityNow,
                                        onOpenApp = { app ->
                                            onDismiss()
                                            onOpenApp(app)
                                        }
                                    )
                                }

                                SettingsRoute.Credits -> {
                                    CreditsSubPage(
                                        topContentPadding = topContentPadding,
                                        bottomContentPadding = effectiveBottomContentPadding,
                                        scrollState = creditsScrollState
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (renderSignInSheet) {
            SignInSheet(
                visible = showSignInSheet,
                isAddingAccount = authState is PlayAuthState.SignedIn,
                authState = authState,
                onDismiss = { showSignInSheet = false },
                onExitAnimationFinished = {
                    if (!showSignInSheet) renderSignInSheet = false
                }
            )
        }
    }
}

/* -------------------------------------------------------------------------- *
 * Main Settings Content
 * -------------------------------------------------------------------------- */

@Composable
private fun AccountSettingsMainContent(
    listState: LazyListState,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    settingsState: AppSettingsState,
    purchasesState: PurchasesUiState,
    authState: PlayAuthState,
    savedAccounts: List<StoredPlayAccount>,
    activeAccountId: String?,
    accountCountryName: String,
    installerStatus: InstallerStatus,
    activeInfoMode: InstallerMode?,
    onNavigate: (SettingsRoute) -> Unit,
    onSetDarkMode: (Boolean) -> Unit,
    onSetStoreRegionMode: (StoreRegionMode) -> Unit,
    onSetAppLanguage: (String) -> Unit,
    onSetDownloadNetworkMode: (DownloadNetworkMode) -> Unit,
    onSetAutoUpdateAppsEnabled: (Boolean) -> Unit,
    onSetAutoDeleteApksAfterInstall: (Boolean) -> Unit,
    downloadedApksBytes: Long,
    onClearDownloadedApks: () -> Unit,
    onSetShowGoToPlayButton: (Boolean) -> Unit,
    onSetShowAppMirrorSelector: (Boolean) -> Unit,
    onSetShowVersionsButton: (Boolean) -> Unit,
    onSetDownloadNotificationsEnabled: (Boolean) -> Unit,
    onSetUpdateNotificationsEnabled: (Boolean) -> Unit,
    onSetRecommendationNotificationsEnabled: (Boolean) -> Unit,
    onSelectInstallerMode: (InstallerMode) -> Unit,
    onShowInstallerInfo: (InstallerMode) -> Unit,
    onDismissInstallerInfo: () -> Unit,
    onGrantShizuku: () -> Unit,
    onGrantDhizuku: () -> Unit,
    onSignInClick: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onSignOut: () -> Unit,
    onSyncGoogleAvatar: () -> Unit,
    onSetCustomAvatar: (android.net.Uri) -> Unit,
    onRemoveCustomAvatar: () -> Unit,
    onSetFoldInnerLayoutMode: (com.ios27.appstore.data.settings.FoldInnerLayoutMode) -> Unit = {}
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val effectiveGlassConfig = LocalLiquidGlassConfig.current
    val layout = LocalAppWindowLayout.current
    val showFoldableSettings = settingsState.isFoldableDeviceDetected || layout.isFoldableDevice
    val isDark = appColors.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    var showAvatarMenu by remember { mutableStateOf(false) }
    var showRegionMenu by remember { mutableStateOf(false) }
    var showLanguageMenu by remember { mutableStateOf(false) }
    var showDownloadNetworkMenu by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    val avatarAnchor = rememberIosMorphMenuAnchor()
    val regionAnchor = rememberIosMorphMenuAnchor()
    val languageAnchor = rememberIosMorphMenuAnchor()
    val downloadNetworkAnchor = rememberIosMorphMenuAnchor()
    val signOutAnchor = rememberIosMorphMenuAnchor()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSetCustomAvatar(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission dialog handled; Settings toggles remain persisted so notifications start immediately if granted.
    }

    fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val accountRegionLabel = stringResource(R.string.settings_account_region_fmt, accountCountryName)
    val selectedLanguageLabel = if (settingsState.appLanguageTag.isBlank()) {
        stringResource(R.string.language_system_default)
    } else {
        AppLanguageManager.nativeNameFor(settingsState.appLanguageTag)
    }

    val engineBadge = remember(installerStatus, appColors) {
        resolveInstallerBadge(installerStatus, appColors)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topContentPadding + 6.dp,
            start = 16.dp,
            end = 16.dp,
            bottom = bottomContentPadding
        )
    ) {
        // ---- Account Header & Multi-Account Card ----
        item(key = "sec-account-header", contentType = "account-card") {
            var accountsExpanded by remember { mutableStateOf(false) }
            val accountChevronRotation by animateFloatAsState(
                targetValue = if (accountsExpanded) 180f else 0f,
                label = "accountCardChevron"
            )
            val isSignedIn = authState is PlayAuthState.SignedIn
            val avatarSize = if (isSignedIn) 54.dp else 64.dp
            IosSettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSignedIn) {
                                Modifier.clickable { accountsExpanded = !accountsExpanded }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.wrapContentSize(Alignment.TopStart)) {
                        Box(
                            modifier = Modifier
                                .size(avatarSize)
                                .morphMenuAnchor(avatarAnchor)
                                .pressScale(0.95f)
                                .clickable(
                                    interactionSource = null,
                                    indication = null
                                ) { showAvatarMenu = true }
                        ) {
                            val avatarRingBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
                            val avatarBorder = if (isDark) Color.White.copy(alpha = 0.14f)
                            else Color.Black.copy(alpha = 0.08f)

                            Box(
                                modifier = Modifier
                                    .size(avatarSize)
                                    .clip(CircleShape)
                                    .background(avatarRingBg)
                                    .border(if (isSignedIn) 1.dp else 0.75.dp, avatarBorder, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                ProfileAvatarContent(
                                    avatarModel = settingsState.avatarConfig.effectiveAvatarModel,
                                    tint = IosBlue,
                                    iconSize = if (isSignedIn) 28.dp else 32.dp,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            }

                            // Sleek bottom-right camera edit badge
                            val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(if (isSignedIn) 20.dp else 22.dp)
                                    .clip(CircleShape)
                                    .background(IosBlue)
                                    .border(1.8.dp, cardBg, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CameraAlt,
                                    contentDescription = stringResource(R.string.settings_edit_profile_photo_cd),
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isSignedIn) 11.dp else 12.dp)
                                )
                            }
                        }

                        AvatarPickerMorphMenu(
                            expanded = showAvatarMenu,
                            hasCustomPhoto = settingsState.avatarConfig.hasCustomPhoto,
                            isDark = isDark,
                            anchor = avatarAnchor,
                            onDismissRequest = { showAvatarMenu = false },
                            onChooseCustomPhoto = {
                                showAvatarMenu = false
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onSyncGooglePhoto = {
                                showAvatarMenu = false
                                val localizedCtx = AppLanguageManager.createLocalizedContext(context)
                                if (authState is PlayAuthState.SignedIn) {
                                    onSyncGoogleAvatar()
                                    LiquidGlassNotificationManager.show(
                                        message = localizedCtx.getString(R.string.settings_syncing_google_photo_toast),
                                        type = LiquidGlassNotificationType.Info
                                    )
                                } else {
                                    LiquidGlassNotificationManager.show(
                                        message = localizedCtx.getString(R.string.settings_sign_in_google_first_toast),
                                        type = LiquidGlassNotificationType.Warning
                                    )
                                }
                            },
                            onRemoveCustomPhoto = {
                                showAvatarMenu = false
                                onRemoveCustomAvatar()
                            }
                        )
                    }

                    Spacer(Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        val primaryTitle = when (authState) {
                            is PlayAuthState.SignedIn -> {
                                settingsState.avatarConfig.displayName
                                    ?.takeIf { it.isNotBlank() }
                                    ?: authState.email
                            }
                            is PlayAuthState.Authenticating -> stringResource(R.string.settings_connecting)
                            else -> stringResource(R.string.settings_not_signed_in)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = primaryTitle,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 17.sp,
                                lineHeight = 21.sp,
                                fontWeight = if (isSignedIn) FontWeight.SemiBold else FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            when (authState) {
                                is PlayAuthState.SignedIn -> Unit
                                is PlayAuthState.Authenticating -> {
                                    AccountStatusBadge(label = stringResource(R.string.settings_connecting), tint = IosBlue)
                                }
                                is PlayAuthState.Error -> {
                                    AccountStatusBadge(label = stringResource(R.string.settings_not_connected), tint = IosRed)
                                }
                                is PlayAuthState.SignedOut -> {
                                    AccountStatusBadge(label = stringResource(R.string.settings_not_connected), tint = mutedColor)
                                }
                            }
                        }

                        if (authState is PlayAuthState.SignedIn) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${authState.email} · $accountCountryName",
                                color = mutedColor,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.settings_avatar_subtitle),
                                color = mutedColor,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                maxLines = 2
                            )
                        }
                    }

                    if (isSignedIn) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = accountChevronRotation }
                        )
                    }
                }

                when (authState) {
                    is PlayAuthState.SignedIn -> {
                        val otherAccounts = savedAccounts.filterNot { account ->
                            if (!activeAccountId.isNullOrBlank()) {
                                account.accountId == activeAccountId
                            } else {
                                account.email.equals(authState.email, ignoreCase = true)
                            }
                        }
                        AnimatedVisibility(
                            visible = accountsExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                IosSettingsDivider()

                                if (authState.gsfId.isNotBlank()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_gsf_id_fmt,
                                                authState.gsfId.uppercase()
                                            ),
                                            color = mutedColor,
                                            fontSize = 12.sp,
                                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 9.dp)
                                        )
                                    }
                                    IosSettingsDivider()
                                }

                                if (otherAccounts.isNotEmpty()) {
                                    Text(
                                        text = stringResource(R.string.settings_switch_account),
                                        color = mutedColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.4.sp,
                                        modifier = Modifier.padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 10.dp,
                                            bottom = 4.dp
                                        )
                                    )
                                    otherAccounts.forEach { account ->
                                        val accountTitle = account.displayName
                                            ?.takeIf { it.isNotBlank() }
                                            ?: account.email
                                        val accountSubtitle = buildString {
                                            if (!account.displayName.isNullOrBlank() &&
                                                !account.displayName.equals(account.email, ignoreCase = true)
                                            ) {
                                                append(account.email)
                                                append(" · ")
                                            }
                                            append(account.countryName)
                                        }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    accountsExpanded = false
                                                    onSwitchAccount(account.accountId)
                                                }
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = accountTitle,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(1.dp))
                                                Text(
                                                    text = accountSubtitle,
                                                    color = mutedColor,
                                                    fontSize = 12.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IosSettingsDivider()
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSignInClick() }
                                        .padding(horizontal = 16.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_add_another_account),
                                        color = IosBlue,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                IosSettingsDivider()
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .morphMenuAnchor(signOutAnchor)
                                            .clickable { showSignOutConfirm = true }
                                            .padding(horizontal = 16.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_sign_out),
                                            color = IosRed,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }

                                    MorphConfirmMenu(
                                        expanded = showSignOutConfirm,
                                        title = stringResource(R.string.settings_sign_out_title),
                                        message = stringResource(R.string.settings_sign_out_message),
                                        confirmLabel = stringResource(R.string.settings_sign_out),
                                        destructive = true,
                                        anchor = signOutAnchor,
                                        anchorCornerRadiusDp = 20.dp,
                                        horizontalAlignment = MorphMenuAlignment.Center,
                                        preferAbove = true,
                                        onDismiss = { showSignOutConfirm = false },
                                        onConfirm = {
                                            showSignOutConfirm = false
                                            onSignOut()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    is PlayAuthState.Authenticating -> {
                        IosSettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_connecting),
                                color = mutedColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    is PlayAuthState.SignedOut,
                    is PlayAuthState.Error -> {
                        IosSettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSignInClick() }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_sign_in),
                                color = IosBlue,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (authState is PlayAuthState.SignedOut || authState is PlayAuthState.Error) {
                IosSettingsSectionFooter(
                    text = stringResource(R.string.settings_account_privacy_note)
                )
            }

            if (authState is PlayAuthState.Error && authState.message.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = authState.message,
                    color = IosRed,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 1: Appearance & Liquid Glass ----
        item(key = "sec-appearance", contentType = "settings-section") {
            IosSettingsSectionTitle(stringResource(R.string.settings_appearance))
            IosSettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { clip = false }
                        .clickable { onSetDarkMode(!settingsState.isDarkMode) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_dark_mode),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    IosLiquidGlassSwitch(
                        checked = settingsState.isDarkMode,
                        onCheckedChange = onSetDarkMode
                    )
                }

                IosSettingsDivider()

                IosSettingsRow(
                    title = stringResource(R.string.settings_liquid_glass_effects),
                    trailingText = if (effectiveGlassConfig.isFallbackActive) {
                        stringResource(R.string.settings_fallback)
                    } else {
                        when (settingsState.liquidGlassSummary) {
                            "Liquid Glass" -> stringResource(R.string.glass_preset_liquid_glass)
                            "Frosted" -> stringResource(R.string.glass_preset_frosted)
                            "Solid" -> stringResource(R.string.glass_preset_solid)
                            else -> stringResource(R.string.glass_preset_custom)
                        }
                    },
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.LiquidGlassHub) }
                )

                IosSettingsDivider()

                val batterySaverRuntime by BatterySaverManager.state.collectAsState()
                val batterySaverTrailing = when {
                    batterySaverRuntime.isActive -> stringResource(R.string.battery_saver_row_active)
                    batterySaverRuntime.settings.autoEnabled -> stringResource(
                        R.string.battery_saver_row_auto_fmt,
                        batterySaverRuntime.settings.thresholdPercent
                    )
                    else -> stringResource(R.string.battery_saver_row_off)
                }
                IosSettingsRow(
                    title = stringResource(R.string.battery_saver_title),
                    trailingText = batterySaverTrailing,
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.BatterySaver) }
                )

                IosSettingsDivider()

                val activeAppIcon by AppIconManager.current.collectAsState()
                val appIconContext = LocalContext.current
                LaunchedEffect(Unit) { AppIconManager.refresh(appIconContext) }
                IosSettingsRow(
                    title = stringResource(R.string.app_icon_title),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.AppIcon) },
                    trailingContent = {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(activeAppIcon.previewRes),
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                        )
                    }
                )
            }
            Spacer(Modifier.height(22.dp))
        }

        if (showFoldableSettings) {
            item(key = "sec-foldable-display", contentType = "settings-section") {
                IosSettingsSectionTitle(stringResource(R.string.settings_foldable_display_section))
                IosSettingsCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_fold_inner_layout_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal
                        )
                        Spacer(Modifier.height(10.dp))
                        val foldModes = com.ios27.appstore.data.settings.FoldInnerLayoutMode.entries
                        val foldLabels = listOf(
                            stringResource(R.string.settings_fold_inner_layout_dual_tabs),
                            stringResource(R.string.settings_fold_inner_layout_single_tab)
                        )
                        val selectedFoldIdx = foldModes.indexOf(settingsState.foldInnerLayoutMode).coerceAtLeast(0)
                        IosLiquidGlassSegmentedControl(
                            items = foldLabels,
                            selectedIndex = selectedFoldIdx,
                            onSelectIndex = { idx -> onSetFoldInnerLayoutMode(foldModes[idx]) },
                            height = 38.dp,
                            fontSize = 13.5.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                if (settingsState.foldInnerLayoutMode == com.ios27.appstore.data.settings.FoldInnerLayoutMode.DUAL_TAB) {
                                    R.string.settings_fold_inner_layout_dual_desc
                                } else {
                                    R.string.settings_fold_inner_layout_single_desc
                                }
                            ),
                            color = mutedColor,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
            }
        }

        // ---- Section 2: Library & Store Region ----
        item(key = "sec-library-region", contentType = "settings-section") {
            IosSettingsSectionTitle(stringResource(R.string.settings_library_store))
            IosSettingsCard {
                if (settingsState.moveInstalledAppsToSettings) {
                    val libraryContext = LocalContext.current
                    LaunchedEffect(Unit) {
                        com.ios27.appstore.data.repository.InstalledAppsRepository.ensureStarted(libraryContext)
                    }
                    val installedAppsList by com.ios27.appstore.data.repository.InstalledAppsRepository.installedApps.collectAsState()
                    val availableUpdatesList by com.ios27.appstore.data.repository.UpdatesRepository.availableUpdates.collectAsState()
                    val installedCount = installedAppsList.size
                    val updatesCount = availableUpdatesList.size
                    IosSettingsRow(
                        title = stringResource(
                            if (settingsState.mergeUpdatesWithInstalled) R.string.settings_installed_and_updates
                            else R.string.settings_installed
                        ),
                        showChevron = true,
                        onClick = { onNavigate(SettingsRoute.InstalledApps) },
                        trailingContent = when {
                            settingsState.mergeUpdatesWithInstalled && updatesCount > 0 -> {
                                {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFF3B30))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (updatesCount > 99) "99+" else updatesCount.toString(),
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            installedCount > 0 -> {
                                {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = installedCount.toString(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 15.sp,
                                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                        maxLines = 1
                                    )
                                }
                            }
                            else -> null
                        }
                    )
                    IosSettingsDivider()
                }

                IosSettingsRow(
                    title = stringResource(R.string.settings_purchased),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.PurchasedApps) },
                    trailingContent = if (purchasesState.items.isNotEmpty()) {
                        {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = purchasesState.items.size.toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                        }
                    } else null
                )

                IosSettingsDivider()

                val visibilityState by AppVisibilityManager.state.collectAsState()
                val ignoredUpdatesList by IgnoredUpdatesManager.entries.collectAsState()
                val skippedUpdatesList by IgnoredUpdatesManager.skippedEntries.collectAsState()
                val hiddenMutedCount = visibilityState.hiddenApps.size +
                    visibilityState.mutedApps.size +
                    ignoredUpdatesList.size +
                    skippedUpdatesList.size
                IosSettingsRow(
                    title = stringResource(R.string.hidden_and_muted_apps_title),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.HiddenApps) },
                    trailingContent = if (hiddenMutedCount > 0) {
                        {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = hiddenMutedCount.toString(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                        }
                    } else null
                )

                IosSettingsDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLanguageMenu = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_app_language),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .widthIn(max = 188.dp)
                            .wrapContentSize(Alignment.TopEnd)
                            .morphMenuAnchor(languageAnchor)
                            .clip(RoundedCornerShape(12.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedLanguageLabel,
                                color = mutedColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.UnfoldMore,
                                contentDescription = stringResource(R.string.settings_select_app_language_cd),
                                tint = mutedColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        AppLanguageMorphMenu(
                            expanded = showLanguageMenu,
                            selectedTag = settingsState.appLanguageTag,
                            isDark = isDark,
                            anchor = languageAnchor,
                            onDismissRequest = { showLanguageMenu = false },
                            onSelectLanguage = { tag ->
                                showLanguageMenu = false
                                onSetAppLanguage(tag)
                            }
                        )
                    }
                }

                IosSettingsDivider()

                val currentRegionLabel = if (settingsState.storeRegionMode == StoreRegionMode.ACCOUNT_REGION) {
                    accountRegionLabel
                } else {
                    stringResource(R.string.settings_all_regions)
                }
                val currentCurrencySummary = settingsState.storeCurrencySummary
                IosSettingsRow(
                    title = stringResource(R.string.settings_region_and_currency),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.StoreCurrency) },
                    trailingContent = {
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = currentRegionLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "·",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                maxLines = 1
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = currentCurrencySummary,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 15.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                )
            }
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 3: Downloads ----
        item(key = "sec-downloads", contentType = "settings-section") {
            IosSettingsSectionTitle(stringResource(R.string.settings_downloads))
            IosSettingsCard {
                val downloadNetworkLabel = when (settingsState.downloadNetworkMode) {
                    DownloadNetworkMode.ANY_NETWORK -> stringResource(R.string.settings_download_network_auto)
                    DownloadNetworkMode.WIFI_ONLY -> stringResource(R.string.settings_download_network_wifi)
                    DownloadNetworkMode.MOBILE_DATA_ONLY -> stringResource(R.string.settings_download_network_mobile)
                }
                val speedLimitLabel = if (!settingsState.isSpeedLimitEnabled) {
                    stringResource(R.string.settings_unlimited)
                } else {
                    settingsState.speedLimitSummary
                        .replace("MB/s", stringResource(R.string.settings_speed_unit_mb))
                        .replace("KB/s", stringResource(R.string.settings_speed_unit_kb))
                }
                IosSettingsRow(
                    title = stringResource(R.string.settings_download_preferences),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.DownloadPreferences) },
                    trailingContent = {
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = downloadNetworkLabel,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "·",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                maxLines = 1
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = speedLimitLabel,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 15.sp,
                                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                )

                IosSettingsDivider()

                IosSettingsRow(
                    title = stringResource(R.string.settings_download_sources),
                    trailingText = if (settingsState.downloadSourceAutoMode) {
                        stringResource(R.string.common_auto)
                    } else {
                        "${settingsState.enabledDownloadSources.size} ${stringResource(R.string.common_selected)}"
                    },
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.DownloadSources) }
                )

                IosSettingsDivider()

                val progressMap by com.ios27.appstore.installer.root.InstallManager.progressByPackage.collectAsState()
                val pausedMap by com.ios27.appstore.installer.root.InstallManager.pausedDownloads.collectAsState()
                val activeQueueCount = remember(progressMap, pausedMap) {
                    val activePkgs = HashSet<String>()
                    progressMap.forEach { (pkg, prog) ->
                        if (prog.phase == com.ios27.appstore.installer.root.InstallPhase.DOWNLOADING ||
                            prog.phase == com.ios27.appstore.installer.root.InstallPhase.CONNECTING ||
                            prog.phase == com.ios27.appstore.installer.root.InstallPhase.QUEUED ||
                            prog.phase == com.ios27.appstore.installer.root.InstallPhase.PAUSED
                        ) activePkgs += pkg
                    }
                    activePkgs += pausedMap.keys
                    activePkgs.size
                }
                IosSettingsRow(
                    title = stringResource(R.string.download_queue_title),
                    trailingText = if (activeQueueCount > 0) activeQueueCount.toString() else null,
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.DownloadQueue) }
                )

                IosSettingsDivider()

                val formattedApkCacheSize = remember(downloadedApksBytes) {
                    formatApkCacheBytes(downloadedApksBytes)
                }
                IosSettingsRow(
                    title = stringResource(R.string.settings_apk_storage),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.ApkStorage) },
                    trailingContent = {
                        Spacer(Modifier.width(8.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = formattedApkCacheSize,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                        }
                    }
                )

                IosSettingsDivider()

                val appPageButtonsEnabledCount = listOf(
                    settingsState.showGoToPlayButton,
                    settingsState.showAppMirrorSelector,
                    settingsState.showVersionsButton
                ).count { it }
                val appPageButtonsStatus = when (appPageButtonsEnabledCount) {
                    3 -> stringResource(R.string.settings_app_page_buttons_all_on)
                    0 -> stringResource(R.string.settings_app_page_buttons_off)
                    else -> stringResource(R.string.settings_app_page_buttons_count_on, appPageButtonsEnabledCount)
                }
                IosSettingsRow(
                    title = stringResource(R.string.settings_app_page_buttons),
                    trailingText = appPageButtonsStatus,
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.AppPageButtons) }
                )
            }
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 4: Installer Engine ----
        item(key = "sec-installer-engine", contentType = "settings-section") {
            IosSettingsSectionTitle(
                text = stringResource(R.string.settings_installer_engine),
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(engineBadge.labelRes),
                            color = engineBadge.tint,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        if (engineBadge.showGrantButton) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(IosBlue)
                                    .pressScale()
                                    .clickable {
                                        if (engineBadge.grantDhizuku) onGrantDhizuku() else onGrantShizuku()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_grant),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            )

            IosSettingsCard {
                val modes = InstallerMode.entries
                modes.forEachIndexed { index, mode ->
                    key(mode) {
                        val selected = installerStatus.mode == mode
                        val modeStatusTag = resolveModeRowStatus(mode, installerStatus)
                        val localizedModeLabel = when (mode) {
                            InstallerMode.AUTO -> stringResource(R.string.installer_mode_auto)
                            InstallerMode.SHIZUKU -> stringResource(R.string.installer_mode_shizuku)
                            InstallerMode.DHIZUKU -> stringResource(R.string.installer_mode_dhizuku)
                            InstallerMode.ROOT -> stringResource(R.string.installer_mode_root)
                            InstallerMode.STANDARD -> stringResource(R.string.installer_mode_standard)
                        }
                        val setupGuideCd = stringResource(R.string.installer_setup_guide_cd, localizedModeLabel)
                        val infoAnchor = rememberIosMorphMenuAnchor()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectInstallerMode(mode) }
                                .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = localizedModeLabel,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 16.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (modeStatusTag != null) {
                                    Text(
                                        text = stringResource(modeStatusTag.first),
                                        color = modeStatusTag.second,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }

                            // Dedicated (i) info button — NEVER changes the selected mode
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .morphMenuAnchor(infoAnchor)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onShowInstallerInfo(mode) }
                                    .semantics {
                                        contentDescription = setupGuideCd
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .border(1.4.dp, IosBlue, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "i",
                                        color = IosBlue,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 13.sp
                                    )
                                }

                                IosLiquidGlassMorphMenu(
                                    expanded = activeInfoMode == mode,
                                    onDismissRequest = onDismissInstallerInfo,
                                    anchor = infoAnchor,
                                    anchorCornerRadiusDp = 18.dp,
                                    targetCornerRadiusDp = 22.dp,
                                    horizontalAlignment = MorphMenuAlignment.End
                                ) { maxHeightDp ->
                                    InstallerInfoMorphCardContent(
                                        mode = mode,
                                        status = installerStatus,
                                        onDismiss = onDismissInstallerInfo,
                                        maxHeightDp = maxHeightDp
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier.width(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.common_selected),
                                        tint = IosBlue,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        if (index < modes.lastIndex) {
                            IosSettingsDivider()
                        }
                    }
                }
            }

            IosSettingsSectionFooter(
                text = when (installerStatus.mode) {
                    InstallerMode.AUTO -> stringResource(R.string.installer_footer_auto)
                    InstallerMode.SHIZUKU -> stringResource(R.string.installer_footer_shizuku)
                    InstallerMode.DHIZUKU -> stringResource(R.string.installer_footer_dhizuku)
                    InstallerMode.ROOT -> stringResource(R.string.installer_footer_root)
                    InstallerMode.STANDARD -> stringResource(R.string.installer_footer_standard)
                }
            )
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 5: Notifications ----
        item(key = "sec-notifications", contentType = "settings-section") {
            val toggleDownloadNotifications: (Boolean) -> Unit = { next ->
                onSetDownloadNotificationsEnabled(next)
                if (next) requestPostNotificationsIfNeeded()
            }
            val toggleUpdateNotifications: (Boolean) -> Unit = { next ->
                onSetUpdateNotificationsEnabled(next)
                if (next) requestPostNotificationsIfNeeded()
            }
            val toggleRecommendationNotifications: (Boolean) -> Unit = { next ->
                onSetRecommendationNotificationsEnabled(next)
                if (next) requestPostNotificationsIfNeeded()
            }

            IosSettingsSectionTitle(stringResource(R.string.settings_notifications))
            IosSettingsCard {
                IosSettingsSwitchRow(
                    title = stringResource(R.string.settings_download_notifications),
                    checked = settingsState.downloadNotificationsEnabled,
                    onCheckedChange = toggleDownloadNotifications
                )

                IosSettingsDivider()

                IosSettingsSwitchRow(
                    title = stringResource(R.string.settings_update_notifications),
                    checked = settingsState.updateNotificationsEnabled,
                    onCheckedChange = toggleUpdateNotifications
                )

                IosSettingsDivider()

                IosSettingsSwitchRow(
                    title = stringResource(R.string.settings_featured_smart_picks),
                    checked = settingsState.recommendationNotificationsEnabled,
                    onCheckedChange = toggleRecommendationNotifications
                )

                IosSettingsDivider()

                LaunchedEffect(Unit) {
                    com.ios27.appstore.data.availability.AppAvailabilityWatchlistStore.init(context)
                }
                val watchedApps by com.ios27.appstore.data.availability.AppAvailabilityWatchlistStore.entries.collectAsState()
                val availableCount = remember(watchedApps) {
                    watchedApps.count { it.status == com.ios27.appstore.data.availability.WatchStatus.AVAILABLE }
                }
                val waitingCount = remember(watchedApps) {
                    watchedApps.count { it.status == com.ios27.appstore.data.availability.WatchStatus.WAITING }
                }
                val availabilitySubtitle = when {
                    availableCount > 0 -> stringResource(
                        R.string.settings_availability_alerts_subtitle_available,
                        availableCount
                    )
                    waitingCount > 0 -> stringResource(
                        R.string.settings_availability_alerts_subtitle_watching,
                        waitingCount
                    )
                    else -> stringResource(R.string.settings_availability_alerts_subtitle_empty)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(SettingsRoute.AvailabilityAlerts) }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_availability_alerts_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = availabilitySubtitle,
                            color = if (availableCount > 0) IosGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.5.sp,
                            fontWeight = if (availableCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IosSettingsChevron()
                }
            }
            IosSettingsSectionFooter(
                text = stringResource(R.string.settings_notifications_footer)
            )
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 5c: Advanced Settings ----
        item(key = "sec-advanced", contentType = "settings-section") {
            IosSettingsCard {
                IosSettingsRow(
                    title = stringResource(R.string.settings_advanced),
                    subtitle = stringResource(R.string.settings_advanced_subtitle),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.AdvancedSettings) }
                )
            }
            Spacer(Modifier.height(22.dp))
        }

        // ---- Section 6: About & Credits ----
        item(key = "sec-credits", contentType = "settings-section") {
            val selfUpdateState by StoreSelfUpdateManager.state.collectAsState()
            IosSettingsSectionTitle(stringResource(R.string.settings_about))
            IosSettingsCard {
                IosSettingsRow(
                    title = stringResource(R.string.settings_credits),
                    showChevron = true,
                    onClick = { onNavigate(SettingsRoute.Credits) }
                )

                IosSettingsDivider()

                val pendingStoreRelease = selfUpdateState.availableRelease
                IosSettingsRow(
                    title = stringResource(R.string.settings_check_store_updates),
                    trailingText = if (selfUpdateState.isChecking) {
                        stringResource(R.string.store_update_checking)
                    } else null,
                    showChevron = !selfUpdateState.isChecking,
                    onClick = {
                        when {
                            selfUpdateState.isChecking -> Unit
                            pendingStoreRelease != null -> StoreSelfUpdateManager.openUpdateCard()
                            else -> StoreSelfUpdateManager.checkForStoreUpdateAsync(context, manual = true)
                        }
                    },
                    trailingContent = when {
                        selfUpdateState.isChecking -> {
                            {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.store_update_checking),
                                        color = mutedColor,
                                        fontSize = 13.5.sp,
                                        maxLines = 1
                                    )
                                    androidx.compose.material3.CircularProgressIndicator(
                                        color = IosBlue,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        pendingStoreRelease != null -> {
                            {
                                val badgeText = if (selfUpdateState.isDownloading) {
                                    "${(selfUpdateState.downloadProgress * 100f).toInt().coerceIn(0, 100)}%"
                                } else {
                                    pendingStoreRelease.tagName
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(IosBlue.copy(alpha = if (isDark) 0.22f else 0.14f))
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = badgeText,
                                        color = IosBlue,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        else -> null
                    }
                )
            }
            val feedbackMsg = selfUpdateState.feedbackMessage
            LaunchedEffect(selfUpdateState.feedbackToken) {
                if (selfUpdateState.feedbackToken > 0L && !feedbackMsg.isNullOrBlank()) {
                    kotlinx.coroutines.delay(6_000L)
                    StoreSelfUpdateManager.clearFeedback()
                }
            }
            if (!feedbackMsg.isNullOrBlank()) {
                val tint = if (selfUpdateState.feedbackIsError) IosRed else IosGreen
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tint.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = feedbackMsg,
                        color = tint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        item(key = "sec-app-version-footer", contentType = "version-footer") {
            val versionLabel = remember(context) { resolveDisplayAppVersion(context) }
            Spacer(Modifier.height(20.dp))
            Text(
                text = versionLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                style = AppTypography.footnote.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    textDirection = TextDirection.Ltr
                ),
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = null,
                        indication = null
                    ) {
                        StoreSelfUpdateManager.checkForStoreUpdateAsync(context, manual = true)
                    }
                    .padding(vertical = 4.dp)
                    .padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun IosSettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { clip = false }
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun AccountStatusBadge(
    label: String,
    tint: Color
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/* -------------------------------------------------------------------------- *
 * Shared iOS 27 Inset-Grouped Building Blocks
 * -------------------------------------------------------------------------- */

@Composable
internal fun IosSettingsSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text.uppercase(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

@Composable
internal fun IosSettingsSectionFooter(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp)
    )
}

@Composable
internal fun IosSettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color.White
    val borderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(IosSettingsCardShape)
            .background(cardBg)
            .border(0.5.dp, borderColor, IosSettingsCardShape),
        content = content
    )
}

@Composable
internal fun IosSettingsDivider(indented: Boolean = false) {
    val isDark = LocalAppColors.current.isDark
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    HorizontalDivider(
        modifier = Modifier.padding(start = if (indented) 56.dp else 16.dp),
        thickness = 0.5.dp,
        color = dividerColor
    )
}

@Composable
internal fun IosSettingsChevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
        modifier = Modifier.size(20.dp)
    )
}

@Composable
private fun DownloadPreferencesSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    isSpeedLimitEnabled: Boolean,
    speedLimitSummary: String,
    downloadNetworkMode: DownloadNetworkMode,
    autoUpdateAppsEnabled: Boolean,
    autoUpdateScope: com.ios27.appstore.data.settings.AutoUpdateScope,
    autoUpdateSelectedPackages: Set<String>,
    onOpenLimitDownloadSpeed: () -> Unit,
    onOpenAutoUpdateApps: () -> Unit,
    onSetDownloadNetworkMode: (DownloadNetworkMode) -> Unit,
    onSetAutoUpdateAppsEnabled: (Boolean) -> Unit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val context = LocalContext.current
    val installedAppsList by com.ios27.appstore.data.repository.InstalledAppsRepository.installedApps.collectAsState()
    LaunchedEffect(autoUpdateAppsEnabled, autoUpdateScope) {
        if (autoUpdateAppsEnabled &&
            autoUpdateScope == com.ios27.appstore.data.settings.AutoUpdateScope.SELECTED_APPS
        ) {
            com.ios27.appstore.data.repository.InstalledAppsRepository.ensureStarted(context)
        }
    }
    val isDark = LocalAppColors.current.isDark
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var showDownloadNetworkMenu by remember { mutableStateOf(false) }
    val downloadNetworkAnchor = rememberIosMorphMenuAnchor()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}
    val toggleAutoUpdate: (Boolean) -> Unit = { next ->
        onSetAutoUpdateAppsEnabled(next)
        if (next && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    val speedLabel = if (!isSpeedLimitEnabled) {
        stringResource(R.string.settings_unlimited)
    } else {
        speedLimitSummary
            .replace("MB/s", stringResource(R.string.settings_speed_unit_mb))
            .replace("KB/s", stringResource(R.string.settings_speed_unit_kb))
    }
    val selectedDownloadNetworkLabel = when (downloadNetworkMode) {
        DownloadNetworkMode.ANY_NETWORK -> stringResource(R.string.settings_download_network_auto)
        DownloadNetworkMode.WIFI_ONLY -> stringResource(R.string.settings_download_network_wifi)
        DownloadNetworkMode.MOBILE_DATA_ONLY -> stringResource(R.string.settings_download_network_mobile)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 10.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding + 24.dp
            )
    ) {
        IosSettingsCard {
            IosSettingsRow(
                title = stringResource(R.string.settings_limit_download_speed),
                showChevron = true,
                onClick = onOpenLimitDownloadSpeed,
                trailingContent = {
                    Spacer(Modifier.width(8.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = speedLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            )

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDownloadNetworkMenu = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_download_network),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .widthIn(max = 188.dp)
                        .wrapContentSize(Alignment.TopEnd)
                        .morphMenuAnchor(downloadNetworkAnchor)
                        .clip(RoundedCornerShape(12.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = selectedDownloadNetworkLabel,
                            color = mutedColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.UnfoldMore,
                            contentDescription = stringResource(R.string.settings_download_network_cd),
                            tint = mutedColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    DownloadNetworkMorphMenu(
                        expanded = showDownloadNetworkMenu,
                        selectedMode = downloadNetworkMode,
                        isDark = isDark,
                        anchor = downloadNetworkAnchor,
                        onDismissRequest = { showDownloadNetworkMenu = false },
                        onSelectMode = { mode ->
                            showDownloadNetworkMenu = false
                            onSetDownloadNetworkMode(mode)
                        }
                    )
                }
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { toggleAutoUpdate(!autoUpdateAppsEnabled) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_auto_update_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_auto_update_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = autoUpdateAppsEnabled,
                    onCheckedChange = toggleAutoUpdate
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = autoUpdateAppsEnabled,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                Column {
                    IosSettingsDivider()
                    val selectedInstalledCount = remember(autoUpdateSelectedPackages, installedAppsList) {
                        if (installedAppsList.isEmpty()) {
                            autoUpdateSelectedPackages.size
                        } else {
                            val installedSet = installedAppsList.asSequence().map { it.packageName }.toHashSet()
                            autoUpdateSelectedPackages.count { it in installedSet }
                        }
                    }
                    val scopeSummary = when (autoUpdateScope) {
                        com.ios27.appstore.data.settings.AutoUpdateScope.ALL_APPS ->
                            stringResource(R.string.settings_auto_update_scope_all)
                        com.ios27.appstore.data.settings.AutoUpdateScope.SELECTED_APPS ->
                            stringResource(
                                R.string.settings_auto_update_selected_count_fmt,
                                selectedInstalledCount
                            )
                    }
                    IosSettingsRow(
                        title = stringResource(R.string.settings_auto_update_apps_title),
                        subtitle = stringResource(R.string.settings_auto_update_apps_subtitle),
                        trailingText = scopeSummary,
                        showChevron = true,
                        onClick = onOpenAutoUpdateApps
                    )
                }
            }
        }
    }
}

private fun formatApkCacheBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 MB"
    bytes < 1024L * 1024L -> {
        val kb = (bytes / 1024L).coerceAtLeast(1L)
        "$kb KB"
    }
    else -> {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}

@Composable
private fun AdvancedSettingsSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    includeSideloadedUpdates: Boolean,
    mergeUpdatesWithInstalled: Boolean,
    moveInstalledAppsToSettings: Boolean,
    autoFocusSearchOnTabTap: Boolean,
    showAppPageBanners: Boolean,
    showDownloadTimeRemaining: Boolean,
    advancedGlassCustomization: Boolean = false,
    isFoldableDevice: Boolean = false,
    foldDualTabDetailMode: com.ios27.appstore.data.settings.FoldDualTabDetailMode =
        com.ios27.appstore.data.settings.FoldDualTabDetailMode.SAME_HALF,
    onSetIncludeSideloadedUpdates: (Boolean) -> Unit,
    onSetMergeUpdatesWithInstalled: (Boolean) -> Unit,
    onSetMoveInstalledAppsToSettings: (Boolean) -> Unit,
    onSetAutoFocusSearchOnTabTap: (Boolean) -> Unit,
    onSetShowAppPageBanners: (Boolean) -> Unit,
    onSetShowDownloadTimeRemaining: (Boolean) -> Unit,
    onSetAdvancedGlassCustomization: (Boolean) -> Unit = {},
    onSetFoldDualTabDetailMode: (com.ios27.appstore.data.settings.FoldDualTabDetailMode) -> Unit = {},
    onOpenAdvancedSources: () -> Unit,
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState()
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        IosSettingsCard {
            IosSettingsRow(
                title = stringResource(R.string.settings_advanced_sources),
                subtitle = stringResource(R.string.settings_advanced_sources_subtitle),
                showChevron = true,
                onClick = onOpenAdvancedSources
            )

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable {
                        onSetIncludeSideloadedUpdates(!includeSideloadedUpdates)
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_include_sideloaded_updates_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_include_sideloaded_updates_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = includeSideloadedUpdates,
                    onCheckedChange = onSetIncludeSideloadedUpdates
                )
            }
        }

        Spacer(Modifier.height(22.dp))
        IosSettingsSectionTitle(stringResource(R.string.settings_advanced_layout_section))
        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetMergeUpdatesWithInstalled(!mergeUpdatesWithInstalled) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_merge_updates_installed_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_merge_updates_installed_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = mergeUpdatesWithInstalled,
                    onCheckedChange = onSetMergeUpdatesWithInstalled
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetMoveInstalledAppsToSettings(!moveInstalledAppsToSettings) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_move_installed_to_settings_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_move_installed_to_settings_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = moveInstalledAppsToSettings,
                    onCheckedChange = onSetMoveInstalledAppsToSettings
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetAutoFocusSearchOnTabTap(!autoFocusSearchOnTabTap) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_auto_focus_search_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_auto_focus_search_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = autoFocusSearchOnTabTap,
                    onCheckedChange = onSetAutoFocusSearchOnTabTap
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetShowAppPageBanners(!showAppPageBanners) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_show_app_page_banners_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_show_app_page_banners_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = showAppPageBanners,
                    onCheckedChange = onSetShowAppPageBanners
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetShowDownloadTimeRemaining(!showDownloadTimeRemaining) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_download_time_remaining_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_download_time_remaining_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = showDownloadTimeRemaining,
                    onCheckedChange = onSetShowDownloadTimeRemaining
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetAdvancedGlassCustomization(!advancedGlassCustomization) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_advanced_customization_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_advanced_customization_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = advancedGlassCustomization,
                    onCheckedChange = onSetAdvancedGlassCustomization
                )
            }

            if (isFoldableDevice) {
                IosSettingsDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_fold_dual_tab_detail_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(10.dp))
                    val detailModes = com.ios27.appstore.data.settings.FoldDualTabDetailMode.entries
                    val detailLabels = listOf(
                        stringResource(R.string.settings_fold_detail_same_half),
                        stringResource(R.string.settings_fold_detail_opposite_half),
                        stringResource(R.string.settings_fold_detail_full_screen)
                    )
                    val selectedDetailIdx = detailModes.indexOf(foldDualTabDetailMode).coerceAtLeast(0)
                    IosLiquidGlassSegmentedControl(
                        items = detailLabels,
                        selectedIndex = selectedDetailIdx,
                        onSelectIndex = { idx -> onSetFoldDualTabDetailMode(detailModes[idx]) },
                        height = 38.dp,
                        fontSize = 12.5.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            when (foldDualTabDetailMode) {
                                com.ios27.appstore.data.settings.FoldDualTabDetailMode.SAME_HALF ->
                                    R.string.settings_fold_detail_same_half_desc
                                com.ios27.appstore.data.settings.FoldDualTabDetailMode.OPPOSITE_HALF ->
                                    R.string.settings_fold_detail_opposite_half_desc
                                com.ios27.appstore.data.settings.FoldDualTabDetailMode.FULL_SCREEN ->
                                    R.string.settings_fold_detail_full_screen_desc
                            }
                        ),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        IosSettingsSectionTitle(stringResource(R.string.backup_section_title))
        IosSettingsCard {
            IosSettingsRow(
                title = stringResource(R.string.backup_export_title),
                showChevron = true,
                onClick = onExportBackup
            )
            IosSettingsDivider()
            IosSettingsRow(
                title = stringResource(R.string.backup_import_title),
                showChevron = true,
                onClick = onImportBackup
            )
        }
        IosSettingsSectionFooter(stringResource(R.string.backup_section_footer))
    }
}

@Composable
private fun AdvancedSourcesSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState()
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 6.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding
            )
    ) {
        RepositoriesSourcesSections()
    }
}

@Composable
private fun ApkStorageSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    autoDeleteApksAfterInstall: Boolean,
    downloadedApksBytes: Long,
    onSetAutoDeleteApksAfterInstall: (Boolean) -> Unit,
    onClearDownloadedApks: () -> Unit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val formattedSize = remember(downloadedApksBytes) {
        formatApkCacheBytes(downloadedApksBytes)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 10.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding + 24.dp
            )
    ) {
        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable {
                        onSetAutoDeleteApksAfterInstall(!autoDeleteApksAfterInstall)
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_auto_delete_apks_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_auto_delete_apks_subtitle),
                        color = mutedColor,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = autoDeleteApksAfterInstall,
                    onCheckedChange = onSetAutoDeleteApksAfterInstall
                )
            }

            IosSettingsDivider()

            IosSettingsRow(
                title = stringResource(R.string.settings_clear_downloaded_apks_title),
                showChevron = false,
                onClick = onClearDownloadedApks,
                trailingContent = {
                    Spacer(Modifier.width(8.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = formattedSize,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun AppPageButtonsSubPage(
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    showGoToPlayButton: Boolean,
    externalStoreTarget: ExternalStoreTarget,
    showAppMirrorSelector: Boolean,
    showVersionsButton: Boolean,
    isDark: Boolean,
    onSetShowGoToPlayButton: (Boolean) -> Unit,
    onSetExternalStoreTarget: (ExternalStoreTarget) -> Unit,
    onSetShowAppMirrorSelector: (Boolean) -> Unit,
    onSetShowVersionsButton: (Boolean) -> Unit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val context = LocalContext.current
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var showExternalStoreMenu by remember { mutableStateOf(false) }
    val externalStoreAnchor = rememberIosMorphMenuAnchor()
    val isAuroraInstalled by produceState(initialValue = true, context) {
        value = withContext(Dispatchers.IO) {
            ExternalStoreLinkResolver.findInstalledAuroraPackage(context) != null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                top = topContentPadding + 10.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = bottomContentPadding + 24.dp
            )
    ) {
        IosSettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetShowGoToPlayButton(!showGoToPlayButton) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_show_external_store_button_fmt,
                        externalStoreTarget.displayName
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = showGoToPlayButton,
                    onCheckedChange = onSetShowGoToPlayButton
                )
            }

            AnimatedVisibility(
                visible = showGoToPlayButton,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    IosSettingsDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showExternalStoreMenu = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_external_store_target_title),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.settings_external_store_target_subtitle),
                                color = mutedColor,
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .widthIn(max = 176.dp)
                                .wrapContentSize(Alignment.TopEnd)
                                .morphMenuAnchor(externalStoreAnchor)
                                .clip(RoundedCornerShape(12.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = externalStoreTarget.displayName,
                                    color = mutedColor,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.UnfoldMore,
                                    contentDescription = stringResource(R.string.settings_external_store_target_title),
                                    tint = mutedColor,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            ExternalStoreTargetMorphMenu(
                                expanded = showExternalStoreMenu,
                                selectedTarget = externalStoreTarget,
                                isAuroraInstalled = isAuroraInstalled,
                                isDark = isDark,
                                anchor = externalStoreAnchor,
                                onDismissRequest = { showExternalStoreMenu = false },
                                onSelectTarget = { target ->
                                    showExternalStoreMenu = false
                                    onSetExternalStoreTarget(target)
                                }
                            )
                        }
                    }
                }
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetShowAppMirrorSelector(!showAppMirrorSelector) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_show_mirror_selector),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = showAppMirrorSelector,
                    onCheckedChange = onSetShowAppMirrorSelector
                )
            }

            IosSettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .clickable { onSetShowVersionsButton(!showVersionsButton) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_show_versions_button),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                IosLiquidGlassSwitch(
                    checked = showVersionsButton,
                    onCheckedChange = onSetShowVersionsButton
                )
            }
        }
    }
}

@Composable
internal fun IosSettingsRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    titleColor: Color? = null,
    showChevron: Boolean = false,
    showCheckmark: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = if (subtitle != null) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor ?: MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = if (showCheckmark) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingContent != null) {
            trailingContent()
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailingText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showCheckmark) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.common_selected),
                tint = IosBlue,
                modifier = Modifier.size(19.dp)
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            IosSettingsChevron()
        }
    }
}

private data class InstallerStatusBadgeSpec(
    @StringRes val labelRes: Int,
    val tint: Color,
    val showGrantButton: Boolean = false,
    val grantDhizuku: Boolean = false
)

private fun resolveInstallerBadge(
    status: InstallerStatus,
    appColors: AppColors
): InstallerStatusBadgeSpec = when (status.mode) {
    InstallerMode.STANDARD -> InstallerStatusBadgeSpec(R.string.installer_mode_standard, appColors.blue)
    InstallerMode.ROOT -> when {
        status.rootGranted -> InstallerStatusBadgeSpec(R.string.installer_status_root_granted, IosGreen)
        status.checkingRoot -> InstallerStatusBadgeSpec(R.string.installer_status_checking, appColors.secondaryLabel)
        else -> InstallerStatusBadgeSpec(R.string.installer_status_not_running, IosRed)
    }
    InstallerMode.SHIZUKU -> when {
        status.shizukuRunning && status.shizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_status_shizuku_ready, IosGreen)
        status.shizukuRunning && !status.shizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_status_permission_needed, IosOrange, showGrantButton = true)
        else -> InstallerStatusBadgeSpec(R.string.installer_status_not_running, IosRed)
    }
    InstallerMode.DHIZUKU -> when {
        status.dhizukuRunning && status.dhizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_dhizuku_ready, IosGreen)
        status.dhizukuRunning && !status.dhizukuGranted ->
            InstallerStatusBadgeSpec(
                R.string.installer_status_permission_needed,
                IosOrange,
                showGrantButton = true,
                grantDhizuku = true
            )
        else -> InstallerStatusBadgeSpec(R.string.installer_status_not_running, IosRed)
    }
    InstallerMode.AUTO -> when {
        status.rootGranted -> InstallerStatusBadgeSpec(R.string.installer_status_root_granted, IosGreen)
        status.shizukuRunning && status.shizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_status_shizuku_ready, IosGreen)
        status.dhizukuRunning && status.dhizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_dhizuku_ready, IosGreen)
        status.shizukuRunning && !status.shizukuGranted ->
            InstallerStatusBadgeSpec(R.string.installer_status_permission_needed, IosOrange, showGrantButton = true)
        status.dhizukuRunning && !status.dhizukuGranted ->
            InstallerStatusBadgeSpec(
                R.string.installer_status_permission_needed,
                IosOrange,
                showGrantButton = true,
                grantDhizuku = true
            )
        status.checkingRoot && !status.rootChecked ->
            InstallerStatusBadgeSpec(R.string.installer_status_checking, appColors.secondaryLabel)
        else -> InstallerStatusBadgeSpec(R.string.installer_status_not_running, appColors.secondaryLabel)
    }
}

private fun resolveModeRowStatus(
    mode: InstallerMode,
    status: InstallerStatus
): Pair<Int, Color>? = when (mode) {
    InstallerMode.AUTO -> when {
        status.rootGranted -> R.string.installer_status_using_root to IosGreen
        status.shizukuRunning && status.shizukuGranted -> R.string.installer_status_using_shizuku to IosGreen
        status.dhizukuRunning && status.dhizukuGranted -> R.string.installer_using_dhizuku to IosGreen
        status.shizukuRunning && !status.shizukuGranted -> R.string.installer_status_shizuku_perm_needed to IosOrange
        status.dhizukuRunning && !status.dhizukuGranted -> R.string.installer_status_permission_needed to IosOrange
        else -> R.string.installer_status_fallback_standard to Color(0xFF8E8E93)
    }
    InstallerMode.SHIZUKU -> when {
        status.shizukuRunning && status.shizukuGranted -> R.string.installer_status_ready to IosGreen
        status.shizukuRunning && !status.shizukuGranted -> R.string.installer_status_permission_needed to IosOrange
        else -> R.string.installer_status_not_running to IosRed
    }
    InstallerMode.DHIZUKU -> when {
        status.dhizukuRunning && status.dhizukuGranted -> R.string.installer_status_ready to IosGreen
        status.dhizukuRunning && !status.dhizukuGranted -> R.string.installer_status_permission_needed to IosOrange
        else -> R.string.installer_status_not_running to IosRed
    }
    InstallerMode.ROOT -> when {
        status.rootGranted -> R.string.installer_status_ready to IosGreen
        status.checkingRoot -> R.string.installer_status_checking to Color(0xFF8E8E93)
        else -> R.string.installer_status_not_running to IosRed
    }
    InstallerMode.STANDARD -> R.string.installer_status_always_available to Color(0xFF8E8E93)
}

private val ControlCentreRowShape = RoundedCornerShape(16.dp)

@Composable
private fun AvatarPickerMorphMenu(
    expanded: Boolean,
    hasCustomPhoto: Boolean,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onChooseCustomPhoto: () -> Unit,
    onSyncGooglePhoto: () -> Unit,
    onRemoveCustomPhoto: () -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val destructiveRed = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 32.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.Start
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 204.dp, max = 244.dp)
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            MorphMenuActionRow(
                title = stringResource(R.string.settings_choose_custom_photo),
                icon = Icons.Rounded.PhotoLibrary,
                tint = primaryText,
                isDark = isDark,
                onClick = onChooseCustomPhoto
            )
            MorphMenuActionRow(
                title = stringResource(R.string.settings_sync_google_photo),
                icon = Icons.Rounded.Sync,
                tint = primaryText,
                isDark = isDark,
                onClick = onSyncGooglePhoto
            )
            if (hasCustomPhoto) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                        .height(0.5.dp)
                        .background(hairline)
                )
                MorphMenuActionRow(
                    title = stringResource(R.string.settings_remove_custom_photo),
                    icon = Icons.Rounded.DeleteOutline,
                    tint = destructiveRed,
                    isDark = isDark,
                    onClick = onRemoveCustomPhoto
                )
            }
        }
    }
}

@Composable
private fun StoreRegionMorphMenu(
    expanded: Boolean,
    selectedMode: StoreRegionMode,
    accountRegionLabel: String,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onSelectMode: (StoreRegionMode) -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 12.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 204.dp, max = 276.dp)
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            StoreRegionOptionRow(
                title = accountRegionLabel,
                selected = selectedMode == StoreRegionMode.ACCOUNT_REGION,
                isDark = isDark,
                primaryText = primaryText,
                onClick = { onSelectMode(StoreRegionMode.ACCOUNT_REGION) }
            )
            StoreRegionOptionRow(
                title = stringResource(R.string.settings_all_regions),
                selected = selectedMode == StoreRegionMode.ALL_REGIONS_GLOBAL,
                isDark = isDark,
                primaryText = primaryText,
                onClick = { onSelectMode(StoreRegionMode.ALL_REGIONS_GLOBAL) }
            )
        }
    }
}

@Composable
private fun ExternalStoreTargetMorphMenu(
    expanded: Boolean,
    selectedTarget: ExternalStoreTarget,
    isAuroraInstalled: Boolean,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onSelectTarget: (ExternalStoreTarget) -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val mutedText = if (isDark) Color(0xFF8E8E93) else Color(0xFF6C6C70)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 12.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End
    ) { maxHeightDp ->
        val listHeight = (maxHeightDp - 12.dp).coerceIn(140.dp, 360.dp)
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 192.dp, max = 252.dp)
                .heightIn(max = listHeight)
                .verticalScroll(rememberScrollState())
                .padding(6.dp)
        ) {
            ExternalStoreTarget.entries.forEachIndexed { index, target ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp)
                            .height(0.5.dp)
                            .background(hairline)
                    )
                }
                val isSelected = selectedTarget == target
                val showNotInstalledHint =
                    target == ExternalStoreTarget.AURORA_STORE && !isAuroraInstalled
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectTarget(target) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.displayName,
                            color = primaryText,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showNotInstalledHint) {
                            Text(
                                text = stringResource(R.string.settings_external_store_not_installed),
                                color = mutedText,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.common_selected),
                            tint = IosBlue,
                            modifier = Modifier.size(17.dp)
                        )
                    } else {
                        Spacer(Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadNetworkMorphMenu(
    expanded: Boolean,
    selectedMode: DownloadNetworkMode,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onSelectMode: (DownloadNetworkMode) -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 12.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End
    ) { maxHeightDp ->
        val listHeight = (maxHeightDp - 12.dp).coerceIn(120.dp, 260.dp)
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 216.dp, max = 284.dp)
                .heightIn(max = listHeight)
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            StoreRegionOptionRow(
                title = stringResource(R.string.settings_download_network_auto_desc),
                selected = selectedMode == DownloadNetworkMode.ANY_NETWORK,
                isDark = isDark,
                primaryText = primaryText,
                onClick = { onSelectMode(DownloadNetworkMode.ANY_NETWORK) }
            )
            StoreRegionOptionRow(
                title = stringResource(R.string.settings_download_network_wifi),
                selected = selectedMode == DownloadNetworkMode.WIFI_ONLY,
                isDark = isDark,
                primaryText = primaryText,
                onClick = { onSelectMode(DownloadNetworkMode.WIFI_ONLY) }
            )
            StoreRegionOptionRow(
                title = stringResource(R.string.settings_download_network_mobile),
                selected = selectedMode == DownloadNetworkMode.MOBILE_DATA_ONLY,
                isDark = isDark,
                primaryText = primaryText,
                onClick = { onSelectMode(DownloadNetworkMode.MOBILE_DATA_ONLY) }
            )
        }
    }
}

@Composable
private fun AppLanguageMorphMenu(
    expanded: Boolean,
    selectedTag: String,
    isDark: Boolean,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onSelectLanguage: (String) -> Unit
) {
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val systemDefaultLabel = stringResource(R.string.language_system_default)
    val languages = AppLanguageManager.SUPPORTED_LANGUAGES

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 12.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.End
    ) { maxHeightDp ->
        val listHeight = (maxHeightDp - 12.dp).coerceIn(140.dp, 320.dp)
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 212.dp, max = 276.dp)
                .heightIn(max = listHeight)
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            languages.forEach { option ->
                key(option.tag.ifEmpty { "__system__" }) {
                    val displayTitle = if (option.tag.isEmpty()) {
                        systemDefaultLabel
                    } else {
                        option.nativeName
                    }
                    StoreRegionOptionRow(
                        title = displayTitle,
                        selected = selectedTag == option.tag,
                        isDark = isDark,
                        primaryText = primaryText,
                        onClick = { onSelectLanguage(option.tag) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StoreRegionOptionRow(
    title: String,
    selected: Boolean,
    isDark: Boolean,
    primaryText: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bgColor = when {
        pressed -> if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        selected -> if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(ControlCentreRowShape)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(width = 20.dp, height = 18.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.common_selected),
                    tint = IosBlue,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Text(
            text = title,
            color = primaryText,
            fontSize = 14.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MorphMenuActionRow(
    title: String,
    icon: ImageVector,
    tint: Color,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bgColor = if (pressed) {
        if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(ControlCentreRowShape)
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            color = tint,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun MorphConfirmMenu(
    expanded: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    destructive: Boolean,
    anchor: IosMorphMenuAnchor?,
    anchorCornerRadiusDp: Dp = 18.dp,
    horizontalAlignment: MorphMenuAlignment = MorphMenuAlignment.Center,
    preferAbove: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val cancelBg = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val confirmBg = if (destructive) {
        if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    } else {
        IosBlue
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        anchor = anchor,
        anchorCornerRadiusDp = anchorCornerRadiusDp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = horizontalAlignment,
        preferAbove = preferAbove
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 220.dp, max = 276.dp)
                .padding(15.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = primaryText,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (message.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = message,
                    color = secondaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(cancelBg)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(confirmBg)
                        .pressScale(0.96f)
                        .clickable(role = Role.Button, onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = confirmLabel,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun resolveDisplayAppVersion(context: Context): String {
    val versionName = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull() ?: BuildConfig.VERSION_NAME
    val normalized = versionName.removePrefix("v").removePrefix("V")
    return "v$normalized"
}

private tailrec fun Context.findSettingsActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSettingsActivity()
    else -> null
}
