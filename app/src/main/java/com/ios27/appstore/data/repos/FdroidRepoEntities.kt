package com.ios27.appstore.data.repos

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "fdroid_repos")
data class FdroidRepoEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val fingerprint: String = "",
    val enabled: Boolean = false,
    val isBuiltIn: Boolean = false,
    val etag: String? = null,
    val lastModified: String? = null,
    val lastSyncedAtMs: Long = 0L,
    val appCount: Int = 0,
    val lastError: String? = null
)

@Immutable
@Entity(
    tableName = "fdroid_apps",
    primaryKeys = ["repoId", "packageName"],
    indices = [
        Index(value = ["packageName"]),
        Index(value = ["repoId"]),
        Index(value = ["name"])
    ]
)
data class FdroidAppEntity(
    val repoId: String,
    val packageName: String,
    val name: String,
    val summary: String = "",
    val description: String = "",
    val developer: String = "",
    val license: String = "",
    val iconUrl: String? = null,
    val screenshotsJson: String = "[]",
    val categories: String = "",
    val latestVersionName: String = "",
    val latestVersionCode: Long = 0L,
    val latestApkUrl: String = "",
    val latestSha256: String = "",
    val latestSizeBytes: Long = 0L,
    val latestMinSdk: Int = 0,
    val latestSignerSha256: String = "",
    val versionsJson: String = "[]",
    val updatedAtMs: Long = 0L
)

@Immutable
data class FdroidVersionEntry(
    val versionName: String,
    val versionCode: Long,
    val apkUrl: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val minSdk: Int = 0,
    val abis: List<String> = emptyList(),
    val addedMs: Long = 0L,
    val signerSha256: String = ""
)
