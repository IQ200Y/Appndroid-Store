package com.ios27.appstore.ui.components

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PriceFormatter
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.ui.theme.LocalAppColors
import com.ios27.appstore.ui.theme.LocalLiquidGlassConfig
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.tanh

enum class IosActionButtonVariant {
    PRIMARY_BLUE,
    SECONDARY_PILL,
    HERO_FROSTED,
    HERO_TRANSLUCENT,
    HERO_TRANSLUCENT_BORDERLESS
}

private val IOS_BLUE = Color(0xFF007AFF)
private val CIRCLE_SIZE = 29.dp

@Immutable
data class PackageTransferSlice(
    val isMatching: Boolean = false,
    val phase: InstallPhase = InstallPhase.IDLE,
    val progress: Float = 0f
)

@Immutable
data class PackagePausedSlice(
    val isPaused: Boolean = false,
    val progress: Float = 0f
)

private enum class ActionVisualBucket {
    PILL_IDLE,
    CLOUD_REDOWNLOAD,
    CIRCLE_ACTIVE,
    PAUSED_RESUME
}

private enum class CircleSubState {
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    INSTALLING,
    SUCCESS
}

/**
 * Unified 120Hz iOS 27 App Store action control supporting GET / Price / Sale /
 * OPEN / UPDATE / Cloud Redownload / Connecting / Determinate Download Pause Ring /
 * Resume / Installing / Success transitions with per-package filtered flows and
 * optional scroll-safe micro-drag physics on the Product Detail primary button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IosAppActionButton(
    app: AppInfo,
    modifier: Modifier = Modifier,
    variant: IosActionButtonVariant = IosActionButtonVariant.SECONDARY_PILL,
    compact: Boolean = false,
    forcedMirror: DownloadSourceId? = null,
    enableMicroDrag: Boolean = false,
    compactTodayFooterStyle: Boolean = false,
    onInterceptStartClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isDark = LocalAppColors.current.isDark

    // Zero-allocation per-key SnapshotStateMap reads via the single app-wide holder:
    // 0 coroutines and 0 Flow.map pipelines per button at runtime!
    val sharedState = LocalStoreActionButtonState.current
    val transferSlice: PackageTransferSlice
    val pausedSlice: PackagePausedSlice
    val isPreviouslyInstalled: Boolean
    val installedNow: Boolean
    val isKnownUpdate: Boolean
    val installedVersionCode: Long?
    val installedVersionName: String?
    val isIgnoredUpdate: Boolean
    val isArchivedDelisted: Boolean
    val isOwned: Boolean

    if (sharedState != null) {
        val pkg = app.packageName
        transferSlice = sharedState.transfers[pkg] ?: PackageTransferSlice()
        pausedSlice = sharedState.paused[pkg] ?: PackagePausedSlice()
        isPreviouslyInstalled = sharedState.previouslyInstalled[pkg] == true
        installedNow = sharedState.isLaunchable(pkg, app.isInstalled)
        isKnownUpdate = sharedState.availableUpdates[pkg] == true
        installedVersionCode = sharedState.installedVersions[pkg]
        installedVersionName = sharedState.installedVersionNames[pkg]
        val skippedEntry = sharedState.skippedUpdates[pkg]
        isIgnoredUpdate = sharedState.ignoredUpdates[pkg] == true ||
            com.ios27.appstore.data.settings.IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = skippedEntry,
                remoteVersionCode = app.versionCode,
                remoteVersionName = app.versionName
            )
        isArchivedDelisted = sharedState.archivedDelisted[pkg] == true
        isOwned = if (!app.isFree) sharedState.ownedPackages[pkg] == true else false
    } else {
        val initialTransfer = remember(app.packageName) {
            InstallManager.progressByPackage.value[app.packageName]?.let { p ->
                PackageTransferSlice(
                    isMatching = true,
                    phase = p.phase,
                    progress = p.progress.coerceIn(0f, 1f)
                )
            } ?: PackageTransferSlice()
        }
        transferSlice = remember(app.packageName) {
            InstallerEngine.observePackageTransfer(app.packageName)
                .map { p ->
                    if (p != null) {
                        PackageTransferSlice(
                            isMatching = true,
                            phase = p.phase,
                            progress = p.progress.coerceIn(0f, 1f)
                        )
                    } else {
                        PackageTransferSlice()
                    }
                }
                .distinctUntilChanged()
        }.collectAsState(initial = initialTransfer).value

        val initialPaused = remember(app.packageName) {
            InstallManager.pausedDownloads.value[app.packageName]?.let { paused ->
                PackagePausedSlice(
                    isPaused = true,
                    progress = paused.progress.coerceIn(0f, 1f)
                )
            } ?: PackagePausedSlice()
        }
        pausedSlice = remember(app.packageName) {
            InstallerEngine.observePackagePaused(app.packageName)
                .map { paused ->
                    if (paused != null) {
                        PackagePausedSlice(
                            isPaused = true,
                            progress = paused.progress.coerceIn(0f, 1f)
                        )
                    } else {
                        PackagePausedSlice()
                    }
                }
                .distinctUntilChanged()
        }.collectAsState(initial = initialPaused).value

        isPreviouslyInstalled = remember(app.packageName) {
            InstallerEngine.previouslyInstalledPackages
                .map { app.packageName in it }
                .distinctUntilChanged()
        }.collectAsState(initial = app.packageName in InstallerEngine.previouslyInstalledPackages.value).value

        installedNow = remember(app.packageName, app.isInstalled) {
            InstalledPackageMonitor.launchablePackages
                .map { packages ->
                    if (!InstalledPackageMonitor.isLoaded) app.isInstalled
                    else app.packageName in packages
                }
                .distinctUntilChanged()
        }.collectAsState(
            initial = if (!InstalledPackageMonitor.isLoaded) app.isInstalled
            else app.packageName in InstalledPackageMonitor.launchablePackages.value
        ).value

        isKnownUpdate = remember(app.packageName) {
            UpdatesRepository.availableUpdatePackages
                .map { app.packageName in it }
                .distinctUntilChanged()
        }.collectAsState(initial = app.packageName in UpdatesRepository.availableUpdatePackages.value).value

        installedVersionCode = remember(app.packageName) {
            InstalledPackageMonitor.installedVersions
                .map { versions -> versions[app.packageName] }
                .distinctUntilChanged()
        }.collectAsState(
            initial = InstalledPackageMonitor.currentInstalledVersions()?.get(app.packageName)
        ).value

        installedVersionName = remember(app.packageName) {
            com.ios27.appstore.data.repository.InstalledAppsRepository.installedApps
                .map { apps -> apps.firstOrNull { it.packageName == app.packageName }?.versionName }
                .distinctUntilChanged()
        }.collectAsState(
            initial = com.ios27.appstore.data.repository.InstalledAppsRepository.installedApps.value
                .firstOrNull { it.packageName == app.packageName }
                ?.versionName
        ).value

        val isPermanentlyIgnored = remember(app.packageName) {
            com.ios27.appstore.data.settings.IgnoredUpdatesManager.ignoredPackages
                .map { app.packageName in it }
                .distinctUntilChanged()
        }.collectAsState(
            initial = app.packageName in com.ios27.appstore.data.settings.IgnoredUpdatesManager.ignoredPackages.value
        ).value
        val skippedEntry = remember(app.packageName) {
            com.ios27.appstore.data.settings.IgnoredUpdatesManager.skippedByPackage
                .map { it[app.packageName] }
                .distinctUntilChanged()
        }.collectAsState(
            initial = com.ios27.appstore.data.settings.IgnoredUpdatesManager.skippedByPackage.value[app.packageName]
        ).value
        isIgnoredUpdate = isPermanentlyIgnored ||
            com.ios27.appstore.data.settings.IgnoredUpdatesManager.isVersionSkippedForEntry(
                entry = skippedEntry,
                remoteVersionCode = app.versionCode,
                remoteVersionName = app.versionName
            )

        isArchivedDelisted = remember(app.packageName) {
            com.ios27.appstore.installer.root.InstallSourceTracker.archivedDelistedPackages
                .map { app.packageName in it }
                .distinctUntilChanged()
        }.collectAsState(
            initial = app.packageName in com.ios27.appstore.installer.root.InstallSourceTracker.archivedDelistedPackages.value
        ).value

        isOwned = remember(app.packageName, app.isFree) {
            if (!app.isFree) {
                PurchasesRepository.ownedPackages
                    .map { app.packageName in it }
                    .distinctUntilChanged()
            } else {
                flowOf(false)
            }
        }.collectAsState(
            initial = if (!app.isFree) app.packageName in PurchasesRepository.ownedPackages.value else false
        ).value
    }

    val fullFree = app.isFullDiscountFree
    val isFreeApp = app.isFree && !fullFree
    val displaySnapshot = if (isFreeApp) null else CurrencyRepository.displaySnapshot.collectAsState().value

    val (price, original) = remember(
        isFreeApp,
        fullFree,
        app.formattedPrice,
        app.originalPrice,
        app.rawPriceMicros,
        app.rawOriginalPriceMicros,
        app.rawCurrencyCode,
        displaySnapshot
    ) {
        if (isFreeApp || displaySnapshot == null) {
            "" to null
        } else {
            val formattedPrice = if (fullFree) {
                ""
            } else {
                PriceFormatter.formatPrice(
                    rawPrice = app.formattedPrice.orEmpty(),
                    snapshot = displaySnapshot,
                    rawPriceMicros = app.rawPriceMicros,
                    rawCurrencyCode = app.rawCurrencyCode
                )
            }
            val formattedOriginal = app.originalPrice
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    PriceFormatter.formatPrice(
                        rawPrice = it,
                        snapshot = displaySnapshot,
                        rawPriceMicros = app.rawOriginalPriceMicros ?: 0L,
                        rawCurrencyCode = app.rawCurrencyCode
                    )
                }
                ?.takeIf { it.isNotBlank() && it != formattedPrice }
            formattedPrice to formattedOriginal
        }
    }

    val isPaid = !app.isFree && !fullFree && price.isNotBlank() && !isOwned
    val installedVer = installedVersionCode
    val isPackageInstalled = installedNow || installedVer != null
    val isUpdateSuppressed = isIgnoredUpdate ||
        isArchivedDelisted ||
        app.metadataSource.equals("archive-delisted", ignoreCase = true)
    val isPlaySource = app.source.equals("play", ignoreCase = true)
    val isSignedInPlay = UpdatesRepository.isSignedInPlaySource(app.source)
    val canEvaluateLocalUpdate = !isPlaySource ||
        isSignedInPlay ||
        (app.versionName.isNotBlank() && !installedVersionName.isNullOrBlank())
    val appHasNewerStoreVersion = !isUpdateSuppressed &&
        installedVer != null &&
        canEvaluateLocalUpdate &&
        UpdatesRepository.isEligibleVersionUpdate(
            installedVersionCode = installedVer,
            installedVersionName = installedVersionName,
            remoteVersionCode = app.versionCode,
            remoteVersionName = app.versionName,
            allowLowerSemVerOnHigherVersionCode = isPlaySource,
            allowSameVersionNameOnHigherVersionCode = isSignedInPlay,
            packageName = app.packageName
        )
    val legacyFlaggedUpdate = !isUpdateSuppressed &&
        !isPlaySource &&
        app.installState == InstallState.UPDATE &&
        (app.versionCode <= 0L || installedVer == null || appHasNewerStoreVersion)
    val hasPendingUpdate = isPackageInstalled && !isUpdateSuppressed &&
        (isKnownUpdate || appHasNewerStoreVersion || legacyFlaggedUpdate)
    val isRedownload = !isPackageInstalled &&
        !isPaid &&
        (isOwned || isPreviouslyInstalled || app.installState == InstallState.CLOUD)

    val justSucceeded = !hasPendingUpdate &&
        transferSlice.isMatching &&
        transferSlice.phase == InstallPhase.SUCCESS
    var showSuccess by remember(app.packageName) { mutableStateOf(false) }
    LaunchedEffect(justSucceeded, app.packageName) {
        if (justSucceeded) {
            showSuccess = true
            delay(1400)
            showSuccess = false
        } else {
            showSuccess = false
        }
    }

    val isQueued = transferSlice.isMatching && transferSlice.phase == InstallPhase.QUEUED
    val isConnecting = transferSlice.isMatching && transferSlice.phase == InstallPhase.CONNECTING
    val isDownloading = transferSlice.isMatching && transferSlice.phase == InstallPhase.DOWNLOADING
    val isInstalling = transferSlice.isMatching && transferSlice.phase == InstallPhase.INSTALLING
    val isPaused = !isQueued && !isConnecting && !isDownloading && !isInstalling && !showSuccess &&
        (pausedSlice.isPaused || (transferSlice.isMatching && transferSlice.phase == InstallPhase.PAUSED))
    val isFailed = transferSlice.isMatching && transferSlice.phase == InstallPhase.FAILED

    val visualBucket = when {
        isQueued || isConnecting || isDownloading || isInstalling || showSuccess -> ActionVisualBucket.CIRCLE_ACTIVE
        isPaused -> ActionVisualBucket.PAUSED_RESUME
        isPackageInstalled -> ActionVisualBucket.PILL_IDLE
        isRedownload -> ActionVisualBucket.CLOUD_REDOWNLOAD
        else -> ActionVisualBucket.PILL_IDLE
    }

    val circleSubState = when {
        showSuccess -> CircleSubState.SUCCESS
        isInstalling -> CircleSubState.INSTALLING
        isDownloading -> CircleSubState.DOWNLOADING
        isQueued -> CircleSubState.QUEUED
        else -> CircleSubState.CONNECTING
    }

    val idleLabel = when {
        hasPendingUpdate -> stringResource(R.string.action_update)
        isPackageInstalled -> stringResource(R.string.action_open)
        isPaid -> price
        else -> stringResource(R.string.action_get)
    }

    val accessibilityLabel = when (visualBucket) {
        ActionVisualBucket.CIRCLE_ACTIVE -> when (circleSubState) {
            CircleSubState.QUEUED -> stringResource(R.string.action_waiting_app, app.name)
            CircleSubState.CONNECTING -> stringResource(R.string.action_connecting_app, app.name)
            CircleSubState.DOWNLOADING -> stringResource(R.string.action_pause_app, app.name)
            CircleSubState.INSTALLING -> stringResource(R.string.action_installing_app, app.name)
            CircleSubState.SUCCESS -> stringResource(R.string.action_installed_app, app.name)
        }
        ActionVisualBucket.PAUSED_RESUME -> stringResource(R.string.action_resume_app, app.name)
        ActionVisualBucket.CLOUD_REDOWNLOAD -> stringResource(R.string.action_redownload_app, app.name)
        ActionVisualBucket.PILL_IDLE -> "$idleLabel ${app.name}"
    }

    val onActionClick: () -> Unit = {
        when (visualBucket) {
            ActionVisualBucket.CIRCLE_ACTIVE -> {
                if (circleSubState == CircleSubState.DOWNLOADING) {
                    InstallerEngine.pauseDownload(app.packageName)
                }
            }
            ActionVisualBucket.PAUSED_RESUME -> {
                InstallerEngine.resumeDownload(app, forcedSource = forcedMirror)
            }
            ActionVisualBucket.CLOUD_REDOWNLOAD,
            ActionVisualBucket.PILL_IDLE -> {
                if (isPaid && !isPackageInstalled) {
                    openPlayListing(context, app.packageName)
                } else if (isPackageInstalled && !hasPendingUpdate) {
                    InstallManager.open(app.packageName)
                } else if (onInterceptStartClick != null) {
                    if (isFailed) {
                        InstallerEngine.clearDownloadError(app.packageName)
                    }
                    onInterceptStartClick()
                } else {
                    if (isFailed) {
                        InstallerEngine.clearDownloadError(app.packageName)
                    }
                    if (fullFree) {
                        LiquidGlassNotificationManager.show(
                            message = context.getString(R.string.action_toast_free_deal),
                            type = LiquidGlassNotificationType.Success
                        )
                    }
                    when {
                        InstallerEngine.needsShizukuPermissionPrompt(context) -> {
                            InstallerEngine.requestShizukuPermission()
                            InstallManager.notifyUser(
                                context.getString(R.string.action_toast_shizuku_permission)
                            )
                        }
                        InstallerEngine.needsDhizukuPermissionPrompt(context) -> {
                            InstallerEngine.requestDhizukuPermission(context)
                            InstallManager.notifyUser(
                                context.getString(R.string.installer_dhizuku_permission_needed)
                            )
                        }
                        !canInstallPackages(context) -> {
                            InstallManager.notifyUser(
                                context.getString(R.string.action_toast_install_unknown)
                            )
                            requestInstallPermission(context)
                        }
                        else -> {
                            val targetApp = if (hasPendingUpdate) {
                                UpdatesRepository.findUpdateApp(context, app.packageName) ?: app
                            } else {
                                app
                            }
                            val effectiveForcedMirror = forcedMirror ?: if (hasPendingUpdate) {
                                UpdatesRepository.resolveUpdateForcedSource(
                                    context = context,
                                    packageName = targetApp.packageName,
                                    appSource = targetApp.source,
                                    metadataSource = targetApp.metadataSource
                                )
                            } else {
                                null
                            }
                            InstallerEngine.startDownload(targetApp, forcedSource = effectiveForcedMirror)
                        }
                    }
                }
            }
        }
    }

    val slotHeight = when {
        compactTodayFooterStyle -> 28.dp
        compact -> 30.dp
        else -> 32.dp
    }
    val effectiveVariant = if (compactTodayFooterStyle) {
        IosActionButtonVariant.HERO_TRANSLUCENT
    } else {
        variant
    }
    val showSurfaceOverlay = visualBucket == ActionVisualBucket.PILL_IDLE ||
        visualBucket == ActionVisualBucket.PAUSED_RESUME
    val haptic = LocalHapticFeedback.current
    val contextMenuController = LocalAppContextMenuController.current
    var showCancelMenu by remember(app.packageName) { mutableStateOf(false) }
    var showDeleteMenu by remember(app.packageName) { mutableStateOf(false) }
    val actionAnchor = rememberIosMorphMenuAnchor()

    val isPausedResume = visualBucket == ActionVisualBucket.PAUSED_RESUME
    val isQueuedCancelable = visualBucket == ActionVisualBucket.CIRCLE_ACTIVE &&
        (circleSubState == CircleSubState.QUEUED ||
            circleSubState == CircleSubState.DOWNLOADING ||
            circleSubState == CircleSubState.CONNECTING)
    val isCancelableLongPress = isPausedResume || isQueuedCancelable
    val isInstalledDeletable = visualBucket == ActionVisualBucket.PILL_IDLE && installedNow
    val hasActionLongPressMenu = isCancelableLongPress || isInstalledDeletable

    LaunchedEffect(visualBucket, circleSubState, installedNow) {
        if (!isCancelableLongPress && showCancelMenu) {
            showCancelMenu = false
        }
        if (!isInstalledDeletable && showDeleteMenu) {
            showDeleteMenu = false
        }
    }

    val isActionMenuOpen = (showCancelMenu && isCancelableLongPress) || (showDeleteMenu && isInstalledDeletable)
    DisposableEffect(contextMenuController, isActionMenuOpen) {
        if (isActionMenuOpen) {
            contextMenuController?.onActionButtonMenuVisibilityChanged(true)
            onDispose { contextMenuController?.onActionButtonMenuVisibilityChanged(false) }
        } else {
            onDispose {}
        }
    }

    val onActionLongPress: () -> Unit = {
        contextMenuController?.onActionButtonLongPressTriggered()
        if (isCancelableLongPress) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            showDeleteMenu = false
            showCancelMenu = true
        } else if (isInstalledDeletable) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            showCancelMenu = false
            showDeleteMenu = true
        }
    }
    val longPressLabel = when {
        isCancelableLongPress -> stringResource(R.string.action_cancel_download)
        isInstalledDeletable -> stringResource(R.string.action_delete_app)
        else -> ""
    }

    val dragEnabled = LocalLiquidGlassConfig.current.interactiveDragEnabled
    val useMicroDrag = enableMicroDrag && dragEnabled
    val buttonInteraction = remember { MutableInteractionSource() }
    val isButtonPressed by buttonInteraction.collectIsPressedAsState()
    val buttonPressScale by animateFloatAsState(
        targetValue = if (!useMicroDrag && isButtonPressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "actionButtonPressScale"
    )
    DisposableEffect(contextMenuController, isButtonPressed) {
        if (isButtonPressed) {
            contextMenuController?.onActionButtonPressStart()
            onDispose { contextMenuController?.onActionButtonPressEnd() }
        } else {
            onDispose {}
        }
    }

    val gestureModifier = if (useMicroDrag) {
        Modifier.scrollSafeMicroDrag(
            enabled = true,
            showSurfaceSheen = showSurfaceOverlay,
            accessibilityLabel = accessibilityLabel,
            enableLongPress = hasActionLongPressMenu,
            longPressLabel = longPressLabel,
            onPressStart = { contextMenuController?.onActionButtonPressStart() },
            onPressEnd = { contextMenuController?.onActionButtonPressEnd() },
            onClick = onActionClick,
            onLongPress = onActionLongPress
        )
    } else {
        Modifier
            .graphicsLayer {
                scaleX = buttonPressScale
                scaleY = buttonPressScale
            }
            .combinedClickable(
                interactionSource = buttonInteraction,
                indication = null,
                role = Role.Button,
                onClickLabel = accessibilityLabel,
                onLongClickLabel = longPressLabel.ifBlank { null },
                onClick = onActionClick,
                onLongClick = onActionLongPress
            )
    }

    Box(
        modifier = modifier
            .then(if (hasActionLongPressMenu) Modifier.morphMenuAnchor(actionAnchor) else Modifier)
            .then(gestureModifier),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = visualBucket,
            transitionSpec = {
                val enterDuration = if (targetState == ActionVisualBucket.CIRCLE_ACTIVE) 220 else 240
                val exitDuration = 160
                (fadeIn(animationSpec = tween(durationMillis = enterDuration)) togetherWith
                    fadeOut(animationSpec = tween(durationMillis = exitDuration)))
                    .using(
                        SizeTransform(clip = false) { _, _ ->
                            spring(
                                dampingRatio = 0.84f,
                                stiffness = 480f
                            )
                        }
                    )
            },
            label = "actionButtonMorph"
        ) { bucket ->
            when (bucket) {
                ActionVisualBucket.CLOUD_REDOWNLOAD -> {
                    val strokeColor = if (effectiveVariant == IosActionButtonVariant.HERO_TRANSLUCENT ||
                        effectiveVariant == IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS
                    ) {
                        Color.White
                    } else {
                        IOS_BLUE
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = if (compactTodayFooterStyle) 70.dp else if (compact) 32.dp else 40.dp)
                            .height(slotHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        CloudDownloadOutlineGlyph(
                            modifier = Modifier.size(if (compactTodayFooterStyle) 22.dp else 24.dp),
                            tint = strokeColor,
                            strokeWidth = 1.85.dp
                        )
                    }
                }

                ActionVisualBucket.CIRCLE_ACTIVE -> {
                    ActiveTransferCircle(
                        subState = circleSubState,
                        progress = transferSlice.progress,
                        variant = effectiveVariant,
                        isDark = isDark
                    )
                }

                ActionVisualBucket.PAUSED_RESUME -> {
                    val (bgMod, contentTint) = resolvePillStyle(
                        variant = effectiveVariant,
                        isDark = isDark,
                        compactTodayFooterStyle = compactTodayFooterStyle
                    )
                    Row(
                        modifier = Modifier
                            .then(if (compactTodayFooterStyle) Modifier.widthIn(min = 70.dp) else Modifier)
                            .height(slotHeight)
                            .clip(CircleShape)
                            .then(bgMod)
                            .padding(
                                horizontal = when {
                                    compactTodayFooterStyle -> 14.dp
                                    compact -> 11.dp
                                    else -> 13.dp
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                    ) {
                        CloudDownloadOutlineGlyph(
                            modifier = Modifier.size(if (compactTodayFooterStyle) 15.dp else 16.dp),
                            tint = contentTint,
                            strokeWidth = 1.45.dp
                        )
                        Text(
                            text = stringResource(R.string.action_resume),
                            color = contentTint,
                            fontSize = if (compactTodayFooterStyle) 13.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                ActionVisualBucket.PILL_IDLE -> {
                    val (bgMod, contentTint) = resolvePillStyle(
                        variant = effectiveVariant,
                        isDark = isDark,
                        compactTodayFooterStyle = compactTodayFooterStyle
                    )
                    val mutedTint = when (effectiveVariant) {
                        IosActionButtonVariant.PRIMARY_BLUE -> Color.White.copy(alpha = 0.78f)
                        IosActionButtonVariant.HERO_TRANSLUCENT,
                        IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS -> Color.White.copy(alpha = 0.78f)
                        IosActionButtonVariant.HERO_FROSTED -> Color(0xFF6E6E73)
                        IosActionButtonVariant.SECONDARY_PILL ->
                            if (isDark) Color(0xFF98989D) else Color(0xFF86868B)
                    }
                    val pillWidth = when {
                        compactTodayFooterStyle && isPaid && original != null -> Modifier.widthIn(min = 112.dp)
                        compactTodayFooterStyle && fullFree && original != null -> Modifier.widthIn(min = 96.dp)
                        compactTodayFooterStyle -> Modifier.widthIn(min = 70.dp)
                        isPaid && original != null -> Modifier.widthIn(min = 124.dp)
                        fullFree && original != null -> Modifier.widthIn(min = 104.dp)
                        isPaid -> Modifier.widthIn(min = if (compact) 68.dp else 84.dp)
                        compact -> Modifier.widthIn(min = 68.dp)
                        else -> Modifier.width(84.dp)
                    }
                    Box(
                        modifier = pillWidth
                            .height(slotHeight)
                            .clip(CircleShape)
                            .then(bgMod)
                            .then(
                                when {
                                    compactTodayFooterStyle -> Modifier.padding(horizontal = 14.dp)
                                    compact || (isPaid && original != null) -> Modifier.padding(horizontal = 12.dp)
                                    else -> Modifier
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (original != null && !installedNow && (isPaid || fullFree)) {
                                Text(
                                    text = original,
                                    color = mutedTint,
                                    fontSize = if (fullFree) 10.sp else 11.sp,
                                    fontWeight = FontWeight.Normal,
                                    textDecoration = TextDecoration.LineThrough,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = idleLabel,
                                color = contentTint,
                                fontSize = when {
                                    compactTodayFooterStyle -> 13.sp
                                    compact -> 14.sp
                                    else -> 13.sp
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (isCancelableLongPress || showCancelMenu) {
            RedActionGlassPillMenu(
                expanded = showCancelMenu && isCancelableLongPress,
                label = stringResource(R.string.action_cancel),
                actionContentDescription = stringResource(R.string.action_cancel_download),
                anchor = actionAnchor,
                onDismissRequest = { showCancelMenu = false },
                onAction = {
                    showCancelMenu = false
                    InstallerEngine.cancelDownload(app.packageName)
                }
            )
        }

        if (isInstalledDeletable || showDeleteMenu) {
            RedActionGlassPillMenu(
                expanded = showDeleteMenu && isInstalledDeletable,
                label = stringResource(R.string.action_delete),
                actionContentDescription = stringResource(R.string.action_delete_app),
                anchor = actionAnchor,
                onDismissRequest = { showDeleteMenu = false },
                onAction = {
                    showDeleteMenu = false
                    InstallerEngine.uninstallApp(context, app.packageName)
                }
            )
        }
    }
}

private fun resolvePillStyle(
    variant: IosActionButtonVariant,
    isDark: Boolean,
    compactTodayFooterStyle: Boolean = false
): Pair<Modifier, Color> {
    if (compactTodayFooterStyle) {
        return Modifier.background(Color.White.copy(alpha = 0.24f), CircleShape) to Color.White
    }
    return when (variant) {
        IosActionButtonVariant.PRIMARY_BLUE -> {
            Modifier
                .background(IOS_BLUE, CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape) to Color.White
        }
        IosActionButtonVariant.HERO_TRANSLUCENT_BORDERLESS -> {
            Modifier.background(Color.White.copy(alpha = 0.24f), CircleShape) to Color.White
        }
        IosActionButtonVariant.SECONDARY_PILL -> {
            val bg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
            Modifier.background(bg, CircleShape) to IOS_BLUE
        }
        IosActionButtonVariant.HERO_FROSTED -> {
            Modifier
                .background(Color.White.copy(alpha = 0.90f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape) to IOS_BLUE
        }
        IosActionButtonVariant.HERO_TRANSLUCENT -> {
            Modifier
                .background(Color.White.copy(alpha = 0.24f), CircleShape)
                .border(0.6.dp, Color.White.copy(alpha = 0.32f), CircleShape) to Color.White
        }
    }
}

@Composable
private fun ActiveTransferCircle(
    subState: CircleSubState,
    progress: Float,
    variant: IosActionButtonVariant,
    isDark: Boolean
) {
    val isTranslucentHero = variant == IosActionButtonVariant.HERO_TRANSLUCENT
    val trackColor = when {
        isTranslucentHero -> Color.White.copy(alpha = 0.30f)
        isDark -> Color(0xFF48484A)
        else -> Color(0xFFC7C7CC)
    }
    val activeAccent = if (isTranslucentHero) Color.White else IOS_BLUE

    val animatedProgress by animateFloatAsState(
        targetValue = if (subState == CircleSubState.DOWNLOADING) progress.coerceIn(0f, 1f) else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "downloadRingProgress"
    )

    val bgColor by animateColorAsState(
        targetValue = if (subState == CircleSubState.SUCCESS) {
            if (isDark) Color(0xFF30D158) else Color(0xFF34C759)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 180),
        label = "transferCircleBg"
    )

    // Instantiate infinite ticker strictly when tab is active AND QUEUED / CONNECTING / INSTALLING
    // so background tabs and idle/paused rows allocate zero infinite animation ticks.
    val isTabActive = LocalTabActive.current
    val rotationDegState = if (
        isTabActive && (
            subState == CircleSubState.QUEUED ||
                subState == CircleSubState.CONNECTING ||
                subState == CircleSubState.INSTALLING
            )
    ) {
        val transition = rememberInfiniteTransition(label = "connectInstallSpin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 880, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "spinAngle"
        )
    } else {
        null
    }

    Box(
        modifier = Modifier
            .size(CIRCLE_SIZE)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(CIRCLE_SIZE)) {
            val rotationDeg = rotationDegState?.value ?: 0f
            val strokePx = 2.5.dp.toPx()
            val inset = strokePx * 0.5f
            val arcSize = Size(
                width = (size.width - strokePx).coerceAtLeast(1f),
                height = (size.height - strokePx).coerceAtLeast(1f)
            )
            val arcTopLeft = Offset(inset, inset)

            when (subState) {
                CircleSubState.QUEUED,
                CircleSubState.CONNECTING -> {
                    drawArc(
                        color = trackColor,
                        startAngle = rotationDeg - 90f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                CircleSubState.DOWNLOADING -> {
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx)
                    )
                    val sweep = (360f * animatedProgress).coerceIn(0f, 360f)
                    if (sweep > 0.5f) {
                        drawArc(
                            color = activeAccent,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    // Two crisp centered vertical iOS Blue Pause bars (||)
                    val barW = 2.5.dp.toPx()
                    val barH = 9.dp.toPx()
                    val gap = 3.dp.toPx()
                    val totalW = barW * 2f + gap
                    val startX = (size.width - totalW) * 0.5f
                    val topY = (size.height - barH) * 0.5f
                    val barCorner = CornerRadius(barW * 0.5f, barW * 0.5f)
                    drawRoundRect(
                        color = activeAccent,
                        topLeft = Offset(startX, topY),
                        size = Size(barW, barH),
                        cornerRadius = barCorner
                    )
                    drawRoundRect(
                        color = activeAccent,
                        topLeft = Offset(startX + barW + gap, topY),
                        size = Size(barW, barH),
                        cornerRadius = barCorner
                    )
                }

                CircleSubState.INSTALLING -> {
                    drawArc(
                        color = activeAccent.copy(alpha = 0.25f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx)
                    )
                    drawArc(
                        color = activeAccent,
                        startAngle = rotationDeg - 90f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                CircleSubState.SUCCESS -> {
                    val checkStroke = 2.4.dp.toPx()
                    drawLine(
                        color = Color.White,
                        start = Offset(size.width * 0.28f, size.height * 0.52f),
                        end = Offset(size.width * 0.44f, size.height * 0.68f),
                        strokeWidth = checkStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(size.width * 0.44f, size.height * 0.68f),
                        end = Offset(size.width * 0.74f, size.height * 0.34f),
                        strokeWidth = checkStroke,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun RedActionGlassPillMenu(
    expanded: Boolean,
    label: String,
    actionContentDescription: String,
    anchor: IosMorphMenuAnchor,
    onDismissRequest: () -> Unit,
    onAction: () -> Unit
) {
    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 16.dp,
        targetCornerRadiusDp = 17.dp,
        horizontalAlignment = MorphMenuAlignment.End,
        overlapAnchor = false,
        gapDp = 6.dp,
        hideAnchorWhenOpen = false,
        surfaceTintColor = Color(0xFFFF3B30).copy(alpha = 0.78f),
        rimAlpha = 0.78f
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 84.dp, max = 104.dp)
                .height(34.dp)
                .clip(CircleShape)
                .pressScale(0.94f)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = actionContentDescription,
                    onClick = onAction
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Authentic SF Symbols `icloud.and.arrow.down` outline vector glyph drawn on Canvas
 * with rounded open-bottom cloud contour and centered downward arrow.
 */
@Composable
internal fun CloudDownloadOutlineGlyph(
    modifier: Modifier = Modifier,
    tint: Color = IOS_BLUE,
    @Suppress("UNUSED_PARAMETER") strokeWidth: Dp = 1.85.dp
) {
    Icon(
        painter = painterResource(R.drawable.ic_icloud_download),
        contentDescription = null,
        tint = tint,
        modifier = modifier
    )
}

/**
 * Scroll-safe 120Hz micro-drag and press-highlight modifier exclusively for the
 * AppDetailScreen hero button. Purely animates `Animatable` values read inside
 * `graphicsLayer` and `drawWithContent` with zero recompositions and locks pointer
 * movement on touch down so the parent `LazyColumn` never scrolls while holding or dragging.
 */
@Composable
private fun Modifier.scrollSafeMicroDrag(
    enabled: Boolean,
    showSurfaceSheen: Boolean,
    accessibilityLabel: String,
    enableLongPress: Boolean = false,
    longPressLabel: String = "",
    onPressStart: () -> Unit = {},
    onPressEnd: () -> Unit = {},
    onClick: () -> Unit,
    onLongPress: () -> Unit = {}
): Modifier {
    if (!enabled) return this

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)
    val currentEnableLongPress by rememberUpdatedState(enableLongPress)
    val currentShowSheen by rememberUpdatedState(showSurfaceSheen)

    val pressScaleAnim = remember { Animatable(1f) }
    val sheenAnim = remember { Animatable(0f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }

    var buttonSize by remember { mutableStateOf(IntSize.Zero) }
    val currentButtonSize by rememberUpdatedState(buttonSize)

    val maxOffsetPx = with(density) { 3.5.dp.toPx() }
    val dragScalePx = with(density) { 24.dp.toPx() }
    val hitSlopPx = with(density) { 12.dp.toPx() }

    return this
        .onSizeChanged { buttonSize = it }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = accessibilityLabel
            onClick(label = accessibilityLabel) {
                currentOnClick()
                true
            }
            if (enableLongPress) {
                onLongClick(label = longPressLabel.ifBlank { null }) {
                    currentOnLongPress()
                    true
                }
            }
        }
        .pointerInput(maxOffsetPx) {
            var activeAnimJob: Job? = null
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                currentOnPressStart()
                activeAnimJob?.cancel()
                activeAnimJob = scope.launch {
                    launch {
                        pressScaleAnim.animateTo(
                            targetValue = 1.035f,
                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 620f)
                        )
                    }
                    launch {
                        sheenAnim.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 620f)
                        )
                    }
                }

                var lastPos = down.position
                var longPressTriggered = false
                val longPressJob: Job? = if (currentEnableLongPress) {
                    scope.launch {
                        delay(450L)
                        longPressTriggered = true
                        currentOnLongPress()
                    }
                } else {
                    null
                }

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            if (change != null) {
                                lastPos = change.position
                                change.consume()
                            }
                            longPressJob?.cancel()
                            break
                        }
                        change.consume()

                        lastPos = change.position
                        val rawDx = lastPos.x - down.position.x
                        val rawDy = lastPos.y - down.position.y
                        val rawDist = hypot(rawDx, rawDy)

                        if (rawDist > viewConfiguration.touchSlop) {
                            longPressJob?.cancel()
                        }

                        if (rawDist > 0.5f) {
                            val displaced = maxOffsetPx * tanh(rawDist / dragScalePx)
                            val targetX = (rawDx / rawDist) * displaced
                            val targetY = (rawDy / rawDist) * displaced
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetXAnim.snapTo(targetX)
                                offsetYAnim.snapTo(targetY)
                            }
                        } else if (offsetXAnim.value != 0f || offsetYAnim.value != 0f) {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetXAnim.snapTo(0f)
                                offsetYAnim.snapTo(0f)
                            }
                        }
                    }
                } finally {
                    longPressJob?.cancel()
                    currentOnPressEnd()
                    activeAnimJob?.cancel()
                    activeAnimJob = scope.launch {
                        val rebound = spring<Float>(dampingRatio = 0.72f, stiffness = 550f)
                        launch { pressScaleAnim.animateTo(1f, rebound) }
                        launch { offsetXAnim.animateTo(0f, rebound) }
                        launch { offsetYAnim.animateTo(0f, rebound) }
                        launch { sheenAnim.animateTo(0f, rebound) }
                    }
                }

                if (!longPressTriggered) {
                    val sz = currentButtonSize
                    val withinBounds = lastPos.x >= -hitSlopPx &&
                        lastPos.x <= sz.width + hitSlopPx &&
                        lastPos.y >= -hitSlopPx &&
                        lastPos.y <= sz.height + hitSlopPx
                    if (withinBounds) {
                        currentOnClick()
                    }
                }
            }
        }
        .graphicsLayer {
            val tx = offsetXAnim.value
            val ty = offsetYAnim.value
            val baseScale = pressScaleAnim.value
            val dist = hypot(tx, ty)
            val pullNorm = if (maxOffsetPx > 0f) (dist / maxOffsetPx).coerceIn(0f, 1f) else 0f
            val (sx, sy) = if (dist > 0.2f && pullNorm > 0f) {
                val ux = abs(tx) / dist
                val uy = abs(ty) / dist
                val axisBias = ux * ux - uy * uy
                val stretch = pullNorm * 0.015f
                (baseScale + stretch * axisBias) to (baseScale - stretch * axisBias * 0.5f)
            } else {
                baseScale to baseScale
            }
            translationX = tx
            translationY = ty
            scaleX = sx
            scaleY = sy
        }
        .drawWithContent {
            drawContent()
            if (currentShowSheen) {
                val glow = sheenAnim.value.coerceIn(0f, 1f)
                if (glow > 0.005f) {
                    val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.08f * glow),
                        cornerRadius = corner
                    )
                }
            }
        }
}
