package com.ios27.appstore.data.repository

import androidx.compose.runtime.Immutable
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.ui.screens.TranslateLanguage
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request

@Immutable
data class TranslatedReviewTexts(
    val translatedTitle: String?,
    val translatedComment: String?,
    val translatedDeveloperReply: String?
)

/**
 * On-demand review translation repository backed by Google Translate's public `gtx`
 * endpoint over [NetworkModule.fastOkHttpClient] with bounded text- and review-level
 * in-memory LRU caches.
 */
object TranslationRepository {

    private const val MAX_TEXT_CACHE_ENTRIES = 400
    private const val MAX_REVIEW_CACHE_ENTRIES = 250

    private val RTL_LANGUAGE_CODES = setOf("ar", "fa", "ku", "ur", "he", "ps")

    val ALL_LANGUAGES: List<TranslateLanguage> = listOf(
        TranslateLanguage(code = "ar", name = "Arabic", nativeName = "العربية", isRtl = true),
        TranslateLanguage(code = "en", name = "English", nativeName = "English", isRtl = false),
        TranslateLanguage(code = "tr", name = "Turkish", nativeName = "Türkçe", isRtl = false),
        TranslateLanguage(code = "fr", name = "French", nativeName = "Français", isRtl = false),
        TranslateLanguage(code = "es", name = "Spanish", nativeName = "Español", isRtl = false),
        TranslateLanguage(code = "de", name = "German", nativeName = "Deutsch", isRtl = false),
        TranslateLanguage(code = "ru", name = "Russian", nativeName = "Русский", isRtl = false),
        TranslateLanguage(code = "ja", name = "Japanese", nativeName = "日本語", isRtl = false),
        TranslateLanguage(code = "ko", name = "Korean", nativeName = "한국어", isRtl = false),
        TranslateLanguage(code = "zh-CN", name = "Chinese (Simplified)", nativeName = "简体中文", isRtl = false),
        TranslateLanguage(code = "zh-TW", name = "Chinese (Traditional)", nativeName = "繁體中文", isRtl = false),
        TranslateLanguage(code = "fa", name = "Persian", nativeName = "فارسی", isRtl = true),
        TranslateLanguage(code = "ku", name = "Kurdish", nativeName = "کوردی", isRtl = true),
        TranslateLanguage(code = "ur", name = "Urdu", nativeName = "اردو", isRtl = true),
        TranslateLanguage(code = "he", name = "Hebrew", nativeName = "עברית", isRtl = true),
        TranslateLanguage(code = "pt", name = "Portuguese", nativeName = "Português", isRtl = false),
        TranslateLanguage(code = "it", name = "Italian", nativeName = "Italiano", isRtl = false),
        TranslateLanguage(code = "nl", name = "Dutch", nativeName = "Nederlands", isRtl = false),
        TranslateLanguage(code = "pl", name = "Polish", nativeName = "Polski", isRtl = false),
        TranslateLanguage(code = "uk", name = "Ukrainian", nativeName = "Українська", isRtl = false),
        TranslateLanguage(code = "hi", name = "Hindi", nativeName = "हिन्दी", isRtl = false),
        TranslateLanguage(code = "bn", name = "Bengali", nativeName = "বাংলা", isRtl = false),
        TranslateLanguage(code = "id", name = "Indonesian", nativeName = "Bahasa Indonesia", isRtl = false),
        TranslateLanguage(code = "ms", name = "Malay", nativeName = "Bahasa Melayu", isRtl = false),
        TranslateLanguage(code = "th", name = "Thai", nativeName = "ไทย", isRtl = false),
        TranslateLanguage(code = "vi", name = "Vietnamese", nativeName = "Tiếng Việt", isRtl = false),
        TranslateLanguage(code = "tl", name = "Filipino", nativeName = "Tagalog", isRtl = false),
        TranslateLanguage(code = "sv", name = "Swedish", nativeName = "Svenska", isRtl = false),
        TranslateLanguage(code = "no", name = "Norwegian", nativeName = "Norsk", isRtl = false),
        TranslateLanguage(code = "da", name = "Danish", nativeName = "Dansk", isRtl = false),
        TranslateLanguage(code = "fi", name = "Finnish", nativeName = "Suomi", isRtl = false),
        TranslateLanguage(code = "el", name = "Greek", nativeName = "Ελληνικά", isRtl = false),
        TranslateLanguage(code = "cs", name = "Czech", nativeName = "Čeština", isRtl = false),
        TranslateLanguage(code = "ro", name = "Romanian", nativeName = "Română", isRtl = false),
        TranslateLanguage(code = "hu", name = "Hungarian", nativeName = "Magyar", isRtl = false),
        TranslateLanguage(code = "bg", name = "Bulgarian", nativeName = "Български", isRtl = false),
        TranslateLanguage(code = "hr", name = "Croatian", nativeName = "Hrvatski", isRtl = false),
        TranslateLanguage(code = "sr", name = "Serbian", nativeName = "Српски", isRtl = false),
        TranslateLanguage(code = "sk", name = "Slovak", nativeName = "Slovenčina", isRtl = false),
        TranslateLanguage(code = "sl", name = "Slovenian", nativeName = "Slovenščina", isRtl = false),
        TranslateLanguage(code = "lt", name = "Lithuanian", nativeName = "Lietuvių", isRtl = false),
        TranslateLanguage(code = "lv", name = "Latvian", nativeName = "Latviešu", isRtl = false),
        TranslateLanguage(code = "et", name = "Estonian", nativeName = "Eesti", isRtl = false),
        TranslateLanguage(code = "ca", name = "Catalan", nativeName = "Català", isRtl = false),
        TranslateLanguage(code = "eu", name = "Basque", nativeName = "Euskara", isRtl = false),
        TranslateLanguage(code = "gl", name = "Galician", nativeName = "Galego", isRtl = false),
        TranslateLanguage(code = "af", name = "Afrikaans", nativeName = "Afrikaans", isRtl = false),
        TranslateLanguage(code = "sw", name = "Swahili", nativeName = "Kiswahili", isRtl = false),
        TranslateLanguage(code = "am", name = "Amharic", nativeName = "አማርኛ", isRtl = false),
        TranslateLanguage(code = "az", name = "Azerbaijani", nativeName = "Azərbaycanca", isRtl = false),
        TranslateLanguage(code = "ka", name = "Georgian", nativeName = "ქართული", isRtl = false),
        TranslateLanguage(code = "hy", name = "Armenian", nativeName = "Հայերեն", isRtl = false),
        TranslateLanguage(code = "kk", name = "Kazakh", nativeName = "Қазақша", isRtl = false),
        TranslateLanguage(code = "uz", name = "Uzbek", nativeName = "Oʻzbekcha", isRtl = false),
        TranslateLanguage(code = "tg", name = "Tajik", nativeName = "Тоҷикӣ", isRtl = false),
        TranslateLanguage(code = "ps", name = "Pashto", nativeName = "پښتو", isRtl = true),
        TranslateLanguage(code = "so", name = "Somali", nativeName = "Soomaali", isRtl = false),
        TranslateLanguage(code = "ta", name = "Tamil", nativeName = "தமிழ்", isRtl = false),
        TranslateLanguage(code = "te", name = "Telugu", nativeName = "తెలుగు", isRtl = false),
        TranslateLanguage(code = "ml", name = "Malayalam", nativeName = "മലയാളം", isRtl = false),
        TranslateLanguage(code = "kn", name = "Kannada", nativeName = "ಕನ್ನಡ", isRtl = false),
        TranslateLanguage(code = "mr", name = "Marathi", nativeName = "मराठी", isRtl = false),
        TranslateLanguage(code = "gu", name = "Gujarati", nativeName = "ગુજરાતી", isRtl = false),
        TranslateLanguage(code = "pa", name = "Punjabi", nativeName = "ਪੰਜਾਬੀ", isRtl = false),
        TranslateLanguage(code = "ne", name = "Nepali", nativeName = "नेपाली", isRtl = false),
        TranslateLanguage(code = "si", name = "Sinhala", nativeName = "සිංහල", isRtl = false),
        TranslateLanguage(code = "my", name = "Burmese", nativeName = "မြန်မာ", isRtl = false),
        TranslateLanguage(code = "km", name = "Khmer", nativeName = "ខ្មែរ", isRtl = false),
        TranslateLanguage(code = "lo", name = "Lao", nativeName = "ລາວ", isRtl = false),
        TranslateLanguage(code = "mn", name = "Mongolian", nativeName = "Монгол", isRtl = false)
    )

    private val languagesByCode: Map<String, TranslateLanguage> =
        ALL_LANGUAGES.associateBy { it.code.lowercase(Locale.US) }

    private val textCacheLock = Any()
    private val textCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_TEXT_CACHE_ENTRIES
    }

    private val reviewCacheLock = Any()
    private val reviewCache = object : LinkedHashMap<Pair<String, String>, TranslatedReviewTexts>(64, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<String, String>, TranslatedReviewTexts>?
        ): Boolean = size > MAX_REVIEW_CACHE_ENTRIES
    }

    private data class SectionCacheKey(
        val packageName: String,
        val sectionKey: String,
        val targetLangCode: String
    )

    private val sectionCacheLock = Any()
    private val sectionCache = object : LinkedHashMap<SectionCacheKey, String>(64, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<SectionCacheKey, String>?
        ): Boolean = size > MAX_REVIEW_CACHE_ENTRIES
    }

    fun peekCachedSectionTranslation(
        packageName: String,
        sectionKey: String,
        targetLangCode: String
    ): String? {
        val pkg = packageName.trim()
        val sec = sectionKey.trim()
        if (pkg.isEmpty() || sec.isEmpty()) return null
        val canonicalCode = findLanguage(targetLangCode).code
        synchronized(sectionCacheLock) {
            return sectionCache[SectionCacheKey(pkg, sec, canonicalCode)]
        }
    }

    /**
     * Translates arbitrarily long section text (e.g., App Description or What's New) while
     * preserving paragraphs and splitting oversized blocks on sentence/whitespace boundaries
     * before caching by `(packageName, sectionKey, targetLangCode)`.
     */
    suspend fun translateLongText(
        packageName: String,
        sectionKey: String,
        text: String,
        targetLangCode: String
    ): Result<String> {
        if (text.isBlank()) return Result.success("")
        val cleanPkg = packageName.trim()
        val cleanSection = sectionKey.trim()
        val canonicalCode = findLanguage(targetLangCode).code
        if (cleanPkg.isNotEmpty() && cleanSection.isNotEmpty()) {
            peekCachedSectionTranslation(cleanPkg, cleanSection, canonicalCode)?.let { cached ->
                return Result.success(cached)
            }
        }

        val normalizedParagraphs = text.replace("\r\n", "\n").split('\n')
        val translatedParagraphs = ArrayList<String>(normalizedParagraphs.size)

        for (rawParagraph in normalizedParagraphs) {
            val trimmed = rawParagraph.trim()
            if (trimmed.isEmpty()) {
                translatedParagraphs += ""
                continue
            }
            val chunks = splitParagraphsIntoChunks(trimmed, maxChunkChars = 800)
            val translatedChunks = ArrayList<String>(chunks.size)
            for (chunk in chunks) {
                val res = translateText(chunk, canonicalCode)
                if (res.isFailure) {
                    return Result.failure(res.exceptionOrNull() ?: IOException("Translation failed"))
                }
                translatedChunks += res.getOrNull().orEmpty()
            }
            translatedParagraphs += translatedChunks.joinToString(" ").trim()
        }

        val combined = translatedParagraphs.joinToString("\n").trim()
        if (combined.isNotEmpty() && cleanPkg.isNotEmpty() && cleanSection.isNotEmpty()) {
            synchronized(sectionCacheLock) {
                sectionCache[SectionCacheKey(cleanPkg, cleanSection, canonicalCode)] = combined
            }
        }
        return Result.success(combined)
    }

    /**
     * Pure deterministic chunker splitting long multi-paragraph text into pieces of at most
     * [maxChunkChars] characters at paragraph / sentence (`.!?。！？`) / whitespace boundaries.
     */
    internal fun splitParagraphsIntoChunks(
        text: String,
        maxChunkChars: Int = 800
    ): List<String> {
        if (text.isBlank()) return emptyList()
        val limit = maxChunkChars.coerceAtLeast(1)
        val normalized = text.replace("\r\n", "\n")
        val paragraphs = normalized.split(Regex("\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) return emptyList()

        val result = ArrayList<String>()
        for (paragraph in paragraphs) {
            if (paragraph.length <= limit) {
                result += paragraph
                continue
            }
            var remaining = paragraph
            while (remaining.length > limit) {
                val window = remaining.substring(0, limit)
                val sentenceIdx = window.lastIndexOfAny(charArrayOf('.', '!', '?', '。', '！', '？', '؛'))
                val splitIdx = when {
                    sentenceIdx >= limit / 3 -> sentenceIdx + 1
                    else -> {
                        val wsIdx = window.lastIndexOf(' ')
                        if (wsIdx >= limit / 3) wsIdx + 1 else limit
                    }
                }
                val part = remaining.substring(0, splitIdx).trim()
                if (part.isNotEmpty()) result += part
                remaining = remaining.substring(splitIdx).trimStart()
            }
            if (remaining.isNotEmpty()) {
                result += remaining
            }
        }
        return result
    }

    fun isRtlLanguage(code: String): Boolean {
        val base = code.trim()
            .lowercase(Locale.US)
            .substringBefore('-')
            .substringBefore('_')
        return base in RTL_LANGUAGE_CODES
    }

    fun findLanguage(code: String): TranslateLanguage {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return ALL_LANGUAGES.first()
        val normalized = trimmed.replace('_', '-')
        languagesByCode[normalized.lowercase(Locale.US)]?.let { return it }
        val base = normalized.lowercase(Locale.US).substringBefore('-')
        languagesByCode[base]?.let { return it }
        val locale = Locale.forLanguageTag(normalized)
        val display = locale.getDisplayLanguage(Locale.ENGLISH)
            .trim()
            .takeIf { it.isNotBlank() && !it.equals(normalized, ignoreCase = true) }
            ?: normalized.uppercase(Locale.US)
        val native = locale.getDisplayName(locale)
            .trim()
            .takeIf { it.isNotBlank() && !it.equals(normalized, ignoreCase = true) }
            ?: display
        return TranslateLanguage(
            code = normalized,
            name = display,
            nativeName = native,
            isRtl = isRtlLanguage(normalized)
        )
    }

    fun peekCachedReviewTranslation(reviewId: String, targetLangCode: String): TranslatedReviewTexts? {
        val id = reviewId.trim()
        if (id.isEmpty()) return null
        val canonicalCode = findLanguage(targetLangCode).code
        synchronized(reviewCacheLock) {
            return reviewCache[id to canonicalCode]
        }
    }

    suspend fun translateText(text: String, targetLangCode: String): Result<String> {
        if (text.isBlank()) return Result.success("")
        val canonicalCode = findLanguage(targetLangCode).code
        val cacheKey = textCacheKey(canonicalCode, text)
        synchronized(textCacheLock) {
            textCache[cacheKey]?.let { return Result.success(it) }
        }

        return withContext(Dispatchers.IO) {
            try {
                val encodedLang = URLEncoder.encode(canonicalCode, StandardCharsets.UTF_8.name())
                val encodedQuery = URLEncoder.encode(text, StandardCharsets.UTF_8.name())
                val url = "https://translate.googleapis.com/translate_a/single" +
                    "?client=gtx&sl=auto&tl=$encodedLang&dt=t&q=$encodedQuery"
                val request = Request.Builder()
                    .url(url)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                    )
                    .build()
                val translated = NetworkModule.fastOkHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Translation request failed with HTTP ${response.code}")
                    }
                    val body = response.body.string()
                    parseTranslateResponseJson(body)
                        ?: throw IOException("Translation response contained no translated segments")
                }
                synchronized(textCacheLock) {
                    textCache[cacheKey] = translated
                }
                Result.success(translated)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    suspend fun translateReviewParts(
        reviewId: String,
        title: String,
        comment: String,
        developerReply: String?,
        targetLangCode: String
    ): Result<TranslatedReviewTexts> {
        val cleanId = reviewId.trim()
        val canonicalCode = findLanguage(targetLangCode).code
        if (cleanId.isNotEmpty()) {
            peekCachedReviewTranslation(cleanId, canonicalCode)?.let { cached ->
                return Result.success(cached)
            }
        }

        return withContext(Dispatchers.IO) {
            try {
                coroutineScope {
                    val titleDeferred = if (title.isNotBlank()) {
                        async { translateText(title, canonicalCode) }
                    } else null
                    val commentDeferred = if (comment.isNotBlank()) {
                        async { translateText(comment, canonicalCode) }
                    } else null
                    val replyDeferred = if (!developerReply.isNullOrBlank()) {
                        async { translateText(developerReply, canonicalCode) }
                    } else null

                    val titleResult = titleDeferred?.await()
                    val commentResult = commentDeferred?.await()
                    val replyResult = replyDeferred?.await()

                    val primaryFailure = when {
                        commentResult?.isFailure == true -> commentResult.exceptionOrNull()
                        titleResult?.isFailure == true && comment.isBlank() -> titleResult.exceptionOrNull()
                        replyResult?.isFailure == true && comment.isBlank() && title.isBlank() ->
                            replyResult.exceptionOrNull()
                        else -> null
                    }
                    if (primaryFailure != null) {
                        return@coroutineScope Result.failure(primaryFailure)
                    }

                    val translated = TranslatedReviewTexts(
                        translatedTitle = titleResult?.getOrNull()?.takeIf { it.isNotBlank() },
                        translatedComment = commentResult?.getOrNull()?.takeIf { it.isNotBlank() },
                        translatedDeveloperReply = replyResult?.getOrNull()?.takeIf { it.isNotBlank() }
                    )

                    val allRequestedSucceeded = (titleResult?.isFailure != true) &&
                        (commentResult?.isFailure != true) &&
                        (replyResult?.isFailure != true)
                    if (cleanId.isNotEmpty() && allRequestedSucceeded) {
                        synchronized(reviewCacheLock) {
                            reviewCache[cleanId to canonicalCode] = translated
                        }
                    }
                    Result.success(translated)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    internal fun parseTranslateResponseJson(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        return runCatching {
            val root = JsonParser.parseString(jsonBody)
            if (!root.isJsonArray) return null
            val rootArray = root.asJsonArray
            val segments = rootArray.get(0)?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            val sb = StringBuilder()
            for (elem in segments) {
                if (!elem.isJsonArray) continue
                val segArr = elem.asJsonArray
                if (segArr.size() == 0) continue
                val textElem = segArr.get(0)
                if (textElem != null && !textElem.isJsonNull && textElem.isJsonPrimitive) {
                    sb.append(textElem.asString)
                }
            }
            sb.toString().takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun textCacheKey(targetLangCode: String, text: String): String =
        "$targetLangCode|${text.hashCode()}|${text.length}|${text.take(40)}"

    internal fun clearCachesForTesting() {
        synchronized(textCacheLock) { textCache.clear() }
        synchronized(reviewCacheLock) { reviewCache.clear() }
        synchronized(sectionCacheLock) { sectionCache.clear() }
    }
}
