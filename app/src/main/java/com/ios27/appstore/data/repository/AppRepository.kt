package com.ios27.appstore.data.repository

import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.model.BrowsePage
import com.ios27.appstore.data.model.EditorialStory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Global repository contract (v1.0) — signatures are FIXED by docs/CONTRACT.md. */
interface AppRepository {
    fun observeCatalog(): Flow<List<AppInfo>>
    fun observeCatalogNotEmpty(): Flow<Boolean> =
        observeCatalog().map { it.isNotEmpty() }.distinctUntilChanged()
    fun observeCatalogFallbackSlice(limit: Int = 200, gamesOnly: Boolean = false): Flow<List<AppInfo>> =
        observeCatalog()
    suspend fun refreshCatalog(): Result<Unit>
    fun seedPreviewCache(app: AppInfo) {}
    fun peekCachedApp(packageName: String): AppInfo? = null
    suspend fun getCachedApp(packageName: String): AppInfo? = null
    suspend fun getApp(packageName: String): AppInfo?
    suspend fun getFeatured(): List<EditorialStory>
    suspend fun getTopFree(category: String, games: Boolean): List<AppInfo>
    suspend fun search(query: String): List<AppInfo>
    suspend fun getInstalledApps(): List<AppInfo>
    suspend fun getAvailableUpdates(): List<AppInfo>

    /**
     * One page of a live, paged Play browse feed. [feed] is a key such as
     * `today`, `top_free`, `top_grossing`, `movers_shakers`, `arcade`,
     * `top_free_games` or `category:<CONTENT_TYPE>:<categoryId>`.
     * Default keeps legacy implementations source-compatible.
     */
    suspend fun browseFeed(feed: String, pageToken: String? = null): BrowsePage = BrowsePage()

    /** One page of live Play search results (400ms-debounced by the UI). */
    suspend fun searchLive(query: String, pageToken: String? = null): BrowsePage = BrowsePage()

    /** All real catalog apps published by [developer]. */
    suspend fun appsByDeveloper(developer: String): List<AppInfo> = emptyList()

    /** Real apps in the same category as [app], for detail discovery shelves. */
    suspend fun relatedApps(app: AppInfo): List<AppInfo> = emptyList()
}
