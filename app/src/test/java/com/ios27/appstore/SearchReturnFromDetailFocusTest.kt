package com.ios27.appstore

import com.ios27.appstore.ui.screens.SearchMode
import com.ios27.appstore.ui.screens.evaluateAutoFocusToken
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchReturnFromDetailFocusTest {

    @Test
    fun returningFromAppDetailWithAlreadyHandledTokenNeverReopensTyping() {
        val decision = evaluateAutoFocusToken(
            token = 1L,
            lastHandledToken = 1L,
            autoFocusEnabled = true,
            currentMode = SearchMode.Results
        )
        assertFalse(decision.markHandled)
        assertFalse(decision.shouldFocusSearchBar)
    }

    @Test
    fun newTokenWhileAlreadyViewingResultsOrSearchingNeverHijacksToTyping() {
        val inResults = evaluateAutoFocusToken(
            token = 2L,
            lastHandledToken = 0L,
            autoFocusEnabled = true,
            currentMode = SearchMode.Results
        )
        assertTrue(inResults.markHandled)
        assertFalse(inResults.shouldFocusSearchBar)

        val inSearching = evaluateAutoFocusToken(
            token = 3L,
            lastHandledToken = 2L,
            autoFocusEnabled = true,
            currentMode = SearchMode.Searching
        )
        assertTrue(inSearching.markHandled)
        assertFalse(inSearching.shouldFocusSearchBar)

        val inDrillDown = evaluateAutoFocusToken(
            token = 4L,
            lastHandledToken = 3L,
            autoFocusEnabled = true,
            currentMode = SearchMode.CategoryDrillDown
        )
        assertTrue(inDrillDown.markHandled)
        assertFalse(inDrillDown.shouldFocusSearchBar)
    }

    @Test
    fun tappingSearchTabInIdleBrowseStillAutoFocusesWhenEnabled() {
        val enabled = evaluateAutoFocusToken(
            token = 1L,
            lastHandledToken = 0L,
            autoFocusEnabled = true,
            currentMode = SearchMode.IdleBrowse
        )
        assertTrue(enabled.markHandled)
        assertTrue(enabled.shouldFocusSearchBar)

        val disabled = evaluateAutoFocusToken(
            token = 2L,
            lastHandledToken = 1L,
            autoFocusEnabled = false,
            currentMode = SearchMode.IdleBrowse
        )
        assertTrue(disabled.markHandled)
        assertFalse(disabled.shouldFocusSearchBar)
    }
}
