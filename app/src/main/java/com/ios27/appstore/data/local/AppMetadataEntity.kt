package com.ios27.appstore.data.local

import androidx.room.Entity

/**
 * Daily cache of REAL GitHub metadata for an open-source app. Keyed by the
 * owner/repo parsed from the F-Droid `sourceCode` field. No fabricated values:
 * stars/forks come from GET /repos/... and release download counts from
 * GET /repos/.../releases.
 */
@Entity(tableName = "app_metadata", primaryKeys = ["owner", "repo"])
data class AppMetadataEntity(
    val owner: String,
    val repo: String,
    val stars: Long = 0L,
    val forks: Long = 0L,
    val publishedAt: String = "",
    val releaseDownloadCount: Long = 0L,
    val fetchedAt: Long = 0L
)
