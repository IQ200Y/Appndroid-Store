package com.ios27.appstore.data.download

import android.content.Context
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppLanguageManager

/**
 * Formats smoothed download ETA values into human-readable localized strings for both
 * detailed inline UI (App Detail Hero Header) and compact UI (Download Queue & Notifications).
 */
object DownloadEtaFormatter {

    data class EtaParts(
        val hours: Long,
        val minutes: Long,
        val seconds: Long
    )

    fun decompose(etaSeconds: Long): EtaParts {
        val clamped = etaSeconds.coerceAtLeast(1L)
        val hours = clamped / 3600L
        val minutes = (clamped % 3600L) / 60L
        val seconds = clamped % 60L
        return EtaParts(hours = hours, minutes = minutes, seconds = seconds)
    }

    /**
     * Detailed localized ETA string for the App Detail Hero Header, e.g.:
     * - `"1 hr, 12 min remaining"`
     * - `"1 hr remaining"`
     * - `"1 min, 24 sec remaining"`
     * - `"2 min remaining"`
     * - `"45 sec remaining"`
     */
    fun formatDetailed(context: Context, etaSeconds: Long): String {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val parts = decompose(etaSeconds)
        return when {
            parts.hours > 0L && parts.minutes > 0L ->
                locCtx.getString(R.string.download_eta_hr_min_remaining, parts.hours, parts.minutes)
            parts.hours > 0L ->
                locCtx.getString(R.string.download_eta_hr_remaining, parts.hours)
            parts.minutes > 0L && parts.seconds > 0L ->
                locCtx.getString(R.string.download_eta_min_sec_remaining, parts.minutes, parts.seconds)
            parts.minutes > 0L ->
                locCtx.getString(R.string.download_eta_min_remaining, parts.minutes)
            else ->
                locCtx.getString(R.string.download_eta_sec_remaining, parts.seconds)
        }
    }

    /**
     * Compact localized ETA string for Download Queue rows and system download notifications, e.g.:
     * - `"1h 12m left"`
     * - `"1h left"`
     * - `"1m 24s left"`
     * - `"2m left"`
     * - `"45s left"`
     */
    fun formatCompact(context: Context, etaSeconds: Long): String {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        val parts = decompose(etaSeconds)
        return when {
            parts.hours > 0L && parts.minutes > 0L ->
                locCtx.getString(R.string.download_eta_compact_hr_min, parts.hours, parts.minutes)
            parts.hours > 0L ->
                locCtx.getString(R.string.download_eta_compact_hr, parts.hours)
            parts.minutes > 0L && parts.seconds > 0L ->
                locCtx.getString(R.string.download_eta_compact_min_sec, parts.minutes, parts.seconds)
            parts.minutes > 0L ->
                locCtx.getString(R.string.download_eta_compact_min, parts.minutes)
            else ->
                locCtx.getString(R.string.download_eta_compact_sec, parts.seconds)
        }
    }

    /** Pure JVM-testable detailed formatter mirroring [formatDetailed] rules with default English templates. */
    fun formatDetailedFallback(etaSeconds: Long): String {
        val parts = decompose(etaSeconds)
        return when {
            parts.hours > 0L && parts.minutes > 0L -> "${parts.hours} hr, ${parts.minutes} min remaining"
            parts.hours > 0L -> "${parts.hours} hr remaining"
            parts.minutes > 0L && parts.seconds > 0L -> "${parts.minutes} min, ${parts.seconds} sec remaining"
            parts.minutes > 0L -> "${parts.minutes} min remaining"
            else -> "${parts.seconds} sec remaining"
        }
    }

    /** Pure JVM-testable compact formatter mirroring [formatCompact] rules with default English templates. */
    fun formatCompactFallback(etaSeconds: Long): String {
        val parts = decompose(etaSeconds)
        return when {
            parts.hours > 0L && parts.minutes > 0L -> "${parts.hours}h ${parts.minutes}m left"
            parts.hours > 0L -> "${parts.hours}h left"
            parts.minutes > 0L && parts.seconds > 0L -> "${parts.minutes}m ${parts.seconds}s left"
            parts.minutes > 0L -> "${parts.minutes}m left"
            else -> "${parts.seconds}s left"
        }
    }
}
