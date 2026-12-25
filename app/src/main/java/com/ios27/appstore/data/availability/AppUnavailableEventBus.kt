package com.ios27.appstore.data.availability

import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight global event bus for presenting the single root-hosted
 * [com.ios27.appstore.ui.components.AppUnavailableSheet] whenever a user-initiated
 * download fails on ANY screen (`Search`, `Today`, `Games`, `Apps`, `Arcade`, `AppDetailScreen`)
 * because no downloadable APK exists across Google Play or fallback mirrors.
 */
object AppUnavailableEventBus {

    private val _pendingUnavailableApp = MutableStateFlow<WatchedAppEntry?>(null)
    val pendingUnavailableApp: StateFlow<WatchedAppEntry?> = _pendingUnavailableApp.asStateFlow()

    fun emit(entry: WatchedAppEntry) {
        _pendingUnavailableApp.value = entry
    }

    fun dismiss() {
        _pendingUnavailableApp.value = null
    }

    /**
     * Deterministic classifier for APK unavailability failures across both single-mirror
     * and multi-mirror `Mirror: Auto` chains (e.g., `"Download failed: Play:AppNotSupported | APKPure:HTTP 404 | Uptodown:timeout"`).
     *
     * Evaluation order:
     * 1. Hard Exclusions: user cancel/pause, network-policy blocks, storage full, post-download install failures.
     * 2. Positive Unavailability Signals (checked BEFORE pure network/timeout exclusions so a trailing
     *    mirror timeout in `Mirror: Auto` never disqualifies an already-confirmed Play/HTTP 404 unavailability).
     * 3. Pure Offline / Network Failure fallback -> `false`.
     */
    fun isStrictlyApkUnavailableError(rawMessage: String?): Boolean {
        val msg = rawMessage?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (msg.isEmpty()) return false

        // Never intercept single manually-selected third-party mirror failures
        // (e.g., "Not available on Aptoide") with the global "Not Available Yet" sheet.
        // Only Google Play or Mirror: Auto multi-mirror failures should trigger it.
        val singleMirrorFailurePrefixes = listOf(
            "not available on aptoide",
            "not available on uptodown",
            "not available on apkcombo",
            "not available on apkpure",
            "not available on f-droid",
            "not available on izzyondroid",
            "not available on apkmirror"
        )
        if (singleMirrorFailurePrefixes.any { msg.startsWith(it) }) return false

        val hardExcludedTokens = listOf(
            "cancel",
            "paused",
            "wifi only",
            "wi-fi",
            "mobile data",
            "enospc",
            "no space",
            "storage full",
            "insufficient storage",
            "install_failed",
            "signature",
            "certificate",
            "parse",
            "abi",
            "incompatible",
            "corrupt",
            "verification"
        )
        if (hardExcludedTokens.any { msg.contains(it) }) return false

        val positiveUnavailableSignals = listOf(
            "appnotsupported",
            "not available",
            "http 404",
            "404",
            "http 403",
            "item not found",
            "not found",
            "no downloadable",
            "no apk found",
            "no apk url available",
            "no apk files supplied",
            "no mirror",
            "no candidate",
            "no match",
            "no file",
            "returned 0 files",
            "no install files returned",
            "empty delivery",
            "delivery failed",
            "unreleased",
            "pre-register",
            "region",
            "not supported",
            "unavailable",
            "versioncode=0"
        )
        if (positiveUnavailableSignals.any { msg.contains(it) }) return true

        return false
    }
}
