package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.repository.ShelfPaginationCoordinator
import com.ios27.appstore.data.repository.ShelfRelevanceFilter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfRelevanceAndPaginationTest {

    private fun sampleGame(
        pkg: String,
        name: String,
        category: String = "GAME_ACTION",
        isFree: Boolean = true,
        price: String? = null,
        ageRating: String = "12+"
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = "Studio",
        category = category,
        iconUrl = "https://play-lh.googleusercontent.com/$pkg",
        isFree = isFree,
        formattedPrice = price,
        rawPriceMicros = if (isFree) 0L else 4_990_000L,
        ageRating = ageRating,
        rating = 4.6f,
        downloadCount = 500_000L
    )

    private fun sampleApp(
        pkg: String,
        name: String,
        category: String = "PRODUCTIVITY",
        isFree: Boolean = true
    ) = AppInfo(
        packageName = pkg,
        name = name,
        developer = "App Co",
        category = category,
        iconUrl = "https://play-lh.googleusercontent.com/$pkg",
        isFree = isFree,
        ageRating = "4+",
        rating = 4.7f,
        downloadCount = 1_000_000L
    )

    @Test
    fun relevanceFilterEnforcesDomainPriceFamilyAndTopicLocks() {
        val game = sampleGame("com.mojang.minecraftpe", "Minecraft", category = "GAME_ARCADE", isFree = false, price = "$6.99", ageRating = "9+")
        val freeGame = sampleGame("com.kiloo.subwaysurf", "Subway Surfers", category = "GAME_ARCADE", isFree = true, ageRating = "9+")
        val matureShooter = sampleGame("com.activision.codm", "Call of Duty Sniper Shooter", category = "GAME_ACTION", isFree = true, ageRating = "17+")
        val prodApp = sampleApp("md.obsidian", "Obsidian", category = "PRODUCTIVITY")
        val retailApp = sampleApp("com.publix.mobile", "Publix", category = "SHOPPING")
        val autoApp = sampleApp("com.gm.chevrolet", "myChevrolet", category = "AUTO_AND_VEHICLES")

        // 1. Games shelf rejects non-game apps
        val gamesSpec = ShelfRelevanceFilter.buildSpec("games_live:hot", "New Games We Love", true, listOf(freeGame))
        assertTrue(ShelfRelevanceFilter.isCandidateAllowed(freeGame, gamesSpec))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(prodApp, gamesSpec))

        // 2. Apps shelf rejects games
        val appsSpec = ShelfRelevanceFilter.buildSpec("apps_shelf:missed", "Apps You Might Have Missed", false, listOf(prodApp))
        assertTrue(ShelfRelevanceFilter.isCandidateAllowed(prodApp, appsSpec))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(freeGame, appsSpec))
        // Rejects off-topic retail/auto apps on editorial Apps shelf
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(retailApp, appsSpec, isExpansionCandidate = true))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(autoApp, appsSpec, isExpansionCandidate = true))

        // 3. Top Paid Games rejects free games; Top Free Games rejects paid games
        val paidSpec = ShelfRelevanceFilter.buildSpec("top_paid_games", "Top Paid Games", true, emptyList())
        assertTrue(ShelfRelevanceFilter.isCandidateAllowed(game, paidSpec))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(freeGame, paidSpec))

        val freeSpec = ShelfRelevanceFilter.buildSpec("top_free_games", "Top Free Games", true, emptyList())
        assertTrue(ShelfRelevanceFilter.isCandidateAllowed(freeGame, freeSpec))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(game, freeSpec))

        // 4. Family shelf rejects 17+ violent shooters while admitting 9+ family games
        val familySpec = ShelfRelevanceFilter.buildSpec("games_live:family", "Have Fun With Family", true, listOf(freeGame))
        assertTrue(ShelfRelevanceFilter.isCandidateAllowed(freeGame, familySpec))
        assertFalse(ShelfRelevanceFilter.isCandidateAllowed(matureShooter, familySpec))
    }

    @Test
    fun paginationCoordinatorAdvancesAcrossPlayCursorAppleBatchAndSimilarThenTerminates() = runBlocking {
        val g1 = sampleGame("com.game.one", "One")
        val g2 = sampleGame("com.game.two", "Two")
        val g3 = sampleGame("com.game.three", "Three")
        val g4 = sampleGame("com.game.four", "Four")

        val spec = ShelfRelevanceFilter.buildSpec("games_live:test", "New Games We Love", true, listOf(g1))
        val coordinator = ShelfPaginationCoordinator(spec, maxPages = 6, maxItems = 50)

        var state = coordinator.seedInitial(
            initialApps = listOf(g1),
            initialNextPlayToken = "tok_page_2",
            hasPendingAppleItems = true
        )
        assertTrue(state.hasMore)

        // Page 2: Play cursor
        state = coordinator.loadNextPage(
            current = state,
            fetchPlayPage = { BrowsePage(apps = listOf(g1, g2), nextPageToken = null) },
            fetchAppleBatch = { listOf(g3) to false },
            fetchSimilarForSeed = { listOf(g4) }
        )
        assertEquals(listOf("com.game.one", "com.game.two"), state.apps.map { it.packageName })
        assertTrue(state.hasMore)

        // Page 3: Apple batch
        state = coordinator.loadNextPage(
            current = state,
            fetchPlayPage = { BrowsePage() },
            fetchAppleBatch = { listOf(g3) to false },
            fetchSimilarForSeed = { listOf(g4) }
        )
        assertEquals(listOf("com.game.one", "com.game.two", "com.game.three"), state.apps.map { it.packageName })
        assertTrue(state.hasMore)

        // Page 4: Seed-anchored Play similar
        state = coordinator.loadNextPage(
            current = state,
            fetchPlayPage = { BrowsePage() },
            fetchAppleBatch = null,
            fetchSimilarForSeed = { listOf(g4) }
        )
        assertEquals(listOf("com.game.one", "com.game.two", "com.game.three", "com.game.four"), state.apps.map { it.packageName })

        // Zero-progress termination when no more items exist
        state = coordinator.loadNextPage(
            current = state,
            fetchPlayPage = { BrowsePage() },
            fetchAppleBatch = null,
            fetchSimilarForSeed = { emptyList() }
        )
        assertFalse(state.hasMore)
        assertFalse(state.loadMoreError)
    }

    @Test
    fun paginationCoordinatorPreservesHasMoreAndSetsErrorOnNetworkFailure() = runBlocking {
        val g1 = sampleGame("com.game.one", "One")
        val spec = ShelfRelevanceFilter.buildSpec("top_free_games", "Top Free Games", true, listOf(g1))
        val coordinator = ShelfPaginationCoordinator(spec)

        val initial = coordinator.seedInitial(
            initialApps = listOf(g1),
            initialNextPlayToken = "tok_2"
        )
        val failed = coordinator.loadNextPage(
            current = initial,
            fetchPlayPage = { throw java.io.IOException("Offline") },
            fetchSimilarForSeed = { emptyList() }
        )
        assertTrue(failed.hasMore)
        assertTrue(failed.loadMoreError)
        assertFalse(failed.isLoadingMore)
    }
}
