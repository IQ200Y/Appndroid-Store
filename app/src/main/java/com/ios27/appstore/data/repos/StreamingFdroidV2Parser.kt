package com.ios27.appstore.data.repos

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Memory-safe streaming parser for F-Droid `index-v2.json` repositories.
 * Reads one package object at a time via [JsonReader] and flushes batches
 * to Room so 30+ MB indices never load into memory as a String or DOM tree.
 */
object StreamingFdroidV2Parser {
    private const val BATCH_SIZE = 80
    private const val MAX_VERSIONS_PER_APP = 8

    data class ParseSummary(
        val repoName: String?,
        val repoTimestamp: Long,
        val totalParsed: Int
    )

    suspend fun parse(
        stream: InputStream,
        repoId: String,
        baseUrl: String,
        onBatch: suspend (List<FdroidAppEntity>) -> Unit
    ): ParseSummary {
        val cleanBase = baseUrl.trimEnd('/')
        var repoName: String? = null
        var repoTimestamp = 0L
        var totalParsed = 0
        val batch = ArrayList<FdroidAppEntity>(BATCH_SIZE)

        JsonReader(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32 * 1024)).use { reader ->
            reader.isLenient = true
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                return ParseSummary(null, 0L, 0)
            }
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "repo" -> {
                        val (name, ts) = readRepoHeader(reader)
                        if (!name.isNullOrBlank()) repoName = name
                        if (ts > 0L) repoTimestamp = ts
                    }
                    "packages" -> {
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val pkg = reader.nextName()
                                val entity = readPackageEntry(reader, repoId, cleanBase, pkg)
                                if (entity != null) {
                                    batch += entity
                                    totalParsed++
                                    if (batch.size >= BATCH_SIZE) {
                                        onBatch(batch.toList())
                                        batch.clear()
                                    }
                                }
                            }
                            reader.endObject()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }

        if (batch.isNotEmpty()) {
            onBatch(batch.toList())
            batch.clear()
        }
        return ParseSummary(repoName, repoTimestamp, totalParsed)
    }

    private fun readRepoHeader(reader: JsonReader): Pair<String?, Long> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null to 0L
        }
        var name: String? = null
        var timestamp = 0L
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> name = readLocalizedString(reader)
                "timestamp" -> timestamp = readSafeLong(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return name to timestamp
    }

    private fun readPackageEntry(
        reader: JsonReader,
        repoId: String,
        cleanBase: String,
        pkg: String
    ): FdroidAppEntity? {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var name = ""
        var summary = ""
        var description = ""
        var developer = ""
        var license = ""
        var iconRelPath: String? = null
        var screenshots = emptyList<String>()
        var categories = emptyList<String>()
        var lastUpdated = 0L
        val versions = ArrayList<FdroidVersionEntry>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "metadata" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "name" -> name = readLocalizedString(reader).orEmpty()
                                "summary" -> summary = readLocalizedString(reader).orEmpty()
                                "description" -> description = readLocalizedString(reader).orEmpty()
                                "authorName" -> developer = readSafeString(reader).orEmpty()
                                "license" -> license = readSafeString(reader).orEmpty()
                                "lastUpdated" -> lastUpdated = readSafeLong(reader)
                                "categories" -> categories = readStringArray(reader)
                                "icon" -> iconRelPath = readLocalizedFilePath(reader)
                                "screenshots" -> screenshots = readScreenshots(reader, cleanBase)
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                "versions" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            reader.nextName() // sha256 version key
                            val entry = readVersionEntry(reader, cleanBase)
                            if (entry != null) versions += entry
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (pkg.isBlank() || versions.isEmpty()) return null

        val sortedVersions = versions
            .sortedWith(compareByDescending<FdroidVersionEntry> { it.versionCode }.thenByDescending { it.addedMs })
            .take(MAX_VERSIONS_PER_APP)
        val latest = sortedVersions.first()
        val resolvedName = name.ifBlank { pkg.substringAfterLast('.') }
        val iconUrl = iconRelPath?.takeIf { it.isNotBlank() }?.let { rel ->
            if (rel.startsWith("http://") || rel.startsWith("https://")) rel
            else "$cleanBase/${rel.trimStart('/')}"
        }

        val screenshotsJson = JSONArray().apply {
            screenshots.take(6).forEach { put(it) }
        }.toString()

        val versionsJson = serializeVersions(sortedVersions)

        return FdroidAppEntity(
            repoId = repoId,
            packageName = pkg,
            name = resolvedName,
            summary = summary,
            description = description.take(4000),
            developer = developer,
            license = license,
            iconUrl = iconUrl,
            screenshotsJson = screenshotsJson,
            categories = categories.joinToString(","),
            latestVersionName = latest.versionName,
            latestVersionCode = latest.versionCode,
            latestApkUrl = latest.apkUrl,
            latestSha256 = latest.sha256,
            latestSizeBytes = latest.sizeBytes,
            latestMinSdk = latest.minSdk,
            latestSignerSha256 = latest.signerSha256,
            versionsJson = versionsJson,
            updatedAtMs = maxOf(lastUpdated, latest.addedMs)
        )
    }

    private fun readVersionEntry(reader: JsonReader, cleanBase: String): FdroidVersionEntry? {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }
        var added = 0L
        var filePath = ""
        var sha256 = ""
        var size = 0L
        var versionName = ""
        var versionCode = 0L
        var minSdk = 0
        var abis = emptyList<String>()
        var signerSha256 = ""

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "added" -> added = readSafeLong(reader)
                "file" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "name" -> filePath = readSafeString(reader).orEmpty()
                                "sha256" -> sha256 = readSafeString(reader).orEmpty()
                                "size" -> size = readSafeLong(reader)
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                "manifest" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "versionName" -> versionName = readSafeString(reader).orEmpty()
                                "versionCode" -> versionCode = readSafeLong(reader)
                                "nativecode" -> abis = readStringArray(reader)
                                "usesSdk" -> {
                                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "minSdkVersion" -> minSdk = readSafeLong(reader).toInt()
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                "signer" -> {
                                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "sha256" -> {
                                                    val signers = readStringArray(reader)
                                                    if (signers.isNotEmpty()) signerSha256 = signers.first()
                                                }
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (filePath.isBlank() || versionCode <= 0L) return null
        val apkUrl = if (filePath.startsWith("http://") || filePath.startsWith("https://")) {
            filePath
        } else {
            "$cleanBase/${filePath.trimStart('/')}"
        }
        return FdroidVersionEntry(
            versionName = versionName.ifBlank { versionCode.toString() },
            versionCode = versionCode,
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = size,
            minSdk = minSdk,
            abis = abis,
            addedMs = added,
            signerSha256 = signerSha256
        )
    }

    private fun localePriority(localeKey: String): Int {
        val norm = localeKey.replace('_', '-').trim()
        val deviceLocale = Locale.getDefault()
        val deviceTag = deviceLocale.toLanguageTag()
        val deviceLang = deviceLocale.language
        return when {
            norm.equals(deviceTag, ignoreCase = true) -> 5
            deviceLang.isNotBlank() &&
                (norm.equals(deviceLang, ignoreCase = true) || norm.startsWith("$deviceLang-", ignoreCase = true)) -> 4
            norm.equals("en-US", ignoreCase = true) -> 3
            norm.equals("en", ignoreCase = true) -> 2
            norm.startsWith("en-", ignoreCase = true) -> 1
            else -> 0
        }
    }

    private fun readLocalizedString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.STRING -> reader.nextString()
            JsonToken.BEGIN_OBJECT -> {
                var bestValue: String? = null
                var bestScore = -1
                reader.beginObject()
                while (reader.hasNext()) {
                    val locale = reader.nextName()
                    val value = readSafeString(reader)?.trim()
                    if (!value.isNullOrBlank()) {
                        val score = localePriority(locale)
                        if (score > bestScore) {
                            bestScore = score
                            bestValue = value
                        }
                    }
                }
                reader.endObject()
                bestValue
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readLocalizedFilePath(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.STRING -> reader.nextString()
            JsonToken.BEGIN_OBJECT -> {
                var bestPath: String? = null
                var bestScore = -1
                reader.beginObject()
                while (reader.hasNext()) {
                    val locale = reader.nextName()
                    val path = when (reader.peek()) {
                        JsonToken.STRING -> reader.nextString()
                        JsonToken.BEGIN_OBJECT -> readFileNameFromObj(reader)
                        else -> {
                            reader.skipValue()
                            null
                        }
                    }?.trim()
                    if (!path.isNullOrBlank()) {
                        val score = localePriority(locale)
                        if (score > bestScore) {
                            bestScore = score
                            bestPath = path
                        }
                    }
                }
                reader.endObject()
                bestPath
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readScreenshots(reader: JsonReader, cleanBase: String): List<String> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return emptyList()
        }
        var phoneUrls = emptyList<String>()
        var fallbackUrls = emptyList<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val formFactor = reader.nextName()
            val urls = readLocalizedFilePathList(reader, cleanBase)
            if (urls.isNotEmpty()) {
                if (formFactor == "phone") phoneUrls = urls
                else if (fallbackUrls.isEmpty()) fallbackUrls = urls
            }
        }
        reader.endObject()
        return if (phoneUrls.isNotEmpty()) phoneUrls else fallbackUrls
    }

    private fun readLocalizedFilePathList(reader: JsonReader, cleanBase: String): List<String> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return emptyList()
        }
        var preferred = emptyList<String>()
        var fallback = emptyList<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val locale = reader.nextName()
            val list = ArrayList<String>()
            if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                reader.beginArray()
                while (reader.hasNext()) {
                    val rel = when (reader.peek()) {
                        JsonToken.STRING -> reader.nextString()
                        JsonToken.BEGIN_OBJECT -> readFileNameFromObj(reader)
                        else -> {
                            reader.skipValue()
                            null
                        }
                    }
                    if (!rel.isNullOrBlank()) {
                        list += if (rel.startsWith("http://") || rel.startsWith("https://")) {
                            rel
                        } else {
                            "$cleanBase/${rel.trimStart('/')}"
                        }
                    }
                }
                reader.endArray()
            } else {
                reader.skipValue()
            }
            if (list.isNotEmpty()) {
                if (fallback.isEmpty()) fallback = list
                if (locale.equals("en-US", true) || locale.equals("en", true)) {
                    preferred = list
                }
            }
        }
        reader.endObject()
        return if (preferred.isNotEmpty()) preferred else fallback
    }

    private fun readFileNameFromObj(reader: JsonReader): String? {
        var name: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> name = readSafeString(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return name
    }

    private fun readStringArray(reader: JsonReader): List<String> {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return emptyList()
        }
        val list = ArrayList<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            readSafeString(reader)?.takeIf { it.isNotBlank() }?.let { list += it }
        }
        reader.endArray()
        return list
    }

    private fun readSafeString(reader: JsonReader): String? = when (reader.peek()) {
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> reader.nextString()
        JsonToken.BOOLEAN -> reader.nextBoolean().toString()
        JsonToken.NULL -> {
            reader.nextNull()
            null
        }
        else -> {
            reader.skipValue()
            null
        }
    }

    private fun readSafeLong(reader: JsonReader): Long = when (reader.peek()) {
        JsonToken.NUMBER -> runCatching { reader.nextLong() }.getOrDefault(0L)
        JsonToken.STRING -> reader.nextString().toLongOrNull() ?: 0L
        JsonToken.NULL -> {
            reader.nextNull()
            0L
        }
        else -> {
            reader.skipValue()
            0L
        }
    }

    fun serializeVersions(versions: List<FdroidVersionEntry>): String {
        val arr = JSONArray()
        for (v in versions) {
            arr.put(
                JSONObject().apply {
                    put("vn", v.versionName)
                    put("vc", v.versionCode)
                    put("u", v.apkUrl)
                    if (v.sha256.isNotBlank()) put("h", v.sha256)
                    if (v.sizeBytes > 0L) put("s", v.sizeBytes)
                    if (v.minSdk > 0) put("ms", v.minSdk)
                    if (v.addedMs > 0L) put("a", v.addedMs)
                    if (v.signerSha256.isNotBlank()) put("sig", v.signerSha256)
                    if (v.abis.isNotEmpty()) put("ab", JSONArray(v.abis))
                }
            )
        }
        return arr.toString()
    }

    fun deserializeVersions(json: String): List<FdroidVersionEntry> {
        if (json.isBlank() || json == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val abisArr = obj.optJSONArray("ab")
                    val abis = buildList {
                        if (abisArr != null) {
                            for (j in 0 until abisArr.length()) {
                                abisArr.optString(j).takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                    }
                    val url = obj.optString("u").trim()
                    if (url.isBlank()) continue
                    add(
                        FdroidVersionEntry(
                            versionName = obj.optString("vn"),
                            versionCode = obj.optLong("vc"),
                            apkUrl = url,
                            sha256 = obj.optString("h"),
                            sizeBytes = obj.optLong("s"),
                            minSdk = obj.optInt("ms"),
                            abis = abis,
                            addedMs = obj.optLong("a"),
                            signerSha256 = obj.optString("sig")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
