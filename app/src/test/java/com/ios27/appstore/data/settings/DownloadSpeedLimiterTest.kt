package com.ios27.appstore.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class DownloadSpeedLimiterTest {

    @Test
    fun unlimitedReturnsDefaultBufferAndDoesNotSleep() {
        var slept = false
        val limiter = TokenBucketSpeedLimiter(
            limitBytesPerSecProvider = { 0L },
            sleeper = { slept = true }
        )
        assertEquals(64 * 1024, limiter.recommendedChunkSize(64 * 1024))
        limiter.acquire(64 * 1024)
        assertTrue(!slept)
    }

    @Test
    fun chunkSizeScalesSmoothlyForLowRatesAndCapsAtSixteenKb() {
        val lowLimiter = TokenBucketSpeedLimiter(limitBytesPerSecProvider = { 50L * 1024L })
        val lowChunk = lowLimiter.recommendedChunkSize(64 * 1024)
        assertTrue("Expected proportional chunk in 1KB..8KB, got $lowChunk", lowChunk in 1024..8192)

        val highLimiter = TokenBucketSpeedLimiter(limitBytesPerSecProvider = { 5L * 1024L * 1024L })
        assertEquals(16 * 1024, highLimiter.recommendedChunkSize(64 * 1024))
    }

    @Test
    fun virtualClockPacingEnforcesTargetRateAndRespectsFiftyMsSlices() {
        val nowNanos = AtomicLong(1_000_000_000L)
        val maxSingleSleepMs = AtomicLong(0L)
        val totalSleptMs = AtomicLong(0L)

        // 100 KB/s limit, transferring 100 KB across 10 chunks -> ~1000 ms total pacing.
        val limit = 100L * 1024L
        val limiter = TokenBucketSpeedLimiter(
            limitBytesPerSecProvider = { limit },
            nanoTimeProvider = { nowNanos.get() },
            sleeper = { ms ->
                if (ms > maxSingleSleepMs.get()) maxSingleSleepMs.set(ms)
                totalSleptMs.addAndGet(ms)
                nowNanos.addAndGet(ms * 1_000_000L)
            }
        )

        repeat(10) {
            limiter.acquire(10 * 1024)
        }

        assertTrue("Sleep slice must be <= 50ms, was ${maxSingleSleepMs.get()}", maxSingleSleepMs.get() <= 50L)
        assertTrue(
            "Expected ~1000ms total pacing for 100KB at 100KB/s, got ${totalSleptMs.get()}ms",
            totalSleptMs.get() in 950L..1100L
        )
    }

    @Test
    fun cancellationAndDynamicDisableWakeImmediately() {
        val nowNanos = AtomicLong(1_000_000_000L)
        val cancelled = AtomicBoolean(false)
        val sleepCalls = AtomicLong(0L)

        val limiter = TokenBucketSpeedLimiter(
            limitBytesPerSecProvider = { 1024L }, // 1 KB/s
            nanoTimeProvider = { nowNanos.get() },
            sleeper = { ms ->
                val count = sleepCalls.incrementAndGet()
                nowNanos.addAndGet(ms * 1_000_000L)
                if (count >= 2L) cancelled.set(true)
            }
        )

        limiter.acquire(10 * 1024) { cancelled.get() }
        assertEquals(2L, sleepCalls.get())

        // Dynamic disable mid-transfer wakes on first slice check.
        val activeLimit = AtomicLong(1024L)
        val disableSleeps = AtomicLong(0L)
        val dynamicLimiter = TokenBucketSpeedLimiter(
            limitBytesPerSecProvider = { activeLimit.get() },
            nanoTimeProvider = { nowNanos.get() },
            sleeper = { ms ->
                disableSleeps.incrementAndGet()
                nowNanos.addAndGet(ms * 1_000_000L)
                activeLimit.set(0L)
            }
        )
        dynamicLimiter.acquire(20 * 1024)
        assertEquals(1L, disableSleeps.get())
    }

    @Test
    fun concurrentDownloadsShareSingleGlobalRateBudget() {
        val nowNanos = AtomicLong(1_000_000_000L)
        val limit = 100L * 1024L // 100 KB/s shared across 4 threads
        val limiter = TokenBucketSpeedLimiter(
            limitBytesPerSecProvider = { limit },
            nanoTimeProvider = { nowNanos.get() },
            sleeper = { ms -> nowNanos.addAndGet(ms * 1_000_000L) }
        )

        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(4)
        repeat(4) {
            pool.execute {
                try {
                    repeat(5) {
                        limiter.acquire(5 * 1024)
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        pool.shutdownNow()

        // 4 threads * 5 * 5 KB = 100 KB at 100 KB/s -> elapsed >= 950 ms
        val elapsedMs = (nowNanos.get() - 1_000_000_000L) / 1_000_000L
        assertTrue("Expected >= 950ms shared pacing, got ${elapsedMs}ms", elapsedMs >= 950L)
    }
}
