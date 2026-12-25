package com.ios27.appstore.data.remote.apple

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.NetworkModule
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class AppleEditorialSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun playApp(
        pkg: String,
        name: String,
        developer: String,
        category: String = "PRODUCTIVITY",
        rating: Float = 4.6f,
        ratingCount: Long = 100_000L,
        downloadCount: Long = 5_000_000L,
        chartRank: Int = 0,
        iconUrl: String? = "https://play-lh.googleusercontent.com/ic_$pkg=s256-rw"
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = developer,
        iconUrl = iconUrl,
        category = category,
        rating = rating,
        ratingCount = ratingCount,
        downloadCount = downloadCount,
        chartRank = chartRank,
        hasRealRatings = true,
        source = "play"
    )

    @Test
    fun resolveMzStaticUrl_resolves1280x720SrWebpCaseInsensitivelyAndRejectsInvalid() {
        val templateLower =
            "https://is1-ssl.mzstatic.com/image/thumb/Features/v4/aa/bb/cc/hero.png/{w}x{h}{c}.{f}"
        val templateUpper =
            "https://is1-ssl.mzstatic.com/image/thumb/Video/v4/dd/ee/ff/still.png/{W}x{H}{C}.{F}"

        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Features/v4/aa/bb/cc/hero.png/1280x720sr.webp",
            AppleEditorialSource.resolveMzStaticUrl(templateLower)
        )
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Video/v4/dd/ee/ff/still.png/1280x720sr.webp",
            AppleEditorialSource.resolveMzStaticUrl(templateUpper)
        )

        assertNull(AppleEditorialSource.resolveMzStaticUrl(null))
        assertNull(AppleEditorialSource.resolveMzStaticUrl("   "))
        assertNull(AppleEditorialSource.resolveMzStaticUrl("http://is1-ssl.mzstatic.com/a/{w}x{h}{c}.{f}"))
        assertNull(AppleEditorialSource.resolveMzStaticUrl("https://is1-ssl.mzstatic.com/a/{w}x{h}{c}.{unknown}"))
        assertNull(AppleEditorialSource.resolveMzStaticUrl("/relative/path/{w}x{h}{c}.{f}"))
    }

    @Test
    fun extractSerializedServerDataJson_slicesLargeHtmlWithoutRegexAndHandlesAttributeOrder() {
        val padding = "<div>" + "a".repeat(3_300_000) + "</div>"
        val jsonBody = """{"data":[{"data":{"shelves":[]}}]}"""
        val html = "<html><body>$padding<script id=\"serialized-server-data\" type=\"application/json\">$jsonBody</script></body></html>"

        assertEquals(jsonBody, AppleEditorialSource.extractSerializedServerDataJson(html))

        val altOrderHtml =
            "<html><script type='application/json' id='serialized-server-data'>  [{\"data\":{\"shelves\":[]}}]  </script></html>"
        assertEquals(
            """[{"data":{"shelves":[]}}]""",
            AppleEditorialSource.extractSerializedServerDataJson(altOrderHtml)
        )
        assertNull(AppleEditorialSource.extractSerializedServerDataJson("<html><body>no script</body></html>"))
        assertNull(
            AppleEditorialSource.extractSerializedServerDataJson(
                """<html><script id="serialized-server-data">not json</script></html>"""
            )
        )
    }

    @Test
    fun parseHtml_parsesEditorialHeroesAndEventsSkipsStoryAndGamesAndFallsBackToVideoPreview() {
        val sampleJson = """
        {
          "data": [
            {
              "data": {
                "shelves": [
                  {
                    "contentType": "editorialCard",
                    "items": [
                      {
                        "caption": "FROM THE EDITORS",
                        "title": "App Store Award Finalists",
                        "subtitle": "Story without lockup",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/story/{w}x{h}{c}.{f}"
                        }
                      },
                      {
                        "caption": "now trending",
                        "title": "Try\u00A0Discord Themes",
                        "subtitle": "Unlock\u00A0profile themes",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/discord/{w}x{h}{c}.{f}",
                          "backgroundColor": { "red": 1.0, "green": 0.0, "blue": 0.5 }
                        },
                        "lockup": {
                          "title": "Discord - Talk, Play, Hang Out",
                          "developerName": "Discord\u00A0Inc.",
                          "bundleId": "com.hammerandchisel.discord",
                          "subtitle": "Group Chat That’s Fun & Games"
                        }
                      },
                      {
                        "caption": "TRY NOW",
                        "title": "Duplicate YouTube 1",
                        "subtitle": "Watch Sunday Ticket",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/yt1/{w}x{h}{c}.{f}"
                        },
                        "lockup": {
                          "title": "YouTube",
                          "developerName": "Google",
                          "bundleId": "com.google.ios.youtube",
                          "subtitle": "Videos, Music and Live Streams"
                        }
                      },
                      {
                        "caption": "TRY NOW",
                        "title": "Duplicate YouTube 2",
                        "subtitle": "Should be deduplicated",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/yt2/{w}x{h}{c}.{f}"
                        },
                        "lockup": {
                          "title": "YouTube: Watch & Stream",
                          "developerName": "Google",
                          "bundleId": "com.google.ios.youtube",
                          "subtitle": "Videos"
                        }
                      },
                      {
                        "caption": "FOR KIDS",
                        "title": "Make Movies With Bluey",
                        "subtitle": "Film your own clips",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/bluey/{w}x{h}{c}.{f}"
                        },
                        "lockup": {
                          "title": "Bluey: Let's Play!",
                          "developerName": "Budge Studios",
                          "bundleId": "com.budgestudios.BlueyBLU",
                          "subtitle": "Fun Kids Game for Boys & Girls"
                        }
                      },
                      {
                        "caption": "FOR KIDS",
                        "title": "Cozy Up in Toca Boca",
                        "subtitle": "Snowy chalet",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/toca/{w}x{h}{c}.{f}"
                        },
                        "lockup": {
                          "title": "Toca Boca World: Game & Play",
                          "developerName": "Toca Boca AB",
                          "bundleId": "com.tocaboca.tocalifeworld",
                          "subtitle": "Create & Roleplay Family Life"
                        }
                      },
                      {
                        "caption": "LIMITED TIME",
                        "title": "Practice Spanish Daily",
                        "subtitle": "New lessons",
                        "artwork": {
                          "template": "https://is1-ssl.mzstatic.com/duo/{w}x{h}{c}.{f}"
                        },
                        "lockup": {
                          "title": "Duolingo: Learn Languages",
                          "developerName": "Duolingo",
                          "bundleId": "com.duolingo.DuolingoMobile",
                          "subtitle": "Spanish, French, Chess & Math"
                        }
                      }
                    ]
                  },
                  {
                    "contentType": "appPromotion",
                    "items": [
                      {
                        "appEventBadgeKind": "happening",
                        "kind": "LIVE EVENT",
                        "title": "Get in, GTAVI is here!",
                        "subtitle": "Watch live.",
                        "formattedDates": [
                          { "displayText": "NOV 18" },
                          { "displayText": "HAPPENING NOW" }
                        ],
                        "moduleArtwork": {
                          "template": "https://is1-ssl.mzstatic.com/twitch/{w}x{h}{c}.{f}",
                          "backgroundColor": { "red": 0.0, "green": 1.0, "blue": 0.0 }
                        },
                        "lockup": {
                          "title": "Twitch: Live Streaming",
                          "developerName": "Twitch Interactive, Inc.",
                          "bundleId": "tv.twitch"
                        }
                      },
                      {
                        "appEventBadgeKind": "available",
                        "kind": "MAJOR UPDATE",
                        "title": "One tap to open closed eyes",
                        "subtitle": "Rescue your best photos.",
                        "formattedDates": [
                          { "displayText": "NOV 14" },
                          { "displayText": "NOW AVAILABLE" }
                        ],
                        "moduleArtwork": null,
                        "moduleVideo": {
                          "preview": {
                            "template": "https://is1-ssl.mzstatic.com/lr_still/{w}x{h}{c}.{f}",
                            "backgroundColor": { "red": 0.2, "green": 0.4, "blue": 0.6 }
                          }
                        },
                        "lockup": {
                          "title": "Lightroom Photo Editor\u00A0& Video",
                          "developerName": "Adobe Inc.",
                          "bundleId": "com.adobe.lrmobilephone"
                        }
                      }
                    ]
                  }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val html = """<html><script id="serialized-server-data" type="application/json">$sampleJson</script></html>"""
        val feed = AppleEditorialSource.parseHtml(html, fetchedAtMs = 12345L)

        assertEquals(12345L, feed.fetchedAtMs)
        // Story item without lockup, duplicate YouTube, Bluey game, and Toca Boca game are excluded.
        assertEquals(3, feed.heroes.size)
        assertEquals(listOf("Discord - Talk, Play, Hang Out", "YouTube", "Duolingo: Learn Languages"), feed.heroes.map { it.appName })

        val discord = feed.heroes[0]
        assertEquals("NOW TRENDING", discord.eyebrow)
        assertEquals("Try Discord Themes", discord.headline)
        assertEquals("Unlock profile themes", discord.subtitle)
        assertEquals("Discord Inc.", discord.developerName)
        assertEquals("com.hammerandchisel.discord", discord.iosBundleId)
        assertEquals("https://is1-ssl.mzstatic.com/discord/1280x720sr.webp", discord.artworkUrl)
        assertEquals(0xFFFF0080L, discord.artworkBgColorArgb)

        assertEquals(2, feed.events.size)
        val twitch = feed.events[0]
        assertEquals("HAPPENING NOW", twitch.statusEyebrow)
        assertEquals("LIVE EVENT", twitch.badge)
        assertEquals("https://is1-ssl.mzstatic.com/twitch/1280x720sr.webp", twitch.artworkUrl)
        assertEquals(0xFF00FF00L, twitch.artworkBgColorArgb)

        val lightroom = feed.events[1]
        assertEquals("NOW AVAILABLE", lightroom.statusEyebrow)
        assertEquals("MAJOR UPDATE", lightroom.badge)
        assertEquals("Lightroom Photo Editor & Video", lightroom.appName)
        assertEquals("https://is1-ssl.mzstatic.com/lr_still/1280x720sr.webp", lightroom.artworkUrl)
        assertNotNull(lightroom.artworkBgColorArgb)

        // Defensively parse top-level array variant as well.
        val arrayFeed = AppleEditorialSource.parseSerializedServerData("""[{"data":{"shelves":[{"contentType":"editorialCard","items":[{"caption":"NEW","title":"ChatGPT","subtitle":"Ask anything","artwork":{"template":"https://is1-ssl.mzstatic.com/gpt/{w}x{h}{c}.{f}"},"lockup":{"title":"ChatGPT","developerName":"OpenAI"}}]}]}}]""")
        assertEquals(1, arrayFeed.heroes.size)
        assertEquals("ChatGPT", arrayFeed.heroes.first().appName)
    }

    @Test
    fun source_cachesToDiskUsesStaleFallbackOfflineAndClearsOnInvalidate() = runBlocking {
        val dir = tempFolder.newFolder("apple_cache")
        var clock = 1_000_000L
        var shouldFailNetwork = false
        val networkHits = AtomicInteger(0)

        val htmlPayload = """
            <html><script id="serialized-server-data" type="application/json">
            {"data":[{"data":{"shelves":[{"contentType":"editorialCard","items":[
              {"caption":"FEATURED","title":"Smart Notes","subtitle":"Organize fast","artwork":{"template":"https://is1-ssl.mzstatic.com/n/{w}x{h}{c}.{f}"},"lockup":{"title":"Notion","developerName":"Notion Labs"}}
            ]}]}}]}
            </script></html>
        """.trimIndent()

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                networkHits.incrementAndGet()
                if (shouldFailNetwork) throw IOException("offline")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(htmlPayload.toResponseBody("text/html".toMediaType()))
                    .build()
            })
            .build()

        val source = AppleEditorialSource(dir, fakeClient) { clock }
        assertNull(source.getCachedFeedOrNull())

        val first = source.fetchFeed()
        assertEquals(1, first.heroes.size)
        assertEquals(1, networkHits.get())
        assertNotNull(source.getCachedFeedOrNull())

        // Fresh cache within 6h avoids network call.
        clock += 2L * 60 * 60 * 1000L
        val second = source.fetchFeed()
        assertEquals(1, second.heroes.size)
        assertEquals(1, networkHits.get())

        // New instance reads disk cache within 6h.
        val reloadedSource = AppleEditorialSource(dir, fakeClient) { clock }
        assertEquals("Notion", reloadedSource.getCachedFeedOrNull()?.heroes?.firstOrNull()?.appName)
        reloadedSource.fetchFeed()
        assertEquals(1, networkHits.get())

        // Past 6h fresh TTL while offline (< 48h): falls back to stale disk cache.
        clock += 10L * 60 * 60 * 1000L
        shouldFailNetwork = true
        val stale = reloadedSource.fetchFeed()
        assertEquals(1, stale.heroes.size)
        assertEquals(2, networkHits.get())

        // Invalidate removes both memory and disk caches.
        reloadedSource.invalidateCache()
        assertNull(reloadedSource.getCachedFeedOrNull())
        val afterWipe = reloadedSource.fetchFeed()
        assertTrue(afterWipe.heroes.isEmpty())
    }

    @Test
    fun crossMatch_verifiesOfficialAppsRejectsClonesAndAppliesAppleFirstPartyGuard() {
        assertEquals("todoist", CrossMatchResolver.normalizeTitle("Todoist: To Do List & Calendar"))
        assertEquals("pokemon", CrossMatchResolver.normalizeTitle("Pokémon\u00A0- Learn"))
        assertEquals(setOf("adobe"), CrossMatchResolver.normalizeDeveloperTokens("Adobe Inc."))
        assertEquals(setOf("x"), CrossMatchResolver.normalizeDeveloperTokens("X Corp."))

        // Acrobat Reader: dev brand not in Apple title, present in Play title + shared Adobe dev
        val acrobatPlay = playApp("com.adobe.reader", "Adobe Acrobat Reader: Edit PDF", "Adobe")
        assertTrue(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Acrobat Reader: PDF Editor",
                "Adobe Inc.",
                "com.adobe.Adobe-Reader",
                acrobatPlay
            )
        )

        // Lightroom: different word order + shared Adobe dev
        val lrPlay = playApp("com.adobe.lrmobile", "Lightroom Photo & Video Editor", "Adobe")
        assertTrue(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Lightroom Photo Editor & Video",
                "Adobe Inc.",
                "com.adobe.lrmobilephone",
                lrPlay
            )
        )

        // Paramount+: developer rename tolerated via mainstream exact core brand >= 4 chars
        val paramountPlay = playApp("com.cbs.app", "Paramount+", "Paramount", downloadCount = 10_000_000L)
        assertTrue(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Paramount+",
                "CBS Interactive",
                "com.cbsvideo.app",
                paramountPlay
            )
        )

        // Reject guide/tips/downloader/unofficial/wallpaper clones & companion apps
        assertFalse(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Lightroom Photo Editor & Video",
                "Adobe Inc.",
                "",
                playApp("com.fake.guide", "Guide for Lightroom", "Adobe")
            )
        )
        assertFalse(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "TikTok",
                "TikTok Ltd.",
                "",
                playApp("com.spam.dl", "TikTok Video Downloader", "FastTools", downloadCount = 5_000_000L)
            )
        )
        assertFalse(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "YouTube",
                "Google",
                "",
                playApp("com.google.android.apps.youtube.kids", "YouTube Kids", "Google LLC")
            )
        )

        // Reject same-developer completely different product (Adobe Fresco must NOT match Adobe Express)
        val expressPlay = playApp("com.adobe.spark.post", "Adobe Express: Video & Design", "Adobe")
        assertFalse(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Adobe Fresco: Draw & Paint App",
                "Adobe Inc.",
                "com.adobe.fresco.ios",
                expressPlay
            )
        )

        // Regression: Hinge Dating App must reject "Hinge Health" (unshared "health" word in title/dev)
        // even when Hinge Health is in existingPool, and must accept official co.hinge.app.
        val hingeHealthPlay = playApp(
            pkg = "com.hingehealth.phoenix",
            name = "Hinge Health",
            developer = "Hinge Health, Inc.",
            category = "HEALTH_AND_FITNESS",
            downloadCount = 1_000_000L,
            chartRank = 12
        )
        val hingeDatingPlay = playApp(
            pkg = "co.hinge.app",
            name = "Hinge Dating App: Date & Chat",
            developer = "Hinge, Inc.",
            category = "DATING",
            rating = 3.6f,
            downloadCount = 10_000_000L
        )
        assertFalse(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Hinge Dating App: Match & Date",
                "Hinge, Inc.",
                "co.hinge.mobile.ios",
                hingeHealthPlay
            )
        )
        assertTrue(
            CrossMatchResolver.isVerifiedAndroidMatch(
                "Hinge Dating App: Match & Date",
                "Hinge, Inc.",
                "co.hinge.mobile.ios",
                hingeDatingPlay
            )
        )
        assertEquals(
            hingeDatingPlay,
            CrossMatchResolver.findBestMatch(
                "Hinge Dating App: Match & Date",
                "Hinge, Inc.",
                "co.hinge.mobile.ios",
                listOf(hingeHealthPlay, hingeDatingPlay)
            )
        )
        assertNull(
            CrossMatchResolver.findBestMatch(
                "Hinge Dating App: Match & Date",
                "Hinge, Inc.",
                "co.hinge.mobile.ios",
                listOf(hingeHealthPlay)
            )
        )

        // Apple first-party guard: Apple Music & Apple TV allowed; Apple News blocked from clones & Apple Music
        val appleMusicPlay = playApp("com.apple.android.music", "Apple Music", "Apple Inc.", category = "MUSIC_AND_AUDIO")
        val appleTvPlay = playApp("com.apple.atve.androidtv.appletv", "Apple TV", "Apple Inc.", category = "VIDEO_PLAYERS")
        val fakeAppleNews = playApp("com.clone.applenews", "Apple News Reader", "News Hub Inc.", downloadCount = 2_000_000L)

        assertTrue(CrossMatchResolver.isVerifiedAndroidMatch("Apple Music", "Apple", "com.apple.Music", appleMusicPlay))
        assertTrue(CrossMatchResolver.isVerifiedAndroidMatch("Apple TV", "Apple", "com.apple.tv", appleTvPlay))
        assertFalse(CrossMatchResolver.isVerifiedAndroidMatch("Apple News", "Apple", "com.apple.news", fakeAppleNews))
        assertFalse(CrossMatchResolver.isVerifiedAndroidMatch("Apple News", "Apple", "com.apple.news", appleMusicPlay))

        // Unmatched iOS exclusive returns null
        assertNull(
            CrossMatchResolver.findBestMatch(
                "Gentler Streak Workout Tracker",
                "Gentler Stories LLC",
                "app.gentler.activity",
                listOf(playApp("com.strava", "Strava: Run, Bike, Walk", "Strava Inc."))
            )
        )
    }

    @Test
    fun resolveAll_usesExistingPoolRetriesWithDevBrandAndPersists24hMissCache() = runBlocking {
        val dir = tempFolder.newFolder("crossmatch_cache")
        val clock = 5_000_000L
        val resolver = CrossMatchResolver(dir) { clock }

        val spotifyPlay = playApp("com.spotify.music", "Spotify: Music and Podcasts", "Spotify AB", category = "MUSIC_AND_AUDIO")
        val acrobatPlay = playApp("com.adobe.reader", "Adobe Acrobat Reader: Edit PDF", "Adobe")
        val lightroomPlay = playApp("com.adobe.lrmobile", "Lightroom Photo & Video Editor", "Adobe", category = "PHOTOGRAPHY")

        val feed = AppleEditorialFeed(
            heroes = listOf(
                AppleEditorialHeroItem("FEATURED", "Listen Together", "Playlists", "Spotify", "Spotify AB", "", "https://is1-ssl.mzstatic.com/sp.webp"),
                AppleEditorialHeroItem("HEALTH", "Track Gently", "Pacing", "Gentler Streak", "Gentler Stories LLC", "app.gentler.activity", "https://is1-ssl.mzstatic.com/gs.webp")
            ),
            events = listOf(
                AppleEditorialEventItem("SPECIAL EVENT", "SPECIAL EVENT", "Wrap up work", "PDFs", "Acrobat Reader: PDF Editor", "Adobe Inc.", "com.adobe.Adobe-Reader", "https://is1-ssl.mzstatic.com/ac.webp"),
                AppleEditorialEventItem("NOW AVAILABLE", "MAJOR UPDATE", "Open closed eyes", "Photos", "Lightroom Photo Editor & Video", "Adobe Inc.", "com.adobe.lrmobilephone", "https://is1-ssl.mzstatic.com/lr1.webp"),
                AppleEditorialEventItem("HAPPENING NOW", "SPECIAL EVENT", "Thanksgiving", "Photos", "Lightroom Photo Editor & Video", "Adobe Inc.", "com.adobe.lrmobilephone", "https://is1-ssl.mzstatic.com/lr2.webp")
            )
        )

        val searchedQueries = Collections.synchronizedList(ArrayList<String>())
        val firstPass = resolver.resolveAll(
            feed = feed,
            existingPool = listOf(spotifyPlay),
            searchPlay = { query ->
                searchedQueries += query
                when (query) {
                    "Acrobat Reader" -> emptyList() // Misses first query, triggers "$devBrand $shortTitle"
                    "Adobe Acrobat Reader" -> listOf(acrobatPlay)
                    "Lightroom Photo Editor & Video" -> listOf(lightroomPlay)
                    else -> emptyList()
                }
            },
            lookupPackage = { null }
        )

        // Spotify matched from existingPool without searching Play.
        assertFalse(searchedQueries.any { it.contains("Spotify", ignoreCase = true) })
        assertTrue(searchedQueries.contains("Acrobat Reader"))
        assertTrue(searchedQueries.contains("Adobe Acrobat Reader"))

        // Gentler Streak excluded cleanly; Spotify kept.
        assertEquals(listOf("com.spotify.music"), firstPass.heroes.map { it.playApp.packageName })
        // Acrobat matched + Lightroom deduplicated and upgraded to HAPPENING NOW event.
        assertEquals(listOf("com.adobe.reader", "com.adobe.lrmobile"), firstPass.events.map { it.playApp.packageName })
        assertEquals("HAPPENING NOW", firstPass.events[1].apple.statusEyebrow)

        // Second pass on new instance within 6h miss TTL uses disk cache: 0ms zero network calls!
        val secondPassSearches = Collections.synchronizedList(ArrayList<String>())
        val lookedUpPkgs = Collections.synchronizedList(ArrayList<String>())
        val resolver2 = CrossMatchResolver(dir) { clock + 3L * 60L * 60L * 1000L } // +3 hours (< 6h miss TTL & < 7d hit TTL)
        val secondPass = resolver2.resolveAll(
            feed = feed,
            existingPool = listOf(spotifyPlay),
            searchPlay = { q ->
                secondPassSearches += q
                emptyList()
            },
            lookupPackage = { pkg ->
                lookedUpPkgs += pkg
                null
            }
        )

        assertTrue("Cached hits and __MISS__ must not re-search Play: $secondPassSearches", secondPassSearches.isEmpty())
        assertTrue("PlayAppSummary disk cache must resolve in 0ms with zero lookupPackage calls: $lookedUpPkgs", lookedUpPkgs.isEmpty())
        assertEquals(listOf("com.spotify.music"), secondPass.heroes.map { it.playApp.packageName })
        assertEquals(listOf("com.adobe.reader", "com.adobe.lrmobile"), secondPass.events.map { it.playApp.packageName })
    }

    @Test
    fun resolveAll_rejectsHingeHealthInExistingPoolAndFallsBackToSearchOrSkipsCleanly() = runBlocking {
        val dir = tempFolder.newFolder("hinge_regression")
        val resolver = CrossMatchResolver(dir) { 9_000_000L }

        val hingeHealth = playApp(
            pkg = "com.hingehealth.phoenix",
            name = "Hinge Health",
            developer = "Hinge Health, Inc.",
            category = "HEALTH_AND_FITNESS",
            downloadCount = 1_000_000L,
            chartRank = 5
        )
        val hingeDating = playApp(
            pkg = "co.hinge.app",
            name = "Hinge Dating App: Date & Chat",
            developer = "Hinge, Inc.",
            category = "DATING",
            rating = 3.6f,
            downloadCount = 10_000_000L
        )
        val feed = AppleEditorialFeed(
            heroes = listOf(
                AppleEditorialHeroItem(
                    eyebrow = "NEW FEATURES",
                    headline = "Tie Up Loose Ends in Hinge",
                    subtitle = "Try the new chat feature",
                    appName = "Hinge Dating App: Match & Date",
                    developerName = "Hinge, Inc.",
                    iosBundleId = "co.hinge.mobile.ios",
                    artworkUrl = "https://is1-ssl.mzstatic.com/hinge.webp"
                )
            )
        )

        val matched = resolver.resolveAll(
            feed = feed,
            existingPool = listOf(hingeHealth),
            searchPlay = { query ->
                if (query == "Hinge Dating App") listOf(hingeHealth, hingeDating) else emptyList()
            },
            lookupPackage = { null }
        )
        assertEquals(listOf("co.hinge.app"), matched.heroes.map { it.playApp.packageName })

        // If official Hinge is unavailable, Hinge Health must never be returned as fallback.
        val resolver2 = CrossMatchResolver(tempFolder.newFolder("hinge_miss")) { 9_000_000L }
        val unmatched = resolver2.resolveAll(
            feed = feed,
            existingPool = listOf(hingeHealth),
            searchPlay = { listOf(hingeHealth) },
            lookupPackage = { null }
        )
        assertTrue(unmatched.heroes.isEmpty())
    }

    @Test
    fun parseTodayCardAndUkSubtitlePromotion_filtersGamesAndExtractsEvents() {
        val sampleJson = """
        {
          "data": [
            {
              "data": {
                "shelves": [
                  {
                    "contentType": "todayCard",
                    "items": [
                      {
                        "heading": "NEW FEATURES",
                        "title": "Share Your LinkedIn Business Card",
                        "inlineDescription": "An easy way to add someone you meet IRL.",
                        "media": {
                          "kind": "appEvent",
                          "artworks": [
                            {"template": "https://is1-ssl.mzstatic.com/li/{w}x{h}{c}.{f}"}
                          ]
                        },
                        "overlay": {
                          "${'$'}kind": "TodayCardLockupOverlay",
                          "lockup": {
                            "title": "LinkedIn: Community & Network",
                            "developerName": "LinkedIn Corporation",
                            "subtitle": "Find Jobs, Insights and News"
                          }
                        }
                      },
                      {
                        "heading": "APPS WE LOVE",
                        "title": "APP<br>OF THE<br>DAY",
                        "inlineDescription": "Track your trips seamlessly.",
                        "media": {
                          "kind": "brandedSingleApp",
                          "artworks": [
                            {"template": "https://is1-ssl.mzstatic.com/tr/{w}x{h}{c}.{f}"}
                          ]
                        },
                        "overlay": {
                          "${'$'}kind": "TodayCardLockupOverlay",
                          "lockup": {
                            "title": "Tripsy: Travel Planner",
                            "developerName": "Tripsy LLC",
                            "subtitle": "Trip Plan Itinerary Organizer"
                          }
                        }
                      },
                      {
                        "heading": "GAMES WE LOVE",
                        "title": "Cat Match Fever",
                        "inlineDescription": "Find purrfect pairs.",
                        "media": {
                          "kind": "brandedSingleApp",
                          "artworks": [
                            {"template": "https://is1-ssl.mzstatic.com/game/{w}x{h}{c}.{f}"}
                          ]
                        },
                        "overlay": {
                          "${'$'}kind": "TodayCardLockupOverlay",
                          "lockup": {
                            "title": "Replicat",
                            "developerName": "Erabit Studios",
                            "subtitle": "Rougelike Match2 Deckbuilder"
                          }
                        }
                      }
                    ]
                  },
                  {
                    "contentType": "editorialCard",
                    "items": [
                      {
                        "caption": "IN-APP EVENT",
                        "title": "Audible: Audiobooks & Podcasts",
                        "subtitle": "Discover stories and podcasts",
                        "clickAction": {"page": "appEventDetail"},
                        "artwork": {"template": "https://is1-ssl.mzstatic.com/aud/{w}x{h}{c}.{f}"},
                        "lockup": {
                          "title": "Audible: Audiobooks & Podcasts",
                          "developerName": "Audible, Inc.",
                          "subtitle": "Audio Books & Original Series"
                        }
                      }
                    ]
                  }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val feed = AppleEditorialSource.parseSerializedServerData(sampleJson, fetchedAtMs = 42L)
        assertEquals(
            listOf("LinkedIn: Community & Network", "Tripsy: Travel Planner", "Audible: Audiobooks & Podcasts"),
            feed.heroes.map { it.appName }
        )
        // Replicat ("GAMES WE LOVE") excluded cleanly.
        val tripsy = feed.heroes[1]
        assertEquals("APPS WE LOVE", tripsy.eyebrow)
        assertEquals("Track your trips seamlessly.", tripsy.headline)
        val audibleHero = feed.heroes[2]
        assertEquals("Discover stories and podcasts", audibleHero.headline)
        assertEquals("Audio Books & Original Series", audibleHero.subtitle)
        // LinkedIn (`appEvent`) and Audible (`IN-APP EVENT`) both registered in events too.
        assertEquals(2, feed.events.size)
    }

    @Test
    fun liveSmokeTest_fetchesAppleStorefrontAndVerifiesMzStaticWebp() = runBlocking {
        val dir = tempFolder.newFolder("live_apple_smoke")
        val source = AppleEditorialSource(dir)
        val feed = source.fetchFeed(forceRefresh = true)

        assertTrue("Expected rich multi-storefront Apple editorial heroes (>= 15), got ${feed.heroes.size}", feed.heroes.size >= 15)
        assertTrue("Expected rich multi-storefront Apple in-app events (>= 12), got ${feed.events.size}", feed.events.size >= 12)
        assertTrue(feed.heroes.none { it.appName.contains("Bluey", ignoreCase = true) || it.appName.contains("Toca Boca", ignoreCase = true) })
        assertTrue(feed.heroes.all { it.artworkUrl.startsWith("https://") && it.artworkUrl.contains("1280x720sr.webp") })
        assertTrue(feed.events.all { it.artworkUrl.startsWith("https://") && it.artworkUrl.contains("1280x720sr.webp") })

        val sampleUrls = listOf(feed.heroes.first().artworkUrl, feed.events.first().artworkUrl)
        for (url in sampleUrls) {
            val req = Request.Builder().url(url).get().build()
            NetworkModule.fastOkHttpClient.newCall(req).execute().use { resp ->
                assertEquals("Expected HTTP 200 for mzstatic artwork $url", 200, resp.code)
                val bytes = resp.body.bytes()
                assertTrue("Expected non-empty WebP image bytes for $url", bytes.size > 1000)
                val header = String(bytes.copyOfRange(0, 4), Charsets.US_ASCII)
                val webpTag = String(bytes.copyOfRange(8, 12), Charsets.US_ASCII)
                assertEquals("RIFF", header)
                assertEquals("WEBP", webpTag)
            }
        }
    }
}
