@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.ios27.appstore.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Shared-transition keys. W5 call sites (HeroCard / ChartRow) and W6 targets
 * (ArticleScreen / AppDetailScreen) MUST use the same key strings for a pair to
 * match inside a single [SharedTransitionScope].
 */
object SharedKeys {
    fun storyHero(id: String) = "story-hero-$id"
    fun storyTitle(id: String) = "story-title-$id"
    fun appIcon(pkg: String) = "app-icon-$pkg"
    fun appTitle(pkg: String) = "app-title-$pkg"
    fun appGet(pkg: String) = "app-get-$pkg"
}

/** Provided by W7 inside every `SharedTransitionLayout` composable destination. */
val LocalSharedTransitionScope: ProvidableCompositionLocal<SharedTransitionScope?> =
    staticCompositionLocalOf { null }

/** Provided by W7 inside every NavHost `composable {}` entry. */
val LocalNavAnimatedVisibilityScope: ProvidableCompositionLocal<AnimatedVisibilityScope?> =
    staticCompositionLocalOf { null }

/**
 * Tags a hero image or title with [key] using `sharedBounds` (best for text and
 * images whose size changes between screens). No-op when either scope is absent,
 * so all components remain safe to use outside a shared-transition layout.
 *
 * Non-shared size/padding modifiers must be placed BEFORE this modifier.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedHero(key: String): Modifier {
    if (!LocalTabActive.current) return this
    val sharedTransitionScope = LocalSharedTransitionScope.current
    val animatedVisibilityScope = LocalNavAnimatedVisibilityScope.current
    return if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            this@sharedHero.sharedBounds(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        this
    }
}

/**
 * Tags a compact, identically-sized element (app icon / GET button) with [key]
 * using `sharedElement`. No-op when either scope is absent.
 *
 * Non-shared size/padding modifiers must be placed BEFORE this modifier.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedAppElement(key: String): Modifier {
    if (!LocalTabActive.current) return this
    val sharedTransitionScope = LocalSharedTransitionScope.current
    val animatedVisibilityScope = LocalNavAnimatedVisibilityScope.current
    return if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            this@sharedAppElement.sharedElement(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        this
    }
}
