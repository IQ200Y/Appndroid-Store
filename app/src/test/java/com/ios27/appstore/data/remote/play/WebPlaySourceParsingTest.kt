package com.ios27.appstore.data.remote.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebPlaySourceParsingTest {

    @Test
    fun decodeHtmlHandlesTagsEntitiesAndDoubleEncoding() {
        val raw = "Hello<br>World &amp; <b>Friends</b> &#39;ok&#x21; &amp;lt;literal&amp;gt;"
        val decoded = WebPlaySource.decodeHtmlText(raw)
        assertEquals("Hello\nWorld & Friends 'ok! &lt;literal&gt;", decoded)
    }

    @Test
    fun parseSizeFromHtmlParsesUnitsAndAvoidsCssFalseMatches() {
        val htmlWithSize = """{"Size":"42.5 MB"}"""
        assertEquals((42.5 * 1024 * 1024).toLong(), WebPlaySource.parseSizeFromHtml(htmlWithSize))

        val htmlWithGb = """["Size", "1.5 GB"]"""
        assertEquals((1.5 * 1024 * 1024 * 1024).toLong(), WebPlaySource.parseSizeFromHtml(htmlWithGb))

        // Must not treat CSS "font-size: 12bold" as "12 B".
        val cssFalseMatch = """<style>.x{font-size:12bold}</style>"""
        assertEquals(0L, WebPlaySource.parseSizeFromHtml(cssFalseMatch))
    }

    @Test
    fun playPageTokenRoundTrips() {
        val encoded = PlayPageToken.encode("cluster", "top_free", "https://play.google.com/next?c=2")
        val decoded = PlayPageToken.decode(encoded)
        assertEquals(Triple("cluster", "top_free", "https://play.google.com/next?c=2"), decoded)
        assertNull(PlayPageToken.decode(null))
        assertNull(PlayPageToken.decode("invalid_token"))
        assertNull(PlayPageToken.decode("cluster\u0001id\u0001"))
    }

    @Test
    fun parseTrailerUrlFromHtmlExtractsValidVideoUrlsAndIgnoresNonVideo() {
        val html = """
            <div>
              <button data-trailer-url="https://www.youtube.com/embed/dQw4w9WgXcQ?ps=play&amp;rel=0">Play</button>
            </div>
        """.trimIndent()
        assertEquals(
            "https://www.youtube.com/embed/dQw4w9WgXcQ?ps=play&rel=0",
            WebPlaySource.parseTrailerUrlFromHtml(html)
        )

        val lavaHtml = """
            <div>
              <button data-trailer-url="https://play.google.com/video/lava/web/player/yt:movie:dQw4w9WgXcQ?embed=true&amp;autoplay=1">Play</button>
            </div>
        """.trimIndent()
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            WebPlaySource.parseTrailerUrlFromHtml(lavaHtml)
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            WebPlaySource.parsePricingFromHtml(lavaHtml, "com.example.game").trailerUrl
        )

        val noTrailerHtml = """<img src="https://play-lh.googleusercontent.com/hero=w1280-rw" />"""
        assertNull(WebPlaySource.parseTrailerUrlFromHtml(noTrailerHtml))
        assertNull(WebPlaySource.parsePricingFromHtml(noTrailerHtml, "com.example.static").trailerUrl)
    }
}
