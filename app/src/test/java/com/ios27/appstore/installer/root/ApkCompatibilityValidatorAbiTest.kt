package com.ios27.appstore.installer.root

import com.ios27.appstore.data.remote.play.PlayDeviceProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkCompatibilityValidatorAbiTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val arm32OnlyAbis = listOf("armeabi-v7a", "armeabi")
    private val arm64HostAbis = listOf("arm64-v8a", "armeabi-v7a", "armeabi")

    @Test
    fun remoteVersionAbiFilter_rejectsArm64On32BitAndAllowsOn64Bit() {
        assertFalse(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "17.84.16.sa.arm64",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "17.84.16.sa.arm64",
                supportedAbis = arm64HostAbis
            )
        )
    }

    @Test
    fun remoteVersionAbiFilter_allowsArm32AndUniversalAndUntaggedAndNonDelimitedWords() {
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "17.84.16.ve.arm",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "80.2.2250",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "80.2.2250",
                supportedAbis = arm64HostAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "1.0",
                apkName = "app-universal-release.apk",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertFalse(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "1.0",
                apkName = "app-arm64-v8a-release.apk",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "1.0",
                apkName = "alarm64-1.0.apk",
                supportedAbis = arm32OnlyAbis
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isRemoteVersionAbiCompatible(
                versionName = "1.0",
                apkName = "arm.workout.apk",
                supportedAbis = listOf("arm64-v8a")
            )
        )
    }

    @Test
    fun deviceProfileAbiCompatibility_rejects64BitProfileOnlyOn32BitHost() {
        assertFalse(
            ApkCompatibilityValidator.isDeviceProfileAbiCompatibleWithHost(
                platformsProperty = "arm64-v8a,armeabi-v7a,armeabi",
                supported64BitAbis = emptyArray(),
                supported32BitAbis = arrayOf("armeabi-v7a", "armeabi")
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isDeviceProfileAbiCompatibleWithHost(
                platformsProperty = "armeabi-v7a,armeabi",
                supported64BitAbis = emptyArray(),
                supported32BitAbis = arrayOf("armeabi-v7a", "armeabi")
            )
        )
        assertTrue(
            ApkCompatibilityValidator.isDeviceProfileAbiCompatibleWithHost(
                platformsProperty = "arm64-v8a,armeabi-v7a,armeabi",
                supported64BitAbis = arrayOf("arm64-v8a"),
                supported32BitAbis = arrayOf("armeabi-v7a", "armeabi")
            )
        )
    }

    @Test
    fun arm32FallbackAndNativeMergedProfile_neverContainArm64() {
        val fallback = PlayDeviceProfiles.arm32Fallback(
            sdkInt = 31,
            release = "12",
            supportedAbis = arrayOf("armeabi-v7a", "armeabi")
        )
        val platforms = fallback.properties["Platforms"].orEmpty()
        assertTrue(platforms.contains("armeabi-v7a"))
        assertFalse(platforms.contains("arm64"))

        val dirtyProps = Properties().apply {
            setProperty("Platforms", "arm64-v8a,armeabi-v7a,armeabi")
            setProperty("Build.DEVICE", "test32")
        }
        val merged = PlayDeviceProfiles.fromNativeWithBundledDefaults(
            nativeProps = dirtyProps,
            deviceId = "native32_test32",
            enforce32BitOnlyAbis = listOf("armeabi-v7a", "armeabi")
        )
        val mergedPlatforms = merged.properties["Platforms"].orEmpty()
        assertTrue(mergedPlatforms.contains("armeabi-v7a"))
        assertFalse(mergedPlatforms.contains("arm64"))
    }

    @Test
    fun multiAbiSplitFilter_dropsUnsupportedSplitOnlyWhenCompatibleSplitExists() {
        val base = createFakeApk("base.apk", entries = listOf("AndroidManifest.xml"))
        val lang = createFakeApk("config.en.apk", entries = listOf("AndroidManifest.xml", "res/values-en/strings.xml"))
        val arm32 = createFakeApk("config.armeabi_v7a.apk", entries = listOf("AndroidManifest.xml", "lib/armeabi-v7a/libapp.so"))
        val arm64 = createFakeApk("config.arm64_v8a.apk", entries = listOf("AndroidManifest.xml", "lib/arm64-v8a/libapp.so"))

        val filteredMulti = RootPackageInstaller.filterMultiAbiSplits(
            apks = listOf(base, lang, arm32, arm64),
            supportedAbis = arm32OnlyAbis
        )
        assertEquals(listOf(base, lang, arm32), filteredMulti)

        // Safety guard: when NO compatible ABI split exists, do NOT strip the arm64 split so
        // ApkCompatibilityValidator rejects the incompatible bundle cleanly.
        val filteredArm64Only = RootPackageInstaller.filterMultiAbiSplits(
            apks = listOf(base, lang, arm64),
            supportedAbis = arm32OnlyAbis
        )
        assertEquals(listOf(base, lang, arm64), filteredArm64Only)
    }

    private fun createFakeApk(name: String, entries: List<String>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for (entry in entries) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(byteArrayOf(1, 2, 3, 4))
                zos.closeEntry()
            }
        }
        return file
    }
}
