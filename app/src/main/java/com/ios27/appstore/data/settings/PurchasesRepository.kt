package com.ios27.appstore.data.settings

import android.content.Context
import android.util.Log
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.session.AuthenticatedSession
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.InstallState
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.OkHttpPlayHttpClient
import com.ios27.appstore.data.remote.play.PlayOfferInfo
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Syncs and persists the active Google Play account's strictly-paid purchase history
 * (`LibraryApi.purchaseHistory` + bulk `AppApi.details` verification) using per-account
 * disk caching (`files/cache/purchases_<sha256_16>.json`) and live install-state updates.
 */
object PurchasesRepository {
    private const val TAG = "PurchasesRepository"
    private const val CACHE_DIR = "cache"
    private const val LEGACY_CACHE_FILE = "purchased_apps_v1.json"
    private const val MAX_HISTORY_PAGES = 20
    private const val VERIFY_CHUNK_SIZE = 50
    private const val SYNC_COOLDOWN_MS = 3L * 60L * 1000L

    private val NUMERIC_TOKEN_REGEX = Regex("[0-9]+(?:[.,\\s\\u00A0][0-9]+)*")
    private val NEGATIVE_PRICE_REGEX = Regex("(^|\\s)-[^0-9\\n]*[0-9]")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)
    private val syncMutex = Mutex()
    private val httpEngine by lazy { OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient) }

    @Volatile
    private var currentAccountKey: String? = null

    private val _state = MutableStateFlow(PurchasesUiState())
    val state: StateFlow<PurchasesUiState> = _state.asStateFlow()

    private val _ownedPackages = MutableStateFlow<Set<String>>(emptySet())
    val ownedPackages: StateFlow<Set<String>> = _ownedPackages.asStateFlow()

    /**
     * Loads the active account's cached paid purchases from disk off the main thread,
     * deletes any legacy unkeyed cache file, and subscribes to
     * [InstalledPackageMonitor.launchablePackages] for live OPEN/CLOUD updates.
     */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return
        InstalledPackageMonitor.ensureStarted(appContext)
        scope.launch {
            deleteLegacyCache(appContext)
            val activeKey = currentAccountKey ?: resolveActiveAccountKey(appContext)
            if (activeKey != null && currentAccountKey == null) {
                currentAccountKey = activeKey
            }
            val effectiveKey = currentAccountKey
            if (effectiveKey != null) {
                loadCacheIntoStateIfEmpty(appContext, effectiveKey)
            }
            InstalledPackageMonitor.launchablePackages.collectLatest { installed ->
                _state.update { current ->
                    if (current.items.isEmpty()) current
                    else current.copy(items = applyLaunchableState(current.items, installed))
                }
            }
        }
    }

    /**
     * Switches the active purchase state to [accountKey], clearing in-memory items
     * immediately and loading only that account's per-account cache file (or staying
     * empty cleanly when signed out).
     */
    fun onActiveAccountChanged(context: Context, accountKey: String?) {
        val appContext = context.applicationContext
        init(appContext)
        val normalized = normalizeAccountKey(accountKey)
        currentAccountKey = normalized
        _ownedPackages.value = emptySet()
        _state.value = PurchasesUiState()
        if (normalized == null) return

        scope.launch {
            deleteLegacyCache(appContext)
            if (currentAccountKey != normalized) return@launch
            loadCacheIntoStateIfEmpty(appContext, normalized)
        }
    }

    /**
     * Fetches the authenticated user's Google Play paid purchase history with
     * pagination, strict free-app rejection, bulk store price verification, and
     * automatic single 401/403 token refresh retry.
     */
    suspend fun syncPurchasedApps(
        context: Context,
        force: Boolean = false
    ): Result<List<PurchasedAppItem>> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        init(appContext)

        syncMutex.withLock {
            val session = GooglePlayAuthManager.currentAuthenticatedSession(appContext)
            if (session == null) {
                val msg = "Sign in with Google to sync purchased apps & games."
                _state.update { it.copy(isSyncing = false, errorMessage = msg, statusMessage = null) }
                return@withLock Result.failure(IllegalStateException(msg))
            }
            val accountKey = normalizeAccountKey(
                GooglePlayAuthManager.computeAccountId(session.email, session.gsfId)
            ) ?: return@withLock Result.failure(IllegalStateException("Missing account identifier"))

            if (currentAccountKey != accountKey) {
                currentAccountKey = accountKey
                _ownedPackages.value = emptySet()
                _state.value = PurchasesUiState()
                loadCacheIntoStateIfEmpty(appContext, accountKey)
            }

            val current = _state.value
            val now = System.currentTimeMillis()
            if (!force &&
                current.lastSyncedAtMs > 0L &&
                (now - current.lastSyncedAtMs) < SYNC_COOLDOWN_MS &&
                current.items.isNotEmpty()
            ) {
                return@withLock Result.success(current.items)
            }

            _state.update {
                it.copy(
                    isSyncing = true,
                    errorMessage = null,
                    statusMessage = "Syncing Google Play purchases…"
                )
            }

            try {
                val apps = fetchVerifiedPaidPurchasesWithRetry(appContext, session)
                if (currentAccountKey != accountKey) {
                    return@withLock Result.success(emptyList())
                }
                val offersByPkg = if (apps.isNotEmpty()) {
                    runCatching {
                        GooglePlayAuthManager.fetchAuthenticatedBulkOffers(
                            appContext,
                            apps.map { it.packageName }
                        )
                    }.getOrDefault(emptyMap())
                } else {
                    emptyMap()
                }
                val launchable = InstalledPackageMonitor.launchablePackages.value
                val mapped = apps
                    .asSequence()
                    .filter { it.packageName.isNotBlank() }
                    .distinctBy { it.packageName }
                    .filter { isGenuinePaidPurchase(it.isFree, it.price) }
                    .map { app ->
                        mapPurchasedApp(
                            app = app,
                            isInstalled = app.packageName in launchable,
                            offer = offersByPkg[app.packageName]
                        )
                    }
                    .toList()

                val owned = mapped.mapTo(LinkedHashSet(mapped.size)) { it.packageName }
                val statusMsg = if (mapped.isEmpty()) {
                    "No paid purchases found on this Google Play account."
                } else {
                    "Synced ${mapped.size} purchased ${if (mapped.size == 1) "item" else "items"}"
                }
                val syncedAt = System.currentTimeMillis()

                _ownedPackages.value = owned
                _state.value = PurchasesUiState(
                    items = mapped,
                    ownedPackages = owned,
                    isSyncing = false,
                    lastSyncedAtMs = syncedAt,
                    statusMessage = statusMsg,
                    errorMessage = null
                )
                saveToDisk(appContext, accountKey, mapped, syncedAt, statusMsg)
                Result.success(mapped)
            } catch (e: CancellationException) {
                _state.update { it.copy(isSyncing = false) }
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "syncPurchasedApps failed", t)
                val errorText = readableSyncError(t)
                _state.update {
                    it.copy(
                        isSyncing = false,
                        statusMessage = null,
                        errorMessage = errorText
                    )
                }
                Result.failure(t)
            }
        }
    }

    fun clearOnSignOut(context: Context, accountKey: String? = currentAccountKey) {
        val appContext = context.applicationContext
        val normalized = normalizeAccountKey(accountKey)
        currentAccountKey = null
        _ownedPackages.value = emptySet()
        _state.value = PurchasesUiState()
        scope.launch {
            deleteLegacyCache(appContext)
            if (normalized != null) {
                runCatching { cacheFileForAccount(appContext, normalized).delete() }
            }
        }
    }

    /**
     * Pure predicate returning `true` ONLY when [isFree] is `false` AND [rawPrice] is
     * non-blank, not `"Free"`, not `"0"`, and parses to a strictly positive numeric value `> 0.0`
     * (rejecting `"$0.00"`, `"€0,00"`, `"IQD 0"`, `""`, `"Free"`, `"Purchased"`, etc.).
     */
    fun isGenuinePaidPurchase(isFree: Boolean, rawPrice: String?): Boolean {
        if (isFree) return false
        val trimmed = rawPrice?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (trimmed.equals("Free", ignoreCase = true)) return false
        if (trimmed == "0") return false
        if (NEGATIVE_PRICE_REGEX.containsMatchIn(trimmed)) return false

        val token = NUMERIC_TOKEN_REGEX.find(trimmed)?.value ?: return false
        val parsed = parsePositivePriceNumber(token) ?: return false
        return parsed > 0.0
    }

    private fun parsePositivePriceNumber(token: String): Double? {
        val compact = token.replace(" ", "").replace("\u00A0", "")
        if (compact.isEmpty()) return null
        val lastDot = compact.lastIndexOf('.')
        val lastComma = compact.lastIndexOf(',')
        val normalized = when {
            lastDot >= 0 && lastComma >= 0 -> {
                // Whichever separator appears last is the decimal separator.
                if (lastComma > lastDot) {
                    compact.replace(".", "").replace(',', '.')
                } else {
                    compact.replace(",", "")
                }
            }
            lastComma >= 0 -> {
                val fracDigits = compact.length - lastComma - 1
                if (fracDigits == 3 && compact.substring(0, lastComma).all { it.isDigit() } &&
                    compact.substring(0, lastComma) != "0"
                ) {
                    // e.g., "IQD 9,500"
                    compact.replace(",", "")
                } else {
                    // e.g., "€0,00", "€1,99"
                    compact.replace(',', '.')
                }
            }
            else -> compact
        }
        return normalized.toDoubleOrNull()
    }

    private suspend fun fetchVerifiedPaidPurchasesWithRetry(
        appContext: Context,
        initialSession: AuthenticatedSession
    ): List<App> {
        return try {
            fetchAndVerifyPaidPurchases(initialSession)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            val shouldRefresh = e is PlayException.Unauthorized ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (!shouldRefresh) throw e
            val refreshed = GooglePlayAuthManager.refreshSessionIfNeeded(appContext, force = true)
                .getOrNull() ?: throw e
            fetchAndVerifyPaidPurchases(refreshed)
        }
    }

    private suspend fun fetchAndVerifyPaidPurchases(session: AuthenticatedSession): List<App> {
        val client = PlayClient(
            engine = httpEngine,
            sessions = PlaySessions { session }
        )
        val candidates = ArrayList<App>()
        val seenPackages = HashSet<String>()
        var offset = 0

        for (pageIndex in 0 until MAX_HISTORY_PAGES) {
            val page = client.library.purchaseHistory(offset)
            if (page.isEmpty()) break

            var addedThisPage = 0
            for (item in page) {
                val pkg = item.packageName.trim()
                if (pkg.isEmpty() || !seenPackages.add(pkg)) continue
                addedThisPage++
                if (!isObviouslyFreeCandidate(item)) {
                    candidates.add(item)
                }
            }
            if (addedThisPage == 0) break
            offset += page.size
        }

        if (candidates.isEmpty()) return emptyList()

        val verifiedByPkg = HashMap<String, App>(candidates.size)
        val detailFields = ItemFields.of(
            AppField.PRICE,
            AppField.NAME,
            AppField.ICON,
            AppField.DEVELOPER
        )
        for (chunk in candidates.map { it.packageName.trim() }.distinct().chunked(VERIFY_CHUNK_SIZE)) {
            val detailed = try {
                client.apps.details(chunk, detailFields)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlayException.Unauthorized) {
                throw e
            } catch (e: PlayException.AppNotPurchased) {
                if (e.code == 403) throw e
                emptyList()
            } catch (t: Throwable) {
                Log.w(TAG, "Bulk details failed for chunk (${chunk.size}), trying fdfeBulkDetails", t)
                emptyList()
            }
            detailed.forEach { d ->
                val pkg = d.packageName.trim()
                if (pkg.isNotEmpty()) verifiedByPkg[pkg] = d
            }

            val missing = chunk.filter { it !in verifiedByPkg }
            if (missing.isNotEmpty()) {
                val fallback = try {
                    client.apps.fdfeBulkDetails(missing)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PlayException.Unauthorized) {
                    throw e
                } catch (e: PlayException.AppNotPurchased) {
                    if (e.code == 403) throw e
                    emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                fallback.forEach { d ->
                    val pkg = d.packageName.trim()
                    if (pkg.isNotEmpty()) verifiedByPkg[pkg] = d
                }
            }
        }

        return candidates.mapNotNull { candidate ->
            val pkg = candidate.packageName.trim()
            val verified = verifiedByPkg[pkg]
            val merged = if (verified != null) {
                candidate.copy(
                    displayName = verified.displayName.takeIf { it.isNotBlank() } ?: candidate.displayName,
                    developerName = verified.developerName.takeIf { it.isNotBlank() } ?: candidate.developerName,
                    iconArtwork = if (verified.iconArtwork.url.isNotBlank()) verified.iconArtwork else candidate.iconArtwork,
                    isFree = verified.isFree,
                    price = verified.price
                )
            } else {
                candidate
            }
            merged.takeIf { isGenuinePaidPurchase(it.isFree, it.price) }
        }
    }

    private fun isObviouslyFreeCandidate(item: App): Boolean {
        if (item.isFree) return true
        val rawPrice = item.price.trim()
        if (rawPrice.isNotEmpty() && !isGenuinePaidPurchase(false, rawPrice)) {
            return true
        }
        return false
    }

    private fun mapPurchasedApp(
        app: App,
        isInstalled: Boolean,
        offer: PlayOfferInfo? = null
    ): PurchasedAppItem {
        val pkg = app.packageName.trim()
        val title = app.displayName.trim().ifBlank { pkg }
        val developer = app.developerName.trim().ifBlank { "Google Play Developer" }
        val iconUrl = app.iconArtwork.url
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { upgradePlayImageUrl(it, 256) }
        val rawCover = app.coverArtwork.url
            .trim()
            .takeIf { it.isNotEmpty() && !samePlayAsset(it, app.iconArtwork.url) }
            ?.let { upgradePlayImageUrl(it, 1280) }
        val shots = app.screenshots.mapNotNull { shot ->
            shot.url.trim()
                .takeIf { it.isNotEmpty() && !samePlayAsset(it, app.iconArtwork.url) }
                ?.let { upgradePlayImageUrl(it, 1280) }
        }.distinct()

        val rawPrice = offer?.formattedPrice?.takeIf { it.isNotBlank() } ?: app.price.trim()
        val rawOriginalPrice = offer?.originalPrice?.takeIf { it.isNotBlank() }
        val isDiscountFree = offer?.isFullDiscountFree == true
        val info = AppInfo(
            packageName = pkg,
            name = title,
            developer = developer,
            iconUrl = iconUrl,
            featuredImageUrl = rawCover,
            featureGraphicUrl = rawCover,
            screenshots = shots,
            summary = app.shortDescription,
            description = app.description,
            changelog = app.changes,
            versionName = app.versionName,
            versionCode = app.versionCode,
            sizeBytes = app.size,
            rating = app.rating.average,
            ratingCount = app.rating.count,
            category = app.categoryName,
            ageRating = app.contentRating.title.ifBlank { "4+" },
            source = "play",
            isInstalled = isInstalled,
            installState = if (isInstalled) InstallState.OPEN else InstallState.CLOUD,
            hasRealRatings = app.rating.average > 0f || app.rating.count > 0L,
            metadataSource = "play-purchases",
            isFree = isDiscountFree,
            formattedPrice = rawPrice.takeIf { it.isNotEmpty() },
            originalPrice = rawOriginalPrice,
            isFullDiscountFree = isDiscountFree,
            rawPriceMicros = offer?.rawPriceMicros ?: 0L,
            rawCurrencyCode = offer?.rawCurrencyCode,
            rawOriginalPriceMicros = offer?.rawOriginalPriceMicros,
            containsAds = app.containsAds,
            offersIap = !app.inAppPurchases.isNullOrBlank()
        )
        return PurchasedAppItem(
            packageName = pkg,
            title = title,
            developer = developer,
            iconUrl = iconUrl,
            price = rawPrice,
            purchaseDate = null,
            isInstalled = isInstalled,
            appInfo = info
        )
    }

    private fun applyLaunchableState(
        items: List<PurchasedAppItem>,
        launchable: Set<String>
    ): List<PurchasedAppItem> = items.map { item ->
        val installed = item.packageName in launchable
        val nextState = if (installed) InstallState.OPEN else InstallState.CLOUD
        if (item.isInstalled == installed && item.appInfo.installState == nextState) {
            item
        } else {
            item.copy(
                isInstalled = installed,
                appInfo = item.appInfo.copy(
                    isInstalled = installed,
                    installState = nextState
                )
            )
        }
    }

    private suspend fun resolveActiveAccountKey(context: Context): String? {
        GooglePlayAuthManager.activeAccountId.value?.let { return normalizeAccountKey(it) }
        val session = runCatching { GooglePlayAuthManager.currentAuthenticatedSession(context) }.getOrNull()
            ?: return null
        return normalizeAccountKey(GooglePlayAuthManager.computeAccountId(session.email, session.gsfId))
    }

    private fun loadCacheIntoStateIfEmpty(appContext: Context, accountKey: String) {
        val cached = loadFromDisk(appContext, accountKey) ?: return
        if (currentAccountKey != accountKey) return
        val launchable = InstalledPackageMonitor.launchablePackages.value
        val updatedItems = applyLaunchableState(cached.items, launchable)
        val owned = updatedItems.mapTo(LinkedHashSet(updatedItems.size)) { it.packageName }
        _ownedPackages.value = owned
        _state.update { current ->
            if (currentAccountKey != accountKey) return@update current
            if (current.isSyncing) {
                current.copy(
                    items = updatedItems,
                    ownedPackages = owned,
                    lastSyncedAtMs = cached.lastSyncedAtMs
                )
            } else if (current.lastSyncedAtMs == 0L && current.items.isEmpty()) {
                PurchasesUiState(
                    items = updatedItems,
                    ownedPackages = owned,
                    isSyncing = false,
                    lastSyncedAtMs = cached.lastSyncedAtMs,
                    statusMessage = cached.statusMessage,
                    errorMessage = null
                )
            } else {
                current
            }
        }
    }

    private data class DiskCachePayload(
        val items: List<PurchasedAppItem>,
        val lastSyncedAtMs: Long,
        val statusMessage: String?
    )

    private fun loadFromDisk(context: Context, accountKey: String): DiskCachePayload? = runCatching {
        val file = cacheFileForAccount(context, accountKey)
        if (!file.exists() || file.length() <= 0L) return null
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val syncedAt = root.optLong("lastSyncedAtMs", 0L)
        val status = root.optString("statusMessage").takeIf { it.isNotBlank() }
        val arr = root.optJSONArray("items") ?: JSONArray()
        val parsed = ArrayList<PurchasedAppItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val item = parsePurchasedItem(obj) ?: continue
            val effectivePrice = item.appInfo.formattedPrice ?: item.price
            if (isGenuinePaidPurchase(item.appInfo.isFree, effectivePrice)) {
                parsed.add(item)
            }
        }
        DiskCachePayload(parsed, syncedAt, status)
    }.getOrNull()

    private fun saveToDisk(
        context: Context,
        accountKey: String,
        items: List<PurchasedAppItem>,
        syncedAtMs: Long,
        statusMessage: String?
    ) {
        runCatching {
            val file = cacheFileForAccount(context, accountKey)
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            items.forEach { arr.put(serializePurchasedItem(it)) }
            val root = JSONObject().apply {
                put("lastSyncedAtMs", syncedAtMs)
                if (!statusMessage.isNullOrBlank()) put("statusMessage", statusMessage)
                put("items", arr)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        }.onFailure { error ->
            Log.w(TAG, "Failed saving purchases disk cache", error)
        }
    }

    private fun serializePurchasedItem(item: PurchasedAppItem): JSONObject {
        val info = item.appInfo
        return JSONObject().apply {
            put("packageName", item.packageName)
            put("title", item.title)
            put("developer", item.developer)
            if (item.iconUrl != null) put("iconUrl", item.iconUrl)
            put("price", item.price)
            if (item.purchaseDate != null) put("purchaseDate", item.purchaseDate)
            put("isInstalled", item.isInstalled)
            put("appInfo", JSONObject().apply {
                put("packageName", info.packageName)
                put("name", info.name)
                put("developer", info.developer)
                if (info.iconUrl != null) put("iconUrl", info.iconUrl)
                if (info.featuredImageUrl != null) put("featuredImageUrl", info.featuredImageUrl)
                if (info.featureGraphicUrl != null) put("featureGraphicUrl", info.featureGraphicUrl)
                put("screenshots", JSONArray(info.screenshots))
                put("summary", info.summary)
                put("description", info.description)
                put("changelog", info.changelog)
                put("versionName", info.versionName)
                put("versionCode", info.versionCode)
                put("sizeBytes", info.sizeBytes)
                put("rating", info.rating.toDouble())
                put("ratingCount", info.ratingCount)
                put("category", info.category)
                put("ageRating", info.ageRating)
                put("source", info.source)
                put("metadataSource", info.metadataSource)
                put("isFree", info.isFree)
                if (info.formattedPrice != null) put("formattedPrice", info.formattedPrice)
                if (info.originalPrice != null) put("originalPrice", info.originalPrice)
                put("isFullDiscountFree", info.isFullDiscountFree)
                put("rawPriceMicros", info.rawPriceMicros)
                if (info.rawCurrencyCode != null) put("rawCurrencyCode", info.rawCurrencyCode)
                if (info.rawOriginalPriceMicros != null) {
                    put("rawOriginalPriceMicros", info.rawOriginalPriceMicros)
                }
                if (info.containsAds != null) put("containsAds", info.containsAds)
                if (info.offersIap != null) put("offersIap", info.offersIap)
            })
        }
    }

    private fun parsePurchasedItem(obj: JSONObject): PurchasedAppItem? {
        val pkg = obj.optString("packageName").trim()
        if (pkg.isEmpty()) return null
        val title = obj.optString("title").trim().ifBlank { pkg }
        val developer = obj.optString("developer").trim()
        val iconUrl = obj.optString("iconUrl").takeIf { it.isNotBlank() }
        val price = obj.optString("price")
        val purchaseDate = obj.optString("purchaseDate").takeIf { it.isNotBlank() }
        val installed = obj.optBoolean("isInstalled", false)

        val infoObj = obj.optJSONObject("appInfo")
        val shots = mutableListOf<String>()
        val shotsArr = infoObj?.optJSONArray("screenshots")
        if (shotsArr != null) {
            for (i in 0 until shotsArr.length()) {
                val s = shotsArr.optString(i)
                if (s.isNotBlank()) shots.add(s)
            }
        }
        val appInfo = if (infoObj != null) {
            AppInfo(
                packageName = infoObj.optString("packageName").ifBlank { pkg },
                name = infoObj.optString("name").ifBlank { title },
                developer = infoObj.optString("developer").ifBlank { developer },
                iconUrl = infoObj.optString("iconUrl").takeIf { it.isNotBlank() } ?: iconUrl,
                featuredImageUrl = infoObj.optString("featuredImageUrl").takeIf { it.isNotBlank() },
                featureGraphicUrl = infoObj.optString("featureGraphicUrl").takeIf { it.isNotBlank() },
                screenshots = shots,
                summary = infoObj.optString("summary"),
                description = infoObj.optString("description"),
                changelog = infoObj.optString("changelog"),
                versionName = infoObj.optString("versionName"),
                versionCode = infoObj.optLong("versionCode", 0L),
                sizeBytes = infoObj.optLong("sizeBytes", 0L),
                rating = infoObj.optDouble("rating", 0.0).toFloat(),
                ratingCount = infoObj.optLong("ratingCount", 0L),
                category = infoObj.optString("category"),
                ageRating = infoObj.optString("ageRating").ifBlank { "4+" },
                source = infoObj.optString("source").ifBlank { "play" },
                isInstalled = installed,
                installState = if (installed) InstallState.OPEN else InstallState.CLOUD,
                hasRealRatings = infoObj.optDouble("rating", 0.0) > 0.0 ||
                    infoObj.optLong("ratingCount", 0L) > 0L,
                metadataSource = infoObj.optString("metadataSource").ifBlank { "play-purchases" },
                isFree = infoObj.optBoolean("isFree", false),
                formattedPrice = infoObj.optString("formattedPrice").takeIf { it.isNotBlank() },
                originalPrice = infoObj.optString("originalPrice").takeIf { it.isNotBlank() },
                isFullDiscountFree = infoObj.optBoolean("isFullDiscountFree", false),
                rawPriceMicros = infoObj.optLong("rawPriceMicros", 0L),
                rawCurrencyCode = infoObj.optString("rawCurrencyCode").takeIf { it.isNotBlank() },
                rawOriginalPriceMicros = if (
                    infoObj.has("rawOriginalPriceMicros") && !infoObj.isNull("rawOriginalPriceMicros")
                ) {
                    infoObj.optLong("rawOriginalPriceMicros")
                } else {
                    null
                },
                containsAds = if (infoObj.has("containsAds")) infoObj.optBoolean("containsAds") else null,
                offersIap = if (infoObj.has("offersIap")) infoObj.optBoolean("offersIap") else null
            )
        } else {
            AppInfo(
                packageName = pkg,
                name = title,
                developer = developer,
                iconUrl = iconUrl,
                source = "play",
                isInstalled = installed,
                installState = if (installed) InstallState.OPEN else InstallState.CLOUD,
                metadataSource = "play-purchases",
                isFree = false,
                formattedPrice = price.takeIf { it.isNotBlank() }
            )
        }
        return PurchasedAppItem(
            packageName = pkg,
            title = title,
            developer = developer,
            iconUrl = iconUrl,
            price = price,
            purchaseDate = purchaseDate,
            isInstalled = installed,
            appInfo = appInfo
        )
    }

    private fun deleteLegacyCache(context: Context) {
        runCatching {
            val legacy = File(File(context.filesDir, CACHE_DIR), LEGACY_CACHE_FILE)
            if (legacy.exists()) legacy.delete()
        }
    }

    internal fun cacheFileNameForAccount(accountKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(accountKey.trim().lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val hex16 = digest.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }.take(16)
        return "purchases_$hex16.json"
    }

    private fun cacheFileForAccount(context: Context, accountKey: String): File =
        File(File(context.filesDir, CACHE_DIR), cacheFileNameForAccount(accountKey))

    private fun normalizeAccountKey(raw: String?): String? =
        raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

    private fun readableSyncError(t: Throwable): String = when (t) {
        is PlayException.RateLimited ->
            "Google Play is rate limiting requests. Please try again shortly."
        is PlayException.Unauthorized ->
            "Google Play authentication expired. Tap Refresh Session and try again."
        is PlayException.AppNotPurchased ->
            "Google Play rejected the purchase history request (${t.code})."
        is PlayException.ServerError ->
            "Google Play server error (${t.code}). Please try again."
        is IOException ->
            "Network error while syncing purchases: ${t.message?.takeIf { it.isNotBlank() } ?: "check connection"}"
        else ->
            t.message?.takeIf { it.isNotBlank() } ?: "Could not sync purchased apps."
    }
}
