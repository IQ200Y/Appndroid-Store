package com.ios27.appstore.installer.root

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.aurora.gplayapi.PlayException
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.network.ActiveNetworkTransport
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.FileData
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.repository.ApkDownloadRepository
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.ResolvedDownload
import com.ios27.appstore.data.remote.play.PlayDownloader
import com.ios27.appstore.data.remote.play.PlaySource
import com.ios27.appstore.data.repos.PurchasedVersionHistoryStore
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.BatterySaverManager
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.integrity.ApkIntegrityGate
import com.ios27.appstore.integrity.CandidatePackage
import com.ios27.appstore.integrity.sourcePlatformFromLabel
import com.ios27.appstore.notifications.AppDownloadForegroundService
import com.ios27.appstore.notifications.DownloadNotificationHelper
import com.ios27.appstore.notifications.NotificationPermissionHelper
import com.ios27.appstore.notifications.UserTasteProfileStore
import com.ios27.appstore.notifications.UserTasteSignalKind
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class NetworkPolicyVerdict {
    ALLOWED,
    OFFLINE,
    BLOCKED_WIFI_ONLY_ON_MOBILE,
    BLOCKED_MOBILE_ONLY_ON_WIFI
}

@Immutable
data class NetworkRestrictionPrompt(
    val mode: DownloadNetworkMode,
    val transport: ActiveNetworkTransport,
    val apps: List<AppInfo>,
    val forcedSource: DownloadSourceId? = null,
    val isResume: Boolean = false,
    val fromVersionHistory: Boolean = false
)

/**
 * Alert payload surfaced when Google Play rejects an APK download due to
 * account country or regional licensing restrictions.
 */
@Immutable
data class GeoBlockAlert(
    val appName: String,
    val packageName: String,
    val message: String
)

/**
 * Alert payload surfaced when an update fails due to `INSTALL_FAILED_UPDATE_INCOMPATIBLE`
 * / `STATUS_FAILURE_CONFLICT` (signing key mismatch), offering a one-tap Ignore Updates action.
 */
@Immutable
data class SignatureConflictAlert(
    val appName: String,
    val packageName: String,
    val iconUrl: String? = null,
    val message: String
)

/**
 * Completion outcome published on [InstallManager.installCompletions] for both
 * synchronous shell installs and asynchronous PackageInstaller verdicts.
 */
data class InstallCompletionEvent(
    val packageName: String,
    val app: AppInfo,
    val success: Boolean,
    val isUninstall: Boolean,
    val message: String
)

/**
 * Snapshot of a paused download preserved on disk via `.part` files so the user
 * can resume across navigation or reopen without losing downloaded bytes.
 */
@Immutable
data class PausedDownloadState(
    val packageName: String,
    val app: AppInfo,
    val progress: Float,
    val partialFilePath: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val forcedSource: DownloadSourceId? = null,
    val directUrl: String? = null,
    val directExtraUrls: List<String> = emptyList(),
    val directFileName: String? = null,
    val sourcePlatform: String? = null,
    val fromVersionHistory: Boolean = false
)

/**
 * Single entry point used by the UI (GetButton, AccountSheet, ...).
 *
 * Holds one [MutableStateFlow] that is fed with *real* byte progress from both
 * the OkHttp download and the PackageInstaller byte copy, so the progress ring
 * in the UI always reflects actual work. All work runs on an IO-backed
 * coroutine scope that lives for the lifetime of the application process.
 */
object InstallManager {
    private const val TAG = "InstallManager"

    /** Maximum number of network app downloads allowed concurrently before queueing. */
    const val MAX_CONCURRENT_DOWNLOADS = 3

    /** SharedPreferences and key used to remember apps acquired through this store. */
    const val OWNED_PREFS_NAME = "ios27_appstore_owned"
    const val OWNED_PACKAGES_KEY = "owned_packages"

    private val _progress = MutableStateFlow(InstallProgress("", InstallPhase.IDLE, 0f))
    val progress: StateFlow<InstallProgress> = _progress.asStateFlow()

    private val _progressByPackage = MutableStateFlow<Map<String, InstallProgress>>(emptyMap())
    val progressByPackage: StateFlow<Map<String, InstallProgress>> = _progressByPackage.asStateFlow()

    private val _pausedDownloads = MutableStateFlow<Map<String, PausedDownloadState>>(emptyMap())
    val pausedDownloads: StateFlow<Map<String, PausedDownloadState>> = _pausedDownloads.asStateFlow()

    private val _previouslyInstalledPackages = MutableStateFlow<Set<String>>(emptySet())
    val previouslyInstalledPackages: StateFlow<Set<String>> =
        _previouslyInstalledPackages.asStateFlow()

    /** One-shot, non-intrusive messages (e.g. a paid app that cannot be resolved). */
    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    /** Emitted whenever an install/uninstall completes, even after service exit. */
    private val _installCompletions = MutableSharedFlow<InstallCompletionEvent>(extraBufferCapacity = 8)
    val installCompletions: SharedFlow<InstallCompletionEvent> = _installCompletions.asSharedFlow()

    /** Active region/geo-block restriction alert dialog state. */
    private val _geoBlockAlert = MutableStateFlow<GeoBlockAlert?>(null)
    val geoBlockAlert: StateFlow<GeoBlockAlert?> = _geoBlockAlert.asStateFlow()

    fun dismissGeoBlockAlert() {
        _geoBlockAlert.value = null
    }

    /** Active signature conflict dialog state for manual updates. */
    private val _signatureConflictAlert = MutableStateFlow<SignatureConflictAlert?>(null)
    val signatureConflictAlert: StateFlow<SignatureConflictAlert?> = _signatureConflictAlert.asStateFlow()

    fun dismissSignatureConflictAlert() {
        _signatureConflictAlert.value = null
    }

    fun isSignatureConflictMessage(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return false
        return text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", ignoreCase = true) ||
            text.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES", ignoreCase = true) ||
            text.contains("STATUS_FAILURE_CONFLICT", ignoreCase = true) ||
            text.contains("signatures do not match", ignoreCase = true) ||
            text.contains("inconsistent certificates", ignoreCase = true)
    }

    internal fun markSilentAutoUpdate(packageName: String) {
        if (packageName.isNotBlank()) silentAutoUpdatePackages.add(packageName)
    }

    internal fun unmarkSilentAutoUpdate(packageName: String) {
        if (packageName.isNotBlank()) silentAutoUpdatePackages.remove(packageName)
    }

    private fun maybeEmitSignatureConflictAlert(
        packageName: String,
        app: AppInfo?,
        rawMessage: String
    ) {
        if (!isSignatureConflictMessage(rawMessage)) return
        contextOrNull()?.let { ctx ->
            runCatching { InstallSourceTracker.recordSignatureConflict(ctx, packageName) }
        }
        if (packageName in silentAutoUpdatePackages) return
        val displayName = app?.name?.trim()?.takeIf { it.isNotEmpty() } ?: packageName
        val localizedMsg = localizedString(
            R.string.signature_conflict_message,
            "This app is signed with a different key than the installed version. You can ignore updates for it or reinstall it from the same source."
        )
        _signatureConflictAlert.value = SignatureConflictAlert(
            appName = displayName,
            packageName = packageName,
            iconUrl = app?.iconUrl,
            message = localizedMsg
        )
    }

    /** Active download network restriction dialog state when preference disallows current transport. */
    private val _networkRestrictionPrompt = MutableStateFlow<NetworkRestrictionPrompt?>(null)
    val networkRestrictionPrompt: StateFlow<NetworkRestrictionPrompt?> =
        _networkRestrictionPrompt.asStateFlow()

    fun dismissNetworkRestrictionPrompt() {
        _networkRestrictionPrompt.value = null
    }

    fun confirmNetworkRestrictionBypass() {
        val prompt = _networkRestrictionPrompt.value ?: return
        _networkRestrictionPrompt.value = null
        if (prompt.apps.isEmpty()) return
        if (prompt.isResume && prompt.apps.size == 1) {
            resume(prompt.apps.first(), forcedSource = prompt.forcedSource, bypassNetworkCheck = true)
        } else if (prompt.apps.size == 1) {
            installSmart(
                app = prompt.apps.first(),
                forcedSource = prompt.forcedSource,
                bypassNetworkCheck = true,
                fromVersionHistory = prompt.fromVersionHistory
            )
        } else {
            updateAll(prompt.apps, bypassNetworkCheck = true)
        }
    }

    internal fun evaluateDownloadNetworkPolicy(
        mode: DownloadNetworkMode,
        isOnline: Boolean,
        transport: ActiveNetworkTransport
    ): NetworkPolicyVerdict {
        if (!isOnline || transport == ActiveNetworkTransport.NONE) {
            return NetworkPolicyVerdict.OFFLINE
        }
        return when (mode) {
            DownloadNetworkMode.ANY_NETWORK -> NetworkPolicyVerdict.ALLOWED
            DownloadNetworkMode.WIFI_ONLY -> {
                if (transport == ActiveNetworkTransport.CELLULAR) {
                    NetworkPolicyVerdict.BLOCKED_WIFI_ONLY_ON_MOBILE
                } else {
                    NetworkPolicyVerdict.ALLOWED
                }
            }
            DownloadNetworkMode.MOBILE_DATA_ONLY -> {
                if (transport == ActiveNetworkTransport.WIFI) {
                    NetworkPolicyVerdict.BLOCKED_MOBILE_ONLY_ON_WIFI
                } else {
                    NetworkPolicyVerdict.ALLOWED
                }
            }
        }
    }

    /** Surfaces an explanatory Snackbar message without blocking the install flow. */
    fun notifyUser(message: String) {
        if (message.isNotBlank()) _userMessage.tryEmit(message)
    }

    private data class ActiveTransferSnapshot(
        val token: Int,
        val packageName: String,
        val app: AppInfo,
        val forcedSource: DownloadSourceId? = null,
        val progress: Float = 0f,
        val partialFilePath: String = "",
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L,
        val directUrl: String? = null,
        val directExtraUrls: List<String> = emptyList(),
        val directFileName: String? = null,
        val sourcePlatform: String? = null,
        val fromVersionHistory: Boolean = false
    ) {
        fun toPausedState(): PausedDownloadState = PausedDownloadState(
            packageName = packageName,
            app = app,
            progress = progress.coerceIn(0f, 1f),
            partialFilePath = partialFilePath,
            bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
            totalBytes = totalBytes.coerceAtLeast(0L),
            forcedSource = forcedSource,
            directUrl = directUrl,
            directExtraUrls = directExtraUrls,
            directFileName = directFileName,
            sourcePlatform = sourcePlatform,
            fromVersionHistory = fromVersionHistory
        )
    }

    private class OperationControl(val token: Int) {
        val paused = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
    }

    internal data class PendingProvenance(
        val sourceLabel: String,
        val versionName: String,
        val versionCode: Long,
        val fromVersionHistory: Boolean = false,
        val isArchivedDelisted: Boolean = false,
        val isRegionalApp: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicInteger(0)
    private val ownershipLock = Any()
    private val stateLock = Any()
    private val downloadSlotLock = Any()
    private var activeDownloadSlots = 0
    private val fifoDownloadWaiters = ArrayDeque<CompletableDeferred<Unit>>()
    private val installMutex = Mutex()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeTokens = ConcurrentHashMap<String, Int>()
    private val controls = ConcurrentHashMap<Int, OperationControl>()
    private val activeTransfers = ConcurrentHashMap<String, ActiveTransferSnapshot>()
    private val resultSignals = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private var explicitContext: Context? = null
    private val pendingInstallProvenance = ConcurrentHashMap<String, PendingProvenance>()
    private val recentAppMetadata = ConcurrentHashMap<String, AppInfo>()
    private val bypassedNetworkPackages = ConcurrentHashMap.newKeySet<String>()
    private val silentAutoUpdatePackages = ConcurrentHashMap.newKeySet<String>()
    private val networkGuardStarted = AtomicBoolean(false)
    @Volatile
    private var sharedResolver: ApkDownloadRepository? = null

    // Test hooks (strictly null in production).
    @Volatile
    internal var testCacheDirOverride: File? = null
    @Volatile
    internal var testPrefsOverride: SharedPreferences? = null
    @Volatile
    internal var testResolverOverride: ApkDownloadRepository? = null
    @Volatile
    internal var testResolverConfigOverride: ApkDownloadRepository.ResolverConfig? = null
    @Volatile
    internal var testIntegrityCheckerOverride: ((AppInfo, File) -> Boolean)? = null
    @Volatile
    internal var testInstallerOverride: ((AppInfo, List<File>) -> Pair<Boolean, String>)? = null
    @Volatile
    internal var lastResolvedSourceForTest: Pair<String, String>? = null

    private fun downloadResolver(context: Context?): ApkDownloadRepository =
        testResolverOverride ?: sharedResolver ?: synchronized(this) {
            sharedResolver ?: ApkDownloadRepository(requireNotNull(context).applicationContext).also {
                sharedResolver = it
            }
        }

    private fun resolveCacheDir(): File =
        testCacheDirOverride ?: applicationContext().cacheDir

    private fun resolveOwnedPrefs(): SharedPreferences =
        testPrefsOverride ?: applicationContext().getSharedPreferences(OWNED_PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Optional explicit initialization. Calling this from `Application.onCreate`
     * is the recommended way to supply a Context; if it is not called the
     * manager falls back to obtaining the application context reflectively
     * from the Android framework, so the library stays usable without W7
     * having to know about it.
     */
    fun init(context: Context) {
        val ctx = context.applicationContext
        explicitContext = ctx
        runCatching { InstallerEngine.init(ctx) }
        runCatching { NetworkMonitor.init(ctx) }
        startNetworkPolicyGuard()
        scope.launch {
            runCatching {
                val prefs = ctx.getSharedPreferences(OWNED_PREFS_NAME, Context.MODE_PRIVATE)
                hydratePreviouslyInstalledFromPrefs(prefs)
            }
        }
    }

    private fun startNetworkPolicyGuard() {
        if (!networkGuardStarted.compareAndSet(false, true)) return
        scope.launch {
            combine(
                NetworkMonitor.isOnline,
                NetworkMonitor.activeTransport,
                SettingsRepository.downloadNetworkModeFlow
            ) { online, transport, mode ->
                Triple(online, transport, mode)
            }.distinctUntilChanged().collect { (online, transport, mode) ->
                if (activeTransfers.isEmpty()) return@collect
                val verdict = evaluateDownloadNetworkPolicy(mode, online, transport)
                if (verdict == NetworkPolicyVerdict.ALLOWED) return@collect

                val affectedPackages = _progressByPackage.value.entries
                    .filter { (pkg, prog) ->
                        (prog.phase == InstallPhase.QUEUED ||
                            prog.phase == InstallPhase.CONNECTING ||
                            prog.phase == InstallPhase.DOWNLOADING) &&
                            pkg !in bypassedNetworkPackages
                    }
                    .map { it.key }
                if (affectedPackages.isEmpty()) return@collect

                affectedPackages.forEach { pkg -> pause(pkg) }
                val message = when (verdict) {
                    NetworkPolicyVerdict.OFFLINE -> localizedString(
                        R.string.download_paused_offline,
                        "Download paused: connection lost"
                    )
                    NetworkPolicyVerdict.BLOCKED_WIFI_ONLY_ON_MOBILE -> localizedString(
                        R.string.download_paused_wifi_only,
                        "Download paused: Wi-Fi Only enabled"
                    )
                    NetworkPolicyVerdict.BLOCKED_MOBILE_ONLY_ON_WIFI -> localizedString(
                        R.string.download_paused_mobile_only,
                        "Download paused: Mobile Data Only enabled"
                    )
                    NetworkPolicyVerdict.ALLOWED -> ""
                }
                if (message.isNotBlank()) notifyUser(message)
            }
        }
    }

    internal fun hydratePreviouslyInstalledFromPrefs(prefs: SharedPreferences) {
        val owned = synchronized(ownershipLock) {
            prefs.getStringSet(OWNED_PACKAGES_KEY, emptySet())?.toSet() ?: emptySet()
        }
        if (owned.isNotEmpty()) {
            _previouslyInstalledPackages.update { it + owned }
        }
    }

    internal fun resetForTesting() {
        synchronized(stateLock) {
            controls.values.forEach { it.cancelled.set(true) }
            controls.clear()
            activeJobs.values.forEach { it.cancel() }
            activeJobs.clear()
            activeTokens.clear()
            activeTransfers.clear()
            resultSignals.values.forEach { it.complete(Unit) }
            resultSignals.clear()
            generation.incrementAndGet()
            synchronized(downloadSlotLock) {
                activeDownloadSlots = 0
                while (fifoDownloadWaiters.isNotEmpty()) {
                    fifoDownloadWaiters.removeFirst().cancel()
                }
            }
        }
        pendingInstallProvenance.clear()
        recentAppMetadata.clear()
        bypassedNetworkPackages.clear()
        silentAutoUpdatePackages.clear()
        _pausedDownloads.value = emptyMap()
        _previouslyInstalledPackages.value = emptySet()
        _progressByPackage.value = emptyMap()
        _progress.value = InstallProgress("", InstallPhase.IDLE, 0f)
        _geoBlockAlert.value = null
        _signatureConflictAlert.value = null
        _networkRestrictionPrompt.value = null
        testCacheDirOverride = null
        testPrefsOverride = null
        testResolverOverride = null
        testResolverConfigOverride = null
        testIntegrityCheckerOverride = null
        testInstallerOverride = null
        lastResolvedSourceForTest = null
        InstallSourceTracker.resetForTesting()
    }

    /** Resolves the richest known [AppInfo] across active, paused, and recent transfers. */
    fun appMetadataFor(packageName: String): AppInfo? {
        if (packageName.isBlank()) return null
        activeTransfers[packageName]?.app?.let { return it }
        _pausedDownloads.value[packageName]?.app?.let { return it }
        return recentAppMetadata[packageName]
    }

    private fun isActiveTransferPhase(phase: InstallPhase): Boolean =
        phase == InstallPhase.QUEUED ||
            phase == InstallPhase.CONNECTING ||
            phase == InstallPhase.DOWNLOADING ||
            phase == InstallPhase.INSTALLING

    internal fun isTransferInFlight(): Boolean {
        if (_progressByPackage.value.values.any { isActiveTransferPhase(it.phase) }) {
            return true
        }
        return synchronized(stateLock) {
            activeTransfers.keys.any { pkg ->
                val job = activeJobs[pkg]
                val phase = _progressByPackage.value[pkg]?.phase
                job?.isActive == true &&
                    phase != InstallPhase.PAUSED &&
                    phase != InstallPhase.CANCELLED
            }
        }
    }

    internal fun hasQueuedBatchTransfers(): Boolean =
        _progressByPackage.value.values.any { it.phase == InstallPhase.QUEUED }

    internal fun onPendingUserConfirmationInBackground(packageName: String) {
        if (packageName.isBlank()) return
        val current = _progressByPackage.value[packageName]
        if (current != null && current.phase == InstallPhase.INSTALLING) {
            resultSignals.remove(packageName)?.complete(Unit)
            publish(packageName, InstallPhase.IDLE, 0f, "")
        }
    }

    /** Single APK: stream the download, then install the resulting file. */
    fun install(app: AppInfo) {
        if (app.apkUrl.isNullOrBlank()) {
            publish(app.packageName, InstallPhase.FAILED, 0f, "No APK URL available")
            return
        }
        val prepared = preparePackageOperation(
            app = app,
            progress = 0f,
            message = "Connecting…",
            queuedMessage = "Queued…",
            cancelOwnPriorIfActive = true
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
            performDownloadAndInstall(app, prepared.token)
        }
    }

    /**
     * Installs from caller-supplied APK URIs (.apks/.xapk multi-part bundles).
     * URIs are copied to the cache first; a single URI that turns out to be a
     * ZIP bundle is expanded into base + split APKs.
     */
    fun installBundle(app: AppInfo, apkUris: List<Uri>) {
        if (apkUris.isEmpty()) {
            publish(app.packageName, InstallPhase.FAILED, 0f, "No APK files supplied")
            return
        }
        val prepared = preparePackageOperation(
            app = app,
            progress = 0f,
            message = "Connecting…",
            queuedMessage = "Connecting…",
            forceInitialPhase = InstallPhase.CONNECTING,
            cancelOwnPriorIfActive = true
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
            performBundleInstall(app, apkUris, prepared.token)
        }
    }

    /**
     * Google Play install entry point. Resolves the delivery (base APK + all
     * device-matched splits) through [PlayDownloader], downloads every file
     * concurrently with aggregate progress, then commits them in ONE
     * [RootPackageInstaller.install] session (including its root fallback).
     *
     * This never touches the F-Droid [install] path. Failures are reported as a
     * terminal FAILED state with a readable message, never thrown to the caller.
     */
    fun installFromPlay(app: AppInfo) {
        val prepared = preparePackageOperation(
            app = app,
            progress = 0f,
            message = "Connecting…",
            queuedMessage = "Queued…",
            cancelOwnPriorIfActive = true
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
            performPlayInstall(app, null, prepared.token)
        }
    }

    /**
     * Universal install entry point backed by the multi-tier [ApkDownloadRepository].
     * When [forcedSource] is provided, resolves strictly from that mirror.
     * Clears any prior paused `.part` files for [app], queues if 3 downloads are
     * already active (otherwise emits [InstallPhase.CONNECTING] immediately), and
     * supports independent per-package cooperative pause/resume/cancel.
     */
    private val pendingDowngradePackages = ConcurrentHashMap.newKeySet<String>()
    private val pendingVersionHistoryPackages = ConcurrentHashMap<String, Boolean>()

    private val _downgradeFallbackAlert = MutableStateFlow<AppInfo?>(null)
    val downgradeFallbackAlert: StateFlow<AppInfo?> = _downgradeFallbackAlert.asStateFlow()

    fun dismissDowngradeFallbackAlert() {
        _downgradeFallbackAlert.value = null
    }

    fun startDownload(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        allowDowngrade: Boolean = false,
        fromVersionHistory: Boolean = false
    ) {
        if (app.source == "fdroid_repo:version_history" && isPackageActiveLocked(app.packageName)) {
            cancel(app.packageName)
        }
        if (allowDowngrade) {
            pendingDowngradePackages.add(app.packageName)
        } else {
            pendingDowngradePackages.remove(app.packageName)
        }
        installSmart(app, forcedSource = forcedSource, fromVersionHistory = fromVersionHistory)
    }

    fun installSmart(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        bypassNetworkCheck: Boolean = false,
        fromVersionHistory: Boolean = false
    ) {
        if (!checkNetworkPolicyBeforeStart(
                apps = listOf(app),
                forcedSource = forcedSource,
                isResume = false,
                bypassNetworkCheck = bypassNetworkCheck,
                fromVersionHistory = fromVersionHistory
            )
        ) {
            return
        }
        pendingVersionHistoryPackages[app.packageName] = fromVersionHistory
        val prepared = preparePackageOperation(
            app = app,
            forcedSource = forcedSource,
            progress = 0f,
            message = "Connecting…",
            queuedMessage = "Queued…",
            cancelOwnPriorIfActive = true,
            clearPausedBeforeStart = true,
            fromVersionHistory = fromVersionHistory
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
            deletePackagePartialFiles(resolveCacheDir(), app.packageName, extraPath = null)
            performSmartInstall(app, forcedSource, prepared.token)
        }
    }

    /** Pauses the active or queued download for [packageName], preserving `.part` files on disk. */
    fun pause(packageName: String? = null) {
        val targetPkg = packageName?.takeIf { it.isNotBlank() } ?: run {
            val latest = _progress.value
            if (latest.packageName.isNotBlank() &&
                (latest.phase == InstallPhase.QUEUED ||
                    latest.phase == InstallPhase.CONNECTING ||
                    latest.phase == InstallPhase.DOWNLOADING)
            ) {
                latest.packageName
            } else {
                _progressByPackage.value.values.firstOrNull {
                    it.phase == InstallPhase.QUEUED ||
                        it.phase == InstallPhase.CONNECTING ||
                        it.phase == InstallPhase.DOWNLOADING
                }?.packageName ?: activeTransfers.keys.firstOrNull().orEmpty()
            }
        }
        if (targetPkg.isBlank()) return

        var queuedJobToCancel: Job? = null
        synchronized(stateLock) {
            val current = _progressByPackage.value[targetPkg]
            val snap = activeTransfers[targetPkg]
            val token = activeTokens[targetPkg]
            if (current != null && (
                    current.phase == InstallPhase.INSTALLING ||
                        current.phase == InstallPhase.SUCCESS ||
                        current.phase == InstallPhase.FAILED ||
                        current.phase == InstallPhase.CANCELLED ||
                        current.phase == InstallPhase.PAUSED
                    )
            ) {
                return
            }
            val matchesSnap = snap != null && token != null && snap.token == token
            val matchesProgress = current != null && (
                current.phase == InstallPhase.QUEUED ||
                    current.phase == InstallPhase.CONNECTING ||
                    current.phase == InstallPhase.DOWNLOADING
                )
            if (!matchesSnap && !matchesProgress) return

            val ctrl = token?.let { controls[it] } ?: return
            ctrl.paused.set(true)
            if (current?.phase == InstallPhase.QUEUED) {
                queuedJobToCancel = activeJobs[targetPkg]
            }
            val pausedEntry = snap?.toPausedState() ?: PausedDownloadState(
                packageName = targetPkg,
                app = recentAppMetadata[targetPkg] ?: AppInfo(packageName = targetPkg, name = targetPkg),
                progress = current?.progress?.coerceIn(0f, 1f) ?: 0f,
                partialFilePath = current?.partialFilePath.orEmpty(),
                bytesDownloaded = current?.bytesDownloaded?.coerceAtLeast(0L) ?: 0L,
                totalBytes = current?.totalBytes?.coerceAtLeast(0L) ?: 0L,
                forcedSource = current?.forcedSource
            )
            _pausedDownloads.update { it + (targetPkg to pausedEntry) }
            publish(
                packageName = targetPkg,
                phase = InstallPhase.PAUSED,
                progress = pausedEntry.progress,
                message = "Paused",
                bytesDownloaded = pausedEntry.bytesDownloaded,
                totalBytes = pausedEntry.totalBytes,
                partialFilePath = pausedEntry.partialFilePath.takeIf { it.isNotBlank() },
                forcedSource = pausedEntry.forcedSource
            )
        }
        queuedJobToCancel?.cancel()
    }

    /** Resumes a paused download for [app] using HTTP Range or fresh Play/mirror URLs. */
    fun resume(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        bypassNetworkCheck: Boolean = false
    ) {
        val pausedState = _pausedDownloads.value[app.packageName]
        val effectiveForcedSource = forcedSource ?: pausedState?.forcedSource
        if (pausedState == null) {
            installSmart(app, effectiveForcedSource, bypassNetworkCheck = bypassNetworkCheck)
            return
        }
        if (forcedSource != null && forcedSource != pausedState.forcedSource) {
            installSmart(app, forcedSource, bypassNetworkCheck = bypassNetworkCheck)
            return
        }
        if (!checkNetworkPolicyBeforeStart(
                apps = listOf(app),
                forcedSource = effectiveForcedSource,
                isResume = true,
                bypassNetworkCheck = bypassNetworkCheck,
                fromVersionHistory = pausedState.fromVersionHistory
            )
        ) {
            return
        }
        pendingVersionHistoryPackages[app.packageName] = pausedState.fromVersionHistory

        val prepared = preparePackageOperation(
            app = app,
            forcedSource = effectiveForcedSource,
            progress = pausedState.progress.coerceIn(0f, 1f),
            partialFilePath = pausedState.partialFilePath,
            bytesDownloaded = pausedState.bytesDownloaded,
            totalBytes = pausedState.totalBytes,
            directUrl = pausedState.directUrl,
            directExtraUrls = pausedState.directExtraUrls,
            directFileName = pausedState.directFileName,
            sourcePlatform = pausedState.sourcePlatform,
            message = "Resuming…",
            queuedMessage = "Queued…",
            cancelOwnPriorIfActive = false,
            clearPausedBeforeStart = true,
            fromVersionHistory = pausedState.fromVersionHistory
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(2_000L) { prepared.priorJob?.join() }
            performResume(app, pausedState, effectiveForcedSource, prepared.token)
        }
    }

    /** Clears terminal FAILED / CANCELLED state for [packageName] back to IDLE. */
    fun clearDownloadError(packageName: String) {
        if (packageName.isBlank()) return
        val current = _progressByPackage.value[packageName]
        if (current != null &&
            (current.phase == InstallPhase.FAILED || current.phase == InstallPhase.CANCELLED)
        ) {
            publish(packageName, InstallPhase.IDLE, 0f, "")
        }
    }

    /** Clears stale terminal SUCCESS entries for packages that still have a newer update available. */
    fun clearStaleSuccessForPackages(packages: Collection<String>) {
        if (packages.isEmpty()) return
        val targets = packages.filter { it.isNotBlank() }.toSet()
        if (targets.isEmpty()) return
        synchronized(stateLock) {
            val currentMap = _progressByPackage.value
            val toClear = targets.filter { pkg -> currentMap[pkg]?.phase == InstallPhase.SUCCESS }
            if (toClear.isEmpty()) return
            _progressByPackage.update { it - toClear.toSet() }
            if (_progress.value.packageName in toClear && _progress.value.phase == InstallPhase.SUCCESS) {
                _progress.value = InstallProgress("", InstallPhase.IDLE, 0f)
            }
        }
    }

    /**
     * Variant for callers (e.g. the UI/catalog layer) that already resolved the
     * Play delivery into [FileData] and only need the concurrent download +
     * single-session install. The files are base-first sorted by [PlayDownloader].
     */
    fun installPlayBundle(
        app: AppInfo,
        files: List<FileData>,
        allowDowngrade: Boolean = false,
        fromVersionHistory: Boolean = false
    ) {
        if (files.isEmpty()) {
            publish(app.packageName, InstallPhase.FAILED, 0f, "No Play files supplied")
            return
        }
        if (allowDowngrade) {
            pendingDowngradePackages.add(app.packageName)
        } else {
            pendingDowngradePackages.remove(app.packageName)
        }
        pendingVersionHistoryPackages[app.packageName] = fromVersionHistory
        val prepared = preparePackageOperation(
            app = app,
            forcedSource = DownloadSourceId.GOOGLE_PLAY,
            progress = 0f,
            message = "Connecting…",
            queuedMessage = "Queued…",
            cancelOwnPriorIfActive = true,
            fromVersionHistory = fromVersionHistory
        ) ?: return
        onDownloadInitiated(app)
        launchPackageOperation(app.packageName, prepared.token) {
            withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
            performPlayInstall(app, files, prepared.token)
        }
    }

    /** Uninstalls a package via PackageInstaller with a `pm uninstall` fallback. */
    fun uninstall(packageName: String) {
        if (packageName.isBlank()) return
        val dummyApp = recentAppMetadata[packageName] ?: AppInfo(packageName = packageName, name = packageName)
        val prepared = preparePackageOperation(
            app = dummyApp,
            progress = 0f,
            message = "Uninstalling $packageName",
            queuedMessage = "Uninstalling $packageName",
            forceInitialPhase = InstallPhase.INSTALLING,
            cancelOwnPriorIfActive = true
        ) ?: return
        val token = prepared.token
        launchPackageOperation(packageName, token) {
            try {
                withTimeoutOrNull(1_500L) { prepared.priorJob?.join() }
                installMutex.withLock {
                    publishIfCurrent(token, packageName, InstallPhase.INSTALLING, 0f, "Uninstalling $packageName")
                    val submission = RootPackageInstaller.uninstall(applicationContext(), packageName)
                    if (isCancelledFor(token)) {
                        publishIfCurrent(token, packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                        return@launchPackageOperation
                    }
                    if (!submission.accepted) {
                        val failMsg = submission.message.ifBlank { "Uninstall failed" }
                        publishIfCurrent(token, packageName, InstallPhase.FAILED, 0f, failMsg)
                        notifyUser(failMsg)
                        return@launchPackageOperation
                    }
                    if (submission.usedFallback) {
                        val ctx = applicationContext()
                        if (queryInstalledPackageInfo(ctx, packageName) != null) {
                            val failMsg = "Uninstall failed: package is still installed"
                            publishIfCurrent(token, packageName, InstallPhase.FAILED, 0f, failMsg)
                            notifyUser(failMsg)
                            emitInstallCompletion(
                                packageName,
                                appMetadataFor(packageName),
                                success = false,
                                isUninstall = true,
                                message = failMsg
                            )
                            return@launchPackageOperation
                        }
                        runCatching { InstallSourceTracker.clearVersionHistoryPackage(ctx, packageName) }
                        runCatching { InstallSourceTracker.clearArchiveClassification(ctx, packageName) }
                        InstalledPackageMonitor.refreshPackageSync(ctx, packageName)
                        runCatching { InstalledAppsRepository.refreshInstalledApps(ctx) }
                        clearTransferStateOnUninstall(packageName)
                        emitInstallCompletion(
                            packageName,
                            appMetadataFor(packageName),
                            success = true,
                            isUninstall = true,
                            message = submission.message
                        )
                        return@launchPackageOperation
                    }
                    publishIfCurrent(token, packageName, InstallPhase.INSTALLING, 1f, "Waiting for uninstall result…")
                    awaitSystemResult(packageName, token, 60_000L, isUninstall = true)
                }
            } catch (e: CancellationException) {
                publishIfCurrent(token, packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } catch (e: Throwable) {
                if (isCancelledFor(token)) {
                    publishIfCurrent(token, packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                } else {
                    val errMsg = readableError(e)
                    publishIfCurrent(token, packageName, InstallPhase.FAILED, 0f, errMsg)
                    notifyUser(errMsg)
                }
            }
        }
    }

    /** Launches the installed app; returns false when no launch intent exists. */
    fun open(packageName: String): Boolean = try {
        val context = applicationContext()
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        true
    } catch (_: Throwable) {
        false
    }

    /** Cancels active, queued, or paused transfers for [packageName] (or all transfers when null) and cleans `.part` files off-main. */
    fun cancel(packageName: String? = null) {
        if (packageName.isNullOrBlank()) {
            val allPackages = synchronized(stateLock) {
                (activeJobs.keys + activeTransfers.keys + activeTokens.keys +
                    _pausedDownloads.value.keys + _progressByPackage.value.keys)
                    .filter { it.isNotBlank() }
                    .distinct()
            }
            allPackages.forEach { cancelSinglePackage(it) }
            return
        }
        cancelSinglePackage(packageName)
    }

    private fun cancelSinglePackage(targetPkg: String) {
        bypassedNetworkPackages.remove(targetPkg)
        var hadActive = false
        var activePartPath: String? = null
        synchronized(stateLock) {
            val token = activeTokens[targetPkg]
            val ctrl = token?.let { controls[it] }
            val job = activeJobs.remove(targetPkg)
            val snap = activeTransfers.remove(targetPkg)
            val signal = resultSignals.remove(targetPkg)
            val curState = _progressByPackage.value[targetPkg]
            hadActive = ctrl != null || job != null || snap != null ||
                (curState != null && isActiveTransferPhase(curState.phase))
            activePartPath = snap?.partialFilePath
            ctrl?.paused?.set(false)
            ctrl?.cancelled?.set(true)
            job?.cancel()
            signal?.complete(Unit)
            if (token != null || job != null || snap != null) {
                activeTokens[targetPkg] = generation.incrementAndGet()
            }
        }

        var removedPaused: PausedDownloadState? = null
        _pausedDownloads.update { map ->
            removedPaused = map[targetPkg]
            map - targetPkg
        }
        val extraPartPath = removedPaused?.partialFilePath ?: activePartPath
        scope.launch(Dispatchers.IO) {
            runCatching {
                deletePackagePartialFiles(resolveCacheDir(), targetPkg, extraPartPath)
            }
        }
        runCatching {
            contextOrNull()?.let { DownloadNotificationHelper.cancelActiveDownloadNotification(it, targetPkg) }
        }

        if (hadActive || removedPaused != null || _progressByPackage.value.containsKey(targetPkg)) {
            publish(targetPkg, InstallPhase.CANCELLED, 0f, "Cancelled")
        }
    }

    /**
     * Enqueues every app in [apps] into the multi-download queue (up to 3
     * simultaneous active network downloads, queueing any remainder).
     */
    fun updateAll(
        apps: List<AppInfo>,
        bypassNetworkCheck: Boolean = false,
        forcedSourcesByPackage: Map<String, DownloadSourceId?> = emptyMap()
    ) {
        val distinct = apps.distinctBy { it.packageName }
        if (distinct.isEmpty()) return
        if (!checkNetworkPolicyBeforeStart(distinct, forcedSource = null, isResume = false, bypassNetworkCheck = bypassNetworkCheck)) {
            return
        }
        distinct.forEach { app ->
            recordRecentAppMetadata(app)
            installSmart(
                app = app,
                forcedSource = forcedSourcesByPackage[app.packageName],
                bypassNetworkCheck = true
            )
        }
    }

    /**
     * Called by [InstallResultReceiver] with the system's install/uninstall
     * verdict. Only results for the operation that is still in flight are
     * accepted so late broadcasts cannot corrupt a newer progress state.
     */
    internal fun onInstallResult(
        packageName: String,
        success: Boolean,
        message: String,
        isUninstall: Boolean = false
    ) {
        val current = _progressByPackage.value[packageName]
        val matchesCurrent = current?.phase == InstallPhase.INSTALLING
        val alreadyCancelled = current?.phase == InstallPhase.CANCELLED
        if (success && isUninstall) {
            // Never leave a stale InstallPhase.SUCCESS (green checkmark) in _progressByPackage
            // after an uninstall succeeds.
            clearTransferStateOnUninstall(packageName)
        } else if (!alreadyCancelled && (matchesCurrent || current != null || _progressByPackage.value.isEmpty())) {
            if (current?.phase != InstallPhase.DOWNLOADING) {
                publish(
                    packageName,
                    if (success) InstallPhase.SUCCESS else InstallPhase.FAILED,
                    if (success) 1f else (current?.progress ?: 0f),
                    message
                )
            }
        }
        // Ownership is remembered only for installs. Uninstall deliberately
        // leaves the record intact so the app can show up as CLOUD later.
        if (success && !isUninstall) {
            recordOwnership(packageName)
            val pending = pendingInstallProvenance.remove(packageName)
            scope.launch(Dispatchers.IO) {
                val ctx = contextOrNull() ?: return@launch
                runCatching { InstallSourceTracker.recordStoreManagedPackage(ctx, packageName) }
                if (pending != null) {
                    runCatching { recordInstallProvenance(ctx, packageName, pending, null) }
                    val liveCode = queryInstalledPackageInfo(ctx, packageName)?.let(::versionCodeOf) ?: 0L
                    if (pending.sourceLabel.equals("Google Play", ignoreCase = true) &&
                        pending.versionCode > 0L &&
                        liveCode > 0L &&
                        liveCode < pending.versionCode
                    ) {
                        com.ios27.appstore.data.repository.UpdatesRepository.recordNonAdvancingPlayInstall(packageName, pending.versionCode)
                    }
                }
                runCatching { InstalledPackageMonitor.refreshPackageSync(ctx, packageName) }
                runCatching { InstalledAppsRepository.refreshInstalledApps(ctx) }
            }
        } else if (success) {
            runCatching {
                contextOrNull()?.let { ctx ->
                    InstallSourceTracker.clearVersionHistoryPackage(ctx, packageName)
                    InstallSourceTracker.clearArchiveClassification(ctx, packageName)
                    InstalledPackageMonitor.refreshPackage(ctx, packageName)
                    InstalledAppsRepository.refreshInstalledApps(ctx)
                }
            }
        } else if (!isUninstall) {
            pendingInstallProvenance.remove(packageName)
            maybeEmitSignatureConflictAlert(packageName, appMetadataFor(packageName), message)
            if (!alreadyCancelled && !isSignatureConflictMessage(message) && packageName !in silentAutoUpdatePackages) {
                notifyUser(message.ifBlank { "Installation failed" })
            }
        } else if (!alreadyCancelled) {
            notifyUser(message.ifBlank { "Uninstall failed" })
        }
        emitInstallCompletion(packageName, appMetadataFor(packageName), success, isUninstall, message)
        if (matchesCurrent) {
            resultSignals.remove(packageName)?.complete(Unit)
        }
    }

    /**
     * Adds [packageName] to the persisted set of store-acquired packages and
     * immediately updates [previouslyInstalledPackages].
     */
    internal fun recordOwnership(packageName: String) {
        if (packageName.isBlank()) return
        _previouslyInstalledPackages.update { it + packageName }
        scope.launch(Dispatchers.IO) {
            runCatching {
                recordOwnershipInPrefs(resolveOwnedPrefs(), packageName)
            }
        }
    }

    internal fun recordOwnershipInPrefs(prefs: SharedPreferences, packageName: String) {
        if (packageName.isBlank()) return
        _previouslyInstalledPackages.update { it + packageName }
        synchronized(ownershipLock) {
            val owned = prefs.getStringSet(OWNED_PACKAGES_KEY, emptySet()) ?: emptySet()
            if (packageName !in owned) {
                prefs.edit()
                    .putStringSet(OWNED_PACKAGES_KEY, HashSet(owned).apply { add(packageName) })
                    .apply()
            }
        }
    }

    fun clearFinishedDownloads() {
        _progressByPackage.update { current ->
            current.filterValues { prog ->
                prog.phase != InstallPhase.SUCCESS &&
                    prog.phase != InstallPhase.CANCELLED &&
                    prog.phase != InstallPhase.FAILED
            }
        }
    }

    fun dismissFinishedDownload(packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        _progressByPackage.update { current ->
            val prog = current[pkg]
            if (prog != null &&
                (prog.phase == InstallPhase.SUCCESS ||
                    prog.phase == InstallPhase.CANCELLED ||
                    prog.phase == InstallPhase.FAILED)
            ) {
                current - pkg
            } else {
                current
            }
        }
    }

    /**
     * Clears any stale completed/uninstalling transfer entry for [packageName] when the package
     * is uninstalled, so action buttons revert immediately from `✓` / `OPEN` to `GET` / cloud.
     * Leaves active re-downloads (`DOWNLOADING` / `CONNECTING` / `QUEUED` / `PAUSED`) untouched.
     */
    fun clearTransferStateOnUninstall(packageName: String) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        _progressByPackage.update { current ->
            val prog = current[pkg]
            if (prog != null &&
                prog.phase != InstallPhase.DOWNLOADING &&
                prog.phase != InstallPhase.CONNECTING &&
                prog.phase != InstallPhase.QUEUED &&
                prog.phase != InstallPhase.PAUSED
            ) {
                current - pkg
            } else {
                current
            }
        }
    }

    fun onConcurrencyLimitChanged() {
        synchronized(downloadSlotLock) {
            dispatchNextDownloadWaitersLocked()
        }
    }

    private fun effectiveMaxConcurrentDownloads(): Int {
        if (BatterySaverManager.state.value.shouldLimitConcurrentDownloadsToOne) return 1
        return SettingsRepository.settings.value.maxConcurrentDownloads.coerceIn(1, 5)
    }

    private fun dispatchNextDownloadWaitersLocked() {
        val limit = effectiveMaxConcurrentDownloads()
        while (activeDownloadSlots < limit && fifoDownloadWaiters.isNotEmpty()) {
            val next = fifoDownloadWaiters.removeFirst()
            if (next.complete(Unit)) {
                activeDownloadSlots++
            }
        }
    }

    private suspend inline fun <T> withDownloadSlot(
        packageName: String,
        token: Int,
        progressOnWait: Float = 0f,
        forcedSource: DownloadSourceId? = null,
        crossinline pausedProvider: () -> DownloadPausedException,
        block: () -> T
    ): T {
        if (isCancelledFor(token)) throw CancellationException("Cancelled")
        if (isPausedFor(token)) throw pausedProvider()

        var acquired = false
        var waiter: CompletableDeferred<Unit>? = null
        try {
            val immediate = synchronized(downloadSlotLock) {
                val limit = effectiveMaxConcurrentDownloads()
                if (activeDownloadSlots < limit && fifoDownloadWaiters.isEmpty()) {
                    activeDownloadSlots++
                    true
                } else {
                    val w = CompletableDeferred<Unit>()
                    fifoDownloadWaiters.addLast(w)
                    waiter = w
                    false
                }
            }
            if (immediate) {
                acquired = true
            } else {
                publishIfCurrent(
                    token = token,
                    packageName = packageName,
                    phase = InstallPhase.QUEUED,
                    progress = progressOnWait,
                    message = "Queued…",
                    forcedSource = forcedSource
                )
                try {
                    waiter!!.await()
                    acquired = true
                } catch (t: Throwable) {
                    val stillWaiting = synchronized(downloadSlotLock) {
                        fifoDownloadWaiters.remove(waiter)
                    }
                    if (!stillWaiting && waiter?.isCompleted == true && waiter?.isCancelled == false) {
                        // A slot was already granted to us right as we were cancelled; release it.
                        synchronized(downloadSlotLock) {
                            activeDownloadSlots = (activeDownloadSlots - 1).coerceAtLeast(0)
                            dispatchNextDownloadWaitersLocked()
                        }
                    }
                    throw t
                }
            }
            if (isCancelledFor(token)) throw CancellationException("Cancelled")
            if (isPausedFor(token)) throw pausedProvider()
            return block()
        } finally {
            if (acquired) {
                synchronized(downloadSlotLock) {
                    activeDownloadSlots = (activeDownloadSlots - 1).coerceAtLeast(0)
                    dispatchNextDownloadWaitersLocked()
                }
            }
        }
    }

    private data class PreparedInstallPayload(
        val apks: List<File>,
        val sourceLabel: String
    )

    private suspend fun performDownloadAndInstall(app: AppInfo, token: Int) {
        val staged = mutableListOf<File>()
        try {
            val payload = withDownloadSlot(
                packageName = app.packageName,
                token = token,
                pausedProvider = { DownloadPausedException(0L, 0L, "") }
            ) {
                publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, 0f, "Downloading ${app.name}")
                val file = Downloader.download(
                    context = applicationContext(),
                    url = app.apkUrl ?: throw IOException("No APK URL for ${app.packageName}"),
                    fileName = app.apkName.ifBlank { null },
                    cancelled = { isCancelledFor(token) }
                ) { bytesRead, totalBytes ->
                    val fraction = if (totalBytes > 0) {
                        (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val detail = formatDownloadStatus(fraction, bytesRead, totalBytes)
                    publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, fraction, detail)
                }
                staged.add(file)
                if (isCancelledFor(token)) {
                    publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                    return@withDownloadSlot null
                }
                publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, 1f, "Downloading 100%")
                val apks = RootPackageInstaller.collectApkFiles(applicationContext(), file)
                staged.addAll(apks.filter { it !in staged })
                val sourceLabel = inferSourceLabelFromUrlAndSource(app.apkUrl.orEmpty(), app.source)
                PreparedInstallPayload(apks, sourceLabel)
            } ?: return

            if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                return
            }
            publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 1f, "Installing…")
            performInstall(app, payload.apks, token, payload.sourceLabel)
        } catch (e: CancellationException) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            throw e
        } catch (e: Throwable) {
            if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } else {
                val errMsg = readableError(e)
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, errMsg)
                notifyUser(errMsg)
            }
        } finally {
            cleanupFinishedTransfer(app.packageName, resolveCacheDir(), staged, token = token)
        }
    }

    private suspend fun performBundleInstall(app: AppInfo, apkUris: List<Uri>, token: Int) {
        val staged = mutableListOf<File>()
        try {
            publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 0f, "Preparing ${app.name}")
            apkUris.forEachIndexed { index, uri ->
                if (isCancelledFor(token)) throw CancellationException("Cancelled")
                staged.add(copyUriToCache(applicationContext(), uri, index, token))
            }
            val apks = if (staged.size == 1) {
                RootPackageInstaller.collectApkFiles(applicationContext(), staged[0])
            } else {
                staged.toList()
            }
            staged.addAll(apks.filter { it !in staged })
            val sourceLabel = inferSourceLabelFromUrlAndSource("", app.source, fallback = "Local Bundle")
            performInstall(app, apks, token, sourceLabel)
        } catch (e: CancellationException) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            throw e
        } catch (e: Throwable) {
            if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } else {
                val errMsg = readableError(e)
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, errMsg)
                notifyUser(errMsg)
            }
        } finally {
            cleanupFinishedTransfer(app.packageName, resolveCacheDir(), staged, token = token)
        }
    }

    /**
     * Shared download+install pipeline for the Play entry points. [files] == null
     * means "resolve the delivery yourself"; a non-null list skips resolution and
     * downloads only (used by [installPlayBundle]).
     */
    private suspend fun performPlayInstall(app: AppInfo, files: List<FileData>?, token: Int) {
        val staged = mutableListOf<File>()
        try {
            val localFiles = withDownloadSlot(
                packageName = app.packageName,
                token = token,
                pausedProvider = { DownloadPausedException(0L, 0L, "") }
            ) {
                publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, 0f, "Resolving Google Play…")
                val result = if (files == null) {
                    PlayDownloader.downloadFromPlay(
                        context = applicationContext(),
                        packageName = app.packageName,
                        versionCode = app.versionCode,
                        offerType = PlaySource.OFFER_TYPE_NORMAL,
                        cancelled = { isCancelledFor(token) },
                        onProgress = { fraction, downloaded, total ->
                            publishPlayDownload(token, app.packageName, fraction, downloaded, total)
                        }
                    )
                } else {
                    val downloaded = PlayDownloader.downloadFiles(
                        context = applicationContext(),
                        files = files,
                        cacheKey = app.packageName,
                        cancelled = { isCancelledFor(token) },
                        onProgress = { fraction, downloadedBytes, total ->
                            publishPlayDownload(token, app.packageName, fraction, downloadedBytes, total)
                        }
                    )
                    PlayDownloader.DownloadResult(files, downloaded)
                }

                if (isCancelledFor(token)) {
                    publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                    return@withDownloadSlot null
                }
                staged.addAll(result.localFiles)
                if (result.localFiles.isEmpty()) {
                    val errMsg = "No install files returned"
                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, errMsg)
                    notifyUser(errMsg)
                    return@withDownloadSlot null
                }
                publishIfCurrent(
                    token,
                    app.packageName,
                    InstallPhase.DOWNLOADING,
                    1f,
                    "Download complete (${result.localFiles.size} files)"
                )
                // OBB expansion files must be in place before the native install
                // confirmation, otherwise the game launches with only its splits
                // and reports "you may not have purchased this app".
                placeObbs(app, result.files, token)
                if (isCancelledFor(token)) {
                    publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                    return@withDownloadSlot null
                }
                result.localFiles
            } ?: return

            publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 1f, "Installing…")
            performInstall(app, localFiles, token, "Google Play")
        } catch (e: CancellationException) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            throw e
        } catch (e: Throwable) {
            if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } else {
                val triggeredGeoAlert = maybeTriggerGeoBlockAlert(app, e)
                val errMsg = playErrorMessage(e)
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, errMsg)
                if (!triggeredGeoAlert) {
                    notifyUser(errMsg)
                }
            }
        } finally {
            cleanupFinishedTransfer(app.packageName, resolveCacheDir(), staged, token = token)
        }
    }

    /**
     * Resolves via the multi-tier [ApkDownloadRepository], streams the real bytes
     * with pause/resume `.part` support, validates integrity, then commits everything
     * in a single [RootPackageInstaller.install] session (serialized via [installMutex]).
     */
    private class IncompatibleAbiFallbackException(val formattedMessage: String) : Exception(formattedMessage)

    private suspend fun performSmartInstall(
        app: AppInfo,
        forcedSource: DownloadSourceId?,
        token: Int
    ) {
        val cacheDir = resolveCacheDir()
        val staged = mutableListOf<File>()
        var wasPaused = false
        try {
            val payload = withDownloadSlot(
                packageName = app.packageName,
                token = token,
                forcedSource = forcedSource,
                pausedProvider = { pauseExceptionFromSnapshot(app.packageName, token) }
            ) {
                publishIfCurrent(
                    token,
                    app.packageName,
                    InstallPhase.CONNECTING,
                    0f,
                    "Resolving ${app.name}…",
                    forcedSource = forcedSource
                )
                when (val target = resolveAppDownload(app, forcedSource)) {
                    is ResolvedDownload.PlayFiles -> {
                        if (isCancelledFor(token)) throw CancellationException("Cancelled")
                        if (isPausedFor(token)) {
                            throw pauseExceptionFromSnapshot(app.packageName, token)
                        }
                        downloadPlayFilesToStage(app, target.files, forcedSource, token, cacheDir, staged)
                    }

                    is ResolvedDownload.DirectApk -> {
                        if (isCancelledFor(token)) throw CancellationException("Cancelled")
                        updateActiveTransferDirectMetadata(token, app.packageName, target)
                        if (isPausedFor(token)) {
                            val pkgDir = resumableDirForPackage(cacheDir, app.packageName)
                            val defaultPart = File(
                                pkgDir,
                                "${safeDirectFileName(target.fileName, app.packageName, 0)}.part"
                            )
                            throw DownloadPausedException(0L, target.sizeBytes, defaultPart.absolutePath)
                        }
                        val canFallbackToPlayOnAbiMismatch =
                            forcedSource != DownloadSourceId.GOOGLE_PLAY &&
                                app.source != "fdroid_repo:version_history" &&
                                !app.source.startsWith("fdroid_repo:", ignoreCase = true) &&
                                !app.source.startsWith("github_releases:", ignoreCase = true)
                        try {
                            downloadDirectApkToStage(
                                app = app,
                                target = target,
                                forcedSource = forcedSource,
                                token = token,
                                cacheDir = cacheDir,
                                staged = staged,
                                allowAbiFallback = canFallbackToPlayOnAbiMismatch
                            )
                        } catch (abiEx: IncompatibleAbiFallbackException) {
                            logW(TAG, "ABI mismatch from mirror for ${app.packageName}; retrying via Google Play")
                            staged.forEach { runCatching { it.delete() } }
                            staged.clear()
                            publishIfCurrent(token, app.packageName, InstallPhase.CONNECTING, 0f, "Retrying via Google Play…")
                            val playFallback = resolveAppDownload(
                                app = app.copy(apkUrl = null),
                                forcedSource = DownloadSourceId.GOOGLE_PLAY
                            )
                            if (playFallback is ResolvedDownload.PlayFiles && !isCancelledFor(token)) {
                                downloadPlayFilesToStage(
                                    app = app,
                                    files = playFallback.files,
                                    forcedSource = DownloadSourceId.GOOGLE_PLAY,
                                    token = token,
                                    cacheDir = cacheDir,
                                    staged = staged
                                )
                            } else {
                                if (!isCancelledFor(token)) {
                                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, abiEx.formattedMessage)
                                    notifyUser(abiEx.formattedMessage)
                                }
                                null
                            }
                        }
                    }

                    is ResolvedDownload.PaidOnPlay -> {
                        if (!isCancelledFor(token)) {
                            publishIfCurrent(token, app.packageName, InstallPhase.IDLE, 0f, "")
                            notifyUser("Opening Google Play to purchase ${app.name} (${target.price})")
                            openPlayStoreListing(applicationContext(), app.packageName)
                        }
                        null
                    }

                    is ResolvedDownload.Unavailable -> {
                        if (!isCancelledFor(token)) {
                            val handledByUnavailableSheet = maybeEmitGlobalUnavailableSheet(app, target.reason)
                            if (!handledByUnavailableSheet) {
                                maybeTriggerGeoBlockAlertFromReason(app, target.reason)
                            }
                            publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, target.reason)
                            if (!handledByUnavailableSheet) {
                                notifyUser(target.reason)
                            }
                        }
                        null
                    }
                }
            }
            if (payload != null) {
                performInstallOrTest(app, payload.apks, token, payload.sourceLabel)
            }
        } catch (pausedEx: DownloadPausedException) {
            wasPaused = true
            handlePauseTransition(app, forcedSource, token, pausedEx)
        } catch (e: CancellationException) {
            if (isPausedFor(token) && !isCancelledFor(token)) {
                wasPaused = true
                handlePauseTransition(app, forcedSource, token, null)
            } else {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                throw e
            }
        } catch (e: Throwable) {
            if (isPausedFor(token) && !isCancelledFor(token)) {
                wasPaused = true
                handlePauseTransition(app, forcedSource, token, null)
            } else if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } else {
                val message = playErrorMessage(e)
                val handledByUnavailableSheet = maybeEmitGlobalUnavailableSheet(app, message)
                if (!handledByUnavailableSheet) {
                    maybeTriggerGeoBlockAlert(app, e)
                }
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, message)
                if (!handledByUnavailableSheet) {
                    notifyUser(message)
                }
            }
        } finally {
            if (!wasPaused) {
                cleanupFinishedTransfer(app.packageName, cacheDir, staged, token = token)
            }
        }
    }

    private suspend fun performResume(
        app: AppInfo,
        pausedState: PausedDownloadState,
        effectiveForcedSource: DownloadSourceId?,
        token: Int
    ) {
        val cacheDir = resolveCacheDir()
        val staged = mutableListOf<File>()
        var wasPaused = false
        try {
            val payload = withDownloadSlot(
                packageName = app.packageName,
                token = token,
                progressOnWait = pausedState.progress.coerceIn(0f, 1f),
                forcedSource = effectiveForcedSource,
                pausedProvider = {
                    DownloadPausedException(
                        pausedState.bytesDownloaded,
                        pausedState.totalBytes,
                        pausedState.partialFilePath
                    )
                }
            ) {
                publishIfCurrent(
                    token = token,
                    packageName = app.packageName,
                    phase = InstallPhase.CONNECTING,
                    progress = pausedState.progress.coerceIn(0f, 1f),
                    message = "Resuming…",
                    bytesDownloaded = pausedState.bytesDownloaded,
                    totalBytes = pausedState.totalBytes,
                    partialFilePath = pausedState.partialFilePath.takeIf { it.isNotBlank() },
                    forcedSource = effectiveForcedSource
                )
                if (!pausedState.directUrl.isNullOrBlank() && pausedState.partialFilePath.isNotBlank()) {
                    val initialDirect = ResolvedDownload.DirectApk(
                        url = pausedState.directUrl,
                        fileName = pausedState.directFileName ?: "${app.packageName}.apk",
                        sizeBytes = pausedState.totalBytes,
                        extraUrls = pausedState.directExtraUrls,
                        sourcePlatform = pausedState.sourcePlatform
                            ?: effectiveForcedSource?.displayName
                            ?: "Mirror",
                        displayName = app.name
                    )
                    try {
                        return@withDownloadSlot downloadDirectApkToStage(
                            app = app,
                            target = initialDirect,
                            forcedSource = effectiveForcedSource,
                            token = token,
                            cacheDir = cacheDir,
                            staged = staged,
                            existingPartFile = File(pausedState.partialFilePath),
                            preservePartOnStatusCodes = setOf(403, 410)
                        )
                    } catch (httpEx: HttpStatusException) {
                        if (httpEx.code !in setOf(403, 410, 416)) {
                            throw httpEx
                        }
                        logW(
                            TAG,
                            "Resume HTTP ${httpEx.code} for pkg=${app.packageName}; re-fetching fresh URL"
                        )
                        if (httpEx.code == 416) {
                            runCatching { File(pausedState.partialFilePath).delete() }
                        }
                        publishIfCurrent(
                            token,
                            app.packageName,
                            InstallPhase.CONNECTING,
                            pausedState.progress.coerceIn(0f, 1f),
                            "Refreshing download link…",
                            bytesDownloaded = pausedState.bytesDownloaded,
                            totalBytes = pausedState.totalBytes,
                            partialFilePath = pausedState.partialFilePath,
                            forcedSource = effectiveForcedSource
                        )
                        return@withDownloadSlot when (val fresh = resolveAppDownload(app, effectiveForcedSource)) {
                            is ResolvedDownload.DirectApk -> {
                                updateActiveTransferDirectMetadata(token, app.packageName, fresh)
                                if (isPausedFor(token)) {
                                    throw pauseExceptionFromSnapshot(app.packageName, token)
                                }
                                val reusePart = if (
                                    httpEx.code != 416 &&
                                    fresh.extraUrls.size == pausedState.directExtraUrls.size
                                ) {
                                    File(pausedState.partialFilePath)
                                } else {
                                    deletePackagePartialFiles(cacheDir, app.packageName, pausedState.partialFilePath)
                                    null
                                }
                                downloadDirectApkToStage(
                                    app = app,
                                    target = fresh,
                                    forcedSource = effectiveForcedSource,
                                    token = token,
                                    cacheDir = cacheDir,
                                    staged = staged,
                                    existingPartFile = reusePart
                                )
                            }
                            is ResolvedDownload.PlayFiles -> {
                                deletePackagePartialFiles(cacheDir, app.packageName, pausedState.partialFilePath)
                                if (isPausedFor(token)) {
                                    throw pauseExceptionFromSnapshot(app.packageName, token)
                                }
                                downloadPlayFilesToStage(
                                    app,
                                    fresh.files,
                                    effectiveForcedSource,
                                    token,
                                    cacheDir,
                                    staged
                                )
                            }
                            is ResolvedDownload.PaidOnPlay -> {
                                deletePackagePartialFiles(cacheDir, app.packageName, pausedState.partialFilePath)
                                if (!isCancelledFor(token)) {
                                    publishIfCurrent(token, app.packageName, InstallPhase.IDLE, 0f, "")
                                    notifyUser("Opening Google Play to purchase ${app.name} (${fresh.price})")
                                    openPlayStoreListing(applicationContext(), app.packageName)
                                }
                                null
                            }
                            is ResolvedDownload.Unavailable -> {
                                deletePackagePartialFiles(cacheDir, app.packageName, pausedState.partialFilePath)
                                if (!isCancelledFor(token)) {
                                    maybeTriggerGeoBlockAlertFromReason(app, fresh.reason)
                                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, fresh.reason)
                                    notifyUser(fresh.reason)
                                }
                                null
                            }
                        }
                    }
                }

                // Play or CONNECTING-paused fallback: re-resolve and resume `.part` files.
                when (val fresh = resolveAppDownload(app, effectiveForcedSource)) {
                    is ResolvedDownload.PlayFiles -> {
                        if (isCancelledFor(token)) throw CancellationException("Cancelled")
                        if (isPausedFor(token)) {
                            throw pauseExceptionFromSnapshot(app.packageName, token)
                        }
                        downloadPlayFilesToStage(app, fresh.files, effectiveForcedSource, token, cacheDir, staged)
                    }
                    is ResolvedDownload.DirectApk -> {
                        if (isCancelledFor(token)) throw CancellationException("Cancelled")
                        updateActiveTransferDirectMetadata(token, app.packageName, fresh)
                        if (isPausedFor(token)) {
                            throw pauseExceptionFromSnapshot(app.packageName, token)
                        }
                        downloadDirectApkToStage(
                            app = app,
                            target = fresh,
                            forcedSource = effectiveForcedSource,
                            token = token,
                            cacheDir = cacheDir,
                            staged = staged
                        )
                    }
                    is ResolvedDownload.PaidOnPlay -> {
                        if (!isCancelledFor(token)) {
                            publishIfCurrent(token, app.packageName, InstallPhase.IDLE, 0f, "")
                            notifyUser("Opening Google Play to purchase ${app.name} (${fresh.price})")
                            openPlayStoreListing(applicationContext(), app.packageName)
                        }
                        null
                    }
                    is ResolvedDownload.Unavailable -> {
                        if (!isCancelledFor(token)) {
                            maybeTriggerGeoBlockAlertFromReason(app, fresh.reason)
                            publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, fresh.reason)
                            notifyUser(fresh.reason)
                        }
                        null
                    }
                }
            }
            if (payload != null) {
                performInstallOrTest(app, payload.apks, token, payload.sourceLabel)
            }
        } catch (pausedEx: DownloadPausedException) {
            wasPaused = true
            handlePauseTransition(app, effectiveForcedSource, token, pausedEx)
        } catch (e: CancellationException) {
            if (isPausedFor(token) && !isCancelledFor(token)) {
                wasPaused = true
                handlePauseTransition(app, effectiveForcedSource, token, null)
            } else {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                throw e
            }
        } catch (e: Throwable) {
            if (isPausedFor(token) && !isCancelledFor(token)) {
                wasPaused = true
                handlePauseTransition(app, effectiveForcedSource, token, null)
            } else if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            } else {
                val message = playErrorMessage(e)
                val handledByUnavailableSheet = maybeEmitGlobalUnavailableSheet(app, message)
                if (!handledByUnavailableSheet) {
                    maybeTriggerGeoBlockAlert(app, e)
                }
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, message)
                if (!handledByUnavailableSheet) {
                    notifyUser(message)
                }
            }
        } finally {
            if (!wasPaused) {
                cleanupFinishedTransfer(app.packageName, cacheDir, staged, pausedState.partialFilePath, token)
            }
        }
    }

    private suspend fun resolveAppDownload(
        app: AppInfo,
        forcedSource: DownloadSourceId?
    ): ResolvedDownload {
        val preResolvedUrl = app.apkUrl?.trim().orEmpty()
        if (app.source == "fdroid_repo:version_history" && preResolvedUrl.startsWith("http", ignoreCase = true)) {
            val platform = forcedSource?.displayName
                ?: inferSourceLabelFromUrlAndSource(preResolvedUrl, app.source)
            return ResolvedDownload.DirectApk(
                url = preResolvedUrl,
                fileName = app.apkName.ifBlank { "${app.packageName}.apk" },
                sizeBytes = app.sizeBytes.coerceAtLeast(0L),
                sourcePlatform = platform,
                displayName = app.name
            )
        }
        val cfg = testResolverConfigOverride
        val resolver = testResolverOverride
            ?: if (cfg != null) ApkDownloadRepository.forTesting() else downloadResolver(applicationContext())
        return if (cfg != null) {
            resolver.resolveWithConfig(app, forcedSource, cfg)
        } else {
            resolver.resolve(app, forcedSource)
        }
    }

    private fun pauseExceptionFromSnapshot(packageName: String, token: Int): DownloadPausedException {
        val snap = activeTransfers[packageName]?.takeIf { it.token == token }
        return DownloadPausedException(
            bytesDownloaded = snap?.bytesDownloaded ?: 0L,
            totalBytes = snap?.totalBytes ?: 0L,
            partialFilePath = snap?.partialFilePath.orEmpty()
        )
    }

    private suspend fun downloadPlayFilesToStage(
        app: AppInfo,
        files: List<FileData>,
        forcedSource: DownloadSourceId?,
        token: Int,
        cacheDir: File,
        staged: MutableList<File>
    ): PreparedInstallPayload? {
        val playDir = playDownloadsDirForPackage(cacheDir, app.packageName)
        val localFiles = PlayDownloader.downloadFilesToDir(
            dir = playDir,
            files = files,
            cacheKey = app.packageName,
            cancelled = { isCancelledFor(token) },
            paused = { isPausedFor(token) },
            onProgress = { fraction, downloaded, total ->
                val activePath = playDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".part") }
                    ?.absolutePath
                updateActiveTransferProgress(token, app.packageName, fraction, downloaded, total, activePath)
                publishPlayDownload(token, app.packageName, fraction, downloaded, total, activePath, forcedSource)
            }
        )
        if (isCancelledFor(token)) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            return null
        }
        staged.addAll(localFiles)
        publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, 1f, "Downloading 100%")
        placeObbs(app, files, token)
        if (isCancelledFor(token)) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            return null
        }
        val isPaidOwned = app.isOwnedPaidApp ||
            (app.packageName in PurchasesRepository.ownedPackages.value &&
                (!app.isFree || app.rawPriceMicros > 0L))
        if (isPaidOwned) {
            val recordedVc = files.firstOrNull { !it.isObb && it.versionCode > 0L }?.versionCode
                ?: app.versionCode
            if (recordedVc > 0L) {
                val recordedSize = files.filter { !it.isObb }.sumOf { it.sizeBytes }.takeIf { it > 0L }
                    ?: app.sizeBytes.takeIf { it > 0L }
                PurchasedVersionHistoryStore.recordVersion(
                    context = applicationContext(),
                    packageName = app.packageName,
                    versionCode = recordedVc,
                    versionName = app.versionName.ifBlank { recordedVc.toString() },
                    releaseDateMillis = app.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    sizeBytes = recordedSize
                )
            }
        }
        publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 1f, "Installing…")
        return PreparedInstallPayload(localFiles, "Google Play")
    }

    private suspend fun downloadDirectApkToStage(
        app: AppInfo,
        target: ResolvedDownload.DirectApk,
        forcedSource: DownloadSourceId?,
        token: Int,
        cacheDir: File,
        staged: MutableList<File>,
        existingPartFile: File? = null,
        preservePartOnStatusCodes: Set<Int> = emptySet(),
        allowAbiFallback: Boolean = false
    ): PreparedInstallPayload? {
        val pkgDir = resumableDirForPackage(cacheDir, app.packageName)
        val urls = listOf(target.url) + target.extraUrls
        val completedDownloads = mutableListOf<File>()
        val apks = mutableListOf<File>()

        urls.forEachIndexed { index, url ->
            if (isCancelledFor(token)) throw CancellationException("Cancelled")
            val partFile: File
            val finalFile: File
            if (index == 0 && existingPartFile != null) {
                partFile = existingPartFile
                val baseName = existingPartFile.name.removeSuffix(".part")
                    .ifBlank { safeDirectFileName(target.fileName, app.packageName, 0) }
                finalFile = File(existingPartFile.parentFile ?: pkgDir, baseName)
            } else {
                val rawName = if (index == 0) target.fileName else "${app.packageName}_split_$index.apk"
                val safeName = safeDirectFileName(rawName, app.packageName, index)
                finalFile = File(pkgDir, safeName)
                partFile = File(pkgDir, "$safeName.part")
            }

            val completedBytesBefore = completedDownloads.sumOf { if (it.exists()) it.length() else 0L }
            val downloadedFile = if (finalFile.exists() && finalFile.length() > 0L) {
                finalFile
            } else {
                try {
                    Downloader.downloadResumableInternal(
                        partFile = partFile,
                        finalFile = finalFile,
                        url = url,
                        resumeFromBytes = if (partFile.exists()) partFile.length() else 0L,
                        paused = { isPausedFor(token) },
                        cancelled = { isCancelledFor(token) },
                        preservePartOnStatusCodes = preservePartOnStatusCodes
                    ) { bytesRead, totalBytes ->
                        val fileFraction = if (totalBytes > 0L) {
                            (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val fraction = if (urls.size == 1) {
                            fileFraction
                        } else {
                            ((index + fileFraction) / urls.size).coerceIn(0f, 1f)
                        }
                        val aggDownloaded = completedBytesBefore + bytesRead
                        val aggTotal = if (urls.size == 1) {
                            totalBytes
                        } else if (totalBytes > 0L) {
                            completedBytesBefore + totalBytes
                        } else {
                            target.sizeBytes.coerceAtLeast(0L)
                        }
                        updateActiveTransferProgress(
                            token = token,
                            packageName = app.packageName,
                            fraction = fraction,
                            downloaded = aggDownloaded,
                            total = aggTotal,
                            partialPath = partFile.absolutePath
                        )
                        val detail = formatDownloadStatus(fraction, aggDownloaded, aggTotal)
                        publishIfCurrent(
                            token = token,
                            packageName = app.packageName,
                            phase = InstallPhase.DOWNLOADING,
                            progress = fraction,
                            message = detail,
                            bytesDownloaded = aggDownloaded,
                            totalBytes = aggTotal,
                            partialFilePath = partFile.absolutePath,
                            forcedSource = forcedSource
                        )
                    }
                } catch (pausedEx: DownloadPausedException) {
                    val totalDisk = completedBytesBefore +
                        (if (partFile.exists()) partFile.length() else pausedEx.bytesDownloaded.coerceAtLeast(0L))
                    val overallTotal = maxOf(pausedEx.totalBytes, target.sizeBytes, totalDisk)
                    throw DownloadPausedException(
                        bytesDownloaded = totalDisk,
                        totalBytes = overallTotal,
                        partialFilePath = partFile.absolutePath
                    )
                }
            }
            if (testIntegrityCheckerOverride == null && !ApkDownloadRepository.hasZipApkMagicHeader(downloadedFile)) {
                runCatching { downloadedFile.delete() }
                runCatching { partFile.delete() }
                val msg = "Downloaded file is not a valid APK/ZIP archive"
                logE(TAG, "$msg url=$url")
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, msg)
                notifyUser(msg)
                return null
            }
            completedDownloads.add(downloadedFile)
            staged.add(downloadedFile)
            apks.addAll(RootPackageInstaller.collectApkFilesInto(cacheDir, downloadedFile))
        }
        staged.addAll(apks.filterNot { it in staged })

        if (isCancelledFor(token)) {
            publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
            return null
        }

        val base = apks.firstOrNull() ?: run {
            val errMsg = "No APK extracted"
            publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, errMsg)
            notifyUser(errMsg)
            return null
        }
        if (testIntegrityCheckerOverride == null) {
            val compat = ApkCompatibilityValidator.validateBeforeInstall(applicationContext(), apks)
            if (compat !is ApkCompatibilityResult.Compatible) {
                val msg = ApkCompatibilityValidator.formatErrorMessage(applicationContext(), compat)
                logE(TAG, "compatibility check failed pkg=${app.packageName}: $msg")
                if (allowAbiFallback && compat is ApkCompatibilityResult.IncompatibleAbi) {
                    throw IncompatibleAbiFallbackException(msg)
                }
                publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, msg)
                notifyUser(msg)
                return null
            }
        }
        val (verified, errorMessage) = verifyDirectApkIntegrity(app, target, base)
        if (!verified) {
            val msg = errorMessage ?: "Integrity check failed"
            logE(TAG, msg)
            publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, msg)
            notifyUser(msg)
            return null
        }
        publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 1f, "Verified — installing…")
        return PreparedInstallPayload(apks, resolveDirectSourceLabel(target))
    }

    private suspend fun verifyDirectApkIntegrity(
        app: AppInfo,
        target: ResolvedDownload.DirectApk,
        base: File
    ): Pair<Boolean, String?> {
        testIntegrityCheckerOverride?.let { override ->
            return if (override(app, base)) {
                true to null
            } else {
                false to "Integrity check failed: rejected by test checker"
            }
        }
        val appCtx = applicationContext()
        var effectivePkg = app.packageName
        if (app.source.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, true)) {
            val slug = app.source.substringAfter(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX)
            val realPkg = runCatching {
                @Suppress("DEPRECATION")
                appCtx.packageManager.getPackageArchiveInfo(base.absolutePath, 0)?.packageName
            }.getOrNull()?.trim()
            if (!realPkg.isNullOrBlank()) {
                effectivePkg = realPkg
                com.ios27.appstore.data.repos.GitHubReleasesRepository.linkPackageName(appCtx, slug, realPkg)
            }
        }
        if (app.source.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, true)) {
            val versions = runCatching {
                com.ios27.appstore.data.repos.FdroidRepositoryManager.getVersionHistory(appCtx, effectivePkg)
            }.getOrDefault(emptyList())
            val expectedSha = versions.firstOrNull { it.second.apkUrl == target.url }?.second?.sha256
                ?: runCatching {
                    com.ios27.appstore.data.repos.FdroidRepositoryManager.findPreferredApp(appCtx, effectivePkg)?.first?.latestSha256
                }.getOrNull()
            if (!expectedSha.isNullOrBlank() &&
                !com.ios27.appstore.data.repos.FdroidRepositoryManager.verifySha256(base, expectedSha)
            ) {
                return false to "SHA-256 verification failed for F-Droid package"
            }
        }
        val candidate = CandidatePackage(
            packageName = effectivePkg,
            displayName = target.displayName.ifBlank { app.name },
            version = app.versionName,
            versionCode = app.versionCode,
            sourcePlatform = sourcePlatformFromLabel(target.sourcePlatform),
            downloadUrl = target.url,
            splitUrls = target.extraUrls
        )
        val isDowngradeAllowed = app.packageName in pendingDowngradePackages
        val isFromVersionHistory = synchronized(stateLock) {
            activeTransfers[app.packageName]?.fromVersionHistory == true
        } || app.source == "fdroid_repo:version_history"
        val installedVersionCode = if (isDowngradeAllowed || isFromVersionHistory) {
            0L
        } else {
            queryInstalledPackageInfo(appCtx, effectivePkg)?.let(::versionCodeOf) ?: 0L
        }
        val verdict = ApkIntegrityGate(appCtx).inspect(
            candidate = candidate,
            file = base,
            minExpectedVersionCode = installedVersionCode
        )
        if (!verdict.resolved.verifiedClean) {
            val reason = verdict.resolved.rejectionReason?.name ?: "REJECTED"
            return false to "Integrity check failed: $reason — ${verdict.resolved.detail}"
        }
        logD(
            TAG,
            "integrity OK pkg=${app.packageName} platform=${target.sourcePlatform} " +
                "sha256=${verdict.sha256.take(16)}… dex=${verdict.dexFilesScanned}"
        )
        return true to null
    }

    private suspend fun performInstallOrTest(
        app: AppInfo,
        apks: List<File>,
        token: Int,
        sourceLabel: String
    ) {
        synchronized(stateLock) {
            val cur = activeTransfers[app.packageName]
            if (cur?.token == token) {
                activeTransfers.remove(app.packageName)
            }
        }
        _pausedDownloads.update { it - app.packageName }
        val normalizedSource = InstallSourceTracker.normalizeSourceLabel(sourceLabel)
        val installerOverride = testInstallerOverride
        if (installerOverride != null) {
            installMutex.withLock {
                if (isCancelledFor(token)) {
                    publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                    return
                }
                val fromHistory = pendingVersionHistoryPackages.remove(app.packageName) ?: false
                val isArchivedSource = com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(app.source)
                val isDelistedArchive = isArchivedSource && app.metadataSource.equals("archive-delisted", ignoreCase = true)
                val isRegionalArchive = isArchivedSource && !isDelistedArchive
                val pending = PendingProvenance(
                    sourceLabel = normalizedSource,
                    versionName = app.versionName,
                    versionCode = app.versionCode,
                    fromVersionHistory = if (isDelistedArchive) false else fromHistory,
                    isArchivedDelisted = isDelistedArchive,
                    isRegionalApp = isRegionalArchive
                )
                pendingInstallProvenance[app.packageName] = pending
                publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 0f, "Installing…")
                val (accepted, message) = installerOverride(app, apks)
                pendingInstallProvenance.remove(app.packageName)
                if (accepted) {
                    lastResolvedSourceForTest = app.packageName to normalizedSource
                    explicitContext?.let { ctx ->
                        runCatching {
                            recordInstallProvenance(ctx, app.packageName, pending, app)
                            InstalledAppsRepository.refreshInstalledApps(ctx)
                        }
                    }
                    recordOwnership(app.packageName)
                    publishIfCurrent(token, app.packageName, InstallPhase.SUCCESS, 1f, message)
                    emitInstallCompletion(app.packageName, app, true, false, message)
                } else {
                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, message)
                    emitInstallCompletion(app.packageName, app, false, false, message)
                }
            }
            return
        }
        performInstall(app, apks, token, normalizedSource)
    }

    private fun handlePauseTransition(
        app: AppInfo,
        forcedSource: DownloadSourceId?,
        token: Int,
        pausedException: DownloadPausedException?,
        directTarget: ResolvedDownload.DirectApk? = null
    ) {
        if (!isCurrentFor(app.packageName, token) || isCancelledFor(token)) return
        val snap = activeTransfers[app.packageName]?.takeIf { it.token == token }
        val bytes = pausedException?.bytesDownloaded ?: snap?.bytesDownloaded ?: 0L
        val total = maxOf(pausedException?.totalBytes ?: 0L, snap?.totalBytes ?: 0L, 0L)
        val partPath = pausedException?.partialFilePath
            ?.takeIf { it.isNotBlank() }
            ?: snap?.partialFilePath.orEmpty()
        val fraction = if (total > 0L) {
            (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        } else {
            (snap?.progress ?: 0f).coerceIn(0f, 1f)
        }
        val state = PausedDownloadState(
            packageName = app.packageName,
            app = app,
            progress = fraction,
            partialFilePath = partPath,
            bytesDownloaded = bytes.coerceAtLeast(0L),
            totalBytes = total,
            forcedSource = forcedSource ?: snap?.forcedSource,
            directUrl = directTarget?.url ?: snap?.directUrl,
            directExtraUrls = directTarget?.extraUrls ?: snap?.directExtraUrls.orEmpty(),
            directFileName = directTarget?.fileName ?: snap?.directFileName,
            sourcePlatform = directTarget?.sourcePlatform ?: snap?.sourcePlatform
        )
        _pausedDownloads.update { it + (app.packageName to state) }
        publishIfCurrent(
            token = token,
            packageName = app.packageName,
            phase = InstallPhase.PAUSED,
            progress = fraction,
            message = "Paused",
            bytesDownloaded = state.bytesDownloaded,
            totalBytes = state.totalBytes,
            partialFilePath = state.partialFilePath.takeIf { it.isNotBlank() },
            forcedSource = state.forcedSource
        )
    }

    private fun cleanupFinishedTransfer(
        packageName: String,
        cacheDir: File,
        staged: List<File>,
        extraPartPath: String? = null,
        token: Int = -1
    ) {
        var ownsActiveSnapshot = false
        var noActiveReplacement = false
        synchronized(stateLock) {
            val currentTransfer = activeTransfers[packageName]
            ownsActiveSnapshot = token < 0 || currentTransfer?.token == token
            if (ownsActiveSnapshot && currentTransfer != null) {
                activeTransfers.remove(packageName, currentTransfer)
            }
            noActiveReplacement = activeTransfers[packageName] == null &&
                (activeTokens[packageName] == null || activeTokens[packageName] == token)
        }
        val isCurrentToken = activeTokens[packageName] == token
        val canCleanPackageFiles = token < 0 ||
            isCurrentToken ||
            ownsActiveSnapshot ||
            (isCancelledFor(token) && noActiveReplacement)
        val phase = currentProgressFor(packageName)?.phase
        val shouldDeleteApks = SettingsRepository.settings.value.autoDeleteApksAfterInstall ||
            phase == InstallPhase.FAILED ||
            phase == InstallPhase.CANCELLED
        if (shouldDeleteApks) {
            RootPackageInstaller.cleanup(staged)
        }
        if (canCleanPackageFiles) {
            bypassedNetworkPackages.remove(packageName)
            _pausedDownloads.update { it - packageName }
            deletePackagePartialFiles(cacheDir, packageName, extraPartPath)
        }
    }

    private fun deletePackagePartialFiles(
        cacheDir: File,
        packageName: String,
        extraPath: String?
    ) {
        extraPath?.takeIf { it.isNotBlank() }?.let { path ->
            runCatching { File(path).let { if (it.exists()) it.delete() } }
        }
        runCatching {
            val resumableDir = resumableDirForPackage(cacheDir, packageName)
            if (resumableDir.exists()) resumableDir.deleteRecursively()
        }
        runCatching {
            val playDir = playDownloadsDirForPackage(cacheDir, packageName)
            if (playDir.exists()) {
                playDir.listFiles()?.forEach { f ->
                    if (f.name.endsWith(".part")) f.delete()
                }
                if (playDir.listFiles()?.isEmpty() == true) playDir.delete()
            }
        }
    }

    private fun resumableDirForPackage(cacheDir: File, packageName: String): File =
        File(File(cacheDir, "installer_resumable"), sanitizePkg(packageName))

    private fun playDownloadsDirForPackage(cacheDir: File, packageName: String): File =
        File(File(cacheDir, "play_downloads"), sanitizePkg(packageName))

    private fun safeDirectFileName(raw: String, packageName: String, index: Int): String {
        val ext = when {
            raw.endsWith(".xapk", true) -> ".xapk"
            raw.endsWith(".apkm", true) -> ".apkm"
            raw.endsWith(".apks", true) -> ".apks"
            raw.endsWith(".zip", true) -> ".zip"
            else -> ".apk"
        }
        val stem = raw.substringBeforeLast('.', raw).let(::sanitizePkg)
            .ifBlank { "${sanitizePkg(packageName)}_$index" }
        return "${stem.take(64)}$ext"
    }

    private fun sanitizePkg(raw: String): String = buildString {
        for (c in raw) {
            if (c.isLetterOrDigit() || c == '.' || c == '-' || c == '_') append(c)
            if (length >= 80) break
        }
    }.ifBlank { "pkg" }

    private fun updateActiveTransferDirectMetadata(
        token: Int,
        packageName: String,
        target: ResolvedDownload.DirectApk
    ) {
        synchronized(stateLock) {
            val cur = activeTransfers[packageName]
            if (cur != null && cur.token == token) {
                activeTransfers[packageName] = cur.copy(
                    directUrl = target.url,
                    directExtraUrls = target.extraUrls,
                    directFileName = target.fileName,
                    sourcePlatform = target.sourcePlatform,
                    totalBytes = target.sizeBytes.coerceAtLeast(cur.totalBytes)
                )
            }
        }
    }

    private fun updateActiveTransferProgress(
        token: Int,
        packageName: String,
        fraction: Float,
        downloaded: Long,
        total: Long,
        partialPath: String?
    ) {
        synchronized(stateLock) {
            val cur = activeTransfers[packageName]
            if (cur != null && cur.token == token) {
                activeTransfers[packageName] = cur.copy(
                    progress = fraction.coerceIn(0f, 1f),
                    bytesDownloaded = downloaded.coerceAtLeast(0L),
                    totalBytes = total.coerceAtLeast(0L),
                    partialFilePath = partialPath ?: cur.partialFilePath
                )
            }
        }
    }

    private fun publishPlayDownload(
        token: Int,
        packageName: String,
        fraction: Float,
        downloaded: Long,
        total: Long,
        partialFilePath: String? = null,
        forcedSource: DownloadSourceId? = null
    ) {
        val detail = formatDownloadStatus(fraction, downloaded, total)
        publishIfCurrent(
            token = token,
            packageName = packageName,
            phase = InstallPhase.DOWNLOADING,
            progress = fraction,
            message = detail,
            bytesDownloaded = downloaded,
            totalBytes = total,
            partialFilePath = partialFilePath,
            forcedSource = forcedSource
        )
    }

    private fun formatDownloadStatus(fraction: Float, downloaded: Long, total: Long): String {
        val pct = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()
        return if (total > 0L) {
            "Downloading $pct% · ${formatBytes(downloaded)} / ${formatBytes(total)}"
        } else {
            "Downloading · ${formatBytes(downloaded)}"
        }
    }

    private fun isPlaySignedIn(): Boolean =
        GooglePlayAuthManager.authState.value is PlayAuthState.SignedIn

    private fun maybeEmitGlobalUnavailableSheet(app: AppInfo, reason: String): Boolean {
        val pkg = app.packageName.trim()
        if (pkg.isEmpty()) return false
        val isInstalled = app.isInstalled || pkg in InstalledPackageMonitor.launchablePackages.value
        if (isInstalled) return false
        if (app.source.startsWith("archive:", ignoreCase = true)) return false
        if (!app.isFree && !app.formattedPrice.isNullOrBlank()) return false
        if (!com.ios27.appstore.data.availability.AppUnavailableEventBus.isStrictlyApkUnavailableError(reason)) {
            return false
        }
        if (_geoBlockAlert.value?.packageName == pkg) {
            _geoBlockAlert.value = null
        }
        com.ios27.appstore.ui.components.LiquidGlassNotificationManager.dismiss()
        com.ios27.appstore.data.availability.AppUnavailableEventBus.emit(
            com.ios27.appstore.data.availability.WatchedAppEntry(
                packageName = pkg,
                appName = app.name.ifBlank { pkg },
                developer = app.developer,
                iconUrl = app.iconUrl.orEmpty(),
                addedAtMs = System.currentTimeMillis(),
                initialVersionCode = app.versionCode,
                status = com.ios27.appstore.data.availability.WatchStatus.WAITING
            )
        )
        return true
    }

    private fun maybeTriggerGeoBlockAlert(app: AppInfo, error: Throwable): Boolean {
        if (error is PlayException.AppNotSupported ||
            (error is PlayException.AppNotPurchased && isPlaySignedIn())
        ) {
            emitGeoBlockAlert(app)
            return true
        }
        return false
    }

    private fun maybeTriggerGeoBlockAlertFromReason(app: AppInfo, reason: String) {
        // When Mirror: Auto already tried Play + fallback mirrors and found no APK (e.g., unreleased /
        // pre-registration apps like "Play:AppNotSupported | APKPure:HTTP 404 | ..."), let
        // AppUnavailableSheet ("Notify When Available") handle the UX instead of hijacking with Region Restricted.
        val lower = reason.lowercase(Locale.ROOT)
        val isMultiSourceUnavailable = lower.contains(" | ") && (
            lower.contains("404") ||
                lower.contains("not found") ||
                lower.contains("no match") ||
                lower.contains("unavailable") ||
                lower.contains("no file") ||
                lower.contains("returned 0 files")
            )
        if (isMultiSourceUnavailable) return

        val notSupported = reason.contains("AppNotSupported", ignoreCase = true)
        val signedInNotPurchased = isPlaySignedIn() && (
            reason.contains("not purchased", ignoreCase = true) ||
                reason.contains("AppNotPurchased", ignoreCase = true)
            )
        if (notSupported || signedInNotPurchased) {
            emitGeoBlockAlert(app)
        }
    }

    private fun emitGeoBlockAlert(app: AppInfo) {
        _geoBlockAlert.value = GeoBlockAlert(
            appName = app.name,
            packageName = app.packageName,
            message = "Google Play restricted \"${app.name}\" from downloading in your current account/country region. Note that Google's delivery server enforces region locks on account-bound or geo-restricted APK deliveries."
        )
    }

    /** Human-readable failure text for Play/IO errors in the FAILED state. */
    private fun playErrorMessage(t: Throwable): String = when (t) {
        is PlayException.RequiresAccount ->
            "This app requires a Google account: ${t.reason}"
        is PlayException.RateLimited ->
            "Google Play is rate limiting requests. Please try again later."
        is PlayException.Unauthorized ->
            "Google Play authentication failed (${t.code}). Please try again."
        is PlayException.AppNotPurchased ->
            "Not available for this account/region (${t.code})."
        is PlayException.AppNotSupported ->
            "This app is not compatible with your device or region."
        is PlayException.AppRemoved -> "This app was removed from Google Play."
        is PlayException.NotFound -> "App not found on Google Play."
        is PlayException.NoFilesAvailable -> "Google Play returned no install files."
        is PlayException.ServerError -> "Google Play server error (${t.code})."
        is PlayException.Unknown -> "Google Play error: ${t.reason.ifBlank { t.code.toString() }}"
        is IOException -> "Download failed: ${t.message?.takeIf { it.isNotBlank() } ?: "network error"}"
        else -> readableError(t)
    }

    /**
     * Places any OBB expansion files that travelled with the Play delivery before
     * the native install confirmation. Deliberately best-effort: a missing
     * permission, a failed download or a bad checksum is surfaced to the user but
     * never aborts the APK install, which proceeds exactly as before.
     */
    private suspend fun placeObbs(app: AppInfo, files: List<FileData>, token: Int) {
        val obbs = files.filter { it.isObb }
        if (obbs.isEmpty()) return
        publishIfCurrent(token, app.packageName, InstallPhase.DOWNLOADING, 1f, "Installing game data…")
        try {
            val placed = ObbInstaller.placeAll(
                context = applicationContext(),
                packageName = app.packageName,
                obbs = obbs,
                cancelled = { isCancelledFor(token) },
                onMessage = { message -> notifyUser(message) }
            )
            Log.d(
                TAG,
                "OBB placement pkg=${app.packageName} placed=${placed.size}/${obbs.size}"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "OBB placement error pkg=${app.packageName}: ${t.message}", t)
            notifyUser("Game data (OBB) could not be installed: ${t.message ?: "unknown error"}")
        }
    }

    internal fun shouldRequestUpdateOwnership(
        fromHistory: Boolean,
        appSource: String,
        normalizedSource: String
    ): Boolean = fromHistory ||
        appSource.startsWith(com.ios27.appstore.data.repos.FdroidRepositoryManager.SOURCE_PREFIX, ignoreCase = true) ||
        appSource.startsWith(com.ios27.appstore.data.repos.GitHubReleasesRepository.SOURCE_PREFIX, ignoreCase = true) ||
        normalizedSource.equals("F-Droid", ignoreCase = true) ||
        normalizedSource.equals("IzzyOnDroid", ignoreCase = true) ||
        normalizedSource.equals("GitHub Releases", ignoreCase = true)

    private suspend fun performInstall(
        app: AppInfo,
        apks: List<File>,
        token: Int,
        sourceLabel: String = "Mirror"
    ) {
        val normalizedSource = InstallSourceTracker.normalizeSourceLabel(sourceLabel)
        installMutex.withLock {
            if (isCancelledFor(token)) {
                publishIfCurrent(token, app.packageName, InstallPhase.CANCELLED, 0f, "Cancelled")
                return
            }
            if (testIntegrityCheckerOverride == null) {
                val compat = ApkCompatibilityValidator.validateBeforeInstall(applicationContext(), apks)
                if (compat !is ApkCompatibilityResult.Compatible) {
                    val msg = ApkCompatibilityValidator.formatErrorMessage(applicationContext(), compat)
                    logE(TAG, "compatibility check failed before install pkg=${app.packageName}: $msg")
                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, msg)
                    notifyUser(msg)
                    emitInstallCompletion(app.packageName, app, false, false, msg)
                    return
                }
            }
            val fromHistory = pendingVersionHistoryPackages.remove(app.packageName) ?: false
            val cachedArchiveApp = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.getArchivedApp(app.packageName)
            val isArchivedSource = com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(app.source)
            val effectiveMetadataSource = app.metadataSource.ifBlank { cachedArchiveApp?.metadataSource.orEmpty() }
            val isDelistedArchive = isArchivedSource && effectiveMetadataSource.equals("archive-delisted", ignoreCase = true)
            val isRegionalArchive = isArchivedSource && !isDelistedArchive
            val pending = PendingProvenance(
                sourceLabel = normalizedSource,
                versionName = app.versionName,
                versionCode = app.versionCode,
                fromVersionHistory = if (isDelistedArchive) false else fromHistory,
                isArchivedDelisted = isDelistedArchive,
                isRegionalApp = isRegionalArchive
            )
            pendingInstallProvenance[app.packageName] = pending
            publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 0f, "Installing…")
            val allowDowngrade = pendingDowngradePackages.remove(app.packageName)
            val bypassLowTargetSdk = android.os.Build.VERSION.SDK_INT >= 34 &&
                com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(app.source)
            val isUpdateInstall = queryInstalledPackageInfo(applicationContext(), app.packageName) != null
            val requestUpdateOwnership = shouldRequestUpdateOwnership(
                fromHistory = fromHistory,
                appSource = app.source,
                normalizedSource = normalizedSource
            )
            val isSilentBgAutoUpdate = app.packageName in silentAutoUpdatePackages
            val submission = InstallerEngine.install(
                context = applicationContext(),
                packageName = app.packageName,
                apkFiles = apks,
                allowDowngrade = allowDowngrade,
                bypassLowTargetSdk = bypassLowTargetSdk,
                isUpdate = isUpdateInstall,
                requestUpdateOwnership = requestUpdateOwnership,
                isSilentBackgroundAutoUpdate = isSilentBgAutoUpdate,
                onProgress = { fraction ->
                    // Never overwrite a terminal result or a newer operation.
                    if (isCurrentFor(app.packageName, token) &&
                        currentProgressFor(app.packageName)?.phase == InstallPhase.INSTALLING
                    ) {
                        publishIfCurrent(
                            token,
                            app.packageName,
                            InstallPhase.INSTALLING,
                            fraction.coerceIn(0f, 1f),
                            "Installing…"
                        )
                    }
                }
            )
            if (!submission.accepted) {
                pendingInstallProvenance.remove(app.packageName)
                val failMsg = submission.message.ifBlank { "Installation failed" }
                val isSigConflict = isSignatureConflictMessage(failMsg)
                val isVersionDowngrade = failMsg.contains("INSTALL_FAILED_VERSION_DOWNGRADE", ignoreCase = true) ||
                    failMsg.contains("VERSION_DOWNGRADE", ignoreCase = true)
                val displayFailMsg = if (isSigConflict) {
                    localizedString(R.string.signature_conflict_short, "Signature mismatch")
                } else {
                    failMsg
                }
                publishIfCurrent(
                    token,
                    app.packageName,
                    InstallPhase.FAILED,
                    0f,
                    displayFailMsg
                )
                maybeEmitSignatureConflictAlert(app.packageName, app, failMsg)
                if (isVersionDowngrade) {
                    _downgradeFallbackAlert.value = app
                }
                if (!isSigConflict && !isVersionDowngrade) {
                    notifyUser(displayFailMsg)
                }
                emitInstallCompletion(app.packageName, app, false, false, displayFailMsg)
                return
            }
            if (submission.usedFallback) {
                val ctx = applicationContext()
                val installedPkgInfo = queryInstalledPackageInfo(ctx, app.packageName)
                if (installedPkgInfo == null) {
                    pendingInstallProvenance.remove(app.packageName)
                    val failMsg = "Installation did not complete on device"
                    publishIfCurrent(token, app.packageName, InstallPhase.FAILED, 0f, failMsg)
                    notifyUser(failMsg)
                    emitInstallCompletion(app.packageName, app, false, false, failMsg)
                    return
                }
                val liveCode = versionCodeOf(installedPkgInfo)
                val consumed = pendingInstallProvenance.remove(app.packageName) ?: pending
                if (consumed.sourceLabel.equals("Google Play", ignoreCase = true) &&
                    consumed.versionCode > 0L &&
                    liveCode > 0L &&
                    liveCode < consumed.versionCode
                ) {
                    com.ios27.appstore.data.repository.UpdatesRepository.recordNonAdvancingPlayInstall(app.packageName, consumed.versionCode)
                }
                // The silent shell install already finished synchronously; persist
                // mirror provenance and update launchable packages before publishing SUCCESS.
                Log.d(
                    "PlayDelivery",
                    "InstallerEngine OK pkg=${app.packageName} files=${apks.size} " +
                        "backend=${InstallerEngine.status.value.activeBackend} msg=${submission.message}"
                )
                runCatching { recordInstallProvenance(ctx, app.packageName, consumed, app) }
                recordOwnership(app.packageName)
                InstalledPackageMonitor.refreshPackageSync(ctx, app.packageName)
                runCatching { InstalledAppsRepository.refreshInstalledApps(ctx) }
                publishIfCurrent(token, app.packageName, InstallPhase.SUCCESS, 1f, submission.message)
                emitInstallCompletion(app.packageName, app, true, false, submission.message)
                return
            }
            Log.d(
                "PlayDelivery",
                "InstallerEngine OK (committed PackageInstaller session) pkg=${app.packageName} files=${apks.size}"
            )
            val currentState = currentProgressFor(app.packageName)
            if (currentState != null &&
                (currentState.phase == InstallPhase.SUCCESS ||
                    currentState.phase == InstallPhase.FAILED)
            ) return // Receiver beat us to it.
            publishIfCurrent(token, app.packageName, InstallPhase.INSTALLING, 1f, "Finalizing installation…")
            awaitSystemResult(app.packageName, token, 90_000L, isUninstall = false)
        }
    }

    internal fun resolveDirectSourceLabel(target: ResolvedDownload.DirectApk): String {
        val rawPlatform = target.sourcePlatform.trim()
        val lowerPlatform = rawPlatform.lowercase(Locale.ROOT)
        when {
            lowerPlatform == "google play" || lowerPlatform == "play" -> return "Google Play"
            lowerPlatform == "apkpure" || lowerPlatform == "apk pure" -> return "APKPure"
            lowerPlatform == "uptodown" -> return "Uptodown"
            lowerPlatform == "apkcombo" -> return "APKCombo"
            lowerPlatform == "aptoide" -> return "Aptoide"
            lowerPlatform == "izzyondroid" || lowerPlatform == "izzysoft" -> return "IzzyOnDroid"
            lowerPlatform == "f-droid" || lowerPlatform == "fdroid" -> return "F-Droid"
            lowerPlatform == "github" || lowerPlatform == "github releases" -> return "GitHub"
            lowerPlatform == "apkmirror" -> return "APKMirror"
        }
        return inferSourceLabelFromUrlAndSource(
            url = target.url,
            source = rawPlatform,
            fallback = if (rawPlatform.isNotBlank()) InstallSourceTracker.normalizeSourceLabel(rawPlatform) else "Mirror"
        )
    }

    private fun inferSourceLabelFromUrlAndSource(
        url: String,
        source: String,
        fallback: String = "Mirror"
    ): String {
        val lowerUrl = url.lowercase(Locale.ROOT)
        val lowerSource = source.trim().lowercase(Locale.ROOT)
        return when {
            lowerUrl.contains("izzysoft") -> "IzzyOnDroid"
            lowerUrl.contains("f-droid") -> "F-Droid"
            lowerUrl.contains("apkpure") || lowerUrl.contains("winudf") -> "APKPure"
            lowerUrl.contains("uptodown") -> "Uptodown"
            lowerUrl.contains("apkcombo") -> "APKCombo"
            lowerUrl.contains("apkmirror") -> "APKMirror"
            lowerUrl.contains("aptoide") -> "Aptoide"
            lowerUrl.contains("github.com") || lowerUrl.contains("githubusercontent.com") -> "GitHub"
            lowerSource == "play" || lowerSource == "google play" -> "Google Play"
            lowerSource == "apkpure" -> "APKPure"
            lowerSource == "uptodown" -> "Uptodown"
            lowerSource == "apkcombo" -> "APKCombo"
            lowerSource == "aptoide" -> "Aptoide"
            lowerSource == "izzyondroid" || lowerSource == "izzysoft" -> "IzzyOnDroid"
            lowerSource == "fdroid" || lowerSource == "f-droid" -> "F-Droid"
            lowerSource == "github" || lowerSource == "github releases" || lowerSource.startsWith("github_releases:") -> "GitHub"
            lowerSource == "apkmirror" -> "APKMirror"
            source.isNotBlank() && !lowerSource.equals("mirror", ignoreCase = true) ->
                InstallSourceTracker.normalizeSourceLabel(source)
            else -> fallback
        }
    }

    private fun recordInstallProvenance(
        context: Context,
        packageName: String,
        pending: PendingProvenance,
        fallbackApp: AppInfo?
    ) {
        val info = queryInstalledPackageInfo(context, packageName)
        val liveVersionCode = if (info != null) {
            versionCodeOf(info).takeIf { it > 0L }
                ?: pending.versionCode.takeIf { it > 0L }
                ?: fallbackApp?.versionCode
                ?: 0L
        } else {
            pending.versionCode.takeIf { it > 0L } ?: fallbackApp?.versionCode ?: 0L
        }
        val liveVersionName = info?.versionName?.trim()?.takeIf { it.isNotBlank() }
            ?: pending.versionName.takeIf { it.isNotBlank() }
            ?: fallbackApp?.versionName.orEmpty()
        InstallSourceTracker.recordInstall(
            context = context,
            packageName = packageName,
            sourceLabel = pending.sourceLabel,
            versionName = liveVersionName,
            versionCode = liveVersionCode
        )
        when {
            pending.isArchivedDelisted -> {
                InstallSourceTracker.markPackageArchiveClassification(
                    context = context,
                    packageName = packageName,
                    isArchivedDelisted = true
                )
            }
            pending.isRegionalApp -> {
                InstallSourceTracker.markPackageArchiveClassification(
                    context = context,
                    packageName = packageName,
                    isArchivedDelisted = false
                )
                InstallSourceTracker.setInstalledFromVersionHistory(
                    context = context,
                    packageName = packageName,
                    fromVersionHistory = pending.fromVersionHistory
                )
            }
            else -> {
                InstallSourceTracker.setInstalledFromVersionHistory(
                    context = context,
                    packageName = packageName,
                    fromVersionHistory = pending.fromVersionHistory
                )
            }
        }
    }

    private fun queryInstalledPackageInfo(context: Context, packageName: String): PackageInfo? =
        runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        }.getOrNull()

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    /**
     * Waits for the receiver's verdict with a hard timeout so a lost broadcast
     * can never leave the UI stuck in INSTALLING forever.
     */
    private suspend fun awaitSystemResult(
        packageName: String,
        token: Int,
        timeoutMs: Long,
        isUninstall: Boolean
    ) {
        // A fast broadcast may have landed before the wait was set up.
        val pre = currentProgressFor(packageName)
        if (pre != null &&
            (pre.phase == InstallPhase.SUCCESS || pre.phase == InstallPhase.FAILED)
        ) return
        val signal = CompletableDeferred<Unit>()
        resultSignals[packageName] = signal
        val received = withTimeoutOrNull(timeoutMs) { signal.await(); true }
        resultSignals.remove(packageName, signal)
        val latest = currentProgressFor(packageName)
        if (received != true &&
            isCurrentFor(packageName, token) &&
            latest?.phase == InstallPhase.INSTALLING
        ) {
            val timeoutMsg = if (isUninstall) "Uninstall timed out" else "Installation timed out"
            publishIfCurrent(
                token,
                packageName,
                InstallPhase.FAILED,
                0f,
                timeoutMsg
            )
            notifyUser(timeoutMsg)
        }
    }

    private fun controlFor(token: Int): OperationControl? = controls[token]

    private data class PreparedOperation(
        val token: Int,
        val priorJob: Job?
    )

    private fun isPackageActiveLocked(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val phase = _progressByPackage.value[packageName]?.phase ?: return false
        if (!isActiveTransferPhase(phase)) return false
        val token = activeTokens[packageName] ?: return false
        val ctrl = controls[token] ?: return false
        val job = activeJobs[packageName]
        return job?.isActive == true && !ctrl.paused.get() && !ctrl.cancelled.get()
    }

    private fun preparePackageOperation(
        app: AppInfo,
        forcedSource: DownloadSourceId? = null,
        progress: Float = 0f,
        partialFilePath: String = "",
        bytesDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        directUrl: String? = null,
        directExtraUrls: List<String> = emptyList(),
        directFileName: String? = null,
        sourcePlatform: String? = null,
        message: String = "Connecting…",
        queuedMessage: String = "Queued…",
        forceInitialPhase: InstallPhase? = null,
        cancelOwnPriorIfActive: Boolean = false,
        clearPausedBeforeStart: Boolean = false,
        fromVersionHistory: Boolean = false
    ): PreparedOperation? = synchronized(stateLock) {
        val pkg = app.packageName
        if (pkg.isBlank() || isPackageActiveLocked(pkg)) {
            return null
        }
        val priorToken = activeTokens[pkg]
        val priorJob = activeJobs[pkg]
        val priorCtrl = priorToken?.let { controls[it] }
        if (cancelOwnPriorIfActive && priorCtrl != null) {
            priorCtrl.cancelled.set(true)
            priorJob?.cancel()
        }
        if (clearPausedBeforeStart) {
            _pausedDownloads.update { it - pkg }
        }
        resultSignals.remove(pkg)?.complete(Unit)
        val token = generation.incrementAndGet()
        controls[token] = OperationControl(token)
        activeTokens[pkg] = token
        val pruneBelow = token - 64
        controls.keys.filter { it < pruneBelow }.forEach { controls.remove(it) }

        activeTransfers[pkg] = ActiveTransferSnapshot(
            token = token,
            packageName = pkg,
            app = app,
            forcedSource = forcedSource,
            progress = progress,
            partialFilePath = partialFilePath,
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            directUrl = directUrl,
            directExtraUrls = directExtraUrls,
            directFileName = directFileName,
            sourcePlatform = sourcePlatform,
            fromVersionHistory = fromVersionHistory
        )
        val activeDownloadCount = _progressByPackage.value.values.count {
            it.phase == InstallPhase.QUEUED ||
                it.phase == InstallPhase.CONNECTING ||
                it.phase == InstallPhase.DOWNLOADING
        }
        val initialPhase = forceInitialPhase ?: if (activeDownloadCount >= effectiveMaxConcurrentDownloads()) {
            InstallPhase.QUEUED
        } else {
            InstallPhase.CONNECTING
        }
        publish(
            packageName = pkg,
            phase = initialPhase,
            progress = progress.coerceIn(0f, 1f),
            message = if (initialPhase == InstallPhase.QUEUED) queuedMessage else message,
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            partialFilePath = partialFilePath.takeIf { it.isNotBlank() },
            forcedSource = forcedSource
        )
        PreparedOperation(token = token, priorJob = priorJob)
    }

    private fun launchPackageOperation(
        packageName: String,
        token: Int,
        block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit
    ): Job {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val myJob = currentCoroutineContext()[Job]
            try {
                block()
            } finally {
                synchronized(stateLock) {
                    if (myJob != null && activeJobs[packageName] === myJob) {
                        activeJobs.remove(packageName)
                    }
                }
                controls.remove(token)
            }
        }
        val shouldStart = synchronized(stateLock) {
            if (activeTokens[packageName] == token && !isCancelledFor(token)) {
                activeJobs[packageName] = job
                true
            } else {
                false
            }
        }
        if (shouldStart) {
            job.start()
        } else {
            job.cancel()
        }
        return job
    }

    private fun checkNetworkPolicyBeforeStart(
        apps: List<AppInfo>,
        forcedSource: DownloadSourceId?,
        isResume: Boolean,
        bypassNetworkCheck: Boolean,
        fromVersionHistory: Boolean = false
    ): Boolean {
        if (bypassNetworkCheck) {
            apps.forEach { if (it.packageName.isNotBlank()) bypassedNetworkPackages.add(it.packageName) }
            return true
        }
        val runningUnitTestHarness =
            testResolverOverride != null || testResolverConfigOverride != null || testInstallerOverride != null
        if (runningUnitTestHarness && NetworkMonitor.testStateOverride == null) {
            return true
        }
        NetworkMonitor.refreshNow()
        val mode = SettingsRepository.settings.value.downloadNetworkMode
        val online = NetworkMonitor.isOnline.value
        val transport = NetworkMonitor.activeTransport.value
        val verdict = evaluateDownloadNetworkPolicy(mode, online, transport)
        return when (verdict) {
            NetworkPolicyVerdict.ALLOWED -> true
            NetworkPolicyVerdict.OFFLINE -> {
                notifyUser(localizedString(R.string.download_blocked_offline, "No internet connection"))
                false
            }
            NetworkPolicyVerdict.BLOCKED_WIFI_ONLY_ON_MOBILE,
            NetworkPolicyVerdict.BLOCKED_MOBILE_ONLY_ON_WIFI -> {
                _networkRestrictionPrompt.value = NetworkRestrictionPrompt(
                    mode = mode,
                    transport = transport,
                    apps = apps,
                    forcedSource = forcedSource,
                    isResume = isResume,
                    fromVersionHistory = fromVersionHistory
                )
                false
            }
        }
    }

    private fun localizedString(@StringRes resId: Int, fallback: String): String =
        contextOrNull()?.let { ctx ->
            runCatching { AppLanguageManager.createLocalizedContext(ctx).getString(resId) }.getOrNull()
        } ?: fallback

    private fun contextOrNull(): Context? =
        explicitContext ?: runCatching { applicationContext() }.getOrNull()

    private fun recordRecentAppMetadata(app: AppInfo) {
        if (app.packageName.isBlank()) return
        if (recentAppMetadata.size >= 64) {
            recentAppMetadata.keys.take(16).forEach { recentAppMetadata.remove(it) }
        }
        recentAppMetadata[app.packageName] = app
    }

    private fun onDownloadInitiated(app: AppInfo) {
        recordRecentAppMetadata(app)
        val ctx = contextOrNull() ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                UserTasteProfileStore.recordSignal(ctx, app, UserTasteSignalKind.DOWNLOAD)
            }
            runCatching {
                NotificationPermissionHelper.requestOnFirstDownloadIfNeeded(ctx)
            }
        }
        runCatching {
            AppDownloadForegroundService.startTransfer(ctx)
        }
    }

    private fun emitInstallCompletion(
        packageName: String,
        app: AppInfo?,
        success: Boolean,
        isUninstall: Boolean,
        message: String
    ) {
        val resolvedApp = app ?: appMetadataFor(packageName) ?: AppInfo(packageName = packageName, name = packageName)
        _installCompletions.tryEmit(
            InstallCompletionEvent(
                packageName = packageName,
                app = resolvedApp,
                success = success,
                isUninstall = isUninstall,
                message = message
            )
        )
        if (success && !isUninstall) {
            val ctx = contextOrNull()
            if (ctx != null) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        UserTasteProfileStore.recordSignal(ctx, resolvedApp, UserTasteSignalKind.INSTALL)
                    }
                }
            }
        }
    }

    private fun isCancelledFor(token: Int): Boolean {
        val ctrl = controlFor(token) ?: return true
        return ctrl.cancelled.get()
    }

    private fun isPausedFor(token: Int): Boolean {
        val ctrl = controlFor(token) ?: return false
        return ctrl.paused.get() && !ctrl.cancelled.get()
    }

    private fun isCurrentFor(packageName: String, token: Int): Boolean =
        activeTokens[packageName] == token

    private fun currentProgressFor(packageName: String): InstallProgress? =
        _progressByPackage.value[packageName]

    private fun publishIfCurrent(
        token: Int,
        packageName: String,
        phase: InstallPhase,
        progress: Float,
        message: String,
        bytesDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        partialFilePath: String? = null,
        forcedSource: DownloadSourceId? = null
    ) {
        if (isCurrentFor(packageName, token)) {
            publish(
                packageName = packageName,
                phase = phase,
                progress = progress,
                message = message,
                bytesDownloaded = bytesDownloaded,
                totalBytes = totalBytes,
                partialFilePath = partialFilePath,
                forcedSource = forcedSource
            )
        }
    }

    private fun publish(
        packageName: String,
        phase: InstallPhase,
        progress: Float,
        message: String,
        bytesDownloaded: Long = 0L,
        totalBytes: Long = 0L,
        partialFilePath: String? = null,
        forcedSource: DownloadSourceId? = null
    ) {
        val update = InstallProgress(
            packageName = packageName,
            phase = phase,
            progress = progress.coerceIn(0f, 1f),
            message = message,
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            partialFilePath = partialFilePath,
            forcedSource = forcedSource
        )
        if (packageName.isNotBlank()) {
            _progressByPackage.update { currentMap ->
                if (phase == InstallPhase.IDLE) currentMap - packageName else currentMap + (packageName to update)
            }
            // Auto-clear transient SUCCESS after 1.8s so returning to a tab never replays
            // the completed green checkmark animation on already-installed apps.
            if (phase == InstallPhase.SUCCESS) {
                scope.launch {
                    kotlinx.coroutines.delay(1_800L)
                    _progressByPackage.update { currentMap ->
                        if (currentMap[packageName] === update) currentMap - packageName else currentMap
                    }
                    if (_progress.value === update) {
                        _progress.value = InstallProgress(
                            packageName = "",
                            phase = InstallPhase.IDLE,
                            progress = 0f
                        )
                    }
                }
            }
        }
        _progress.value = update
    }

    private fun logD(tag: String, message: String) {
        runCatching { Log.d(tag, message) }
    }

    private fun logW(tag: String, message: String) {
        runCatching { Log.w(tag, message) }
    }

    private fun logE(tag: String, message: String, t: Throwable? = null) {
        runCatching {
            if (t != null) Log.e(tag, message, t) else Log.e(tag, message)
        }
    }

    private fun copyUriToCache(context: Context, uri: Uri, index: Int, token: Int): File {
        val dir = File(context.cacheDir, "installer_bundles").apply {
            if (!exists() && !mkdirs()) throw IOException("Cannot create cache directory $absolutePath")
        }
        val display = queryDisplayName(context, uri)
            ?: uri.lastPathSegment
            ?: "apk_$index.apk"
        val safeName = display.substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(120)
            .ifBlank { "apk_$index.apk" }
        val suffix = if (
            safeName.endsWith(".apk", true) || safeName.endsWith(".apks", true) ||
            safeName.endsWith(".xapk", true) || safeName.endsWith(".zip", true)
        ) safeName else "$safeName.apk"

        val out = File.createTempFile("bundle-$index-", "-$suffix", dir)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open URI: $uri")
        input.use { source ->
            out.outputStream().use { target ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (isCancelledFor(token)) throw CancellationException("Cancelled")
                    val n = source.read(buffer)
                    if (n == -1) break
                    target.write(buffer, 0, n)
                }
                target.flush()
            }
        }
        return out
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }
    } catch (_: Throwable) {
        null
    }

    /**
     * Resolves the application Context. [init] is preferred; the reflective
     * lookup keeps this object usable even when the Application class does not
     * call it (kernel/root deployments where hidden-API checks are relaxed).
     */
    private fun applicationContext(): Context {
        explicitContext?.let { return it }
        val candidates = arrayOf(
            "android.app.ActivityThread" to "currentApplication",
            "android.app.AppGlobals" to "getInitialApplication"
        )
        for ((className, methodName) in candidates) {
            try {
                val clazz = Class.forName(className)
                val method = clazz.getDeclaredMethod(methodName)
                method.isAccessible = true
                val app = method.invoke(null) as? Context
                if (app != null) {
                    val context = app.applicationContext
                    explicitContext = context
                    return context
                }
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }
        throw IllegalStateException(
            "InstallManager is not initialized. Call InstallManager.init(context) from Application.onCreate()."
        )
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes <= 0 -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L ->
            String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun readableError(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName

    private fun openPlayStoreListing(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        val encoded = Uri.encode(packageName)
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$encoded"))
            .setPackage("com.android.vending")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(marketIntent)
            return
        } catch (_: Throwable) {
        }
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=$encoded")
        ).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(webIntent) }
    }
}
