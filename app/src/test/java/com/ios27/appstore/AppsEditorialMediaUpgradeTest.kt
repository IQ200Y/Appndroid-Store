package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.apple.AppleEditorialEventItem
import com.ios27.appstore.data.remote.apple.AppleEditorialFeed
import com.ios27.appstore.data.remote.apple.AppleEditorialHeroItem
import com.ios27.appstore.data.remote.apple.AppleEditorialSource
import com.ios27.appstore.data.remote.apple.MatchedAppleEditorial
import com.ios27.appstore.data.remote.apple.MatchedAppleEvent
import com.ios27.appstore.data.remote.apple.MatchedAppleHero
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.ui.screens.AppsEditorialDiskStore
import com.ios27.appstore.ui.screens.AppsEditorialHero
import com.ios27.appstore.ui.screens.AppsEventCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppsEditorialMediaUpgradeTest {

    @Test
    fun parsesVideoUrlsFromEditorialTodayAndPromotionShelvesWithNullFallback() {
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
                            "caption": "POPULAR ANIME",
                            "title": "Stream New Simulcasts",
                            "subtitle": "Watch the latest anime episodes",
                            "lockup": {
                              "title": "Crunchyroll",
                              "developerName": "Crunchyroll, LLC",
                              "bundleId": "com.crunchyroll.iphone"
                            },
                            "artwork": {
                              "template": "https://is1-ssl.mzstatic.com/image/thumb/hero/{w}x{h}{c}.{f}",
                              "backgroundColor": { "red": 0.9, "green": 0.4, "blue": 0.1, "alpha": 1.0 }
                            },
                            "video": {
                              "videoUrl": "https://video-ssl.itunes.apple.com/itunes-assets/crunchyroll_hero.m3u8"
                            }
                          },
                          {
                            "caption": "FEATURED",
                            "title": "Plan Your Day",
                            "subtitle": "Visual daily schedule",
                            "lockup": {
                              "title": "Tiimo",
                              "developerName": "Tiimo ApS",
                              "bundleId": "com.tiimo.app"
                            },
                            "artwork": {
                              "template": "https://is1-ssl.mzstatic.com/image/thumb/tiimo/{w}x{h}{c}.{f}"
                            }
                          }
                        ]
                      },
                      {
                        "contentType": "todayCard",
                        "items": [
                          {
                            "heading": "APP OF THE DAY",
                            "title": "APP OF THE DAY",
                            "inlineDescription": "Design anything in minutes",
                            "overlay": {
                              "lockup": {
                                "title": "Canva",
                                "developerName": "Canva",
                                "bundleId": "com.canva.app",
                                "subtitle": "Graphic Design & Video"
                              }
                            },
                            "media": {
                              "kind": "video",
                              "videos": [
                                {
                                  "videoUrl": "https://video-ssl.itunes.apple.com/itunes-assets/canva_today.m3u8",
                                  "preview": {
                                    "template": "https://is1-ssl.mzstatic.com/image/thumb/canva/{w}x{h}{c}.{f}"
                                  }
                                }
                              ]
                            }
                          }
                        ]
                      },
                      {
                        "contentType": "appPromotion",
                        "items": [
                          {
                            "title": "Spring Sale Event",
                            "subtitle": "Save on handmade gifts and decor",
                            "kind": "LIMITED TIME",
                            "appEventBadgeKind": "happening",
                            "lockup": {
                              "title": "Etsy",
                              "developerName": "Etsy, Inc.",
                              "bundleId": "com.etsy.etsyforios"
                            },
                            "moduleVideo": {
                              "videoUrl": "https://video-ssl.itunes.apple.com/itunes-assets/etsy_event.m3u8",
                              "preview": {
                                "template": "https://is1-ssl.mzstatic.com/image/thumb/etsy/{w}x{h}{c}.{f}"
                              }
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

        val feed = AppleEditorialSource.parseSerializedServerData(sampleJson, fetchedAtMs = 1_000L)

        assertEquals(3, feed.heroes.size)
        val crunchyroll = feed.heroes.first { it.appName == "Crunchyroll" }
        assertEquals(
            "https://video-ssl.itunes.apple.com/itunes-assets/crunchyroll_hero.m3u8",
            crunchyroll.videoUrl
        )
        val tiimo = feed.heroes.first { it.appName == "Tiimo" }
        assertNull(tiimo.videoUrl)

        val canva = feed.heroes.first { it.appName == "Canva" }
        assertEquals(
            "https://video-ssl.itunes.apple.com/itunes-assets/canva_today.m3u8",
            canva.videoUrl
        )

        assertEquals(1, feed.events.size)
        val etsy = feed.events.first()
        assertEquals("Etsy", etsy.appName)
        assertEquals("Save on handmade gifts and decor", etsy.subtitle)
        assertEquals(
            "https://video-ssl.itunes.apple.com/itunes-assets/etsy_event.m3u8",
            etsy.videoUrl
        )
    }

    @Test
    fun mergeFeedsBackfillsVideoUrlFromSecondStorefront() {
        val usFeed = AppleEditorialFeed(
            heroes = listOf(
                AppleEditorialHeroItem(
                    eyebrow = "FEATURED",
                    headline = "Headline",
                    subtitle = "Sub",
                    appName = "Crunchyroll",
                    developerName = "Crunchyroll",
                    artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/hero/1280x720sr.webp",
                    videoUrl = null
                )
            ),
            fetchedAtMs = 1_000L
        )
        val gbFeed = AppleEditorialFeed(
            heroes = listOf(
                AppleEditorialHeroItem(
                    eyebrow = "FEATURED",
                    headline = "Headline",
                    subtitle = "Sub",
                    appName = "Crunchyroll",
                    developerName = "Crunchyroll",
                    artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/hero/1280x720sr.webp",
                    videoUrl = "https://video-ssl.itunes.apple.com/itunes-assets/gb_hero.m3u8"
                )
            ),
            fetchedAtMs = 1_000L
        )
        val merged = AppleEditorialSource.mergeFeeds(listOf(usFeed, gbFeed), fetchedAtMs = 2_000L)
        assertEquals(1, merged.heroes.size)
        assertEquals(
            "https://video-ssl.itunes.apple.com/itunes-assets/gb_hero.m3u8",
            merged.heroes.first().videoUrl
        )
    }

    @Test
    fun diskStoreLoadsLegacyV1JsonSafelyAndRoundTripsV2MediaSchema() {
        val tempDir = Files.createTempDirectory("apps_editorial_disk_test").toFile()
        try {
            val store = AppsEditorialDiskStore(tempDir)
            val region = RegionManager.effectiveCountryCode()
            val lang = AppLanguageManager.effectiveLanguageKey()

            // 1. Legacy v1 JSON (no videoUrl, no event subtitle, no mediaSchemaVersion)
            val legacyJson = """
                {
                  "savedAtMs": 123456789,
                  "lastDaySeed": 20000,
                  "effectiveRegion": "$region",
                  "effectiveLanguage": "$lang",
                  "accountId": "",
                  "shownHeroPkgs": ["com.crunchyroll.crunchyroid"],
                  "shownEventPkgs": ["com.etsy.android"],
                  "matchedHeroes": [],
                  "matchedEvents": [],
                  "heroes": [
                    {
                      "playApp": {
                        "packageName": "com.crunchyroll.crunchyroid",
                        "name": "Crunchyroll",
                        "developer": "Crunchyroll",
                        "category": "Entertainment",
                        "iconUrl": "https://play-lh.googleusercontent.com/icon"
                      },
                      "eyebrow": "FEATURED",
                      "headline": "Watch Anime",
                      "subtitle": "New episodes",
                      "artworkUrl": "https://is1-ssl.mzstatic.com/image/thumb/hero/1280x720sr.webp",
                      "isAppleEditorial": true
                    }
                  ],
                  "whatsHappeningEvents": [
                    {
                      "playApp": {
                        "packageName": "com.etsy.android",
                        "name": "Etsy",
                        "developer": "Etsy, Inc.",
                        "category": "Shopping",
                        "iconUrl": "https://play-lh.googleusercontent.com/etsy"
                      },
                      "eyebrow": "HAPPENING NOW",
                      "badge": "LIMITED TIME",
                      "title": "Spring Sale",
                      "artworkUrl": "https://is1-ssl.mzstatic.com/image/thumb/etsy/1280x720sr.webp",
                      "isAppleEditorial": true
                    }
                  ],
                  "eventsYouMightLike": []
                }
            """.trimIndent()

            File(tempDir, "apps_editorial_resolved_v1.json").writeText(legacyJson, Charsets.UTF_8)
            val loadedLegacy = store.load()
            assertNotNull(loadedLegacy)
            assertEquals(1, loadedLegacy!!.mediaSchemaVersion)
            assertNull(loadedLegacy.heroes.first().videoUrl)
            assertEquals("", loadedLegacy.whatsHappeningEvents.first().subtitle)
            assertNull(loadedLegacy.whatsHappeningEvents.first().videoUrl)

            // 2. Round-trip v2 save & load
            val appHero = AppInfo(
                packageName = "com.crunchyroll.crunchyroid",
                name = "Crunchyroll",
                developer = "Crunchyroll",
                category = "Entertainment",
                iconUrl = "https://play-lh.googleusercontent.com/icon"
            )
            val appEvent = AppInfo(
                packageName = "com.etsy.android",
                name = "Etsy",
                developer = "Etsy, Inc.",
                category = "Shopping",
                iconUrl = "https://play-lh.googleusercontent.com/etsy"
            )
            val v2Snapshot = AppsEditorialDiskStore.Snapshot(
                savedAtMs = 999_999L,
                lastDaySeed = 20_001L,
                shownHeroPkgs = listOf(appHero.packageName),
                shownEventPkgs = listOf(appEvent.packageName),
                matchedEditorial = MatchedAppleEditorial(
                    heroes = listOf(
                        MatchedAppleHero(
                            apple = AppleEditorialHeroItem(
                                eyebrow = "POPULAR ANIME",
                                headline = "Stream Simulcasts",
                                subtitle = "Watch now",
                                appName = "Crunchyroll",
                                developerName = "Crunchyroll",
                                artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/hero/1280x720sr.webp",
                                videoUrl = "https://video-ssl.itunes.apple.com/hero.m3u8"
                            ),
                            playApp = appHero
                        )
                    ),
                    events = listOf(
                        MatchedAppleEvent(
                            apple = AppleEditorialEventItem(
                                statusEyebrow = "HAPPENING NOW",
                                badge = "LIMITED TIME",
                                title = "Spring Sale",
                                subtitle = "Handmade gifts",
                                appName = "Etsy",
                                developerName = "Etsy, Inc.",
                                artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/etsy/1280x720sr.webp",
                                videoUrl = "https://video-ssl.itunes.apple.com/event.m3u8"
                            ),
                            playApp = appEvent
                        )
                    )
                ),
                heroes = listOf(
                    AppsEditorialHero(
                        app = appHero,
                        eyebrow = "POPULAR ANIME",
                        headline = "Stream Simulcasts",
                        subtitle = "Watch now",
                        artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/hero/1280x720sr.webp",
                        isAppleEditorial = true,
                        videoUrl = "https://video-ssl.itunes.apple.com/hero.m3u8"
                    )
                ),
                whatsHappeningEvents = listOf(
                    AppsEventCard(
                        app = appEvent,
                        eyebrow = "HAPPENING NOW",
                        badge = "LIMITED TIME",
                        title = "Spring Sale",
                        artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/etsy/1280x720sr.webp",
                        isAppleEditorial = true,
                        subtitle = "Handmade gifts",
                        videoUrl = "https://video-ssl.itunes.apple.com/event.m3u8"
                    )
                ),
                eventsYouMightLike = emptyList(),
                mediaSchemaVersion = AppsEditorialDiskStore.CURRENT_MEDIA_SCHEMA_VERSION
            )

            store.save(v2Snapshot)
            val loadedV2 = store.load()
            assertNotNull(loadedV2)
            assertEquals(2, loadedV2!!.mediaSchemaVersion)
            assertEquals("https://video-ssl.itunes.apple.com/hero.m3u8", loadedV2.heroes.first().videoUrl)
            assertEquals("Handmade gifts", loadedV2.whatsHappeningEvents.first().subtitle)
            assertEquals("https://video-ssl.itunes.apple.com/event.m3u8", loadedV2.whatsHappeningEvents.first().videoUrl)
            assertEquals("https://video-ssl.itunes.apple.com/hero.m3u8", loadedV2.matchedEditorial.heroes.first().apple.videoUrl)
            assertEquals("https://video-ssl.itunes.apple.com/event.m3u8", loadedV2.matchedEditorial.events.first().apple.videoUrl)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
