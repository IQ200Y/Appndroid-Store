package com.ios27.appstore

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.apple.ArcadeAppleLockup
import com.ios27.appstore.data.remote.apple.ArcadeCrossMatchResolver
import com.ios27.appstore.data.remote.apple.ArcadeShelfKind
import com.ios27.appstore.data.remote.apple.GamesAppleLockup
import com.ios27.appstore.data.remote.apple.GamesShelfKind
import com.ios27.appstore.data.remote.apple.GamesTabCrossMatchResolver
import com.ios27.appstore.data.repository.ArcadeResolvedShelfRecord
import com.ios27.appstore.data.repository.ArcadeShelfLoadState
import com.ios27.appstore.data.repository.ArcadeTabDiskSnapshot
import com.ios27.appstore.data.repository.ArcadeTabSnapshotStore
import com.ios27.appstore.data.repository.GamesResolvedShelfRecord
import com.ios27.appstore.data.repository.GamesShelfLoadState
import com.ios27.appstore.data.repository.GamesTabDiskSnapshot
import com.ios27.appstore.data.repository.GamesTabSnapshotStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory

class ArcadeAndGamesStabilityTest {

    private fun sampleGame(idx: Int): AppInfo = AppInfo(
        packageName = "com.example.game$idx",
        name = "Sample Game $idx",
        developer = "Studio $idx",
        iconUrl = "https://play-lh.googleusercontent.com/icon_$idx=s256",
        category = "GAME_ACTION",
        source = "play",
        isFree = true
    )

    // ---- 1. ArcadeTabSnapshotStore & GamesTabSnapshotStore anti-truncation & legacy self-heal ----

    @Test
    fun arcadeSnapshotStore_preventsPartialOverwriteOfCompleteSnapshot_andDefaultsLegacyToIncomplete() = runBlocking {
        val dir = createTempDirectory("arcade_snap_test").toFile()
        try {
            val store = ArcadeTabSnapshotStore(dir)
            val fullShelves = (1..10).map { i ->
                ArcadeResolvedShelfRecord(
                    id = "shelf_$i",
                    title = "Shelf $i",
                    subtitle = "",
                    contentType = "lockups",
                    kind = ArcadeShelfKind.LOCKUPS,
                    state = ArcadeShelfLoadState.RESOLVED,
                    apps = listOf(sampleGame(i), sampleGame(i + 100))
                )
            }
            val completeSnap = ArcadeTabDiskSnapshot(
                storefront = "us",
                langCode = "en",
                shelves = fullShelves,
                fetchedAtMillis = 1_000_000L,
                isComplete = true
            )
            store.save(completeSnap)

            // Attempt to overwrite with a partial 3-shelf Wave-0 snapshot (isComplete = false)
            val partialSnap = ArcadeTabDiskSnapshot(
                storefront = "us",
                langCode = "en",
                shelves = fullShelves.take(3),
                fetchedAtMillis = 2_000_000L,
                isComplete = false
            )
            store.save(partialSnap)

            val loaded = store.load("us", "en")
            assertNotNull(loaded)
            assertTrue(loaded!!.isComplete)
            assertEquals(10, loaded.shelves.size)
            assertEquals(1_000_000L, loaded.fetchedAtMillis)

            // Legacy JSON without "isComplete" field must deserialize as isComplete = false
            val legacyFile = File(dir, "apple_arcade_tab_v3_gb_en.json")
            legacyFile.writeText(
                """{"storefront":"gb","langCode":"en","fetchedAtMillis":3000000,"shelves":[{"id":"s1","title":"Top","kind":"LOCKUPS","apps":[{"packageName":"com.example.game1","name":"Sample Game 1","category":"GAME_ACTION","iconUrl":"https://example.com/i.png"}]}]}"""
            )
            val legacyLoaded = store.load("gb", "en")
            assertNotNull(legacyLoaded)
            assertFalse(legacyLoaded!!.isComplete)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun gamesSnapshotStore_preventsPartialOverwriteOfCompleteSnapshot_andDefaultsLegacyToIncomplete() = runBlocking {
        val dir = createTempDirectory("games_snap_test").toFile()
        try {
            val store = GamesTabSnapshotStore(dir)
            val fullShelves = (1..10).map { i ->
                GamesResolvedShelfRecord(
                    id = "gshelf_$i",
                    title = "Games Shelf $i",
                    subtitle = "",
                    contentType = "lockups",
                    kind = GamesShelfKind.LOCKUPS,
                    state = GamesShelfLoadState.RESOLVED,
                    apps = listOf(sampleGame(i), sampleGame(i + 200))
                )
            }
            val completeSnap = GamesTabDiskSnapshot(
                storefront = "us",
                langCode = "en",
                shelves = fullShelves,
                savedAtMs = 1_000_000L,
                fetchedAtMillis = 1_000_000L,
                isComplete = true
            )
            store.save(completeSnap)

            // Attempt to overwrite with a partial 3-shelf Wave-0 snapshot (isComplete = false)
            val partialSnap = GamesTabDiskSnapshot(
                storefront = "us",
                langCode = "en",
                shelves = fullShelves.take(3),
                savedAtMs = 2_000_000L,
                fetchedAtMillis = 2_000_000L,
                isComplete = false
            )
            store.save(partialSnap)

            val loaded = store.load("us", "en")
            assertNotNull(loaded)
            assertTrue(loaded!!.isComplete)
            assertEquals(10, loaded.shelves.size)
            assertEquals(1_000_000L, loaded.fetchedAtMillis)

            // Legacy JSON without "isComplete" field must deserialize as isComplete = false
            val legacyFile = File(dir, "apple_games_tab_v6_gb_en.json")
            legacyFile.writeText(
                """{"storefront":"gb","langCode":"en","savedAtMs":3000000,"fetchedAtMillis":3000000,"shelves":[{"id":"s1","title":"Top","kind":"LOCKUPS","apps":[{"packageName":"com.example.game1","name":"Sample Game 1","category":"GAME_ACTION","iconUrl":"https://example.com/i.png"}]}]}"""
            )
            val legacyLoaded = store.load("gb", "en")
            assertNotNull(legacyLoaded)
            assertFalse(legacyLoaded!!.isComplete)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- 2. ArcadeCrossMatchResolver & GamesTabCrossMatchResolver timeout/error negative-cache safety ----

    @Test
    fun arcadeCrossMatchResolver_doesNotCacheNotFoundOnIOException_butCachesConfirmedMiss() = runBlocking {
        val dir = createTempDirectory("arcade_cm_test").toFile()
        try {
            val resolver = ArcadeCrossMatchResolver(dir)
            val lockup = ArcadeAppleLockup(
                adamId = "123456",
                bundleId = "",
                title = "Celestial Drift",
                subtitle = "Action",
                developerName = "Indie Studio",
                rating = 4.6f,
                iconUrl = "https://example.com/icon.png",
                canonicalSlug = "celestial-drift"
            )
            val matchedApp = AppInfo(
                packageName = "com.indie.celestialdrift",
                name = "Celestial Drift",
                developer = "Indie Studio",
                iconUrl = "https://play-lh.googleusercontent.com/cd=s256",
                category = "GAME_ACTION",
                source = "play",
                isFree = true
            )

            // First call throws IOException -> MUST NOT poison negative cache
            val first = resolver.resolveSingle(
                lockup = lockup,
                existingPool = emptyList(),
                searchPlay = { throw IOException("transient timeout") },
                lookupPackage = { null }
            )
            assertNull(first)

            // Immediate retry succeeds because NOT_FOUND was NOT cached
            val retry = resolver.resolveSingle(
                lockup = lockup,
                existingPool = emptyList(),
                searchPlay = { listOf(matchedApp) },
                lookupPackage = { null }
            )
            assertNotNull(retry)
            assertEquals("com.indie.celestialdrift", retry!!.packageName)

            // Confirmed clean miss IS cached (second call must not hit searchPlay)
            val missLockup = lockup.copy(adamId = "999999", title = "Nonexistent Quantum Odyssey", canonicalSlug = "nonexistent-quantum-odyssey")
            val missCalls = AtomicInteger(0)
            val miss1 = resolver.resolveSingle(
                lockup = missLockup,
                existingPool = emptyList(),
                searchPlay = {
                    missCalls.incrementAndGet()
                    emptyList()
                },
                lookupPackage = { null }
            )
            assertNull(miss1)
            val callsAfterFirstMiss = missCalls.get()
            assertTrue(callsAfterFirstMiss > 0)

            val miss2 = resolver.resolveSingle(
                lockup = missLockup,
                existingPool = emptyList(),
                searchPlay = {
                    missCalls.incrementAndGet()
                    emptyList()
                },
                lookupPackage = { null }
            )
            assertNull(miss2)
            assertEquals("Confirmed miss should be served from negative cache", callsAfterFirstMiss, missCalls.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun gamesTabCrossMatchResolver_doesNotCacheNotFoundOnIOException_butCachesConfirmedMiss() = runBlocking {
        val dir = createTempDirectory("games_cm_test").toFile()
        try {
            val resolver = GamesTabCrossMatchResolver(dir)
            val lockup = GamesAppleLockup(
                adamId = "654321",
                bundleId = "",
                title = "Starlight Racers",
                subtitle = "Racing",
                developerName = "Turbo Works",
                rating = 4.7f,
                iconUrl = "https://example.com/sr.png",
                canonicalSlug = "starlight-racers"
            )
            val matchedApp = AppInfo(
                packageName = "com.turboworks.starlightracers",
                name = "Starlight Racers",
                developer = "Turbo Works",
                iconUrl = "https://play-lh.googleusercontent.com/sr=s256",
                category = "GAME_RACING",
                source = "play",
                isFree = true
            )

            // First call throws IOException -> MUST NOT poison negative cache
            val first = resolver.resolveSingle(
                lockup = lockup,
                existingPool = emptyList(),
                searchPlay = { throw IOException("network hiccup") },
                lookupPackage = { null }
            )
            assertNull(first)

            // Immediate retry succeeds
            val retry = resolver.resolveSingle(
                lockup = lockup,
                existingPool = emptyList(),
                searchPlay = { listOf(matchedApp) },
                lookupPackage = { null }
            )
            assertNotNull(retry)
            assertEquals("com.turboworks.starlightracers", retry!!.packageName)

            // Confirmed clean miss IS cached
            val missLockup = lockup.copy(adamId = "888888", title = "Nonexistent Star Forge", canonicalSlug = "nonexistent-star-forge")
            val missCalls = AtomicInteger(0)
            val miss1 = resolver.resolveSingle(
                lockup = missLockup,
                existingPool = emptyList(),
                searchPlay = {
                    missCalls.incrementAndGet()
                    emptyList()
                },
                lookupPackage = { null }
            )
            assertNull(miss1)
            val callsAfterFirstMiss = missCalls.get()
            assertTrue(callsAfterFirstMiss > 0)

            val miss2 = resolver.resolveSingle(
                lockup = missLockup,
                existingPool = emptyList(),
                searchPlay = {
                    missCalls.incrementAndGet()
                    emptyList()
                },
                lookupPackage = { null }
            )
            assertNull(miss2)
            assertEquals("Confirmed miss should be served from negative cache", callsAfterFirstMiss, missCalls.get())
        } finally {
            dir.deleteRecursively()
        }
    }
}
