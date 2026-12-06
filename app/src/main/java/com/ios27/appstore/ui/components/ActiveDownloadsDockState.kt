package com.ios27.appstore.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect

@Stable
data class TabDownloadDockSlot(
    val rectInRoot: Rect,
    val compact: Boolean = false
)

/**
 * Coordinates the 3-state Active Downloads indicator across top-level browse tabs
 * (Today, Games, Apps, Arcade): inline beside the tab title -> floating top-center
 * on scroll -> collapsed left-edge blue circle after 10s idle.
 */
@Stable
class ActiveDownloadsDockState {
    private val tabScrolled = mutableStateMapOf<Int, Boolean>()
    private val tabDockSlots = mutableStateMapOf<Int, TabDownloadDockSlot>()
    var activeTabIndex by mutableStateOf(0)

    fun updateTabScrolled(tabIndex: Int, scrolled: Boolean) {
        if (tabScrolled[tabIndex] != scrolled) {
            tabScrolled[tabIndex] = scrolled
        }
    }

    fun updateDockSlot(tabIndex: Int, rectInRoot: Rect, compact: Boolean = false) {
        val current = tabDockSlots[tabIndex]
        if (current == null ||
            kotlin.math.abs(current.rectInRoot.left - rectInRoot.left) > 1f ||
            kotlin.math.abs(current.rectInRoot.top - rectInRoot.top) > 1f ||
            kotlin.math.abs(current.rectInRoot.width - rectInRoot.width) > 1f ||
            current.compact != compact
        ) {
            tabDockSlots[tabIndex] = TabDownloadDockSlot(rectInRoot, compact)
        }
    }

    fun isScrolled(tabIndex: Int): Boolean = tabScrolled[tabIndex] == true

    fun dockSlot(tabIndex: Int): TabDownloadDockSlot? = tabDockSlots[tabIndex]
}

val LocalActiveDownloadsDockState = staticCompositionLocalOf<ActiveDownloadsDockState?> { null }
