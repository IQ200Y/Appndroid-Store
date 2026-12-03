package com.ios27.appstore.data.model

/**
 * Sanitizes remote editorial and store metadata strings containing raw HTML tags
 * (e.g. `Help<b> </b>Mickey Mouse`), double-escaped tags (`&lt;b&gt;`), unicode-escaped
 * tags (`\u003cb\u003e`), or HTML entities (`&amp;`, `&quot;`, `&#39;`, `&nbsp;`).
 *
 * Uses an explicit HTML tag whitelist rather than a greedy `<...>` matcher so normal
 * store copy like `<3`, `v1 -> v2`, or `5 < 10 and 20 > 10` is preserved verbatim.
 */
object StoreTextSanitizer {

    private val HTML_TAG_REGEX = Regex(
        """</?(?:b|strong|i|em|u|s|strike|del|ins|sub|sup|span|font|p|div|br|a|h[1-6]|ul|ol|li|small|big|mark|code|pre|blockquote|hr)(?:\s+[^>]*)?\s*/?>""",
        RegexOption.IGNORE_CASE
    )

    private val SINGLE_LINE_BREAK_TAG_REGEX = Regex(
        """(?:<br(?:\s+[^>]*)?\s*/?>|</(?:p|div|li)\s*>)""",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_LINE_BR_REGEX = Regex(
        """(?:<br(?:\s+[^>]*)?\s*/?>|</li\s*>)""",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_LINE_PARA_CLOSE_REGEX = Regex(
        """</(?:p|div)\s*>""",
        RegexOption.IGNORE_CASE
    )

    private val NUMERIC_ENTITY_REGEX = Regex("""&#([xX][0-9a-fA-F]+|[0-9]+);""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val TRAILING_LINE_SPACE_REGEX = Regex("""[ \t]+\n""")
    private val EXCESS_NEWLINES_REGEX = Regex("""\n{3,}""")

    // `&amp;` is decoded last so already-valid `&amp;lt;` does not become `<`.
    private val NAMED_ENTITIES: List<Pair<String, String>> = listOf(
        "&lt;" to "<",
        "&gt;" to ">",
        "&quot;" to "\"",
        "&apos;" to "'",
        "&nbsp;" to " ",
        "&hellip;" to "…",
        "&mdash;" to "—",
        "&ndash;" to "–",
        "&rsquo;" to "’",
        "&lsquo;" to "‘",
        "&rdquo;" to "”",
        "&ldquo;" to "“",
        "&bull;" to "•",
        "&trade;" to "™",
        "&reg;" to "®",
        "&copy;" to "©",
        "&times;" to "×",
        "&divide;" to "÷",
        "&amp;" to "&"
    )

    /**
     * Sanitizes single-line store strings (Today headlines/subtitles/eyebrows, app titles,
     * short summaries, category names), collapsing breaks and whitespace into single spaces.
     */
    fun sanitizeSingleLine(raw: String): String {
        if (raw.isBlank()) return raw
        if (!needsSingleLineWork(raw)) return raw

        var text = unescapeUnicodeBrackets(raw)
        text = stripTagsSingleLine(text)
        text = decodeHtmlEntities(text)
        if (text.indexOf('<') >= 0) {
            text = stripTagsSingleLine(text)
        }
        return text
            .replace('\u00A0', ' ')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Sanitizes multi-line store strings (descriptions, What's New changelogs, reviews),
     * converting `<br>` to `\n` and `</p>` / `</div>` to `\n\n` while preserving paragraphs.
     */
    fun sanitizeMultiLine(raw: String): String {
        if (raw.isBlank()) return raw
        if (!needsMultiLineWork(raw)) return raw

        var text = unescapeUnicodeBrackets(raw)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        text = stripTagsMultiLine(text)
        text = decodeHtmlEntities(text)
        if (text.indexOf('<') >= 0) {
            text = stripTagsMultiLine(text)
        }
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ')
            .replace(TRAILING_LINE_SPACE_REGEX, "\n")
            .replace(EXCESS_NEWLINES_REGEX, "\n\n")
            .trim()
    }

    private fun needsSingleLineWork(raw: String): Boolean {
        for (i in 0 until raw.length) {
            when (raw[i]) {
                '<', '&', '\r', '\n', '\u00A0' -> return true
            }
        }
        return hasLiteralUnicodeEscape(raw)
    }

    private fun needsMultiLineWork(raw: String): Boolean {
        for (i in 0 until raw.length) {
            when (raw[i]) {
                '<', '&', '\r', '\u00A0' -> return true
            }
        }
        if (hasLiteralUnicodeEscape(raw)) return true
        if (raw.contains("\n\n\n") || raw.contains(" \n") || raw.contains("\t\n")) return true
        return false
    }

    private fun hasLiteralUnicodeEscape(raw: String): Boolean =
        raw.contains("\\u003", ignoreCase = true) || raw.contains("\\u0026", ignoreCase = true)

    private fun unescapeUnicodeBrackets(text: String): String {
        if (!hasLiteralUnicodeEscape(text)) return text
        return text
            .replace("\\u003c", "<", ignoreCase = true)
            .replace("\\u003e", ">", ignoreCase = true)
            .replace("\\u0026", "&", ignoreCase = true)
    }

    private fun stripTagsSingleLine(text: String): String {
        if (text.indexOf('<') < 0) return text
        return text
            .replace(SINGLE_LINE_BREAK_TAG_REGEX, " ")
            .replace(HTML_TAG_REGEX, "")
    }

    private fun stripTagsMultiLine(text: String): String {
        if (text.indexOf('<') < 0) return text
        return text
            .replace(MULTI_LINE_BR_REGEX, "\n")
            .replace(MULTI_LINE_PARA_CLOSE_REGEX, "\n\n")
            .replace(HTML_TAG_REGEX, "")
    }

    private fun decodeHtmlEntities(input: String): String {
        if (input.indexOf('&') < 0) return input
        var text = if (input.contains("&#")) {
            NUMERIC_ENTITY_REGEX.replace(input) { match ->
                val token = match.groupValues[1]
                val code = if (token[0] == 'x' || token[0] == 'X') {
                    token.substring(1).toIntOrNull(16)
                } else {
                    token.toIntOrNull(10)
                } ?: return@replace match.value
                if (!Character.isValidCodePoint(code) || code == 0) {
                    return@replace match.value
                }
                StringBuilder().appendCodePoint(code).toString()
            }
        } else {
            input
        }
        if (text.indexOf('&') >= 0) {
            for ((entity, replacement) in NAMED_ENTITIES) {
                if (text.contains(entity)) {
                    text = text.replace(entity, replacement)
                }
            }
        }
        return text
    }
}
