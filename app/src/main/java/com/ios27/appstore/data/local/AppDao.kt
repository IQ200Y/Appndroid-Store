package com.ios27.appstore.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Data-access object for the cached catalog. */
@Dao
abstract class AppDao {

    /** Source of truth for DefaultAppRepository.observeCatalog(). */
    @Query("SELECT * FROM apps ORDER BY chartRank ASC, name ASC")
    abstract fun observeAll(): Flow<List<AppEntity>>

    /** Zero-allocation presence check for UI navigation state without loading 6k+ rows. */
    @Query("SELECT EXISTS(SELECT 1 FROM apps LIMIT 1)")
    abstract fun observeHasAny(): Flow<Boolean>

    /** Bounded reactive slice for ViewModel offline fallback without materializing the full table. */
    @Query("SELECT * FROM apps ORDER BY chartRank ASC, name ASC LIMIT :limit")
    abstract fun observeTopApps(limit: Int): Flow<List<AppEntity>>

    @Query(
        "SELECT * FROM apps WHERE lower(category) LIKE '%game%' " +
            "ORDER BY chartRank ASC, name ASC LIMIT :limit"
    )
    abstract fun observeTopGames(limit: Int): Flow<List<AppEntity>>

    /** Insert-or-replace a batch of apps. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertAll(apps: List<AppEntity>)

    /**
     * Atomic batch upsert used by the streaming F-Droid parser (addendum v2).
     * Room executes the concrete method body inside a single transaction.
     */
    @Transaction
    open suspend fun upsertBatch(apps: List<AppEntity>) {
        if (apps.isEmpty()) return
        apps.chunked(200).forEach { upsertAll(it) }
    }

    /** Top-ranked rows only — keeps first paint fast on large catalogs. */
    @Query("SELECT * FROM apps ORDER BY chartRank ASC, name ASC LIMIT :limit")
    abstract suspend fun topApps(limit: Int): List<AppEntity>

    @Query(
        "SELECT * FROM apps WHERE lower(category) LIKE '%game%' " +
            "ORDER BY chartRank ASC, name ASC LIMIT :limit"
    )
    abstract suspend fun topGames(limit: Int): List<AppEntity>

    /** Look up a single cached app by package name. */
    @Query("SELECT * FROM apps WHERE packageName = :packageName LIMIT 1")
    abstract suspend fun byPackage(packageName: String): AppEntity?

    /** Targeted batch lookup by package names to avoid full-table scans. */
    @Query("SELECT * FROM apps WHERE packageName IN (:packageNames)")
    abstract suspend fun byPackages(packageNames: List<String>): List<AppEntity>

    /** Targeted local candidates for detail "You Might Also Like" shelves. */
    @Query(
        "SELECT * FROM apps WHERE " +
            "(:category != '' AND lower(category) = lower(:category)) OR " +
            "(:developer != '' AND lower(developer) = lower(:developer)) " +
            "ORDER BY chartRank ASC, name ASC LIMIT :limit"
    )
    abstract suspend fun relatedCandidates(
        category: String,
        developer: String,
        limit: Int
    ): List<AppEntity>

    /** Package names owned by the primary source, used to de-dupe secondary rows. */
    @Query("SELECT packageName FROM apps WHERE source = 'fdroid'")
    abstract suspend fun primaryPackageNames(): List<String>

    /** Case-insensitive substring search across the useful text columns. */
    @Query(
        "SELECT * FROM apps WHERE " +
            "name LIKE '%' || :query || '%' OR " +
            "packageName LIKE '%' || :query || '%' OR " +
            "summary LIKE '%' || :query || '%' OR " +
            "description LIKE '%' || :query || '%' OR " +
            "developer LIKE '%' || :query || '%' " +
            "ORDER BY chartRank ASC, name ASC"
    )
    abstract suspend fun search(query: String): List<AppEntity>

    /** Lightweight projection for catalog re-ranking without deserializing JSON columns. */
    data class RankCandidate(
        val packageName: String,
        val name: String,
        val hasIcon: Int,
        val hasScreenshots: Int,
        val summary: String,
        val descriptionLen: Int,
        val versionCode: Long,
        val source: String,
        val chartRank: Int
    )

    @Query(
        "SELECT packageName, name, " +
            "(iconUrl IS NOT NULL AND iconUrl != '') AS hasIcon, " +
            "(screenshots IS NOT NULL AND screenshots != '[]' AND length(screenshots) > 2) AS hasScreenshots, " +
            "summary, length(description) AS descriptionLen, versionCode, source, chartRank " +
            "FROM apps"
    )
    abstract suspend fun rankCandidates(): List<RankCandidate>

    @Query("UPDATE apps SET chartRank = :rank WHERE packageName = :packageName")
    abstract suspend fun updateRank(packageName: String, rank: Int)

    @Transaction
    open suspend fun updateRanks(updates: List<Pair<String, Int>>) {
        if (updates.isEmpty()) return
        for ((pkg, rank) in updates) {
            updateRank(pkg, rank)
        }
    }

    /** Clear only Play-sourced rows when switching store language/region/account. */
    @Query("DELETE FROM apps WHERE lower(source) = 'play'")
    abstract suspend fun deletePlayApps()

    /** Clear the whole cache. */
    @Query("DELETE FROM apps")
    abstract suspend fun delete()
}
