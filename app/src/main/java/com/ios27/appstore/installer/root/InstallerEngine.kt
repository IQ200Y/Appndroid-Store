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
import android.util.Log
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PurchasesRepository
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
import rikka.shizuku.Shizuku

/** User-selectable installation backend preference persisted across launches. */
enum class InstallerMode(
    val displayLabel: String
) {
    AUTO("Auto"),
    SHIZUKU("Shizuku (Silent)"),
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
    STANDARD
}

/** Uninstall dispatch strategy resolved from [InstallerMode] and live privileges. */
internal enum class UninstallStrategy {
    SILENT_ROOT,
    SILENT_SHIZUKU,
    STANDARD_INTENT
}

/** Live installer configuration and privileged capability snapshot. */
data class InstallerStatus(
    val mode: InstallerMode = InstallerMode.AUTO,
    val rootGranted: Boolean = false,
    val rootChecked: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val checkingRoot: Boolean = false
) {
    val activeBackend: ResolvedBackend
        get() = InstallerEngine.resolveBackend(mode, rootGranted, shizukuRunning, shizukuGranted)

    val isSilentReady: Boolean
        get() = when (activeBackend) {
            ResolvedBackend.ROOT -> rootGranted
            ResolvedBackend.SHIZUKU -> shizukuRunning && shizukuGranted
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
    private const val SHIZUKU_PERMISSION_REQUEST_CODE = 2701
    private const val SHELL_TIMEOUT_SECONDS = 20L
    private const val BIND_TIMEOUT_MS = 15_000L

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
            val appHasNewerStoreVersion = app.versionCode > 0L &&
                installedVer != null &&
                installedVer < app.versionCode
            val legacyFlaggedUpdate = app.installState == InstallState.UPDATE &&
                (app.versionCode <= 0L || installedVer == null || installedVer < app.versionCode)
            val hasUpdate = isInstalled &&
                (isKnownUpdate || appHasNewerStoreVersion || legacyFlaggedUpdate)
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

    /**
     * Returns true when [Buttons] can proceed straight to [InstallManager] without forcing
     * Android's "Install unknown apps" permission screen.
     */
    fun canSkipUnknownSourcesGate(context: Context): Boolean {
        init(context)
        val snap = _status.value
        return when (snap.mode) {
            InstallerMode.ROOT,
            InstallerMode.SHIZUKU -> true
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

    /** Pure selection rule implementing `AUTO`: Root -> Shizuku -> Standard. */
    internal fun resolveBackend(
        mode: InstallerMode,
        rootGranted: Boolean,
        shizukuRunning: Boolean,
        shizukuGranted: Boolean
    ): ResolvedBackend = when (mode) {
        InstallerMode.ROOT -> ResolvedBackend.ROOT
        InstallerMode.SHIZUKU -> ResolvedBackend.SHIZUKU
        InstallerMode.STANDARD -> ResolvedBackend.STANDARD
        InstallerMode.AUTO -> when {
            rootGranted -> ResolvedBackend.ROOT
            shizukuRunning && shizukuGranted -> ResolvedBackend.SHIZUKU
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
        bypassLowTargetSdk: Boolean = false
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

            InstallerMode.STANDARD ->
                installViaStandard(ctx, packageName, apkFiles, onProgress)

            InstallerMode.AUTO -> when (snap.activeBackend) {
                ResolvedBackend.ROOT -> installWithRootSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                ResolvedBackend.SHIZUKU -> installWithShizukuSession(ctx, apkFiles, allowDowngrade, bypassLowTargetSdk, onProgress)
                ResolvedBackend.STANDARD -> installViaStandard(ctx, packageName, apkFiles, onProgress)
            }
        }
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
            InstallerMode.STANDARD -> RootPackageInstaller.uninstallWithPackageInstaller(ctx, packageName)
            InstallerMode.AUTO -> when (snap.activeBackend) {
                ResolvedBackend.ROOT -> uninstallWithRoot(packageName)
                ResolvedBackend.SHIZUKU -> uninstallWithShizuku(ctx, packageName)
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
        return backend == ResolvedBackend.ROOT || backend == ResolvedBackend.SHIZUKU
    }

    /** Pure rule mapping [InstallerMode] and live privilege flags to [UninstallStrategy]. */
    internal fun resolveUninstallStrategy(
        mode: InstallerMode,
        rootGranted: Boolean,
        shizukuRunning: Boolean,
        shizukuGranted: Boolean
    ): UninstallStrategy = when (resolveBackend(mode, rootGranted, shizukuRunning, shizukuGranted)) {
        ResolvedBackend.ROOT -> UninstallStrategy.SILENT_ROOT
        ResolvedBackend.SHIZUKU -> UninstallStrategy.SILENT_SHIZUKU
        ResolvedBackend.STANDARD -> UninstallStrategy.STANDARD_INTENT
    }

    /**
     * Uninstalls [packageName] silently on [Dispatchers.IO] when Root or Shizuku is active,
     * otherwise launches the standard system uninstall confirmation dialog (`ACTION_DELETE`).
     */
    fun uninstallApp(context: Context, packageName: String) {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
            InstallManager.notifyUser("Invalid package name")
            return
        }
        val ctx = context.applicationContext
        init(ctx)
        val snap = _status.value
        val strategy = resolveUninstallStrategy(
            mode = snap.mode,
            rootGranted = snap.rootGranted,
            shizukuRunning = snap.shizukuRunning,
            shizukuGranted = snap.shizukuGranted
        )
        if (strategy == UninstallStrategy.SILENT_ROOT || strategy == UninstallStrategy.SILENT_SHIZUKU) {
            scope.launch {
                val result = uninstall(ctx, packageName)
                if (result.accepted) {
                    InstalledPackageMonitor.refreshPackageSync(ctx, packageName)
                    InstalledAppsRepository.refreshInstalledApps(ctx)
                }
                if (result.message.isNotBlank()) {
                    InstallManager.notifyUser(result.message)
                }
            }
        } else {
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
    }

    private fun installViaStandard(
        context: Context,
        packageName: String,
        apkFiles: List<File>,
        onProgress: (Float) -> Unit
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
        return RootPackageInstaller.installWithPackageInstaller(context, packageName, apkFiles, onProgress)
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
        if (!commitResult.isSuccess) {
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

    private fun uninstallWithRoot(packageName: String): InstallSubmission {
        requireBackgroundThread("Root uninstall")
        ensureShellConfigured()
        val result = Shell.cmd("pm uninstall ${quoteShellArg(packageName)}").exec()
        val msg = (result.out + result.err).joinToString("; ").trim()
        return InstallSubmission(
            accepted = result.isSuccess,
            usedFallback = true,
            message = if (result.isSuccess) {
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

        Shizuku.bindUserService(args, connection)
        try {
            val signaled = latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val service = connectedService.get()
            if (!signaled || bindingFailed.get() || service == null) {
                throw IllegalStateException("Could not bind Shizuku UserService")
            }
            return block(service)
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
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

        val currentRoot = _status.value.rootGranted
        val alreadyChecked = _status.value.rootChecked
        val rootGranted = if (!alreadyChecked || forceRootRecheck) {
            _status.update { it.copy(checkingRoot = true) }
            probeRootAccess(forceRecheck = forceRootRecheck)
        } else {
            currentRoot
        }

        val updated = InstallerStatus(
            mode = currentMode,
            rootGranted = rootGranted,
            rootChecked = true,
            shizukuRunning = shizukuRunning,
            shizukuGranted = shizukuGranted,
            checkingRoot = false
        )
        _status.value = updated
        return updated
    }

    private fun probeRootAccess(forceRecheck: Boolean): Boolean = synchronized(rootProbeLock) {
        ensureShellConfigured()
        return@synchronized runCatching {
            if (Shell.isAppGrantedRoot() == true) return@runCatching true
            if (forceRecheck) {
                val cached = Shell.getCachedShell()
                if (cached != null && !cached.isRoot) {
                    runCatching { cached.close() }
                }
            }
            Shell.getShell().isRoot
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
