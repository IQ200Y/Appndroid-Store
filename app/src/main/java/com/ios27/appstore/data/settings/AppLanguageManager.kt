package com.ios27.appstore.data.settings

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.text.TextUtils
import android.view.View
import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class AppLanguageOption(
    val tag: String,
    val nativeName: String
)

/**
 * Persistent process-wide in-app language manager supporting System Default (`""`)
 * and 12 localized languages in their native scripts.
 *
 * Hydrates synchronously from [SharedPreferences] on cold start so Frame 1 renders
 * with the user's chosen language and layout direction without flicker, syncs
 * Android 13+ [LocaleManager.applicationLocales], and builds configuration-wrapped
 * [Context] instances for instant Compose recomposition across all API levels.
 */
object AppLanguageManager {

    internal const val PREFS_NAME = "ios27_app_settings_v1"
    internal const val KEY_APP_LANGUAGE_TAG = "app_language_tag"

    const val TAG_SYSTEM_DEFAULT = ""

    val SUPPORTED_LANGUAGES: List<AppLanguageOption> = listOf(
        AppLanguageOption(tag = "", nativeName = "System Default"),
        AppLanguageOption(tag = "en", nativeName = "English"),
        AppLanguageOption(tag = "ar", nativeName = "العربية"),
        AppLanguageOption(tag = "fr", nativeName = "Français"),
        AppLanguageOption(tag = "es", nativeName = "Español"),
        AppLanguageOption(tag = "de", nativeName = "Deutsch"),
        AppLanguageOption(tag = "tr", nativeName = "Türkçe"),
        AppLanguageOption(tag = "ru", nativeName = "Русский"),
        AppLanguageOption(tag = "it", nativeName = "Italiano"),
        AppLanguageOption(tag = "pt", nativeName = "Português"),
        AppLanguageOption(tag = "ja", nativeName = "日本語"),
        AppLanguageOption(tag = "ko", nativeName = "한국어"),
        AppLanguageOption(tag = "zh-CN", nativeName = "中文 (简体)")
    )

    private val SUPPORTED_TAG_SET: Set<String> = SUPPORTED_LANGUAGES.map { it.tag }.toSet()
    private val RTL_LANGUAGE_CODES: Set<String> = setOf(
        "ar", "he", "iw", "fa", "ur", "ps", "sd", "yi", "ug"
    )

    private val initLock = Any()

    @Volatile
    private var initialized = false

    @Volatile
    private var initialSystemLocale: Locale = Locale.getDefault()

    private val _currentLanguageTagFlow = MutableStateFlow(TAG_SYSTEM_DEFAULT)
    val currentLanguageTagFlow: StateFlow<String> = _currentLanguageTagFlow.asStateFlow()

    val currentLanguageTag: String
        get() = _currentLanguageTagFlow.value

    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        synchronized(initLock) {
            if (initialized) return
            initialSystemLocale = readSystemLocale(appContext)
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val tag = hydrateFromPreferences(prefs, appContext)
            initialized = true
            runCatching { Locale.setDefault(effectiveLocale(appContext, tag)) }
        }
    }

    internal fun hydrateFromPreferences(
        prefs: SharedPreferences,
        context: Context? = null
    ): String {
        val rawStored = prefs.getString(KEY_APP_LANGUAGE_TAG, null)
        val tag = if (rawStored != null) {
            normalizeTag(rawStored)
        } else {
            val osAppTag = readPlatformApplicationLocaleTag(context)
            normalizeTag(osAppTag)
        }
        _currentLanguageTagFlow.value = tag
        return tag
    }

    /**
     * Persists [languageTag] synchronously, updates [currentLanguageTagFlow],
     * updates JVM default [Locale], and syncs Android 13+ [LocaleManager.applicationLocales].
     * Returns `true` if the normalized tag changed.
     */
    fun setLanguage(context: Context, languageTag: String): Boolean {
        val appContext = context.applicationContext
        init(appContext)
        val normalized = normalizeTag(languageTag)
        val changed: Boolean
        synchronized(initLock) {
            changed = _currentLanguageTagFlow.value != normalized
            _currentLanguageTagFlow.value = normalized
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_APP_LANGUAGE_TAG, normalized)
                .apply()
            runCatching { Locale.setDefault(effectiveLocale(appContext, normalized)) }
            syncPlatformLocaleManager(appContext, normalized)
        }
        return changed
    }

    fun normalizeTag(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return TAG_SYSTEM_DEFAULT
        if (trimmed in SUPPORTED_TAG_SET) return trimmed

        val canonical = trimmed.replace('_', '-')
        if (canonical.equals("zh", ignoreCase = true) ||
            canonical.equals("zh-CN", ignoreCase = true) ||
            canonical.startsWith("zh-Hans", ignoreCase = true)
        ) {
            return "zh-CN"
        }

        val exactIgnoreCase = SUPPORTED_LANGUAGES.firstOrNull {
            it.tag.isNotEmpty() && it.tag.equals(canonical, ignoreCase = true)
        }
        if (exactIgnoreCase != null) return exactIgnoreCase.tag

        val base = canonical.substringBefore('-').lowercase(Locale.ROOT)
        return SUPPORTED_LANGUAGES.firstOrNull { it.tag == base }?.tag ?: TAG_SYSTEM_DEFAULT
    }

    fun optionFor(languageTag: String = currentLanguageTag): AppLanguageOption {
        val normalized = normalizeTag(languageTag)
        return SUPPORTED_LANGUAGES.firstOrNull { it.tag == normalized } ?: SUPPORTED_LANGUAGES.first()
    }

    fun nativeNameFor(languageTag: String = currentLanguageTag): String =
        optionFor(languageTag).nativeName

    fun effectiveLocale(
        context: Context? = null,
        languageTag: String = currentLanguageTag
    ): Locale {
        val normalized = normalizeTag(languageTag)
        return when (normalized) {
            TAG_SYSTEM_DEFAULT -> readSystemLocale(context)
            "zh-CN" -> Locale.SIMPLIFIED_CHINESE
            else -> runCatching { Locale.forLanguageTag(normalized) }
                .getOrNull()
                ?.takeIf { it.language.isNotBlank() }
                ?: Locale.US
        }
    }

    /**
     * Resolves a canonical cache/API language key (`en`, `ar`, `zh-CN`, etc.) from
     * [languageTag] or the system default locale when [languageTag] is `""`.
     */
    fun effectiveLanguageKey(
        context: Context? = null,
        languageTag: String = currentLanguageTag
    ): String {
        val normalized = normalizeTag(languageTag)
        if (normalized == "zh-CN") return "zh-CN"
        if (normalized.isNotEmpty()) return normalized
        val locale = effectiveLocale(context, normalized)
        val lang = locale.language.lowercase(Locale.ROOT).ifBlank { "en" }
        return if (lang == "zh") "zh-CN" else lang
    }

    fun isRtl(
        languageTag: String = currentLanguageTag,
        locale: Locale = effectiveLocale(languageTag = languageTag)
    ): Boolean {
        val normalized = normalizeTag(languageTag)
        if (normalized == "ar") return true
        if (normalized.isNotEmpty() && normalized != "ar") return false
        val layoutRtl = runCatching {
            TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
        }.getOrDefault(false)
        return layoutRtl || locale.language.lowercase(Locale.ROOT) in RTL_LANGUAGE_CODES
    }

    /**
     * Wraps [baseContext] with a configuration-localized [Resources]/[AssetManager] for
     * [languageTag] while preserving the [ContextWrapper] base chain so `findActivity()`,
     * `startActivity()`, and system services continue resolving through the host Activity.
     */
    fun createLocalizedContext(
        baseContext: Context,
        languageTag: String = currentLanguageTag
    ): Context = runCatching {
        val locale = effectiveLocale(baseContext, languageTag)
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val localized = baseContext.createConfigurationContext(config)
        object : ContextWrapper(baseContext) {
            override fun getResources(): Resources = localized.resources
            override fun getAssets(): AssetManager = localized.assets
            override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
                localized.createConfigurationContext(overrideConfiguration)
        }
    }.getOrElse { baseContext }

    /**
     * Combines the chosen in-app language with [baseLocale]'s region/country (or
     * [RegionManager.effectiveCountryCode]) so Play Store catalog requests localize
     * descriptions/titles/changelogs independently of Store Region.
     */
    fun effectivePlayLocale(
        baseLocale: Locale = Locale.getDefault(),
        languageTag: String = currentLanguageTag
    ): Locale {
        val chosen = effectiveLocale(languageTag = languageTag)
        val lang = chosen.language.ifBlank { "en" }
        val region = RegionManager.normalizeCountryCode(baseLocale.country)
            ?: RegionManager.effectiveCountryCode()
        val builder = Locale.Builder()
            .setLanguage(lang)
            .setRegion(region)
        if (chosen.script.isNotBlank()) {
            builder.setScript(chosen.script)
        }
        return runCatching { builder.build() }.getOrElse { Locale(lang, region) }
    }

    fun acceptLanguageHeader(
        baseLocale: Locale = Locale.getDefault(),
        languageTag: String = currentLanguageTag
    ): String {
        val normalized = normalizeTag(languageTag)
        val playLocale = effectivePlayLocale(baseLocale, normalized)
        return if (normalized == "zh-CN") {
            "zh-CN,zh;q=0.9,${playLocale.toLanguageTag()};q=0.8"
        } else {
            val tag = playLocale.toLanguageTag()
            val lang = playLocale.language
            if (tag.equals(lang, ignoreCase = true)) tag else "$tag,$lang;q=0.9"
        }
    }

    private fun readSystemLocale(context: Context?): Locale {
        val sysResourcesLocale = runCatching {
            val locales = Resources.getSystem().configuration.locales
            if (!locales.isEmpty) locales[0] else null
        }.getOrNull()
        if (sysResourcesLocale != null && sysResourcesLocale.language.isNotBlank()) {
            return sysResourcesLocale
        }
        val ctxLocale = runCatching {
            val locales = context?.resources?.configuration?.locales
            if (locales != null && !locales.isEmpty) locales[0] else null
        }.getOrNull()
        if (ctxLocale != null && ctxLocale.language.isNotBlank()) {
            return ctxLocale
        }
        return initialSystemLocale.takeIf { it.language.isNotBlank() } ?: Locale.US
    }

    private fun readPlatformApplicationLocaleTag(context: Context?): String? {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching {
            val localeManager = context.getSystemService(LocaleManager::class.java) ?: return null
            val appLocales = localeManager.applicationLocales
            if (appLocales.isEmpty) null else appLocales[0]?.toLanguageTag()
        }.getOrNull()
    }

    private fun syncPlatformLocaleManager(context: Context, normalizedTag: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        runCatching {
            val localeManager = context.getSystemService(LocaleManager::class.java) ?: return
            val targetList = if (normalizedTag.isEmpty()) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(normalizedTag)
            }
            if (localeManager.applicationLocales != targetList) {
                localeManager.applicationLocales = targetList
            }
        }
    }

    internal fun resetForTesting() {
        synchronized(initLock) {
            initialized = false
            _currentLanguageTagFlow.value = TAG_SYSTEM_DEFAULT
        }
    }
}
