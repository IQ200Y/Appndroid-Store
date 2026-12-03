package com.ios27.appstore.notifications

import com.ios27.appstore.data.model.AppInfo
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SmartRecommendationEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun computeNextDelayMillisUses14To34hWindowAndNudgesQuietHoursToMorning() {
        val utc = ZoneOffset.UTC
        // 20:00 UTC + 14h = 10:00 UTC next day (daytime -> exact 14h)
        val eveningNow = ZonedDateTime.of(2026, 11, 26, 20, 0, 0, 0, utc).toInstant().toEpochMilli()
        val minDelay = SmartRecommendationEngine.computeNextDelayMillis(eveningNow, 0.0, utc)
        assertEquals(14L * 60L * 60L * 1000L, minDelay)

        // 16:00 UTC + 24h = 16:00 UTC next day (daytime -> exact 24h)
        val afternoonNow = ZonedDateTime.of(2026, 11, 26, 16, 0, 0, 0, utc).toInstant().toEpochMilli()
        val midDelay = SmartRecommendationEngine.computeNextDelayMillis(afternoonNow, 0.5, utc)
        assertEquals(24L * 60L * 60L * 1000L, midDelay)

        // 09:00 UTC + 14h = 23:00 UTC (quiet night!) -> must nudge forward into 09:00..11:59 next day
        val morningNow = ZonedDateTime.of(2026, 11, 26, 9, 0, 0, 0, utc).toInstant().toEpochMilli()
        val nudgedFrom23 = SmartRecommendationEngine.computeNextDelayMillis(morningNow, 0.0, utc)
        val nudgedHour = Instant.ofEpochMilli(morningNow + nudgedFrom23).atZone(utc).hour
        assertTrue("Expected morning hour 9..11, got $nudgedHour", nudgedHour in 9..11)
        assertTrue(nudgedFrom23 >= 14L * 60L * 60L * 1000L)

        // Sweep all 24 hours x 20 random samples: never fire during quiet hours (23:00..08:59)
        for (startHour in 0..23) {
            val base = ZonedDateTime.of(2026, 11, 26, startHour, 15, 0, 0, utc).toInstant().toEpochMilli()
            for (step in 0 until 20) {
                val unit = step / 20.0
                val delay = SmartRecommendationEngine.computeNextDelayMillis(base, unit, utc)
                val targetHour = Instant.ofEpochMilli(base + delay).atZone(utc).hour
                assertTrue(
                    "Target hour $targetHour fell inside quiet window (startHour=$startHour, unit=$unit)",
                    targetHour in 9..22
                )
                assertTrue(delay >= 14L * 60L * 60L * 1000L)
            }
        }
    }

    @Test
    fun filterAndRankCandidatesEnforcesRatingGateInstalledAnd30DayCooldown() {
        val now = 1_764_000_000_000L
        val daysMs = 24L * 60L * 60L * 1000L

        val candidates = listOf(
            // Below 4.1 threshold -> rejected
            AppInfo(packageName = "com.low.rating", name = "Low Rated", rating = 4.0f, category = "MUSIC_AND_AUDIO"),
            // Paid app -> rejected
            AppInfo(
                packageName = "com.paid.app",
                name = "Paid Pro",
                rating = 4.9f,
                isFree = false,
                rawPriceMicros = 4_990_000L,
                category = "MUSIC_AND_AUDIO"
            ),
            // Already installed -> rejected
            AppInfo(packageName = "com.installed.app", name = "Installed", rating = 4.8f, category = "MUSIC_AND_AUDIO"),
            // Excluded source app -> rejected
            AppInfo(packageName = "com.source.app", name = "Source App", rating = 4.8f, category = "MUSIC_AND_AUDIO"),
            // Recently notified 10 days ago (within 30-day cooldown) -> rejected
            AppInfo(packageName = "com.recent.notif", name = "Recent Notif", rating = 4.8f, category = "MUSIC_AND_AUDIO"),
            // Notified 31 days ago (cooldown expired!) -> accepted
            AppInfo(packageName = "com.expired.notif", name = "Expired Cooldown", rating = 4.5f, category = "PRODUCTIVITY"),
            // Preferred category + high rating -> accepted & ranked #1
            AppInfo(
                packageName = "com.top.match",
                name = "Top Match",
                rating = 4.7f,
                ratingCount = 250_000L,
                downloadCount = 10_000_000L,
                category = "MUSIC_AND_AUDIO"
            ),
            // Exactly at 4.1 rating gate -> accepted
            AppInfo(packageName = "com.edge.gate", name = "Edge Gate", rating = 4.1f, category = "TOOLS")
        )

        val ranked = SmartRecommendationEngine.filterAndRankCandidates(
            candidates = candidates,
            installedPackages = setOf("com.installed.app"),
            excludedPackages = setOf("com.source.app"),
            alreadyNotifiedTimestamps = mapOf(
                "com.recent.notif" to (now - 10L * daysMs),
                "com.expired.notif" to (now - 31L * daysMs)
            ),
            nowMillis = now,
            preferredCategories = listOf("MUSIC_AND_AUDIO"),
            prefersGames = false
        )

        val rankedPkgs = ranked.map { it.packageName }
        assertEquals(listOf("com.top.match", "com.expired.notif", "com.edge.gate"), rankedPkgs)
    }

    @Test
    fun personalizedAndSpotlightCopyFormattingProducesCleanEditorialText() {
        val source = AppInfo(
            packageName = "com.spotify.music",
            name = "Spotify: Music and Podcasts",
            category = "MUSIC_AND_AUDIO"
        )
        val rec = AppInfo(
            packageName = "com.apple.android.music",
            name = "Apple Music",
            summary = "Stream over 100 million songs ad-free",
            rating = 4.7f,
            category = "MUSIC_AND_AUDIO"
        )

        val personalized = SmartRecommendationEngine.formatPersonalizedNotification(
            recommended = rec,
            sourceApp = source,
            useAlternateTitle = false
        )
        assertEquals("Because you liked Spotify", personalized.title)
        assertEquals("Apple Music — Stream over 100 million songs ad-free · ★ 4.7", personalized.body)
        assertTrue(personalized.isPersonalized)

        val altPersonalized = SmartRecommendationEngine.formatPersonalizedNotification(
            recommended = rec,
            sourceApp = source,
            useAlternateTitle = true
        )
        assertEquals("Fans of Spotify also love", altPersonalized.title)

        val game = AppInfo(
            packageName = "com.supercell.brawlstars",
            name = "Brawl Stars",
            summary = "Fast-paced 3v3 multiplayer action",
            rating = 4.6f,
            category = "GAME_ACTION"
        )
        val spotlight = SmartRecommendationEngine.formatFeaturedNotification(
            recommended = game,
            useSpotlightTitle = true
        )
        assertEquals("Featured Spotlight: Brawl Stars", spotlight.title)
        assertEquals("Fast-paced 3v3 multiplayer action · ★ 4.6", spotlight.body)
        assertFalse(spotlight.isPersonalized)

        val featuredGame = SmartRecommendationEngine.formatFeaturedNotification(
            recommended = game,
            useSpotlightTitle = false
        )
        assertEquals("Featured Game You Might Enjoy", featuredGame.title)
        assertEquals("Brawl Stars — Fast-paced 3v3 multiplayer action · ★ 4.6", featuredGame.body)
    }

    @Test
    fun userTasteProfileRoundTripsJsonBoundsAt60AndRespectsSignalWeights() {
        val filesDir = tempFolder.newFolder("taste_store")
        val baseNow = 1_764_000_000_000L

        // Record 70 distinct packages so MAX_SIGNALS (60) pruning is exercised
        for (i in 1..65) {
            UserTasteProfileStore.recordSignal(
                filesDir = filesDir,
                app = AppInfo(
                    packageName = "com.view.app$i",
                    name = "View App $i",
                    category = "TOOLS"
                ),
                kind = UserTasteSignalKind.VIEW,
                nowMillis = baseNow + i
            )
        }
        val installedGame = AppInfo(
            packageName = "com.installed.game",
            name = "Epic RPG",
            category = "GAME_ROLE_PLAYING"
        )
        // Older timestamp than latest views, yet INSTALL weight keeps it at the top
        UserTasteProfileStore.recordSignal(
            filesDir = filesDir,
            app = installedGame,
            kind = UserTasteSignalKind.INSTALL,
            nowMillis = baseNow - 60_000L
        )
        UserTasteProfileStore.recordSignal(
            filesDir = filesDir,
            app = AppInfo(
                packageName = "com.downloaded.app",
                name = "Music Maker",
                category = "MUSIC_AND_AUDIO"
            ),
            kind = UserTasteSignalKind.DOWNLOAD,
            nowMillis = baseNow
        )

        UserTasteProfileStore.markNotified(filesDir, "com.recent.push", baseNow)

        val reloaded = UserTasteProfileStore.load(filesDir)
        assertEquals(UserTasteProfileStore.MAX_SIGNALS, reloaded.signals.size)
        assertEquals("com.installed.game", reloaded.signals.first().packageName)
        assertEquals(UserTasteSignalKind.INSTALL, reloaded.signals.first().kind)
        assertTrue(reloaded.signals.any { it.packageName == "com.downloaded.app" && it.kind == UserTasteSignalKind.DOWNLOAD })

        assertTrue(
            UserTasteProfileStore.isInCooldown(
                "com.recent.push",
                reloaded.alreadyNotifiedTimestamps,
                baseNow + 10L * 24L * 60L * 60L * 1000L
            )
        )
        assertFalse(
            UserTasteProfileStore.isInCooldown(
                "com.recent.push",
                reloaded.alreadyNotifiedTimestamps,
                baseNow + UserTasteProfileStore.COOLDOWN_MILLIS
            )
        )
    }
}
