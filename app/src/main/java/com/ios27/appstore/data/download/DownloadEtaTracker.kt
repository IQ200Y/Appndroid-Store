package com.ios27.appstore.data.download

import android.os.SystemClock
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallPhase
import com.ios27.appstore.installer.root.InstallProgress
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Stateful, smooth Exponential Moving Average (EMA) download time-remaining (ETA) calculator.
 *
 * Uses a 500ms sampling window (`0.25 * instantBps + 0.75 * emaBps`), an 800ms warm-up guard,
 * a 4000ms stall guard, and a 24-hour upper bound so displayed ETAs never jitter wildly or
 * freeze on stale values.
 */
class DownloadEtaTracker {
    private var emaBytesPerSec: Double = 0.0
    private var lastSampleBytes: Long = -1L
    private var lastSampleTimeMs: Long = 0L
    private var firstProgressTimeMs: Long = 0L
    private var lastProgressIncreaseTimeMs: Long = 0L
    private var lastKnownTotalBytes: Long = 0L
    private var lastEtaSeconds: Long? = null

    /** Clears all accumulated EMA and sampling state (e.g., on pause, resume, cancel, or finish). */
    fun reset() {
        emaBytesPerSec = 0.0
        lastSampleBytes = -1L
        lastSampleTimeMs = 0L
        firstProgressTimeMs = 0L
        lastProgressIncreaseTimeMs = 0L
        lastKnownTotalBytes = 0L
        lastEtaSeconds = null
    }

    /**
     * Feeds a new progress sample and returns the smoothed remaining time in seconds, or `null`
     * when total bytes are unknown, during the 800ms warm-up window, when stalled for >= 4s,
     * or when the estimate exceeds 24 hours.
     */
    fun update(
        downloadedBytes: Long,
        totalBytes: Long,
        nowMs: Long = safeElapsedRealtime()
    ): Long? {
        if (totalBytes <= 0L || downloadedBytes <= 0L || downloadedBytes >= totalBytes) {
            lastEtaSeconds = null
            return null
        }

        // First sample, restarted download, or new split file with smaller byte offset
        if (lastSampleBytes < 0L || downloadedBytes < lastSampleBytes ||
            (lastKnownTotalBytes > 0L && totalBytes != lastKnownTotalBytes && downloadedBytes <= lastSampleBytes)
        ) {
            emaBytesPerSec = 0.0
            lastSampleBytes = downloadedBytes
            lastSampleTimeMs = nowMs
            firstProgressTimeMs = nowMs
            lastProgressIncreaseTimeMs = nowMs
            lastKnownTotalBytes = totalBytes
            lastEtaSeconds = null
            return null
        }

        lastKnownTotalBytes = totalBytes

        if (downloadedBytes > lastSampleBytes) {
            lastProgressIncreaseTimeMs = nowMs
            val dtMs = nowMs - lastSampleTimeMs
            if (dtMs >= SAMPLE_WINDOW_MS) {
                val deltaBytes = downloadedBytes - lastSampleBytes
                val instantBps = (deltaBytes.toDouble() * 1000.0) / dtMs.toDouble()
                emaBytesPerSec = if (emaBytesPerSec <= 0.0) {
                    instantBps
                } else {
                    EMA_ALPHA * instantBps + (1.0 - EMA_ALPHA) * emaBytesPerSec
                }
                lastSampleBytes = downloadedBytes
                lastSampleTimeMs = nowMs
            }
        }

        // Stall guard: hide ETA if no bytes arrived for >= 4 seconds
        if (nowMs - lastProgressIncreaseTimeMs >= STALL_TIMEOUT_MS) {
            emaBytesPerSec = 0.0
            lastEtaSeconds = null
            return null
        }

        // Warm-up guard: wait >= 800ms before showing the first estimate
        if (nowMs - firstProgressTimeMs < WARMUP_MS || emaBytesPerSec <= 0.0) {
            lastEtaSeconds = null
            return null
        }

        val remainingBytes = (totalBytes - downloadedBytes).coerceAtLeast(0L)
        val rawSeconds = ceil(remainingBytes.toDouble() / emaBytesPerSec).toLong()
        if (rawSeconds > MAX_ETA_SECONDS) {
            lastEtaSeconds = null
            return null
        }

        val clamped = rawSeconds.coerceAtLeast(1L)
        lastEtaSeconds = clamped
        return clamped
    }

    companion object {
        const val SAMPLE_WINDOW_MS = 500L
        const val WARMUP_MS = 800L
        const val STALL_TIMEOUT_MS = 4_000L
        const val MAX_ETA_SECONDS = 86_400L
        const val EMA_ALPHA = 0.25

        internal fun safeElapsedRealtime(): Long = try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            System.currentTimeMillis()
        }
    }
}

/**
 * Single shared registry of per-package [DownloadEtaTracker] instances driven reactively by
 * [InstallManager.progressByPackage], ensuring App Details, Download Queue, and System
 * Notifications always display identical, smoothed ETA values.
 */
object DownloadEtaRegistry {
    private val lock = Any()
    private val trackers = HashMap<String, DownloadEtaTracker>()
    private val _etaByPackage = MutableStateFlow<Map<String, Long>>(emptyMap())
    val etaByPackage: StateFlow<Map<String, Long>> = _etaByPackage.asStateFlow()

    private val collectorStarted = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Ensures the single background collector on [InstallManager.progressByPackage] is active. */
    fun ensureStarted() {
        if (!collectorStarted.compareAndSet(false, true)) return
        scope.launch {
            InstallManager.progressByPackage.collect { snapshot ->
                onProgressSnapshot(snapshot)
            }
        }
    }

    /** Processes a full snapshot of active transfers and updates [etaByPackage]. */
    fun onProgressSnapshot(
        byPkg: Map<String, InstallProgress>,
        nowMs: Long = DownloadEtaTracker.safeElapsedRealtime()
    ) {
        synchronized(lock) {
            val staleKeys = trackers.keys.filter { it !in byPkg }
            for (stale in staleKeys) {
                trackers.remove(stale)?.reset()
            }

            val nextMap = HashMap<String, Long>(byPkg.size)
            for ((pkg, progress) in byPkg) {
                if (pkg.isBlank()) continue
                if (progress.phase == InstallPhase.DOWNLOADING) {
                    val tracker = trackers.getOrPut(pkg) { DownloadEtaTracker() }
                    val eta = tracker.update(progress.bytesDownloaded, progress.totalBytes, nowMs)
                    if (eta != null) {
                        nextMap[pkg] = eta
                    }
                } else {
                    trackers.remove(pkg)?.reset()
                }
            }
            if (_etaByPackage.value != nextMap) {
                _etaByPackage.value = nextMap
            }
        }
    }

    /**
     * Synchronously feeds [progress] into the shared tracker for [InstallProgress.packageName]
     * and returns the latest smoothed ETA in seconds (or `null` when unavailable).
     */
    fun updateAndGetEta(
        progress: InstallProgress,
        nowMs: Long = DownloadEtaTracker.safeElapsedRealtime()
    ): Long? {
        ensureStarted()
        val pkg = progress.packageName
        if (pkg.isBlank()) return null
        return synchronized(lock) {
            if (progress.phase != InstallPhase.DOWNLOADING) {
                trackers.remove(pkg)?.reset()
                if (_etaByPackage.value.containsKey(pkg)) {
                    _etaByPackage.value = _etaByPackage.value - pkg
                }
                return@synchronized null
            }
            val tracker = trackers.getOrPut(pkg) { DownloadEtaTracker() }
            val eta = tracker.update(progress.bytesDownloaded, progress.totalBytes, nowMs)
            val current = _etaByPackage.value
            if (eta != null) {
                if (current[pkg] != eta) {
                    _etaByPackage.value = current + (pkg to eta)
                }
            } else if (current.containsKey(pkg)) {
                _etaByPackage.value = current - pkg
            }
            eta
        }
    }

    /** Resets tracking state for [packageName], or all packages when `null`. */
    fun reset(packageName: String? = null) {
        synchronized(lock) {
            if (packageName == null) {
                trackers.values.forEach { it.reset() }
                trackers.clear()
                _etaByPackage.value = emptyMap()
            } else {
                trackers.remove(packageName)?.reset()
                if (_etaByPackage.value.containsKey(packageName)) {
                    _etaByPackage.value = _etaByPackage.value - packageName
                }
            }
        }
    }
}
