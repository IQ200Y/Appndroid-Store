package com.ios27.appstore.ui.screens

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ios27.appstore.R
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayAuthState
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.AppSettingsState
import com.ios27.appstore.data.settings.AppTab
import com.ios27.appstore.data.settings.CurrencyRatesState
import com.ios27.appstore.data.settings.CurrencyRepository
import com.ios27.appstore.data.settings.DownloadNetworkMode
import com.ios27.appstore.data.settings.DownloadSourceHealthChecker
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.GlassSurfaceStyle
import com.ios27.appstore.data.settings.LiquidGlassConfig
import com.ios27.appstore.data.settings.LiquidGlassNavBarConfig
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.PurchasesUiState
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.data.settings.SideNavBarEdge
import com.ios27.appstore.data.settings.SourceHealthResult
import com.ios27.appstore.data.settings.SourceTestStatus
import com.ios27.appstore.data.settings.SpeedUnit
import com.ios27.appstore.data.settings.StoreCurrencyMode
import com.ios27.appstore.data.settings.StoreRegionMode
import com.ios27.appstore.data.settings.StoredPlayAccount
import com.ios27.appstore.installer.root.GeoBlockAlert
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.InstallerMode
import com.ios27.appstore.installer.root.InstallerStatus
import com.ios27.appstore.installer.root.RootPackageInstaller
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Shared state holder for the iOS 27 Account & Settings sheet and its sub-pages.
 */
class AccountSettingsViewModel(
    application: Application,
    private val repository: AppRepository
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    val settingsState: StateFlow<AppSettingsState> = SettingsRepository.settings
    val purchasesState: StateFlow<PurchasesUiState> = PurchasesRepository.state
    val authState: StateFlow<PlayAuthState> = GooglePlayAuthManager.authState
    val savedAccounts: StateFlow<List<StoredPlayAccount>> = GooglePlayAuthManager.savedAccounts
    val activeAccountId: StateFlow<String?> = GooglePlayAuthManager.activeAccountId
    val accountCountryName: StateFlow<String> = RegionManager.accountCountryName
    val installerStatus: StateFlow<InstallerStatus> = InstallerEngine.status
    val geoBlockAlert: StateFlow<GeoBlockAlert?> = InstallManager.geoBlockAlert
    val currencyRates: StateFlow<CurrencyRatesState> = CurrencyRepository.state

    private val _sourceHealth = MutableStateFlow<Map<DownloadSourceId, SourceHealthResult>>(emptyMap())
    val sourceHealth: StateFlow<Map<DownloadSourceId, SourceHealthResult>> = _sourceHealth.asStateFlow()

    private val _isTestingSources = MutableStateFlow(false)
    val isTestingSources: StateFlow<Boolean> = _isTestingSources.asStateFlow()

    private val _downloadedApksBytes = MutableStateFlow(0L)
    val downloadedApksBytes: StateFlow<Long> = _downloadedApksBytes.asStateFlow()

    private var sourceTestJob: Job? = null
    private var lastAutoSyncedAccount: String? = null
    private var lastHandledAccountChangeVersion: Long = GooglePlayAuthManager.accountChangeVersion.value

    init {
        SettingsRepository.init(appContext)
        CurrencyRepository.init(appContext)
        PurchasesRepository.init(appContext)
        GooglePlayAuthManager.init(appContext)
        InstallerEngine.refreshStatusAsync(appContext)
        viewModelScope.launch {
            CurrencyRepository.refreshIfStale(appContext, force = false)
        }

        viewModelScope.launch {
            authState.collect { state ->
                when (state) {
                    is PlayAuthState.SignedIn -> {
                        val activeId = GooglePlayAuthManager.activeAccountId.value
                        val stored = GooglePlayAuthManager.getStoredAccount(activeId)
                        val accountKey = stored?.accountId ?: "${state.email}|${state.gsfId}"
                        if (lastAutoSyncedAccount != accountKey) {
                            lastAutoSyncedAccount = accountKey
                            if (stored != null) {
                                SettingsRepository.syncActiveAccountAvatar(appContext, stored)
                            }
                            syncGooglePlayAvatar()
                            syncPurchases(force = false)
                        }
                    }

                    is PlayAuthState.SignedOut -> {
                        lastAutoSyncedAccount = null
                    }

                    is PlayAuthState.Authenticating,
                    is PlayAuthState.Error -> Unit
                }
            }
        }

        viewModelScope.launch {
            GooglePlayAuthManager.accountChangeVersion
                .drop(1)
                .collect { version ->
                    if (version <= lastHandledAccountChangeVersion) return@collect
                    lastHandledAccountChangeVersion = version
                    val nextId = GooglePlayAuthManager.activeAccountId.value
                    val nextAccount = GooglePlayAuthManager.getStoredAccount(nextId)
                    handleActiveAccountTransition(nextId, nextAccount)
                }
        }
    }

    private fun handleActiveAccountTransition(
        accountKey: String?,
        account: StoredPlayAccount?
    ) {
        if (account != null) {
            RegionManager.setAccountCountry(account.countryCode, account.countryName)
            SettingsRepository.syncActiveAccountAvatar(appContext, account)
            PurchasesRepository.onActiveAccountChanged(appContext, account.accountId)
            lastAutoSyncedAccount = account.accountId
            syncGooglePlayAvatar()
            syncPurchases(force = false)
        } else {
            RegionManager.clearAccountCountry(appContext)
            SettingsRepository.syncActiveAccountAvatar(appContext, null)
            PurchasesRepository.onActiveAccountChanged(appContext, accountKey)
            lastAutoSyncedAccount = null
        }
        invalidateAllStoreCaches()
        SettingsRepository.notifyStoreContextChanged()
    }

    private fun invalidateAllStoreCaches(targetLanguageKey: String? = null) {
        val playRepo = repository as? PlayAppRepository
        if (playRepo != null) {
            playRepo.invalidateForStoreContextSwitch(targetLanguageKey)
        } else {
            WebPlaySource.invalidateCaches()
            AppDetailRepository.invalidate()
            PlayAppRepository.purgeStaleTabSnapshots(appContext.filesDir, appContext.cacheDir)
        }
    }

    fun setDarkMode(enabled: Boolean) {
        SettingsRepository.setDarkMode(appContext, enabled)
    }

    fun updateNavBarConfig(transform: (LiquidGlassNavBarConfig) -> LiquidGlassNavBarConfig) {
        SettingsRepository.updateNavBarConfig(appContext, transform)
    }

    fun setSideNavBarEdge(edge: SideNavBarEdge) {
        SettingsRepository.setSideNavBarEdge(appContext, edge)
    }

    fun setSideNavBarVerticalBias(bias: Float) {
        SettingsRepository.setSideNavBarVerticalBias(appContext, bias)
    }

    fun resetNavBarDefaults() {
        SettingsRepository.resetNavBarDefaults(appContext)
    }

    fun updateLiquidGlassConfig(transform: (LiquidGlassConfig) -> LiquidGlassConfig) {
        SettingsRepository.updateLiquidGlassConfig(appContext, transform)
    }

    fun setApplyBarTuningToAll(enabled: Boolean) {
        SettingsRepository.setApplyBarTuningToAll(appContext, enabled)
    }

    fun setAdvancedGlassCustomization(enabled: Boolean) {
        SettingsRepository.setAdvancedGlassCustomization(appContext, enabled)
    }

    fun setCustomSurfaceTuning(
        section: com.ios27.appstore.data.settings.GlassSurfaceSection,
        tuning: com.ios27.appstore.data.settings.GlassSurfaceOpticalTuning?
    ) {
        SettingsRepository.setCustomSurfaceTuning(appContext, section, tuning)
    }

    fun applyGlassPreset(style: GlassSurfaceStyle) {
        SettingsRepository.applyGlassPreset(appContext, style)
    }

    fun resetAllGlassDefaults() {
        SettingsRepository.resetAllGlassDefaults(appContext)
    }

    fun moveTab(fromIndex: Int, toIndex: Int) {
        SettingsRepository.moveTab(appContext, fromIndex, toIndex)
    }

    fun setTabOrder(order: List<AppTab>) {
        SettingsRepository.setTabOrder(appContext, order)
    }

    fun resetTabOrder() {
        SettingsRepository.resetTabOrder(appContext)
    }

    fun setStoreRegionMode(mode: StoreRegionMode) {
        if (SettingsRepository.settings.value.storeRegionMode == mode) return
        invalidateAllStoreCaches()
        SettingsRepository.setStoreRegionMode(appContext, mode)
    }

    fun setAppLanguage(languageTag: String) {
        val normalized = AppLanguageManager.normalizeTag(languageTag)
        if (AppLanguageManager.currentLanguageTag == normalized &&
            SettingsRepository.settings.value.appLanguageTag == normalized
        ) {
            return
        }
        val targetKey = AppLanguageManager.effectiveLanguageKey(appContext, normalized)
        invalidateAllStoreCaches(targetLanguageKey = targetKey)
        SettingsRepository.setAppLanguageTag(appContext, normalized)
    }

    fun setCurrencyMode(mode: StoreCurrencyMode) {
        SettingsRepository.setCurrencyMode(appContext, mode)
        if (mode != StoreCurrencyMode.GOOGLE_PLAY_DEFAULT) {
            viewModelScope.launch {
                CurrencyRepository.refreshIfStale(appContext, force = false)
            }
        }
    }

    fun setCustomCurrencyCode(code: String) {
        SettingsRepository.setCustomCurrencyCode(appContext, code)
        viewModelScope.launch {
            CurrencyRepository.refreshIfStale(appContext, force = false)
        }
    }

    fun refreshExchangeRates() {
        viewModelScope.launch {
            CurrencyRepository.refreshIfStale(appContext, force = true)
        }
    }

    fun testDownloadSources() {
        if (_isTestingSources.value) return
        sourceTestJob?.cancel()
        _isTestingSources.value = true
        val testingLabel = AppLanguageManager.createLocalizedContext(appContext)
            .getString(R.string.mirror_testing)
        _sourceHealth.value = DownloadSourceId.entries.associateWith {
            SourceHealthResult(status = SourceTestStatus.TESTING, detail = testingLabel)
        }
        sourceTestJob = viewModelScope.launch {
            try {
                _sourceHealth.value = DownloadSourceHealthChecker.testAllSources(appContext)
            } finally {
                _isTestingSources.value = false
            }
        }
    }

    fun setSpeedLimitEnabled(enabled: Boolean) {
        SettingsRepository.setSpeedLimitEnabled(appContext, enabled)
    }

    fun setSpeedLimitKbps(kbps: Long, unit: SpeedUnit? = null) {
        SettingsRepository.setSpeedLimitKbps(appContext, kbps, unit)
    }

    fun switchSpeedLimitUnit(unit: SpeedUnit, overrideKbps: Long? = null) {
        SettingsRepository.switchSpeedLimitUnit(appContext, unit, overrideKbps)
    }

    fun setSpeedLimitValue(value: Float) {
        SettingsRepository.setSpeedLimitValue(appContext, value)
    }

    fun setSpeedLimitUnit(unit: SpeedUnit) {
        SettingsRepository.switchSpeedLimitUnit(appContext, unit)
    }

    fun setDownloadSourceAutoMode(auto: Boolean) {
        SettingsRepository.setDownloadSourceAutoMode(appContext, auto)
    }

    fun toggleDownloadSource(source: DownloadSourceId) {
        SettingsRepository.toggleDownloadSource(appContext, source)
    }

    fun setDownloadNetworkMode(mode: DownloadNetworkMode) {
        SettingsRepository.setDownloadNetworkMode(appContext, mode)
    }

    fun setAutoUpdateAppsEnabled(enabled: Boolean) {
        SettingsRepository.setAutoUpdateAppsEnabled(appContext, enabled)
    }

    fun setAutoUpdateScope(scope: com.ios27.appstore.data.settings.AutoUpdateScope) {
        SettingsRepository.setAutoUpdateScope(appContext, scope)
    }

    fun toggleAutoUpdatePackage(packageName: String) {
        SettingsRepository.toggleAutoUpdatePackage(appContext, packageName)
    }

    fun setAutoUpdateSelectedPackages(packages: Set<String>) {
        SettingsRepository.setAutoUpdateSelectedPackages(appContext, packages)
    }

    fun setIncludeSideloadedUpdates(enabled: Boolean) {
        SettingsRepository.setIncludeSideloadedUpdates(appContext, enabled)
    }

    fun setShowGoToPlayButton(enabled: Boolean) {
        SettingsRepository.setShowGoToPlayButton(appContext, enabled)
    }

    fun setExternalStoreTarget(target: com.ios27.appstore.data.settings.ExternalStoreTarget) {
        SettingsRepository.setExternalStoreTarget(appContext, target)
    }

    fun setShowAppMirrorSelector(enabled: Boolean) {
        SettingsRepository.setShowAppMirrorSelector(appContext, enabled)
    }

    fun setShowVersionsButton(enabled: Boolean) {
        SettingsRepository.setShowVersionsButton(appContext, enabled)
    }

    fun setMergeUpdatesWithInstalled(enabled: Boolean) {
        SettingsRepository.setMergeUpdatesWithInstalled(appContext, enabled)
    }

    fun setMoveInstalledAppsToSettings(enabled: Boolean) {
        SettingsRepository.setMoveInstalledAppsToSettings(appContext, enabled)
    }

    fun setAutoFocusSearchOnTabTap(enabled: Boolean) {
        SettingsRepository.setAutoFocusSearchOnTabTap(appContext, enabled)
    }

    fun setShowAppPageBanners(enabled: Boolean) {
        SettingsRepository.setShowAppPageBanners(appContext, enabled)
    }

    fun setShowDownloadTimeRemaining(enabled: Boolean) {
        SettingsRepository.setShowDownloadTimeRemaining(appContext, enabled)
    }

    fun setFoldInnerLayoutMode(mode: com.ios27.appstore.data.settings.FoldInnerLayoutMode) {
        SettingsRepository.setFoldInnerLayoutMode(appContext, mode)
    }

    fun setFoldDualTabDetailMode(mode: com.ios27.appstore.data.settings.FoldDualTabDetailMode) {
        SettingsRepository.setFoldDualTabDetailMode(appContext, mode)
    }

    fun setDownloadNotificationsEnabled(enabled: Boolean) {
        SettingsRepository.setDownloadNotificationsEnabled(appContext, enabled)
    }

    fun setUpdateNotificationsEnabled(enabled: Boolean) {
        SettingsRepository.setUpdateNotificationsEnabled(appContext, enabled)
    }

    fun setRecommendationNotificationsEnabled(enabled: Boolean) {
        SettingsRepository.setRecommendationNotificationsEnabled(appContext, enabled)
    }

    fun switchAccount(accountId: String) {
        if (accountId == activeAccountId.value) return
        viewModelScope.launch {
            GooglePlayAuthManager.switchAccount(appContext, accountId)
                .onFailure { error ->
                    val detail = error.message?.takeIf { it.isNotBlank() }
                        ?: AppLanguageManager.createLocalizedContext(appContext)
                            .getString(R.string.signin_switch_failed)
                    InstallManager.notifyUser(detail)
                }
        }
    }

    fun signOutAccount(accountId: String? = null) {
        viewModelScope.launch {
            GooglePlayAuthManager.signOutAccountAndAwait(appContext, accountId)
        }
    }

    fun selectInstallerMode(mode: InstallerMode) {
        InstallerEngine.setMode(appContext, mode)
        if (mode == InstallerMode.DHIZUKU) {
            val snap = InstallerEngine.status.value
            if (snap.dhizukuRunning && !snap.dhizukuGranted) {
                InstallerEngine.requestDhizukuPermission(appContext)
            }
        }
    }

    fun refreshInstallerStatus() {
        InstallerEngine.refreshStatusAsync(appContext)
    }

    fun setAutoDeleteApksAfterInstall(enabled: Boolean) {
        SettingsRepository.setAutoDeleteApksAfterInstall(appContext, enabled)
    }

    fun setMaxConcurrentDownloads(limit: Int) {
        SettingsRepository.setMaxConcurrentDownloads(appContext, limit)
    }

    fun refreshDownloadedApksSize() {
        viewModelScope.launch(Dispatchers.IO) {
            _downloadedApksBytes.value = RootPackageInstaller.calculateDownloadedApksBytes(appContext)
        }
    }

    fun clearDownloadedApks() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = RootPackageInstaller.clearDownloadedApks(appContext)
            _downloadedApksBytes.value = RootPackageInstaller.calculateDownloadedApksBytes(appContext)
            val localizedCtx = AppLanguageManager.createLocalizedContext(appContext)
            val msg = if (freed > 0L) {
                localizedCtx.getString(R.string.settings_clear_downloaded_apks_toast)
            } else {
                localizedCtx.getString(R.string.settings_clear_downloaded_apks_empty_toast)
            }
            InstallManager.notifyUser(msg)
        }
    }

    fun grantShizukuPermission() {
        InstallerEngine.requestShizukuPermission()
    }

    fun grantDhizukuPermission() {
        InstallerEngine.requestDhizukuPermission(appContext)
    }

    fun syncGooglePlayAvatar() {
        viewModelScope.launch {
            SettingsRepository.syncGooglePlayAvatar(appContext)
        }
    }

    fun setCustomAvatar(uri: Uri) {
        viewModelScope.launch {
            SettingsRepository.setCustomAvatarFromUri(appContext, uri)
                .onFailure { error ->
                    val detail = error.message?.takeIf { it.isNotBlank() }
                        ?: AppLanguageManager.createLocalizedContext(appContext)
                            .getString(R.string.signin_photo_failed)
                    InstallManager.notifyUser(detail)
                }
        }
    }

    fun removeCustomAvatar() {
        SettingsRepository.removeCustomAvatar(appContext)
    }

    fun syncPurchases(force: Boolean = true) {
        viewModelScope.launch {
            PurchasesRepository.syncPurchasedApps(appContext, force = force)
        }
    }

    fun refreshSession() {
        GooglePlayAuthManager.refreshSessionAsync(appContext, force = true)
    }

    fun signOut() {
        signOutAccount(null)
    }

    fun dismissGeoBlockAlert() {
        InstallManager.dismissGeoBlockAlert()
    }

    companion object {
        fun factory(
            application: Application,
            repository: AppRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AccountSettingsViewModel(application, repository) as T
            }
        }
    }
}
