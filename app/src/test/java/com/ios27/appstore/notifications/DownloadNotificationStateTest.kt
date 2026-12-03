package com.ios27.appstore.notifications

import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import kotlin.math.roundToLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNotificationStateTest {

    @Test
    fun formatProgressTextFormatsDeterminateDownloadWithTotalBytes() {
        val mb = 1024L * 1024L
        val progress = InstallProgress(
            packageName = "com.spotify.music",
            phase = InstallPhase.DOWNLOADING,
            progress = 0.48f,
            bytesDownloaded = (31.2 * mb).roundToLong(),
            totalBytes = (65.0 * mb).roundToLong()
        )
        assertEquals(
            "Downloading · 48% (31.2 / 65.0 MB)",
            DownloadNotificationHelper.formatProgressText(progress)
        )
        assertFalse(DownloadNotificationHelper.isIndeterminateProgress(progress))
    }

    @Test
    fun formatProgressTextHandlesConnectingIndeterminatePausedAndInstalling() {
        val mb = 1024L * 1024L
        val connecting = InstallProgress(
            packageName = "org.telegram.messenger",
            phase = InstallPhase.CONNECTING,
            progress = 0f
        )
        assertEquals("Connecting...", DownloadNotificationHelper.formatProgressText(connecting))
        assertTrue(DownloadNotificationHelper.isIndeterminateProgress(connecting))

        val indeterminateDownloading = InstallProgress(
            packageName = "org.telegram.messenger",
            phase = InstallPhase.DOWNLOADING,
            progress = 0f,
            bytesDownloaded = 0L,
            totalBytes = 0L
        )
        assertEquals("Connecting...", DownloadNotificationHelper.formatProgressText(indeterminateDownloading))
        assertTrue(DownloadNotificationHelper.isIndeterminateProgress(indeterminateDownloading))

        val unknownTotalWithBytes = InstallProgress(
            packageName = "org.telegram.messenger",
            phase = InstallPhase.DOWNLOADING,
            progress = 0f,
            bytesDownloaded = (12.4 * mb).roundToLong(),
            totalBytes = 0L
        )
        assertEquals("Downloading · 12.4 MB", DownloadNotificationHelper.formatProgressText(unknownTotalWithBytes))
        assertTrue(DownloadNotificationHelper.isIndeterminateProgress(unknownTotalWithBytes))

        val paused = InstallProgress(
            packageName = "org.telegram.messenger",
            phase = InstallPhase.PAUSED,
            progress = 0.48f
        )
        assertEquals("Paused · 48%", DownloadNotificationHelper.formatProgressText(paused))
        assertFalse(DownloadNotificationHelper.isIndeterminateProgress(paused))

        val installing = InstallProgress(
            packageName = "org.telegram.messenger",
            phase = InstallPhase.INSTALLING,
            progress = 1f
        )
        assertEquals("Installing...", DownloadNotificationHelper.formatProgressText(installing))
        assertTrue(DownloadNotificationHelper.isIndeterminateProgress(installing))
    }

    @Test
    fun throttlerGatesContinuousDownloadingAt500msAndEmitsPhaseChangesImmediately() {
        val throttler = DownloadNotificationThrottler(minIntervalMs = 500L)
        val pkg = "com.spotify.music"
        val other = "com.discord"

        assertTrue(throttler.shouldEmit(pkg, InstallPhase.CONNECTING, 1_000L))
        // Phase transition CONNECTING -> DOWNLOADING emits immediately even 20ms later
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_020L))
        // Rapid ticks within 500ms are throttled
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_200L))
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_519L))
        // Other package maintains independent throttle state
        assertTrue(throttler.shouldEmit(other, InstallPhase.DOWNLOADING, 1_250L))
        // At 500ms boundary, emission succeeds
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_520L))
        // Phase transitions PAUSED / INSTALLING / SUCCESS always emit immediately
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.PAUSED, 1_530L))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.CONNECTING, 1_540L))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.INSTALLING, 1_550L))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.SUCCESS, 1_560L))
    }

    @Test
    fun perPackageNotificationIdsAreDeterministicAndDistinct() {
        val pkgA = "com.spotify.music"
        val pkgB = "com.whatsapp"

        val dlA1 = DownloadNotificationHelper.downloadNotificationId(pkgA)
        val dlA2 = DownloadNotificationHelper.downloadNotificationId(pkgA)
        val compA = DownloadNotificationHelper.completionNotificationId(pkgA)

        assertEquals(dlA1, dlA2)
        assertTrue(dlA1 in 27_100..(27_100 + 0x0FFF))
        assertTrue(compA in 29_100..(29_100 + 0x0FFF))
        assertEquals(2_000, compA - dlA1)

        val dlB = DownloadNotificationHelper.downloadNotificationId(pkgB)
        assertNotEquals(dlA1, dlB)
    }

    @Test
    fun throttlerFirstDeterminateByteTransitionEmitsImmediatelyAndRatesIntermediateTicks() {
        val throttler = DownloadNotificationThrottler(minIntervalMs = 500L)
        val pkg = "com.example.stream"

        assertTrue(throttler.shouldEmit(pkg, InstallPhase.CONNECTING, 1_000L, hasDeterminateProgress = false))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_010L, hasDeterminateProgress = false))
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_100L, hasDeterminateProgress = false))
        // First determinate byte arrival inside DOWNLOADING must emit immediately at 0ms delay
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_120L, hasDeterminateProgress = true))
        // Subsequent determinate ticks are throttled at 500ms from that determinate emission
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_300L, hasDeterminateProgress = true))
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_619L, hasDeterminateProgress = true))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, 1_620L, hasDeterminateProgress = true))
    }

    @Test
    fun throttlerSeedSuppressesDuplicateReplayAndResetClearsState() {
        val throttler = DownloadNotificationThrottler(minIntervalMs = 500L)
        val pkg = "com.example.seed"

        throttler.seed(pkg, InstallPhase.CONNECTING, nowMillis = 2_000L, hasDeterminateProgress = false)
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.CONNECTING, nowMillis = 2_005L))
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, nowMillis = 2_010L, hasDeterminateProgress = true))

        throttler.seed(pkg, InstallPhase.DOWNLOADING, nowMillis = 3_000L, hasDeterminateProgress = true)
        assertFalse(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, nowMillis = 3_100L, hasDeterminateProgress = true))

        throttler.reset(pkg)
        assertTrue(throttler.shouldEmit(pkg, InstallPhase.DOWNLOADING, nowMillis = 3_110L, hasDeterminateProgress = true))
    }
}
