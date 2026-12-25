package com.ios27.appstore.ui.screens

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.cleanDisplayName
import com.ios27.appstore.data.model.isNonGameAppEligible
import com.ios27.appstore.data.remote.apple.AppleEditorialEventItem
import com.ios27.appstore.data.remote.apple.AppleEditorialHeroItem
import com.ios27.appstore.data.remote.apple.MatchedAppleEditorial
import com.ios27.appstore.data.remote.apple.MatchedAppleEvent
import com.ios27.appstore.data.remote.apple.MatchedAppleHero
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsCuratorTest {

    private fun app(
        pkg: String,
        name: String,
        category: String = "PRODUCTIVITY",
        rating: Float = 4.6f,
        ratingCount: Long = 150_000L,
        downloadCount: Long = 5_000_000L,
        isFree: Boolean = true,
        price: String? = null,
        summary: String = "Clean $name productivity workflow",
        changelog: String = "",
        fg: String? = "https://play-lh.googleusercontent.com/fg_$pkg=w1024-h500-rw",
        screenshots: List<String> = listOf(
            "https://play-lh.googleusercontent.com/sc1_$pkg=w720-rw",
            "https://play-lh.googleusercontent.com/sc2_$pkg=w720-rw",
            "https://play-lh.googleusercontent.com/sc3_$pkg=w720-rw"
        )
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = "Dev $pkg",
        iconUrl = "https://play-lh.googleusercontent.com/ic_$pkg=s256-rw",
        featureGraphicUrl = fg,
        featuredImageUrl = fg,
        screenshots = screenshots,
        summary = summary,
        changelog = changelog,
        category = category,
        rating = rating,
        ratingCount = ratingCount,
        downloadCount = downloadCount,
        hasRealRatings = true,
        source = "play",
        isFree = isFree,
        formattedPrice = price
    )

    private fun appleHero(
        playApp: AppInfo,
        eyebrow: String = "APP OF THE DAY",
        headline: String = "Create Effortlessly With ${cleanDisplayName(playApp.name)}",
        subtitle: String = "Apple editorial spotlight",
        artworkUrl: String = "https://is1-ssl.mzstatic.com/image/thumb/PurpleHero/${playApp.packageName}/1280x720sr.webp",
        bgArgb: Long? = 0xFF1A2B3CL
    ) = MatchedAppleHero(
        apple = AppleEditorialHeroItem(
            eyebrow = eyebrow,
            headline = headline,
            subtitle = subtitle,
            appName = cleanDisplayName(playApp.name),
            developerName = playApp.developer,
            iosBundleId = "com.apple.${playApp.packageName}",
            artworkUrl = artworkUrl,
            artworkBgColorArgb = bgArgb
        ),
        playApp = playApp
    )

    private fun appleEvent(
        playApp: AppInfo,
        statusEyebrow: String = "HAPPENING NOW",
        badge: String = "LIVE EVENT",
        title: String = "Spring Highlights",
        artworkUrl: String = "https://is1-ssl.mzstatic.com/image/thumb/PurpleEvent/${playApp.packageName}/1280x720sr.webp",
        bgArgb: Long? = 0xFF202A44L
    ) = MatchedAppleEvent(
        apple = AppleEditorialEventItem(
            statusEyebrow = statusEyebrow,
            badge = badge,
            title = title,
            subtitle = "Special seasonal update",
            appName = cleanDisplayName(playApp.name),
            developerName = playApp.developer,
            iosBundleId = "com.apple.${playApp.packageName}",
            artworkUrl = artworkUrl,
            artworkBgColorArgb = bgArgb
        ),
        playApp = playApp
    )

    @Test
    fun nonGameGate_strictlyExcludesAllGameCategoriesAndCashGrabSpam() {
        assertFalse(isNonGameAppEligible(app("com.game.act", "Hero Shooter", category = "GAME_ACTION")))
        assertFalse(isNonGameAppEligible(app("com.game.puz", "Puzzle Blast", category = "GAME_PUZZLE")))
        assertFalse(isNonGameAppEligible(app("com.game.cas", "Arcade Run", category = "ARCADE")))
        assertFalse(isNonGameAppEligible(app("com.spam.mod", "Mod Menu VIP", category = "TOOLS")))
        assertFalse(isNonGameAppEligible(app("com.low.app", "Broken App", category = "TOOLS", rating = 2.4f)))
        assertFalse(isNonGameAppEligible(app("com.yoho.room", "YoHo: Voice Chat Room", category = "SOCIAL")))
        assertFalse(isNonGameAppEligible(app("com.mico.live", "MICO: Live Streaming Chat", category = "SOCIAL")))
        assertFalse(isNonGameAppEligible(app("com.ahealth.pay", "AHEALTH: Get Healthy Get Paid", category = "HEALTH_AND_FITNESS")))
        assertFalse(isNonGameAppEligible(app("com.coin.scan", "CoinScope: AI Identifier", category = "TOOLS")))
        assertTrue(isNonGameAppEligible(app("com.openai.chatgpt", "ChatGPT", category = "PRODUCTIVITY")))
        assertTrue(isNonGameAppEligible(app("com.spotify.music", "Spotify", category = "MUSIC_AND_AUDIO")))
    }

    @Test
    fun cleanDisplayName_stripsSeoSubtitlesCleanly() {
        assertEquals("Todoist", cleanDisplayName("Todoist: To Do List & Calendar"))
        assertEquals("Duolingo", cleanDisplayName("Duolingo: Learn Languages"))
        assertEquals("DeepSeek", cleanDisplayName("DeepSeek - AI Assistant"))
        assertEquals("Spotify", cleanDisplayName("Spotify: Music and Podcasts"))
        assertEquals("Google Gemini", cleanDisplayName("Google Gemini"))
    }

    @Test
    fun editorsChoiceFilter_rejectsSpamYearsCleanersBoostersAndAntivirus() {
        val spamApps = listOf(
            app("com.bad.pdf", "PDF Reader Pro 2026", category = "PRODUCTIVITY"),
            app("com.bad.scan", "Doc Scanner 2025", category = "BUSINESS"),
            app("com.bad.pdfreader", "Fast PDF Reader", category = "PRODUCTIVITY"),
            app("com.bad.clean", "Super Phone Cleaner", category = "TOOLS"),
            app("com.bad.boost", "Turbo Booster", category = "TOOLS"),
            app("com.bad.earn", "Cash App Earn Money", category = "FINANCE"),
            app("com.bad.junk", "Junk Clean Utility", category = "TOOLS"),
            app("com.bad.ram", "Ultra RAM Boost", category = "TOOLS"),
            app("com.bad.bat", "Battery Saver Plus", category = "TOOLS"),
            app("com.bad.av", "Mobile Antivirus Shield", category = "TOOLS"),
            app("com.bad.summary", "Useful Utility", category = "TOOLS", summary = "Best phone cleaner for 2026"),
            app("com.bad.pkg2026", "Smart Office", category = "PRODUCTIVITY") // "2026" in package name
        )
        spamApps.forEach { bad ->
            assertFalse("Expected spam rejection for ${bad.name} (${bad.packageName})", AppsCurator.isEditorsChoiceCleanApp(bad))
        }

        val cleanApps = (1..10).map { i ->
            app("com.clean.ec$i", "Clean Studio $i", category = "PRODUCTIVITY")
        }
        cleanApps.forEach { good ->
            assertTrue("Expected clean acceptance for ${good.name}", AppsCurator.isEditorsChoiceCleanApp(good))
        }

        val state = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(
                essential = cleanApps,
                editorsChoice = spamApps + cleanApps.take(6)
            ),
            w2 = AppsWave2Pools(),
            localCatalog = spamApps + cleanApps,
            enrichedMap = emptyMap(),
            daySeed = 1L,
            isRefreshing = false
        )

        val spamPkgs = spamApps.map { it.packageName }.toSet()
        assertTrue(
            "Editors' Choice must never contain spam apps",
            state.editorsChoiceApps.none { it.packageName in spamPkgs }
        )
        assertTrue(state.editorsChoiceApps.size >= 6)
    }

    @Test
    fun curator_hybridAppleAndPlayPriority_preservesAppleEditorialAndDedupesAllShelves() {
        val categories = listOf(
            "PRODUCTIVITY", "PHOTOGRAPHY", "MUSIC_AND_AUDIO", "EDUCATION",
            "MEDICAL", "FINANCE", "HEALTH_AND_FITNESS", "SOCIAL", "ENTERTAINMENT", "TOOLS"
        )
        val pool = (1..80).map { i ->
            app(
                pkg = "com.example.app$i",
                name = "App $i",
                category = categories[i % categories.size],
                isFree = i % 9 != 0,
                price = if (i % 9 == 0) "$4.99" else null
            )
        }

        val appleHeroes = listOf(
            appleHero(pool[0], eyebrow = "WHAT WE'RE LOVING", headline = "Adobe Lightroom Edits", bgArgb = 0xFF112233L),
            appleHero(pool[1], eyebrow = "NOW AVAILABLE", headline = "Notion AI Workspace", bgArgb = 0xFF223344L),
            appleHero(pool[2], eyebrow = "EDITORS' PICK", headline = "Spotify Lossless Mix", bgArgb = 0xFF334455L),
            appleHero(pool[3], eyebrow = "FEATURED", headline = "Duolingo Speaking Coach", bgArgb = 0xFF445566L),
            appleHero(pool[4], eyebrow = "APP SPOTLIGHT", headline = "Canva Magic Studio", bgArgb = 0xFF556677L)
        )
        val appleEvents = listOf(
            appleEvent(pool[5], statusEyebrow = "NOW AVAILABLE", badge = "NEW SEASON", title = "Spring Film Challenge"),
            appleEvent(pool[6], statusEyebrow = "HAPPENING NOW", badge = "LIVE EVENT", title = "Live Audio Session"),
            appleEvent(pool[7], statusEyebrow = "HAPPENING NOW", badge = "MAJOR UPDATE", title = "Smart Focus Timer"),
            appleEvent(pool[8], statusEyebrow = "NOW AVAILABLE", badge = "SPECIAL EVENT", title = "Creator Kit Drop"),
            appleEvent(pool[9], statusEyebrow = "HAPPENING NOW", badge = "CHALLENGE", title = "10K Run Streak"),
            appleEvent(pool[10], statusEyebrow = "NOW AVAILABLE", badge = "PREMIERE", title = "Evening Jazz Radio"),
            appleEvent(pool[11], statusEyebrow = "HAPPENING NOW", badge = "LIVE EVENT", title = "Design Jam 2025"),
            appleEvent(pool[12], statusEyebrow = "NOW AVAILABLE", badge = "MAJOR UPDATE", title = "AI Note Summary")
        )

        val state = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(
                essential = pool.subList(0, 22),
                topFree = pool.subList(0, 30),
                missed = pool.subList(20, 38),
                latestFinds = pool.subList(0, 26),
                editorsChoice = pool.subList(15, 32),
                homeStream = pool.subList(0, 45)
            ),
            w2 = AppsWave2Pools(
                freshlyUpdated = pool.subList(35, 55),
                popular = pool.subList(0, 28),
                aiApps = pool.subList(0, 20),
                popCulture = pool.subList(45, 62),
                betterDay = pool.subList(55, 72),
                fitness = pool.subList(62, 80)
            ),
            localCatalog = pool,
            enrichedMap = emptyMap(),
            verifiedLandscapePhotoMap = emptyMap(),
            appleEditorial = MatchedAppleEditorial(heroes = appleHeroes, events = appleEvents),
            daySeed = 10L,
            isRefreshing = false
        )

        assertEquals(5, state.heroes.size)
        assertTrue(state.heroes.all { it.isAppleEditorial })
        assertEquals("WHAT WE'RE LOVING", state.heroes[0].eyebrow)
        assertEquals("Adobe Lightroom Edits", state.heroes[0].headline)
        assertEquals(0xFF112233L, state.heroes[0].artworkBgColorArgb)
        assertTrue(state.heroes.all { !it.artworkUrl.isNullOrBlank() })

        // What's Happening Now prioritizes "HAPPENING NOW" Apple events first
        assertEquals(4, state.whatsHappeningEvents.size)
        assertTrue(state.whatsHappeningEvents.all { it.isAppleEditorial })
        assertTrue(state.whatsHappeningEvents.all { it.eyebrow == "HAPPENING NOW" })

        assertEquals(4, state.eventsYouMightLike.size)
        assertTrue(state.eventsYouMightLike.all { it.isAppleEditorial })

        val heroPkgs = state.heroes.map { it.app.packageName }.toSet()
        val ev1Pkgs = state.whatsHappeningEvents.map { it.app.packageName }.toSet()
        val ev2Pkgs = state.eventsYouMightLike.map { it.app.packageName }.toSet()
        assertTrue(heroPkgs.intersect(ev1Pkgs).isEmpty())
        assertTrue(heroPkgs.intersect(ev2Pkgs).isEmpty())
        assertTrue(ev1Pkgs.intersect(ev2Pkgs).isEmpty())

        // Strict Cross-Section Dedup: Hero + Events excluded from Essential, Latest Finds, and Popular
        val featuredEditorialPkgs = heroPkgs + ev1Pkgs + ev2Pkgs
        assertTrue(
            "Essential Apps must exclude all Hero & Event packages",
            state.essentialApps.none { it.packageName in featuredEditorialPkgs }
        )
        assertTrue(
            "Latest Finds must exclude all Hero & Event packages",
            state.latestFindsApps.none { it.packageName in featuredEditorialPkgs }
        )
        assertTrue(
            "Popular Apps must exclude all Hero & Event packages",
            state.popularApps.none { it.packageName in featuredEditorialPkgs }
        )
        // Top Free and AI Apps exclude Hero packages
        assertTrue(state.topFreeApps.none { it.packageName in heroPkgs })
        assertTrue(state.aiApps.none { it.packageName in heroPkgs })

        // Adjacent 3-row shelves share ZERO packages
        val adjacentPairs = listOf(
            state.essentialApps to state.topFreeApps,
            state.topFreeApps to state.missedApps,
            state.missedApps to state.latestFindsApps,
            state.latestFindsApps to state.editorsChoiceApps,
            state.editorsChoiceApps to state.freshlyUpdatedApps,
            state.freshlyUpdatedApps to state.popularApps,
            state.popularApps to state.aiApps,
            state.aiApps to state.popCultureApps,
            state.popCultureApps to state.betterDayApps,
            state.betterDayApps to state.fitnessApps
        )
        for ((a, b) in adjacentPairs) {
            val aPkgs = a.map { it.packageName }.toSet()
            val overlap = b.filter { it.packageName in aPkgs }
            assertTrue("Adjacent shelves must not overlap: ${overlap.map { it.packageName }}", overlap.isEmpty())
        }
    }

    @Test
    fun curator_offlineAndPartialAppleFallback_fillsCleanlyWithLandscapeOrNullAndZeroTiltedCollage() {
        val categories = listOf(
            "PRODUCTIVITY", "PHOTOGRAPHY", "MUSIC_AND_AUDIO", "EDUCATION",
            "MEDICAL", "FINANCE", "HEALTH_AND_FITNESS", "SOCIAL", "ENTERTAINMENT", "TOOLS"
        )
        val xApp = app(
            pkg = "com.twitter.android",
            name = "X",
            category = "NEWS_AND_MAGAZINES",
            rating = 4.8f,
            ratingCount = 20_000_000L,
            downloadCount = 1_000_000_000L,
            summary = "What's happening in the world right now with live commentary and news.",
            changelog = "Version 10.50: Bug fixes and general performance improvements"
        )
        val snapseed = app(
            pkg = "com.niksoftware.snapseed",
            name = "Snapseed",
            category = "PHOTOGRAPHY",
            rating = 4.7f,
            ratingCount = 15_000_000L,
            downloadCount = 500_000_000L,
            summary = "Complete photo editor developed by Google.",
            changelog = "Minor stability improvements"
        )
        val extras = (1..36).map { i ->
            app(
                pkg = "com.example.off$i",
                name = "Offline App $i",
                category = categories[i % categories.size],
                ratingCount = 80_000L,
                downloadCount = 500_000L,
                summary = "Random messy summary that falls back cleanly for app $i",
                changelog = "Fresh speed upgrades across every tool"
            )
        }

        // Case 1: Pure offline fallback (no Apple editorial items)
        val offlineState = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(
                essential = listOf(xApp, snapseed) + extras,
                topFree = extras,
                missed = extras.reversed(),
                latestFinds = extras.drop(5),
                editorsChoice = listOf(xApp, snapseed) + extras.take(8)
            ),
            w2 = AppsWave2Pools(popular = extras.drop(10), aiApps = extras.drop(15)),
            localCatalog = emptyList(),
            enrichedMap = emptyMap(),
            verifiedLandscapePhotoMap = mapOf(
                "com.niksoftware.snapseed" to "https://play-lh.googleusercontent.com/clean_land_snapseed=w1280-rw"
            ),
            appleEditorial = MatchedAppleEditorial(),
            daySeed = 0L,
            isRefreshing = false,
            allowLocalCatalogFallback = true
        )

        // Offline fallback bans artwork-less plain-color hero boxes: only Snapseed (with verified landscape URL) appears.
        assertEquals(1, offlineState.heroes.size)
        assertTrue(offlineState.heroes.all { !it.artworkUrl.isNullOrBlank() })
        assertEquals(4, offlineState.whatsHappeningEvents.size)
        assertEquals(4, offlineState.eventsYouMightLike.size)
        assertTrue(offlineState.heroes.none { it.isAppleEditorial })
        assertTrue(offlineState.whatsHappeningEvents.none { it.isAppleEditorial })
        assertTrue(offlineState.eventsYouMightLike.none { it.isAppleEditorial })

        val snapseedHero = offlineState.heroes.firstOrNull { it.app.packageName == "com.niksoftware.snapseed" }
        assertTrue("Snapseed should appear in offline hero carousel", snapseedHero != null)
        assertEquals(
            "https://play-lh.googleusercontent.com/clean_land_snapseed=w1280-rw",
            snapseedHero!!.artworkUrl
        )
        assertEquals(
            "Apps without verified landscape artwork must never render plain-color hero boxes",
            null,
            offlineState.heroes.firstOrNull { it.app.packageName == "com.twitter.android" }
        )

        val offlineFeatured = (offlineState.heroes.map { it.app.packageName } +
            offlineState.whatsHappeningEvents.map { it.app.packageName } +
            offlineState.eventsYouMightLike.map { it.app.packageName }).toSet()
        assertEquals(9, offlineFeatured.size)
        assertTrue(offlineState.essentialApps.none { it.packageName in offlineFeatured })
        assertTrue(offlineState.latestFindsApps.none { it.packageName in offlineFeatured })
        assertTrue(offlineState.popularApps.none { it.packageName in offlineFeatured })

        // Case 1b: Completely empty verified artwork map + empty Apple editorial -> empty heroes (triggers shimmer skeleton, zero empty boxes)
        val noArtState = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(essential = listOf(xApp, snapseed) + extras),
            w2 = AppsWave2Pools(),
            localCatalog = emptyList(),
            enrichedMap = emptyMap(),
            verifiedLandscapePhotoMap = emptyMap(),
            appleEditorial = MatchedAppleEditorial(),
            daySeed = 0L,
            isRefreshing = false,
            allowLocalCatalogFallback = true
        )
        assertTrue("Hero carousel must stay empty until real artwork arrives", noArtState.heroes.isEmpty())

        // Case 2: Partial Apple (1 valid + 1 ineligible game hero; 1 Apple event colliding with hero + 1 valid Apple event)
        val invalidGame = app("com.game.invalid", "Action Blast", category = "GAME_ACTION")
        val partialState = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(
                essential = listOf(xApp, snapseed) + extras,
                topFree = extras,
                editorsChoice = listOf(xApp, snapseed) + extras.take(8)
            ),
            w2 = AppsWave2Pools(popular = extras.drop(10), aiApps = extras.drop(15)),
            localCatalog = emptyList(),
            enrichedMap = emptyMap(),
            verifiedLandscapePhotoMap = mapOf(
                "com.niksoftware.snapseed" to "https://play-lh.googleusercontent.com/clean_land_snapseed=w1280-rw"
            ),
            appleEditorial = MatchedAppleEditorial(
                heroes = listOf(
                    appleHero(xApp, eyebrow = "APP OF THE DAY", headline = "Follow World News Live"),
                    appleHero(invalidGame, eyebrow = "GAME", headline = "Should Be Skipped")
                ),
                events = listOf(
                    appleEvent(xApp, statusEyebrow = "HAPPENING NOW", title = "Collides With Hero"),
                    appleEvent(snapseed, statusEyebrow = "HAPPENING NOW", title = "Film Presets Live")
                )
            ),
            daySeed = 0L,
            isRefreshing = false
        )

        assertEquals(1, partialState.heroes.size)
        assertEquals("com.twitter.android", partialState.heroes[0].app.packageName)
        assertTrue(partialState.heroes[0].isAppleEditorial)
        assertEquals(1, partialState.heroes.count { it.isAppleEditorial })
        assertTrue(partialState.heroes.none { it.app.packageName == "com.game.invalid" })

        // Online partial Apple fallback bans artwork-less blue event cards: only Snapseed appears.
        assertEquals(1, partialState.whatsHappeningEvents.size)
        assertTrue(partialState.whatsHappeningEvents.all { !it.artworkUrl.isNullOrBlank() })
        assertEquals("com.niksoftware.snapseed", partialState.whatsHappeningEvents[0].app.packageName)
        assertTrue(partialState.whatsHappeningEvents[0].isAppleEditorial)
        assertTrue(partialState.whatsHappeningEvents.none { it.app.packageName == "com.twitter.android" })
    }

    @Test
    fun curator_rotateAppleEditorialPool_promotesUnshownHeroesAndEventsOnRefresh() {
        val pool = (1..28).map { i -> app("com.rot.app$i", "Rotate App $i", category = "PRODUCTIVITY") }
        val heroes = pool.take(12).map { appleHero(it) }
        val events = pool.drop(12).mapIndexed { idx, appItem ->
            appleEvent(
                playApp = appItem,
                statusEyebrow = if (idx % 2 == 0) "HAPPENING NOW" else "NOW AVAILABLE",
                title = "Event ${appItem.name}"
            )
        }
        val matchedPool = MatchedAppleEditorial(heroes = heroes, events = events)

        val firstPass = AppsCurator.rotateAppleEditorialPool(
            pool = matchedPool,
            daySeed = 100L,
            forceRotateUnshown = false,
            previousShownHeroPkgs = emptyList(),
            previousShownEventPkgs = emptyList()
        )
        val first5Heroes = firstPass.rotatedEditorial.heroes.take(5).map { it.playApp.packageName }.toSet()
        val first4Events = firstPass.rotatedEditorial.events.take(4).map { it.playApp.packageName }.toSet()

        val refreshPass = AppsCurator.rotateAppleEditorialPool(
            pool = matchedPool,
            daySeed = 100L,
            forceRotateUnshown = true,
            previousShownHeroPkgs = firstPass.nextShownHeroPkgs,
            previousShownEventPkgs = firstPass.nextShownEventPkgs
        )
        val next5Heroes = refreshPass.rotatedEditorial.heroes.take(5).map { it.playApp.packageName }.toSet()
        val next4Events = refreshPass.rotatedEditorial.events.take(4).map { it.playApp.packageName }.toSet()

        assertEquals(5, first5Heroes.size)
        assertEquals(5, next5Heroes.size)
        assertTrue("Pull-to-refresh must rotate to 5 new hero cards: first=$first5Heroes next=$next5Heroes", first5Heroes.intersect(next5Heroes).isEmpty())
        assertTrue("Pull-to-refresh must rotate to fresh event cards: first=$first4Events next=$next4Events", first4Events.intersect(next4Events).isEmpty())
    }

    @Test
    fun curator_gracefulBackfill_onlyTriggersWhenRemainingPoolBelowMinCount() {
        val tinyPool = (1..12).map { i ->
            app("com.tiny.app$i", "Tiny App $i", category = "PRODUCTIVITY")
        }
        val state = AppsCurator.curateUiState(
            w1 = AppsWave1Pools(essential = tinyPool, topFree = tinyPool),
            w2 = AppsWave2Pools(),
            localCatalog = tinyPool,
            enrichedMap = emptyMap(),
            appleEditorial = MatchedAppleEditorial(
                heroes = tinyPool.take(5).map { appleHero(it) },
                events = tinyPool.subList(5, 9).map { appleEvent(it) }
            ),
            daySeed = 0L,
            isRefreshing = false
        )

        // Only 3 non-featured apps remain (< minCount 9), so Essential gracefully backfills to 9
        assertEquals(9, state.essentialApps.size)
    }
}
