package com.ios27.appstore.notifications

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.formatAppCategoryLabel
import com.ios27.appstore.data.model.formatGameGenreLabel
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.CrossTabDiskReader
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.PlayAppRepository
import com.ios27.appstore.data.repository.RepositoryProvider
import com.ios27.appstore.data.repository.TodayFeedRepository
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.CategoryLocalizer
import com.ios27.appstore.data.settings.SettingsRepository
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Formatted notification payload produced by [SmartRecommendationEngine]. */
data class RecommendationNotificationCopy(
    val app: AppInfo,
    val title: String,
    val body: String,
    val isPersonalized: Boolean,
    val sourceApp: AppInfo? = null
)

/**
 * Selects high-quality personalized (~65% weight) or curated spotlight (~35% weight)
 * app/game recommendations off the main thread while honoring installed exclusions,
 * `>= 4.1★` rating gates, 30-day per-package cooldowns, and quiet-hours scheduling.
 */
object SmartRecommendationEngine {
    private const val TAG = "SmartRecommendationEngine"
    const val RECOMMENDATION_NOTIFICATION_ID = 29_900
    const val MIN_RATING = 4.1f
    const val MIN_DELAY_HOURS = 14L
    const val MAX_DELAY_HOURS = 34L
    private const val QUIET_START_HOUR = 23
    private const val QUIET_END_HOUR_EXCLUSIVE = 9
    private const val MORNING_WINDOW_START_HOUR = 9
    private const val PERSONALIZED_PROBABILITY = 0.65
    private const val FETCH_TIMEOUT_MS = 10_000L

    /**
     * Selects an eligible recommendation and posts it on [NotificationChannels.CHANNEL_RECOMMENDATIONS].
     * Returns `true` if a notification was posted.
     */
    suspend fun selectAndPostNotification(
        context: Context,
        random: Random = Random.Default
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!SettingsRepository.settings.value.recommendationNotificationsEnabled) return@withContext false
        if (!NotificationPermissionHelper.isPermissionGranted(appContext)) return@withContext false
        NotificationChannels.ensureCreated(appContext)

        val nowMillis = System.currentTimeMillis()
        val profile = UserTasteProfileStore.load(appContext.filesDir)
        val installedList = if (InstalledAppsRepository.hasCompletedInitialScan &&
            InstalledAppsRepository.installedApps.value.isNotEmpty()
        ) {
            InstalledAppsRepository.installedApps.value
        } else {
            runCatching { InstalledAppsRepository.scanInstalledAppsBlocking(appContext) }
                .getOrDefault(InstalledAppsRepository.installedApps.value)
        }

        val installedPackages = HashSet<String>(installedList.size + 16).apply {
            add(appContext.packageName)
            installedList.forEach { add(it.packageName) }
            InstalledPackageMonitor.currentInstalledVersions()?.keys?.forEach(::add)
        }

        val preferredCategories = UserTasteProfileStore.preferredCategories(profile)
        val gameAffinity = UserTasteProfileStore.gameAffinityRatio(profile)
        val prefersGames: Boolean? = when {
            profile.signals.isEmpty() && installedList.isEmpty() -> null
            gameAffinity >= 0.6f -> true
            gameAffinity <= 0.4f -> false
            else -> null
        }

        val repo = runCatching { RepositoryProvider.repository(appContext) }.getOrNull()
            ?: return@withContext false

        val hasTasteOrInstalled = profile.signals.isNotEmpty() || installedList.isNotEmpty()
        val preferPersonalized = hasTasteOrInstalled && random.nextDouble() < PERSONALIZED_PROBABILITY

        var copy: RecommendationNotificationCopy? = null
        if (preferPersonalized) {
            copy = selectPersonalizedCopy(
                context = appContext,
                repo = repo,
                profile = profile,
                installedList = installedList,
                installedPackages = installedPackages,
                nowMillis = nowMillis,
                random = random
            )
        }

        if (copy == null) {
            copy = selectCuratedSpotlightCopy(
                context = appContext,
                repo = repo,
                profile = profile,
                installedPackages = installedPackages,
                preferredCategories = preferredCategories,
                prefersGames = prefersGames,
                nowMillis = nowMillis,
                random = random
            )
        }

        // Last-resort personalized attempt if spotlight was empty and we hadn't tried personalized yet.
        if (copy == null && !preferPersonalized && hasTasteOrInstalled) {
            copy = selectPersonalizedCopy(
                context = appContext,
                repo = repo,
                profile = profile,
                installedList = installedList,
                installedPackages = installedPackages,
                nowMillis = nowMillis,
                random = random
            )
        }

        val selected = copy ?: return@withContext false
        val iconBitmap = withTimeoutOrNull(2_500L) {
            DownloadNotificationHelper.loadIconBitmapBlocking(
                appContext,
                selected.app.packageName,
                selected.app.iconUrl
            )
        }
        val tapIntent = NotificationPermissionHelper.createOpenAppDetailPendingIntent(
            appContext,
            selected.app.packageName,
            RECOMMENDATION_NOTIFICATION_ID
        )
        val notification = DownloadNotificationHelper.buildBaseNotification(
            context = appContext,
            channelId = NotificationChannels.CHANNEL_RECOMMENDATIONS,
            smallIconRes = R.drawable.ic_stat_android_head,
            title = selected.title,
            body = selected.body,
            largeIcon = iconBitmap,
            ongoing = false,
            autoCancel = true,
            silent = false,
            contentIntent = tapIntent
        )
            .setStyle(NotificationCompat.BigTextStyle().bigText(selected.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        DownloadNotificationHelper.notifyDirect(appContext, RECOMMENDATION_NOTIFICATION_ID, notification)
        UserTasteProfileStore.markNotified(appContext.filesDir, selected.app.packageName, nowMillis)
        true
    }

    private suspend fun selectPersonalizedCopy(
        context: Context,
        repo: com.ios27.appstore.data.repository.AppRepository,
        profile: UserTasteProfile,
        installedList: List<InstalledAppItem>,
        installedPackages: Set<String>,
        nowMillis: Long,
        random: Random
    ): RecommendationNotificationCopy? {
        val sourceApp = pickPersonalizedSourceApp(
            signals = profile.signals,
            installedApps = installedList,
            randomUnit = random.nextDouble()
        ) ?: return null

        val playRepo = repo as? PlayAppRepository
        val clusterCandidates: List<AppInfo> = if (playRepo != null) {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                val clusters = runCatching {
                    playRepo.playSource().fetchRelatedClusters(sourceApp.packageName)
                }.getOrDefault(emptyList())
                val similarListings = clusters
                    .filterNot { AppDetailRepository.isDeveloperCluster(it.title, emptyList(), sourceApp.developer) }
                    .ifEmpty { clusters }
                    .flatMap { it.listings }
                    .distinctBy { it.data.packageName }
                    .take(24)
                if (similarListings.isNotEmpty()) {
                    runCatching { playRepo.mapRelatedListings(similarListings) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }.orEmpty()
        } else {
            emptyList()
        }

        val rawCandidates = clusterCandidates.ifEmpty {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                runCatching { repo.relatedApps(sourceApp) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val ranked = filterAndRankCandidates(
            candidates = rawCandidates,
            installedPackages = installedPackages,
            excludedPackages = setOf(sourceApp.packageName),
            alreadyNotifiedTimestamps = profile.alreadyNotifiedTimestamps,
            nowMillis = nowMillis,
            preferredCategories = listOfNotNull(
                sourceApp.category.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
            ) + UserTasteProfileStore.preferredCategories(profile),
            prefersGames = isGameItem(sourceApp),
            minRating = MIN_RATING
        )
        if (ranked.isEmpty()) return null
        val pickIdx = random.nextInt(minOf(3, ranked.size))
        return formatPersonalizedNotification(
            recommended = ranked[pickIdx],
            sourceApp = sourceApp,
            useAlternateTitle = random.nextBoolean(),
            context = context
        )
    }

    private suspend fun selectCuratedSpotlightCopy(
        context: Context,
        repo: com.ios27.appstore.data.repository.AppRepository,
        profile: UserTasteProfile,
        installedPackages: Set<String>,
        preferredCategories: List<String>,
        prefersGames: Boolean?,
        nowMillis: Long,
        random: Random
    ): RecommendationNotificationCopy? {
        val pool = ArrayList<AppInfo>()
        runCatching { pool += CrossTabDiskReader.readVerifiedPlayPool(context.filesDir) }
        runCatching {
            val todaySnapshot = TodayFeedRepository(context, repo).loadDiskSnapshot()
            if (todaySnapshot != null) {
                todaySnapshot.leadHeroCard?.app?.let { pool += it }
                todaySnapshot.compactSpotlightCard?.app?.let { pool += it }
                todaySnapshot.todaysTopEvents.forEach { pool += it.app }
                pool += todaySnapshot.popularApps
                pool += todaySnapshot.discoverArcadeApps
                pool += todaySnapshot.poweredByAiApps
                pool += todaySnapshot.essentialDailyApps
            }
        }

        var ranked = filterAndRankCandidates(
            candidates = pool,
            installedPackages = installedPackages,
            excludedPackages = emptySet(),
            alreadyNotifiedTimestamps = profile.alreadyNotifiedTimestamps,
            nowMillis = nowMillis,
            preferredCategories = preferredCategories,
            prefersGames = prefersGames,
            minRating = MIN_RATING
        )

        if (ranked.isEmpty()) {
            val livePool = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                val out = ArrayList<AppInfo>()
                runCatching { out += repo.getFeatured().map { it.app } }
                runCatching { out += repo.browseFeed("top_free", null).apps }
                runCatching { out += repo.browseFeed("top_free_games", null).apps }
                if (out.isEmpty()) {
                    runCatching { out += repo.getTopFree("", games = false) }
                    runCatching { out += repo.getTopFree("", games = true) }
                }
                out
            }.orEmpty()
            ranked = filterAndRankCandidates(
                candidates = livePool,
                installedPackages = installedPackages,
                excludedPackages = emptySet(),
                alreadyNotifiedTimestamps = profile.alreadyNotifiedTimestamps,
                nowMillis = nowMillis,
                preferredCategories = preferredCategories,
                prefersGames = prefersGames,
                minRating = MIN_RATING
            )
        }

        if (ranked.isEmpty()) return null
        val pickIdx = random.nextInt(minOf(4, ranked.size))
        return formatFeaturedNotification(
            recommended = ranked[pickIdx],
            useSpotlightTitle = random.nextBoolean(),
            context = context
        )
    }

    /**
     * Pure candidate filter and relevance ranker:
     * excludes installed packages, [excludedPackages], 30-day cooldown entries, paid apps,
     * and entries below [minRating] (`>= 4.1★`), ranking matching categories/affinity highest.
     */
    internal fun filterAndRankCandidates(
        candidates: List<AppInfo>,
        installedPackages: Set<String>,
        excludedPackages: Set<String> = emptySet(),
        alreadyNotifiedTimestamps: Map<String, Long> = emptyMap(),
        nowMillis: Long,
        preferredCategories: List<String> = emptyList(),
        prefersGames: Boolean? = null,
        minRating: Float = MIN_RATING
    ): List<AppInfo> {
        if (candidates.isEmpty()) return emptyList()
        val normalizedPreferred = preferredCategories
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }

        return candidates
            .asSequence()
            .filter { app ->
                val pkg = app.packageName.trim()
                pkg.isNotEmpty() &&
                    pkg !in installedPackages &&
                    pkg !in excludedPackages &&
                    !UserTasteProfileStore.isInCooldown(pkg, alreadyNotifiedTimestamps, nowMillis) &&
                    app.isFree &&
                    app.rawPriceMicros <= 0L &&
                    app.name.isNotBlank() &&
                    !app.name.equals(pkg, ignoreCase = true) &&
                    app.rating >= minRating
            }
            .distinctBy { it.packageName }
            .sortedByDescending { app ->
                val catUpper = app.category.trim().uppercase(Locale.US)
                val catIdx = normalizedPreferred.indexOf(catUpper)
                val categoryBoost = when {
                    catIdx == 0 -> 24.0
                    catIdx in 1..2 -> 14.0
                    catIdx > 2 -> 8.0
                    else -> 0.0
                }
                val gameBoost = if (prefersGames != null && isGameItem(app) == prefersGames) 8.0 else 0.0
                val ratingScore = (app.rating - minRating).coerceAtLeast(0f) * 12.0
                val popularity = showcasePopularityScore(app)
                categoryBoost + gameBoost + ratingScore + popularity
            }
            .toList()
    }

    /** Picks a high-signal source app/game from [signals] or falls back to [installedApps]. */
    internal fun pickPersonalizedSourceApp(
        signals: List<UserTasteSignal>,
        installedApps: List<InstalledAppItem>,
        randomUnit: Double = 0.0
    ): AppInfo? {
        val unit = randomUnit.coerceIn(0.0, 0.9999999)
        if (signals.isNotEmpty()) {
            val topPool = signals.take(6)
            val chosen = topPool[(unit * topPool.size).toInt().coerceIn(0, topPool.lastIndex)]
            return AppInfo(
                packageName = chosen.packageName,
                name = chosen.title.ifBlank { chosen.packageName },
                category = chosen.category,
                rating = 4.5f
            )
        }
        val userApps = installedApps
            .sortedByDescending {
                (if (it.installedByThisStore) 2 else 0) + (if (it.isGame) 1 else 0)
            }
            .take(8)
        if (userApps.isEmpty()) return null
        val chosen = userApps[(unit * userApps.size).toInt().coerceIn(0, userApps.lastIndex)]
        return AppInfo(
            packageName = chosen.packageName,
            name = chosen.appName.ifBlank { chosen.packageName },
            category = if (chosen.isGame) "GAME" else "",
            rating = 4.5f
        )
    }

    /** Formats personalized copy (`"Because you liked <App>"` / `"Fans of <App> also love"`). */
    @JvmOverloads
    internal fun formatPersonalizedNotification(
        recommended: AppInfo,
        sourceApp: AppInfo,
        useAlternateTitle: Boolean = false,
        context: Context? = null
    ): RecommendationNotificationCopy {
        val locCtx = context?.let { AppLanguageManager.createLocalizedContext(it) }
        val sourceTitle = cleanDisplayName(sourceApp.name).ifBlank { sourceApp.name }
        val recTitle = cleanDisplayName(recommended.name).ifBlank { recommended.name }
        val title = if (useAlternateTitle) {
            locCtx?.getString(R.string.notif_rec_fans_also_love, sourceTitle)
                ?: "Fans of $sourceTitle also love"
        } else {
            locCtx?.getString(R.string.notif_rec_because_you_liked, sourceTitle)
                ?: "Because you liked $sourceTitle"
        }
        val tagline = resolveTagline(recommended, recTitle, locCtx)
        val ratingStr = String.format(Locale.US, "%.1f", recommended.rating.coerceIn(0f, 5f))
        return RecommendationNotificationCopy(
            app = recommended,
            title = title,
            body = "$recTitle — $tagline · ★ $ratingStr",
            isPersonalized = true,
            sourceApp = sourceApp
        )
    }

    /** Formats curated spotlight copy (`"Featured Spotlight: <App>"` / `"Featured App/Game You Might Enjoy"`). */
    @JvmOverloads
    internal fun formatFeaturedNotification(
        recommended: AppInfo,
        useSpotlightTitle: Boolean = true,
        context: Context? = null
    ): RecommendationNotificationCopy {
        val locCtx = context?.let { AppLanguageManager.createLocalizedContext(it) }
        val recTitle = cleanDisplayName(recommended.name).ifBlank { recommended.name }
        val isGame = isGameItem(recommended)
        val tagline = resolveTagline(recommended, recTitle, locCtx)
        val ratingStr = String.format(Locale.US, "%.1f", recommended.rating.coerceIn(0f, 5f))
        val title = if (useSpotlightTitle) {
            locCtx?.getString(R.string.notif_rec_featured_spotlight, recTitle)
                ?: "Featured Spotlight: $recTitle"
        } else if (isGame) {
            locCtx?.getString(R.string.notif_rec_featured_game)
                ?: "Featured Game You Might Enjoy"
        } else {
            locCtx?.getString(R.string.notif_rec_featured_app)
                ?: "Featured App You Might Enjoy"
        }
        val body = if (useSpotlightTitle) {
            "$tagline · ★ $ratingStr"
        } else {
            "$recTitle — $tagline · ★ $ratingStr"
        }
        return RecommendationNotificationCopy(
            app = recommended,
            title = title,
            body = body,
            isPersonalized = false,
            sourceApp = null
        )
    }

    /**
     * Maps [randomUnit] in `[0.0, 1.0)` to a `14..34` hour delay (with jittered minutes).
     * If the target timestamp lands in local quiet night hours (`23:00..08:59`), nudges it
     * forward into the morning window (`09:00..11:59` local time).
     */
    fun computeNextDelayMillis(
        nowMillis: Long,
        randomUnit: Double,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val clamped = randomUnit.coerceIn(0.0, 0.9999999)
        val minMinutes = MIN_DELAY_HOURS * 60L
        val spanMinutes = (MAX_DELAY_HOURS - MIN_DELAY_HOURS) * 60L
        val totalMinutes = minMinutes + (clamped * spanMinutes).roundToLong().coerceIn(0L, spanMinutes)
        val rawDelayMillis = totalMinutes * 60_000L
        val rawTargetMillis = nowMillis + rawDelayMillis

        val targetZoned = Instant.ofEpochMilli(rawTargetMillis).atZone(zoneId)
        val hour = targetZoned.hour
        if (hour < QUIET_END_HOUR_EXCLUSIVE || hour >= QUIET_START_HOUR) {
            val morningDate = if (hour >= QUIET_START_HOUR) {
                targetZoned.toLocalDate().plusDays(1L)
            } else {
                targetZoned.toLocalDate()
            }
            val morningHour = MORNING_WINDOW_START_HOUR + ((clamped * 3.0).toInt().coerceIn(0, 2))
            val morningMinute = ((clamped * 1_000.0).toInt() % 60).coerceIn(0, 59)
            val morningZoned = ZonedDateTime.of(
                morningDate,
                LocalTime.of(morningHour, morningMinute),
                zoneId
            )
            return (morningZoned.toInstant().toEpochMilli() - nowMillis)
                .coerceAtLeast(rawDelayMillis)
        }
        return rawDelayMillis
    }

    private fun resolveTagline(app: AppInfo, cleanTitle: String, locCtx: Context? = null): String {
        val cleanSummary = app.summary
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        val usable = cleanSummary.takeIf { s ->
            s.length >= 4 && !s.equals(cleanTitle, ignoreCase = true) && !s.equals(app.name, ignoreCase = true)
        }
        if (usable != null) {
            return if (usable.length <= 54) usable else usable.take(51).trimEnd() + "…"
        }
        val rawLabel = if (isGameItem(app)) {
            formatGameGenreLabel(app.category)
        } else {
            formatAppCategoryLabel(app.category)
        }
        return if (locCtx != null) CategoryLocalizer.localizeCategoryName(rawLabel, locCtx) else rawLabel
    }

    private fun isGameItem(app: AppInfo): Boolean =
        isGameOnly(app) ||
            app.category.trim().startsWith("GAME_", ignoreCase = true) ||
            app.category.trim().equals("GAME", ignoreCase = true)
}
