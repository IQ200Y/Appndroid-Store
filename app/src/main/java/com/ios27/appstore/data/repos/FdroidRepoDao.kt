package com.ios27.appstore.data.repos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FdroidRepoDao {
    @Query("SELECT * FROM fdroid_repos ORDER BY isBuiltIn DESC, name ASC")
    fun observeRepos(): Flow<List<FdroidRepoEntity>>

    @Query("SELECT * FROM fdroid_repos ORDER BY isBuiltIn DESC, name ASC")
    suspend fun getReposSync(): List<FdroidRepoEntity>

    @Query("SELECT * FROM fdroid_repos WHERE enabled = 1 ORDER BY isBuiltIn DESC, name ASC")
    suspend fun getEnabledReposSync(): List<FdroidRepoEntity>

    @Query("SELECT * FROM fdroid_repos WHERE id = :repoId LIMIT 1")
    suspend fun getRepoById(repoId: String): FdroidRepoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRepo(repo: FdroidRepoEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRepoIfMissing(repo: FdroidRepoEntity)

    @Query("DELETE FROM fdroid_repos WHERE id = :repoId")
    suspend fun deleteRepo(repoId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApps(apps: List<FdroidAppEntity>)

    @Query("DELETE FROM fdroid_apps WHERE repoId = :repoId")
    suspend fun deleteAppsForRepo(repoId: String)

    @Query("SELECT COUNT(*) FROM fdroid_apps WHERE repoId = :repoId")
    suspend fun countAppsForRepo(repoId: String): Int

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1
          AND (
            a.name LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.summary LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.packageName LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.developer LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY CASE WHEN a.name LIKE :query || '%' COLLATE NOCASE THEN 0 ELSE 1 END,
                 a.updatedAtMs DESC
        LIMIT :limit
        """
    )
    suspend fun searchEnabledApps(query: String, limit: Int = 40): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1
          AND (
            a.name LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.summary LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.packageName LIKE '%' || :query || '%' COLLATE NOCASE
            OR a.developer LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY CASE WHEN a.name LIKE :query || '%' COLLATE NOCASE THEN 0 ELSE 1 END,
                 a.updatedAtMs DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun searchEnabledAppsPaged(
        query: String,
        limit: Int = 25,
        offset: Int = 0
    ): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1
        ORDER BY a.updatedAtMs DESC
        LIMIT :limit
        """
    )
    suspend fun getEnabledApps(limit: Int = 120): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1
        ORDER BY a.updatedAtMs DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getEnabledAppsPaged(limit: Int = 25, offset: Int = 0): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1 AND a.packageName IN (:packages)
        """
    )
    suspend fun getEnabledAppsForPackages(packages: List<String>): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1 AND a.packageName = :packageName
        """
    )
    suspend fun getEnabledAppsByPackage(packageName: String): List<FdroidAppEntity>

    @Query(
        """
        SELECT a.* FROM fdroid_apps a
        INNER JOIN fdroid_repos r ON a.repoId = r.id
        WHERE r.enabled = 1
          AND (LOWER(a.developer) = LOWER(:developer) OR a.developer LIKE '%' || :developer || '%' COLLATE NOCASE)
        ORDER BY a.updatedAtMs DESC
        LIMIT :limit
        """
    )
    suspend fun getEnabledAppsByDeveloper(developer: String, limit: Int = 60): List<FdroidAppEntity>
}
