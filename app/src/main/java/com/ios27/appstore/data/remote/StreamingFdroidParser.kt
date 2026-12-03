package com.ios27.appstore.data.remote

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.reflect.TypeToken
import okhttp3.ResponseBody
import java.io.InputStream
import java.io.InputStreamReader
import java.lang.reflect.Type

/**
 * Streaming parser for the real IzzyOnDroid/F-Droid `index-v1.json`.
 *
 * Instead of materializing the entire (tens of MB) JSON tree, this walks the
 * document with Gson's [JsonReader] over the OkHttp response byte stream. App DTOs
 * are buffered keyed by package name; each `packages` entry is paired with its app
 * and emitted in batches of [BATCH_SIZE] via [onBatch]. The repository batch-upserts
 * each batch into Room, so peak memory stays bounded regardless of catalog size.
 *
 * The real index writes `repo` before `apps`/`packages`, so the repository
 * timestamp is available when batches are emitted. If a producer reorders keys
 * (e.g. `packages` before `apps`), unmatched package lists are buffered until
 * `apps` arrives and paired immediately afterward.
 */
object StreamingFdroidParser {

    const val BATCH_SIZE = 100

    /** One fully parsed catalog entry, ready to map to AppInfo by the repository. */
    data class ParsedApp(
        val packageName: String,
        val app: FdroidApp,
        val versions: List<FdroidPackage>,
        val repoTimestamp: Long
    )

    suspend fun parse(
        body: ResponseBody,
        gson: Gson,
        onBatch: suspend (List<ParsedApp>) -> Unit
    ) {
        body.byteStream().use { stream ->
            parse(stream, gson, onBatch)
        }
    }

    suspend fun parse(
        stream: InputStream,
        gson: Gson,
        onBatch: suspend (List<ParsedApp>) -> Unit
    ) {
        val packageListType: Type = object : TypeToken<List<FdroidPackage>>() {}.type
        val apps = LinkedHashMap<String, FdroidApp>()
        val seenPackages = HashSet<String>()
        val deferredPackages = LinkedHashMap<String, List<FdroidPackage>>()
        val batch = ArrayList<ParsedApp>(BATCH_SIZE)
        var repoTimestamp = 0L
        var appsParsed = false

        suspend fun emitEntry(pkg: String, app: FdroidApp, versions: List<FdroidPackage>) {
            seenPackages += pkg
            batch += ParsedApp(pkg, app, versions, repoTimestamp)
            if (batch.size >= BATCH_SIZE) {
                onBatch(batch.toList())
                batch.clear()
            }
        }

        JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            reader.isLenient = true
            if (reader.peek() != JsonToken.BEGIN_OBJECT) return
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "repo" -> repoTimestamp = parseRepoTimestamp(reader, gson)
                    "apps" -> {
                        parseApps(reader, gson, apps)
                        appsParsed = true
                        if (deferredPackages.isNotEmpty()) {
                            for ((pkg, versions) in deferredPackages) {
                                val app = apps[pkg] ?: continue
                                emitEntry(pkg, app, versions)
                            }
                            deferredPackages.clear()
                        }
                    }
                    "packages" -> parsePackages(reader, gson, packageListType) { pkg, versions ->
                        val app = apps[pkg]
                        if (app != null) {
                            emitEntry(pkg, app, versions)
                        } else if (!appsParsed) {
                            deferredPackages[pkg] = versions
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }

        // Listings with no `packages` entry have no downloadable APK; emit them
        // at the end so they still appear in the catalog with a null apkUrl.
        for ((pkg, app) in apps) {
            if (pkg !in seenPackages) {
                emitEntry(pkg, app, emptyList())
            }
        }
        if (batch.isNotEmpty()) onBatch(batch.toList())
    }

    private fun parseRepoTimestamp(reader: JsonReader, gson: Gson): Long {
        if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            return 0L
        }
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return 0L
        }
        return gson.fromJson<FdroidRepo>(reader, FdroidRepo::class.java)?.timestamp ?: 0L
    }

    private fun parseApps(
        reader: JsonReader,
        gson: Gson,
        into: MutableMap<String, FdroidApp>
    ) {
        when (reader.peek()) {
            // index-v1.json writes apps as an array of objects, each carrying
            // its own packageName (not a packageName-keyed object).
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) {
                    val app: FdroidApp? = gson.fromJson(reader, FdroidApp::class.java)
                    val key = app?.packageName
                    if (app != null && !key.isNullOrBlank()) into[key] = app
                }
                reader.endArray()
            }
            // Older/other producers use a packageName-keyed object.
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    val app: FdroidApp? = gson.fromJson(reader, FdroidApp::class.java)
                    if (app != null) into[key] = app
                }
                reader.endObject()
            }
            JsonToken.NULL -> reader.nextNull()
            else -> reader.skipValue()
        }
    }

    private suspend fun parsePackages(
        reader: JsonReader,
        gson: Gson,
        packageListType: Type,
        onEntry: suspend (String, List<FdroidPackage>) -> Unit
    ) {
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (reader.peek() == JsonToken.NULL) {
                        reader.nextNull()
                        onEntry(key, emptyList())
                    } else {
                        val versions: List<FdroidPackage>? = gson.fromJson(reader, packageListType)
                        onEntry(key, versions.orEmpty())
                    }
                }
                reader.endObject()
            }
            JsonToken.NULL -> reader.nextNull()
            else -> reader.skipValue()
        }
    }
}
