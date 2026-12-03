package com.ios27.appstore.data.video

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ios27.appstore.data.remote.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolution result for an app promo trailer URL.
 */
sealed interface PromoVideoResolution {
    /** Direct playable progressive MP4, paired adaptive MP4 (`video/mp4` + `audio/mp4`), or HLS stream suitable for native Media3 ExoPlayer. */
    data class DirectMedia(
        val streamUrl: String,
        val audioUrl: String? = null,
        val isHls: Boolean = false,
        val mimeType: String? = null,
        val qualityLabel: String? = null,
        val videoId: String? = null,
        val userAgent: String? = null
    ) : PromoVideoResolution

    /** Fallback to clean YouTube IFrame WebView embed when direct stream extraction fails. */
    data class FallbackEmbed(
        val videoId: String?
    ) : PromoVideoResolution
}

private val YOUTUBE_STRICT_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val DIRECT_MEDIA_EXTENSIONS = setOf(".mp4", ".m3u8", ".webm", ".mov", ".m4v")
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
private val YOUTUBE_HOSTS = setOf(
    "youtube.com",
    "www.youtube.com",
    "m.youtube.com",
    "music.youtube.com",
    "youtube-nocookie.com",
    "www.youtube-nocookie.com",
    "youtu.be",
    "www.youtu.be"
)

/**
 * Extracts a canonical 11-character YouTube video ID from standard watch, short (`youtu.be`),
 * `embed/`, `shorts/`, `live/`, `v/`, or raw 11-char ID strings. Returns `null` for direct
 * `.mp4`/`.m3u8` URLs or unrecognized URLs.
 */
fun extractYouTubeVideoId(rawUrl: String?): String? {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return null

    if (YOUTUBE_STRICT_ID_REGEX.matches(trimmed)) {
        return trimmed
    }

    val normalized = if (
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else if (
        trimmed.contains("youtube", ignoreCase = true) ||
        trimmed.contains("youtu.be", ignoreCase = true)
    ) {
        "https://$trimmed"
    } else {
        return null
    }

    val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.US)?.removePrefix(".") ?: return null
    if (host !in YOUTUBE_HOSTS) return null

    val pathSegments = uri.path
        ?.split('/')
        ?.filter { it.isNotBlank() }
        .orEmpty()

    if (host == "youtu.be" || host == "www.youtu.be") {
        val candidate = pathSegments.firstOrNull()
        return candidate?.takeIf { YOUTUBE_STRICT_ID_REGEX.matches(it) }
    }

    // Check query param `v=`
    val queryParams = parseQueryParams(uri.rawQuery)
    queryParams["v"]?.firstOrNull()?.let { candidate ->
        if (YOUTUBE_STRICT_ID_REGEX.matches(candidate)) return candidate
    }

    // Check `/embed/{id}`, `/shorts/{id}`, `/live/{id}`, `/v/{id}`, `/e/{id}`
    if (pathSegments.size >= 2) {
        val prefix = pathSegments[0].lowercase(Locale.US)
        if (prefix in setOf("embed", "shorts", "live", "v", "e")) {
            val candidate = pathSegments[1]
            if (YOUTUBE_STRICT_ID_REGEX.matches(candidate)) return candidate
        }
    }

    // Nested attribution_link `u=/watch?v=...`
    queryParams["u"]?.firstOrNull()?.let { nested ->
        val decodedNested = runCatching {
            java.net.URLDecoder.decode(nested, Charsets.UTF_8.name())
        }.getOrNull()
        if (!decodedNested.isNullOrBlank()) {
            val nestedUri = runCatching { URI("https://www.youtube.com$decodedNested") }.getOrNull()
            nestedUri?.rawQuery?.let { nq ->
                parseQueryParams(nq)["v"]?.firstOrNull()?.let { candidate ->
                    if (YOUTUBE_STRICT_ID_REGEX.matches(candidate)) return candidate
                }
            }
        }
    }

    return null
}

/**
 * Returns true if [rawUrl] points directly to a playable video container or HLS manifest.
 */
fun isDirectMediaUrl(rawUrl: String?): Boolean {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return false
    val pathOnly = trimmed
        .substringBefore('#')
        .substringBefore('?')
        .lowercase(Locale.US)
    return DIRECT_MEDIA_EXTENSIONS.any { pathOnly.endsWith(it) }
}

/**
 * Formats a media position in milliseconds using tabular-friendly `m:ss` or `h:mm:ss` format.
 * Examples: `0L -> "0:00"`, `65_000L -> "1:05"`, `3_665_000L -> "1:01:05"`.
 */
fun formatVideoTimestamp(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/**
 * Parses a YouTube Innertube `/youtubei/v1/player` JSON response and selects the best
 * directly playable progressive `video/mp4` stream (<= 1080p, preferring 720p `itag 22`
 * over 360p `itag 18`) or falls back to `streamingData.hlsManifestUrl`.
 *
 * Adaptive-only (`adaptiveFormats`) streams are intentionally skipped because they do not
 * carry muxed audio+video tracks.
 */
fun parsePlayableStreamFromInnertubeJson(
    jsonBody: String,
    videoId: String? = null,
    userAgent: String? = null
): PromoVideoResolution.DirectMedia? {
    if (jsonBody.isBlank()) return null
    val root = runCatching { JsonParser.parseString(jsonBody) }
        .getOrNull()
        ?.takeIf { it.isJsonObject }
        ?.asJsonObject
        ?: return null

    val playabilityStatus = root.getAsJsonObjectOrNull("playabilityStatus")
    val status = playabilityStatus?.getAsStringOrNull("status")
    if (status != null && !status.equals("OK", ignoreCase = true)) {
        return null
    }

    val streamingData = root.getAsJsonObjectOrNull("streamingData") ?: return null

    data class ProgressiveCandidate(
        val url: String,
        val mimeType: String,
        val height: Int,
        val itag: Int,
        val qualityLabel: String?
    )

    val progressiveCandidates = mutableListOf<ProgressiveCandidate>()
    val formatsArray = streamingData.getAsJsonArrayOrNull("formats")
    if (formatsArray != null) {
        for (element in formatsArray) {
            val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.getAsStringOrNull("url")?.trim().orEmpty()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            val mimeType = obj.getAsStringOrNull("mimeType")?.trim().orEmpty()
            if (!mimeType.contains("video/mp4", ignoreCase = true)) continue

            val itag = obj.getAsIntOrNull("itag") ?: 0
            val rawHeight = obj.getAsIntOrNull("height") ?: 0
            val inferredHeight = when {
                rawHeight > 0 -> rawHeight
                itag == 37 -> 1080
                itag == 22 -> 720
                itag == 59 || itag == 78 -> 480
                itag == 18 -> 360
                else -> 0
            }
            val qualityLabel = obj.getAsStringOrNull("qualityLabel")
                ?: inferredHeight.takeIf { it > 0 }?.let { "${it}p" }

            progressiveCandidates += ProgressiveCandidate(
                url = url,
                mimeType = mimeType,
                height = inferredHeight,
                itag = itag,
                qualityLabel = qualityLabel
            )
        }
    }

    if (progressiveCandidates.isNotEmpty()) {
        val best = progressiveCandidates.maxWithOrNull(
            compareBy<ProgressiveCandidate>(
                // Strongly prefer <= 1080p streams over > 1080p if present
                { if (it.height in 1..1080 || it.height == 0) 1 else 0 },
                // Prefer highest resolution within <= 1080p (e.g., 720p itag 22 > 360p itag 18)
                { it.height },
                // Tie-break on known good progressive itags
                {
                    when (it.itag) {
                        22 -> 3
                        18 -> 2
                        37 -> 1
                        else -> 0
                    }
                }
            )
        )
        if (best != null) {
            return PromoVideoResolution.DirectMedia(
                streamUrl = best.url,
                isHls = false,
                mimeType = best.mimeType,
                qualityLabel = best.qualityLabel,
                videoId = videoId,
                userAgent = userAgent
            )
        }
    }

    val hlsManifestUrl = streamingData.getAsStringOrNull("hlsManifestUrl")?.trim().orEmpty()
    if (hlsManifestUrl.startsWith("http://", ignoreCase = true) ||
        hlsManifestUrl.startsWith("https://", ignoreCase = true)
    ) {
        return PromoVideoResolution.DirectMedia(
            streamUrl = hlsManifestUrl,
            isHls = true,
            mimeType = "application/x-mpegURL",
            qualityLabel = "HLS",
            videoId = videoId,
            userAgent = userAgent
        )
    }

    // Fallback to paired adaptive video/mp4 (H.264/avc1 preferred) + audio/mp4 (AAC) for clients
    // such as IOS 20+ that omit muxed `formats` / `hlsManifestUrl` but expose direct DASH URLs.
    val adaptiveArray = streamingData.getAsJsonArrayOrNull("adaptiveFormats")
    if (adaptiveArray != null) {
        data class AdaptiveVideoCandidate(
            val url: String,
            val mimeType: String,
            val height: Int,
            val bitrate: Long,
            val isAvc1: Boolean,
            val qualityLabel: String?
        )
        data class AdaptiveAudioCandidate(
            val url: String,
            val bitrate: Long,
            val itag: Int
        )

        val videoCandidates = mutableListOf<AdaptiveVideoCandidate>()
        val audioCandidates = mutableListOf<AdaptiveAudioCandidate>()

        for (element in adaptiveArray) {
            val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.getAsStringOrNull("url")?.trim().orEmpty()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            val mimeType = obj.getAsStringOrNull("mimeType")?.trim().orEmpty()
            val bitrate = obj.get("bitrate")?.takeIf { it.isJsonPrimitive }
                ?.runCatching { asLong }?.getOrNull() ?: 0L
            val itag = obj.getAsIntOrNull("itag") ?: 0

            if (mimeType.contains("video/mp4", ignoreCase = true)) {
                val height = obj.getAsIntOrNull("height") ?: 0
                val isAvc1 = mimeType.contains("avc1", ignoreCase = true)
                val label = obj.getAsStringOrNull("qualityLabel")
                    ?: height.takeIf { it > 0 }?.let { "${it}p" }
                videoCandidates += AdaptiveVideoCandidate(
                    url = url,
                    mimeType = mimeType,
                    height = height,
                    bitrate = bitrate,
                    isAvc1 = isAvc1,
                    qualityLabel = label
                )
            } else if (mimeType.contains("audio/mp4", ignoreCase = true)) {
                audioCandidates += AdaptiveAudioCandidate(
                    url = url,
                    bitrate = bitrate,
                    itag = itag
                )
            }
        }

        val bestVideo = videoCandidates.maxWithOrNull(
            compareBy<AdaptiveVideoCandidate>(
                { if (it.isAvc1) 1 else 0 },
                { if (it.height in 1..1080) 1 else 0 },
                { if (it.height == 720) 2 else if (it.height in 360..1080) 1 else 0 },
                { it.height },
                { it.bitrate }
            )
        )
        val bestAudio = audioCandidates.maxWithOrNull(
            compareBy<AdaptiveAudioCandidate>(
                { if (it.itag == 140) 2 else 1 },
                { it.bitrate }
            )
        )

        if (bestVideo != null && bestAudio != null) {
            return PromoVideoResolution.DirectMedia(
                streamUrl = bestVideo.url,
                audioUrl = bestAudio.url,
                isHls = false,
                mimeType = bestVideo.mimeType,
                qualityLabel = bestVideo.qualityLabel,
                videoId = videoId,
                userAgent = userAgent
            )
        }
    }

    return null
}

/**
 * Resolves app promo trailer URLs (YouTube URLs or direct MP4/HLS streams) into a native
 * Media3 ExoPlayer [PromoVideoResolution.DirectMedia] stream whenever possible, with a fast
 * bounded timeout and thread-safe in-memory caching.
 */
object PromoVideoStreamResolver {

    private const val INNERTUBE_PLAYER_ENDPOINT =
        "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val RESOLVE_TIMEOUT_MS = 7_500L
    private const val DIRECT_CACHE_TTL_MS = 20L * 60L * 1000L
    private const val FALLBACK_CACHE_TTL_MS = 2L * 60L * 1000L

    private data class CacheEntry(
        val resolution: PromoVideoResolution,
        val expiresAtMs: Long
    )

    private data class InnertubeClientProfile(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val payloadJson: (String) -> String
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val probeClient: OkHttpClient by lazy {
        NetworkModule.fastOkHttpClient.newBuilder()
            .connectTimeout(4_000L, TimeUnit.MILLISECONDS)
            .readTimeout(4_000L, TimeUnit.MILLISECONDS)
            .writeTimeout(4_000L, TimeUnit.MILLISECONDS)
            .callTimeout(5_000L, TimeUnit.MILLISECONDS)
            .build()
    }

    private val clientProfiles = listOf(
        InnertubeClientProfile(
            clientName = "IOS",
            clientVersion = "20.10.4",
            clientIdHeader = "5",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
            payloadJson = { videoId ->
                """
                {
                  "videoId": "$videoId",
                  "context": {
                    "client": {
                      "clientName": "IOS",
                      "clientVersion": "20.10.4",
                      "deviceMake": "Apple",
                      "deviceModel": "iPhone16,2",
                      "osName": "iPhone",
                      "osVersion": "18.3.2.22D82",
                      "hl": "en",
                      "gl": "US"
                    }
                  },
                  "contentCheckOk": true,
                  "racyCheckOk": true
                }
                """.trimIndent()
            }
        ),
        InnertubeClientProfile(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            clientIdHeader = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            payloadJson = { videoId ->
                """
                {
                  "videoId": "$videoId",
                  "context": {
                    "client": {
                      "clientName": "ANDROID_VR",
                      "clientVersion": "1.60.19",
                      "androidSdkVersion": 32,
                      "hl": "en",
                      "gl": "US"
                    }
                  },
                  "contentCheckOk": true,
                  "racyCheckOk": true
                }
                """.trimIndent()
            }
        ),
        InnertubeClientProfile(
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientVersion = "2.0",
            clientIdHeader = "85",
            userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            payloadJson = { videoId ->
                """
                {
                  "videoId": "$videoId",
                  "context": {
                    "client": {
                      "clientName": "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                      "clientVersion": "2.0",
                      "hl": "en",
                      "gl": "US"
                    },
                    "thirdParty": {
                      "embedUrl": "https://www.youtube.com/"
                    }
                  },
                  "contentCheckOk": true,
                  "racyCheckOk": true
                }
                """.trimIndent()
            }
        )
    )

    /**
     * Resolves [videoUrl] (with optional [youtubeVideoIdHint]) off the main thread.
     * Direct `.mp4` / `.m3u8` URLs pass through immediately without network probing.
     * YouTube URLs are resolved via Innertube with a strict 4s total timeout and cached.
     */
    suspend fun resolve(
        videoUrl: String,
        youtubeVideoIdHint: String? = null
    ): PromoVideoResolution {
        val trimmedUrl = videoUrl.trim()
        if (isDirectMediaUrl(trimmedUrl)) {
            val isHls = trimmedUrl.substringBefore('#').substringBefore('?')
                .endsWith(".m3u8", ignoreCase = true)
            return PromoVideoResolution.DirectMedia(
                streamUrl = trimmedUrl,
                isHls = isHls,
                mimeType = if (isHls) "application/x-mpegURL" else "video/mp4",
                videoId = null
            )
        }

        val videoId = extractYouTubeVideoId(trimmedUrl)
            ?: extractYouTubeVideoId(youtubeVideoIdHint)
            ?: return PromoVideoResolution.FallbackEmbed(null)

        val now = System.currentTimeMillis()
        cache[videoId]?.let { cached ->
            if (now < cached.expiresAtMs) {
                return cached.resolution
            }
        }

        val resolved = withContext(Dispatchers.IO) {
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                resolveYouTubeVideoId(videoId)
            }
        } ?: PromoVideoResolution.FallbackEmbed(videoId)

        val ttl = when (resolved) {
            is PromoVideoResolution.DirectMedia -> DIRECT_CACHE_TTL_MS
            is PromoVideoResolution.FallbackEmbed -> FALLBACK_CACHE_TTL_MS
        }
        cache[videoId] = CacheEntry(
            resolution = resolved,
            expiresAtMs = System.currentTimeMillis() + ttl
        )
        return resolved
    }

    /**
     * Evicts a cached entry for [videoUrlOrId] (e.g., if a signed URL expires mid-playback).
     */
    fun invalidate(videoUrlOrId: String?) {
        val key = extractYouTubeVideoId(videoUrlOrId) ?: return
        cache.remove(key)
    }

    private fun resolveYouTubeVideoId(videoId: String): PromoVideoResolution {
        for (profile in clientProfiles) {
            val body = profile.payloadJson(videoId).toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(INNERTUBE_PLAYER_ENDPOINT)
                .post(body)
                .header("User-Agent", profile.userAgent)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Origin", "https://www.youtube.com")
                .header("X-YouTube-Client-Name", profile.clientIdHeader)
                .header("X-YouTube-Client-Version", profile.clientVersion)
                .build()

            val responseBody = runCatching {
                probeClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body.string()
                }
            }.getOrNull() ?: continue

            val candidate = parsePlayableStreamFromInnertubeJson(
                jsonBody = responseBody,
                videoId = videoId,
                userAgent = profile.userAgent
            ) ?: continue

            if (validateStreamReachable(candidate.streamUrl, profile.userAgent)) {
                return candidate
            }
        }
        return PromoVideoResolution.FallbackEmbed(videoId)
    }

    private fun validateStreamReachable(streamUrl: String, userAgent: String): Boolean {
        val rangeRequest = Request.Builder()
            .url(streamUrl)
            .get()
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-1")
            .build()

        val rangeCode = runCatching {
            probeClient.newCall(rangeRequest).execute().use { it.code }
        }.getOrNull()

        if (rangeCode == 200 || rangeCode == 206) return true
        if (rangeCode != 405 && rangeCode != 416) return false

        val headRequest = Request.Builder()
            .url(streamUrl)
            .head()
            .header("User-Agent", userAgent)
            .build()

        val headCode = runCatching {
            probeClient.newCall(headRequest).execute().use { it.code }
        }.getOrNull()

        return headCode == 200 || headCode == 206
    }
}

private fun parseQueryParams(rawQuery: String?): Map<String, List<String>> {
    if (rawQuery.isNullOrBlank()) return emptyMap()
    val result = LinkedHashMap<String, MutableList<String>>()
    for (pair in rawQuery.split('&')) {
        if (pair.isBlank()) continue
        val idx = pair.indexOf('=')
        val key = if (idx >= 0) pair.substring(0, idx) else pair
        val value = if (idx >= 0) pair.substring(idx + 1) else ""
        if (key.isNotBlank()) {
            result.getOrPut(key) { mutableListOf() }.add(value)
        }
    }
    return result
}

private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? {
    val el: JsonElement = get(key) ?: return null
    return if (el.isJsonObject) el.asJsonObject else null
}

private fun JsonObject.getAsJsonArrayOrNull(key: String) =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray

private fun JsonObject.getAsStringOrNull(key: String): String? {
    val el = get(key) ?: return null
    return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
}

private fun JsonObject.getAsIntOrNull(key: String): Int? {
    val el = get(key) ?: return null
    return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
        runCatching { el.asInt }.getOrNull()
    } else {
        null
    }
}
