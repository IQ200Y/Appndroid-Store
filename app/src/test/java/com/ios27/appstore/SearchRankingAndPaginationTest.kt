package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.emptyImmutableList
import com.ios27.appstore.data.remote.play.PlayPageToken
import com.ios27.appstore.data.remote.play.WebPlaySource
import com.ios27.appstore.data.repos.FdroidRepositoryManager
import com.ios27.appstore.ui.screens.SearchResultItem
import com.ios27.appstore.ui.screens.buildRelevanceAnchor
import com.ios27.appstore.ui.screens.isResultRelevantToQuery
import com.ios27.appstore.ui.screens.isSimilarToQueryOrAnchor
import com.ios27.appstore.ui.screens.rankAllSourcesResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankingAndPaginationTest {

    private fun makeItem(
        packageName: String,
        title: String,
        developer: String = "Dev",
        subtitle: String = "",
        source: String = "play",
        category: String = "",
        downloadCount: Long = 0L,
        ratingCount: Long = 0L
    ): SearchResultItem = SearchResultItem(
        app = AppInfo(
            packageName = packageName,
            name = title,
            developer = developer,
            summary = subtitle,
            category = category,
            source = source,
            downloadCount = downloadCount,
            ratingCount = ratingCount
        ),
        cleanTitle = title,
        subtitle = subtitle,
        developerName = developer,
        rating = 4.5f,
        ratingCountText = "",
        metadataTags = emptyImmutableList(),
        screenshots = emptyImmutableList(),
        isLandscape = false,
        inAppPurchases = false,
        priceText = ""
    )

    @Test
    fun rankAllSourcesResults_isDeterministic_deduplicatesByPackage_andPrioritizesExactMatches() {
        val mixed = listOf(
            makeItem(
                packageName = "com.random.filler",
                title = "Flashlight Pro",
                developer = "Tools Inc",
                source = "play",
                downloadCount = 50_000_000L
            ),
            makeItem(
                packageName = "com.whatsapp",
                title = "WhatsApp",
                developer = "WhatsApp LLC",
                source = "archive:uptodown",
                downloadCount = 1_000_000L
            ),
            makeItem(
                packageName = "org.foss.whatsapp.client",
                title = "WhatsApp FOSS Bridge",
                developer = "Open Source",
                source = "fdroid_repo:official"
            ),
            makeItem(
                packageName = "com.whatsapp",
                title = "WhatsApp",
                developer = "WhatsApp LLC",
                source = "play",
                downloadCount = 5_000_000_000L
            ),
            makeItem(
                packageName = "com.whatsapp.legacy",
                title = "WhatsApp Classic",
                developer = "WhatsApp LLC",
                source = "archive:aptoide",
                downloadCount = 500_000L
            )
        )

        val run1 = rankAllSourcesResults("whatsapp", mixed)
        val run2 = rankAllSourcesResults("whatsapp", mixed.reversed())

        // Deduplicated: 5 inputs -> 4 unique packages, preserving Play over Archive for com.whatsapp
        assertEquals(4, run1.size)
        assertEquals("play", run1.first().app.source)
        assertEquals("com.whatsapp", run1[0].app.packageName)

        // Strong FOSS & Archive prefix matches rank ahead of unrelated Play filler
        assertEquals("org.foss.whatsapp.client", run1[1].app.packageName)
        assertEquals("com.whatsapp.legacy", run1[2].app.packageName)
        assertEquals("com.random.filler", run1[3].app.packageName)

        // 100% deterministic regardless of input order
        assertEquals(run1.map { it.app.packageName }, run2.map { it.app.packageName })
    }

    @Test
    fun isResultRelevantToQuery_matchesEnglishAndArabic_andRejectsUnrelatedFiller() {
        val whatsappEn = makeItem("com.whatsapp", "WhatsApp Messenger", developer = "WhatsApp LLC")
        val whatsappAr = makeItem("com.whatsapp.ar", "واتساب للأعمال", developer = "Meta")
        val flashlight = makeItem("com.tools.flashlight", "Flashlight", developer = "Utility Apps")
        val calculator = makeItem("com.tools.calc", "Calculator", developer = "Math Tools")

        assertTrue(isResultRelevantToQuery("whatsapp", whatsappEn))
        assertTrue(isResultRelevantToQuery("واتساب", whatsappAr))
        assertFalse(isResultRelevantToQuery("whatsapp", flashlight))
        assertFalse(isResultRelevantToQuery("whatsapp", calculator))
        assertFalse(isResultRelevantToQuery("واتساب", flashlight))
        assertFalse(isResultRelevantToQuery("واتساب", calculator))
    }

    @Test
    fun buildRelevanceAnchor_andIsSimilarToQueryOrAnchor_acceptsRelatedPage2Apps_andRejectsUnrelated() {
        val page1 = listOf(
            makeItem("com.google.antigravity", "Google Antigravity", developer = "Google LLC", category = "Productivity"),
            makeItem("com.anthropic.claude", "Claude by Anthropic", developer = "Anthropic", category = "Productivity"),
            makeItem("com.microsoft.copilot", "Microsoft Copilot", developer = "Microsoft", category = "Productivity"),
            makeItem("com.dev.antigravity.notifier", "Antigravity Notifier: AI Agent", developer = "DevTools", category = "Productivity")
        )
        val anchor = buildRelevanceAnchor("antigravity", page1)

        // Similar Page-2 apps MUST pass
        assertTrue(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("ai.manus.app", "Manus AI: Video, Slides & Apps", developer = "Manus", category = "Productivity")
            )
        )
        assertTrue(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("com.codesnack.ide", "CodeSnack IDE: AI Coding Agent", developer = "CodeSnack", category = "Tools")
            )
        )
        assertTrue(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("com.meta.ai", "Meta AI", developer = "Meta Platforms", category = "Communication")
            )
        )
        assertTrue(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("com.happy.claude", "Happy: Codex & Claude Code", developer = "Happy Labs", category = "Tools")
            )
        )

        // Unrelated Page-2 apps MUST be rejected
        assertFalse(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("com.cdprojektred.gwent", "GWENT: The Witcher Card Game", developer = "CD PROJEKT", category = "Card")
            )
        )
        assertFalse(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("com.angel.thechosen", "The Chosen", developer = "Come and See", category = "Entertainment")
            )
        )
        assertFalse(
            isSimilarToQueryOrAnchor(
                anchor,
                makeItem("gov.nasa", "NASA", developer = "NASA", category = "Education")
            )
        )

        // Arabic query support
        val arPage1 = listOf(
            makeItem("com.whatsapp", "واتساب ماسنجر", developer = "WhatsApp LLC", category = "Communication")
        )
        val arAnchor = buildRelevanceAnchor("واتساب", arPage1)
        assertTrue(
            isSimilarToQueryOrAnchor(
                arAnchor,
                makeItem("com.whatsapp.w4b", "واتساب للأعمال", developer = "WhatsApp LLC", category = "Business")
            )
        )
        assertFalse(
            isSimilarToQueryOrAnchor(
                arAnchor,
                makeItem("com.cdprojektred.gwent", "GWENT: The Witcher Card Game", developer = "CD PROJEKT", category = "Card")
            )
        )
    }

    @Test
    fun webPlaySource_searchTokens_encodeDecodeOrigins_andGuardRepeatingCursorLoop() {
        val authTok = WebPlaySource.encodeSearchToken(WebPlaySource.SEARCH_TOKEN_AUTH, "b1", "https://play.google.com/next?p=2")
        val webTok = WebPlaySource.encodeSearchToken(WebPlaySource.SEARCH_TOKEN_WEB, "b2", "https://play.google.com/next?p=3")
        val ukTok = WebPlaySource.encodeSearchToken(WebPlaySource.SEARCH_TOKEN_UK, "b3", "https://play.google.com/next?p=4")

        assertEquals(Triple("search_auth", "b1", "https://play.google.com/next?p=2"), PlayPageToken.decode(authTok))
        assertEquals(Triple("search_web", "b2", "https://play.google.com/next?p=3"), PlayPageToken.decode(webTok))
        assertEquals(Triple("search_uk", "b3", "https://play.google.com/next?p=4"), PlayPageToken.decode(ukTok))

        // Repeating cursor loop guard: nextUrl == previousPageUrl -> null
        assertNull(
            WebPlaySource.encodeSearchToken(
                originKind = WebPlaySource.SEARCH_TOKEN_WEB,
                cursorId = "b2",
                nextPageUrl = "https://play.google.com/next?p=3",
                previousPageUrl = "https://play.google.com/next?p=3"
            )
        )
        // Blank URL -> null
        assertNull(WebPlaySource.encodeSearchToken(WebPlaySource.SEARCH_TOKEN_WEB, "b2", "   "))
    }

    @Test
    fun fdroidPagedSlice_advancesOffsetByRawRowsRead_evenWhenDuplicatesCollapse() {
        // 4 raw rows fetched for limit=3 (so hasMore=true), where page rows contain duplicate "org.app.a"
        val rawRows = listOf("org.app.a", "org.app.a", "org.app.b", "org.app.c")
        val (deduped, nextOffset, hasMore) = FdroidRepositoryManager.buildPagedSlice(
            rawRows = rawRows,
            offset = 10,
            limit = 3,
            keySelector = { it }
        )
        assertEquals(listOf("org.app.a", "org.app.b"), deduped)
        assertEquals(13, nextOffset) // Advanced by 3 raw rows, NOT 2 deduped items!
        assertTrue(hasMore)

        // Final short page (2 raw rows < limit 3 -> hasMore=false, nextOffset = 13 + 2 = 15)
        val (lastDeduped, finalOffset, lastHasMore) = FdroidRepositoryManager.buildPagedSlice(
            rawRows = listOf("org.app.c", "org.app.c"),
            offset = nextOffset,
            limit = 3,
            keySelector = { it }
        )
        assertEquals(listOf("org.app.c"), lastDeduped)
        assertEquals(15, finalOffset)
        assertFalse(lastHasMore)
    }
}
