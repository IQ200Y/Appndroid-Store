package com.ios27.appstore.data.remote

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Path

/**
 * Real metadata source: GitHub REST API (unauthenticated).
 *
 * Only fields that actually exist in the API are parsed:
 *  - GET /repos/{owner}/{repo}        -> stargazers_count, forks_count
 *  - GET /repos/{owner}/{repo}/releases -> published_at, assets[].download_count
 *
 * GitHub provides NO user ratings, so AppInfo.rating/hasRealRatings/histogram/
 * reviews are left at their honest empty defaults. The unauthenticated limit is
 * 60 requests/hour; the repository caches results ~24h and caps repos per refresh.
 */
interface GithubApi {

    @GET("repos/{owner}/{repo}")
    suspend fun getRepo(
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): GithubRepoDto

    @GET("repos/{owner}/{repo}/releases")
    suspend fun getReleases(
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): List<GithubReleaseDto>

    companion object {
        const val BASE_URL = "https://api.github.com/"
    }
}

data class GithubRepoDto(
    @SerializedName("stargazers_count") val stars: Long = 0L,
    @SerializedName("forks_count") val forks: Long = 0L
)

data class GithubReleaseDto(
    @SerializedName("published_at") val publishedAt: String? = null,
    val assets: List<GithubAssetDto>? = null
)

data class GithubAssetDto(
    @SerializedName("download_count") val downloadCount: Long = 0L
)
