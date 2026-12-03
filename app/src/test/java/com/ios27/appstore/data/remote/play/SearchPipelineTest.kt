package com.ios27.appstore.data.remote.play

import android.content.SharedPreferences
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.SearchRepository
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SearchPipelineTest {

    @Test
    fun detectLanguageCode_identifiesArabicAndEnglishQueries() {
        assertEquals("en", PlayAutocompleteSource.detectLanguageCode("whatsapp"))
        assertEquals("en", PlayAutocompleteSource.detectLanguageCode("Photo & Video 2026"))
        assertEquals("ar", PlayAutocompleteSource.detectLanguageCode("واتس"))
        assertEquals("ar", PlayAutocompleteSource.detectLanguageCode("تطبيقات"))
        assertEquals("ar", PlayAutocompleteSource.detectLanguageCode("whatsapp واتساب"))
        // Arabic Supplement (\u0750..\u077F) and Arabic Extended-A (\u08A0..\u08FF)
        assertEquals("ar", PlayAutocompleteSource.detectLanguageCode("\u0750test"))
        assertEquals("ar", PlayAutocompleteSource.detectLanguageCode("\u08A0test"))
    }

    @Test
    fun parsePlayBatchSuggestResponse_parsesEnglishAndArabicAndDeduplicates() {
        val enBody = """
            )]}'

            [["wrb.fr","teXCtc","[[[\"whatsapp\",null,[null,null,null,null,[null,null,\"/store/search?q=whatsapp\"]],null,null,[\"tok\"],null,null,null,null,1],[\"WhatsApp\",null,[]],[\"whatsapp business\",null,[]],[\"whatsapp dual\",null,[]]]]"],["di",12]]
        """.trimIndent()

        val en = PlayAutocompleteSource.parsePlayBatchSuggestResponse(enBody)
        assertEquals(listOf("whatsapp", "whatsapp business", "whatsapp dual"), en)

        val arBody = """
            )]}'

            [["wrb.fr","teXCtc","[[[\"واتساب تحديث 2026\",null,[]],[\"واتساب ثاني\",null,[]],[\"واتساب بي\",null,[]]]]"]]
        """.trimIndent()

        val ar = PlayAutocompleteSource.parsePlayBatchSuggestResponse(arBody)
        assertEquals(listOf("واتساب تحديث 2026", "واتساب ثاني", "واتساب بي"), ar)
        assertEquals(emptyList<String>(), PlayAutocompleteSource.parsePlayBatchSuggestResponse("invalid json"))
    }

    @Test
    fun parseGoogleFirefoxSuggestResponse_parsesAndDeduplicates() {
        val enJson = """["whats",["whatsapp","WhatsApp","whats my ip","whatsapp web"],[],{}]"""
        assertEquals(
            listOf("whatsapp", "whats my ip", "whatsapp web"),
            PlayAutocompleteSource.parseGoogleFirefoxSuggestResponse(enJson)
        )

        val arJson = """["واتس",["واتساب","واتساب ويب","واتساب الاعمال"],[],{}]"""
        assertEquals(
            listOf("واتساب", "واتساب ويب", "واتساب الاعمال"),
            PlayAutocompleteSource.parseGoogleFirefoxSuggestResponse(arJson)
        )

        assertEquals(emptyList<String>(), PlayAutocompleteSource.parseGoogleFirefoxSuggestResponse("{}"))
    }

    @Test
    fun fetchSuggestions_supplementsFromFirefoxAndHonors10MinuteCache() = runBlocking {
        var now = 1_000_000L
        val playCalls = AtomicInteger(0)
        val firefoxCalls = AtomicInteger(0)

        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.contains("batchexecute") -> {
                        playCalls.incrementAndGet()
                        ")]}'\n\n" +
                            """[["wrb.fr","teXCtc","[[[\"whatsapp\",null,[]],[\"whatsapp business\",null,[]]]]"]]"""
                    }
                    url.contains("suggestqueries.google.com") -> {
                        firefoxCalls.incrementAndGet()
                        """["whats",["whatsapp","whats my ip","whatsapp web","whatsapp download"]]"""
                    }
                    else -> "{}"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val source = PlayAutocompleteSource(httpClient = client, nowMs = { now })

        val first = source.fetchSuggestions("Whats", limit = 4)
        assertEquals(listOf("whatsapp", "whatsapp business", "whats my ip", "whatsapp web"), first)
        assertEquals(1, playCalls.get())
        assertEquals(1, firefoxCalls.get())

        // Within 10-minute TTL, case/whitespace-equivalent query returns from cache without HTTP
        now += 9 * 60 * 1000L
        val cached = source.fetchSuggestions("  whats ", limit = 3)
        assertEquals(listOf("whatsapp", "whatsapp business", "whats my ip"), cached)
        assertEquals(1, playCalls.get())
        assertEquals(1, firefoxCalls.get())

        // After 10-minute TTL, cache expires and fetches fresh results
        now += 2 * 60 * 1000L
        val refreshed = source.fetchSuggestions("whats", limit = 4)
        assertEquals(4, refreshed.size)
        assertEquals(2, playCalls.get())
        assertEquals(2, firefoxCalls.get())
    }

    @Test
    fun formatCompactRatingCount_andSize_formatCorrectly() {
        assertEquals("", SearchRepository.formatCompactRatingCount(0L))
        assertEquals("", SearchRepository.formatCompactRatingCount(-5L))
        assertEquals("850", SearchRepository.formatCompactRatingCount(850L))
        assertEquals("1K", SearchRepository.formatCompactRatingCount(1_000L))
        assertEquals("5.4K", SearchRepository.formatCompactRatingCount(5_400L))
        assertEquals("58K", SearchRepository.formatCompactRatingCount(58_200L))
        assertEquals("901K", SearchRepository.formatCompactRatingCount(901_450L))
        assertEquals("1.2M", SearchRepository.formatCompactRatingCount(1_240_000L))
        assertEquals("2M", SearchRepository.formatCompactRatingCount(2_000_000L))
        assertEquals("12M", SearchRepository.formatCompactRatingCount(12_300_000L))

        assertEquals("", SearchRepository.formatCompactSize(0L))
        assertEquals("512 KB", SearchRepository.formatCompactSize(512L * 1024L))
        assertEquals("84 MB", SearchRepository.formatCompactSize(84L * 1024L * 1024L))
        assertEquals("1.5 GB", SearchRepository.formatCompactSize((1.5 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }

    @Test
    fun recentSearchStore_persistsMruMax8AndDeduplicatesCaseInsensitively() {
        val prefs = InMemorySharedPreferences()
        val store = SearchRepository.RecentSearchStore(prefs)

        assertEquals(emptyList<String>(), store.read())
        store.add("  ")
        assertEquals(emptyList<String>(), store.read())

        val terms = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "واتساب")
        terms.forEach { store.add(it) }

        val afterTen = store.read()
        assertEquals(8, afterTen.size)
        assertEquals(listOf("واتساب", "nine", "eight", "seven", "six", "five", "four", "three"), afterTen)

        // Adding an existing item case-insensitively promotes it to top without duplicating
        store.add("FIVE")
        val promoted = store.read()
        assertEquals(8, promoted.size)
        assertEquals("FIVE", promoted.first())
        assertEquals(1, promoted.count { it.equals("five", ignoreCase = true) })

        // Re-reading from a fresh store backed by the same prefs verifies persistence
        val reloaded = SearchRepository.RecentSearchStore(prefs).read()
        assertEquals(promoted, reloaded)

        store.clear()
        assertEquals(emptyList<String>(), store.read())
    }

    @Test
    fun imageHeaderParser_andPlayUrlDimensions_detectLandscapeAndPortrait() {
        assertEquals(1280 to 720, SearchRepository.parseDimensionsFromPlayUrl("https://play-lh.googleusercontent.com/abc=w1280-h720-rw"))
        assertEquals(526 to 296, SearchRepository.parseDimensionsFromPlayUrl("https://play-lh.googleusercontent.com/abc=w526-h296"))
        assertNull(SearchRepository.parseDimensionsFromPlayUrl("https://play-lh.googleusercontent.com/abc=w1280-rw"))

        // PNG 1920x1080 (landscape)
        val pngLand = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D,
            'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
            0x00, 0x00, 0x07, 0x80.toByte(), // 1920
            0x00, 0x00, 0x04, 0x38, // 1080
            0x08, 0x06, 0x00, 0x00, 0x00
        )
        assertEquals(1920 to 1080, SearchRepository.parseImageHeaderDimensions(pngLand))

        // WebP VP8X 1080x1920 (portrait: w-1 = 1079 = 0x000437 -> 37 04 00, h-1 = 1919 = 0x00077F -> 7F 07 00)
        val webpPort = ByteArray(30)
        "RIFF".toByteArray().copyInto(webpPort, 0)
        "WEBPVP8X".toByteArray().copyInto(webpPort, 8)
        webpPort[24] = 0x37; webpPort[25] = 0x04; webpPort[26] = 0x00
        webpPort[27] = 0x7F; webpPort[28] = 0x07; webpPort[29] = 0x00
        assertEquals(1080 to 1920, SearchRepository.parseImageHeaderDimensions(webpPort))

        // JPEG SOF0 1280x720 (landscape)
        val jpegLand = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xE0.toByte(), 0x00, 0x04, 0x00, 0x00,
            0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08,
            0x02, 0xD0.toByte(), // height = 720
            0x05, 0x00           // width = 1280
        )
        assertEquals(1280 to 720, SearchRepository.parseImageHeaderDimensions(jpegLand))
    }

    @Test
    fun buildSearchResultItem_formatsTagsTitleSubtitleAndUpgradesScreenshots() {
        val app = AppInfo(
            packageName = "com.whatsapp",
            name = "WhatsApp Messenger",
            developer = "WhatsApp LLC",
            iconUrl = "https://play-lh.googleusercontent.com/ic=s256-rw",
            screenshots = listOf(
                "https://play-lh.googleusercontent.com/shot1=w526-h296-rw",
                "https://play-lh.googleusercontent.com/ic=s256-rw", // matches icon, must be filtered out
                "https://play-lh.googleusercontent.com/shot2=w526-h296-rw"
            ),
            summary = "Simple. Reliable. Private.",
            category = "COMMUNICATION",
            ageRating = "Everyone",
            rating = 4.4f,
            ratingCount = 901_400L,
            downloadCount = 5_000_000_000L,
            offersIap = true,
            isFree = true
        )

        val item = SearchRepository.buildSearchResultItem(app, isLandscape = false)
        assertEquals("WhatsApp Messenger", item.cleanTitle)
        assertEquals("Simple. Reliable. Private.", item.subtitle)
        assertEquals("WhatsApp LLC", item.developerName)
        assertEquals("901K", item.ratingCountText)
        assertEquals(listOf("Social Networking", "Everyone", "5B+"), item.metadataTags.toList())
        assertEquals(
            listOf(
                "https://play-lh.googleusercontent.com/shot1=w1280-rw",
                "https://play-lh.googleusercontent.com/shot2=w1280-rw"
            ),
            item.screenshots.toList()
        )
        assertFalse(item.isLandscape)
        assertTrue(item.inAppPurchases)
        assertEquals("Free", item.priceText)
    }

    @Test
    fun liveSmokeTest_playAutocompleteSource_returnsEnglishAndArabicSuggestions() = runBlocking {
        val en = PlayAutocompleteSource.fetchSuggestions("whats", limit = 10)
        assertTrue("Expected non-empty EN autocomplete for 'whats', got $en", en.isNotEmpty())
        assertTrue(
            "Expected WhatsApp suggestion in EN results $en",
            en.any { it.contains("whatsapp", ignoreCase = true) }
        )

        val ar = PlayAutocompleteSource.fetchSuggestions("واتس", limit = 10)
        assertTrue("Expected non-empty AR autocomplete for 'واتس', got $ar", ar.isNotEmpty())
        assertTrue(
            "Expected Arabic WhatsApp suggestion in AR results $ar",
            ar.any { it.contains("واتساب") }
        )
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
        override fun getString(key: String?, defValue: String?): String? = (data[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) pending[key] = value
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) removals += key
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
    }
}
