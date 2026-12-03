package com.ios27.appstore.ui.screens

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.canonicalFranchiseKey
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.toImmutableList
import com.ios27.appstore.data.model.upgradePlayImageUrl
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.settings.AppLanguageManager
import com.ios27.appstore.data.settings.RegionManager
import com.ios27.appstore.ui.components.ArtworkMediaMetrics
import com.ios27.appstore.ui.components.stackBlurPixels
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcadeOptimizationTest {

    private fun game(
        pkg: String,
        name: String,
        category: String = "GAME_ACTION",
        featureGraphic: String? = "https://play-lh.googleusercontent.com/fg_$pkg=w1024-h500-rw",
        icon: String = "https://play-lh.googleusercontent.com/ic_$pkg=s256-rw",
        screenshots: List<String> = emptyList(),
        rating: Float = 4.6f,
        ratingCount: Long = 200_000L,
        downloadCount: Long = 10_000_000L
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = "Studio $pkg",
        iconUrl = icon,
        featureGraphicUrl = featureGraphic,
        featuredImageUrl = featureGraphic,
        screenshots = screenshots,
        summary = "Action packed $name adventure",
        category = category,
        rating = rating,
        ratingCount = ratingCount,
        downloadCount = downloadCount,
        hasRealRatings = true,
        source = "play"
    )

    @Test
    fun stackBlurPixels_preservesSolidColorAndSmoothsStep() {
        val w = 16
        val h = 16
        val solidColor = 0xFF336699.toInt()
        val solid = IntArray(w * h) { solidColor }
        stackBlurPixels(solid, w, h, radius = 4)
        for (px in solid) {
            assertEquals("Solid field must stay exact color with clamped edges", solidColor, px)
        }

        // Sharp black/white vertical split should smoothly blend across midpoint
        val split = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        stackBlurPixels(split, w, h, radius = 3)
        val leftMid = (split[8 * w + (w / 2 - 1)] ushr 16) and 0xFF
        val rightMid = (split[8 * w + (w / 2)] ushr 16) and 0xFF
        assertTrue("Left midpoint should brighten from 0 ($leftMid)", leftMid in 30..200)
        assertTrue("Right midpoint should soften below 255 ($rightMid)", rightMid in 55..225)
    }

    @Test
    fun stackBlurPixels_handlesTinyInputsAndZeroRadiusSafely() {
        val single = intArrayOf(0xFF123456.toInt())
        stackBlurPixels(single, 1, 1, radius = 5)
        assertEquals(0xFF123456.toInt(), single[0])

        val pair = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        stackBlurPixels(pair, 2, 1, radius = 0)
        assertEquals(0xFF000000.toInt(), pair[0])
        assertEquals(0xFFFFFFFF.toInt(), pair[1])
    }

    @Test
    fun curator_enforcesCleanEditorialArt_diversityAndDeduplication() {
        val iconOnly = game(
            pkg = "com.icon.only",
            name = "Icon Only",
            category = "GAME_PUZZLE",
            featureGraphic = null
        )
        assertNull(
            ArcadeCurator.cleanEditorialUrl(iconOnly, emptyMap(), emptyMap())
        )
        assertFalse(
            ArcadeCurator.hasCleanEditorialArt(iconOnly, emptyMap(), emptyMap())
        )

        val sameAsIconFg = game(
            pkg = "com.same.fg",
            name = "Same Asset",
            category = "GAME_ACTION",
            featureGraphic = "https://play-lh.googleusercontent.com/ic_com.same.fg=w1280-rw",
            icon = "https://play-lh.googleusercontent.com/ic_com.same.fg=s256-rw"
        )
        assertFalse(
            "featureGraphicUrl matching icon asset must be rejected",
            ArcadeCurator.hasCleanEditorialArt(sameAsIconFg, emptyMap(), emptyMap())
        )

        val officialWithRejectedShots = game("com.promo.only", "Official Cover Game", "GAME_ACTION")
        assertEquals(
            "Official 16:9 featureGraphicUrl must take priority cleanly even when screenshots are rejected",
            "https://play-lh.googleusercontent.com/fg_com.promo.only=w1280-rw",
            ArcadeCurator.cleanEditorialUrl(
                officialWithRejectedShots,
                emptyMap(),
                mapOf(officialWithRejectedShots.packageName to emptyList())
            )
        )

        val unprobedScreenshotOnly = game(
            pkg = "com.unprobed.shots",
            name = "Portrait Gameplay",
            category = "GAME_CASUAL",
            featureGraphic = null,
            screenshots = listOf("https://play-lh.googleusercontent.com/ss_portrait=w720-rw")
        )
        assertNull(
            "Unprobed screenshots must never bypass orientation validation",
            ArcadeCurator.cleanEditorialUrl(unprobedScreenshotOnly, emptyMap(), emptyMap())
        )

        val actionHit = game("com.hit.action", "Action Hit", "GAME_ACTION")
        val racingHit = game("com.hit.racing", "Racing Hit", "GAME_RACING")
        val puzzleHit = game("com.hit.puzzle", "Puzzle Hit", "GAME_PUZZLE")
        val strategyHit = game("com.hit.strategy", "Strategy Hit", "GAME_STRATEGY")
        val rpgHit = game("com.hit.rpg", "RPG Hit", "GAME_ROLE_PLAYING")
        val adventureHit = game("com.hit.adv", "Adventure Hit", "GAME_ADVENTURE")
        val pool = listOf(actionHit, racingHit, puzzleHit, strategyHit, rpgHit, adventureHit, iconOnly, sameAsIconFg)

        val live = ArcadeCurator.buildLiveState(
            w1 = Wave1Pools(
                arcadeStream = pool,
                editorsPicks = pool,
                topArcade = pool,
                newFree = pool,
                classics = pool,
                action = listOf(actionHit),
                puzzle = listOf(puzzleHit),
                grossing = pool
            ),
            w2 = Wave2Pools(
                multiplayer = listOf(actionHit, racingHit),
                racing = listOf(racingHit),
                strategy = listOf(strategyHit),
                adventure = listOf(adventureHit)
            )
        )

        val curated = ArcadeCurator.curateUiState(
            liveState = live,
            localCatalog = pool,
            enrichedGamesMap = emptyMap(),
            verifiedEditorialMap = emptyMap(),
            verifiedLandscapeMap = emptyMap(),
            daySeed = 1L,
            isRefreshing = false
        )

        assertEquals(3, curated.heroBanners.size)
        assertTrue(curated.heroBanners.none { it.app.packageName == iconOnly.packageName })
        assertTrue(curated.heroBanners.none { it.app.packageName == sameAsIconFg.packageName })
        assertNotNull(curated.spotlightGame)
        assertNotNull(curated.gameOfTheDay)
        assertFalse(
            "Game of the Day must differ from Spotlight",
            curated.spotlightGame?.packageName == curated.gameOfTheDay?.packageName
        )
        assertEquals(5, curated.exploreCollections.size)
        assertTrue(
            "All featured carousel artworks must be upgraded 16:9 URLs",
            curated.featuredCarouselCards.all { it.artworkUrl == upgradePlayImageUrl(it.artworkUrl, 1280) }
        )
    }

    @Test
    fun curator_filterCategoryGames_respectsEligibilityAndDeduplicates() {
        val action = game("com.act.main", "Clash Warrior", "GAME_ACTION")
        val actionClone = game("com.act.clone", "Clash Warrior", "GAME_ACTION")
        val edu = game("com.edu.kids", "Kids Learn ABC", "GAME_EDUCATIONAL")
        val nonGame = game("com.tv.stream", "Stream TV", "ENTERTAINMENT")

        val generalFiltered = ArcadeCurator.filterCategoryGames(
            listOf(action, actionClone, edu, nonGame),
            allowEducational = false
        )
        assertEquals(listOf("com.act.main"), generalFiltered.map { it.packageName })

        val familyFiltered = ArcadeCurator.filterCategoryGames(
            listOf(action, edu, nonGame),
            allowEducational = true
        )
        assertEquals(listOf("com.act.main", "com.edu.kids"), familyFiltered.map { it.packageName })
    }

    @Test
    fun zeroRegexModelHelpers_matchPlayUrlAndFranchiseAndGameGates() {
        val base = "https://play-lh.googleusercontent.com/abc_123"
        assertEquals("$base=s256-rw", upgradePlayImageUrl("$base=w240-h120-rw", 256))
        assertEquals("$base=w1280-rw?foo=bar", upgradePlayImageUrl("$base=s512-rw?foo=bar", 1280))
        assertEquals("$base?foo=bar", rawPlayImageUrl("$base=rw?foo=bar"))
        assertEquals("${base}=foo", rawPlayImageUrl("${base}=foo"))
        assertEquals("https://example.com/icon=w128.png", upgradePlayImageUrl("https://example.com/icon=w128.png", 256))

        assertEquals("free fire", canonicalFranchiseKey("Garena Free Fire MAX: Winterlands"))
        assertEquals("free fire", canonicalFranchiseKey("Free Fire"))
        assertEquals("clash of clans", canonicalFranchiseKey("Clash of Clans"))

        val ffBase = game("com.dts.freefireth", "Free Fire", rating = 4.5f)
        val ffMax = game("com.dts.freefiremax", "Free Fire MAX", rating = 4.7f)
        assertEquals(listOf("com.dts.freefireth"), deduplicateFranchiseVariants(listOf(ffMax, ffBase)).map { it.packageName })

        assertTrue(isGameOnly(game("com.supercell.brawlstars", "Brawl Stars", "GAME_ACTION")))
        assertFalse(isGameOnly(game("com.espn.score_center", "ESPN", "GAME_SPORTS")))
        assertFalse(isGameOnly(game("com.whatsapp", "WhatsApp", "COMMUNICATION")))
        assertFalse(isGeneralArcadeEligible(game("com.babybus.game", "Baby Panda Town", "GAME_CASUAL")))
    }

    @Test
    fun curator_heroArtworkUrl_preservesFeatureGraphicWhenScreenshotsRejected() {
        val flagship = game(
            pkg = "com.flagship.duelist",
            name = "Supreme Duelist",
            category = "GAME_ACTION",
            featureGraphic = "https://play-lh.googleusercontent.com/fg_duelist=w1024-h500-rw",
            screenshots = listOf("https://play-lh.googleusercontent.com/ss_duelist_1=w1280-rw")
        )
        val verifiedEditorial = mapOf(
            flagship.packageName to ArtworkMediaMetrics.VerifiedEditorialArt(
                url = "https://play-lh.googleusercontent.com/fg_duelist=w1280-rw",
                aspectRatio = 2.048f,
                isFeatureGraphic = true
            )
        )
        val emptyVerifiedLandscape = mapOf(flagship.packageName to emptyList<String>())

        assertEquals(
            "https://play-lh.googleusercontent.com/fg_duelist=w1280-rw",
            ArcadeCurator.heroArtworkUrl(flagship, verifiedEditorial, emptyVerifiedLandscape)
        )
        assertTrue(
            ArcadeCurator.hasHeroArtwork(flagship, verifiedEditorial, emptyVerifiedLandscape)
        )
        assertEquals(
            "https://play-lh.googleusercontent.com/fg_duelist=w1280-rw",
            ArcadeCurator.heroArtworkUrl(flagship, emptyMap(), emptyVerifiedLandscape)
        )
        assertEquals(
            "Official 16:9 featureGraphicUrl takes priority over screenshots in editorial slots",
            "https://play-lh.googleusercontent.com/fg_duelist=w1280-rw",
            ArcadeCurator.cleanEditorialUrl(flagship, verifiedEditorial, emptyVerifiedLandscape)
        )
        assertTrue(
            ArcadeCurator.hasCleanEditorialArt(flagship, verifiedEditorial, emptyVerifiedLandscape)
        )

        val screenshotOnly = game(
            pkg = "com.shots.only",
            name = "Pure Gameplay",
            category = "GAME_PUZZLE",
            featureGraphic = null,
            screenshots = listOf("https://play-lh.googleusercontent.com/ss_pure=w720-rw")
        )
        assertNull(
            "Unprobed screenshot-only games must be rejected until verified landscape",
            ArcadeCurator.heroArtworkUrl(screenshotOnly, emptyMap(), emptyMap())
        )
        assertNull(
            "Unprobed screenshot-only games must be rejected until verified landscape",
            ArcadeCurator.cleanEditorialUrl(screenshotOnly, emptyMap(), emptyMap())
        )

        val verifiedLandOnly = mapOf(
            screenshotOnly.packageName to listOf("https://play-lh.googleusercontent.com/ss_pure=w720-rw")
        )
        assertEquals(
            "https://play-lh.googleusercontent.com/ss_pure=w1280-rw",
            ArcadeCurator.heroArtworkUrl(screenshotOnly, emptyMap(), verifiedLandOnly)
        )
        assertEquals(
            "https://play-lh.googleusercontent.com/ss_pure=w1280-rw",
            ArcadeCurator.cleanEditorialUrl(screenshotOnly, emptyMap(), verifiedLandOnly)
        )
    }

    @Test
    fun curator_strictlyDeduplicatesAllShowcaseSectionsAcrossLargePool() {
        val specs = listOf(
            Triple("com.hero.duelist", "Supreme Duelist", "GAME_ACTION"),
            Triple("com.hero.adv", "Sky Odyssey", "GAME_ADVENTURE"),
            Triple("com.hero.strat", "Crown Tactics", "GAME_STRATEGY"),
            Triple("com.spot.rpg", "Elder Realms", "GAME_ROLE_PLAYING"),
            Triple("com.gotd.race", "Apex Asphalt", "GAME_RACING"),
            Triple("com.feat.puz", "Prism Logic", "GAME_PUZZLE"),
            Triple("com.feat.sport", "Pro Strikers", "GAME_SPORTS"),
            Triple("com.feat.card", "Arcana Deck", "GAME_CARD"),
            Triple("com.feat.arcade", "Neon Blaster", "GAME_ARCADE"),
            Triple("com.feat.casual", "Cozy Harbor", "GAME_CASUAL"),
            Triple("com.pop.act", "Shadow Strike", "GAME_ACTION"),
            Triple("com.pop.puz", "Hexa Flow", "GAME_WORD"),
            Triple("com.pop.race", "Drift Horizon", "GAME_RACING"),
            Triple("com.pop.strat", "Citadel Forge", "GAME_STRATEGY"),
            Triple("com.pop.adv", "Lost Island", "GAME_ADVENTURE"),
            Triple("com.col.multi", "Squad Arena", "GAME_ARCADE"),
            Triple("com.col.act", "Blade Rush", "GAME_ACTION"),
            Triple("com.col.puz", "Tile Quest", "GAME_PUZZLE"),
            Triple("com.col.race", "Turbo Circuit", "GAME_RACING"),
            Triple("com.col.strat", "Empire Siege", "GAME_STRATEGY")
        )

        val pool = specs.mapIndexed { idx, (pkg, title, cat) ->
            val downloads = if (idx < 3) 80_000_000L - idx * 1_000_000L else 25_000_000L - idx * 400_000L
            game(
                pkg = pkg,
                name = title,
                category = cat,
                featureGraphic = "https://play-lh.googleusercontent.com/fg_$pkg=w1024-h500-rw",
                screenshots = listOf(
                    "https://play-lh.googleusercontent.com/ss1_$pkg=w1280-rw",
                    "https://play-lh.googleusercontent.com/ss2_$pkg=w1280-rw"
                ),
                rating = 4.8f - (idx * 0.015f),
                ratingCount = 900_000L - idx * 15_000L,
                downloadCount = downloads
            )
        }

        val verifiedEditorial = pool.associate { app ->
            app.packageName to ArtworkMediaMetrics.VerifiedEditorialArt(
                url = upgradePlayImageUrl(app.featureGraphicUrl!!, 1280),
                aspectRatio = 2.048f,
                isFeatureGraphic = true
            )
        }
        val verifiedLandscape = pool.associate { app ->
            app.packageName to app.screenshots.map { upgradePlayImageUrl(it, 1280) }
        }

        val live = ArcadeCurator.buildLiveState(
            w1 = Wave1Pools(
                arcadeStream = pool,
                editorsPicks = pool,
                topArcade = pool,
                newFree = pool,
                classics = pool,
                action = pool.filter { it.category == "GAME_ACTION" },
                puzzle = pool.filter { it.category == "GAME_PUZZLE" || it.category == "GAME_WORD" },
                grossing = pool
            ),
            w2 = Wave2Pools(
                multiplayer = pool,
                racing = pool.filter { it.category == "GAME_RACING" },
                strategy = pool.filter { it.category == "GAME_STRATEGY" || it.category == "GAME_ROLE_PLAYING" },
                adventure = pool.filter { it.category == "GAME_ADVENTURE" },
                sports = pool.filter { it.category == "GAME_SPORTS" },
                card = pool.filter { it.category == "GAME_CARD" },
                casual = pool.filter { it.category == "GAME_CASUAL" },
                word = pool.filter { it.category == "GAME_WORD" }
            )
        )

        for (daySeed in 0L..4L) {
            val curated = ArcadeCurator.curateUiState(
                liveState = live,
                localCatalog = pool,
                enrichedGamesMap = emptyMap(),
                verifiedEditorialMap = verifiedEditorial,
                verifiedLandscapeMap = verifiedLandscape,
                daySeed = daySeed,
                isRefreshing = false
            )

            assertEquals(3, curated.heroBanners.size)
            val heroPkgs = curated.heroBanners.map { it.app.packageName }
            val spotlightPkg = curated.spotlightGame?.packageName
            val gotdPkg = curated.gameOfTheDay?.packageName
            val featuredPkgs = curated.featuredCarouselCards.map { it.app.packageName }
            val popularPkgs = curated.popularShowcases.map { it.app.packageName }
            val collectionPkgs = curated.exploreCollections.mapNotNull { it.leadApp?.packageName }

            assertNotNull(spotlightPkg)
            assertNotNull(gotdPkg)
            assertEquals(5, featuredPkgs.size)
            assertEquals(5, popularPkgs.size)
            assertEquals(5, curated.exploreCollections.size)
            assertEquals(5, collectionPkgs.size)

            val allShowcasePkgs = heroPkgs +
                listOfNotNull(spotlightPkg, gotdPkg) +
                featuredPkgs +
                popularPkgs +
                collectionPkgs

            assertEquals(
                "Zero package overlap allowed across Hero, Spotlight, GOTD, Featured, Popular, and Explore Collections (daySeed=$daySeed)",
                allShowcasePkgs.size,
                allShowcasePkgs.toSet().size
            )
        }

        // Verify probed clean games are strictly prioritized over unprobed games
        val partialVerifiedLandscape = pool.take(15).associate { app ->
            app.packageName to app.screenshots.map { upgradePlayImageUrl(it, 1280) }
        }
        val partialCurated = ArcadeCurator.curateUiState(
            liveState = live,
            localCatalog = pool,
            enrichedGamesMap = emptyMap(),
            verifiedEditorialMap = verifiedEditorial,
            verifiedLandscapeMap = partialVerifiedLandscape,
            daySeed = 1L,
            isRefreshing = false
        )
        val probedSet = partialVerifiedLandscape.keys
        assertTrue(partialCurated.spotlightGame!!.packageName in probedSet)
        assertTrue(partialCurated.gameOfTheDay!!.packageName in probedSet)
        assertTrue(partialCurated.featuredCarouselCards.all { it.app.packageName in probedSet })
    }

    @Test
    fun artworkMetrics_rejectsTopAndBottomBannerPromoTextWhileAllowingTinyHud() {
        val w = 800
        val h = 450

        // "GO!" in top 30% banner strip (alnum=2, boxW=0.12f >= 0.10f)
        val topGo = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "GO!",
                    top = 24,
                    bottom = 52,
                    centerY = 38,
                    width = 96,
                    height = 28
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertTrue("Top banner 'GO!' must be rejected", topGo.first)
        assertEquals(2, topGo.second)

        // Corner promo digit badge "690" in top-left (alnum=3, boxH=0.032f >= 0.030f)
        val corner690 = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "690",
                    top = 18,
                    bottom = 33,
                    centerY = 25,
                    width = 42,
                    height = 15
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertTrue("Top-left corner badge '690' must be rejected", corner690.first)

        // Corner label "TARGET" in top-right (letters=6, boxH=0.032f, boxW=0.080f)
        val cornerTarget = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "TARGET",
                    top = 20,
                    bottom = 35,
                    centerY = 27,
                    width = 64,
                    height = 15
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertTrue("Top-right corner promo 'TARGET' must be rejected", cornerTarget.first)

        // "PVP" in bottom 30% banner strip (alnum=3, boxH=0.05f >= 0.042f)
        val bottomPvp = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "PVP",
                    top = 360,
                    bottom = 382,
                    centerY = 371,
                    width = 60,
                    height = 22
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertTrue("Bottom banner 'PVP' must be rejected", bottomPvp.first)

        // Small 4-letter header inside top banner strip
        val topLetters = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "PLAY",
                    top = 22,
                    bottom = 34,
                    centerY = 28,
                    width = 48,
                    height = 12
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertTrue("4+ letters in top banner zone must be rejected", topLetters.first)

        // Tiny mid-screen HUD digit ("12") should pass with textCharCount = 2
        val tinyHud = ArtworkMediaMetrics.evaluateProminentText(
            blocks = listOf(
                ArtworkMediaMetrics.OcrTextBox(
                    text = "12",
                    top = 212,
                    bottom = 228,
                    centerY = 220,
                    width = 24,
                    height = 16
                )
            ),
            bitmapWidth = w,
            bitmapHeight = h
        )
        assertFalse("Tiny middle HUD digits should pass", tinyHud.first)
        assertEquals(2, tinyHud.second)
    }

    @Test
    fun curator_rejectsPortraitOnlyGamesAndPromotesVerifiedCoverGames() {
        val portraitCasual = game(
            pkg = "com.casual.animals",
            name = "Animals & Coins",
            category = "GAME_CASUAL",
            featureGraphic = null,
            screenshots = listOf("https://play-lh.googleusercontent.com/portrait_ac=w512"),
            downloadCount = 50_000_000L
        )
        val verifiedPool = listOf(
            game("com.v1.act", "Shadow Blade", "GAME_ACTION"),
            game("com.v2.rac", "Apex Drift", "GAME_RACING"),
            game("com.v3.puz", "Prism Quest", "GAME_PUZZLE"),
            game("com.v4.str", "Iron Empire", "GAME_STRATEGY"),
            game("com.v5.adv", "Sky Odyssey", "GAME_ADVENTURE"),
            game("com.v6.spt", "Pro Strikers", "GAME_SPORTS"),
            game("com.v7.crd", "Arcana Deck", "GAME_CARD"),
            game("com.v8.arc", "Neon Pulse", "GAME_ARCADE"),
            game("com.v9.rpg", "Elder Vale", "GAME_ROLE_PLAYING"),
            game("com.v10.wrd", "Lexi Grid", "GAME_WORD")
        )
        val pool = listOf(portraitCasual) + verifiedPool
        val live = ArcadeCurator.buildLiveState(
            w1 = Wave1Pools(arcadeStream = pool, editorsPicks = pool, action = verifiedPool, grossing = pool),
            w2 = Wave2Pools(casual = listOf(portraitCasual))
        )
        val curated = ArcadeCurator.curateUiState(
            liveState = live,
            localCatalog = pool,
            enrichedGamesMap = emptyMap(),
            verifiedEditorialMap = emptyMap(),
            verifiedLandscapeMap = mapOf(portraitCasual.packageName to emptyList()),
            daySeed = 3L,
            isRefreshing = false
        )

        assertTrue(curated.heroBanners.none { it.app.packageName == portraitCasual.packageName })
        assertTrue(curated.featuredCarouselCards.none { it.app.packageName == portraitCasual.packageName })
        assertTrue(curated.popularShowcases.none { it.app.packageName == portraitCasual.packageName })
        assertTrue(curated.gameOfTheDay?.packageName != portraitCasual.packageName)
        assertTrue(
            curated.popularShowcases.all { sc ->
                sc.mediaUrls.all { url -> url.endsWith("=w1280-rw") }
            }
        )
    }

    @Test
    fun curator_exploreCollections_skipsUnprobedScreenshotsAndPicksOfficialFeatureGraphicGame() {
        val puzzleUnprobed = game(
            pkg = "com.vita.mahjong",
            name = "Vita Mahjong",
            category = "GAME_PUZZLE",
            featureGraphic = null,
            screenshots = listOf("https://play-lh.googleusercontent.com/vita_promo=w720"),
            downloadCount = 80_000_000L
        )
        val puzzleOfficial = game(
            pkg = "com.clean.puzzle",
            name = "Monument Match",
            category = "GAME_PUZZLE",
            featureGraphic = "https://play-lh.googleusercontent.com/fg_monument=w512-rw",
            screenshots = listOf("https://play-lh.googleusercontent.com/ss_monument=w512"),
            downloadCount = 5_000_000L
        )
        val racingUnprobed = game(
            pkg = "com.hill.climb",
            name = "Hill Climb",
            category = "GAME_RACING",
            featureGraphic = null,
            screenshots = listOf("https://play-lh.googleusercontent.com/hc_text_banner=w720"),
            downloadCount = 90_000_000L
        )
        val racingOfficial = game(
            pkg = "com.clean.racer",
            name = "Turbo Apex",
            category = "GAME_RACING",
            featureGraphic = "https://play-lh.googleusercontent.com/fg_turbo=h310",
            downloadCount = 4_000_000L
        )
        val others = listOf(
            game("com.a1", "Alpha Strike", "GAME_ACTION", downloadCount = 40_000_000L),
            game("com.a2", "Blaze Combat", "GAME_ACTION", downloadCount = 30_000_000L),
            game("com.s1", "Crown Tactics", "GAME_STRATEGY", downloadCount = 40_000_000L),
            game("com.s2", "Empire Siege", "GAME_STRATEGY", downloadCount = 30_000_000L),
            game("com.ad1", "Starry Isle", "GAME_ADVENTURE", downloadCount = 40_000_000L),
            game("com.ad2", "Lost Lagoon", "GAME_ADVENTURE", downloadCount = 30_000_000L),
            game("com.sp1", "Court Kings", "GAME_SPORTS", downloadCount = 40_000_000L),
            game("com.c1", "Royal Deck", "GAME_CARD", downloadCount = 30_000_000L),
            game("com.ar1", "Neon Drift", "GAME_ARCADE", downloadCount = 30_000_000L),
            game("com.rp1", "Dragon Vale", "GAME_ROLE_PLAYING", downloadCount = 30_000_000L),
            game("com.w1", "Word Master", "GAME_CASUAL", downloadCount = 30_000_000L),
            game("com.a3", "Steel Ops", "GAME_ACTION", downloadCount = 20_000_000L),
            game("com.s3", "Bastion War", "GAME_STRATEGY", downloadCount = 20_000_000L),
            game("com.ad3", "Sky Quest", "GAME_ADVENTURE", downloadCount = 20_000_000L),
            game("com.sp2", "Goal Pro", "GAME_SPORTS", downloadCount = 20_000_000L)
        )
        val pool = listOf(puzzleUnprobed, puzzleOfficial, racingUnprobed, racingOfficial) + others
        val live = ArcadeCurator.buildLiveState(
            w1 = Wave1Pools(
                arcadeStream = pool,
                editorsPicks = others,
                puzzle = listOf(puzzleUnprobed, puzzleOfficial),
                action = others,
                grossing = others
            ),
            w2 = Wave2Pools(
                racing = listOf(racingUnprobed, racingOfficial),
                strategy = others,
                multiplayer = others
            )
        )
        val curated = ArcadeCurator.curateUiState(
            liveState = live,
            localCatalog = pool,
            enrichedGamesMap = emptyMap(),
            verifiedEditorialMap = emptyMap(),
            verifiedLandscapeMap = emptyMap(),
            daySeed = 1L,
            isRefreshing = false
        )

        val puzzleCard = curated.exploreCollections.first { it.feedKey == "arcade_collection:puzzle" }
        assertEquals("com.clean.puzzle", puzzleCard.leadApp?.packageName)
        assertEquals("https://play-lh.googleusercontent.com/fg_monument=w1280-rw", puzzleCard.artworkUrl)

        val racingCard = curated.exploreCollections.first { it.feedKey == "category:GAME:Racing" }
        assertEquals("com.clean.racer", racingCard.leadApp?.packageName)
        assertEquals("https://play-lh.googleusercontent.com/fg_turbo=w1280-rw", racingCard.artworkUrl)
    }

    @Test
    fun arcadeDiskStore_discardsLegacyV1SnapshotAndLoadsV2Snapshot() {
        val tempDir = createTempDirectory("arcade_disk_store_test").toFile()
        try {
            val store = ArcadeTabDiskStore(tempDir)
            val region = RegionManager.effectiveCountryCode()
            val lang = AppLanguageManager.effectiveLanguageKey()
            val acct = GooglePlayAuthManager.activeAccountId.value.orEmpty()
            val snapshotFile = File(tempDir, "arcade_tab_snapshot_v1.json")

            // Write legacy v1 JSON without schemaVersion
            snapshotFile.writeText(
                """
                {
                  "savedAtMs": 1000,
                  "lastDaySeed": 1,
                  "effectiveRegion": "$region",
                  "effectiveLanguage": "$lang",
                  "accountId": "$acct",
                  "editorsApps": [{"packageName":"com.test.g1","name":"Test Game","iconUrl":"https://play-lh.googleusercontent.com/ic1","category":"GAME_ACTION","source":"play"}],
                  "topArcadeApps": [{"packageName":"com.test.g1","name":"Test Game","iconUrl":"https://play-lh.googleusercontent.com/ic1","category":"GAME_ACTION","source":"play"}]
                }
                """.trimIndent()
            )
            assertNull("Legacy v1 cache must be rejected", store.load())

            val v2State = ArcadeCuratedUiState(
                editorsApps = listOf(game("com.test.g1", "Test Game")).toImmutableList(),
                topArcadeApps = listOf(game("com.test.g2", "Test Game 2")).toImmutableList()
            )
            store.save(v2State, daySeed = 42L)
            val loaded = store.load()
            assertNotNull("Fresh v2 cache must load cleanly", loaded)
            assertEquals("com.test.g1", loaded?.editorsApps?.firstOrNull()?.packageName)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
