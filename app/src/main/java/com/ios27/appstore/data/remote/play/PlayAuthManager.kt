package com.ios27.appstore.data.remote.play

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.session.AnonymousSession
import com.aurora.gplayapi.session.DefaultPlaySessions
import com.aurora.gplayapi.session.PlaySession
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.data.settings.AppLanguageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the process-wide anonymous Google Play client and its cached session material.
 *
 * Construction is cheap and never touches the network. Session minting (checkin +
 * uploadDeviceConfig + `/auth`) happens lazily on the first [client] / [withRetry] call and is
 * cached by gplayapi's [DefaultPlaySessions] for ~8h. In addition, the minted
 * [AnonymousSession] is serialised and persisted in an encrypted store so a cold start can
 * reuse it instead of paying the mint cost again.
 *
 * ### Why EncryptedSharedPreferences instead of an encrypted DataStore
 *
 * `androidx.datastore:datastore-preferences` stores plain `String`/`Long` values; there is no
 * official encrypted DataStore artifact. `security-crypto`'s [MasterKey] exposes a Tink
 * `KeysetHandle`, not a `javax.crypto.SecretKey`, so hand-rolling AES-GCM over a DataStore
 * would require reaching into Tink internals (fragile across Tink versions).
 * [EncryptedSharedPreferences] is the supported, battle-tested `MasterKey` + AES256-GCM (values)
 * / AES256-SIV (keys) implementation on Android, so it is used here. The datastore dependency
 * remains declared for other preferences in the app.
 *
 * ### Anonymous sessions have no email/token
 *
 * Anonymous minting yields a device-bound [AnonymousSession] with no Google account, so the
 * `email`/`token` preference slots are intentionally blank; the meaningful cached material is
 * the device id ([DeviceProfile.id]), the checkin `gsfId`, the device-config / checkin tokens,
 * the serialised session blob and its creation timestamp. The slots are still written so a
 * future authenticated mode can reuse the same encrypted store without a migration.
 *
 * ### Outages
 *
 * Play's anonymous-session "dispenser" (checkin/device-config) can be unavailable. Callers
 * must never see that as a hard failure from setup: [client] and [invalidateAndRefresh] swallow
 * the error and record it in [lastError] / [isAvailable], so the UI can fall back to F-Droid.
 */
class PlayAuthManager(
    context: Context,
    private val device: DeviceProfile = DeviceRegistry.byId("px_9a") ?: DeviceRegistry.default,
    private val locale: Locale = Locale.US,
    okHttpClient: OkHttpClient = defaultOkHttpClient(),
    preferencesName: String = PREFS_NAME
) {
    private val appContext = context.applicationContext

    private val engine = OkHttpEngine(okHttpClient)
    private val defaultSessions = DefaultPlaySessions(engine, device, locale)

    /** Cached, fresh anonymous session restored from disk or minted this process. */
    @Volatile
    private var cachedSession: AnonymousSession? = null

    /** Whether the last session resolution succeeded. */
    @Volatile
    private var available = true

    /** Last failure encountered while resolving a session, for caller-side fallback UI. */
    @Volatile
    var lastError: Throwable? = null
        private set

    /** JSON codec for the session blob; gplayapi supplies all required serializers. */
    private val json = Json { ignoreUnknownKeys = true }

    /** Prevents concurrent 401/429 retries from stomping each other's fresh session mint. */
    private val refreshMutex = Mutex()
    private val sessionGeneration = AtomicLong(0L)

    /**
     * Resolves the current session, reusing a fresh on-disk session before asking
     * [DefaultPlaySessions] to mint one. Concurrent callers share gplayapi's in-flight mint.
     */
    private val sessions = object : PlaySessions {
        override suspend fun session(): PlaySession {
            GooglePlayAuthManager.currentAuthenticatedSession(appContext)?.let { signedIn ->
                markAvailable()
                return signedIn.copy(
                    locale = AppLanguageManager.effectivePlayLocale(signedIn.locale)
                )
            }

            cachedSession?.let { restored ->
                if (isFresh(restored) &&
                    restored.device.fingerprint == device.fingerprint &&
                    restored.device.properties["Platforms"] == device.properties["Platforms"] &&
                    com.ios27.appstore.installer.root.ApkCompatibilityValidator
                        .isDeviceProfileAbiCompatibleWithHost(restored.device.properties["Platforms"])
                ) {
                    return restored.copy(
                        locale = AppLanguageManager.effectivePlayLocale(restored.locale)
                    )
                }
            }

            val resolved = defaultSessions.session()
            if (resolved is AnonymousSession) {
                cachedSession = resolved
                persist(resolved)
            }
            markAvailable()
            return (resolved as? AnonymousSession)?.let { anon ->
                anon.copy(locale = AppLanguageManager.effectivePlayLocale(anon.locale))
            } ?: resolved
        }
    }

    /** One PlayClient per manager; it resolves the session afresh on every call. */
    private val playClient = PlayClient(engine, sessions)

    private val preferences: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        // KDoc above explains why EncryptedSharedPreferences is used instead of DataStore.
        EncryptedSharedPreferences.create(
            appContext,
            preferencesName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    init {
        // Restoring is synchronous (SharedPreferences) so the first client() call can reuse it.
        cachedSession = loadPersisted()
    }

    /**
     * Returns the shared [PlayClient]. Never throws: a dispenser outage is recorded in
     * [lastError] and reflected by [isAvailable] instead.
     */
    suspend fun client(): PlayClient {
        if (cachedSession == null) {
            try {
                sessions.session()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                recordFailure(t)
            }
        }
        return playClient
    }

    /**
     * Drops the cached anonymous session (in memory, in gplayapi and on disk) and mints a
     * fresh one. A mint failure is recorded, not thrown. Serialized with [refreshMutex] so
     * concurrent retries do not invalidate a session that another coroutine just minted.
     */
    suspend fun invalidateAndRefresh(expectedGeneration: Long? = null) {
        refreshMutex.withLock {
            if (expectedGeneration != null && sessionGeneration.get() != expectedGeneration) {
                return
            }
            if (GooglePlayAuthManager.currentAuthenticatedSession(appContext) != null) {
                val refreshed = GooglePlayAuthManager.refreshSessionIfNeeded(appContext, force = true)
                if (refreshed.isSuccess && refreshed.getOrNull() != null) {
                    sessionGeneration.incrementAndGet()
                    markAvailable()
                    return
                }
            }
            defaultSessions.invalidateAnonymous()
            cachedSession = null
            clearPersisted()
            try {
                val fresh = defaultSessions.session()
                if (fresh is AnonymousSession) {
                    cachedSession = fresh
                    persist(fresh)
                }
                sessionGeneration.incrementAndGet()
                markAvailable()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                recordFailure(t)
            }
        }
    }

    /**
     * Runs [block] against the shared client, retrying exactly once when Play rejects or
     * rate-limits the anonymous session (401/403/429). The retry invalidates every cache layer
     * and re-mints before invoking [block] again. Other failures (including plain
     * [IOException] network errors) are recorded in [lastError] and rethrown unchanged.
     */
    suspend fun <T> withRetry(block: suspend (PlayClient) -> T): T {
        val genBeforeCall = sessionGeneration.get()
        val client = client()
        return try {
            val result = block(client)
            markAvailable()
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            // gplayapi maps HTTP 403 to AppNotPurchased (its code also carries delivery
            // status 3, which is NOT transient); only the HTTP 403 case is retried here.
            val retryable = e is PlayException.Unauthorized ||
                e is PlayException.RateLimited ||
                (e is PlayException.AppNotPurchased && e.code == 403)
            if (retryable) {
                invalidateAndRefresh(expectedGeneration = genBeforeCall)
                val retried = try {
                    block(client)
                } catch (retryFailure: CancellationException) {
                    throw retryFailure
                } catch (retryFailure: Throwable) {
                    recordFailure(retryFailure)
                    throw retryFailure
                }
                markAvailable()
                retried
            } else {
                recordFailure(e)
                throw e
            }
        } catch (t: Throwable) {
            recordFailure(t)
            throw t
        }
    }

    /**
     * Resolves the current anonymous session so callers can read its gsfId /
     * device-config token for raw FDFE requests. Never throws.
     */
    suspend fun currentSession(): PlaySession? = runCatching { sessions.session() }.getOrNull()

    /** `false` after the most recent session resolution failed; lets callers fall back. */
    fun isAvailable(): Boolean = available

    /** Clears the last recorded failure (for example after the user retries manually). */
    fun clearError() {
        lastError = null
        available = true
    }

    private fun markAvailable() {
        available = true
        lastError = null
    }

    private fun recordFailure(t: Throwable) {
        available = false
        lastError = t
    }

    private fun isFresh(session: AnonymousSession): Boolean =
        System.currentTimeMillis() - session.mintedAtMillis < SESSION_TTL_MILLIS

    private fun loadPersisted(): AnonymousSession? = try {
        val blob = preferences.getString(KEY_SESSION_JSON, null) ?: return null
        val session = json.decodeFromString(AnonymousSession.serializer(), blob)
        if (isFresh(session) &&
            session.device.fingerprint == device.fingerprint &&
            session.device.properties["Platforms"] == device.properties["Platforms"] &&
            com.ios27.appstore.installer.root.ApkCompatibilityValidator
                .isDeviceProfileAbiCompatibleWithHost(session.device.properties["Platforms"])
        ) {
            session
        } else {
            null
        }
    } catch (_: Exception) {
        // Corrupted blob, unavailable Keystore or a device-config change: just re-mint.
        null
    }

    private fun persist(session: AnonymousSession) {
        try {
            preferences.edit()
                .putString(KEY_SESSION_JSON, json.encodeToString(AnonymousSession.serializer(), session))
                .putString(KEY_EMAIL, "")
                .putString(KEY_TOKEN, "")
                .putString(KEY_DEVICE_ID, session.device.id)
                .putString(KEY_GSF_ID, session.gsfId)
                .putLong(KEY_CREATED_AT, session.mintedAtMillis)
                .apply()
        } catch (_: Throwable) {
            // Persistence is best-effort: an unreadable Keystore must not break catalog access.
        }
    }

    private fun clearPersisted() {
        try {
            preferences.edit()
                .remove(KEY_SESSION_JSON)
                .remove(KEY_EMAIL)
                .remove(KEY_TOKEN)
                .remove(KEY_DEVICE_ID)
                .remove(KEY_GSF_ID)
                .remove(KEY_CREATED_AT)
                .apply()
        } catch (_: Throwable) {
            // Best-effort; the in-memory session was already dropped by the caller.
        }
    }

    companion object {
        private const val PREFS_NAME = "play_auth_encrypted"
        private const val KEY_SESSION_JSON = "session_json"
        private const val KEY_EMAIL = "email"
        private const val KEY_TOKEN = "token"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_GSF_ID = "gsf_id"
        private const val KEY_CREATED_AT = "created_at"

        /** Mirrors gplayapi's SessionCache TTL so a restored session is never past its prime. */
        private const val SESSION_TTL_MILLIS = 8L * 60L * 60L * 1000L

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val localizedReq = if (req.header("Accept-Language").isNullOrBlank()) {
                    req.newBuilder()
                        .header("Accept-Language", AppLanguageManager.acceptLanguageHeader())
                        .build()
                } else {
                    req
                }
                chain.proceed(localizedReq)
            }
            .build()
    }
}
