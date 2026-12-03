package com.ios27.appstore.installer.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RootPackageInstallerZipTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun plainApkIsReturnedWithoutExtraction() {
        val cacheDir = tempFolder.newFolder("cache")
        val apk = tempFolder.newFile("app.apk").apply { writeBytes("PK\u0003\u0004dummy".toByteArray()) }
        val result = RootPackageInstaller.collectApkFilesInto(cacheDir, apk)
        assertEquals(listOf(apk), result)
    }

    @Test
    fun xapkSortsBaseBeforeConfigSplitsAndSanitizesTraversal() {
        val cacheDir = tempFolder.newFolder("cache")
        val xapk = tempFolder.newFile("game.xapk")
        ZipOutputStream(xapk.outputStream()).use { zos ->
            listOf(
                "config.arm64_v8a.apk" to "arm64",
                "../../evil/config.xxhdpi.apk" to "xxhdpi",
                "com.example.game.apk" to "base",
                "Android/obb/com.example.game/main.1.obb" to "obb-ignored"
            ).forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }

        val apks = RootPackageInstaller.collectApkFilesInto(cacheDir, xapk)
        assertEquals(3, apks.size)
        // Base APK (no "config.") must come first regardless of zip entry order.
        assertTrue(apks[0].name.endsWith("com.example.game.apk"))
        assertFalse(apks[0].name.contains("config."))
        // Path traversal entries must remain strictly inside the extraction folder.
        apks.forEach { file ->
            assertTrue(file.canonicalPath.startsWith(cacheDir.canonicalPath))
        }

        // Cleanup must remove both extracted files and the empty bundle subdirectory.
        val bundleDir = apks[0].parentFile!!
        RootPackageInstaller.cleanup(apks)
        assertFalse(apks[0].exists())
        assertFalse(bundleDir.exists())
    }

    @Test(expected = IOException::class)
    fun emptyBundleThrowsIoException() {
        val cacheDir = tempFolder.newFolder("cache")
        val zip = tempFolder.newFile("empty.apks")
        ZipOutputStream(zip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write("{}".toByteArray())
            zos.closeEntry()
        }
        RootPackageInstaller.collectApkFilesInto(cacheDir, zip)
    }
}
