package com.ios27.appstore.data.remote.play

import com.ios27.appstore.installer.root.DownloadPausedException
import com.ios27.appstore.installer.root.Downloader
import com.ios27.appstore.installer.root.HttpStatusException
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class HttpStreamingDownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private var port: Int = 0

    @Before
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        port = server.address.port
    }

    @After
    fun stopServer() {
        server.stop(0)
    }

    @Test
    fun playDownloaderStreamsBaseAndSplitsInOrderWithSha256AndExcludesObbs() = runBlocking {
        val baseBytes = ByteArray(128 * 1024) { (it % 251).toByte() }
        val splitBytes = ByteArray(64 * 1024) { ((it * 7) % 251).toByte() }
        val baseHits = AtomicInteger(0)

        server.createContext("/base.apk") { exchange ->
            baseHits.incrementAndGet()
            exchange.sendResponseHeaders(200, baseBytes.size.toLong())
            exchange.responseBody.use { it.write(baseBytes) }
        }
        server.createContext("/split_arm64.apk") { exchange ->
            exchange.sendResponseHeaders(200, splitBytes.size.toLong())
            exchange.responseBody.use { it.write(splitBytes) }
        }
        server.start()

        val cacheDir = tempFolder.newFolder("play_cache")
        val files = listOf(
            // Deliberately supply split before base and OBB alongside them.
            FileData(
                name = "config.arm64_v8a.apk",
                url = "http://127.0.0.1:$port/split_arm64.apk",
                sizeBytes = 0L, // verify dynamic Content-Length fallback
                versionCode = 42L,
                sha256 = sha256(splitBytes),
                isSplit = true
            ),
            FileData(
                name = "main.42.com.test.game.obb",
                url = "http://127.0.0.1:$port/should_not_download.obb",
                sizeBytes = 1024L,
                versionCode = 42L,
                obbType = 0
            ),
            FileData(
                name = "base.apk",
                url = "http://127.0.0.1:$port/base.apk",
                sizeBytes = baseBytes.size.toLong(),
                versionCode = 42L,
                sha256 = sha256(baseBytes),
                isSplit = false
            )
        )

        var lastFraction = 0f
        val downloaded = PlayDownloader.downloadFilesToDir(
            dir = cacheDir,
            files = files,
            cacheKey = "com.test.game"
        ) { fraction, _, _ ->
            if (fraction > lastFraction) lastFraction = fraction
        }

        assertEquals(2, downloaded.size)
        assertArrayEquals(baseBytes, downloaded[0].readBytes())
        assertArrayEquals(splitBytes, downloaded[1].readBytes())
        assertTrue("Expected progress > 0.9, got $lastFraction", lastFraction >= 0.99f)

        // Second call with matching cache files must reuse them without hitting HTTP again.
        val cached = PlayDownloader.downloadFilesToDir(cacheDir, files, cacheKey = "com.test.game")
        assertEquals(2, cached.size)
        assertEquals(1, baseHits.get())
    }

    @Test
    fun playDownloaderDeletesAllFilesOnChecksumMismatch() = runBlocking {
        val payload = "corrupted-apk-bytes".toByteArray()
        server.createContext("/bad.apk") { exchange ->
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()

        val cacheDir = tempFolder.newFolder("bad_cache")
        val files = listOf(
            FileData(
                name = "base.apk",
                url = "http://127.0.0.1:$port/bad.apk",
                sizeBytes = payload.size.toLong(),
                versionCode = 1L,
                sha256 = "0".repeat(64)
            )
        )

        try {
            PlayDownloader.downloadFilesToDir(cacheDir, files, cacheKey = "com.test.bad")
            fail("Expected IOException on checksum mismatch")
        } catch (_: IOException) {
            // Expected
        }
        assertTrue(
            "Partial/corrupt cache files must be deleted",
            cacheDir.listFiles().orEmpty().isEmpty()
        )
    }

    @Test
    fun playDownloaderCleansPartialFilesOnCooperativeCancel() = runBlocking {
        val cancelled = AtomicBoolean(false)
        val chunk = ByteArray(16 * 1024) { 0x55 }
        server.createContext("/slow.apk") { exchange ->
            exchange.sendResponseHeaders(200, (chunk.size * 10).toLong())
            exchange.responseBody.use { out ->
                repeat(10) { idx ->
                    if (idx == 2) cancelled.set(true)
                    runCatching {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(20)
                    }
                }
            }
        }
        server.start()

        val cacheDir = tempFolder.newFolder("cancel_cache")
        val files = listOf(
            FileData(
                name = "base.apk",
                url = "http://127.0.0.1:$port/slow.apk",
                sizeBytes = (chunk.size * 10).toLong(),
                versionCode = 2L
            )
        )

        try {
            PlayDownloader.downloadFilesToDir(
                dir = cacheDir,
                files = files,
                cacheKey = "com.test.cancel",
                cancelled = { cancelled.get() }
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun downloaderPreservesXapkExtensionAndCleansUpOnCancel() {
        val cancelled = AtomicBoolean(false)
        val chunk = ByteArray(8192) { 0x33 }
        server.createContext("/bundle") { exchange ->
            exchange.sendResponseHeaders(200, (chunk.size * 4).toLong())
            exchange.responseBody.use { out ->
                repeat(4) {
                    out.write(chunk)
                    out.flush()
                }
            }
        }
        server.createContext("/cancel_bundle") { exchange ->
            exchange.sendResponseHeaders(200, (chunk.size * 10).toLong())
            exchange.responseBody.use { out ->
                repeat(10) { idx ->
                    if (idx == 1) cancelled.set(true)
                    runCatching {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(20)
                    }
                }
            }
        }
        server.start()

        val dir = tempFolder.newFolder("dl_cache")
        val out = Downloader.downloadToDir(
            dir = dir,
            url = "http://127.0.0.1:$port/bundle",
            fileName = "com.example.game.xapk"
        ) { _, _ -> }
        assertTrue(out.name.endsWith(".xapk"))
        assertEquals(chunk.size * 4L, out.length())
        assertTrue(out.delete())

        try {
            Downloader.downloadToDir(
                dir = dir,
                url = "http://127.0.0.1:$port/cancel_bundle",
                fileName = "com.example.game.apk",
                cancelled = { cancelled.get() }
            ) { _, _ -> }
            fail("Expected IOException on cancel")
        } catch (_: IOException) {
            // Expected
        }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun downloaderResumablePausePreservesPartFileAndResumesViaHttp206() {
        val payload = ByteArray(128 * 1024) { ((it * 13) % 251).toByte() }
        val rangeHeadersSeen = mutableListOf<String?>()

        server.createContext("/resumable.apk") { exchange ->
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            rangeHeadersSeen += rangeHeader
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val start = rangeHeader.removePrefix("bytes=").substringBefore('-').toInt()
                val slice = payload.copyOfRange(start, payload.size)
                exchange.responseHeaders.add(
                    "Content-Range",
                    "bytes $start-${payload.size - 1}/${payload.size}"
                )
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { out ->
                    var offset = 0
                    val chunk = 16 * 1024
                    while (offset < payload.size) {
                        val end = minOf(payload.size, offset + chunk)
                        runCatching {
                            out.write(payload, offset, end - offset)
                            out.flush()
                            Thread.sleep(15)
                        }
                        offset = end
                    }
                }
            }
        }
        server.start()

        val dir = tempFolder.newFolder("resumable_206")
        val partFile = File(dir, "app.apk.part")
        val finalFile = File(dir, "app.apk")
        val pauseFlag = AtomicBoolean(false)

        try {
            Downloader.downloadResumable(
                partFile = partFile,
                finalFile = finalFile,
                url = "http://127.0.0.1:$port/resumable.apk",
                paused = { pauseFlag.get() }
            ) { read, _ ->
                if (read >= 32 * 1024) pauseFlag.set(true)
            }
            fail("Expected DownloadPausedException")
        } catch (paused: DownloadPausedException) {
            assertTrue("Part file must stay on disk when paused", partFile.exists())
            assertTrue(partFile.length() >= 32 * 1024)
            assertEquals(partFile.length(), paused.bytesDownloaded)
            assertFalse(finalFile.exists())
        }

        val resumed = Downloader.downloadResumable(
            partFile = partFile,
            finalFile = finalFile,
            url = "http://127.0.0.1:$port/resumable.apk",
            resumeFromBytes = partFile.length()
        ) { _, _ -> }

        assertEquals(finalFile.absolutePath, resumed.absolutePath)
        assertTrue(finalFile.exists())
        assertFalse(".part file must not remain after completion", partFile.exists())
        assertArrayEquals(payload, finalFile.readBytes())
        assertEquals(2, rangeHeadersSeen.size)
        assertEquals(null, rangeHeadersSeen[0])
        assertTrue(rangeHeadersSeen[1]?.startsWith("bytes=") == true)
    }

    @Test
    fun downloaderResumableRestartsSmoothlyOnHttp200AndDeletesPartOnError() {
        val payload = ByteArray(48 * 1024) { (it % 199).toByte() }
        server.createContext("/no_range.apk") { exchange ->
            // Ignore Range header intentionally and return 200 OK full payload.
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.createContext("/forbidden.apk") { exchange ->
            exchange.sendResponseHeaders(403, -1)
        }
        server.start()

        val dir = tempFolder.newFolder("resumable_200")
        val partFile = File(dir, "app.apk.part").apply {
            writeBytes(ByteArray(12 * 1024) { 0x11 })
        }
        val finalFile = File(dir, "app.apk")

        val progressReads = mutableListOf<Long>()
        val result = Downloader.downloadResumable(
            partFile = partFile,
            finalFile = finalFile,
            url = "http://127.0.0.1:$port/no_range.apk",
            resumeFromBytes = partFile.length()
        ) { read, _ ->
            progressReads += read
        }

        assertTrue(result.exists())
        assertFalse(partFile.exists())
        assertArrayEquals(payload, result.readBytes())
        assertTrue(progressReads.last() == payload.size.toLong())

        val errPart = File(dir, "err.apk.part").apply { writeText("partial") }
        val errFinal = File(dir, "err.apk")
        try {
            Downloader.downloadResumable(
                partFile = errPart,
                finalFile = errFinal,
                url = "http://127.0.0.1:$port/forbidden.apk",
                resumeFromBytes = errPart.length()
            ) { _, _ -> }
            fail("Expected HttpStatusException")
        } catch (e: HttpStatusException) {
            assertEquals(403, e.code)
        }
        assertFalse(".part file must be deleted on error", errPart.exists())
    }

    @Test
    fun playDownloaderPausePreservesPartAndResumes206And200WithSha256Verification() = runBlocking {
        val baseBytes = ByteArray(96 * 1024) { ((it * 3) % 251).toByte() }
        val splitBytes = ByteArray(64 * 1024) { ((it * 11) % 251).toByte() }
        val pauseFlag = AtomicBoolean(false)
        val splitHits = AtomicInteger(0)
        val baseHits = AtomicInteger(0)

        server.createContext("/play_base.apk") { exchange ->
            baseHits.incrementAndGet()
            val range = exchange.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                val slice = baseBytes.copyOfRange(start, baseBytes.size)
                exchange.responseHeaders.add(
                    "Content-Range",
                    "bytes $start-${baseBytes.size - 1}/${baseBytes.size}"
                )
                exchange.sendResponseHeaders(206, slice.size.toLong())
                exchange.responseBody.use { it.write(slice) }
            } else {
                exchange.sendResponseHeaders(200, baseBytes.size.toLong())
                exchange.responseBody.use { out ->
                    var offset = 0
                    val step = 16 * 1024
                    while (offset < baseBytes.size) {
                        val end = minOf(baseBytes.size, offset + step)
                        runCatching {
                            out.write(baseBytes, offset, end - offset)
                            out.flush()
                            Thread.sleep(15)
                        }
                        offset = end
                    }
                }
            }
        }
        server.createContext("/play_split.apk") { exchange ->
            splitHits.incrementAndGet()
            // Force HTTP 200 even if Range sent, verifying digest resets cleanly on 200.
            exchange.sendResponseHeaders(200, splitBytes.size.toLong())
            exchange.responseBody.use { it.write(splitBytes) }
        }
        server.start()

        val cacheDir = tempFolder.newFolder("play_resume_cache")
        val files = listOf(
            FileData(
                name = "base.apk",
                url = "http://127.0.0.1:$port/play_base.apk",
                sizeBytes = baseBytes.size.toLong(),
                versionCode = 10L,
                sha256 = sha256(baseBytes),
                isSplit = false
            ),
            FileData(
                name = "config.arm64_v8a.apk",
                url = "http://127.0.0.1:$port/play_split.apk",
                sizeBytes = splitBytes.size.toLong(),
                versionCode = 10L,
                sha256 = sha256(splitBytes),
                isSplit = true
            )
        )

        try {
            PlayDownloader.downloadFilesToDir(
                dir = cacheDir,
                files = files,
                cacheKey = "com.test.playresume",
                paused = { pauseFlag.get() }
            ) { _, downloaded, _ ->
                if (downloaded >= 24 * 1024) pauseFlag.set(true)
            }
            fail("Expected DownloadPausedException")
        } catch (paused: DownloadPausedException) {
            assertTrue(paused.bytesDownloaded > 0L)
            val partFiles = cacheDir.listFiles().orEmpty().filter { it.name.endsWith(".part") }
            assertTrue("Expected at least one .part file preserved on pause", partFiles.isNotEmpty())
        }

        val completed = PlayDownloader.downloadFilesToDir(
            dir = cacheDir,
            files = files,
            cacheKey = "com.test.playresume"
        )
        assertEquals(2, completed.size)
        assertArrayEquals(baseBytes, completed[0].readBytes())
        assertArrayEquals(splitBytes, completed[1].readBytes())
        assertTrue(cacheDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
        assertTrue(baseHits.get() == 2)
        assertTrue(splitHits.get() >= 1)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}
