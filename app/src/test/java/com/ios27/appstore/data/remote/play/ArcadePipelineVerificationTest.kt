package com.ios27.appstore.data.remote.play

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.canonicalGameGenre
import com.ios27.appstore.data.model.deduplicateFranchiseVariants
import com.ios27.appstore.data.model.formatArcadeHeadline
import com.ios27.appstore.data.model.formatArcadeRowSubtitle
import com.ios27.appstore.data.model.formatUniqueArcadeHeadline
import com.ios27.appstore.data.model.hasFeatureGraphic
import com.ios27.appstore.data.model.isGameOnly
import com.ios27.appstore.data.model.isGeneralArcadeEligible
import com.ios27.appstore.data.model.isShowcaseQualityGame
import com.ios27.appstore.data.model.rawPlayImageUrl
import com.ios27.appstore.data.model.samePlayAsset
import com.ios27.appstore.data.model.selectDiverseGenreGames
import com.ios27.appstore.data.model.showcasePopularityScore
import com.ios27.appstore.data.model.upgradePlayImageUrl
import org.junit.Test
import java.io.File

/**
 * Self-contained JVM checks for the Play pricing parser, high-res CDN URL
 * upgrader, and strict games-only filter backing the Arcade tab.
 *
 * Uses only the Kotlin stdlib (`check`) so it compiles alongside
 * [PlayDownloaderProgressTest] under `:app:compileDebugUnitTestKotlin`.
 */
private fun checkWebPricingIsolation() {
    val freeWithSimilarPaidHtml = """
        <script type="application/ld+json">{"@type":"SoftwareApplication","offers":[{"@type":"Offer","price":"0","priceCurrency":"USD"}]}</script>
        <script>AF_initDataCallback({key: 'ds:5', hash: '5', data:["com.sega.sonicdash",[[[[[null,[[0,"USD",""]],null,[null,"Buy"]],"$0.99 - $99.99 per item"]]]});</script>
        <script>AF_initDataCallback({key: 'ds:8', hash: '8', data:["similar_apps_GAME",["com.sega.sonicjumppro",[[2990000,"USD","$2.99"]]]]});</script>
    """.trimIndent()

    val freeResult = WebPlaySource.parsePricingFromHtml(freeWithSimilarPaidHtml, "com.sega.sonicdash")
    check(freeResult.formattedPrice == "Free") { "Expected Free, got ${freeResult.formattedPrice}" }
    check(freeResult.originalPrice == null) { "Expected null originalPrice, got ${freeResult.originalPrice}" }
    check(!freeResult.isFullDiscountFree) { "Free game with IAP + paid similar app must not report 100% off sale" }

    val paidAppHtml = """
        <script>AF_initDataCallback({key: 'ds:5', hash: '5', data:["com.playdead.limbo.full",[[[[[null,[[4990000,"USD","$4.99"]],null,[null,"Buy"]]]]]});</script>
    """.trimIndent()
    val paidResult = WebPlaySource.parsePricingFromHtml(paidAppHtml, "com.playdead.limbo.full")
    check(paidResult.formattedPrice == "$4.99") { "Expected $4.99, got ${paidResult.formattedPrice}" }
    check(paidResult.originalPrice == null) { "Expected null originalPrice, got ${paidResult.originalPrice}" }
    check(!paidResult.isFullDiscountFree) { "Regular paid app must not report free sale" }

    val fullSaleHtml = """
        <script type="application/ld+json">{"@type":"SoftwareApplication","offers":[{"@type":"Offer","price":"0","priceCurrency":"USD"}]}</script>
        <script>AF_initDataCallback({key: 'ds:5', hash: '5', data:["com.example.sale",[[[[[null,[[0,"USD","Free"],[6990000,"USD","$6.99"]],null,[null,"Buy"]]]]]});</script>
    """.trimIndent()
    val fullSaleResult = WebPlaySource.parsePricingFromHtml(fullSaleHtml, "com.example.sale")
    check(fullSaleResult.formattedPrice == "Free") { "Expected Free on 100% sale, got ${fullSaleResult.formattedPrice}" }
    check(fullSaleResult.originalPrice == "$6.99") { "Expected $6.99 strike price, got ${fullSaleResult.originalPrice}" }
    check(fullSaleResult.isFullDiscountFree) { "Expected isFullDiscountFree = true" }

    val partialSaleHtml = """
        <script>AF_initDataCallback({key: 'ds:5', hash: '5', data:["com.example.discount",[[[[[null,[[1990000,"USD","$1.99"],[4990000,"USD","$4.99"]],null,[null,"Buy"]]]]]});</script>
    """.trimIndent()
    val partialSaleResult = WebPlaySource.parsePricingFromHtml(partialSaleHtml, "com.example.discount")
    check(partialSaleResult.formattedPrice == "$1.99") { "Expected $1.99, got ${partialSaleResult.formattedPrice}" }
    check(partialSaleResult.originalPrice == "$4.99") { "Expected $4.99, got ${partialSaleResult.originalPrice}" }
    check(!partialSaleResult.isFullDiscountFree) { "Partial sale must not set isFullDiscountFree" }
}

private fun checkLiveSonicDashFixtureIfProvided(path: String?) {
    if (path.isNullOrBlank()) return
    val file = File(path)
    if (!file.isFile) return
    val html = file.readText()
    val parsed = WebPlaySource.parsePricingFromHtml(html, "com.sega.sonicdash")
    check(parsed.formattedPrice == "Free") { "Sonic Dash fixture expected Free, got ${parsed.formattedPrice}" }
    check(parsed.originalPrice == null) { "Sonic Dash fixture must have null originalPrice, got ${parsed.originalPrice}" }
    check(!parsed.isFullDiscountFree) { "Sonic Dash fixture must have isFullDiscountFree == false" }
}

private fun checkPlayCdnUrlUpgrade() {
    val icon = "https://play-lh.googleusercontent.com/abc123=w240-h480-rw"
    check(upgradePlayImageUrl(icon, 256) == "https://play-lh.googleusercontent.com/abc123=s256-rw")
    check(upgradePlayImageUrl(icon, 512) == "https://play-lh.googleusercontent.com/abc123=s256-rw")
    check(rawPlayImageUrl("https://play-lh.googleusercontent.com/abc123=s256-rw") == "https://play-lh.googleusercontent.com/abc123")

    val screenshot = "https://play-lh.googleusercontent.com/shot999=w526-h296-rw"
    check(upgradePlayImageUrl(screenshot, 1280) == "https://play-lh.googleusercontent.com/shot999=w1280-rw")

    val bareGoogle = "https://lh3.googleusercontent.com/rawkey"
    check(upgradePlayImageUrl(bareGoogle, 256) == "https://lh3.googleusercontent.com/rawkey=s256-rw")

    val thirdParty = "https://example.com/static/icon.png=w100"
    check(upgradePlayImageUrl(thirdParty, 256) == thirdParty)
}

private fun sampleApp(pkg: String, name: String, category: String): AppInfo = AppInfo(
    packageName = pkg,
    name = name,
    developer = "Dev",
    category = category,
    summary = "Summary",
    description = "Description",
    versionName = "1.0",
    versionCode = 1L,
    sizeBytes = 1024L,
    rating = 4.6f,
    ratingCount = 1000,
    iconUrl = "https://play-lh.googleusercontent.com/x=s512-rw",
    apkUrl = "https://play.google.com/store/apps/details?id=$pkg"
)

private fun checkStrictGameFilter() {
    check(isGameOnly(sampleApp("com.sega.sonicdash", "Sonic Dash", "GAME_ARCADE")))
    check(isGameOnly(sampleApp("com.ea.gp.fifamobile", "EA SPORTS FC Mobile", "GAME_SPORTS")))
    check(isGameOnly(sampleApp("com.tocaboca.tocalifeworld", "Toca Boca World", "GAME_EDUCATIONAL")))

    check(!isGameOnly(sampleApp("com.espn.score_center", "ESPN", "SPORTS")))
    check(!isGameOnly(sampleApp("com.dazn", "DAZN", "SPORTS")))
    check(!isGameOnly(sampleApp("com.sofascore.results", "Sofascore", "SPORTS")))
    check(!isGameOnly(sampleApp("com.google.android.apps.youtube.kids", "YouTube Kids", "ENTERTAINMENT")))
    check(!isGameOnly(sampleApp("com.google.android.youtube.tv", "YouTube TV", "VIDEO_PLAYERS")))
    check(!isGameOnly(sampleApp("com.underdogsports.android", "Underdog: Sports, Games & Rips", "GAME_SPORTS")))
    check(!isGameOnly(sampleApp("com.eightytwozero.app", "82-0.com", "GAME_SPORTS")))
    check(!isGameOnly(sampleApp("com.oculus.twilight", "Meta Horizon", "GAME_ADVENTURE")))
    check(!isGameOnly(sampleApp("com.meta.horizon.companion", "Meta Horizon", "GAME_ACTION")))
}

private fun checkGeneralCurationAndDiversity() {
    // Family hits keep working inside isGameOnly, but are excluded from general Arcade showcase slots
    val toca = sampleApp("com.tocaboca.tocalifeworld", "Toca Boca World", "GAME_EDUCATIONAL")
    check(isGameOnly(toca))
    check(!isGeneralArcadeEligible(toca))

    // Shovelware / toddler spam / launcher / hyper-casual clones blocked from general Arcade
    check(!isGeneralArcadeEligible(sampleApp("com.tizi.daycare", "Tizi Town Daycare Baby Games", "GAME_SIMULATION")))
    check(!isGeneralArcadeEligible(sampleApp("com.twerk.race", "Twerk Race 3D", "GAME_RACING")))
    check(!isGeneralArcadeEligible(sampleApp("com.pinball.launcher", "Pinball Adventure Launcher", "GAME_ARCADE")))
    check(!isGeneralArcadeEligible(sampleApp("com.donut.maker", "Donut Maker Kids 3-6", "GAME_CASUAL")))
    check(!isGeneralArcadeEligible(sampleApp("com.spam.bundle", "1000+ Games in 1", "GAME_ARCADE")))

    // Mainstream games pass general curation and quality gate (>= 4.2)
    val minecraft = sampleApp("com.mojang.minecraftpe", "Minecraft", "GAME_ADVENTURE").copy(
        rating = 4.6f, ratingCount = 5_000_000L, downloadCount = 50_000_000L, hasRealRatings = true
    )
    val lowRatedClone = sampleApp("com.bad.clone", "Generic Drift", "GAME_RACING").copy(
        rating = 3.1f, ratingCount = 120L, hasRealRatings = true
    )
    check(isShowcaseQualityGame(minecraft))
    check(!isShowcaseQualityGame(lowRatedClone))
    check(showcasePopularityScore(minecraft) > showcasePopularityScore(sampleApp("com.small", "Small", "GAME_ARCADE")))

    // Eliminate Racing monopoly via selectDiverseGenreGames
    val racingHeavyPool = listOf(
        sampleApp("com.r1", "Race 1", "GAME_RACING"),
        sampleApp("com.r2", "Race 2", "GAME_RACING"),
        sampleApp("com.r3", "Race 3", "GAME_RACING"),
        sampleApp("com.r4", "Race 4", "GAME_RACING"),
        sampleApp("com.a1", "Action Hit", "GAME_ACTION"),
        sampleApp("com.s1", "Strategy Hit", "GAME_STRATEGY"),
        sampleApp("com.p1", "Puzzle Hit", "GAME_PUZZLE"),
        sampleApp("com.v1", "Adventure Hit", "GAME_ADVENTURE")
    )
    val picked = selectDiverseGenreGames(racingHeavyPool, count = 5, maxPerGenre = 1)
    check(picked.size == 5) { "Expected 5 diverse games, got ${picked.size}" }
    val genres = picked.map(::canonicalGameGenre)
    check(genres.distinct().size == 5) { "Expected 5 distinct genres, got $genres" }
    check(genres.count { it == "GAME_RACING" } == 1) { "Expected max 1 racing game, got $genres" }

    // Same asset detection prevents 1:1 icon being treated as 16:9 backdrop
    check(samePlayAsset(
        "https://play-lh.googleusercontent.com/xyzIconHash=s512-rw",
        "https://play-lh.googleusercontent.com/xyzIconHash=w1280-rw"
    ))
    check(!samePlayAsset(
        "https://play-lh.googleusercontent.com/xyzIconHash=s512-rw",
        "https://play-lh.googleusercontent.com/abcShotHash=w1280-rw"
    ))

    // Natural iOS showcase headlines & clean 1-line row subtitles
    val noisySummaryGame = sampleApp("com.craft.game", "Craft World", "GAME_ACTION").copy(
        summary = "Millions of crafters have smashed blocks across endless worlds in this adventure game...",
        hasRealRatings = true,
        rating = 4.7f
    )
    val headline = formatArcadeHeadline(noisySummaryGame)
    check(!headline.contains("Google Play")) { "Robotic headline leaked: $headline" }
    check(headline == "Fast-paced action & combat") { "Unexpected headline: $headline" }

    val rowSub = formatArcadeRowSubtitle(noisySummaryGame)
    check(rowSub == "Action • ★ 4.7") { "Expected clean row subtitle 'Action • ★ 4.7', got '$rowSub'" }

    val shortSummaryGame = sampleApp("com.short", "Golf Rivals", "GAME_SPORTS").copy(
        summary = "Real-time 1v1 golf duels",
        hasRealRatings = true,
        rating = 4.5f
    )
    check(formatArcadeRowSubtitle(shortSummaryGame) == "Real-time 1v1 golf duels")

    // Franchise deduplication collapses MAX/Lite variants while preserving distinct titles
    val deduped = deduplicateFranchiseVariants(
        listOf(
            sampleApp("com.dts.freefireth", "Free Fire: Storm Arena", "GAME_ACTION").copy(rating = 4.5f),
            sampleApp("com.dts.freefiremax", "Free Fire MAX: Storm Arena", "GAME_ACTION").copy(rating = 4.4f),
            sampleApp("com.tencent.ig", "PUBG MOBILE", "GAME_ACTION").copy(rating = 4.4f),
            sampleApp("com.tencent.iglite", "PUBG MOBILE LITE", "GAME_ACTION").copy(rating = 4.2f),
            sampleApp("com.supercell.clashofclans", "Clash of Clans", "GAME_STRATEGY"),
            sampleApp("com.supercell.clashroyale", "Clash Royale", "GAME_STRATEGY")
        )
    )
    check(deduped.size == 4) { "Expected 4 distinct franchises, got ${deduped.map { it.name }}" }
    check(deduped.any { it.packageName == "com.dts.freefireth" })
    check(deduped.none { it.packageName == "com.dts.freefiremax" })
    check(deduped.any { it.packageName == "com.supercell.clashofclans" })
    check(deduped.any { it.packageName == "com.supercell.clashroyale" })

    // Unique Popular Games headlines never repeat "Choice of Over 1 Billion Players"
    val used = HashSet<String>()
    val repeatedSummaryApps = (1..4).map { idx ->
        sampleApp("com.hit.$idx", "Hit $idx", "GAME_ACTION").copy(
            summary = "Choice of Over 1 Billion Players"
        )
    }
    val headlines = repeatedSummaryApps.map { formatUniqueArcadeHeadline(it, used) }
    check(headlines.distinct().size == 4) { "Expected 4 unique headlines, got $headlines" }
    check(headlines.none { it.contains("Billion", ignoreCase = true) }) { "Boilerplate leaked: $headlines" }

    // Official featureGraphicUrl detection strictly excludes icon reuse
    val withFg = sampleApp("com.fg", "FG Game", "GAME_ACTION").copy(
        featureGraphicUrl = "https://play-lh.googleusercontent.com/realBanner=w1280-rw"
    )
    val iconAsFg = sampleApp("com.same", "Same Game", "GAME_ACTION").copy(
        featureGraphicUrl = "https://play-lh.googleusercontent.com/x=w1280-rw"
    )
    check(hasFeatureGraphic(withFg))
    check(!hasFeatureGraphic(iconAsFg))
}

class ArcadePipelineVerificationTest {
    @Test
    fun webPricingIsolation() = checkWebPricingIsolation()

    @Test
    fun playCdnUrlUpgrade() = checkPlayCdnUrlUpgrade()

    @Test
    fun strictGameFilter() = checkStrictGameFilter()

    @Test
    fun generalCurationAndDiversity() = checkGeneralCurationAndDiversity()
}

fun main(args: Array<String>) {
    checkWebPricingIsolation()
    checkLiveSonicDashFixtureIfProvided(args.firstOrNull())
    checkPlayCdnUrlUpgrade()
    checkStrictGameFilter()
    checkGeneralCurationAndDiversity()
    println("ArcadePipelineVerificationTest: ALL CHECKS PASSED")
}
