package com.ios27.appstore.installer.root

import android.content.Context
import android.os.Build
import com.ios27.appstore.R
import com.ios27.appstore.data.settings.AppLanguageManager
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

sealed interface ApkCompatibilityResult {
    data object Compatible : ApkCompatibilityResult
    data class InvalidArchive(val detail: String) : ApkCompatibilityResult
    data class IncompatibleAndroidVersion(
        val requiredApi: Int,
        val currentApi: Int
    ) : ApkCompatibilityResult
    data class IncompatibleAbi(
        val archiveAbis: List<String>,
        val deviceAbis: List<String>
    ) : ApkCompatibilityResult
}

/**
 * Validates downloaded APK and split-APK bundles before handing them to Standard,
 * Shizuku, or Root installers, preventing raw "Package didn't parse" failures.
 */
object ApkCompatibilityValidator {

    private val ANDROID_VERSION_REGEX = Regex("""(?i)android\s+(\d+(?:\.\d+)?)""")
    private val KNOWN_ABIS = setOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86", "mips", "mips64")
    private val UNIVERSAL_MARKER_REGEX = Regex("""(?:^|[._\-\s/+(\[])(universal|noarch)(?:$|[._\-\s/+\)\]])""")
    private val EXPLICIT_ABI_TOKEN_REGEX = Regex(
        """(?:^|[._\-\s/+(\[])(arm64-v8a|arm64_v8a|arm64v8a|arm64|aarch64|armeabi-v7a|armeabi_v7a|armeabiv7a|armv7a|armv7|x86_64|x86-64|amd64|x86)(?:$|[._\-\s/+\)\]])"""
    )
    private val BARE_ARM_TOKEN_REGEX = Regex("""(?:^|[._\-\s/+(\[])(arm)(?:$|[._\-\s/+\)\]])""")

    /** Returns true ONLY on 32-bit-only hardware (zero 64-bit ABIs, at least one 32-bit ABI). */
    fun isHost32BitOnly(
        supported64BitAbis: Array<String>? = Build.SUPPORTED_64_BIT_ABIS,
        supported32BitAbis: Array<String>? = Build.SUPPORTED_32_BIT_ABIS
    ): Boolean = supported64BitAbis.orEmpty().isEmpty() && supported32BitAbis.orEmpty().isNotEmpty()

    /**
     * Checks whether a cached Play [DeviceProfile]'s `Platforms` property is ABI-compatible with
     * the running host. Always returns `true` on 64-bit devices (zero behavior change).
     */
    fun isDeviceProfileAbiCompatibleWithHost(
        platformsProperty: String?,
        supported64BitAbis: Array<String>? = Build.SUPPORTED_64_BIT_ABIS,
        supported32BitAbis: Array<String>? = Build.SUPPORTED_32_BIT_ABIS
    ): Boolean {
        if (!isHost32BitOnly(supported64BitAbis, supported32BitAbis)) return true
        val p = platformsProperty.orEmpty()
        return !p.contains("arm64", ignoreCase = true) && !p.contains("x86_64", ignoreCase = true)
    }

    /**
     * Conservative remote version/filename ABI compatibility filter.
     *
     * Universal, noarch, and untagged versions ALWAYS return `true`. Only returns `false` when
     * an explicit CPU architecture token is declared at delimiter boundaries and NONE of the
     * declared ABIs are in [supportedAbis].
     */
    fun isRemoteVersionAbiCompatible(
        versionName: String?,
        apkName: String? = null,
        supportedAbis: Collection<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()
    ): Boolean {
        if (supportedAbis.isEmpty()) return true
        val supported = supportedAbis
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (supported.isEmpty()) return true

        val cleanVersion = versionName?.trim().orEmpty().lowercase(Locale.ROOT)
        val cleanApk = apkName?.trim().orEmpty().lowercase(Locale.ROOT)
        val combined = listOf(cleanVersion, cleanApk).filter { it.isNotEmpty() }.joinToString(" ")
        if (combined.isEmpty()) return true

        if (UNIVERSAL_MARKER_REGEX.containsMatchIn(combined)) return true

        val detected = LinkedHashSet<String>()
        for (match in EXPLICIT_ABI_TOKEN_REGEX.findAll(combined)) {
            when (match.groupValues.getOrNull(1)) {
                "arm64-v8a", "arm64_v8a", "arm64v8a", "arm64", "aarch64" -> detected.add("arm64-v8a")
                "armeabi-v7a", "armeabi_v7a", "armeabiv7a", "armv7a", "armv7" -> detected.add("armeabi-v7a")
                "x86_64", "x86-64", "amd64" -> detected.add("x86_64")
                "x86" -> detected.add("x86")
            }
        }
        // Restrict bare `arm` matching to `versionName` only so package/file names like
        // `arm.workout.apk` are never falsely rejected on 64-bit-only devices.
        if (cleanVersion.isNotEmpty() && BARE_ARM_TOKEN_REGEX.containsMatchIn(cleanVersion)) {
            detected.add("armeabi-v7a")
            detected.add("armeabi")
        }
        if (detected.isEmpty()) return true
        return detected.any { it in supported }
    }

    /** Extracts a minimum Android API level from Play/mirror compatibility text such as "Android 12 and up". */
    fun parseMinAndroidApiFromText(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val match = ANDROID_VERSION_REGEX.find(text) ?: return null
        val versionStr = match.groupValues.getOrNull(1)?.trim().orEmpty()
        return androidVersionStringToApi(versionStr)
    }

    fun androidVersionStringToApi(version: String): Int? = when (version) {
        "5", "5.0" -> 21
        "5.1" -> 22
        "6", "6.0" -> 23
        "7", "7.0" -> 24
        "7.1" -> 25
        "8", "8.0" -> 26
        "8.1" -> 27
        "9", "9.0" -> 28
        "10", "10.0" -> 29
        "11", "11.0" -> 30
        "12", "12.0" -> 31
        "12.1", "12L" -> 32
        "13", "13.0" -> 33
        "14", "14.0" -> 34
        "15", "15.0" -> 35
        "16", "16.0" -> 36
        "17", "17.0" -> 37
        else -> {
            val major = version.substringBefore('.').toIntOrNull() ?: return null
            if (major in 18..40) 37 + (major - 17) else null
        }
    }

    fun apiLevelToAndroidVersion(apiLevel: Int): String = when (apiLevel) {
        21 -> "5.0"
        22 -> "5.1"
        23 -> "6.0"
        24 -> "7.0"
        25 -> "7.1"
        26 -> "8.0"
        27 -> "8.1"
        28 -> "9"
        29 -> "10"
        30 -> "11"
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        37 -> "17"
        else -> "API $apiLevel"
    }

    /**
     * Performs off-main archive, `minSdkVersion`, and native ABI validation across [apks].
     */
    fun validateBeforeInstall(
        context: Context,
        apks: List<File>
    ): ApkCompatibilityResult {
        if (apks.isEmpty()) {
            return ApkCompatibilityResult.InvalidArchive("No APK files found")
        }

        val archiveAbis = LinkedHashSet<String>()
        for ((index, file) in apks.withIndex()) {
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                return ApkCompatibilityResult.InvalidArchive("Downloaded file is empty or missing")
            }
            val validZip = runCatching {
                ZipFile(file).use { zip ->
                    var hasManifest = false
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name == "AndroidManifest.xml") {
                            hasManifest = true
                        } else if (name.startsWith("lib/") && name.endsWith(".so")) {
                            val abi = name.removePrefix("lib/").substringBefore('/')
                            if (abi in KNOWN_ABIS) {
                                archiveAbis.add(abi)
                            }
                        }
                    }
                    hasManifest
                }
            }.getOrNull()

            if (validZip == null) {
                return ApkCompatibilityResult.InvalidArchive("Downloaded file is corrupted or incomplete")
            }
            if (index == 0 && !validZip) {
                return ApkCompatibilityResult.InvalidArchive("Archive is missing AndroidManifest.xml")
            }
        }

        val base = apks.first()
        val parsedMinSdk = runCatching {
            @Suppress("DEPRECATION")
            val info = context.applicationContext.packageManager
                .getPackageArchiveInfo(base.absolutePath, 0)
            info?.applicationInfo?.minSdkVersion ?: 0
        }.getOrDefault(0)

        if (parsedMinSdk > Build.VERSION.SDK_INT) {
            return ApkCompatibilityResult.IncompatibleAndroidVersion(
                requiredApi = parsedMinSdk,
                currentApi = Build.VERSION.SDK_INT
            )
        }

        if (archiveAbis.isNotEmpty()) {
            val supported = Build.SUPPORTED_ABIS.map { it.lowercase(Locale.ROOT) }.toSet()
            val matchesDevice = archiveAbis.any { it.lowercase(Locale.ROOT) in supported }
            if (!matchesDevice) {
                return ApkCompatibilityResult.IncompatibleAbi(
                    archiveAbis = archiveAbis.toList(),
                    deviceAbis = Build.SUPPORTED_ABIS.toList()
                )
            }
        }

        return ApkCompatibilityResult.Compatible
    }

    fun formatErrorMessage(context: Context, result: ApkCompatibilityResult): String {
        val locCtx = AppLanguageManager.createLocalizedContext(context)
        return when (result) {
            ApkCompatibilityResult.Compatible -> ""
            is ApkCompatibilityResult.InvalidArchive ->
                locCtx.getString(R.string.install_error_corrupt_archive)
            is ApkCompatibilityResult.IncompatibleAndroidVersion ->
                locCtx.getString(
                    R.string.install_error_incompatible_android_fmt,
                    apiLevelToAndroidVersion(result.requiredApi),
                    apiLevelToAndroidVersion(result.currentApi)
                )
            is ApkCompatibilityResult.IncompatibleAbi ->
                locCtx.getString(
                    R.string.install_error_incompatible_abi_fmt,
                    result.deviceAbis.joinToString(", "),
                    result.archiveAbis.joinToString(", ")
                )
        }
    }
}
