package com.ios27.appstore.data.remote.apple

import androidx.core.text.HtmlCompat
import java.util.Locale

/**
 * Standalone multi-language copy sanitizer dedicated exclusively to the `Games` tab.
 *
 * Cleans Apple/iOS-specific phrasing across all supported languages, blocks Apple-exclusive
 * hardware/Arcade shelves & award cards, translates mixed English US editorial shelf
 * titles/subtitles and Play Store raw game genres cleanly for Arabic, and normalizes
 * crammed double sale prices.
 */
object GamesCopySanitizer {

    private val ARABIC_BADGE_MAP: Map<String, String> = mapOf(
        "IN-APP EVENT" to "حدث داخل اللعبة",
        "LIMITED TIME" to "لفترة محدودة",
        "LIMITED-TIME EVENT" to "حدث لفترة محدودة",
        "MAJOR UPDATE" to "تحديث رئيسي",
        "NEW SEASON" to "موسم جديد",
        "NOW AVAILABLE" to "متوفر الآن",
        "SPECIAL EVENT" to "حدث خاص",
        "NEW UPDATE" to "تحديث جديد",
        "PRE-ORDER" to "طلب مسبق",
        "COMING SOON" to "قريباً",
        "LIVE EVENT" to "حدث مباشر",
        "LIVE NOW" to "مباشر الآن",
        "NEW GAME" to "لعبة جديدة",
        "FEATURED" to "مميز",
        "FEATURED GAME" to "لعبة مميزة",
        "PREMIERE" to "عرض أول",
        "CHALLENGE" to "تحدٍ",
        "COMPETITION" to "منافسة",
        "NEW CONTENT" to "محتوى جديد",
        "UPDATE" to "تحديث",
        "GAME OF THE DAY" to "لعبة اليوم",
        "EDITORS' CHOICE" to "اختيار المحررين",
        "EDITORS’ CHOICE" to "اختيار المحررين",
        "FROM THE EDITORS" to "من المحررين",
        "TRY NOW" to "جرّب الآن",
        "EXCLUSIVE" to "حصري",
        "MUST-PLAY" to "لا تفوّتها",
        "SPOTLIGHT" to "تحت الضوء"
    )

    private val ARABIC_SHELF_TITLE_MAP: Map<String, String> = mapOf(
        "what we're playing" to "ما نلعبه حالياً",
        "must-play games" to "ألعاب لا تُفوّت",
        "blasts from the past" to "ذكريات من الماضي",
        "the best of what's hot" to "أبرز الألعاب الرائجة",
        "the best games with new updates" to "أفضل الألعاب بتحديثات جديدة",
        "new games we love" to "ألعاب جديدة نحبها",
        "our favorite multiplayer games" to "ألعاب جماعية مفضلة لدينا",
        "the best games to play offline" to "أفضل الألعاب بدون إنترنت",
        "great with controllers" to "رائعة مع وحدات التحكم",
        "upcoming games we love" to "ألعاب قادمة نترقّبها",
        "events you might like" to "أحداث قد تعجبك",
        "top played games" to "أكثر الألعاب لعباً",
        "top free games" to "أفضل الألعاب المجانية",
        "top paid games" to "أفضل الألعاب المدفوعة",
        "try before you buy" to "جرّب قبل الشراء",
        "indie games we love" to "ألعاب مستقلة نحبها",
        "essential family games" to "ألعاب عائلية أساسية",
        "amazing games with leaderboards" to "ألعاب رائعة بقوائم المتصدرين",
        "discover amazing indies" to "اكتشف ألعاباً مستقلة مذهلة",
        "explore amazing franchises" to "استكشف سلاسل ألعاب مذهلة",
        "browse categories" to "تصفح الفئات"
    )

    private val ARABIC_SHELF_SUBTITLE_MAP: Map<String, String> = mapOf(
        "these favorites are always a great choice" to "مختارات رائعة دائماً",
        "evolving worlds filled with exciting events" to "عوالم متجددة مليئة بالأحداث المشوّقة",
        "now with new features" to "الآن بمزايا جديدة",
        "selected by editors" to "باختيار المحررين",
        "selected by app store editors" to "باختيار المحررين",
        "enjoy more options for play" to "خيارات أوسع للاستمتاع باللعب",
        "pre-order now, play later" to "اطلبها مسبقاً والعب لاحقاً",
        "start these great games for free" to "ابدأ هذه الألعاب الرائعة مجاناً",
        "small developers, big fun" to "مطورون مستقلون، متعة كبيرة",
        "show off your high scores" to "استعرض أعلى نقاطك",
        "show off your scores in game center" to "استعرض أعلى نقاطك",
        "amazing games from creator-led teams." to "ألعاب مذهلة من إبداع فرق مستقلة"
    )

    private val ARABIC_GENRE_MAP: Map<String, String> = mapOf(
        "action" to "أكشن",
        "adventure" to "مغامرات",
        "arcade" to "آركيد",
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
        "games" to "ألعاب",
        "social" to "تواصل اجتماعي",
        "entertainment" to "ترفيه"
    )

    private val APP_STORE_EDITORS_REGEX = Regex("""\bApp\s+Store\s+Editors\b""", RegexOption.IGNORE_CASE)
    private val SELECTED_BY_APP_STORE_EN = Regex("""Selected by\s+App\s+Store\s+editors?""", RegexOption.IGNORE_CASE)
    private val GAME_CENTER_SCORES_EN = Regex("""Show off your scores in\s+Game\s+Center""", RegexOption.IGNORE_CASE)
    private val GAME_CENTER_GENERIC = Regex("""\bin\s+Game\s+Center\b|\bwith\s+Game\s+Center\b|\bGame\s+Center\b""", RegexOption.IGNORE_CASE)
    private val APP_STORE_AWARDS_AR_FULL = Regex("""جوائز\s+App\s+Store(?:\s+Awards?)?|جوائز\s+Awards?""", RegexOption.IGNORE_CASE)
    private val STRAY_AWARD_AR = Regex("""\bAwards?\b""", RegexOption.IGNORE_CASE)
    private val APP_STORE_AWARDS_YEAR_AR = Regex("""^(\d{4})\s+جوائز\s+الألعاب$""")
    private val APP_STORE_AWARDS_REGEX = Regex("""\bApp\s+Store\s+Awards\b""", RegexOption.IGNORE_CASE)
    private val IPHONE_IPAD_GOTY_AR = Regex("""لعبة\s+(?:العام\s+على\s+)?(?:iPhone|iPad)(?:\s+للعام)?""", RegexOption.IGNORE_CASE)
    private val IPHONE_IPAD_GOTY_EN = Regex("""\b(?:iPhone|iPad)\s+Game\s+of\s+the\s+Year\b""", RegexOption.IGNORE_CASE)
    private val IPAD_PHRASE_AR = Regex("""(?:على|لأجهزة|لجهاز)\s+iPad|\biPad\b""", RegexOption.IGNORE_CASE)
    private val ARABIC_DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670]")
    private val BIDI_CONTROL_REGEX = Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069\u00A0]")
    private val APP_STORE_AR_EDITORS = Regex("""محررو\s+App\s+Store|محرري\s+App\s+Store""", RegexOption.IGNORE_CASE)
    private val GAME_CENTER_AR = Regex("""في\s+Game\s+Center|عبر\s+Game\s+Center|Game\s+Center""", RegexOption.IGNORE_CASE)
    private val APP_STORE_BRAND = Regex("""\bApp\s+Store\b""", RegexOption.IGNORE_CASE)
    private val APPLE_PLATFORM_PHRASES = Regex("""\bon\s+(?:iPhone|iPad|iOS)\b""", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE = Regex("""\s{2,}""")
    private val PRICE_TOKEN_REGEX = Regex("(?:[\$€£¥₹]|US\\$|\\\$US|SAR|AED|EGP|TRY|RUB|KRW|JPY|BRL|GBP|EUR|USD)\\s*\\d[\\d.,]*|\\d[\\d.,]*\\s*(?:[\$€£¥₹]|US\\$|\\\$US|ر\\.س\\.?|د\\.إ\\.?|ج\\.م\\.?)")

    private val HTML_NUMERIC_ENTITY_REGEX = Regex("""&#(x?[0-9a-fA-F]+);""")

    /**
     * Decodes HTML entities (`&eacute;`, `&Eacute;`, `&amp;`, `&apos;`, `&quot;`, `&nbsp;`,
     * `&#39;`, `&#x27;`, `&rsquo;`, `&lsquo;`, `&rdquo;`, `&ldquo;`, `&mdash;`, `&ndash;`,
     * and numeric `&#...;` entities) across all Apple titles, subtitles, and article copy.
     */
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
            .replace("&egrave;", "è")
            .replace("&agrave;", "à")
            .replace("&aacute;", "á")
            .replace("&iacute;", "í")
            .replace("&oacute;", "ó")
            .replace("&uacute;", "ú")
            .replace("&ntilde;", "ñ")
            .replace("&uuml;", "ü")
            .replace("&ouml;", "ö")
            .replace("&auml;", "ä")
            .replace("&ccedil;", "ç")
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
                if (cp != null && Character.isValidCodePoint(cp)) {
                    String(Character.toChars(cp))
                } else {
                    m.value
                }
            }
        }
        return text
    }

    fun sanitizeTitle(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val isArabic = langCode.startsWith("ar", ignoreCase = true)

        if (isArabic) {
            val lookupKey = normalizeLookupKey(trimmed)
            ARABIC_SHELF_TITLE_MAP[lookupKey]?.let { return it }
            val strippedEmoji = lookupKey.replace(Regex("""[^\p{L}\p{N}\s'-]"""), "").trim()
            ARABIC_SHELF_TITLE_MAP[strippedEmoji]?.let { return it }
        }

        var text = trimmed
        if (isArabic) {
            text = APP_STORE_AWARDS_AR_FULL.replace(text, "جوائز الألعاب")
            text = IPHONE_IPAD_GOTY_AR.replace(text, "لعبة العام")
            text = IPAD_PHRASE_AR.replace(text, "")
            if (text.contains("جوائز")) {
                text = STRAY_AWARD_AR.replace(text, "")
            }
        } else {
            text = IPHONE_IPAD_GOTY_EN.replace(text, "Game of the Year")
        }
        text = APP_STORE_AWARDS_REGEX.replace(text, StoreLocaleCopyMaps.gameAwardsWord(langCode))
        text = APP_STORE_EDITORS_REGEX.replace(text, StoreLocaleCopyMaps.editorsWord(langCode))
        text = APP_STORE_AR_EDITORS.replace(text, "المحررين")
        text = GAME_CENTER_AR.replace(text, "")
        text = GAME_CENTER_GENERIC.replace(text, "")
        text = APPLE_PLATFORM_PHRASES.replace(text, "")
        text = APP_STORE_BRAND.replace(text, "")
        val collapsed = collapseWhitespace(text)
        if (isArabic) {
            APP_STORE_AWARDS_YEAR_AR.matchEntire(collapsed)?.let { m ->
                return "جوائز الألعاب لعام ${m.groupValues[1]}"
            }
        }
        return collapsed
    }

    fun sanitizeSubtitle(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val isArabic = langCode.startsWith("ar", ignoreCase = true)

        if (isArabic) {
            val lookupKey = normalizeLookupKey(trimmed)
            ARABIC_SHELF_SUBTITLE_MAP[lookupKey]?.let { return it }
        }

        var text = trimmed
        if (isArabic) {
            text = APP_STORE_AWARDS_AR_FULL.replace(text, "جوائز الألعاب")
            text = IPHONE_IPAD_GOTY_AR.replace(text, "لعبة العام")
            text = IPAD_PHRASE_AR.replace(text, "")
            if (text.contains("جوائز")) {
                text = STRAY_AWARD_AR.replace(text, "")
            }
        }
        if (GAME_CENTER_SCORES_EN.containsMatchIn(text)) {
            text = GAME_CENTER_SCORES_EN.replace(
                text,
                StoreLocaleCopyMaps.showOffHighScores(langCode)
            )
        } else if (isArabic && GAME_CENTER_AR.containsMatchIn(text)) {
            text = if (text.contains("نقاط") || text.contains("نتائج") || text.contains("النتائج")) {
                "استعرض أعلى نقاطك"
            } else {
                GAME_CENTER_AR.replace(text, "")
            }
        }
        text = SELECTED_BY_APP_STORE_EN.replace(
            text,
            StoreLocaleCopyMaps.selectedByEditors(langCode)
        )
        text = APP_STORE_EDITORS_REGEX.replace(text, StoreLocaleCopyMaps.editorsWord(langCode))
        text = APP_STORE_AR_EDITORS.replace(text, "المحررين")
        text = GAME_CENTER_GENERIC.replace(text, "")
        text = APPLE_PLATFORM_PHRASES.replace(text, "")
        text = APP_STORE_BRAND.replace(text, "")
        return collapseWhitespace(text)
    }

    fun sanitizeBadge(raw: String, langCode: String): String {
        val trimmed = decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()
        if (trimmed.isEmpty()) return ""
        val upper = trimmed.uppercase(Locale.US)
        if (langCode.startsWith("ar", ignoreCase = true)) {
            ARABIC_BADGE_MAP[upper]?.let { return it }
            val normalizedDash = upper.replace('–', '-').replace('—', '-')
            ARABIC_BADGE_MAP[normalizedDash]?.let { return it }
        } else {
            StoreLocaleCopyMaps.localizeBadge(upper, langCode)?.let { return it }
        }
        return sanitizeTitle(trimmed, langCode)
    }

    /**
     * Resolves a crisp, guaranteed non-blank 1-line display subtitle for any game row,
     * hero footer, event card, or vertical chart card:
     * 1. Prefer Apple's editorial `lockup.subtitle` (sanitized & genre-localized).
     * 2. Fall back to Play's clean tagline or localized genre.
     * 3. Never emits raw `"Game Board"` / `"Game Simulation"` strings and never returns blank.
     */
    fun resolveDisplaySubtitle(
        appleSubtitle: String?,
        playSubtitle: String?,
        playCategory: String?,
        appLang: String
    ): String {
        val cleanApple = appleSubtitle?.let(::decodeHtmlEntities)?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanApple.isNotEmpty() && !cleanApple.contains("...") && !cleanApple.contains("…")) {
            localizeRawGenreIfKnown(cleanApple, appLang)?.let { return it }
            val sanitized = sanitizeSubtitle(cleanApple, appLang)
            if (sanitized.isNotEmpty()) return sanitized
        }

        val cleanPlay = playSubtitle?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanPlay.isNotEmpty()) {
            localizeRawGenreIfKnown(cleanPlay, appLang)?.let { return it }
            if (cleanPlay.length in 3..42 && !cleanPlay.contains("...") && !cleanPlay.contains("…")) {
                return cleanPlay
            }
        }

        val cleanCat = playCategory?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (cleanCat.isNotEmpty()) {
            localizeRawGenreIfKnown(cleanCat, appLang)?.let { return it }
            val stripped = stripGamePrefix(cleanCat)
            if (stripped.isNotEmpty()) return stripped
        }

        return StoreLocaleCopyMaps.gamesWord(appLang)
    }

    /**
     * Strips duplicate/strikethrough sale prices (e.g. `"$US 17.99 $US 19.99"`, `"US$ 0.70 US$ 6.99"`
     * with optional bidi marks/NBSP) and returns ONLY the single current active price.
     */
    fun sanitizeSinglePrice(rawPrice: String?): String? {
        val cleaned = rawPrice
            ?.let { BIDI_CONTROL_REGEX.replace(it, " ") }
            ?.replace(MULTI_SPACE, " ")
            ?.trim()
            ?: return null
        if (cleaned.isEmpty()) return null
        val matches = PRICE_TOKEN_REGEX.findAll(cleaned).toList()
        if (matches.size >= 2) {
            return matches.first().value.trim()
        }
        val numMatches = Regex("""\d+(?:[.,]\d{1,2})""").findAll(cleaned).toList()
        if (numMatches.size >= 2) {
            return cleaned.substring(0, numMatches.first().range.last + 1).trim()
        }
        return cleaned
    }

    fun isExcludedHardwareOrArcadeShelf(
        title: String,
        subtitle: String = "",
        shelfId: String = ""
    ): Boolean {
        val combined = "${title.lowercase(Locale.ROOT)} ${subtitle.lowercase(Locale.ROOT)} ${shelfId.lowercase(Locale.ROOT)}"
        if (APPLE_EXCLUSIVE_SHELF_TOKENS.any { token -> combined.contains(token) }) {
            return true
        }
        return DUO_WORD_REGEX.containsMatchIn(combined)
    }

    fun stripArabicDiacritics(input: String): String =
        ARABIC_DIACRITICS_REGEX.replace(input, "")

    fun isExcludedAwardOrEditorialCard(title: String): Boolean {
        val lower = stripArabicDiacritics(title.replace('\u00A0', ' ')).lowercase(Locale.ROOT)
        return EXCLUDED_AWARD_TOKENS.any { token -> lower.contains(token) }
    }

    private fun localizeRawGenreIfKnown(raw: String, langCode: String): String? {
        val stripped = stripGamePrefix(raw).lowercase(Locale.US)
        if (stripped.isEmpty()) return null
        if (langCode.startsWith("ar", ignoreCase = true)) {
            ARABIC_GENRE_MAP[stripped]?.let { return it }
        } else if (!langCode.startsWith("en", ignoreCase = true)) {
            StoreLocaleCopyMaps.localizePlayGenre(stripped, langCode)?.let { return it }
        }
        if (raw.startsWith("GAME_", ignoreCase = true) ||
            raw.startsWith("Game ", ignoreCase = true)
        ) {
            return StoreLocaleCopyMaps.localizePlayGenre(stripped, langCode) ?: stripped.split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase(Locale.US) } }
        }
        return null
    }

    private fun stripGamePrefix(raw: String): String =
        raw.trim()
            .removePrefix("GAME_")
            .removePrefix("game_")
            .removePrefix("Game ")
            .removePrefix("game ")
            .replace('_', ' ')
            .replace(MULTI_SPACE, " ")
            .trim()

    private fun normalizeLookupKey(raw: String): String =
        raw.replace('’', '\'')
            .replace('‘', '\'')
            .replace('–', '-')
            .replace('—', '-')
            .lowercase(Locale.US)
            .replace(MULTI_SPACE, " ")
            .trim()

    private fun collapseWhitespace(input: String): String =
        MULTI_SPACE.replace(input, " ")
            .trim()
            .trimEnd(',', ';', ':', '·', '-', '–')
            .trim()

    private val DUO_WORD_REGEX = Regex("""\bduo\b""", RegexOption.IGNORE_CASE)

    private val EXCLUDED_AWARD_TOKENS: List<String> = listOf(
        "mac game",
        "mac app",
        "iphone app of the year",
        "ipad app of the year",
        "تطبيق iphone",
        "تطبيق ipad",
        "لعبة mac",
        "تطبيق mac",
        "على mac",
        "لجهاز mac",
        "apple tv",
        "apple watch",
        "vision pro",
        "apple arcade"
    )

    private val APPLE_EXCLUSIVE_SHELF_TOKENS: List<String> = listOf(
        "iphone duo",
        "apple arcade",
        "on mac",
        "for mac",
        "apple tv",
        "apple watch",
        "vision pro",
        "apple vision",
        "spatial games",
        "على mac",
        "لجهاز mac",
        "على أجهزة mac",
        "ألعاب mac",
        "على apple tv",
        "على vision pro",
        "آبل آركيد",
        "أبل آركيد",
        "auf dem mac",
        "sur mac",
        "en mac",
        "su mac",
        "no mac",
        "macで",
        "mac에서",
        "在 mac",
        "на mac",
        "mac'te"
    )
}
