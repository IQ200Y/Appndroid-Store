package com.ios27.appstore.data.settings

/**
 * Thread-safe, cooperative token-bucket / paced download rate limiter shared across
 * concurrent APK, split, and OBB downloads.
 *
 * Reads [AppSettingsState.maxDownloadBytesPerSecond] dynamically on each chunk so
 * toggling between Unlimited and a byte-rate cap takes effect immediately without
 * restarting active downloads.
 */
class TokenBucketSpeedLimiter(
    private val limitBytesPerSecProvider: () -> Long,
    private val nanoTimeProvider: () -> Long = System::nanoTime,
    private val sleeper: (Long) -> Unit = Thread::sleep
) {
    private val lock = Any()
    private var nextFreeNanos: Long = 0L
    private var lastLimitBytesPerSec: Long = 0L

    fun recommendedChunkSize(defaultBufferSize: Int = DEFAULT_BUFFER_SIZE): Int {
        val safeDefault = defaultBufferSize.coerceAtLeast(256)
        val limit = limitBytesPerSecProvider()
        if (limit <= 0L) return safeDefault
        val upper = minOf(safeDefault, MAX_PACED_CHUNK_SIZE)
        val lower = minOf(MIN_PACED_CHUNK_SIZE, upper)
        val target = (limit / TARGET_CHUNKS_PER_SECOND).toInt()
        return target.coerceIn(lower, upper)
    }

    fun acquire(bytesRead: Int, cancelled: () -> Boolean = { false }) {
        if (bytesRead <= 0 || cancelled()) return
        val initialLimit = limitBytesPerSecProvider()
        if (initialLimit <= 0L) {
            synchronized(lock) {
                nextFreeNanos = 0L
                lastLimitBytesPerSec = 0L
            }
            return
        }

        val targetNanos: Long
        synchronized(lock) {
            val now = nanoTimeProvider()
            val limit = limitBytesPerSecProvider()
            if (limit <= 0L) {
                nextFreeNanos = 0L
                lastLimitBytesPerSec = 0L
                return
            }
            if (lastLimitBytesPerSec != limit || nextFreeNanos == 0L) {
                nextFreeNanos = now
                lastLimitBytesPerSec = limit
            } else if (now - nextFreeNanos > MAX_BURST_WINDOW_NANOS) {
                nextFreeNanos = now - MAX_BURST_WINDOW_NANOS
            }

            val durationNanos = ((bytesRead.toDouble() / limit.toDouble()) * NANOS_PER_SECOND)
                .toLong()
                .coerceAtLeast(1L)
            targetNanos = maxOf(nextFreeNanos, now) + durationNanos
            nextFreeNanos = targetNanos
        }

        while (!cancelled()) {
            if (limitBytesPerSecProvider() <= 0L) return
            val remainingNanos = targetNanos - nanoTimeProvider()
            if (remainingNanos <= 0L) return
            val sleepMs = ((remainingNanos + 999_999L) / 1_000_000L)
                .coerceIn(1L, MAX_SLEEP_SLICE_MS)
            try {
                sleeper(sleepMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            nextFreeNanos = 0L
            lastLimitBytesPerSec = 0L
        }
    }

    companion object {
        private const val DEFAULT_BUFFER_SIZE = 64 * 1024
        private const val MIN_PACED_CHUNK_SIZE = 1024
        private const val MAX_PACED_CHUNK_SIZE = 16 * 1024
        private const val TARGET_CHUNKS_PER_SECOND = 12L
        private const val MAX_SLEEP_SLICE_MS = 50L
        private const val MAX_BURST_WINDOW_NANOS = 200_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}

object DownloadSpeedLimiter {
    private val delegate = TokenBucketSpeedLimiter(
        limitBytesPerSecProvider = { SettingsRepository.settings.value.maxDownloadBytesPerSecond }
    )

    fun recommendedChunkSize(defaultBufferSize: Int = 64 * 1024): Int =
        delegate.recommendedChunkSize(defaultBufferSize)

    fun acquire(bytesRead: Int, cancelled: () -> Boolean = { false }) {
        delegate.acquire(bytesRead, cancelled)
    }

    fun reset() {
        delegate.reset()
    }
}
