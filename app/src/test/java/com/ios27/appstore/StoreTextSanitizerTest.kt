package com.ios27.appstore

import com.ios27.appstore.data.model.StoreTextSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StoreTextSanitizerTest {

    @Test
    fun stripsInlineHtmlTagsFromTodayHeadline() {
        val raw = "Help<b> </b>Mickey Mouse save the day... with a paintbrush!"
        assertEquals(
            "Help Mickey Mouse save the day... with a paintbrush!",
            StoreTextSanitizer.sanitizeSingleLine(raw)
        )
        assertEquals(
            "Help Mickey Mouse save the day... with a paintbrush!",
            StoreTextSanitizer.sanitizeMultiLine(raw)
        )
    }

    @Test
    fun decodesDoubleEscapedTagsAndEntities() {
        val raw = "Help&lt;b&gt; &lt;/b&gt;Mickey &amp; Friends"
        assertEquals(
            "Help Mickey & Friends",
            StoreTextSanitizer.sanitizeSingleLine(raw)
        )
        assertEquals(
            "Help Mickey & Friends",
            StoreTextSanitizer.sanitizeMultiLine(raw)
        )
    }

    @Test
    fun unescapesLiteralUnicodeBracketEscapesAndStripsTags() {
        val raw = "Help\\u003cb\\u003e \\u003c/b\\u003eMickey"
        assertEquals("Help Mickey", StoreTextSanitizer.sanitizeSingleLine(raw))
        assertEquals("Help Mickey", StoreTextSanitizer.sanitizeMultiLine(raw))
    }

    @Test
    fun convertsBreaksForSingleLineVsMultiLine() {
        val raw = "Line 1<br/>Line 2"
        assertEquals("Line 1 Line 2", StoreTextSanitizer.sanitizeSingleLine(raw))
        assertEquals("Line 1\nLine 2", StoreTextSanitizer.sanitizeMultiLine(raw))

        val paragraphs = "<p>Para 1</p><p>Para 2</p>"
        assertEquals("Para 1 Para 2", StoreTextSanitizer.sanitizeSingleLine(paragraphs))
        assertEquals("Para 1\n\nPara 2", StoreTextSanitizer.sanitizeMultiLine(paragraphs))
    }

    @Test
    fun preservesNormalAngleBracketsAndHeartEmoticons() {
        val raw = "5 < 10 and 20 > 10 <3"
        assertEquals(raw, StoreTextSanitizer.sanitizeSingleLine(raw))
        assertEquals(raw, StoreTextSanitizer.sanitizeMultiLine(raw))
    }

    @Test
    fun decodesEntitiesAndNonBreakingSpacesAndArrows() {
        val raw = "v1 -> v2 &amp; &quot;quoted&quot; &#39;ok&#39;\u00A0end"
        val expected = "v1 -> v2 & \"quoted\" 'ok' end"
        assertEquals(expected, StoreTextSanitizer.sanitizeSingleLine(raw))
        assertEquals(expected, StoreTextSanitizer.sanitizeMultiLine(raw))
    }

    @Test
    fun fastPathReturnsCleanStringsWithoutAllocation() {
        val cleanSingle = "Play top indie games today"
        assertSame(cleanSingle, StoreTextSanitizer.sanitizeSingleLine(cleanSingle))

        val cleanMulti = "Line 1\n\nLine 2"
        assertSame(cleanMulti, StoreTextSanitizer.sanitizeMultiLine(cleanMulti))
    }
}
