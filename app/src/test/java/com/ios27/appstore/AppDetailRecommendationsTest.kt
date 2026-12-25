package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.repository.AppDetailRepository
import com.ios27.appstore.data.repository.isSameDeveloper
import com.ios27.appstore.data.repository.normalizeDeveloperIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDetailRecommendationsTest {

    private fun app(pkg: String, name: String, dev: String, cat: String = "Productivity"): AppInfo =
        AppInfo(
            packageName = pkg,
            name = name,
            developer = dev,
            category = cat
        )

    @Test
    fun isSameDeveloper_matchesNormalizedLegalVariants_andRejectsThirdPartiesAndBlanks() {
        assertEquals("google", normalizeDeveloperIdentity("Google LLC"))
        assertEquals("google", normalizeDeveloperIdentity("Google Inc."))
        assertEquals("google", normalizeDeveloperIdentity("Google"))

        assertTrue(isSameDeveloper("Google LLC", "Google LLC"))
        assertTrue(isSameDeveloper("Google LLC", "Google Inc."))
        assertTrue(isSameDeveloper("Google LLC", "Google"))
        assertTrue(isSameDeveloper("Meta Platforms, Inc.", "Meta Platforms LLC"))

        assertFalse(isSameDeveloper("Google LLC", "Zeely, Inc."))
        assertFalse(isSameDeveloper("Google LLC", "Meeting.ai"))
        assertFalse(isSameDeveloper("Google LLC", "Orion Notes"))
        assertFalse(isSameDeveloper("Google LLC", "Google Tools Helper"))
        assertFalse(isSameDeveloper("Google LLC", ""))
        assertFalse(isSameDeveloper("", "Google LLC"))
    }

    @Test
    fun cleanRecommendationCatalogs_filtersPollution_excludesCurrentAndSameDev_andNeverBackfillsEmptySimilar() {
        val currentPkg = "com.google.antigravity"
        val rawDev = listOf(
            app(currentPkg, "Google Antigravity", "Google LLC"),
            app("com.google.android.apps.gemini", "Google Gemini", "Google LLC"),
            app("com.google.android.gm", "Gmail", "Google Inc."),
            app("com.zeely.app", "Zeely", "Zeely, Inc."),
            app("ai.meeting.app", "Meeting.ai", "Meeting.ai"),
            app("com.orion.notes", "Orion Notes", "")
        )
        val rawSim = listOf(
            app(currentPkg, "Google Antigravity", "Google LLC"),
            app("com.google.android.apps.docs.editors.sheets", "Google Sheets", "Google LLC"),
            app("com.google.android.apps.docs", "Google Drive", "Google LLC"),
            app("com.anthropic.claude", "Claude by Anthropic", "Anthropic"),
            app("com.openai.chatgpt", "ChatGPT", "OpenAI")
        )

        val (cleanDev, cleanSim) = AppDetailRepository.cleanRecommendationCatalogs(
            currentPackage = currentPkg,
            targetDeveloper = "Google LLC",
            moreByDeveloper = rawDev,
            youMightAlsoLike = rawSim,
            strictDeveloperCheck = true
        )

        assertEquals(
            listOf("com.google.android.apps.gemini", "com.google.android.gm"),
            cleanDev.map { it.packageName }
        )
        assertEquals(
            listOf("com.anthropic.claude", "com.openai.chatgpt"),
            cleanSim.map { it.packageName }
        )

        // When Play returns no real Similar Apps cluster, Similar list stays empty (zero category backfill)
        val (_, emptySim) = AppDetailRepository.cleanRecommendationCatalogs(
            currentPackage = currentPkg,
            targetDeveloper = "Google LLC",
            moreByDeveloper = rawDev,
            youMightAlsoLike = emptyList(),
            strictDeveloperCheck = true
        )
        assertTrue(emptySim.isEmpty())
    }

    @Test
    fun isDeveloperCluster_distinguishesDeveloperPortfolioFromSimilarApps() {
        val devClusterApps = listOf(
            app("com.google.a", "App A", "Google LLC"),
            app("com.google.b", "App B", "Google Inc."),
            app("com.google.c", "App C", "Google")
        )
        assertTrue(
            AppDetailRepository.isDeveloperCluster(
                clusterTitle = "More by Google LLC",
                apps = devClusterApps,
                developerName = "Google LLC"
            )
        )
        assertTrue(
            AppDetailRepository.isDeveloperCluster(
                clusterTitle = "",
                apps = devClusterApps,
                developerName = "Google LLC"
            )
        )

        val similarClusterApps = listOf(
            app("com.anthropic.claude", "Claude", "Anthropic"),
            app("com.openai.chatgpt", "ChatGPT", "OpenAI"),
            app("ai.perplexity.app", "Perplexity", "PerplexityAI")
        )
        assertFalse(
            AppDetailRepository.isDeveloperCluster(
                clusterTitle = "Similar apps",
                apps = similarClusterApps,
                developerName = "Google LLC"
            )
        )
    }
}
