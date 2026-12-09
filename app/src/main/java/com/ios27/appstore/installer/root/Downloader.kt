package com.ios27.appstore.installer.root

import android.content.Context
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.repos.DeepArchiveWebEngine
import com.ios27.appstore.data.settings.DownloadSpeedLimiter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request

/** Thrown when a resumable download is paused cooperatively; its `.part` file stays intact on disk. */
class DownloadPausedException(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val partialFilePath: String
) : IOException("Download paused")

/** Thrown when an HTTP download returns a non-2xx status code (e.g. 403/410/416). */
class HttpStatusException(
    val code: Int,
    message: String
) : IOException(message)

/**
 * Streaming APK downloader backed by OkHttp.
 *
 * The response body is consumed as a stream and written straight to a fresh
 * file in the application cache directory, so arbitrarily large APKs never
 * have to be held in memory. Redirects (including HTTPS -> HTTP downgrades
 * where permitted by OkHttp) are followed automatically and a fixed call
 * timeout is deliberately NOT used, otherwise slow links would abort large
 * downloads. Cancellation is cooperative: the caller supplies [cancelled]
 * which is polled inside the read loop; when it turns true the partial file
 * is deleted and an [IOException] is thrown. All failures clean up after
 * themselves, so no half-written APK is ever left behind.
 */
object Downloader {
    private const val BUFFER_SIZE = 64 * 1024

    private val client: OkHttpClient get() = NetworkModule.downloadOkHttpClient

    /**
     * Downloads [url] into a unique temp file under `cacheDir/installer_downloads`.
     *
     * @param fileName hint used for the temp file prefix (the actual file name
     *                 is made unique by [File.createTempFile]).
     * @param cancelled polled before every read; returning true aborts the download.
     * @param onProgress invoked with (bytesRead, totalBytes); totalBytes is -1
     *                   when the server does not advertise a content length.
     * @return the complete, fully flushed file.
     */
    fun download(
        context: Context,
        url: String,
        fileName: String? = null,
        cancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): File = downloadToDir(
        dir = File(context.cacheDir, "installer_downloads"),
        url = url,
        fileName = fileName,
        cancelled = cancelled,
        onProgress = onProgress
    )

    internal fun downloadToDir(
        dir: File,
        url: String,
        fileName: String? = null,
        cancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): File {
        require(url.isNotBlank()) { "Download URL is blank" }

        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create cache directory ${dir.absolutePath}")
        }
        val seed = fileName?.takeIf { it.isNotBlank() } ?: nameFromUrl(url)
        val extension = when {
            seed.endsWith(".xapk", true) -> ".xapk"
            seed.endsWith(".apkm", true) -> ".apkm"
            seed.endsWith(".apks", true) -> ".apks"
            seed.endsWith(".zip", true) -> ".zip"
            else -> ".apk"
        }
        val prefix = sanitize(seed.substringBefore('.')).let {
            val s = if (it.length < 3) it + "apk" else it
            s.take(32)
        }
        // Preserve bundle extensions so collectApkFiles() expands XAPK/APKM
        // archives into their component APKs instead of treating them as a
        // single flat APK.
        val target = File.createTempFile("$prefix-", extension, dir)

        var completed = false
        try {
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "iOS27AppStore/1.0 (Android)")
            DeepArchiveWebEngine.getHeadersForUrl(url)?.forEach { (key, value) ->
                requestBuilder.header(key, value)
            }
            val request = requestBuilder.build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} while downloading $url")
                }
                val body = response.body
                val total = body.contentLength()

                target.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var readTotal = 0L
                        while (true) {
                            if (cancelled()) throw IOException("Download cancelled")
                            val chunkSize = DownloadSpeedLimiter.recommendedChunkSize(BUFFER_SIZE)
                            val n = input.read(buffer, 0, chunkSize)
                            if (n == -1) break
                            if (n > 0) {
                                out.write(buffer, 0, n)
                                readTotal += n.toLong()
                                onProgress(readTotal, total)
                                DownloadSpeedLimiter.acquire(n, cancelled)
                            }
                        }
                        out.flush()
                    }
                }
            }
            if (cancelled()) throw IOException("Download cancelled")
            completed = true
            return target
        } finally {
            if (!completed && target.exists() && !target.delete()) {
                target.deleteOnExit()
            }
        }
    }

    /**
     * Downloads [url] into [partFile] with HTTP `Range` resume support and moves it to
     * [finalFile] upon completion.
     *
     * - When [partFile] already has bytes on disk (or [resumeFromBytes] > 0 with existing `.part`
     *   bytes), sends `Range: bytes=$startOffset-`.
     * - HTTP 206 Partial Content appends to [partFile]; HTTP 200 restarts smoothly from byte 0.
     * - When [paused] becomes true, flushes [partFile], preserves it on disk, and throws
     *   [DownloadPausedException].
     * - On [cancelled] or any error, deletes [partFile] cleanly in `finally`.
     */
    fun downloadResumable(
        partFile: File,
        finalFile: File,
        url: String,
        resumeFromBytes: Long = 0L,
        paused: () -> Boolean = { false },
        cancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): File = downloadResumableInternal(
        partFile = partFile,
        finalFile = finalFile,
        url = url,
        resumeFromBytes = resumeFromBytes,
        paused = paused,
        cancelled = cancelled,
        preservePartOnStatusCodes = emptySet(),
        onProgress = onProgress
    )

    internal fun downloadResumableInternal(
        partFile: File,
        finalFile: File,
        url: String,
        resumeFromBytes: Long = 0L,
        paused: () -> Boolean = { false },
        cancelled: () -> Boolean = { false },
        preservePartOnStatusCodes: Set<Int> = emptySet(),
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): File {
        require(url.isNotBlank()) { "Download URL is blank" }
        partFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Cannot create cache directory ${parent.absolutePath}")
            }
        }
        finalFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Cannot create target directory ${parent.absolutePath}")
            }
        }

        val diskLength = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        val startOffset = when {
            diskLength > 0L -> diskLength
            resumeFromBytes > 0L -> 0L
            else -> 0L
        }

        if (cancelled()) {
            deleteQuietly(partFile)
            throw IOException("Download cancelled")
        }
        if (paused()) {
            throw DownloadPausedException(startOffset, -1L, partFile.absolutePath)
        }

        var completed = false
        var pausedOut = false
        var preservePartOnHttpError = false
        var finalCreatedByCopy = false

        try {
            val requestBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "iOS27AppStore/1.0 (Android)")
            DeepArchiveWebEngine.getHeadersForUrl(url)?.forEach { (key, value) ->
                requestBuilder.header(key, value)
            }
            if (startOffset > 0L) {
                requestBuilder.header("Range", "bytes=$startOffset-")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code in preservePartOnStatusCodes && diskLength > 0L) {
                        preservePartOnHttpError = true
                    }
                    throw HttpStatusException(response.code, "HTTP ${response.code} while downloading $url")
                }

                val body = response.body
                val isPartial = startOffset > 0L && response.code == 206
                val contentRange = response.header("Content-Range")
                val effectiveOffset = if (isPartial) {
                    val parsedStart = parseRangeStartFromContentRange(contentRange)
                    when {
                        parsedStart == null -> startOffset
                        parsedStart == 0L -> 0L
                        parsedStart < startOffset -> {
                            RandomAccessFile(partFile, "rw").use { it.setLength(parsedStart) }
                            parsedStart
                        }
                        else -> startOffset
                    }
                } else {
                    0L
                }
                val appendMode = isPartial && effectiveOffset > 0L
                val total = if (isPartial) {
                    parseTotalBytesFromContentRange(contentRange, effectiveOffset, body.contentLength())
                } else {
                    body.contentLength()
                }

                var readTotal = effectiveOffset
                if (appendMode && readTotal > 0L) {
                    onProgress(readTotal, total)
                }

                FileOutputStream(partFile, appendMode).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            if (cancelled()) throw IOException("Download cancelled")
                            if (paused()) {
                                out.flush()
                                pausedOut = true
                                throw DownloadPausedException(readTotal, total, partFile.absolutePath)
                            }
                            val chunkSize = DownloadSpeedLimiter.recommendedChunkSize(BUFFER_SIZE)
                            val n = input.read(buffer, 0, chunkSize)
                            if (n == -1) break
                            if (n > 0) {
                                out.write(buffer, 0, n)
                                readTotal += n.toLong()
                                onProgress(readTotal, total)
                                DownloadSpeedLimiter.acquire(n) { cancelled() || paused() }
                            }
                        }
                        out.flush()
                    }
                }
            }

            if (cancelled()) throw IOException("Download cancelled")
            if (finalFile.exists() && !finalFile.delete()) {
                throw IOException("Cannot replace existing file ${finalFile.absolutePath}")
            }
            if (!partFile.renameTo(finalFile)) {
                finalCreatedByCopy = true
                partFile.inputStream().use { input ->
                    finalFile.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            output.write(buffer, 0, n)
                        }
                        output.flush()
                    }
                }
                deleteQuietly(partFile)
            }
            completed = true
            return finalFile
        } finally {
            if (!completed) {
                if (finalCreatedByCopy) {
                    deleteQuietly(finalFile)
                }
                if (!pausedOut && !preservePartOnHttpError) {
                    deleteQuietly(partFile)
                }
            }
        }
    }

    internal fun parseRangeStartFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val trimmed = header.trim()
        val afterUnit = if (trimmed.startsWith("bytes", ignoreCase = true)) {
            trimmed.substring(5).trim()
        } else {
            trimmed
        }
        val dashIdx = afterUnit.indexOf('-')
        if (dashIdx <= 0) return null
        return afterUnit.substring(0, dashIdx).trim().toLongOrNull()?.takeIf { it >= 0L }
    }

    internal fun parseTotalBytesFromContentRange(
        header: String?,
        startOffset: Long,
        bodyContentLength: Long
    ): Long {
        if (!header.isNullOrBlank()) {
            val slashIdx = header.lastIndexOf('/')
            if (slashIdx >= 0 && slashIdx + 1 < header.length) {
                val totalToken = header.substring(slashIdx + 1).trim()
                if (totalToken != "*") {
                    totalToken.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
                }
            }
        }
        return if (bodyContentLength > 0L) startOffset + bodyContentLength else -1L
    }

    private fun deleteQuietly(file: File) {
        if (file.exists() && !file.delete()) {
            file.deleteOnExit()
        }
    }

    /** Convenience overload for callers that already own an [AtomicBoolean] flag. */
    fun download(
        context: Context,
        url: String,
        fileName: String?,
        cancelled: AtomicBoolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): File = download(context, url, fileName, { cancelled.get() }, onProgress)

    private fun nameFromUrl(url: String): String = try {
        val withoutQuery = url.substringBefore('?').substringBefore('#')
        withoutQuery.substringAfterLast('/').ifBlank { "apk" }
    } catch (_: Throwable) {
        "apk"
    }

    private fun sanitize(raw: String): String {
        val sb = StringBuilder()
        for (c in raw) {
            if (c.isLetterOrDigit() || c == '-' || c == '_') sb.append(c)
            if (sb.length >= 40) break
        }
        return sb.toString().lowercase(Locale.ROOT)
    }
}
