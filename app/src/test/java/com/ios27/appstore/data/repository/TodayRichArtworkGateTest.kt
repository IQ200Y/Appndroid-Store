package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.apple.AppleTodayCardItem
import com.ios27.appstore.data.remote.apple.AppleTodayCollectionStory
import com.ios27.appstore.data.remote.apple.AppleTodayGenreKind
import com.ios27.appstore.data.remote.apple.AppleTodayStoryLockup
import com.ios27.appstore.data.remote.apple.MatchedTodayCard
import com.ios27.appstore.data.remote.apple.MatchedTodayCollectionStory
import com.ios27.appstore.data.remote.apple.MatchedTodayEditorial
import com.ios27.appstore.data.remote.apple.TodayCrossMatchResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayRichArtworkGateTest {

    private fun sampleApp(
        pkg: String,
        name: String,
        category: String = "PRODUCTIVITY",
        iconUrl: String? = "https://play-lh.googleusercontent.com/icon_$pkg",
        featureGraphicUrl: String? = null,
        chartRank: Int = 1
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = "Dev $name",
        iconUrl = iconUrl,
        featureGraphicUrl = featureGraphicUrl,
        category = category,
        rating = 4.7f,
        ratingCount = 200_000L,
        downloadCount = 5_000_000L,
        chartRank = chartRank,
        hasRealRatings = true,
        source = "play"
    )

    @Test
    fun curate_alwaysOmitsIconOnlyCompactSpotlightCard() {
        val nordVpn = sampleApp(pkg = "com.nordvpn.android", name = "NordVPN", chartRank = 1)
        val hpApp = sampleApp(
            pkg = "com.hp.printercontrol",
            name = "HP Smart",
            featureGraphicUrl = "https://play-lh.googleusercontent.com/hp_banner",
            chartRank = 2
        )

        val result = TodayFeedCurator.curate(
            playPools = TodayPlayPools(popularApps = listOf(nordVpn, hpApp)),
            localCatalog = emptyList(),
            matchedPool = MatchedTodayEditorial(),
            playArtworkMap = mapOf("com.hp.printercontrol" to "https://play-lh.googleusercontent.com/hp_shot"),
            rotationState = TodayRotationState(),
            crossTabLeadExcludes = emptySet(),
            currentLeadPkg = null,
            currentLeadIsApple = false,
            currentSpotlightPkg = "com.nordvpn.android",
            shouldRotate = false,
            todayDate = "2026-12-02",
            daySeed = 20789L,
            updatesCount = 0
        )

        assertNull(result.snapshot.compactSpotlightCard)
    }

    @Test
    fun curate_keepsOnlyCleanCuratedAppleArtworkWithoutPaddingWithPlayScreenshots() {
        val appleGame = sampleApp(pkg = "com.nianticlabs.pokemongo", name = "Pokémon GO", category = "GAME_ADVENTURE")
        val appleApp = sampleApp(pkg = "com.duolingo", name = "Duolingo")
        val playFallback = sampleApp(
            pkg = "com.hp.printercontrol",
            name = "HP Smart",
            featureGraphicUrl = "https://play-lh.googleusercontent.com/hp_marketing_banner"
        )

        val matched = MatchedTodayEditorial(
            cards = listOf(
                MatchedTodayCard(
                    apple = AppleTodayCardItem(
                        statusLabel = "HAPPENING NOW",
                        eyebrow = "GAME SPOTLIGHT",
                        headline = "Pokémon GO x Duolingo",
                        subtitle = "Special crossover",
                        appName = "Pokémon GO",
                        developerName = "Niantic",
                        artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/pogo.webp",
                        isEvent = true,
                        isGameHint = true
                    ),
                    playApp = appleGame
                ),
                MatchedTodayCard(
                    apple = AppleTodayCardItem(
                        statusLabel = "FEATURED",
                        eyebrow = "APP SPOTLIGHT",
                        headline = "Learn Together",
                        subtitle = "Language lessons",
                        appName = "Duolingo",
                        developerName = "Duolingo",
                        artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/duo.webp"
                    ),
                    playApp = appleApp
                )
            )
        )

        val result = TodayFeedCurator.curate(
            playPools = TodayPlayPools(popularApps = listOf(playFallback)),
            localCatalog = emptyList(),
            matchedPool = matched,
            playArtworkMap = mapOf("com.hp.printercontrol" to "https://play-lh.googleusercontent.com/hp_marketing_banner"),
            rotationState = TodayRotationState(),
            crossTabLeadExcludes = emptySet(),
            currentLeadPkg = null,
            currentLeadIsApple = false,
            currentSpotlightPkg = null,
            shouldRotate = true,
            todayDate = "2026-12-02",
            daySeed = 20789L,
            updatesCount = 0
        )

        assertNull(result.snapshot.compactSpotlightCard)
        val visibleEvents = result.snapshot.todaysTopEvents
        assertTrue(visibleEvents.isNotEmpty())
        assertTrue(visibleEvents.all { it.isAppleEditorial })
        assertTrue(visibleEvents.none { it.app.packageName == "com.hp.printercontrol" })
    }

    @Test
    fun isVerifiedTodayCandidate_rejectsIosExclusivesAndGuideWikiCompanionApps() {
        val fakeNoMansSky = sampleApp(
            pkg = "com.example.nomanssky",
            name = "No Man's Sky",
            category = "GAME_ADVENTURE"
        )
        assertFalse(
            TodayCrossMatchResolver.isVerifiedTodayCandidate(
                appleTitle = "No Man's Sky",
                appleDeveloper = "Hello Games",
                iosBundleId = "com.hellogames.nomanssky",
                isGameHint = true,
                genreKind = AppleTodayGenreKind.GAME,
                candidate = fakeNoMansSky
            )
        )
        assertFalse(
            TodayCrossMatchResolver.isVerifiedTodayCandidate(
                appleTitle = "Death Stranding Director's Cut",
                appleDeveloper = "505 Games",
                iosBundleId = "",
                isGameHint = true,
                genreKind = AppleTodayGenreKind.GAME,
                candidate = sampleApp("com.fake.ds", "Death Stranding", "GAME_ACTION")
            )
        )
        assertFalse(
            TodayCrossMatchResolver.isVerifiedTodayCandidate(
                appleTitle = "Sneaky Sasquatch",
                appleDeveloper = "RAC7",
                iosBundleId = "",
                isGameHint = true,
                genreKind = AppleTodayGenreKind.GAME,
                candidate = sampleApp("com.guide.sasquatch", "Guide for Sneaky Sasquatch", "GAME_ADVENTURE")
            )
        )
        assertFalse(
            TodayCrossMatchResolver.isVerifiedTodayCandidate(
                appleTitle = "Genshin Impact",
                appleDeveloper = "COGNOSPHERE",
                iosBundleId = "",
                isGameHint = true,
                genreKind = AppleTodayGenreKind.GAME,
                candidate = sampleApp("com.wiki.genshin", "Genshin Impact Wiki & Companion", "GAME_ROLE_PLAYING")
            )
        )

        val minecraft = sampleApp(
            pkg = "com.mojang.minecraftpe",
            name = "Minecraft",
            category = "GAME_ARCADE"
        )
        assertTrue(
            TodayCrossMatchResolver.isVerifiedTodayCandidate(
                appleTitle = "Minecraft",
                appleDeveloper = "Mojang",
                iosBundleId = "com.mojang.minecraftpe",
                isGameHint = true,
                genreKind = AppleTodayGenreKind.GAME,
                candidate = minecraft
            )
        )
    }

    @Test
    fun curate_omitsCollectionStoryWhenLeadSubjectIsUnverifiedIosExclusive() {
        val genshin = sampleApp(
            pkg = "com.miHoYo.GenshinImpact",
            name = "Genshin Impact",
            category = "GAME_ROLE_PLAYING",
            featureGraphicUrl = "https://play-lh.googleusercontent.com/genshin_fg"
        )
        val minecraft = sampleApp(
            pkg = "com.mojang.minecraftpe",
            name = "Minecraft",
            category = "GAME_ARCADE"
        )

        // Lead game ("No Man's Sky") is NOT verified on Google Play even though other lockups are.
        val storyWithUnverifiedLead = MatchedTodayCollectionStory(
            story = AppleTodayCollectionStory(
                eyebrow = "OUR FAVORITES",
                headline = "Our Favorite Open-World Games",
                subtitle = "Explore vast sci-fi and fantasy worlds.",
                artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/no_mans_sky_hero.webp",
                lockups = listOf(
                    AppleTodayStoryLockup("No Man's Sky", "Hello Games", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME),
                    AppleTodayStoryLockup("Genshin Impact", "COGNOSPHERE", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME),
                    AppleTodayStoryLockup("Minecraft", "Mojang", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME)
                ),
                isLockupListOverlay = true
            ),
            matchedApps = listOf(genshin, minecraft)
        )

        val lockupLessStory = MatchedTodayCollectionStory(
            story = AppleTodayCollectionStory(
                eyebrow = "FROM THE EDITORS",
                headline = "No Man's Sky Worlds",
                subtitle = "No lockups attached",
                artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/nms2.webp",
                lockups = emptyList(),
                isLockupListOverlay = false
            ),
            matchedApps = emptyList()
        )

        val result = TodayFeedCurator.curate(
            playPools = TodayPlayPools(dreamBigApps = listOf(genshin, minecraft)),
            localCatalog = emptyList(),
            matchedPool = MatchedTodayEditorial(
                cards = emptyList(),
                collectionStories = listOf(storyWithUnverifiedLead, lockupLessStory)
            ),
            playArtworkMap = mapOf("com.miHoYo.GenshinImpact" to "https://play-lh.googleusercontent.com/genshin_fg"),
            rotationState = TodayRotationState(),
            crossTabLeadExcludes = emptySet(),
            currentLeadPkg = null,
            currentLeadIsApple = false,
            currentSpotlightPkg = null,
            shouldRotate = false,
            todayDate = "2026-12-02",
            daySeed = 20789L,
            updatesCount = 0
        )

        assertNull(result.snapshot.dreamBigStoryCard)
        assertTrue(result.snapshot.matchedEditorial.collectionStories.isEmpty())
    }

    @Test
    fun curate_keepsCollectionStoryWhenLeadAndMultipleAppsVerifyOnGooglePlay() {
        val minecraft = sampleApp(pkg = "com.mojang.minecraftpe", name = "Minecraft", category = "GAME_ARCADE")
        val roblox = sampleApp(pkg = "com.roblox.client", name = "Roblox", category = "GAME_ADVENTURE")

        val verifiedStory = MatchedTodayCollectionStory(
            story = AppleTodayCollectionStory(
                eyebrow = "OUR FAVORITES",
                headline = "Build Your Own World",
                subtitle = "Minecraft, Roblox",
                artworkUrl = "https://is1-ssl.mzstatic.com/image/thumb/sandbox_worlds.webp",
                lockups = listOf(
                    AppleTodayStoryLockup("Minecraft", "Mojang", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME),
                    AppleTodayStoryLockup("No Man's Sky", "Hello Games", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME),
                    AppleTodayStoryLockup("Roblox", "Roblox Corporation", isGameHint = true, explicitGenreKind = AppleTodayGenreKind.GAME)
                ),
                isLockupListOverlay = true
            ),
            matchedApps = listOf(
                minecraft,
                sampleApp("com.guide.nomanssky", "Guide for No Man's Sky", "GAME_ADVENTURE"),
                roblox
            )
        )

        val result = TodayFeedCurator.curate(
            playPools = TodayPlayPools(),
            localCatalog = emptyList(),
            matchedPool = MatchedTodayEditorial(collectionStories = listOf(verifiedStory)),
            playArtworkMap = emptyMap(),
            rotationState = TodayRotationState(),
            crossTabLeadExcludes = emptySet(),
            currentLeadPkg = null,
            currentLeadIsApple = false,
            currentSpotlightPkg = null,
            shouldRotate = false,
            todayDate = "2026-12-02",
            daySeed = 20789L,
            updatesCount = 0
        )

        val dreamBig = result.snapshot.dreamBigStoryCard
        assertNotNull(dreamBig)
        assertEquals("Build Your Own World", dreamBig?.headline)
        assertEquals(listOf("com.mojang.minecraftpe", "com.roblox.client"), dreamBig?.curatedApps?.map { it.packageName })
    }
}
