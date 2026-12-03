package com.ios27.appstore.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.ios27.appstore.data.model.AppInfo

/**
 * GET / OPEN / UPDATE / CLOUD button. Delegates to [IosAppActionButton] while
 * keeping the existing signature 100% intact for all store callers.
 */
@Composable
fun GetButton(
    app: AppInfo,
    modifier: Modifier = Modifier,
    /** Solid iOS-blue fill with white bold text for use on white product pages. */
    prominent: Boolean = false,
    /** Frosted white fill with bold blue text for use over dark hero artwork. */
    hero: Boolean = false,
    /** Translucent Apple frosted white-text pill over dark/colored hero overlay bars. */
    heroTranslucent: Boolean = false,
    /** Compact 72x30 pill for multi-column horizontal shelves. */
    compact: Boolean = false
) {
    val variant = when {
        hero && heroTranslucent -> IosActionButtonVariant.HERO_TRANSLUCENT
        hero -> IosActionButtonVariant.HERO_FROSTED
        prominent -> IosActionButtonVariant.PRIMARY_BLUE
        else -> IosActionButtonVariant.SECONDARY_PILL
    }
    IosAppActionButton(
        app = app,
        modifier = modifier,
        variant = variant,
        compact = compact
    )
}
