package com.ios27.appstore.data.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Persisted preferences for Appndroid Store's customizable Battery Saver mode.
 * Operates with zero special Android permissions by listening only to system
 * battery and PowerManager sticky/state broadcasts.
 */
@Immutable
data class BatterySaverSettings(
    val manualEnabled: Boolean = false,
    val autoEnabled: Boolean = true,
    val thresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT,
    val followSystemBatterySaver: Boolean = true,
    val disableLiquidGlassBlur: Boolean = true,
    val disableDropletAndChromaticEffects: Boolean = true,
    val disableVideoAutoplay: Boolean = true,
    val reduceAnimations: Boolean = true,
    val limitConcurrentDownloadsToOne: Boolean = true,
    val pauseBackgroundChecks: Boolean = true
) {
    companion object {
        const val MIN_THRESHOLD_PERCENT = 5
        const val MAX_THRESHOLD_PERCENT = 50
        const val STEP_PERCENT = 5
        const val DEFAULT_THRESHOLD_PERCENT = 20

        fun clampThreshold(percent: Int): Int {
            val snapped = ((percent.toFloat() / STEP_PERCENT).roundToInt()) * STEP_PERCENT
            return snapped.coerceIn(MIN_THRESHOLD_PERCENT, MAX_THRESHOLD_PERCENT)
        }
    }
}

enum class BatterySaverActivationReason {
    NONE,
    MANUAL,
    LOW_BATTERY,
    SYSTEM_POWER_SAVE
}

@Immutable
data class BatterySaverRuntimeState(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val isSystemPowerSaveMode: Boolean = false,
    val settings: BatterySaverSettings = BatterySaverSettings(),
    val isActive: Boolean = false,
    val activationReason: BatterySaverActivationReason = BatterySaverActivationReason.NONE
) {
    val shouldDisableLiquidGlassBlur: Boolean
        get() = isActive && settings.disableLiquidGlassBlur

    val shouldDisableDropletAndChromaticEffects: Boolean
        get() = isActive && settings.disableDropletAndChromaticEffects

    val shouldDisableVideoAutoplay: Boolean
        get() = isActive && settings.disableVideoAutoplay

    val shouldReduceAnimations: Boolean
        get() = isActive && settings.reduceAnimations

    val shouldLimitConcurrentDownloadsToOne: Boolean
        get() = isActive && settings.limitConcurrentDownloadsToOne

    val shouldPauseBackgroundChecks: Boolean
        get() = isActive && settings.pauseBackgroundChecks
}

/**
 * Pure state resolver mapping current battery telemetry + user settings into the
 * effective [BatterySaverRuntimeState].
 */
fun computeBatterySaverRuntimeState(
    batteryPercent: Int,
    isCharging: Boolean,
    isSystemPowerSaveMode: Boolean,
    settings: BatterySaverSettings
): BatterySaverRuntimeState {
    val clampedBattery = batteryPercent.coerceIn(0, 100)
    val clampedSettings = settings.copy(
        thresholdPercent = BatterySaverSettings.clampThreshold(settings.thresholdPercent)
    )
    val lowBatteryTriggered = clampedSettings.autoEnabled &&
        !isCharging &&
        clampedBattery <= clampedSettings.thresholdPercent
    val systemPowerSaveTriggered = clampedSettings.followSystemBatterySaver && isSystemPowerSaveMode

    val reason = when {
        clampedSettings.manualEnabled -> BatterySaverActivationReason.MANUAL
        systemPowerSaveTriggered -> BatterySaverActivationReason.SYSTEM_POWER_SAVE
        lowBatteryTriggered -> BatterySaverActivationReason.LOW_BATTERY
        else -> BatterySaverActivationReason.NONE
    }
    return BatterySaverRuntimeState(
        batteryPercent = clampedBattery,
        isCharging = isCharging,
        isSystemPowerSaveMode = isSystemPowerSaveMode,
        settings = clampedSettings,
        isActive = reason != BatterySaverActivationReason.NONE,
        activationReason = reason
    )
}

val LocalBatterySaverState = compositionLocalOf { BatterySaverRuntimeState() }

object BatterySaverManager {
    private const val PREFS_NAME = "battery_saver_prefs"
    private const val KEY_MANUAL_ENABLED = "manual_enabled"
    private const val KEY_AUTO_ENABLED = "auto_enabled"
    private const val KEY_THRESHOLD_PERCENT = "threshold_percent"
    private const val KEY_FOLLOW_SYSTEM = "follow_system_battery_saver"
    private const val KEY_DISABLE_BLUR = "disable_liquid_glass_blur"
    private const val KEY_DISABLE_DROPLET = "disable_droplet_and_chromatic"
    private const val KEY_DISABLE_VIDEO = "disable_video_autoplay"
    private const val KEY_REDUCE_ANIM = "reduce_animations"
    private const val KEY_LIMIT_DOWNLOADS = "limit_concurrent_downloads"
    private const val KEY_PAUSE_BG = "pause_background_checks"

    private val lock = Any()
    @Volatile
    private var initialized = false
    private var appContext: Context? = null
    private var receiverRegistered = false
    private var lastBatteryPercent: Int = 100
    private var lastIsCharging: Boolean = false
    private var lastSystemPowerSave: Boolean = false

    private val _state = MutableStateFlow(BatterySaverRuntimeState())
    val state: StateFlow<BatterySaverRuntimeState> = _state.asStateFlow()

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val ctx = context?.applicationContext ?: appContext ?: return
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    synchronized(lock) {
                        applyBatteryIntentLocked(intent)
                        publishLocked()
                    }
                }

                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    synchronized(lock) {
                        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                        lastSystemPowerSave = pm?.isPowerSaveMode == true
                        publishLocked()
                    }
                }
            }
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            appContext = appCtx
            val loadedSettings = readSettingsFromPrefs(appCtx)
            if (!initialized) {
                initialized = true
                readCurrentTelemetryLocked(appCtx)
                registerReceiverLocked(appCtx)
            } else {
                readCurrentTelemetryLocked(appCtx)
            }
            _state.value = computeBatterySaverRuntimeState(
                batteryPercent = lastBatteryPercent,
                isCharging = lastIsCharging,
                isSystemPowerSaveMode = lastSystemPowerSave,
                settings = loadedSettings
            )
        }
    }

    fun refreshTelemetry(context: Context) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            appContext = appCtx
            readCurrentTelemetryLocked(appCtx)
            publishLocked()
        }
    }

    fun updateSettings(context: Context, transform: (BatterySaverSettings) -> BatterySaverSettings) {
        val appCtx = context.applicationContext
        synchronized(lock) {
            appContext = appCtx
            val current = _state.value.settings
            val updated = transform(current).let {
                it.copy(thresholdPercent = BatterySaverSettings.clampThreshold(it.thresholdPercent))
            }
            persistSettings(appCtx, updated)
            _state.value = computeBatterySaverRuntimeState(
                batteryPercent = lastBatteryPercent,
                isCharging = lastIsCharging,
                isSystemPowerSaveMode = lastSystemPowerSave,
                settings = updated
            )
        }
    }

    @VisibleForTesting
    internal fun setStateForTest(
        batteryPercent: Int = 100,
        isCharging: Boolean = false,
        isSystemPowerSaveMode: Boolean = false,
        settings: BatterySaverSettings = BatterySaverSettings()
    ) {
        synchronized(lock) {
            lastBatteryPercent = batteryPercent.coerceIn(0, 100)
            lastIsCharging = isCharging
            lastSystemPowerSave = isSystemPowerSaveMode
            _state.value = computeBatterySaverRuntimeState(
                batteryPercent = lastBatteryPercent,
                isCharging = lastIsCharging,
                isSystemPowerSaveMode = lastSystemPowerSave,
                settings = settings
            )
        }
    }

    @VisibleForTesting
    internal fun resetForTest() {
        synchronized(lock) {
            lastBatteryPercent = 100
            lastIsCharging = false
            lastSystemPowerSave = false
            _state.value = BatterySaverRuntimeState()
        }
    }

    private fun registerReceiverLocked(appCtx: Context) {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun readCurrentTelemetryLocked(appCtx: Context) {
        val batteryIntent = runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.getOrNull()
        if (batteryIntent != null) {
            applyBatteryIntentLocked(batteryIntent)
        } else {
            val bm = appCtx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val capacity = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (capacity in 0..100) {
                lastBatteryPercent = capacity
            }
            lastIsCharging = bm?.isCharging == true
        }
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        lastSystemPowerSave = pm?.isPowerSaveMode == true
    }

    private fun applyBatteryIntentLocked(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            lastBatteryPercent = ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        }
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        lastIsCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
    }

    private fun publishLocked() {
        val currentSettings = _state.value.settings
        _state.value = computeBatterySaverRuntimeState(
            batteryPercent = lastBatteryPercent,
            isCharging = lastIsCharging,
            isSystemPowerSaveMode = lastSystemPowerSave,
            settings = currentSettings
        )
    }

    private fun readSettingsFromPrefs(context: Context): BatterySaverSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return BatterySaverSettings(
            manualEnabled = prefs.getBoolean(KEY_MANUAL_ENABLED, false),
            autoEnabled = prefs.getBoolean(KEY_AUTO_ENABLED, true),
            thresholdPercent = BatterySaverSettings.clampThreshold(
                prefs.getInt(KEY_THRESHOLD_PERCENT, BatterySaverSettings.DEFAULT_THRESHOLD_PERCENT)
            ),
            followSystemBatterySaver = prefs.getBoolean(KEY_FOLLOW_SYSTEM, true),
            disableLiquidGlassBlur = prefs.getBoolean(KEY_DISABLE_BLUR, true),
            disableDropletAndChromaticEffects = prefs.getBoolean(KEY_DISABLE_DROPLET, true),
            disableVideoAutoplay = prefs.getBoolean(KEY_DISABLE_VIDEO, true),
            reduceAnimations = prefs.getBoolean(KEY_REDUCE_ANIM, true),
            limitConcurrentDownloadsToOne = prefs.getBoolean(KEY_LIMIT_DOWNLOADS, true),
            pauseBackgroundChecks = prefs.getBoolean(KEY_PAUSE_BG, true)
        )
    }

    private fun persistSettings(context: Context, settings: BatterySaverSettings) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MANUAL_ENABLED, settings.manualEnabled)
            .putBoolean(KEY_AUTO_ENABLED, settings.autoEnabled)
            .putInt(KEY_THRESHOLD_PERCENT, settings.thresholdPercent)
            .putBoolean(KEY_FOLLOW_SYSTEM, settings.followSystemBatterySaver)
            .putBoolean(KEY_DISABLE_BLUR, settings.disableLiquidGlassBlur)
            .putBoolean(KEY_DISABLE_DROPLET, settings.disableDropletAndChromaticEffects)
            .putBoolean(KEY_DISABLE_VIDEO, settings.disableVideoAutoplay)
            .putBoolean(KEY_REDUCE_ANIM, settings.reduceAnimations)
            .putBoolean(KEY_LIMIT_DOWNLOADS, settings.limitConcurrentDownloadsToOne)
            .putBoolean(KEY_PAUSE_BG, settings.pauseBackgroundChecks)
            .apply()
    }
}
