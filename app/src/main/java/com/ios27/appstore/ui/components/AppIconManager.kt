package com.ios27.appstore.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.ios27.appstore.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The 12 selectable launcher icons, each backed by an `<activity-alias>` in the manifest. */
enum class AppIconOption(
    val aliasClassName: String,
    @DrawableRes val previewRes: Int
) {
    DEFAULT("com.ios27.appstore.AppIconDefault", R.drawable.app_icon_preview_1),
    DARK("com.ios27.appstore.AppIconDark", R.drawable.app_icon_preview_2),
    BODY("com.ios27.appstore.AppIconBody", R.drawable.app_icon_preview_3),
    LETTER_A("com.ios27.appstore.AppIconLetterA", R.drawable.app_icon_preview_4),
    SHIELD("com.ios27.appstore.AppIconShield", R.drawable.app_icon_preview_5),
    CLOUD("com.ios27.appstore.AppIconCloud", R.drawable.app_icon_preview_6),
    METAL("com.ios27.appstore.AppIconMetal", R.drawable.app_icon_preview_7),
    CHRISTMAS("com.ios27.appstore.AppIconChristmas", R.drawable.app_icon_preview_8),
    APP_STORE_BLUE("com.ios27.appstore.AppIconAppStoreBlue", R.drawable.app_icon_preview_9),
    APP_STORE_DARK("com.ios27.appstore.AppIconAppStoreDark", R.drawable.app_icon_preview_10),
    PLAY_BLUE("com.ios27.appstore.AppIconPlayBlue", R.drawable.app_icon_preview_11),
    PLAY_DARK("com.ios27.appstore.AppIconPlayDark", R.drawable.app_icon_preview_12)
}

/**
 * Switches the real Android launcher icon by toggling `<activity-alias>` components.
 * `MainActivity` itself is never touched.
 */
object AppIconManager {
    private const val PREFS = "app_icon_prefs"
    private const val KEY_SELECTED = "selected_icon"

    private val _current = MutableStateFlow(AppIconOption.DEFAULT)
    val current: StateFlow<AppIconOption> = _current.asStateFlow()

    private fun component(context: Context, option: AppIconOption) =
        ComponentName(context.packageName, option.aliasClassName)

    /** Returns the alias that is genuinely enabled (manifest default = [AppIconOption.DEFAULT]). */
    fun getCurrentIcon(context: Context): AppIconOption {
        val pm = context.packageManager
        val explicit = AppIconOption.entries.firstOrNull { option ->
            runCatching {
                pm.getComponentEnabledSetting(component(context, option))
            }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        return explicit ?: AppIconOption.DEFAULT
    }

    /** Syncs the reactive state with the real package state. Safe to call repeatedly. */
    fun refresh(context: Context) {
        _current.value = getCurrentIcon(context.applicationContext)
    }

    fun setAppIcon(context: Context, target: AppIconOption) {
        val appContext = context.applicationContext
        if (target == getCurrentIcon(appContext)) {
            _current.value = target
            return
        }
        val pm = appContext.packageManager

        // 1) Enable the target FIRST so the app always has a launcher entry.
        pm.setComponentEnabledSetting(
            component(appContext, target),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        // 2) Disable every other alias that isn't already explicitly disabled.
        AppIconOption.entries.filter { it != target }.forEach { other ->
            val cn = component(appContext, other)
            val state = pm.getComponentEnabledSetting(cn)
            if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    cn,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }

        // 3) Persist + publish.
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED, target.name)
            .apply()
        _current.value = target
    }
}
