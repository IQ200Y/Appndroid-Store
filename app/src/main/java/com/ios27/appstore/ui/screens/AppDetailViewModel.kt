package com.ios27.appstore.ui.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ios27.appstore.R
import com.ios27.appstore.data.availability.WatchStatus
import com.ios27.appstore.data.availability.WatchedAppEntry
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.network.NetworkMonitor
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.repos.PaidOwnershipState
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.AppRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.TranslationRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.ExternalStoreTarget
import com.ios27.appstore.data.settings.MirrorPingService
import com.ios27.appstore.data.settings.MirrorPingStatus
import com.ios27.appstore.data.settings.MirrorProbeResult
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates 0ms preview seeding, progressive live Play hydration, screenshot recovery,
 * paginated reviews, on-demand review translation, user star rating persistence, and
 * reactive install/region/account updates for [AppDetailScreen].
 */
class AppDetailViewModel(
    private val packageName: String,
    private val repository: AppRepository,
    appContext: Context
) : ViewModel() {

    private val appCtx = appContext.applicationContext
    private val userRatingPrefs by lazy {
        appCtx.getSharedPreferences(PREFS_USER_RATINGS, Context.MODE_PRIVATE)
    }

    // Latched ONCE per AppDetailViewModel instance so rotation & Retry preserve it,
    // while immediately clearing the global pending flag so other tabs NEVER inherit true.
    private val isOpenedFromArchive: Boolean =
        com.ios27.appstore.data.remote.archive.ArchiveMetadataCache.consumePendingArchiveTap(packageName)

    init {
        SettingsRepository.init(appCtx)
    }

    private val _uiState = MutableStateFlow(createInitialUiState())
    val uiState: StateFlow<AppDetailUiState> = _uiState.asStateFlow()

    private val _failedScreenshotUrls = MutableStateFlow<Set<String>>(emptySet())
    val failedScreenshotUrls: StateFlow<Set<String>> = _failedScreenshotUrls.asStateFlow()

    private val _reviewTranslations = MutableStateFlow<Map<String, ReviewTranslationState>>(emptyMap())
    val reviewTranslations: StateFlow<Map<String, ReviewTranslationState>> =
        _reviewTranslations.asStateFlow()

    val preferredTranslateLangCode: StateFlow<String> = SettingsRepository.settings
        .map { it.preferredTranslateLangCode }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.preferredTranslateLangCode
        )

    val favoriteTranslateLangCodes: StateFlow<Set<String>> = SettingsRepository.settings
        .map { it.favoriteTranslateLangCodes }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.favoriteTranslateLangCodes
        )

    val showGoToPlayButton: StateFlow<Boolean> = SettingsRepository.settings
        .map { it.showGoToPlayButton }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.showGoToPlayButton
        )

    val externalStoreTarget: StateFlow<ExternalStoreTarget> = SettingsRepository.settings
        .map { it.externalStoreTarget }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.externalStoreTarget
        )

    val showAppMirrorSelector: StateFlow<Boolean> = SettingsRepository.settings
        .map { it.showAppMirrorSelector }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.showAppMirrorSelector
        )

    val showVersionsButton: StateFlow<Boolean> = SettingsRepository.settings
        .map { it.showVersionsButton }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.showVersionsButton
        )

    val showAppPageBanners: StateFlow<Boolean> = SettingsRepository.settings
        .map { it.showAppPageBanners }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = SettingsRepository.settings.value.showAppPageBanners
        )

    private val _selectedMirrorOverride = MutableStateFlow<DownloadSourceId?>(null)
    val selectedMirrorOverride: StateFlow<DownloadSourceId?> = _selectedMirrorOverride.asStateFlow()

    private val _mirrorProbes = MutableStateFlow<Map<DownloadSourceId, MirrorProbeResult>>(emptyMap())
    val mirrorProbes: StateFlow<Map<DownloadSourceId, MirrorProbeResult>> = _mirrorProbes.asStateFlow()

    private val _isProbingMirrors = MutableStateFlow(false)
    val isProbingMirrors: StateFlow<Boolean> = _isProbingMirrors.asStateFlow()

    private var loadJob: Job? = null
    private var mirrorProbeJob: Job? = null
    private val mirrorProbeGeneration = AtomicInteger(0)
    private val reviewPageLoading = AtomicBoolean(false)
    private val translationJobs = ConcurrentHashMap<String, Job>()

    init {
        val initial = _uiState.value
        val alreadyHydratedFromCache = !initial.isInitialLoading &&
            !initial.isEnriching &&
            initial.screenshotsLoaded &&
            initial.reviewsLoaded

        if (!alreadyHydratedFromCache) {
            startLoad(forceRefresh = false, hasSeededState = !initial.isInitialLoading)
        }

        observeRegionAndAccountChanges()
        observeInstalledPackageChanges()
        observeConnectivityRecovery()
    }

    private fun observeConnectivityRecovery() {
        viewModelScope.launch {
            NetworkMonitor.isOnline
                .drop(1)
                .distinctUntilChanged()
                .collect { online ->
                    if (online) {
                        val cur = _uiState.value
                        if (cur.title.isBlank() || cur.isNotFound || !cur.screenshotsLoaded) {
                            startLoad(
                                forceRefresh = false,
                                hasSeededState = cur.title.isNotBlank()
                            )
                        }
                    } else {
                        loadJob?.cancel()
                        _uiState.update {
                            it.copy(
                                isInitialLoading = false,
                                isEnriching = false
                            )
                        }
                    }
                }
        }
    }

    private fun createInitialUiState(): AppDetailUiState {
        val savedStars = readUserRating()
        if (isOpenedFromArchive) {
            val archPreview = com.ios27.appstore.data.remote.archive.ArchiveMetadataCache
                .getArchivedApp(packageName)
            if (archPreview != null) {
                return AppDetailRepository.buildSeedState(
                    packageName = packageName,
                    app = archPreview,
                    userStarRating = savedStars,
                    isInitialLoading = false,
                    isEnriching = true
                ).copy(
                    isArchivedSource = true,
                    isArchivedDelisted = true
                )
            }
            return AppDetailUiState(
                packageName = packageName,
                isInitialLoading = NetworkMonitor.isOnline.value,
                isEnriching = false,
                userStarRating = savedStars,
                isArchivedSource = true,
                isArchivedDelisted = true
            )
        }
        AppDetailRepository.peekCachedDetail(packageName, repository, savedStars, fromArchive = false)?.let { cached ->
            return cached
        }
        val preview = repository.peekCachedApp(packageName)
            ?.takeUnless { com.ios27.appstore.data.remote.archive.ArchiveAppsClient.isArchiveSource(it.source) }
        if (preview != null) {
            return AppDetailRepository.buildSeedState(
                packageName = packageName,
                app = preview,
                userStarRating = savedStars,
                isInitialLoading = false,
                isEnriching = true
            )
        }
        return AppDetailUiState(
            packageName = packageName,
            isInitialLoading = NetworkMonitor.isOnline.value,
            isEnriching = false,
            userStarRating = savedStars
        )
    }

    private fun readUserRating(): Int =
        runCatching { userRatingPrefs.getInt(packageName, 0).coerceIn(0, 5) }.getOrDefault(0)

    /** Persists the user's local 1–5 star rating for this package and updates [uiState]. */
    fun setUserRating(stars: Int) {
        val clamped = stars.coerceIn(0, 5)
        runCatching {
            userRatingPrefs.edit().putInt(packageName, clamped).apply()
        }
        AppDetailRepository.updateCachedUserRating(packageName, clamped)
        _uiState.update { it.copy(userStarRating = clamped) }
    }

    /** Records a permanently failed screenshot URL so its slot collapses immediately. */
    fun reportScreenshotFailed(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val rawClean = rawPlayImageUrl(clean)
        val matchedUrls = LinkedHashSet<String>().apply { add(clean) }
        _uiState.update { current ->
            val filtered = current.screenshots.filterNot { media ->
                val matches = media.url == clean ||
                    media.fallbackUrl == clean ||
                    media.nonWebpFallbackUrl == clean ||
                    rawPlayImageUrl(media.url) == rawClean
                if (matches) matchedUrls.add(media.url)
                matches
            }
            if (filtered.size == current.screenshots.size) current
            else current.copy(screenshots = filtered)
        }
        _failedScreenshotUrls.update { prev -> prev + matchedUrls }
    }

    /** Updates decoded Coil dimensions for a screenshot entry lacking intrinsic dimensions. */
    fun reportScreenshotDimensions(url: String, width: Int, height: Int) {
        val clean = url.trim()
        if (clean.isEmpty() || width <= 0 || height <= 0) return
        val rawClean = rawPlayImageUrl(clean)
        var updatedAny = false
        _uiState.update { current ->
            var changed = false
            val nextShots = current.screenshots.map { media ->
                val matches = media.url == clean ||
                    media.fallbackUrl == clean ||
                    media.nonWebpFallbackUrl == clean ||
                    rawPlayImageUrl(media.url) == rawClean
                if (matches && (media.aspectRatio == null || media.width <= 0 || media.height <= 0)) {
                    changed = true
                    media.copy(
                        width = width,
                        height = height,
                        orientation = AppDetailRepository.resolveScreenshotOrientation(width, height),
                        aspectRatio = width.toFloat() / height.toFloat()
                    )
                } else {
                    media
                }
            }
            if (changed) {
                updatedAny = true
                current.copy(screenshots = nextShots)
            } else {
                current
            }
        }
        if (updatedAny) {
            AppDetailRepository.updateCachedScreenshotDimensions(packageName, clean, width, height)
        }
    }

    /** Loads the next page of authenticated Google Play reviews with single-flight protection. */
    fun loadMoreReviews() {
        val cur = _uiState.value
        val nextToken = cur.reviewsNextPageToken?.trim()?.takeIf { it.isNotBlank() }
        if (cur.isLoadingMoreReviews || nextToken.isNullOrBlank()) return
        if (!reviewPageLoading.compareAndSet(false, true)) return

        _uiState.update { it.copy(isLoadingMoreReviews = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (newReviews, newNextToken) = AppDetailRepository.loadMoreReviews(
                    packageName = packageName,
                    nextPageToken = nextToken,
                    repository = repository
                )
                var mergedList: List<DetailedReview> = emptyList()
                _uiState.update { state ->
                    mergedList = deduplicateReviews(state.reviews + newReviews)
                    state.copy(
                        reviews = mergedList,
                        reviewsNextPageToken = newNextToken,
                        hasMoreReviews = !newNextToken.isNullOrBlank(),
                        isLoadingMoreReviews = false
                    )
                }
                AppDetailRepository.updateCachedReviews(packageName, mergedList, newNextToken)
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isLoadingMoreReviews = false) }
                throw ce
            } catch (_: Throwable) {
                _uiState.update { it.copy(isLoadingMoreReviews = false) }
            } finally {
                reviewPageLoading.set(false)
            }
        }
    }

    /** Translates [review] into [targetLangCode] (or the current preferred language) on demand. */
    fun translateReview(review: DetailedReview, targetLangCode: String? = null) {
        val lang = TranslationRepository.findLanguage(
            targetLangCode?.takeIf { it.isNotBlank() } ?: preferredTranslateLangCode.value
        )
        TranslationRepository.peekCachedReviewTranslation(review.id, lang.code)?.let { cached ->
            translationJobs.remove(review.id)?.cancel()
            _reviewTranslations.update { map ->
                map + (
                    review.id to ReviewTranslationState(
                        reviewId = review.id,
                        targetLangCode = lang.code,
                        targetLangName = lang.name,
                        isTranslating = false,
                        showTranslated = true,
                        translatedTitle = cached.translatedTitle,
                        translatedComment = cached.translatedComment,
                        translatedDeveloperReply = cached.translatedDeveloperReply,
                        isRtl = lang.isRtl,
                        errorMessage = null
                    )
                )
            }
            return
        }

        translationJobs.remove(review.id)?.cancel()
        _reviewTranslations.update { map ->
            map + (
                review.id to ReviewTranslationState(
                    reviewId = review.id,
                    targetLangCode = lang.code,
                    targetLangName = lang.name,
                    isTranslating = true,
                    showTranslated = true,
                    isRtl = lang.isRtl,
                    errorMessage = null
                )
            )
        }

        val job = viewModelScope.launch(Dispatchers.IO) {
            val result = TranslationRepository.translateReviewParts(
                reviewId = review.id,
                title = review.title,
                comment = review.comment,
                developerReply = review.developerReplyText,
                targetLangCode = lang.code
            )
            result.fold(
                onSuccess = { translated ->
                    _reviewTranslations.update { map ->
                        map + (
                            review.id to ReviewTranslationState(
                                reviewId = review.id,
                                targetLangCode = lang.code,
                                targetLangName = lang.name,
                                isTranslating = false,
                                showTranslated = true,
                                translatedTitle = translated.translatedTitle,
                                translatedComment = translated.translatedComment,
                                translatedDeveloperReply = translated.translatedDeveloperReply,
                                isRtl = lang.isRtl,
                                errorMessage = null
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _reviewTranslations.update { map ->
                        map + (
                            review.id to ReviewTranslationState(
                                reviewId = review.id,
                                targetLangCode = lang.code,
                                targetLangName = lang.name,
                                isTranslating = false,
                                showTranslated = false,
                                isRtl = lang.isRtl,
                                errorMessage = err.message ?: AppLanguageManager.createLocalizedContext(appCtx)
                                    .getString(R.string.ratings_translation_unavailable)
                            )
                        )
                    }
                }
            )
        }
        translationJobs[review.id] = job
    }

    /**
     * Toggles between translated text and the original review in 0ms when already translated
     * in the preferred language, or fetches a fresh translation when needed.
     */
    fun toggleReviewTranslation(review: DetailedReview) {
        val preferredLang = TranslationRepository.findLanguage(preferredTranslateLangCode.value).code
        val current = _reviewTranslations.value[review.id]
        if (current != null && !current.isTranslating && current.errorMessage == null) {
            val hasPayload = !current.translatedComment.isNullOrBlank() ||
                !current.translatedTitle.isNullOrBlank()
            if (current.showTranslated && hasPayload) {
                _reviewTranslations.update { map ->
                    map + (review.id to current.copy(showTranslated = false))
                }
                return
            }
            if (!current.showTranslated &&
                hasPayload &&
                current.targetLangCode.equals(preferredLang, ignoreCase = true)
            ) {
                _reviewTranslations.update { map ->
                    map + (review.id to current.copy(showTranslated = true))
                }
                return
            }
        }
        translateReview(review, preferredLang)
    }

    /** Persists [code] as the preferred translation language and optionally translates [translateReviewNow]. */
    fun selectPreferredTranslateLanguage(code: String, translateReviewNow: DetailedReview? = null) {
        SettingsRepository.setPreferredTranslateLanguage(appCtx, code)
        if (translateReviewNow != null) {
            translateReview(translateReviewNow, code)
        }
    }

    /** Toggles [code] in the user's persisted favorite translation languages. */
    fun toggleFavoriteTranslateLanguage(code: String) {
        SettingsRepository.toggleFavoriteTranslateLanguage(appCtx, code)
    }

    /** Overrides the download mirror for this app detail session (`null` = Auto). */
    fun selectMirror(source: DownloadSourceId?) {
        _selectedMirrorOverride.value = source
        if (source != null) {
            MirrorPingService.invalidateCachedUnavailable(packageName, source)
            if (_mirrorProbes.value[source]?.reachable == false) {
                _mirrorProbes.update { it - source }
            }
        }
    }

    /**
     * Probes all real download mirrors concurrently on [Dispatchers.IO] when the user
     * opens the Mirror Picker popup or taps refresh inside it.
     */
    fun probeMirrors(forceRefresh: Boolean = false) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        if (!forceRefresh) {
            val cached = MirrorPingService.getCachedProbeResults(pkg)
            if (cached != null) {
                mirrorProbeGeneration.incrementAndGet()
                mirrorProbeJob?.cancel()
                _mirrorProbes.value = cached
                _isProbingMirrors.value = false
                return
            }
        }
        val probeGen = mirrorProbeGeneration.incrementAndGet()
        mirrorProbeJob?.cancel()
        _isProbingMirrors.value = true
        _mirrorProbes.value = DownloadSourceId.entries.associateWith { source ->
            MirrorProbeResult(
                source = source,
                pingMs = null,
                status = MirrorPingStatus.CHECKING,
                detail = null,
                reachable = false
            )
        }
        mirrorProbeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val results = MirrorPingService.probeMirrorsForApp(appCtx, pkg, forceRefresh = forceRefresh)
                if (mirrorProbeGeneration.get() == probeGen) {
                    _mirrorProbes.value = results
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (mirrorProbeGeneration.get() == probeGen) {
                    _mirrorProbes.update { current ->
                        DownloadSourceId.entries.associateWith { source ->
                            current[source]?.takeIf { it.status != MirrorPingStatus.CHECKING }
                                ?: MirrorProbeResult(
                                    source = source,
                                    pingMs = null,
                                    status = MirrorPingStatus.UNAVAILABLE,
                                    detail = AppLanguageManager.createLocalizedContext(appCtx)
                                        .getString(R.string.mirror_unavailable),
                                    reachable = false
                                )
                        }
                    }
                }
            } finally {
                if (mirrorProbeGeneration.get() == probeGen) {
                    _isProbingMirrors.value = false
                }
            }
        }
    }

    /** Forces a fresh live reload from Play, bypassing any cached detail snapshot. */
    fun refresh(clearStaleContent: Boolean = false) {
        if (!NetworkMonitor.isOnline.value) {
            _uiState.update {
                it.copy(
                    isInitialLoading = false,
                    isEnriching = false
                )
            }
            return
        }
        AppDetailRepository.invalidate(packageName)
        _failedScreenshotUrls.value = emptySet()
        if (clearStaleContent) {
            _reviewTranslations.value = emptyMap()
            _uiState.value = AppDetailUiState(
                packageName = packageName,
                isInitialLoading = true,
                isEnriching = false,
                isNotFound = false,
                userStarRating = readUserRating()
            )
            startLoad(forceRefresh = true, hasSeededState = false)
        } else {
            _uiState.update { current ->
                current.copy(
                    isInitialLoading = current.title.isBlank() && !current.isNotFound,
                    isEnriching = true,
                    isNotFound = false
                )
            }
            startLoad(forceRefresh = true, hasSeededState = _uiState.value.title.isNotBlank())
        }
    }

    private fun startLoad(forceRefresh: Boolean, hasSeededState: Boolean) {
        loadJob?.cancel()
        if (!NetworkMonitor.isOnline.value) {
            _uiState.update { current ->
                current.copy(
                    isInitialLoading = false,
                    isEnriching = false
                )
            }
            return
        }
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                AppDetailRepository.loadFullProductDetail(
                    packageName = packageName,
                    repository = repository,
                    userStarRating = readUserRating(),
                    forceRefresh = forceRefresh,
                    hasSeededState = hasSeededState,
                    fromArchive = isOpenedFromArchive
                ) { nextState ->
                    if (nextState.isArchivedSource && !nextState.isEnriching && nextState.appInfo.isInstalled) {
                        com.ios27.appstore.installer.root.InstallSourceTracker.markPackageArchiveClassification(
                            context = appCtx,
                            packageName = packageName,
                            isArchivedDelisted = nextState.isArchivedDelisted
                        )
                    }
                    if (!nextState.isInitialLoading &&
                        !nextState.isNotFound &&
                        !nextState.isArchivedDelisted &&
                        (nextState.appInfo.versionCode > 0L || nextState.appInfo.versionName.isNotBlank())
                    ) {
                        val isInstalledNow = nextState.appInfo.isInstalled ||
                            InstalledPackageMonitor.currentInstalledVersions()?.containsKey(packageName) == true
                        if (isInstalledNow) {
                            com.ios27.appstore.data.repository.UpdatesRepository.observeRemoteAppVersion(
                                context = appCtx,
                                remoteApp = nextState.appInfo
                            )
                        }
                    }
                    val latestStars = readUserRating()
                    val failed = _failedScreenshotUrls.value
                    val filteredShots = if (failed.isEmpty()) {
                        nextState.screenshots
                    } else {
                        val failedRaw = failed.mapTo(HashSet()) { rawPlayImageUrl(it) }
                        nextState.screenshots.filterNot { media ->
                            media.url in failed ||
                                media.fallbackUrl in failed ||
                                media.nonWebpFallbackUrl in failed ||
                                rawPlayImageUrl(media.url) in failedRaw
                        }
                    }
                    _uiState.value = nextState.copy(
                        userStarRating = latestStars,
                        screenshots = filteredShots
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update { current ->
                    current.copy(
                        isInitialLoading = false,
                        isEnriching = false,
                        screenshotsLoaded = true,
                        reviewsLoaded = true,
                        isNotFound = current.title.isBlank()
                    )
                }
            }
        }
    }

    private fun observeRegionAndAccountChanges() {
        viewModelScope.launch {
            combine(
                SettingsRepository.regionChangeCounter,
                GooglePlayAuthManager.accountChangeVersion
            ) { regionVer, accountVer -> regionVer to accountVer }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refresh(clearStaleContent = true)
                }
        }
    }

    private fun observeInstalledPackageChanges() {
        val playRepo = repository as? PlayAppRepository
        viewModelScope.launch(Dispatchers.Default) {
            combine(
                InstalledPackageMonitor.installedVersions,
                InstalledPackageMonitor.launchablePackages
            ) { versions, launchable -> versions to launchable }
                .drop(1)
                .collect { (versions, launchable) ->
                    _uiState.update { current ->
                        if (current.appInfo.packageName.isBlank()) {
                            current
                        } else {
                            fun resolveApp(item: com.ios27.appstore.data.model.AppInfo): com.ios27.appstore.data.model.AppInfo {
                                val resolved = playRepo?.resolveInstallState(item) ?: item
                                val pkg = resolved.packageName
                                val installedNow = pkg in versions || pkg in launchable
                                return if (installedNow && !resolved.isInstalled) {
                                    resolved.copy(
                                        isInstalled = true,
                                        installState = if (resolved.installState == com.ios27.appstore.data.model.InstallState.UPDATE) {
                                            com.ios27.appstore.data.model.InstallState.UPDATE
                                        } else {
                                            com.ios27.appstore.data.model.InstallState.OPEN
                                        }
                                    )
                                } else if (!installedNow && resolved.isInstalled && InstalledPackageMonitor.isLoaded) {
                                    resolved.copy(
                                        isInstalled = false,
                                        installState = com.ios27.appstore.data.model.InstallState.GET
                                    )
                                } else {
                                    resolved
                                }
                            }
                            current.copy(
                                appInfo = resolveApp(current.appInfo),
                                moreByDeveloper = current.moreByDeveloper.map(::resolveApp),
                                youMightAlsoLike = current.youMightAlsoLike.map(::resolveApp)
                            )
                        }
                    }
                }
        }
    }

    private fun deduplicateReviews(reviews: List<DetailedReview>): List<DetailedReview> {
        if (reviews.size <= 1) return reviews
        val seenIds = HashSet<String>(reviews.size)
        val seenContent = HashSet<Pair<String, String>>(reviews.size)
        val out = ArrayList<DetailedReview>(reviews.size)
        for (review in reviews) {
            val id = review.id.trim()
            if (id.isNotEmpty() && !seenIds.add(id)) continue
            val authorNorm = review.authorName.trim().lowercase(Locale.US)
            val bodyNorm = (review.title.trim() + "|" + review.comment.trim()).lowercase(Locale.US)
            if (bodyNorm != "|" && !seenContent.add(authorNorm to bodyNorm)) continue
            out += review
        }
        return out
    }

    companion object {
        private const val PREFS_USER_RATINGS = "app_detail_user_ratings"

        fun provideFactory(
            packageName: String,
            repository: AppRepository,
            context: Context
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(AppDetailViewModel::class.java)) {
                    return AppDetailViewModel(
                        packageName = packageName,
                        repository = repository,
                        appContext = context.applicationContext
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
