package com.ios27.appstore.data.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoVideoStreamResolverTest {

    @Test
    fun `extractYouTubeVideoId handles standard short embed shorts and direct media urls`() {
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ&t=12s")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc123")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?autoplay=1")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("https://www.youtube.com/live/dQw4w9WgXcQ?feature=share")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            extractYouTubeVideoId("dQw4w9WgXcQ")
        )

        // Direct MP4/M3U8 URLs must NOT be misinterpreted as YouTube video IDs
        assertNull(extractYouTubeVideoId("https://cdn.example.com/trailers/dQw4w9WgXcQ.mp4"))
        assertNull(extractYouTubeVideoId("https://cdn.example.com/hls/master.m3u8?token=xyz"))
        assertNull(extractYouTubeVideoId("   "))
        assertNull(extractYouTubeVideoId(null))

        assertTrue(isDirectMediaUrl("https://cdn.example.com/promo.mp4?token=123"))
        assertTrue(isDirectMediaUrl("https://cdn.example.com/stream/playlist.m3u8"))
        assertFalse(isDirectMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `parsePlayableStreamFromInnertubeJson prefers 720p progressive mp4 over 360p`() {
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=18",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "height": 360,
                    "qualityLabel": "360p"
                  },
                  {
                    "itag": 22,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=22",
                    "mimeType": "video/mp4; codecs=\"avc1.64001F, mp4a.40.2\"",
                    "height": 720,
                    "qualityLabel": "720p"
                  }
                ],
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/playlist.m3u8"
              }
            }
        """.trimIndent()

        val result = parsePlayableStreamFromInnertubeJson(
            jsonBody = json,
            videoId = "dQw4w9WgXcQ",
            userAgent = "TestUA"
        )

        assertEquals(
            "https://rr1.googlevideo.com/videoplayback?itag=22",
            result?.streamUrl
        )
        assertEquals(false, result?.isHls)
        assertEquals("720p", result?.qualityLabel)
        assertEquals("dQw4w9WgXcQ", result?.videoId)
        assertEquals("TestUA", result?.userAgent)
    }

    @Test
    fun `parsePlayableStreamFromInnertubeJson falls back to hlsManifestUrl when formats lack progressive mp4`() {
        val json = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "signatureCipher": "s=encrypted&url=https%3A%2F%2Fexample.com",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "height": 360
                  }
                ],
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "url": "https://rr2.googlevideo.com/videoplayback?itag=137",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "height": 1080
                  }
                ],
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/index.m3u8"
              }
            }
        """.trimIndent()

        val result = parsePlayableStreamFromInnertubeJson(jsonBody = json, videoId = "abcDEF12345")

        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_variant/index.m3u8",
            result?.streamUrl
        )
        assertEquals(true, result?.isHls)
        assertEquals("HLS", result?.qualityLabel)
    }

    @Test
    fun `parsePlayableStreamFromInnertubeJson returns null on adaptive-only or unplayable payloads`() {
        val adaptiveOnlyJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "url": "https://rr2.googlevideo.com/videoplayback?itag=137",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "height": 1080
                  }
                ]
              }
            }
        """.trimIndent()
        assertNull(parsePlayableStreamFromInnertubeJson(adaptiveOnlyJson))

        val pairedAdaptiveJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 298,
                    "url": "https://rr2.googlevideo.com/videoplayback?itag=298",
                    "mimeType": "video/mp4; codecs=\"avc1.4D4020\"",
                    "height": 720,
                    "qualityLabel": "720p60"
                  },
                  {
                    "itag": 399,
                    "url": "https://rr2.googlevideo.com/videoplayback?itag=399",
                    "mimeType": "video/mp4; codecs=\"av01.0.09M.08\"",
                    "height": 1080,
                    "qualityLabel": "1080p60"
                  },
                  {
                    "itag": 140,
                    "url": "https://rr2.googlevideo.com/videoplayback?itag=140",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 128000
                  }
                ]
              }
            }
        """.trimIndent()
        val pairedResult = parsePlayableStreamFromInnertubeJson(
            jsonBody = pairedAdaptiveJson,
            videoId = "zowmaH7hc5Q",
            userAgent = "IosUA"
        )
        assertEquals("https://rr2.googlevideo.com/videoplayback?itag=298", pairedResult?.streamUrl)
        assertEquals("https://rr2.googlevideo.com/videoplayback?itag=140", pairedResult?.audioUrl)
        assertEquals(false, pairedResult?.isHls)

        val unplayableJson = """
            {
              "playabilityStatus": { "status": "UNPLAYABLE" },
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/index.m3u8"
              }
            }
        """.trimIndent()
        assertNull(parsePlayableStreamFromInnertubeJson(unplayableJson))
        assertNull(parsePlayableStreamFromInnertubeJson("not valid json"))
        assertNull(parsePlayableStreamFromInnertubeJson(""))
    }

    @Test
    fun `formatVideoTimestamp formats zero minutes and hours cleanly`() {
        assertEquals("0:00", formatVideoTimestamp(0L))
        assertEquals("0:00", formatVideoTimestamp(-500L))
        assertEquals("0:05", formatVideoTimestamp(5_000L))
        assertEquals("1:05", formatVideoTimestamp(65_000L))
        assertEquals("12:34", formatVideoTimestamp(754_999L))
        assertEquals("1:01:05", formatVideoTimestamp(3_665_000L))
    }
}
