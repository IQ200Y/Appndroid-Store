package com.ios27.appstore.data.remote.play

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * JVM unit tests for [PlayDownloader.AggregateProgress] and [PlayDownloader.cacheName].
 */
class PlayDownloaderProgressTest {

    @Test
    fun aggregateProgressTracking() {
        checkAggregateProgress()
    }

    @Test
    fun aggregateProgressFillsUnknownTotalsFromContentLength() {
        val agg = PlayDownloader.AggregateProgress(listOf(0L, 500L))
        assertFraction(agg.snapshot().fraction, 0f)

        agg.updateFileTotal(0, 500L)
        val snap = agg.update(0, 250L)
        assertFraction(snap.fraction, 0.25f)
        assertFraction(agg.update(1, 500L).fraction, 0.75f)
        assertFraction(agg.update(0, 500L).fraction, 1f)

        // Subsequent updateFileTotal on an already known slot (> 0) must not overwrite it.
        agg.updateFileTotal(0, 9999L)
        check(agg.totalBytes == 1000L) { "Expected totalBytes=1000, got ${agg.totalBytes}" }
    }

    @Test
    fun cacheNameAvoidsTruncationCollisionForLongSplitApks() {
        val pkg = "com.activision.callofduty.warzone.mobile.very.long.package.name"
        val splitA = FileData(
            name = "split_config.arm64_v8a_high_density_asset_pack_part_01.apk",
            url = "https://cdn.example/split_01.apk",
            versionCode = 1040203L,
            isSplit = true
        )
        val splitB = FileData(
            name = "split_config.arm64_v8a_high_density_asset_pack_part_02.apk",
            url = "https://cdn.example/split_02.apk",
            versionCode = 1040203L,
            isSplit = true
        )
        val nameA = PlayDownloader.cacheName(pkg, splitA)
        val nameB = PlayDownloader.cacheName(pkg, splitB)
        assertNotEquals(nameA, nameB)
        assertTrue(nameA.endsWith(".apk"))
        assertTrue(nameB.endsWith(".apk"))
    }
}
private fun assertFraction(actual: Float, expected: Float) {
    check(abs(actual - expected) < 1e-5f) { "Expected fraction $expected but got $actual" }
}

private fun checkAggregateProgress() {
    val agg = PlayDownloader.AggregateProgress(listOf(100L, 300L, 600L))
    check(agg.totalBytes == 1000L) { "Total should be 1000" }

    var s = agg.update(0, 50L)
    check(s.downloaded == 50L && s.total == 1000L)
    assertFraction(s.fraction, 0.05f)

    s = agg.update(1, 150L)
    check(s.downloaded == 200L)
    assertFraction(s.fraction, 0.2f)

    s = agg.update(2, 600L)
    check(s.downloaded == 800L)
    assertFraction(s.fraction, 0.8f)

    // Overwriting a slot (rather than adding a delta) must not double count.
    s = agg.update(0, 100L)
    check(s.downloaded == 850L)
    assertFraction(s.fraction, 0.85f)

    s = agg.update(1, 300L)
    check(s.downloaded == 1000L)
    assertFraction(s.fraction, 1f)

    // Unknown content lengths must report 0f instead of dividing by zero.
    val unknown = PlayDownloader.AggregateProgress(listOf(0L, 0L))
    check(unknown.totalBytes == 0L)
    assertFraction(unknown.snapshot().fraction, 0f)
    assertFraction(unknown.update(0, 512L).fraction, 0f)

    // Overshoot is clamped to 1f so the ring never wraps.
    val single = PlayDownloader.AggregateProgress(listOf(10L))
    assertFraction(single.update(0, 999L).fraction, 1f)
}

fun main() {
    checkAggregateProgress()
    println("PlayDownloader.AggregateProgress checks passed")
}
