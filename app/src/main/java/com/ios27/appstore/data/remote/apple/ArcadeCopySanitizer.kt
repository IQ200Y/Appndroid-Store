package com.ios27.appstore.data.remote.apple

import androidx.core.text.HtmlCompat
import java.util.Locale

/**
 * Standalone multi-language copy sanitizer dedicated exclusively to the `Arcade` tab
 * and `See All Games` screen.
 *
 * Adapts Apple Arcade branding naturally across languages, strips trailing `"+"` from
 * displayed game titles, localizes standard US English Arcade shelf headers/subtitles/badges
 * for Arabic, and guarantees non-blank localized 1-line game subtitles.
 */
object ArcadeCopySanitizer {

    private val HTML_NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")
    private val ARABIC_DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670]")
    private val MULTI_SPACE = Regex("""\s{2,}""")

    private val APPLE_ARCADE_EN = Regex("""\bApple\s+Arcade\b""", RegexOption.IGNORE_CASE)
    private val APP_STORE_GREATS_EN = Regex("""\bApp\s+Store\s+Greats\b""", RegexOption.IGNORE_CASE)
    private val APP_STORE_HISTORY_EN = Regex("""\bfrom\s+App\s+Store\s+history\b""", RegexOption.IGNORE_CASE)
    private val APP_STORE_BRAND = Regex("""\bApp\s+Store\b""", RegexOption.IGNORE_CASE)
    private val ONLY_ON_APPLE_ARCADE = Regex("""\bOnly\s+on\s+Apple\s+Arcade\b""", RegexOption.IGNORE_CASE)
    private val APPLE_ARCADE_AR = Regex("""Apple\s+Arcade|آبل\s+أركيد|أبل\s+أركيد""", RegexOption.IGNORE_CASE)
    private val APP_STORE_AR = Regex("""App\s+Store|آب\s+ستور""", RegexOption.IGNORE_CASE)

    private val ARABIC_BADGE_MAP: Map<String, String> = mapOf(
        "NEW GAME" to "لعبة جديدة",
        "COMING SOON" to "قريباً",
        "SHOWCASE" to "عرض مميز",
        "FEATURED" to "مميز",
        "MAJOR UPDATE" to "تحديث رئيسي",
        "NEW UPDATE" to "تحديث جديد",
        "SPECIAL EVENT" to "حدث خاص",
        "LIMITED TIME" to "لفترة محدودة",
        "IN-APP EVENT" to "حدث داخل اللعبة",
        "ONLY ON ARCADE" to "حصري على أركيد",
        "ONLY ON APPLE ARCADE" to "حصري على أركيد",
        "ARCADE ORIGINAL" to "أركيد أصلي",
        "EDITORS' CHOICE" to "اختيار المحررين",
        "EDITORS’ CHOICE" to "اختيار المحررين"
    )

    private val ARABIC_SHELF_TITLE_MAP: Map<String, String> = mapOf(
        "top arcade games" to "أفضل ألعاب الأركيد",
        "new games" to "ألعاب جديدة",
        "recently updated" to "المحدّثة مؤخراً",
        "categories" to "الفئات",
        "enjoy with no ads or in-app purchases" to "استمتع بدون إعلانات أو مشتريات",
        "coming soon" to "قريباً",
        "don't miss iconic games on arcade" to "ألعاب أيقونية لا تُفوّت على أركيد",
        "don't miss iconic games on apple arcade" to "ألعاب أيقونية لا تُفوّت على أركيد",
        "cozy vibes only" to "أجواء مريحة وهادئة",
        "have fun with family" to "استمتع مع العائلة",
        "check out these events" to "اطّلع على هذه الفعاليات",
        "play a new challenge every day" to "العب تحدياً جديداً كل يوم",
        "play incredible indies on arcade" to "ألعاب مستقلة مذهلة على أركيد",
        "play incredible indies on apple arcade" to "ألعاب مستقلة مذهلة على أركيد",
        "wonderfully weird games" to "ألعاب غريبة وممتعة",
        "finish in a weekend" to "أنهِها في عطلة نهاية الأسبوع",
        "play amazing sports games" to "ألعاب رياضية رائعة",
        "game with fame" to "ألعاب بشخصيات شهيرة",
        "discover the perks of arcade" to "اكتشف مزايا الأركيد",
        "discover the perks of apple arcade" to "اكتشف مزايا الأركيد",
        "get a quick overview of arcade" to "احصل على لمحة سريعة عن الأركيد",
        "get a quick overview of apple arcade" to "احصل على لمحة سريعة عن الأركيد",
        "share with family and friends" to "شارك مع العائلة والأصدقاء",
        "no ads or in-app purchases" to "بدون إعلانات أو مشتريات داخل التطبيق",
        "new games and more" to "ألعاب جديدة والمزيد",
        "compete with friends" to "نافس أصدقاءك",
        "great with controllers" to "رائعة مع وحدات التحكم",
        "see all games" to "عرض جميع الألعاب"
    )

    private val ARABIC_SHELF_SUBTITLE_MAP: Map<String, String> = mapOf(
        "play the latest and greatest" to "العب أحدث وأروع الألعاب",
        "with new features, events and more" to "بمزايا وفعاليات جديدة والمزيد",
        "check out beloved app store greats" to "استكشف ألعاباً كلاسيكية محبوبة",
        "check out beloved classics" to "استكشف ألعاباً كلاسيكية محبوبة",
        "influential games from app store history" to "ألعاب خالدة ومؤثرة",
        "cute adventures and more" to "مغامرات لطيفة والمزيد",
        "color, build, and customize" to "لوّن وابنِ وخصّص",
        "try puzzles, chase high scores, and more" to "جرّب الألغاز وحطّم الأرقام القياسية",
        "big fun from creative teams" to "متعة كبيرة من فرق مبدعة",
        "perfect picks for silly fun" to "مختارات مثالية للمرح الخفيف",
        "short and sweet games" to "ألعاب قصيرة وممتعة",
        "basketball, golf, and more" to "كرة السلة والغولف والمزيد",
        "retro stars and famous heroes" to "نجوم كلاسيكيون وأبطال مشهورون"
    )

    private val ARABIC_GENRE_MAP: Map<String, String> = mapOf(
        "action" to "أكشن",
        "adventure" to "مغامرات",
        "arcade" to "أركيد",
        "board" to "ألعاب لوحية",
        "card" to "ألعاب الورق",
        "casino" to "كازينو",
        "casual" to "خفيفة",
        "educational" to "تعليمية",
        "family" to "عائلية",
        "music" to "موسيقى",
        "puzzle" to "ألغاز",
        "racing" to "سباقات",
        "role playing" to "تقمص الأدوار",
        "roleplaying" to "تقمص الأدوار",
        "rpg" to "تقمص الأدوار",
        "simulation" to "محاكاة",
        "sports" to "رياضة",
        "strategy" to "استراتيجية",
        "trivia" to "معلومات عامة",
        "word" to "كلمات",
        "games" to "ألعاب"
    )

    fun decodeHtmlEntities(raw: String): String {
        if (raw.isEmpty() || !raw.contains('&')) return raw
        val viaAndroid = runCatching {
            HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
        }.getOrNull()
        if (viaAndroid != null && !viaAndroid.contains('&')) return viaAndroid
        var text = viaAndroid ?: raw
        text = text
            .replace("&eacute;", "é")
            .replace("&Eacute;", "É")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&rsquo;", "’")
            .replace("&lsquo;", "‘")
            .replace("&rdquo;", "”")
            .replace("&ldquo;", "“")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
            .replace("&trade;", "™")
            .replace("&reg;", "®")
            .replace("&amp;", "&")
        if (text.contains("&#")) {
            text = HTML_NUMERIC_ENTITY_REGEX.replace(text) { m ->
                val code = m.groupValues[1]
                val cp = if (code.startsWith("x", ignoreCase = true)) {
                    code.substring(1).toIntOrNull(16)
                } else {
                    code.toIntOrNull(10)
                }
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
        }
        return text
    }

    /** Strips trailing Arcade `+` suffix cleanly (e.g. `"Balatro+"` -> `"Balatro"`). */
    fun stripArcadePlus(raw: String): String {
        val decoded = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        return if (decoded.endsWith("+") && decoded.length > 1) {
            decoded.dropLast(1).trim()
        } else {
            decoded
        }
    }

    fun sanitizeTitle(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val isArabic = langCode.startsWith("ar", ignoreCase = true)
        if (isArabic) {
            val key = normalizeLookupKey(trimmed)
            ARABIC_SHELF_TITLE_MAP[key]?.let { return it }
            if (trimmed.startsWith("Released ", ignoreCase = true)) {
                return "صدر في ${trimmed.removePrefix("Released ").trim()}"
            }
        } else if (trimmed.startsWith("Released ", ignoreCase = true)) {
            return StoreLocaleCopyMaps.releasedPrefix(trimmed.removePrefix("Released ").trim(), langCode)
        }
        var text = trimmed
        text = ONLY_ON_APPLE_ARCADE.replace(text, StoreLocaleCopyMaps.onlyOnArcade(langCode))
        text = APPLE_ARCADE_EN.replace(text, StoreLocaleCopyMaps.arcadeWord(langCode))
        text = APP_STORE_GREATS_EN.replace(text, StoreLocaleCopyMaps.belovedClassics(langCode))
        text = APP_STORE_HISTORY_EN.replace(text, StoreLocaleCopyMaps.fromGamingHistory(langCode))
        if (isArabic) {
            text = APPLE_ARCADE_AR.replace(text, "أركيد")
            text = APP_STORE_AR.replace(text, "المتجر")
        } else {
            text = APP_STORE_BRAND.replace(text, StoreLocaleCopyMaps.storeWord(langCode))
        }
        return collapseWhitespace(text)
    }

    fun sanitizeSubtitle(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val isArabic = langCode.startsWith("ar", ignoreCase = true)
        if (isArabic) {
            val key = normalizeLookupKey(trimmed)
            ARABIC_SHELF_SUBTITLE_MAP[key]?.let { return it }
        }
        var text = trimmed
        text = ONLY_ON_APPLE_ARCADE.replace(text, StoreLocaleCopyMaps.onlyOnArcade(langCode))
        text = APPLE_ARCADE_EN.replace(text, StoreLocaleCopyMaps.arcadeWord(langCode))
        text = APP_STORE_GREATS_EN.replace(text, StoreLocaleCopyMaps.belovedClassics(langCode))
        text = APP_STORE_HISTORY_EN.replace(text, StoreLocaleCopyMaps.fromGamingHistory(langCode))
        if (isArabic) {
            text = APPLE_ARCADE_AR.replace(text, "أركيد")
            text = APP_STORE_AR.replace(text, "المتجر")
        } else {
            text = APP_STORE_BRAND.replace(text, StoreLocaleCopyMaps.storeWord(langCode))
        }
        return collapseWhitespace(text)
    }

    fun sanitizeBadge(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val upper = trimmed.uppercase(Locale.US)
        if (langCode.startsWith("ar", ignoreCase = true)) {
            ARABIC_BADGE_MAP[upper]?.let { return it }
        } else {
            StoreLocaleCopyMaps.localizeBadge(upper, langCode)?.let { return it }
        }
        return sanitizeTitle(trimmed, langCode)
    }

    fun resolveDisplaySubtitle(
        appleSubtitle: String?,
        playSubtitle: String?,
        playCategory: String?,
        appLang: String
    ): String {
        val cleanApple = appleSubtitle?.let(::decodeHtmlEntities)?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanApple.isNotEmpty() && !cleanApple.contains("...") && !cleanApple.contains("…")) {
            localizeRawGenre(cleanApple, appLang)?.let { return it }
            val sanitized = sanitizeSubtitle(cleanApple, appLang)
            if (sanitized.isNotEmpty()) return sanitized
        }

        val cleanPlay = playSubtitle?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanPlay.isNotEmpty()) {
            localizeRawGenre(cleanPlay, appLang)?.let { return it }
            if (cleanPlay.length in 3..42 && !cleanPlay.contains("...") && !cleanPlay.contains("…")) {
                return cleanPlay
            }
        }

        val cleanCat = playCategory?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanCat.isNotEmpty()) {
            localizeRawGenre(cleanCat, appLang)?.let { return it }
            val stripped = stripGamePrefix(cleanCat)
            if (stripped.isNotEmpty()) return stripped
        }

        return StoreLocaleCopyMaps.arcadeWord(appLang)
    }

    fun isExcludedArcadeShelf(title: String, subtitle: String = ""): Boolean {
        val combined = "$title $subtitle".lowercase(Locale.ROOT)
        return combined.contains("friends are playing") ||
            combined.contains("apple vision") ||
            combined.contains("apple tv") ||
            combined.contains("on mac")
    }

    fun stripArabicDiacritics(input: String): String =
        ARABIC_DIACRITICS_REGEX.replace(input, "")

    private fun localizeRawGenre(raw: String, appLang: String): String? {
        val stripped = stripGamePrefix(raw).lowercase(Locale.US).trim()
        if (stripped.isEmpty()) return null
        if (appLang.startsWith("ar", ignoreCase = true)) {
            return ARABIC_GENRE_MAP[stripped]
        }
        return StoreLocaleCopyMaps.localizePlayGenre(stripped, appLang)
    }

    private fun stripGamePrefix(raw: String): String {
        val norm = raw.replace('_', ' ').trim()
        return if (norm.startsWith("GAME ", ignoreCase = true)) {
            norm.substring(5).trim()
        } else {
            norm
        }
    }

    private fun normalizeLookupKey(raw: String): String =
        raw.replace('’', '\'').replace('‘', '\'').lowercase(Locale.US).replace(MULTI_SPACE, " ").trim()

    private fun collapseWhitespace(raw: String): String =
        raw.replace(MULTI_SPACE, " ").trim()
}
