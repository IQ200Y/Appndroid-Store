package com.ios27.appstore.data.remote.play

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.Immutable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayEndpoints
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.net.HttpEngine
import com.aurora.gplayapi.net.HttpResponse
import com.aurora.gplayapi.net.PlayRequest
import com.aurora.gplayapi.session.AuthenticatedSession
import com.aurora.gplayapi.session.PlaySessions
import com.aurora.gplayapi.session.SessionFactory
import com.aurora.gplayapi.session.TokenType
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.data.settings.StoredPlayAccount
import com.ios27.appstore.installer.root.InstallManager
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

/** Reactive Google Play account authentication state exposed to the UI. */
@Immutable
sealed interface PlayAuthState {
    data object SignedOut : PlayAuthState
    data object Authenticating : PlayAuthState
    data class SignedIn(
        val email: String,
        val gsfId: String
    ) : PlayAuthState
    data class Error(
        val message: String
    ) : PlayAuthState
}

@Immutable
data class PlayOfferInfo(
    val packageName: String,
    val isFree: Boolean,
    val formattedPrice: String?,
    val rawPriceMicros: Long = 0L,
    val rawCurrencyCode: String? = null,
    val originalPrice: String? = null,
    val rawOriginalPriceMicros: Long? = null,
    val isFullDiscountFree: Boolean = false,
    val sizeBytes: Long = 0L,
    val versionCode: Long = 0L,
    val versionName: String = "",
    val checkoutFlowRequired: Boolean? = null,
    val isOwnedInLibrary: Boolean = false
)

/**
 * Manages official Google Play multi-account authentication (`oauth_token -> AAS Token ->
 * AuthenticatedSession`) and encrypted on-device persistence using Android Keystore AES-GCM.
 */
object GooglePlayAuthManager {
    private const val TAG = "GooglePlayAuth"
    private const val PREFS_NAME = "google_play_account_encrypted"

    private const val KEY_VAULT_ACCOUNTS_JSON = "vault_accounts_json"
    private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"

    // Legacy single-account keys migrated seamlessly on first restore.
    private const val KEY_EMAIL = "email"
    private const val KEY_AAS_TOKEN = "aas_token"
    private const val KEY_GSF_ID = "gsf_id"
    private const val KEY_AUTH_TOKEN = "auth_token"
    private const val KEY_LOCALE = "locale"
    private const val KEY_SESSION_JSON = "authenticated_session_json"
    private const val KEY_TOKEN_TIMESTAMP = "token_timestamp_ms"

    private const val GMS_SIGNING_CERT_SHA1 = "38918a453d07199354f8b19af05ec6562ced5788"
    private const val AUTH_TOKEN_TTL_MS = 45L * 60L * 1000L

    private val STOREFRONT_PROBE_PACKAGES = listOf(
        "com.mojang.minecraftpe",
        "com.rockstargames.gtasa"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val authMutex = Mutex()
    private val initialized = AtomicBoolean(false)
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient = OkHttpPlayHttpClient(NetworkModule.fastOkHttpClient)
    private val fdfeHttpClient by lazy { OkHttpPlayHttpClient(NetworkModule.fastOkHttpClient) }
    private val sessionFactory = SessionFactory(engine = httpClient)

    private val _authState = MutableStateFlow<PlayAuthState>(PlayAuthState.SignedOut)
    val authState: StateFlow<PlayAuthState> = _authState.asStateFlow()

    private val _savedAccounts = MutableStateFlow<List<StoredPlayAccount>>(emptyList())
    val savedAccounts: StateFlow<List<StoredPlayAccount>> = _savedAccounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    private val _accountChangeVersion = MutableStateFlow(0L)
    val accountChangeVersion: StateFlow<Long> = _accountChangeVersion.asStateFlow()

    @Volatile
    private var vaultEntries: List<VaultEntry> = emptyList()

    @Volatile
    private var cachedEncryptedPrefs: SharedPreferences? = null

    @Volatile
    private var cachedSession: AuthenticatedSession? = null

    @Volatile
    private var cachedTokenTimestampMs: Long = 0L

    @Volatile
    private var cachedDeviceProfile: DeviceProfile? = null

    private data class VaultEntry(
        val accountId: String,
        val sessionJson: String,
        val email: String,
        val aasToken: String,
        val gsfId: String,
        val authToken: String,
        val localeTag: String,
        val tokenTimestampMs: Long,
        val displayName: String? = null,
        val avatarUrl: String? = null,
        val countryCode: String = "US",
        val countryName: String = "United States",
        val countryDetected: Boolean = false
    ) {
        fun toStoredAccount(): StoredPlayAccount = StoredPlayAccount(
            accountId = accountId,
            email = email,
            gsfId = gsfId,
            displayName = displayName,
            avatarUrl = avatarUrl,
            countryCode = countryCode,
            countryName = countryName
        )
    }

    /** Restores any encrypted persisted Google Play multi-account vault off the main thread. */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return
        scope.launch {
            restorePersistedSession(appContext)
        }
    }

    fun getStoredAccount(accountId: String? = _activeAccountId.value): StoredPlayAccount? {
        val targetId = accountId ?: return null
        return _savedAccounts.value.firstOrNull { it.accountId == targetId }
    }

    /** Returns the active [AuthenticatedSession] if signed in, refreshing if expired. */
    suspend fun currentAuthenticatedSession(context: Context): AuthenticatedSession? {
        val appContext = context.applicationContext
        if (!initialized.get()) {
            init(appContext)
        }
        val existing = cachedSession ?: withContext(Dispatchers.IO) {
            restorePersistedSession(appContext)
        } ?: return null

        val ageMs = System.currentTimeMillis() - cachedTokenTimestampMs
        val abiStale = !com.ios27.appstore.installer.root.ApkCompatibilityValidator
            .isDeviceProfileAbiCompatibleWithHost(existing.device.properties["Platforms"])
        val resolved = if (ageMs >= AUTH_TOKEN_TTL_MS || abiStale) {
            refreshSessionIfNeeded(appContext, force = abiStale).getOrNull() ?: existing
        } else {
            existing
        }
        return resolved.copy(locale = AppLanguageManager.effectivePlayLocale(resolved.locale))
    }

    /**
     * Exchanges an EmbeddedSetup `oauth_token` for a long-lived `aasToken`, performs device
     * checkin + `uploadDeviceConfig` + `GOOGLE_PLAY` OAuth token minting on [Dispatchers.IO],
     * detects the account's Play storefront country, and upserts into the multi-account vault.
     */
    suspend fun signInWithOAuthToken(
        context: Context,
        emailHint: String,
        oauthToken: String
    ): Result<AuthenticatedSession> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val cleanToken = oauthToken.trim()
        if (cleanToken.isBlank()) {
            val err = IllegalArgumentException("Captured OAuth token is blank")
            _authState.value = PlayAuthState.Error("Google sign-in returned an empty token.")
            return@withContext Result.failure(err)
        }

        authMutex.withLock {
            _authState.value = PlayAuthState.Authenticating
            try {
                val prefs = encryptedPrefs(appContext)
                ensureVaultLoadedLocked(appContext, prefs)

                val device = resolveDeviceProfile(appContext)
                val locale = Locale.getDefault()
                val initialEmail = emailHint.trim()

                val (aasToken, authEmail) = exchangeOAuthForAasToken(
                    device = device,
                    locale = locale,
                    emailHint = initialEmail,
                    oauthToken = cleanToken
                )

                val effectiveEmail = authEmail.ifBlank { initialEmail }
                var session = sessionFactory.authenticate(
                    email = effectiveEmail,
                    token = aasToken,
                    tokenType = TokenType.AAS,
                    device = device,
                    locale = locale
                )

                val profileEmail = session.userProfile?.email?.trim().orEmpty()
                val finalEmail = when {
                    effectiveEmail.contains("@") -> effectiveEmail
                    profileEmail.contains("@") -> profileEmail
                    effectiveEmail.isNotBlank() -> effectiveEmail
                    profileEmail.isNotBlank() -> profileEmail
                    else -> "Google Play Account"
                }
                session = session.copy(
                    email = finalEmail,
                    aasToken = aasToken
                )

                val accountId = computeAccountId(session.email, session.gsfId)
                val existingEntry = vaultEntries.firstOrNull { it.accountId == accountId }

                val (countryCode, countryName, detectedFromPlay) = detectAccountCountry(
                    context = appContext,
                    session = session
                )

                val profileName = session.userProfile?.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: existingEntry?.displayName
                val profileAvatar = session.userProfile?.artwork?.url?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { upgradePlayImageUrl(it, 256) }
                    ?: existingEntry?.avatarUrl

                val now = System.currentTimeMillis()
                val serialized = encodeSession(session)
                val newEntry = VaultEntry(
                    accountId = accountId,
                    sessionJson = serialized,
                    email = session.email,
                    aasToken = aasToken,
                    gsfId = session.gsfId,
                    authToken = session.authToken,
                    localeTag = session.locale.toLanguageTag(),
                    tokenTimestampMs = now,
                    displayName = profileName,
                    avatarUrl = profileAvatar,
                    countryCode = countryCode,
                    countryName = countryName,
                    countryDetected = detectedFromPlay || existingEntry?.countryDetected == true
                )

                val updatedEntries = vaultEntries.filterNot { it.accountId == accountId } + newEntry
                applyActiveVaultStateLocked(
                    prefs = prefs,
                    entries = updatedEntries,
                    activeId = accountId,
                    activeSession = session,
                    timestampMs = now
                )

                RegionManager.setAccountCountry(countryCode, countryName)
                _authState.value = PlayAuthState.SignedIn(
                    email = session.email,
                    gsfId = session.gsfId
                )
                _accountChangeVersion.update { it + 1L }
                InstallManager.notifyUser("Signed in as ${session.email}")
                Result.success(session)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "Google Play sign-in exchange failed", t)
                val msg = readableAuthError(t)
                _authState.value = PlayAuthState.Error(msg)
                Result.failure(t)
            }
        }
    }

    /**
     * Switches the active Google Play account to [accountId] from the saved vault,
     * refreshing its short-lived bearer token if stale and updating [RegionManager].
     */
    suspend fun switchAccount(
        context: Context,
        accountId: String
    ): Result<AuthenticatedSession> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        var switchedResult: Result<AuthenticatedSession>? = null
        authMutex.withLock {
            try {
                val prefs = encryptedPrefs(appContext)
                ensureVaultLoadedLocked(appContext, prefs)

                val target = vaultEntries.firstOrNull { it.accountId == accountId }
                    ?: return@withLock Result.failure(IllegalArgumentException("Saved account not found"))

                val baseSession = reconstructSession(appContext, target)
                    ?: return@withLock Result.failure(IllegalStateException("Saved credentials are incomplete"))

                val now = System.currentTimeMillis()
                val isStale = baseSession.authToken.isBlank() ||
                    (now - target.tokenTimestampMs) >= AUTH_TOKEN_TTL_MS

                val (effectiveSession, effectiveStamp) = if (isStale && target.aasToken.isNotBlank()) {
                    runCatching {
                        val renewed = renewSessionLocked(appContext, baseSession, target.email, target.aasToken)
                        renewed to System.currentTimeMillis()
                    }.getOrElse { baseSession to target.tokenTimestampMs }
                } else {
                    baseSession to target.tokenTimestampMs
                }

                val updatedEntry = target.copy(
                    sessionJson = encodeSession(effectiveSession).ifBlank { target.sessionJson },
                    authToken = effectiveSession.authToken,
                    tokenTimestampMs = effectiveStamp
                )
                val updatedEntries = vaultEntries.map {
                    if (it.accountId == target.accountId) updatedEntry else it
                }

                applyActiveVaultStateLocked(
                    prefs = prefs,
                    entries = updatedEntries,
                    activeId = target.accountId,
                    activeSession = effectiveSession,
                    timestampMs = effectiveStamp
                )

                RegionManager.setAccountCountry(updatedEntry.countryCode, updatedEntry.countryName)
                _authState.value = PlayAuthState.SignedIn(
                    email = effectiveSession.email,
                    gsfId = effectiveSession.gsfId
                )
                switchedResult = Result.success(effectiveSession)
                switchedResult!!
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "switchAccount failed for $accountId", t)
                Result.failure(t)
            }
        }.also { res ->
            if (res.isSuccess && switchedResult != null) {
                _accountChangeVersion.update { it + 1L }
                res.getOrNull()?.let { session ->
                    InstallManager.notifyUser("Switched to ${session.email}")
                }
            }
        }
    }

    /** Updates persisted per-account metadata (`displayName`, `avatarUrl`, `countryCode`, `countryName`). */
    suspend fun updateAccountMetadata(
        context: Context,
        accountId: String? = null,
        displayName: String? = null,
        avatarUrl: String? = null,
        countryCode: String? = null,
        countryName: String? = null
    ) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        authMutex.withLock {
            val prefs = encryptedPrefs(appContext)
            ensureVaultLoadedLocked(appContext, prefs)
            val targetId = accountId ?: _activeAccountId.value ?: return@withLock
            val existing = vaultEntries.firstOrNull { it.accountId == targetId } ?: return@withLock

            val normalizedCode = RegionManager.normalizeCountryCode(countryCode) ?: existing.countryCode
            val resolvedCountryName = countryName?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (normalizedCode != existing.countryCode) RegionManager.resolveCountryName(normalizedCode)
                else existing.countryName

            val updated = existing.copy(
                displayName = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: existing.displayName,
                avatarUrl = avatarUrl?.trim()?.takeIf { it.isNotEmpty() } ?: existing.avatarUrl,
                countryCode = normalizedCode,
                countryName = resolvedCountryName,
                countryDetected = if (countryCode != null) true else existing.countryDetected
            )
            if (updated == existing) return@withLock

            val updatedEntries = vaultEntries.map { if (it.accountId == targetId) updated else it }
            vaultEntries = updatedEntries
            _savedAccounts.value = updatedEntries.map { it.toStoredAccount() }
            persistVaultLocked(prefs, updatedEntries, _activeAccountId.value)
        }
    }

    /**
     * Automatically renews the short-lived Play `authToken` using the active account's `aasToken`
     * without prompting the user to sign in again.
     */
    suspend fun refreshSessionIfNeeded(
        context: Context,
        force: Boolean = false
    ): Result<AuthenticatedSession?> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        authMutex.withLock {
            val prefs = encryptedPrefs(appContext)
            ensureVaultLoadedLocked(appContext, prefs)

            val activeId = _activeAccountId.value
            val activeEntry = vaultEntries.firstOrNull { it.accountId == activeId }
                ?: vaultEntries.firstOrNull()
            val current = cachedSession ?: activeEntry?.let { reconstructSession(appContext, it) }
            val aasToken = current?.aasToken?.takeIf { it.isNotBlank() }
                ?: activeEntry?.aasToken?.takeIf { it.isNotBlank() }
            val email = current?.email?.takeIf { it.isNotBlank() }
                ?: activeEntry?.email?.takeIf { it.isNotBlank() }

            if (aasToken.isNullOrBlank() || email.isNullOrBlank()) {
                return@withLock Result.success(null)
            }

            val now = System.currentTimeMillis()
            if (!force && current != null && current.authToken.isNotBlank() &&
                now - cachedTokenTimestampMs < AUTH_TOKEN_TTL_MS
            ) {
                return@withLock Result.success(current)
            }

            if (force) {
                _authState.value = PlayAuthState.Authenticating
            }

            try {
                val base = current ?: activeEntry?.let { reconstructSession(appContext, it) }
                val refreshed = renewSessionLocked(appContext, base, email, aasToken)
                val stamp = System.currentTimeMillis()
                val targetId = activeEntry?.accountId ?: computeAccountId(refreshed.email, refreshed.gsfId)
                val serialized = encodeSession(refreshed)

                val updatedEntries = if (vaultEntries.any { it.accountId == targetId }) {
                    vaultEntries.map { entry ->
                        if (entry.accountId == targetId) {
                            entry.copy(
                                sessionJson = serialized.ifBlank { entry.sessionJson },
                                email = refreshed.email,
                                aasToken = aasToken,
                                gsfId = refreshed.gsfId,
                                authToken = refreshed.authToken,
                                localeTag = refreshed.locale.toLanguageTag(),
                                tokenTimestampMs = stamp
                            )
                        } else {
                            entry
                        }
                    }
                } else {
                    val fallbackCode = RegionManager.resolveFallbackCountryCode(appContext, refreshed.locale)
                    vaultEntries + VaultEntry(
                        accountId = targetId,
                        sessionJson = serialized,
                        email = refreshed.email,
                        aasToken = aasToken,
                        gsfId = refreshed.gsfId,
                        authToken = refreshed.authToken,
                        localeTag = refreshed.locale.toLanguageTag(),
                        tokenTimestampMs = stamp,
                        countryCode = fallbackCode,
                        countryName = RegionManager.resolveCountryName(fallbackCode)
                    )
                }

                applyActiveVaultStateLocked(
                    prefs = prefs,
                    entries = updatedEntries,
                    activeId = targetId,
                    activeSession = refreshed,
                    timestampMs = stamp
                )
                _authState.value = PlayAuthState.SignedIn(
                    email = refreshed.email,
                    gsfId = refreshed.gsfId
                )
                if (force) {
                    InstallManager.notifyUser("Google Play session refreshed")
                }
                Result.success(refreshed)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Session refresh failed", t)
                if (current != null) {
                    _authState.value = PlayAuthState.SignedIn(current.email, current.gsfId)
                } else {
                    _authState.value = PlayAuthState.Error(readableAuthError(t))
                }
                if (force) {
                    InstallManager.notifyUser("Session refresh failed: ${readableAuthError(t)}")
                }
                Result.failure(t)
            }
        }
    }

    /** Triggers an asynchronous session refresh from UI action buttons. */
    fun refreshSessionAsync(context: Context, force: Boolean = true) {
        val appContext = context.applicationContext
        scope.launch {
            refreshSessionIfNeeded(appContext, force = force)
        }
    }

    /**
     * Removes only [accountId] (or the active account when null) from the vault.
     * Switches cleanly to the next remaining account if one exists; otherwise enters
     * [PlayAuthState.SignedOut] and clears WebView cookies.
     */
    fun signOutAccount(context: Context, accountId: String? = null) {
        val appContext = context.applicationContext
        scope.launch {
            signOutAccountAndAwait(appContext, accountId)
        }
    }

    suspend fun signOutAccountAndAwait(
        context: Context,
        accountId: String? = null
    ): StoredPlayAccount? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        authMutex.withLock {
            val prefs = encryptedPrefs(appContext)
            ensureVaultLoadedLocked(appContext, prefs)

            val targetId = accountId ?: _activeAccountId.value
            val wasActiveRemoved = targetId == null || targetId == _activeAccountId.value
            val remaining = if (targetId != null) {
                vaultEntries.filterNot { it.accountId == targetId }
            } else {
                emptyList()
            }

            if (remaining.isEmpty()) {
                applyActiveVaultStateLocked(
                    prefs = prefs,
                    entries = emptyList(),
                    activeId = null,
                    activeSession = null,
                    timestampMs = 0L
                )
                runCatching { clearLegacyKeysLocked(prefs) }
                RegionManager.clearAccountCountry(appContext)
                _authState.value = PlayAuthState.SignedOut
                withContext(Dispatchers.Main) {
                    clearWebViewCookies()
                }
                _accountChangeVersion.update { it + 1L }
                InstallManager.notifyUser("Signed out of Google Play")
                return@withLock null
            }

            val nextEntry = if (!wasActiveRemoved) {
                remaining.firstOrNull { it.accountId == _activeAccountId.value } ?: remaining.first()
            } else {
                remaining.first()
            }
            val nextSession = reconstructSession(appContext, nextEntry)

            applyActiveVaultStateLocked(
                prefs = prefs,
                entries = remaining,
                activeId = nextEntry.accountId,
                activeSession = nextSession,
                timestampMs = nextEntry.tokenTimestampMs
            )
            RegionManager.setAccountCountry(nextEntry.countryCode, nextEntry.countryName)
            refreshActiveAccountCountryAsync(appContext, force = false)
            _authState.value = if (nextSession != null) {
                PlayAuthState.SignedIn(nextSession.email, nextSession.gsfId)
            } else {
                PlayAuthState.SignedIn(nextEntry.email, nextEntry.gsfId)
            }
            _accountChangeVersion.update { it + 1L }
            InstallManager.notifyUser(
                if (wasActiveRemoved) "Switched to ${nextEntry.email}" else "Removed ${targetId}"
            )
            nextEntry.toStoredAccount()
        }
    }

    /** Wipes or signs out the active account, delegating to [signOutAccount]. */
    fun signOut(context: Context) {
        signOutAccount(context, null)
    }

    /**
     * Clears any transient [PlayAuthState.Error] back to [PlayAuthState.SignedIn] if an active
     * session exists in memory, or [PlayAuthState.SignedOut] otherwise.
     */
    fun clearAuthErrorIfNeeded() {
        if (_authState.value !is PlayAuthState.Error) return
        val activeSession = cachedSession
        if (activeSession != null && _activeAccountId.value != null) {
            _authState.value = PlayAuthState.SignedIn(
                email = activeSession.email,
                gsfId = activeSession.gsfId
            )
        } else {
            _authState.value = PlayAuthState.SignedOut
        }
    }

    /**
     * Ensures anonymous Google Play browsing operates cleanly when the user selects
     * "Continue Without Account": clears any [PlayAuthState.Error] back to
     * [PlayAuthState.SignedOut] (or signs out the active account when [signOutIfActive]
     * is true) while leaving existing accounts untouched when [signOutIfActive] is false.
     */
    fun continueAnonymously(context: Context, signOutIfActive: Boolean = false) {
        val appContext = context.applicationContext
        if (signOutIfActive &&
            (cachedSession != null || vaultEntries.isNotEmpty() || _authState.value is PlayAuthState.SignedIn)
        ) {
            signOut(appContext)
            return
        }
        clearAuthErrorIfNeeded()
        if (_authState.value !is PlayAuthState.SignedIn &&
            _authState.value !is PlayAuthState.Authenticating
        ) {
            runCatching { RegionManager.initDeviceFallback(appContext) }
            _authState.value = PlayAuthState.SignedOut
        }
    }

    /** Clears all WebView cookies and DOM storage before login or on sign-out. */
    fun clearWebViewCookies(onComplete: (() -> Unit)? = null) {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                runCatching { cookieManager.flush() }
                onComplete?.invoke()
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
        } catch (_: Throwable) {
            onComplete?.invoke()
        }
    }

    /**
     * Resolves a real [DeviceProfile] from the running Android hardware via
     * `gplayapi`'s [NativeDeviceProperties], or falls back cleanly to a flagship ARM64
     * Pixel 8 Pro profile on x86_64 emulators so Play always serves ARM64 split APKs.
     */
    fun resolveDeviceProfile(context: Context): DeviceProfile {
        cachedDeviceProfile?.let { return it }
        return synchronized(this) {
            cachedDeviceProfile?.let { return@synchronized it }
            val profile = if (isProbablyEmulator()) {
                PlayDeviceProfiles.pixel8Pro()
            } else if (com.ios27.appstore.installer.root.ApkCompatibilityValidator.isHost32BitOnly()) {
                val arm32Abis = Build.SUPPORTED_ABIS
                    .filter { it.isNotBlank() && !it.contains("64", ignoreCase = true) }
                    .ifEmpty { listOf("armeabi-v7a", "armeabi") }
                runCatching {
                    val props = NativeDeviceProperties.read(context.applicationContext)
                    PlayDeviceProfiles.fromNativeWithBundledDefaults(
                        nativeProps = props,
                        deviceId = "native32_${Build.DEVICE.ifBlank { "android" }}",
                        enforce32BitOnlyAbis = arm32Abis
                    )
                }.getOrElse {
                    PlayDeviceProfiles.arm32Fallback(
                        sdkInt = Build.VERSION.SDK_INT,
                        release = Build.VERSION.RELEASE,
                        supportedAbis = Build.SUPPORTED_ABIS
                    )
                }
            } else {
                runCatching {
                    val props = NativeDeviceProperties.read(context.applicationContext)
                    val abis = props.getProperty("Platforms", "")
                    if (abis.contains("arm", ignoreCase = true)) {
                        DeviceRegistry.parse("native_${Build.DEVICE.ifBlank { "android" }}", props)
                    } else {
                        PlayDeviceProfiles.pixel8Pro()
                    }
                }.getOrElse {
                    PlayDeviceProfiles.pixel8Pro()
                }
            }
            cachedDeviceProfile = profile
            profile
        }
    }

    /** Returns an authenticated [PlayClient] bound to the active account, or `null` if signed out. */
    suspend fun currentAuthenticatedPlayClient(context: Context): PlayClient? {
        val appContext = context.applicationContext
        currentAuthenticatedSession(appContext) ?: return null
        return PlayClient(
            engine = fdfeHttpClient,
            sessions = PlaySessions {
                currentAuthenticatedSession(appContext)
                    ?: throw PlayException.RequiresAccount("Google Play account required")
            }
        )
    }

    /**
     * Fetches full [App] details for a single package using the signed-in Google Play session,
     * retrying once on 401/403 after token refresh. Returns `null` when signed out.
     */
    suspend fun fetchAuthenticatedAppDetails(
        context: Context,
        packageName: String
    ): Result<com.aurora.gplayapi.model.App>? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val appContext = context.applicationContext
        val initial = currentAuthenticatedSession(appContext)
            ?: refreshSessionIfNeeded(appContext, force = false).getOrNull()
            ?: return@withContext null
        try {
            val client = PlayClient(engine = fdfeHttpClient, sessions = PlaySessions { initial })
            Result.success(client.apps.fdfeDetails(pkg))
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            val retryable = e is PlayException.Unauthorized ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (!retryable) return@withContext Result.failure(e)
            val refreshed = refreshSessionIfNeeded(appContext, force = true).getOrNull()
                ?: return@withContext Result.failure(e)
            runCatching {
                val client = PlayClient(engine = fdfeHttpClient, sessions = PlaySessions { refreshed })
                client.apps.fdfeDetails(pkg)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Fetches full [App] details in bulk using the signed-in Google Play session,
     * retrying once on 401/403 after token refresh. Returns `null` when signed out.
     */
    suspend fun fetchAuthenticatedBulkAppDetails(
        context: Context,
        packageNames: List<String>
    ): Result<List<com.aurora.gplayapi.model.App>>? = withContext(Dispatchers.IO) {
        val distinct = packageNames.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (distinct.isEmpty()) return@withContext Result.success(emptyList())
        val appContext = context.applicationContext
        val initial = currentAuthenticatedSession(appContext)
            ?: refreshSessionIfNeeded(appContext, force = false).getOrNull()
            ?: return@withContext null
        try {
            val client = PlayClient(engine = fdfeHttpClient, sessions = PlaySessions { initial })
            Result.success(client.apps.fdfeBulkDetails(distinct))
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            val retryable = e is PlayException.Unauthorized ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (!retryable) return@withContext Result.failure(e)
            val refreshed = refreshSessionIfNeeded(appContext, force = true).getOrNull()
                ?: return@withContext Result.failure(e)
            runCatching {
                val client = PlayClient(engine = fdfeHttpClient, sessions = PlaySessions { refreshed })
                client.apps.fdfeBulkDetails(distinct)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Fetches the signed-in account's authentic Google Play `Offer` (raw `micros`, `currencyCode`,
     * `formattedAmount`, sale `fullPriceMicros` / `formattedFullAmount`, size, and version) from
     * `/fdfe/details`, retrying once on 401/403 after token refresh.
     */
    suspend fun fetchAuthenticatedOfferDetails(
        context: Context,
        packageName: String
    ): PlayOfferInfo? = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return@withContext null
        val appContext = context.applicationContext
        val initial = currentAuthenticatedSession(appContext) ?: return@withContext null
        try {
            fetchOfferDetailsWithSession(initial, pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            val retryable = e is PlayException.Unauthorized ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (!retryable) return@withContext null
            val refreshed = refreshSessionIfNeeded(appContext, force = true).getOrNull()
                ?: return@withContext null
            runCatching { fetchOfferDetailsWithSession(refreshed, pkg) }.getOrNull()
        } catch (t: Throwable) {
            Log.w(TAG, "fetchAuthenticatedOfferDetails failed for $pkg: ${t.message}")
            null
        }
    }

    /**
     * Fetches the signed-in account's authentic Google Play `Offer`s in bulk (chunks of 50)
     * from `/fdfe/bulkDetails`, preserving exact `micros`, `currencyCode`, and discounts.
     */
    suspend fun fetchAuthenticatedBulkOffers(
        context: Context,
        packageNames: List<String>
    ): Map<String, PlayOfferInfo> = withContext(Dispatchers.IO) {
        val distinct = packageNames.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (distinct.isEmpty()) return@withContext emptyMap()
        val appContext = context.applicationContext
        var session = currentAuthenticatedSession(appContext) ?: return@withContext emptyMap()
        val out = LinkedHashMap<String, PlayOfferInfo>(distinct.size)
        for (chunk in distinct.chunked(50)) {
            val part = try {
                fetchBulkOffersWithSession(session, chunk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlayException) {
                val retryable = e is PlayException.Unauthorized ||
                    (e is PlayException.AppNotPurchased && e.code == 403)
                if (!retryable) emptyMap() else {
                    val refreshed = refreshSessionIfNeeded(appContext, force = true).getOrNull()
                    if (refreshed != null) {
                        session = refreshed
                        runCatching { fetchBulkOffersWithSession(refreshed, chunk) }.getOrDefault(emptyMap())
                    } else {
                        emptyMap()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "fetchAuthenticatedBulkOffers failed: ${t.message}")
                emptyMap()
            }
            out.putAll(part)
        }
        out
    }

    private class OfferCapturingHttpEngine(
        private val delegate: HttpEngine
    ) : HttpEngine {
        @Volatile
        var capturedBody: ByteArray? = null

        override suspend fun execute(request: PlayRequest): HttpResponse {
            val response = delegate.execute(request)
            if (response.code in 200..299 &&
                response.body.isNotEmpty() &&
                (request.url.contains("/fdfe/details") || request.url.contains("/fdfe/bulkDetails"))
            ) {
                capturedBody = response.body
            }
            return response
        }
    }

    private suspend fun fetchOfferDetailsWithSession(
        session: AuthenticatedSession,
        packageName: String
    ): PlayOfferInfo? {
        val capturingEngine = OfferCapturingHttpEngine(fdfeHttpClient)
        val client = PlayClient(
            engine = capturingEngine,
            sessions = PlaySessions { session }
        )
        val app = client.apps.fdfeDetails(packageName)
        val captured = capturingEngine.capturedBody
        if (captured != null) {
            parseDetailsOfferFromResponseWrapper(captured)?.let { return it }
        }
        val cleanPkg = app.packageName.trim().ifEmpty { packageName }
        val cleanPrice = app.price.trim().takeIf { it.isNotEmpty() }
        return PlayOfferInfo(
            packageName = cleanPkg,
            isFree = app.isFree,
            formattedPrice = cleanPrice,
            sizeBytes = app.size,
            versionCode = app.versionCode,
            versionName = app.versionName.trim()
        )
    }

    private suspend fun fetchBulkOffersWithSession(
        session: AuthenticatedSession,
        packageNames: List<String>
    ): Map<String, PlayOfferInfo> {
        if (packageNames.isEmpty()) return emptyMap()
        val capturingEngine = OfferCapturingHttpEngine(fdfeHttpClient)
        val client = PlayClient(
            engine = capturingEngine,
            sessions = PlaySessions { session }
        )
        val apps = client.apps.fdfeBulkDetails(packageNames)
        val captured = capturingEngine.capturedBody
        if (captured != null) {
            val parsed = parseBulkOffersFromResponseWrapper(captured)
            if (parsed.isNotEmpty()) return parsed
        }
        val out = LinkedHashMap<String, PlayOfferInfo>(apps.size)
        for (app in apps) {
            val pkg = app.packageName.trim()
            if (pkg.isEmpty()) continue
            out[pkg] = PlayOfferInfo(
                packageName = pkg,
                isFree = app.isFree,
                formattedPrice = app.price.trim().takeIf { it.isNotEmpty() },
                sizeBytes = app.size,
                versionCode = app.versionCode,
                versionName = app.versionName.trim()
            )
        }
        return out
    }

    private data class RawProtoOffer(
        val micros: Long = 0L,
        val currencyCode: String? = null,
        val formattedAmount: String? = null,
        val checkoutFlowRequired: Boolean? = null,
        val fullPriceMicros: Long? = null,
        val formattedFullAmount: String? = null,
        val offerType: Int = 0,
        val sale: Boolean = false
    )

    internal fun parseDetailsOfferFromResponseWrapper(bytes: ByteArray): PlayOfferInfo? {
        var result: PlayOfferInfo? = null
        forEachProtoField(bytes, 0, bytes.size) { rwField, rwWire, rwStart, rwEnd, _ ->
            if (rwField == 1 && rwWire == 2) { // Payload
                forEachProtoField(bytes, rwStart, rwEnd) { pField, pWire, pStart, pEnd, _ ->
                    if (pField == 2 && pWire == 2) { // DetailsResponse
                        forEachProtoField(bytes, pStart, pEnd) { dField, dWire, dStart, dEnd, _ ->
                            if (dField == 4 && dWire == 2 && result == null) { // Item
                                result = parseOfferInfoFromItemSlice(bytes, dStart, dEnd)
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    internal fun parseBulkOffersFromResponseWrapper(bytes: ByteArray): Map<String, PlayOfferInfo> {
        val out = LinkedHashMap<String, PlayOfferInfo>()
        forEachProtoField(bytes, 0, bytes.size) { rwField, rwWire, rwStart, rwEnd, _ ->
            if (rwField == 1 && rwWire == 2) { // Payload
                forEachProtoField(bytes, rwStart, rwEnd) { pField, pWire, pStart, pEnd, _ ->
                    if (pField == 19 && pWire == 2) { // BulkDetailsResponse
                        forEachProtoField(bytes, pStart, pEnd) { bField, bWire, bStart, bEnd, _ ->
                            if (bField == 1 && bWire == 2) { // BulkDetailsEntry
                                forEachProtoField(bytes, bStart, bEnd) { eField, eWire, eStart, eEnd, _ ->
                                    if (eField == 1 && eWire == 2) { // Item
                                        parseOfferInfoFromItemSlice(bytes, eStart, eEnd)?.let { info ->
                                            out[info.packageName] = info
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun parseOfferInfoFromItemSlice(bytes: ByteArray, start: Int, end: Int): PlayOfferInfo? {
        var itemId = ""
        var appPackageName = ""
        var sizeBytes = 0L
        var versionCode = 0L
        var versionName = ""
        var isOwnedInLibrary = false
        val offers = ArrayList<RawProtoOffer>(2)

        forEachProtoField(bytes, start, end) { field, wire, vStart, vEnd, _ ->
            when {
                field == 1 && wire == 2 -> itemId = bytes.decodeToString(vStart, vEnd).trim()
                field == 8 && wire == 2 -> offers.add(parseOfferSlice(bytes, vStart, vEnd))
                field == 9 && wire == 2 -> { // Availability
                    forEachProtoField(bytes, vStart, vEnd) { avField, avWire, avStart, avEnd, _ ->
                        if (avField == 17 && avWire == 2) { // OwnershipInfo
                            forEachProtoField(bytes, avStart, avEnd) { owField, owWire, _, _, owVarint ->
                                when {
                                    owField == 1 && owWire == 0 && owVarint > 0L -> isOwnedInLibrary = true
                                    owField == 2 && owWire == 0 && owVarint > 0L -> isOwnedInLibrary = true
                                    owField == 6 && owWire == 2 -> isOwnedInLibrary = true
                                    owField == 7 && owWire == 0 && owVarint != 0L -> isOwnedInLibrary = true
                                    owField == 10 && owWire == 2 -> isOwnedInLibrary = true
                                    owField == 11 && owWire == 2 -> isOwnedInLibrary = true
                                    owField == 14 && owWire == 0 && owVarint > 0L -> isOwnedInLibrary = true
                                }
                            }
                        }
                    }
                }
                field == 13 && wire == 2 -> { // DocumentDetails
                    forEachProtoField(bytes, vStart, vEnd) { ddField, ddWire, ddStart, ddEnd, _ ->
                        if (ddField == 1 && ddWire == 2) { // AppDetails
                            forEachProtoField(bytes, ddStart, ddEnd) { adField, adWire, adStart, adEnd, adVarint ->
                                when {
                                    adField == 3 && adWire == 0 && adVarint > 0L -> versionCode = adVarint
                                    adField == 4 && adWire == 2 -> versionName = bytes.decodeToString(adStart, adEnd).trim()
                                    adField == 9 && adWire == 0 && adVarint > 0L -> sizeBytes = adVarint
                                    adField == 14 && adWire == 2 -> appPackageName = bytes.decodeToString(adStart, adEnd).trim()
                                }
                            }
                        }
                    }
                }
            }
        }

        val pkg = appPackageName.ifEmpty { itemId }
        if (pkg.isEmpty()) return null

        val offer = offers.firstOrNull { it.offerType == 1 } ?: offers.firstOrNull()
        if (offer == null) {
            return if (sizeBytes > 0L || versionCode > 0L || versionName.isNotEmpty()) {
                PlayOfferInfo(
                    packageName = pkg,
                    isFree = true,
                    formattedPrice = null,
                    sizeBytes = sizeBytes,
                    versionCode = versionCode,
                    versionName = versionName,
                    isOwnedInLibrary = isOwnedInLibrary
                )
            } else {
                null
            }
        }

        val micros = offer.micros.coerceAtLeast(0L)
        val currencyCode = offer.currencyCode?.trim()?.uppercase(Locale.US)
            ?.takeIf { it.length == 3 && it.all { ch -> ch in 'A'..'Z' } }
        val formattedAmount = offer.formattedAmount?.trim()?.takeIf { it.isNotEmpty() }
        val fullPriceMicros = offer.fullPriceMicros?.takeIf { it > micros && it > 0L }
        val formattedFullAmount = offer.formattedFullAmount?.trim()?.takeIf { it.isNotEmpty() }

        val isFree = micros == 0L
        val isFullDiscountFree = isFree && (fullPriceMicros != null || (offer.sale && formattedFullAmount != null))
        val effectivePrice = when {
            isFullDiscountFree -> "Free"
            isFree -> "Free"
            formattedAmount != null -> formattedAmount
            else -> null
        }
        val effectiveOriginal = if (
            formattedFullAmount != null &&
            formattedFullAmount != effectivePrice &&
            (fullPriceMicros != null || offer.sale)
        ) {
            formattedFullAmount
        } else {
            null
        }

        val ownedSignal = isOwnedInLibrary || (micros > 0L && offer.checkoutFlowRequired == false)

        return PlayOfferInfo(
            packageName = pkg,
            isFree = isFree,
            formattedPrice = effectivePrice,
            rawPriceMicros = micros,
            rawCurrencyCode = currencyCode,
            originalPrice = effectiveOriginal,
            rawOriginalPriceMicros = fullPriceMicros,
            isFullDiscountFree = isFullDiscountFree,
            sizeBytes = sizeBytes,
            versionCode = versionCode,
            versionName = versionName,
            checkoutFlowRequired = offer.checkoutFlowRequired,
            isOwnedInLibrary = ownedSignal
        )
    }

    private fun parseOfferSlice(bytes: ByteArray, start: Int, end: Int): RawProtoOffer {
        var micros = 0L
        var currencyCode: String? = null
        var formattedAmount: String? = null
        var checkoutFlowRequired: Boolean? = null
        var fullPriceMicros: Long? = null
        var formattedFullAmount: String? = null
        var offerType = 0
        var sale = false
        forEachProtoField(bytes, start, end) { field, wire, vStart, vEnd, varint ->
            when {
                field == 1 && wire == 0 -> micros = varint
                field == 2 && wire == 2 -> currencyCode = bytes.decodeToString(vStart, vEnd)
                field == 3 && wire == 2 -> formattedAmount = bytes.decodeToString(vStart, vEnd)
                field == 5 && wire == 0 -> checkoutFlowRequired = varint != 0L
                field == 6 && wire == 0 -> fullPriceMicros = varint
                field == 7 && wire == 2 -> formattedFullAmount = bytes.decodeToString(vStart, vEnd)
                field == 8 && wire == 0 -> offerType = varint.toInt()
                field == 22 && wire == 0 -> sale = varint != 0L
            }
        }
        return RawProtoOffer(
            micros = micros,
            currencyCode = currencyCode,
            formattedAmount = formattedAmount,
            checkoutFlowRequired = checkoutFlowRequired,
            fullPriceMicros = fullPriceMicros,
            formattedFullAmount = formattedFullAmount,
            offerType = offerType,
            sale = sale
        )
    }

    private inline fun forEachProtoField(
        bytes: ByteArray,
        start: Int,
        end: Int,
        onField: (fieldNumber: Int, wireType: Int, valueStart: Int, valueEnd: Int, varintValue: Long) -> Unit
    ) {
        var pos = start
        while (pos < end) {
            var tag = 0L
            var tagShift = 0
            while (pos < end) {
                val b = bytes[pos++].toInt() and 0xFF
                tag = tag or ((b and 0x7F).toLong() shl tagShift)
                if ((b and 0x80) == 0) break
                tagShift += 7
                if (tagShift >= 64) return
            }
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            if (fieldNumber <= 0) return
            when (wireType) {
                0 -> {
                    var value = 0L
                    var shift = 0
                    val valueStart = pos
                    while (pos < end) {
                        val b = bytes[pos++].toInt() and 0xFF
                        value = value or ((b and 0x7F).toLong() shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                        if (shift >= 64) return
                    }
                    onField(fieldNumber, wireType, valueStart, pos, value)
                }
                1 -> {
                    val next = (pos + 8).coerceAtMost(end)
                    onField(fieldNumber, wireType, pos, next, 0L)
                    pos = next
                }
                2 -> {
                    var len = 0
                    var lenShift = 0
                    while (pos < end) {
                        val b = bytes[pos++].toInt() and 0xFF
                        len = len or ((b and 0x7F) shl lenShift)
                        if ((b and 0x80) == 0) break
                        lenShift += 7
                        if (lenShift >= 32) return
                    }
                    if (len < 0) return
                    val valueEnd = (pos + len).coerceAtMost(end)
                    onField(fieldNumber, wireType, pos, valueEnd, len.toLong())
                    pos = valueEnd
                }
                5 -> {
                    val next = (pos + 4).coerceAtMost(end)
                    onField(fieldNumber, wireType, pos, next, 0L)
                    pos = next
                }
                3, 4 -> return
                else -> return
            }
        }
    }

    private val lastCountryRefreshByAccount = ConcurrentHashMap<String, Long>()
    private val COUNTRY_REFRESH_TTL_MS = 6L * 60L * 60L * 1000L

    /**
     * Re-verifies the active authenticated account's real Google Play billing country
     * off the main thread (rate-limited per account) to auto-heal stale cached regions
     * without ever overwriting with unverified IP/locale fallbacks.
     */
    fun refreshActiveAccountCountryAsync(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        val accountId = _activeAccountId.value ?: return
        val session = cachedSession ?: return
        val now = System.currentTimeMillis()
        val lastAt = lastCountryRefreshByAccount[accountId] ?: 0L
        if (!force && (now - lastAt) < COUNTRY_REFRESH_TTL_MS) return
        lastCountryRefreshByAccount[accountId] = now

        scope.launch {
            val (code, name, detected) = detectAccountCountry(appContext, session)
            if (!detected) return@launch
            val previousCode = _savedAccounts.value
                .firstOrNull { it.accountId == accountId }
                ?.countryCode
            updateAccountMetadata(
                context = appContext,
                accountId = accountId,
                countryCode = code,
                countryName = name
            )
            if (_activeAccountId.value == accountId) {
                RegionManager.setAccountCountry(code, name)
                if (previousCode == null || !code.equals(previousCode, ignoreCase = true)) {
                    _accountChangeVersion.update { it + 1L }
                }
            }
        }
    }

    private suspend fun detectAccountCountry(
        context: Context,
        session: AuthenticatedSession
    ): Triple<String, String, Boolean> {
        val bulkOffers = runCatching {
            fetchBulkOffersWithSession(
                session,
                STOREFRONT_PROBE_PACKAGES + "com.chucklefish.stardewvalley"
            )
        }.getOrDefault(emptyMap())

        // Prefer the authoritative ISO-4217 currency code from Play DFE before parsing formatted price strings.
        val fdfeCode = bulkOffers.values.firstNotNullOfOrNull { offer ->
            val rawCurr = offer.rawCurrencyCode?.trim()?.uppercase(Locale.US)
            when {
                !rawCurr.isNullOrEmpty() && rawCurr == "USD" && !offer.isFree -> "US"
                !rawCurr.isNullOrEmpty() -> RegionManager.countryCodeFromPrice(rawCurr)
                else -> RegionManager.countryCodeFromPrice(offer.formattedPrice)
            }
        } ?: bulkOffers.values.firstNotNullOfOrNull { offer ->
            RegionManager.countryCodeFromPrice(offer.formattedPrice)
        } ?: if (bulkOffers.values.any { it.rawCurrencyCode.equals("USD", ignoreCase = true) && !it.isFree }) {
            "US"
        } else {
            null
        }

        val probedCode = fdfeCode ?: runCatching {
            val client = PlayClient(
                engine = fdfeHttpClient,
                sessions = PlaySessions { session }
            )
            val apps = client.apps.details(
                STOREFRONT_PROBE_PACKAGES,
                ItemFields.of(AppField.PRICE)
            )
            apps.firstNotNullOfOrNull { app ->
                val p = app.price.trim()
                RegionManager.countryCodeFromPrice(p) ?: if (
                    p.contains("US$", ignoreCase = true) ||
                    (p.startsWith("$") && p.any { it.isDigit() })
                ) {
                    "US"
                } else {
                    null
                }
            }
        }.getOrNull()

        val resolvedCode = probedCode
            ?: RegionManager.resolveFallbackCountryCode(context, session.locale)
        val resolvedName = RegionManager.resolveCountryName(resolvedCode)
        return Triple(resolvedCode, resolvedName, probedCode != null)
    }

    private suspend fun renewSessionLocked(
        appContext: Context,
        current: AuthenticatedSession?,
        email: String,
        aasToken: String
    ): AuthenticatedSession {
        val currentAbiCompatible = current != null &&
            com.ios27.appstore.installer.root.ApkCompatibilityValidator
                .isDeviceProfileAbiCompatibleWithHost(current.device.properties["Platforms"])
        val device = if (currentAbiCompatible) current!!.device else resolveDeviceProfile(appContext)
        val locale = current?.locale ?: Locale.getDefault()

        return if (currentAbiCompatible &&
            current!!.gsfId.isNotBlank() &&
            current.deviceConfigToken.isNotBlank()
        ) {
            val newAuthToken = mintPlayBearerToken(
                session = current,
                email = email,
                aasToken = aasToken
            )
            current.copy(
                email = email,
                authToken = newAuthToken,
                aasToken = aasToken
            )
        } else {
            sessionFactory.authenticate(
                email = email,
                token = aasToken,
                tokenType = TokenType.AAS,
                device = device,
                locale = locale
            ).copy(email = email, aasToken = aasToken)
        }
    }

    private suspend fun exchangeOAuthForAasToken(
        device: DeviceProfile,
        locale: Locale,
        emailHint: String,
        oauthToken: String
    ): Pair<String, String> {
        val props = device.properties
        val buildDevice = props["Build.DEVICE"] ?: "husky"
        val buildId = props["Build.ID"] ?: "UD1A.231105.003.B"
        val sdkInt = props["Build.VERSION.SDK_INT"] ?: "34"
        val gsfVersion = props["GSF.version"] ?: "240913044"

        val headers = mapOf(
            "app" to "com.android.vending",
            "User-Agent" to "GoogleAuth/1.4 ($buildDevice $buildId)"
        )
        val params = buildMap {
            put("sdk_version", sdkInt)
            if (emailHint.isNotBlank()) {
                put("Email", emailHint)
            }
            put("google_play_services_version", gsfVersion)
            put("device_country", locale.country.lowercase(Locale.ROOT).ifBlank { "us" })
            put("lang", locale.language.lowercase(Locale.ROOT).ifBlank { "en" })
            put("callerSig", GMS_SIGNING_CERT_SHA1)
            put("service", "ac2dm")
            put("add_account", "1")
            put("get_accountid", "1")
            put("ACCESS_TOKEN", "1")
            put("callerPkg", "com.google.android.gms")
            put("Token", oauthToken)
            put("droidguard_results", "null")
        }

        val response = httpClient.post(
            url = PlayEndpoints.URL_AUTH,
            headers = headers,
            query = params
        )
        val bodyText = response.body.decodeToString()
        val parsed = OkHttpPlayHttpClient.parseAuthKeyValues(bodyText)
        if (!response.isSuccessful) {
            val errDetail = parsed["Error"] ?: parsed["ErrorDetail"] ?: response.message.ifBlank {
                "HTTP ${response.code}"
            }
            throw PlayException.Unauthorized(response.code, "AAS token exchange failed: $errDetail")
        }

        val aasToken = parsed["Token"]?.takeIf { it.isNotBlank() }
            ?: parsed["Auth"]?.takeIf { it.isNotBlank() }
            ?: throw PlayException.Unauthorized(401, "Google Auth did not return an AAS token")
        val resolvedEmail = parsed["Email"]?.takeIf { it.isNotBlank() } ?: emailHint
        return aasToken to resolvedEmail
    }

    private suspend fun mintPlayBearerToken(
        session: AuthenticatedSession,
        email: String,
        aasToken: String
    ): String {
        val props = session.device.properties
        val buildDevice = props["Build.DEVICE"] ?: "husky"
        val buildId = props["Build.ID"] ?: "UD1A.231105.003.B"
        val sdkInt = props["Build.VERSION.SDK_INT"] ?: "34"
        val gsfVersion = props["GSF.version"] ?: "240913044"

        val headers = buildMap {
            put("app", "com.google.android.gms")
            put("User-Agent", "GoogleAuth/1.4 ($buildDevice $buildId)")
            if (session.gsfId.isNotBlank()) {
                put("device", session.gsfId)
            }
        }
        val params = buildMap {
            if (session.gsfId.isNotBlank()) {
                put("androidId", session.gsfId)
            }
            put("sdk_version", sdkInt)
            put("Email", email)
            put("google_play_services_version", gsfVersion)
            put("device_country", session.locale.country.lowercase(Locale.ROOT).ifBlank { "us" })
            put("lang", session.locale.language.lowercase(Locale.ROOT).ifBlank { "en" })
            put("callerSig", GMS_SIGNING_CERT_SHA1)
            put("app", "com.android.vending")
            put("client_sig", GMS_SIGNING_CERT_SHA1)
            put("callerPkg", "com.google.android.gms")
            put("Token", aasToken)
            put("oauth2_foreground", "1")
            put("token_request_options", "CAA4AVAB")
            put("check_email", "1")
            put("system_partition", "1")
            put("droidguard_results", "null")
            put("service", "oauth2:https://www.googleapis.com/auth/googleplay")
        }

        val response = httpClient.post(
            url = PlayEndpoints.URL_AUTH,
            headers = headers,
            query = params
        )
        val parsed = OkHttpPlayHttpClient.parseAuthKeyValues(response.body.decodeToString())
        if (!response.isSuccessful) {
            val reason = parsed["Error"] ?: "HTTP ${response.code}"
            throw PlayException.Unauthorized(response.code, "Token refresh failed: $reason")
        }
        return parsed["Auth"]?.takeIf { it.isNotBlank() }
            ?: throw PlayException.Unauthorized(401, "Could not renew Google Play OAuth token")
    }

    private suspend fun restorePersistedSession(context: Context): AuthenticatedSession? =
        authMutex.withLock {
            val prefs = encryptedPrefs(context)
            restorePersistedSessionLocked(context, prefs)
        }

    private fun restorePersistedSessionLocked(
        context: Context,
        prefs: SharedPreferences?
    ): AuthenticatedSession? {
        if (prefs == null) return null
        return try {
            ensureVaultLoadedLocked(context, prefs)
            if (vaultEntries.isEmpty()) {
                RegionManager.initDeviceFallback(context)
                _authState.value = PlayAuthState.SignedOut
                return null
            }

            val activeId = _activeAccountId.value
                ?.takeIf { id -> vaultEntries.any { it.accountId == id } }
                ?: vaultEntries.first().accountId
            val activeEntry = vaultEntries.first { it.accountId == activeId }
            val session = reconstructSession(context, activeEntry) ?: return null

            cachedSession = session
            cachedTokenTimestampMs = activeEntry.tokenTimestampMs
            _activeAccountId.value = activeEntry.accountId
            RegionManager.setAccountCountry(activeEntry.countryCode, activeEntry.countryName)
            _authState.value = PlayAuthState.SignedIn(
                email = session.email,
                gsfId = session.gsfId
            )

            // Re-verify storefront country in background once per launch to auto-heal stale regions.
            refreshActiveAccountCountryAsync(context, force = !activeEntry.countryDetected)
            session
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to restore persisted Play vault", t)
            null
        }
    }

    private fun ensureVaultLoadedLocked(context: Context, prefs: SharedPreferences?) {
        if (prefs == null) return
        if (vaultEntries.isNotEmpty()) return

        val rawVault = prefs.getString(KEY_VAULT_ACCOUNTS_JSON, null)
        if (!rawVault.isNullOrBlank()) {
            val parsed = parseVaultArray(rawVault)
            if (parsed.isNotEmpty()) {
                val savedActiveId = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
                    ?.takeIf { id -> parsed.any { it.accountId == id } }
                    ?: parsed.first().accountId
                vaultEntries = parsed
                _savedAccounts.value = parsed.map { it.toStoredAccount() }
                _activeAccountId.value = savedActiveId
                return
            }
        }

        // Seamless legacy single-account migration.
        val migrated = migrateLegacySingleAccountLocked(context, prefs)
        if (migrated != null) {
            vaultEntries = listOf(migrated)
            _savedAccounts.value = listOf(migrated.toStoredAccount())
            _activeAccountId.value = migrated.accountId
            persistVaultLocked(prefs, vaultEntries, migrated.accountId)
            clearLegacyKeysLocked(prefs)
        }
    }

    private fun migrateLegacySingleAccountLocked(
        context: Context,
        prefs: SharedPreferences
    ): VaultEntry? {
        val blob = prefs.getString(KEY_SESSION_JSON, null)
        val timestamp = prefs.getLong(KEY_TOKEN_TIMESTAMP, 0L)
        val restored = if (!blob.isNullOrBlank()) {
            runCatching { json.decodeFromString(AuthenticatedSession.serializer(), blob) }.getOrNull()
        } else {
            null
        }

        val session = restored ?: run {
            val email = prefs.getString(KEY_EMAIL, null)?.takeIf { it.isNotBlank() } ?: return null
            val aasToken = prefs.getString(KEY_AAS_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
            val gsfId = prefs.getString(KEY_GSF_ID, null).orEmpty()
            val authToken = prefs.getString(KEY_AUTH_TOKEN, null).orEmpty()
            val localeTag = prefs.getString(KEY_LOCALE, null)
            val locale = if (!localeTag.isNullOrBlank()) Locale.forLanguageTag(localeTag) else Locale.getDefault()
            AuthenticatedSession(
                email = email,
                authToken = authToken,
                aasToken = aasToken,
                device = resolveDeviceProfile(context),
                locale = locale,
                gsfId = gsfId,
                deviceConfigToken = "",
                checkinConsistencyToken = ""
            )
        }

        val accountId = computeAccountId(session.email, session.gsfId)
        val fallbackCode = RegionManager.resolveFallbackCountryCode(context, session.locale)
        return VaultEntry(
            accountId = accountId,
            sessionJson = blob ?: encodeSession(session),
            email = session.email,
            aasToken = session.aasToken.orEmpty(),
            gsfId = session.gsfId,
            authToken = session.authToken,
            localeTag = session.locale.toLanguageTag(),
            tokenTimestampMs = timestamp,
            displayName = session.userProfile?.name?.trim()?.takeIf { it.isNotEmpty() },
            avatarUrl = session.userProfile?.artwork?.url?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { upgradePlayImageUrl(it, 256) },
            countryCode = fallbackCode,
            countryName = RegionManager.resolveCountryName(fallbackCode),
            countryDetected = false
        )
    }

    private fun applyActiveVaultStateLocked(
        prefs: SharedPreferences?,
        entries: List<VaultEntry>,
        activeId: String?,
        activeSession: AuthenticatedSession?,
        timestampMs: Long
    ) {
        vaultEntries = entries
        cachedSession = activeSession
        cachedTokenTimestampMs = timestampMs
        _savedAccounts.value = entries.map { it.toStoredAccount() }
        _activeAccountId.value = activeId
        persistVaultLocked(prefs, entries, activeId)
    }

    private fun persistVaultLocked(
        prefs: SharedPreferences?,
        entries: List<VaultEntry>,
        activeId: String?
    ) {
        if (prefs == null) return
        try {
            val arr = JSONArray()
            entries.forEach { entry ->
                arr.put(JSONObject().apply {
                    put("accountId", entry.accountId)
                    put("sessionJson", entry.sessionJson)
                    put("email", entry.email)
                    put("aasToken", entry.aasToken)
                    put("gsfId", entry.gsfId)
                    put("authToken", entry.authToken)
                    put("localeTag", entry.localeTag)
                    put("tokenTimestampMs", entry.tokenTimestampMs)
                    if (!entry.displayName.isNullOrBlank()) put("displayName", entry.displayName)
                    if (!entry.avatarUrl.isNullOrBlank()) put("avatarUrl", entry.avatarUrl)
                    put("countryCode", entry.countryCode)
                    put("countryName", entry.countryName)
                    put("countryDetected", entry.countryDetected)
                })
            }
            prefs.edit().apply {
                putString(KEY_VAULT_ACCOUNTS_JSON, arr.toString())
                if (activeId != null) putString(KEY_ACTIVE_ACCOUNT_ID, activeId)
                else remove(KEY_ACTIVE_ACCOUNT_ID)
            }.apply()
        } catch (t: Throwable) {
            Log.w(TAG, "Encrypted vault persistence failed", t)
        }
    }

    private fun clearLegacyKeysLocked(prefs: SharedPreferences?) {
        prefs?.edit()
            ?.remove(KEY_EMAIL)
            ?.remove(KEY_AAS_TOKEN)
            ?.remove(KEY_GSF_ID)
            ?.remove(KEY_AUTH_TOKEN)
            ?.remove(KEY_LOCALE)
            ?.remove(KEY_SESSION_JSON)
            ?.remove(KEY_TOKEN_TIMESTAMP)
            ?.apply()
    }

    private fun parseVaultArray(raw: String): List<VaultEntry> = runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<VaultEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val email = obj.optString("email").trim()
            val gsfId = obj.optString("gsfId").trim()
            val aasToken = obj.optString("aasToken").trim()
            val sessionJson = obj.optString("sessionJson")
            if (email.isBlank() && sessionJson.isBlank()) continue
            val accountId = obj.optString("accountId").trim()
                .ifBlank { computeAccountId(email, gsfId) }
            val countryCode = RegionManager.normalizeCountryCode(obj.optString("countryCode")) ?: "US"
            val countryName = obj.optString("countryName").trim()
                .ifBlank { RegionManager.resolveCountryName(countryCode) }
            out += VaultEntry(
                accountId = accountId,
                sessionJson = sessionJson,
                email = email,
                aasToken = aasToken,
                gsfId = gsfId,
                authToken = obj.optString("authToken"),
                localeTag = obj.optString("localeTag"),
                tokenTimestampMs = obj.optLong("tokenTimestampMs", 0L),
                displayName = obj.optString("displayName").trim().takeIf { it.isNotEmpty() },
                avatarUrl = obj.optString("avatarUrl").trim().takeIf { it.isNotEmpty() },
                countryCode = countryCode,
                countryName = countryName,
                countryDetected = obj.optBoolean("countryDetected", false)
            )
        }
        out
    }.getOrDefault(emptyList())

    private fun reconstructSession(context: Context, entry: VaultEntry): AuthenticatedSession? {
        val decoded = if (entry.sessionJson.isNotBlank()) {
            runCatching {
                json.decodeFromString(AuthenticatedSession.serializer(), entry.sessionJson)
            }.getOrNull()
        } else {
            null
        }
        if (decoded != null) return decoded
        if (entry.email.isBlank() || entry.aasToken.isBlank()) return null
        val locale = if (entry.localeTag.isNotBlank()) {
            Locale.forLanguageTag(entry.localeTag)
        } else {
            Locale.getDefault()
        }
        return AuthenticatedSession(
            email = entry.email,
            authToken = entry.authToken,
            aasToken = entry.aasToken,
            device = resolveDeviceProfile(context),
            locale = locale,
            gsfId = entry.gsfId,
            deviceConfigToken = "",
            checkinConsistencyToken = ""
        )
    }

    private fun encodeSession(session: AuthenticatedSession): String =
        runCatching { json.encodeToString(AuthenticatedSession.serializer(), session) }.getOrDefault("")

    fun computeAccountId(email: String, gsfId: String): String {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        if (cleanEmail.contains("@")) return cleanEmail
        val cleanGsf = gsfId.trim()
        if (cleanGsf.isNotEmpty()) return cleanGsf
        return cleanEmail.ifBlank { "play_account" }
    }

    private fun encryptedPrefs(context: Context): SharedPreferences? {
        cachedEncryptedPrefs?.let { return it }
        return synchronized(this) {
            cachedEncryptedPrefs?.let { return@synchronized it }
            try {
                val appContext = context.applicationContext
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                ).also { cachedEncryptedPrefs = it }
            } catch (t: Throwable) {
                Log.w(TAG, "EncryptedSharedPreferences unavailable", t)
                null
            }
        }
    }

    private fun isProbablyEmulator(): Boolean {
        val abis = Build.SUPPORTED_ABIS.joinToString(",")
        return !abis.contains("arm", ignoreCase = true) ||
            Build.FINGERPRINT.startsWith("generic", ignoreCase = true) ||
            Build.FINGERPRINT.contains("sdk_gphone", ignoreCase = true) ||
            Build.MODEL.contains("sdk_gphone", ignoreCase = true) ||
            Build.MODEL.contains("Emulator", ignoreCase = true) ||
            Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
            Build.HARDWARE.contains("ranchu", ignoreCase = true)
    }

    private fun readableAuthError(t: Throwable): String = when (t) {
        is PlayException.Unauthorized ->
            t.reason.ifBlank { "Google rejected the login credentials (${t.code})." }
        is PlayException.RateLimited ->
            "Google Play is rate-limiting sign-in requests. Please wait a moment and try again."
        is PlayException.ServerError ->
            "Google Play server error (${t.code}). Please try again."
        else ->
            t.message?.takeIf { it.isNotBlank() } ?: "Google Play authentication failed."
    }
}
