package com.ios27.appstore.installer.root

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PurchasesRepository
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener
import com.rosan.dhizuku.api.DhizukuUserServiceArgs
import com.topjohnwu.superuser.Shell
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** User-selectable installation backend preference persisted across launches. */
enum class InstallerMode(
    val displayLabel: String
) {
    AUTO("Auto"),
    SHIZUKU("Shizuku (Silent)"),
    DHIZUKU("Dhizuku (Silent)"),
    ROOT("Root (Silent)"),
    STANDARD("Standard");

    companion object {
        fun fromStored(raw: String?): InstallerMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

/** Concrete backend selected for an install/uninstall operation. */
enum class ResolvedBackend {
    ROOT,
    SHIZUKU,
    DHIZUKU,
    STANDARD
}

/** Uninstall dispatch strategy resolved from [InstallerMode] and live privileges. */
internal enum class UninstallStrategy {
    SILENT_ROOT,
    SILENT_SHIZUKU,
    SILENT_DHIZUKU,
    STANDARD_INTENT
}

/** Live installer configuration and privileged capability snapshot. */
data class InstallerStatus(
    val mode: InstallerMode = InstallerMode.AUTO,
    val rootGranted: Boolean = false,
    val rootChecked: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val dhizukuRunning: Boolean = false,
    val dhizukuGranted: Boolean = false,
    val checkingRoot: Boolean = false
) {
    val activeBackend: ResolvedBackend
        get() = InstallerEngine.resolveBackend(
            mode = mode,
            rootGranted = rootGranted,
            shizukuRunning = shizukuRunning,
            shizukuGranted = shizukuGranted,
            dhizukuRunning = dhizukuRunning,
            dhizukuGranted = dhizukuGranted
        )

    val isSilentReady: Boolean
        get() = when (activeBackend) {
            ResolvedBackend.ROOT -> rootGranted
            ResolvedBackend.SHIZUKU -> shizukuRunning && shizukuGranted
            ResolvedBackend.DHIZUKU -> dhizukuRunning && dhizukuGranted
            ResolvedBackend.STANDARD -> false
        }
}

/**
 * Pure UI-ready button/action state resolved for a single package across install,
 * download, pause/resume, previously-installed redownload, and update states.
 */
sealed interface DownloadActionState {
    data object IdleGet : DownloadActionState
    data object IdleRedownload : DownloadActionState
    data object Queued : DownloadActionState
    data object Connecting : DownloadActionState
    data class Downloading(val progress: Float) : DownloadActionState
    data class Paused(
        val progress: Float,
        val partialFilePath: String,
        val bytesDownloaded: Long
    ) : DownloadActionState
    data object Installing : DownloadActionState
    data object InstalledOpen : DownloadActionState
    data object UpdateAvailable : DownloadActionState
}

/**
 * Unified multi-backend installation engine (`Auto` / `Root` / `Shizuku` / `Standard`).
 *
 * - Root (`su` via libsu) and Shizuku (bound AIDL UserService) both execute the
 *   identical session pipeline (`pm install-create -i com.android.vending -r`,
 *   streaming `pm install-write -S <bytes> <sessionId> <index>.apk -`, and
 *   `pm install-commit <sessionId>`) for single and split APKs with zero
 *   confirmation popups.
 * - Standard delegates to [RootPackageInstaller.installWithPackageInstaller] and
 *   serves as the automatic fallback in [InstallerMode.AUTO].
 */
object InstallerEngine {
    private const val TAG = "InstallerEngine"
    private const val PREFS_NAME = "ios27_appstore_installer"
    private const val KEY_INSTALLER_MODE = "installer_mode"
    private const val VENDING_INSTALLER = "com.android.vending"
    private const val DHIZUKU_PACKAGE = "com.rosan.dhizuku"
    private const val SHIZUKU_PERMISSION_REQUEST_CODE = 2701
    private const val SHELL_TIMEOUT_SECONDS = 20L
    private const val BIND_TIMEOUT_MS = 6_000L

    private val SESSION_ID_REGEX = Regex("\\[(\\d+)]")
    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9._-]+$")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)
    private val modeLoaded = AtomicBoolean(false)
    private val modeOverriddenByUser = AtomicBoolean(false)
    private val shizukuListenersRegistered = AtomicBoolean(false)
    private val shellConfigured = AtomicBoolean(false)
    private val rootProbeLock = Any()

    private val _status = MutableStateFlow(InstallerStatus())
    val status: StateFlow<InstallerStatus> = _status.asStateFlow()

    val previouslyInstalledPackages: StateFlow<Set<String>>
        get() = InstallManager.previouslyInstalledPackages

    fun startDownload(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        bypassNetworkCheck: Boolean = false
    ) {
        InstallManager.installSmart(app, forcedSource, bypassNetworkCheck)
    }

    fun pauseDownload(packageName: String) {
        InstallManager.pause(packageName)
    }

    fun resumeDownload(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        bypassNetworkCheck: Boolean = false
    ) {
        InstallManager.resume(app, forcedSource, bypassNetworkCheck)
    }

    fun cancelDownload(packageName: String) {
        InstallManager.cancel(packageName)
    }

    fun clearDownloadError(packageName: String) {
        InstallManager.clearDownloadError(packageName)
    }

    /**
     * Emits only transfer progress updates matching [packageName] (or `null` when
     * idle / not tracked), deduplicated with [distinctUntilChanged] so unrelated
     * rows never wake up during another package's 120Hz progress ticks.
     */
    fun observePackageTransfer(packageName: String): Flow<InstallProgress?> =
        InstallManager.progressByPackage
            .map { byPackage -> byPackage[packageName] }
            .distinctUntilChanged()

    /**
     * Emits only paused download snapshots for [packageName], deduplicated via
     * [distinctUntilChanged].
     */
    fun observePackagePaused(packageName: String): Flow<PausedDownloadState?> =
        InstallManager.pausedDownloads
            .map { paused -> paused[packageName] }
            .distinctUntilChanged()

    /**
     * Strictly keyed per-package [DownloadActionState] stream combining transfer progress,
     * paused downloads, installed package state, previous-install history, and paid ownership,
     * with per-package [distinctUntilChanged] isolation on every upstream slice.
     */
    fun observePackageState(packageName: String): Flow<DownloadActionState> {
        val transferFlow = observePackageTransfer(packageName)
        val pausedFlow = observePackagePaused(packageName)
        val installedFlow = InstalledPackageMonitor.launchablePackages
            .map { packages -> packageName in packages }
            .distinctUntilChanged()
        val updateFlow = UpdatesRepository.availableUpdatePackages
            .map { packages -> packageName in packages }
            .distinctUntilChanged()
        val previouslyInstalledFlow = previouslyInstalledPackages
            .map { packages -> packageName in packages }
            .distinctUntilChanged()
        val ownedFlow = PurchasesRepository.ownedPackages
            .map { packages -> packageName in packages }
            .distinctUntilChanged()

        return combine(
            transferFlow,
            pausedFlow,
            installedFlow,
            updateFlow,
            previouslyInstalledFlow,
            ownedFlow
        ) { values ->
            val progress = values[0] as InstallProgress?
            val paused = values[1] as PausedDownloadState?
            val isInstalled = values[2] as Boolean
            val isKnownUpdate = values[3] as Boolean
            val isPrevInstalled = values[4] as Boolean
            val isOwned = values[5] as Boolean
            resolveDownloadActionState(
                packageName = packageName,
                isInstalled = isInstalled,
                hasUpdate = isInstalled && isKnownUpdate,
                isOwnedOrPreviouslyInstalled = isOwned || isPrevInstalled,
                activeProgress = progress,
                pausedState = paused
            )
        }.distinctUntilChanged()
    }

    /**
     * Keyed per-package [DownloadActionState] stream for a full [AppInfo] model,
     * preserving version-code update checks and cloud-redownload metadata.
     */
    fun observePackageState(app: AppInfo): Flow<DownloadActionState> {
        val pkg = app.packageName
        val transferFlow = observePackageTransfer(pkg)
        val pausedFlow = observePackagePaused(pkg)
        val installedFlow = InstalledPackageMonitor.launchablePackages
            .map { packages ->
                if (!InstalledPackageMonitor.isLoaded) app.isInstalled
                else pkg in packages
            }
            .distinctUntilChanged()
        val updateFlow = UpdatesRepository.availableUpdatePackages
            .map { packages -> pkg in packages }
            .distinctUntilChanged()
        val versionFlow = if (app.versionCode > 0L || app.installState == InstallState.UPDATE) {
            InstalledPackageMonitor.installedVersions
                .map { versions -> versions[pkg] }
                .distinctUntilChanged()
        } else {
            flowOf(null)
        }
        val previouslyInstalledFlow = previouslyInstalledPackages
            .map { packages -> pkg in packages }
            .distinctUntilChanged()
        val ownedFlow = if (!app.isFree) {
            PurchasesRepository.ownedPackages
                .map { packages -> pkg in packages }
                .distinctUntilChanged()
        } else {
            flowOf(false)
        }

        return combine(
            transferFlow,
            pausedFlow,
            installedFlow,
            updateFlow,
            versionFlow,
            previouslyInstalledFlow,
            ownedFlow
        ) { values ->
            val progress = values[0] as InstallProgress?
            val paused = values[1] as PausedDownloadState?
            val isInstalled = values[2] as Boolean
            val isKnownUpdate = values[3] as Boolean
            val installedVer = values[4] as Long?
            val isPrevInstalled = values[5] as Boolean
            val isOwned = values[6] as Boolean
            val installedVerName = InstalledAppsRepository.installedApps.value
                .firstOrNull { it.packageName == pkg }
                ?.versionName
            val hasUpdate = evaluateHasPendingUpdate(
                app = app,
                isInstalled = isInstalled,
                isKnownUpdate = isKnownUpdate,
                installedVersionCode = installedVer,
                installedVersionName = installedVerName,
                isIgnoredUpdate = pkg in com.ios27.appstore.data.settings.IgnoredUpdatesManager.ignoredPackages.value ||
                    com.ios27.appstore.data.settings.IgnoredUpdatesManager.isVersionSkipped(
                        packageName = pkg,
                        remoteVersionCode = app.versionCode,
                        remoteVersionName = app.versionName
                    ),
                isArchivedDelisted = pkg in InstallSourceTracker.archivedDelistedPackages.value
            )
            resolveDownloadActionState(
                packageName = pkg,
                isInstalled = isInstalled,
                hasUpdate = hasUpdate,
                isOwnedOrPreviouslyInstalled = isOwned || isPrevInstalled || app.installState == InstallState.CLOUD,
                activeProgress = progress,
                pausedState = paused
            )
        }.distinctUntilChanged()
    }

    /**
     * Single-source-of-truth update eligibility rule shared across search cards, feeds,
     * app details, and [observePackageState]. Play-sourced items with blank `versionName`
     * rely strictly on [isKnownUpdate] (`UpdatesRepository.availableUpdatePackages`).
     */
    internal fun evaluateHasPendingUpdate(
        app: AppInfo,
        isInstalled: Boolean,
        isKnownUpdate: Boolean,
        installedVersionCode: Long?,
        installedVersionName: String?,
        isIgnoredUpdate: Boolean = false,
        isArchivedDelisted: Boolean = false
    ): Boolean {
        if (!isInstalled) return false
        val isUpdateSuppressed = isIgnoredUpdate ||
            isArchivedDelisted ||
            app.metadataSource.equals("archive-delisted", ignoreCase = true)
        if (isUpdateSuppressed) return false
        val isPlaySource = app.source.equals("play", ignoreCase = true)
        val isSignedInPlay = UpdatesRepository.isSignedInPlaySource(app.source)
        val canEvaluateLocalUpdate = !isPlaySource ||
            isSignedInPlay ||
            (app.versionName.isNotBlank() && !installedVersionName.isNullOrBlank())
        val appHasNewerStoreVersion = installedVersionCode != null &&
            canEvaluateLocalUpdate &&
            UpdatesRepository.isEligibleVersionUpdate(
                installedVersionCode = installedVersionCode,
                installedVersionName = installedVersionName,
                remoteVersionCode = app.versionCode,
                remoteVersionName = app.versionName,
                allowLowerSemVerOnHigherVersionCode = isPlaySource,
                allowSameVersionNameOnHigherVersionCode = isSignedInPlay,
                packageName = app.packageName
            )
        val legacyFlaggedUpdate = !isPlaySource &&
            app.installState == InstallState.UPDATE &&
            (app.versionCode <= 0L || installedVersionCode == null || appHasNewerStoreVersion)
        return isKnownUpdate || appHasNewerStoreVersion || legacyFlaggedUpdate
    }

    fun resolveDownloadActionState(
        packageName: String,
        isInstalled: Boolean,
        hasUpdate: Boolean = false,
        isOwnedOrPreviouslyInstalled: Boolean = false,
        activeProgress: InstallProgress? = null,
        pausedState: PausedDownloadState? = null
    ): DownloadActionState {
        if (activeProgress != null && activeProgress.packageName == packageName) {
            when (activeProgress.phase) {
                InstallPhase.QUEUED -> return DownloadActionState.Queued
                InstallPhase.CONNECTING -> return DownloadActionState.Connecting
                InstallPhase.DOWNLOADING -> return DownloadActionState.Downloading(
                    activeProgress.progress.coerceIn(0f, 1f)
                )
                InstallPhase.INSTALLING -> return DownloadActionState.Installing
                InstallPhase.PAUSED -> {
                    val progress = pausedState?.progress ?: activeProgress.progress
                    val path = pausedState?.partialFilePath ?: activeProgress.partialFilePath.orEmpty()
                    val bytes = pausedState?.bytesDownloaded ?: activeProgress.bytesDownloaded
                    return DownloadActionState.Paused(
                        progress = progress.coerceIn(0f, 1f),
                        partialFilePath = path,
                        bytesDownloaded = bytes.coerceAtLeast(0L)
                    )
                }
                InstallPhase.IDLE,
                InstallPhase.SUCCESS,
                InstallPhase.FAILED,
                InstallPhase.CANCELLED -> Unit
            }
        }
        if (pausedState != null) {
            return DownloadActionState.Paused(
                progress = pausedState.progress.coerceIn(0f, 1f),
                partialFilePath = pausedState.partialFilePath,
                bytesDownloaded = pausedState.bytesDownloaded.coerceAtLeast(0L)
            )
        }
        if (isInstalled) {
            return if (hasUpdate) DownloadActionState.UpdateAvailable else DownloadActionState.InstalledOpen
        }
        if (isOwnedOrPreviouslyInstalled) {
            return DownloadActionState.IdleRedownload
        }
        return DownloadActionState.IdleGet
    }

    fun resolveDownloadActionState(
        app: AppInfo,
        isInstalled: Boolean = app.isInstalled,
        isOwned: Boolean = false,
        previouslyInstalled: Set<String> = InstallManager.previouslyInstalledPackages.value,
        activeProgress: InstallProgress? = InstallManager.progressByPackage.value[app.packageName]
            ?: InstallManager.progress.value,
        pausedDownloads: Map<String, PausedDownloadState> = InstallManager.pausedDownloads.value
    ): DownloadActionState = resolveDownloadActionState(
        packageName = app.packageName,
        isInstalled = isInstalled,
        hasUpdate = app.installState == InstallState.UPDATE,
        isOwnedOrPreviouslyInstalled = isOwned ||
            app.packageName in previouslyInstalled ||
            app.installState == InstallState.CLOUD,
        activeProgress = activeProgress,
        pausedState = pausedDownloads[app.packageName]
    )

    @Volatile
    private var appContext: Context? = null

    /** Initializes persisted mode and Shizuku listeners without touching `su` on the main thread. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        registerShizukuListeners()
        if (initialized.compareAndSet(false, true)) {
            scope.launch {
                val saved = readSavedMode(ctx)
                modeLoaded.set(true)
                val (shizukuRunning, shizukuGranted) = queryShizukuState()
                _status.update { current ->
                    current.copy(
                        mode = if (modeOverriddenByUser.get()) current.mode else saved,
                        shizukuRunning = shizukuRunning,
                        shizukuGranted = shizukuGranted
                    )
                }
            }
        }
    }

    /** Configures libsu defaults exactly once before any `Shell.getShell()` invocation. */
    fun ensureShellConfigured() {
        if (!shellConfigured.compareAndSet(false, true)) return
        runCatching {
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(0)
                    .setTimeout(SHELL_TIMEOUT_SECONDS)
            )
        }.onFailure { error ->
            Log.w(TAG, "libsu default builder unavailable", error)
        }
    }

    /** Persists the user's preferred [InstallerMode] and refreshes capability flags asynchronously. */
    fun setMode(context: Context, mode: InstallerMode) {
        val ctx = context.applicationContext
        appContext = ctx
        modeOverriddenByUser.set(true)
        modeLoaded.set(true)
        init(ctx)
        _status.update { it.copy(mode = mode) }
        scope.launch {
            runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_INSTALLER_MODE, mode.name)
                    .apply()
            }
            refreshStatusBlocking(ctx, forceRootRecheck = mode == InstallerMode.ROOT && !_status.value.rootGranted)
        }
    }

    /** Refreshes Shizuku and Root availability off the main thread. */
    fun refreshStatusAsync(context: Context, forceRootRecheck: Boolean = false) {
        val ctx = context.applicationContext
        init(ctx)
        scope.launch {
            refreshStatusBlocking(ctx, forceRootRecheck = forceRootRecheck)
        }
    }

    /** Requests Shizuku runtime permission; result updates [status] via registered listener. */
    fun requestShizukuPermission(): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
                refreshShizukuFlagOnly()
                false
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshShizukuFlagOnly()
                true
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Shizuku permission request failed", t)
            false
        }
    }

    /** Requests Dhizuku runtime permission; result updates [status] via listener callback. */
    fun requestDhizukuPermission(context: Context): Boolean {
        val ctx = context.applicationContext
        if (!isDhizukuInstalled(ctx)) {
            _status.update { it.copy(dhizukuRunning = false, dhizukuGranted = false) }
            return false
        }
        return runCatching {
            val initialized = Dhizuku.init(ctx)
            if (!initialized) {
                _status.update { it.copy(dhizukuRunning = false, dhizukuGranted = false) }
                return@runCatching false
            }
            if (Dhizuku.isPermissionGranted()) {
                _status.update { it.copy(dhizukuRunning = true, dhizukuGranted = true) }
                return@runCatching true
            }
            Dhizuku.requestPermission(object : DhizukuRequestPermissionListener() {
                override fun onRequestPermission(grantResult: Int) {
                    val granted = grantResult == PackageManager.PERMISSION_GRANTED
                    _status.update {
                        it.copy(
                            dhizukuRunning = true,
                            dhizukuGranted = granted
                        )
                    }
                }
            })
            false
        }.onFailure { error ->
            Log.w(TAG, "Dhizuku permission request failed", error)
        }.getOrDefault(false)
    }

    /**
     * Returns true when [Buttons] can proceed straight to [InstallManager] without forcing
     * Android's "Install unknown apps" permission screen.
     */
    fun canSkipUnknownSourcesGate(context: Context): Boolean {
        init(context)
        val snap = _status.value
        return when (snap.mode) {
            InstallerMode.ROOT,
            InstallerMode.SHIZUKU,
            InstallerMode.DHIZUKU -> true
            InstallerMode.STANDARD -> false
            InstallerMode.AUTO -> snap.isSilentReady
        }
    }

    /**
     * True when the user explicitly chose [InstallerMode.SHIZUKU], Shizuku is running,
     * and runtime permission has not yet been granted.
     */
    fun needsShizukuPermissionPrompt(context: Context): Boolean {
        init(context)
        val snap = _status.value
        return snap.mode == InstallerMode.SHIZUKU && snap.shizukuRunning && !snap.shizukuGranted
    }

    /**
     * True when the user explicitly chose [InstallerMode.DHIZUKU], Dhizuku is active,
     * and runtime permission has not yet been granted.
     */
    fun needsDhizukuPermissionPrompt(context: Context): Boolean {
        init(context)
        val snap = _status.value
        return snap.mode == InstallerMode.DHIZUKU && snap.dhizukuRunning && !snap.dhizukuGranted
    }

    /** Pure selection rule implementing `AUTO`: Root -> Shizuku -> Dhizuku -> Standard. */
    internal fun resolveBackend(
        mode: InstallerMode,
        rootGranted: Boolean,
        shizukuRunning: Boolean,
        shizukuGranted: Boolean,
        dhizukuRunning: Boolean = false,
        dhizukuGranted: Boolean = false
    ): ResolvedBackend = when (mode) {
        InstallerMode.ROOT -> ResolvedBackend.ROOT
        InstallerMode.SHIZUKU -> ResolvedBackend.SHIZUKU
        InstallerMode.DHIZUKU -> ResolvedBackend.DHIZUKU
        InstallerMode.STANDARD -> ResolvedBackend.STANDARD
        InstallerMode.AUTO -> when {
            rootGranted -> ResolvedBackend.ROOT
            shizukuRunning && shizukuGranted -> ResolvedBackend.SHIZUKU
            dhizukuRunning && dhizukuGranted -> ResolvedBackend.DHIZUKU
            else -> ResolvedBackend.STANDARD
        }
    }

    internal fun parseSessionId(output: String): String? =
        SESSION_ID_REGEX.find(output)?.groupValues?.getOrNull(1)

    internal fun buildCreateSessionCommand(
        installerPackage: String = VENDING_INSTALLER,
        allowDowngrade: Boolean = false,
        bypassLowTargetSdk: Boolean = false
    ): String {
        val pkg = installerPackage.trim().ifEmpty { VENDING_INSTALLER }
        val flags = buildList {
            add("-r")
            if (allowDowngrade) add("-d")
            if (bypassLowTargetSdk && Build.VERSION.SDK_INT >= 34) {
                add("--bypass-low-target-sdk-block")
            }
        }.joinToString(" ")
        return if (PACKAGE_NAME_REGEX.matches(pkg)) {
            "pm install-create -i $pkg $flags"
        } else {
            "pm install-create -i $VENDING_INSTALLER $flags"
        }
    }

    internal fun buildWriteSplitCommand(
        sizeBytes: Long,
        sessionId: String,
        index: Int,
        filePath: String
    ): String = "pm install-write -S $sizeBytes $sessionId $index.apk - < ${quoteShellArg(filePath)}"

    internal fun buildCommitSessionCommand(sessionId: String): String =
        "pm install-commit $sessionId"

    internal fun buildAbandonSessionCommand(sessionId: String): String =
        "pm install-abandon $sessionId"

    /**
     * Installs single or split APKs using the resolved backend (`Root`, `Shizuku`, or `Standard`).
     * Must only be invoked off the main thread.
     */
    fun install(
        context: Context,
        packageName: String,
        apkFiles: List<File>,
        allowDowngrade: Boolean = false,
        onProgress: (Float) -> Unit = {},
        bypassLowTargetSdk: Boolean = false,
        isUpdate: Boolean = false,
        requestUpdateOwnership: Boolean = false,
        isSilentBackgroundAutoUpdate: Boolean = false
    ): InstallSubmission {
        if (apkFiles.isEmpty()) {
            return InstallSubmission(false, false, "No APK files to install")
        }
        val missing = apkFiles.firstOrNull { !it.exists() || it.length() <= 0L }
        if (missing != null) {
            return InstallSubmission(false, true, "Missing or empty APK: ${missing.name}")
        }

        val ctx = context.applicationContext
        init(ctx)
        val snap = refreshStatusBlocking(ctx, forceRootRecheck = _status.value.mode == InstallerMode.ROOT && !_status.value.rootGranted)

        return when (snap.mode) {
            InstallerMode.ROOT -> {
                if (!snap.rootGranted) {
                    InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Root access not granted. Grant Superuser access or switch Installer Engine to Auto."
                    )
                } else {
                    installWithRootSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                }
            }

            InstallerMode.SHIZUKU -> {
                when {
                    !snap.shizukuRunning -> InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Shizuku is not running. Start Shizuku or switch Installer Engine to Auto."
                    )
                    !snap.shizukuGranted -> {
                        requestShizukuPermission()
                        InstallSubmission(
                            accepted = false,
                            usedFallback = true,
                            message = "Shizuku permission needed — grant access in the prompt and retry."
                        )
                    }
                    else -> installWithShizukuSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                }
            }

            InstallerMode.DHIZUKU -> {
                when {
                    !snap.dhizukuRunning -> InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Dhizuku is not active. Activate Dhizuku or switch Installer Engine to Auto."
                    )
                    !snap.dhizukuGranted -> {
                        requestDhizukuPermission(ctx)
                        InstallSubmission(
                            accepted = false,
                            usedFallback = true,
                            message = "Dhizuku permission needed — grant access in the prompt and retry."
                        )
                    }
                    else -> installWithDhizukuSession(ctx, apkFiles, onProgress)
                }
            }

            InstallerMode.STANDARD ->
                installViaStandard(
                    ctx,
                    packageName,
                    apkFiles,
                    onProgress,
                    isUpdate = isUpdate,
                    requestUpdateOwnership = requestUpdateOwnership,
                    isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                )

            InstallerMode.AUTO -> when (snap.activeBackend) {
                ResolvedBackend.ROOT -> {
                    val rootResult = installWithRootSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                    if (rootResult.accepted || !isBackendTransportFailure(rootResult.message)) {
                        rootResult
                    } else {
                        Log.w(TAG, "AUTO install: Root failed with transport error (${rootResult.message}); failing over")
                        invalidateDeadRootShell()
                        val afterShizuku = if (snap.shizukuRunning && snap.shizukuGranted) {
                            val shizukuResult = installWithShizukuSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                            if (shizukuResult.accepted || !isBackendTransportFailure(shizukuResult.message)) {
                                shizukuResult
                            } else {
                                Log.w(TAG, "AUTO install: Shizuku failed with transport error (${shizukuResult.message}); failing over")
                                null
                            }
                        } else {
                            null
                        }
                        if (afterShizuku != null) {
                            afterShizuku
                        } else if (snap.dhizukuRunning && snap.dhizukuGranted && !allowDowngrade && !bypassLowTargetSdk) {
                            val dhizukuResult = installWithDhizukuSession(ctx, apkFiles, onProgress)
                            if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                                dhizukuResult
                            } else {
                                Log.w(TAG, "AUTO install: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                                installViaStandard(
                                    ctx,
                                    packageName,
                                    apkFiles,
                                    onProgress,
                                    isUpdate = isUpdate,
                                    requestUpdateOwnership = requestUpdateOwnership,
                                    isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                                )
                            }
                        } else {
                            installViaStandard(
                                ctx,
                                packageName,
                                apkFiles,
                                onProgress,
                                isUpdate = isUpdate,
                                requestUpdateOwnership = requestUpdateOwnership,
                                isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                            )
                        }
                    }
                }
                ResolvedBackend.SHIZUKU -> {
                    val shizukuResult = installWithShizukuSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                    if (shizukuResult.accepted || !isBackendTransportFailure(shizukuResult.message)) {
                        shizukuResult
                    } else if (snap.dhizukuRunning && snap.dhizukuGranted && !allowDowngrade && !bypassLowTargetSdk) {
                        Log.w(TAG, "AUTO install: Shizuku failed with transport error (${shizukuResult.message}); failing over to Dhizuku")
                        val dhizukuResult = installWithDhizukuSession(ctx, apkFiles, onProgress)
                        if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                            dhizukuResult
                        } else {
                            Log.w(TAG, "AUTO install: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                            installViaStandard(
                                ctx,
                                packageName,
                                apkFiles,
                                onProgress,
                                isUpdate = isUpdate,
                                requestUpdateOwnership = requestUpdateOwnership,
                                isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                            )
                        }
                    } else {
                        Log.w(TAG, "AUTO install: Shizuku failed with transport error (${shizukuResult.message}); falling back to Standard")
                        installViaStandard(
                            ctx,
                            packageName,
                            apkFiles,
                            onProgress,
                            isUpdate = isUpdate,
                            requestUpdateOwnership = requestUpdateOwnership,
                            isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                        )
                    }
                }
                ResolvedBackend.DHIZUKU -> {
                    val dhizukuResult = installWithDhizukuSession(ctx, apkFiles, onProgress)
                    if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                        dhizukuResult
                    } else {
                        Log.w(TAG, "AUTO install: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                        installViaStandard(
                            ctx,
                            packageName,
                            apkFiles,
                            onProgress,
                            isUpdate = isUpdate,
                            requestUpdateOwnership = requestUpdateOwnership,
                            isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                        )
                    }
                }
                ResolvedBackend.STANDARD -> installViaStandard(
                    ctx,
                    packageName,
                    apkFiles,
                    onProgress,
                    isUpdate = isUpdate,
                    requestUpdateOwnership = requestUpdateOwnership,
                    isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
                )
            }
        }
    }

    /**
     * Returns true ONLY when [message] indicates a backend/privilege/binding/transport failure
     * (e.g. Shizuku binder dead, bind timeout, root denied) and NOT a genuine Android package
     * rejection (incompatible signature, version downgrade, ABI mismatch, parse failure, etc.).
     */
    internal fun isBackendTransportFailure(message: String?): Boolean {
        if (message.isNullOrBlank()) return true
        val lower = message.lowercase()
        val packageRejectionTokens = listOf(
            "install_failed_",
            "install_parse_failed",
            "version_downgrade",
            "signature mismatch",
            "delete_failed_",
            "invalid package name",
            "not installed"
        )
        if (packageRejectionTokens.any { lower.contains(it) }) {
            return false
        }
        val transportTokens = listOf(
            "could not bind shizuku",
            "shizuku is not running",
            "shizuku permission",
            "shizuku binder",
            "shizuku userservice",
            "shizuku session failed",
            "shizuku write failed",
            "shizuku commit failed",
            "shizuku install failed",
            "shizuku uninstall failed",
            "could not bind dhizuku",
            "dhizuku is not running",
            "dhizuku is not active",
            "dhizuku permission",
            "dhizuku device owner",
            "dhizuku binder",
            "dhizuku userservice",
            "dhizuku session failed",
            "dhizuku write failed",
            "dhizuku commit failed",
            "dhizuku install failed",
            "dhizuku uninstall failed",
            "root access not granted",
            "root session failed",
            "root write failed",
            "root commit failed",
            "pm uninstall failed",
            "deadobjectexception",
            "remoteexception",
            "securityexception",
            "illegalstateexception",
            "binder",
            "broken pipe",
            "permission denied",
            "timed out",
            "timeout",
            "service died",
            "no such file or directory",
            "su: not found",
            "cannot run program \"su\"",
            "exited with",
            "exit 1",
            "exit 127",
            "exit 255"
        )
        return transportTokens.any { lower.contains(it) }
    }

    /**
     * Uninstalls [packageName] using Root / Shizuku when selected/active, otherwise Standard
     * [RootPackageInstaller.uninstallWithPackageInstaller].
     */
    fun uninstall(context: Context, packageName: String): InstallSubmission {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
            return InstallSubmission(false, true, "Invalid package name")
        }
        val ctx = context.applicationContext
        init(ctx)
        val snap = refreshStatusBlocking(ctx, forceRootRecheck = false)

        return when (snap.mode) {
            InstallerMode.ROOT -> {
                if (!snap.rootGranted) {
                    InstallSubmission(false, true, "Root access not granted")
                } else {
                    uninstallWithRoot(packageName)
                }
            }
            InstallerMode.SHIZUKU -> {
                when {
                    !snap.shizukuRunning -> InstallSubmission(false, true, "Shizuku is not running")
                    !snap.shizukuGranted -> {
                        requestShizukuPermission()
                        InstallSubmission(false, true, "Shizuku permission needed")
                    }
                    else -> uninstallWithShizuku(ctx, packageName)
                }
            }
            InstallerMode.DHIZUKU -> {
                when {
                    !snap.dhizukuRunning -> InstallSubmission(false, true, "Dhizuku is not active")
                    !snap.dhizukuGranted -> {
                        requestDhizukuPermission(ctx)
                        InstallSubmission(false, true, "Dhizuku permission needed")
                    }
                    else -> uninstallWithDhizuku(ctx, packageName)
                }
            }
            InstallerMode.STANDARD -> RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
            InstallerMode.AUTO -> when (snap.activeBackend) {
                ResolvedBackend.ROOT -> {
                    val rootResult = uninstallWithRoot(packageName)
                    if (rootResult.accepted || !isBackendTransportFailure(rootResult.message)) {
                        rootResult
                    } else {
                        Log.w(TAG, "AUTO uninstall: Root failed with transport error (${rootResult.message}); failing over")
                        invalidateDeadRootShell()
                        val afterShizuku = if (snap.shizukuRunning && snap.shizukuGranted) {
                            val shizukuResult = uninstallWithShizuku(ctx, packageName)
                            if (shizukuResult.accepted || !isBackendTransportFailure(shizukuResult.message)) {
                                shizukuResult
                            } else {
                                Log.w(TAG, "AUTO uninstall: Shizuku failed with transport error (${shizukuResult.message}); failing over")
                                null
                            }
                        } else {
                            null
                        }
                        if (afterShizuku != null) {
                            afterShizuku
                        } else if (snap.dhizukuRunning && snap.dhizukuGranted) {
                            val dhizukuResult = uninstallWithDhizuku(ctx, packageName)
                            if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                                dhizukuResult
                            } else {
                                Log.w(TAG, "AUTO uninstall: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                                RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
                            }
                        } else {
                            RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
                        }
                    }
                }
                ResolvedBackend.SHIZUKU -> {
                    val shizukuResult = uninstallWithShizuku(ctx, packageName)
                    if (shizukuResult.accepted || !isBackendTransportFailure(shizukuResult.message)) {
                        shizukuResult
                    } else if (snap.dhizukuRunning && snap.dhizukuGranted) {
                        Log.w(TAG, "AUTO uninstall: Shizuku failed with transport error (${shizukuResult.message}); failing over to Dhizuku")
                        val dhizukuResult = uninstallWithDhizuku(ctx, packageName)
                        if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                            dhizukuResult
                        } else {
                            Log.w(TAG, "AUTO uninstall: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                            RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
                        }
                    } else {
                        Log.w(TAG, "AUTO uninstall: Shizuku failed with transport error (${shizukuResult.message}); falling back to Standard")
                        RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
                    }
                }
                ResolvedBackend.DHIZUKU -> {
                    val dhizukuResult = uninstallWithDhizuku(ctx, packageName)
                    if (dhizukuResult.accepted || !isBackendTransportFailure(dhizukuResult.message)) {
                        dhizukuResult
                    } else {
                        Log.w(TAG, "AUTO uninstall: Dhizuku failed with transport error (${dhizukuResult.message}); falling back to Standard")
                        RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
                    }
                }
                ResolvedBackend.STANDARD -> RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
            }
        }
    }

    /**
     * Returns true when [status.value.activeBackend] resolves to a silent privileged backend
     * ([ResolvedBackend.ROOT] or [ResolvedBackend.SHIZUKU]), so the UI can show an in-app
     * confirmation modal before uninstalling silently.
     */
    fun isSilentUninstallActive(context: Context): Boolean {
        init(context)
        val backend = _status.value.activeBackend
        return backend == ResolvedBackend.ROOT ||
            backend == ResolvedBackend.SHIZUKU ||
            backend == ResolvedBackend.DHIZUKU
    }

    /** Pure rule mapping [InstallerMode] and live privilege flags to [UninstallStrategy]. */
    internal fun resolveUninstallStrategy(
        mode: InstallerMode,
        rootGranted: Boolean,
        shizukuRunning: Boolean,
        shizukuGranted: Boolean,
        dhizukuRunning: Boolean = false,
        dhizukuGranted: Boolean = false
    ): UninstallStrategy = when (
        resolveBackend(
            mode = mode,
            rootGranted = rootGranted,
            shizukuRunning = shizukuRunning,
            shizukuGranted = shizukuGranted,
            dhizukuRunning = dhizukuRunning,
            dhizukuGranted = dhizukuGranted
        )
    ) {
        ResolvedBackend.ROOT -> UninstallStrategy.SILENT_ROOT
        ResolvedBackend.SHIZUKU -> UninstallStrategy.SILENT_SHIZUKU
        ResolvedBackend.DHIZUKU -> UninstallStrategy.SILENT_DHIZUKU
        ResolvedBackend.STANDARD -> UninstallStrategy.STANDARD_INTENT
    }

    /**
     * Uninstalls [packageName] silently on [Dispatchers.IO] when Root, Shizuku, or Dhizuku is active,
     * otherwise launches the standard system uninstall confirmation dialog (`ACTION_DELETE`).
     */
    fun uninstallApp(context: Context, packageName: String) {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
            InstallManager.notifyUser("Invalid package name")
            return
        }
        val ctx = context.applicationContext
        init(ctx)
        scope.launch {
            val snap = refreshStatusBlocking(ctx, forceRootRecheck = false)
            val strategy = resolveUninstallStrategy(
                mode = snap.mode,
                rootGranted = snap.rootGranted,
                shizukuRunning = snap.shizukuRunning,
                shizukuGranted = snap.shizukuGranted,
                dhizukuRunning = snap.dhizukuRunning,
                dhizukuGranted = snap.dhizukuGranted
            )
            if (strategy == UninstallStrategy.SILENT_ROOT ||
                strategy == UninstallStrategy.SILENT_SHIZUKU ||
                strategy == UninstallStrategy.SILENT_DHIZUKU
            ) {
                val silentResult = when (strategy) {
                    UninstallStrategy.SILENT_ROOT -> {
                        val rootResult = uninstallWithRoot(packageName)
                        if (rootResult.accepted || snap.mode != InstallerMode.AUTO || !isBackendTransportFailure(rootResult.message)) {
                            rootResult
                        } else {
                            Log.w(TAG, "uninstallApp AUTO: Root failed (${rootResult.message}); failing over")
                            invalidateDeadRootShell()
                            val afterShizuku = if (snap.shizukuRunning && snap.shizukuGranted) {
                                val shizukuRes = uninstallWithShizuku(ctx, packageName)
                                if (shizukuRes.accepted || !isBackendTransportFailure(shizukuRes.message)) shizukuRes else null
                            } else {
                                null
                            }
                            when {
                                afterShizuku != null -> afterShizuku
                                snap.dhizukuRunning && snap.dhizukuGranted -> uninstallWithDhizuku(ctx, packageName)
                                else -> rootResult
                            }
                        }
                    }
                    UninstallStrategy.SILENT_SHIZUKU -> {
                        val shizukuRes = uninstallWithShizuku(ctx, packageName)
                        if (shizukuRes.accepted || snap.mode != InstallerMode.AUTO || !isBackendTransportFailure(shizukuRes.message)) {
                            shizukuRes
                        } else if (snap.dhizukuRunning && snap.dhizukuGranted) {
                            uninstallWithDhizuku(ctx, packageName)
                        } else {
                            shizukuRes
                        }
                    }
                    UninstallStrategy.SILENT_DHIZUKU -> uninstallWithDhizuku(ctx, packageName)
                    UninstallStrategy.STANDARD_INTENT -> InstallSubmission(false, false, "")
                }

                if (silentResult.accepted) {
                    InstalledPackageMonitor.refreshPackageSync(ctx, packageName)
                    InstalledAppsRepository.refreshInstalledApps(ctx)
                    if (silentResult.message.isNotBlank()) {
                        InstallManager.notifyUser(silentResult.message)
                    }
                } else if (snap.mode == InstallerMode.AUTO && isBackendTransportFailure(silentResult.message)) {
                    Log.w(TAG, "uninstallApp AUTO: Silent uninstall failed (${silentResult.message}); launching ACTION_DELETE")
                    withContext(Dispatchers.Main) {
                        launchStandardUninstallIntent(ctx, packageName)
                    }
                } else {
                    InstallManager.notifyUser(silentResult.message.ifBlank { "Uninstall failed" })
                }
            } else {
                withContext(Dispatchers.Main) {
                    launchStandardUninstallIntent(ctx, packageName)
                }
            }
        }
    }

    private fun launchStandardUninstallIntent(ctx: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            InstallManager.notifyUser("No uninstaller available: ${e.message ?: "not found"}")
        } catch (t: Throwable) {
            InstallManager.notifyUser(
                "Uninstall failed: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun installViaStandard(
        context: Context,
        packageName: String,
        apkFiles: List<File>,
        onProgress: (Float) -> Unit,
        isUpdate: Boolean = false,
        requestUpdateOwnership: Boolean = false,
        isSilentBackgroundAutoUpdate: Boolean = false
    ): InstallSubmission {
        if (!RootPackageInstaller.canRequestUnknownSources(context)) {
            InstallManager.notifyUser("Allow this store to install unknown apps to continue.")
            RootPackageInstaller.openUnknownSourcesSettings(context)
            return InstallSubmission(
                accepted = false,
                usedFallback = false,
                message = "Allow “Install unknown apps” permission and tap Get again."
            )
        }
        return RootPackageInstaller.installWithPackageInstaller(
            context = context,
            packageName = packageName,
            apkFiles = apkFiles,
            onProgress = onProgress,
            isUpdate = isUpdate,
            requestUpdateOwnership = requestUpdateOwnership,
            isSilentBackgroundAutoUpdate = isSilentBackgroundAutoUpdate
        )
    }

    private fun installWithRootSession(
        context: Context,
        apkFiles: List<File>,
        allowDowngrade: Boolean = false,
        bypassLowTargetSdk: Boolean = false,
        onProgress: (Float) -> Unit
    ): InstallSubmission {
        requireBackgroundThread("Root install")
        ensureShellConfigured()
        val createCmd = buildCreateSessionCommand(context.packageName, allowDowngrade, bypassLowTargetSdk)
        val fallbackFlags = buildList {
            add("-r")
            if (allowDowngrade) add("-d")
            if (bypassLowTargetSdk && Build.VERSION.SDK_INT >= 34) {
                add("--bypass-low-target-sdk-block")
            }
        }.joinToString(" ")
        var createResult = Shell.cmd(createCmd).exec()
        var createText = (createResult.out + createResult.err).joinToString("\n")
        var sessionId = if (createResult.isSuccess) parseSessionId(createText) else null
        if (sessionId == null) {
            // Safe automatic fallback without -i if device rejects the installer package flag.
            createResult = Shell.cmd("pm install-create $fallbackFlags").exec()
            createText = (createResult.out + createResult.err).joinToString("\n")
            sessionId = if (createResult.isSuccess) parseSessionId(createText) else null
        }
        if (sessionId == null) {
            return InstallSubmission(
                accepted = false,
                usedFallback = true,
                message = "Root session failed: ${createText.ifBlank { "exit ${createResult.code}" }}"
            )
        }

        val totalBytes = apkFiles.sumOf { maxOf(1L, it.length()) }
        var copiedBytes = 0L
        onProgress(0.05f)

        for ((index, file) in apkFiles.withIndex()) {
            val sizeBytes = file.length()
            val writeCmd = buildWriteSplitCommand(sizeBytes, sessionId, index, file.absolutePath)
            val writeResult = Shell.cmd(writeCmd).exec()
            if (!writeResult.isSuccess) {
                runCatching { Shell.cmd(buildAbandonSessionCommand(sessionId)).exec() }
                val err = (writeResult.err + writeResult.out).joinToString("; ").ifBlank {
                    "exit ${writeResult.code}"
                }
                return InstallSubmission(
                    accepted = false,
                    usedFallback = true,
                    message = "Root write failed for ${file.name}: $err"
                )
            }
            copiedBytes += sizeBytes
            val frac = (0.05f + 0.85f * (copiedBytes.toFloat() / totalBytes.toFloat())).coerceIn(0.05f, 0.90f)
            onProgress(frac)
        }

        val commitResult = Shell.cmd(buildCommitSessionCommand(sessionId)).exec()
        val commitText = (commitResult.out + commitResult.err).joinToString("; ").trim()
        if (!isPmOutputSuccess(commitResult.code, commitText)) {
            runCatching { Shell.cmd(buildAbandonSessionCommand(sessionId)).exec() }
            return InstallSubmission(
                accepted = false,
                usedFallback = true,
                message = "Root commit failed: ${commitText.ifBlank { "exit ${commitResult.code}" }}"
            )
        }
        onProgress(1f)
        return InstallSubmission(
            accepted = true,
            usedFallback = true,
            message = if (apkFiles.size == 1) {
                "Installed silently via Root"
            } else {
                "Installed silently via Root (${apkFiles.size} APKs)"
            }
        )
    }

    /**
     * Parses `pm install-commit` / `pm uninstall` stdout & exit code defensively:
     * rejects any `Failure` / `INSTALL_FAILED` / `INSTALL_PARSE_FAILED` / `DELETE_FAILED` /
     * `Exception` output even when exit code is 0, and requires `"Success"` in stdout.
     */
    internal fun isPmOutputSuccess(exitCode: Int, output: String): Boolean =
        ShizukuInstallUserService.isPmSuccessOutput(exitCode, output)

    private fun uninstallWithRoot(packageName: String): InstallSubmission {
        requireBackgroundThread("Root uninstall")
        ensureShellConfigured()
        val result = Shell.cmd("pm uninstall ${quoteShellArg(packageName)}").exec()
        val msg = (result.out + result.err).joinToString("; ").trim()
        val ok = isPmOutputSuccess(result.code, msg)
        return InstallSubmission(
            accepted = ok,
            usedFallback = true,
            message = if (ok) {
                "Uninstalled via Root"
            } else {
                "pm uninstall failed: ${msg.ifBlank { "exit ${result.code}" }}"
            }
        )
    }

    private fun installWithShizukuSession(
        context: Context,
        apkFiles: List<File>,
        allowDowngrade: Boolean = false,
        bypassLowTargetSdk: Boolean = false,
        onProgress: (Float) -> Unit
    ): InstallSubmission {
        requireBackgroundThread("Shizuku install")
        return try {
            withShizukuService(context) { service ->
                val prefix = buildString {
                    if (allowDowngrade) append("downgrade:")
                    if (bypassLowTargetSdk && Build.VERSION.SDK_INT >= 34) append("bypass_sdk:")
                }
                val installerArg = "$prefix${context.packageName}"
                val createResp = service.createInstallSession(installerArg).orEmpty()
                if (!createResp.startsWith("OK:")) {
                    return@withShizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Shizuku session failed: ${parseServiceError(createResp)}"
                    )
                }
                val sessionId = parseSessionId(createResp.removePrefix("OK:"))
                    ?: return@withShizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Shizuku session failed: ${createResp.removePrefix("OK:").ifBlank { "missing session id" }}"
                    )

                val totalBytes = apkFiles.sumOf { maxOf(1L, it.length()) }
                var completedBefore = 0L
                onProgress(0.05f)

                for ((index, file) in apkFiles.withIndex()) {
                    val splitSize = file.length()
                    val splitName = "$index.apk"
                    val callback = object : IShellProgressCallback.Stub() {
                        override fun onBytesWritten(bytesWritten: Long) {
                            val totalSoFar = completedBefore + bytesWritten.coerceIn(0L, splitSize)
                            val frac = (0.05f + 0.85f * (totalSoFar.toFloat() / totalBytes.toFloat()))
                                .coerceIn(0.05f, 0.90f)
                            onProgress(frac)
                        }
                    }

                    val writeResp = ParcelFileDescriptor.open(
                        file,
                        ParcelFileDescriptor.MODE_READ_ONLY
                    ).use { pfd ->
                        service.writeInstallSplit(sessionId, splitName, splitSize, pfd, callback).orEmpty()
                    }
                    if (!writeResp.startsWith("OK:")) {
                        runCatching { service.abandonInstallSession(sessionId) }
                        return@withShizukuService InstallSubmission(
                            accepted = false,
                            usedFallback = true,
                            message = "Shizuku write failed for ${file.name}: ${parseServiceError(writeResp)}"
                        )
                    }
                    completedBefore += splitSize
                    val frac = (0.05f + 0.85f * (completedBefore.toFloat() / totalBytes.toFloat()))
                        .coerceIn(0.05f, 0.90f)
                    onProgress(frac)
                }

                onProgress(0.95f)
                val commitResp = service.commitInstallSession(sessionId).orEmpty()
                if (!commitResp.startsWith("OK:")) {
                    runCatching { service.abandonInstallSession(sessionId) }
                    return@withShizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Shizuku commit failed: ${parseServiceError(commitResp)}"
                    )
                }
                onProgress(1f)
                InstallSubmission(
                    accepted = true,
                    usedFallback = true,
                    message = if (apkFiles.size == 1) {
                        "Installed silently via Shizuku"
                    } else {
                        "Installed silently via Shizuku (${apkFiles.size} APKs)"
                    }
                )
            }
        } catch (t: Throwable) {
            InstallSubmission(
                accepted = false,
                usedFallback = true,
                message = "Shizuku install failed: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun uninstallWithShizuku(context: Context, packageName: String): InstallSubmission {
        requireBackgroundThread("Shizuku uninstall")
        return try {
            withShizukuService(context) { service ->
                val resp = service.uninstallPackage(packageName).orEmpty()
                if (resp.startsWith("OK:")) {
                    InstallSubmission(true, true, "Uninstalled via Shizuku")
                } else {
                    InstallSubmission(false, true, "Shizuku uninstall failed: ${parseServiceError(resp)}")
                }
            }
        } catch (t: Throwable) {
            InstallSubmission(
                false,
                true,
                "Shizuku uninstall failed: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun <T> withShizukuService(
        context: Context,
        block: (IShellInstallService) -> T
    ): T {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive) {
            Log.e(TAG, "withShizukuService: Shizuku.pingBinder() returned false; aborting bind")
            throw IllegalStateException("Shizuku is not running (binder unreachable)")
        }

        val versionCode = resolveVersionCode(context)
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuInstallUserService::class.java.name)
        )
            .daemon(false)
            .tag("installer")
            .processNameSuffix("shizuku_installer")
            .debuggable(isDebuggable)
            .version(versionCode)

        val latch = CountDownLatch(1)
        val connectedService = AtomicReference<IShellInstallService?>(null)
        val bindingFailed = AtomicBoolean(false)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val iface = service?.let { IShellInstallService.Stub.asInterface(it) }
                connectedService.set(iface)
                if (iface == null) bindingFailed.set(true)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                connectedService.set(null)
                latch.countDown()
            }

            override fun onBindingDied(name: ComponentName?) {
                bindingFailed.set(true)
                connectedService.set(null)
                latch.countDown()
            }

            override fun onNullBinding(name: ComponentName?) {
                bindingFailed.set(true)
                connectedService.set(null)
                latch.countDown()
            }
        }

        try {
            Shizuku.bindUserService(args, connection)
        } catch (se: SecurityException) {
            Log.e(TAG, "withShizukuService: SecurityException calling bindUserService", se)
            throw IllegalStateException("Shizuku permission denied: ${se.message ?: "SecurityException"}", se)
        } catch (ise: IllegalStateException) {
            Log.e(TAG, "withShizukuService: IllegalStateException calling bindUserService", ise)
            throw IllegalStateException("Shizuku is not running: ${ise.message ?: "IllegalStateException"}", ise)
        } catch (re: RemoteException) {
            Log.e(TAG, "withShizukuService: RemoteException calling bindUserService", re)
            throw IllegalStateException("Shizuku binder error: ${re.message ?: "RemoteException"}", re)
        } catch (t: Throwable) {
            Log.e(TAG, "withShizukuService: unexpected error calling bindUserService", t)
            throw IllegalStateException(
                "Could not bind Shizuku UserService: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}",
                t
            )
        }
        try {
            val signaled = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val service = connectedService.get()
            if (!signaled || bindingFailed.get() || service == null) {
                Log.e(
                    TAG,
                    "withShizukuService: bind failed (signaled=$signaled, bindingFailed=${bindingFailed.get()}, serviceNull=${service == null})"
                )
                val reason = if (!signaled) {
                    "Could not bind Shizuku UserService (timed out after ${BIND_TIMEOUT_MS}ms)"
                } else {
                    "Could not bind Shizuku UserService"
                }
                throw IllegalStateException(reason)
            }
            return block(service)
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }

    private fun installWithDhizukuSession(
        context: Context,
        apkFiles: List<File>,
        onProgress: (Float) -> Unit
    ): InstallSubmission {
        requireBackgroundThread("Dhizuku install")
        return try {
            withDhizukuService(context) { service ->
                val createResp = service.createInstallSession(context.packageName).orEmpty()
                if (!createResp.startsWith("OK:")) {
                    return@withDhizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Dhizuku session failed: ${parseServiceError(createResp)}"
                    )
                }
                val sessionId = parseSessionId(createResp.removePrefix("OK:"))
                    ?: return@withDhizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Dhizuku session failed: ${createResp.removePrefix("OK:").ifBlank { "missing session id" }}"
                    )

                val totalBytes = apkFiles.sumOf { maxOf(1L, it.length()) }
                var completedBefore = 0L
                onProgress(0.05f)

                for ((index, file) in apkFiles.withIndex()) {
                    val splitSize = file.length()
                    val splitName = "$index.apk"
                    val callback = object : IShellProgressCallback.Stub() {
                        override fun onBytesWritten(bytesWritten: Long) {
                            val totalSoFar = completedBefore + bytesWritten.coerceIn(0L, splitSize)
                            val frac = (0.05f + 0.85f * (totalSoFar.toFloat() / totalBytes.toFloat()))
                                .coerceIn(0.05f, 0.90f)
                            onProgress(frac)
                        }
                    }

                    val writeResp = ParcelFileDescriptor.open(
                        file,
                        ParcelFileDescriptor.MODE_READ_ONLY
                    ).use { pfd ->
                        service.writeInstallSplit(sessionId, splitName, splitSize, pfd, callback).orEmpty()
                    }
                    if (!writeResp.startsWith("OK:")) {
                        runCatching { service.abandonInstallSession(sessionId) }
                        return@withDhizukuService InstallSubmission(
                            accepted = false,
                            usedFallback = true,
                            message = "Dhizuku write failed for ${file.name}: ${parseServiceError(writeResp)}"
                        )
                    }
                    completedBefore += splitSize
                    val frac = (0.05f + 0.85f * (completedBefore.toFloat() / totalBytes.toFloat()))
                        .coerceIn(0.05f, 0.90f)
                    onProgress(frac)
                }

                onProgress(0.95f)
                val commitResp = service.commitInstallSession(sessionId).orEmpty()
                if (!commitResp.startsWith("OK:")) {
                    runCatching { service.abandonInstallSession(sessionId) }
                    return@withDhizukuService InstallSubmission(
                        accepted = false,
                        usedFallback = true,
                        message = "Dhizuku commit failed: ${parseServiceError(commitResp)}"
                    )
                }
                onProgress(1f)
                InstallSubmission(
                    accepted = true,
                    usedFallback = true,
                    message = if (apkFiles.size == 1) {
                        "Installed silently via Dhizuku"
                    } else {
                        "Installed silently via Dhizuku (${apkFiles.size} APKs)"
                    }
                )
            }
        } catch (t: Throwable) {
            InstallSubmission(
                accepted = false,
                usedFallback = true,
                message = "Dhizuku install failed: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun uninstallWithDhizuku(context: Context, packageName: String): InstallSubmission {
        requireBackgroundThread("Dhizuku uninstall")
        return try {
            withDhizukuService(context) { service ->
                val resp = service.uninstallPackage(packageName).orEmpty()
                if (resp.startsWith("OK:")) {
                    InstallSubmission(true, true, "Uninstalled via Dhizuku")
                } else {
                    InstallSubmission(false, true, "Dhizuku uninstall failed: ${parseServiceError(resp)}")
                }
            }
        } catch (t: Throwable) {
            InstallSubmission(
                false,
                true,
                "Dhizuku uninstall failed: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}"
            )
        }
    }

    private fun <T> withDhizukuService(
        context: Context,
        block: (IShellInstallService) -> T
    ): T {
        val ctx = context.applicationContext
        val (running, granted) = queryDhizukuState(ctx)
        if (!running) {
            throw IllegalStateException("Dhizuku is not active")
        }
        if (!granted) {
            throw IllegalStateException("Dhizuku permission denied")
        }

        val args = DhizukuUserServiceArgs(
            ComponentName(ctx, DhizukuInstallUserService::class.java)
        )
        val latch = CountDownLatch(1)
        val connectedService = AtomicReference<IShellInstallService?>(null)
        val bindingFailed = AtomicBoolean(false)

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val iface = service?.let { IShellInstallService.Stub.asInterface(it) }
                connectedService.set(iface)
                if (iface == null) bindingFailed.set(true)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                connectedService.set(null)
                latch.countDown()
            }

            override fun onBindingDied(name: ComponentName?) {
                bindingFailed.set(true)
                connectedService.set(null)
                latch.countDown()
            }

            override fun onNullBinding(name: ComponentName?) {
                bindingFailed.set(true)
                connectedService.set(null)
                latch.countDown()
            }
        }

        val bindAccepted = try {
            Dhizuku.bindUserService(args, connection)
        } catch (t: Throwable) {
            throw IllegalStateException(
                "Could not bind Dhizuku UserService: ${t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName}",
                t
            )
        }
        if (!bindAccepted) {
            throw IllegalStateException("Could not bind Dhizuku UserService")
        }
        try {
            val signaled = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val service = connectedService.get()
            if (!signaled || bindingFailed.get() || service == null) {
                val reason = if (!signaled) {
                    "Could not bind Dhizuku UserService (timed out after ${BIND_TIMEOUT_MS}ms)"
                } else {
                    "Could not bind Dhizuku UserService"
                }
                throw IllegalStateException(reason)
            }
            return block(service)
        } finally {
            runCatching { Dhizuku.unbindUserService(connection) }
        }
    }

    private fun isDhizukuInstalled(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                DHIZUKU_PACKAGE,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(DHIZUKU_PACKAGE, 0)
        }
        true
    }.getOrDefault(false)

    private fun queryDhizukuState(context: Context): Pair<Boolean, Boolean> {
        val ctx = context.applicationContext
        if (!isDhizukuInstalled(ctx)) return false to false
        val initialized = runCatching { Dhizuku.init(ctx) }.getOrDefault(false)
        if (!initialized) return false to false
        val granted = runCatching { Dhizuku.isPermissionGranted() }.getOrDefault(false)
        return true to granted
    }

    private fun refreshStatusBlocking(
        context: Context,
        forceRootRecheck: Boolean
    ): InstallerStatus {
        val currentMode = if (modeOverriddenByUser.get() || modeLoaded.get()) {
            _status.value.mode
        } else {
            modeLoaded.set(true)
            readSavedMode(context)
        }
        val (shizukuRunning, shizukuGranted) = queryShizukuState()
        val (dhizukuRunning, dhizukuGranted) = queryDhizukuState(context)

        val currentRoot = _status.value.rootGranted
        val alreadyChecked = _status.value.rootChecked
        val cachedShellAlive = runCatching {
            val cached = Shell.getCachedShell()
            cached != null && cached.isAlive && cached.isRoot
        }.getOrDefault(false)
        val needsRootProbe = !alreadyChecked || forceRootRecheck || (currentRoot && !cachedShellAlive)
        val rootGranted = if (needsRootProbe) {
            _status.update { it.copy(checkingRoot = true) }
            probeRootAccess(forceRecheck = forceRootRecheck || (currentRoot && !cachedShellAlive))
        } else {
            currentRoot
        }

        val updated = InstallerStatus(
            mode = currentMode,
            rootGranted = rootGranted,
            rootChecked = true,
            shizukuRunning = shizukuRunning,
            shizukuGranted = shizukuGranted,
            dhizukuRunning = dhizukuRunning,
            dhizukuGranted = dhizukuGranted,
            checkingRoot = false
        )
        _status.value = updated
        return updated
    }

    private fun invalidateDeadRootShell() {
        runCatching { Shell.getCachedShell()?.close() }
        _status.update { it.copy(rootGranted = false, rootChecked = false) }
    }

    private fun probeRootAccess(forceRecheck: Boolean): Boolean = synchronized(rootProbeLock) {
        ensureShellConfigured()
        return@synchronized runCatching {
            val cached = Shell.getCachedShell()
            if (cached != null && cached.isAlive && cached.isRoot && !forceRecheck) {
                return@runCatching true
            }
            if (cached != null && (!cached.isAlive || !cached.isRoot || forceRecheck)) {
                runCatching { cached.close() }
            }
            val shell = Shell.getShell()
            shell.isAlive && shell.isRoot
        }.getOrDefault(false)
    }

    private fun registerShizukuListeners() {
        if (!shizukuListenersRegistered.compareAndSet(false, true)) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { refreshShizukuFlagOnly() }
            Shizuku.addBinderDeadListener { refreshShizukuFlagOnly() }
            Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
                if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                    val granted = grantResult == PackageManager.PERMISSION_GRANTED
                    val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                    _status.update {
                        it.copy(
                            shizukuRunning = running,
                            shizukuGranted = running && granted
                        )
                    }
                }
            }
        }.onFailure { error ->
            Log.w(TAG, "Shizuku listener registration skipped", error)
        }
    }

    private fun refreshShizukuFlagOnly() {
        val (running, granted) = queryShizukuState()
        _status.update {
            it.copy(
                shizukuRunning = running,
                shizukuGranted = granted
            )
        }
    }

    private fun queryShizukuState(): Pair<Boolean, Boolean> {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) return false to false
        val preV11 = runCatching { Shizuku.isPreV11() }.getOrDefault(true)
        if (preV11) return true to false
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return true to granted
    }

    private fun readSavedMode(context: Context): InstallerMode = runCatching {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_INSTALLER_MODE, InstallerMode.AUTO.name)
        InstallerMode.fromStored(raw)
    }.getOrDefault(InstallerMode.AUTO)

    private fun resolveVersionCode(context: Context): Int = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        code.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }.getOrDefault(1)

    private fun parseServiceError(response: String): String {
        val cleaned = response.removePrefix("ERR:").trim()
        return cleaned.ifBlank { "unknown service error" }
    }

    private fun requireBackgroundThread(operation: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw IllegalStateException("$operation must not run on the main thread")
        }
    }

    private fun quoteShellArg(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
