package com.ios27.appstore.data.remote.play

import android.os.Build
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import java.util.Properties

/**
 * Realistic flagship device profiles used for Play's anonymous session.
 *
 * The emulator's raw `x86_64` / `sdk_gphone` properties are never sent to
 * Google: Play sees a standard ARM64 Pixel 8 Pro ("husky") instead. A proper
 * build fingerprint, SDK 34, ARM ABIs and a current Play Store version are all
 * required for `fdfe/delivery` to serve mainstream apps and their split APKs.
 */
object PlayDeviceProfiles {

    /** Pixel 8 Pro — arm64 flagship, API 34, 420 dpi, current Vending version. */
    fun pixel8Pro(): DeviceProfile = fromBundled("px_9a", "husky", mapOf(
        "Build.DEVICE" to "husky",
        "Build.HARDWARE" to "husky",
        "Build.PRODUCT" to "husky",
        "Build.MODEL" to "Pixel 8 Pro",
        "UserReadableName" to "Google Pixel 8 Pro",
        "Build.MANUFACTURER" to "Google",
        "Build.BRAND" to "google",
        // A real, published Pixel 8 Pro Android 14 build fingerprint.
        "Build.FINGERPRINT" to
            "google/husky/husky:14/UD1A.231105.003.B/11023411:user/release-keys",
        "Build.ID" to "UD1A.231105.003.B",
        "Build.BOOTLOADER" to "husky-14.3-11023957",
        "Build.RADIO" to "g5300i-231118-231130-B-11176862",
        "Build.VERSION.SDK_INT" to "34",
        "Build.VERSION.RELEASE" to "14",
        // The three ABIs Play matches split_config APKs against.
        "Platforms" to "arm64-v8a,armeabi-v7a,armeabi",
        "Screen.Density" to "420",
        "Screen.Width" to "1344",
        "Screen.Height" to "2992",
        "Client" to "android-google",
        "Vending.version" to "84132030",
        "GSF.version" to "240913044",
        "Vending.versionString" to "45.4.10-31 [0] [PR] 709295832"
    ))

    /**
     * Clean 32-bit-only ARM fallback profile for physical 32-bit Android phones when native
     * property reading fails, ensuring Google Play never serves `arm64-v8a` builds.
     */
    fun arm32Fallback(
        sdkInt: Int = Build.VERSION.SDK_INT,
        release: String? = Build.VERSION.RELEASE,
        supportedAbis: Array<String>? = Build.SUPPORTED_ABIS
    ): DeviceProfile {
        val safeAbis = supportedAbis.orEmpty()
            .filter { it.isNotBlank() && !it.contains("64", ignoreCase = true) }
            .joinToString(",")
            .ifBlank { "armeabi-v7a,armeabi" }
        val safeSdk = sdkInt.coerceIn(26, 35)
        val safeRelease = release?.takeIf { it.isNotBlank() } ?: "12"
        return fromBundled(
            baseId = "px_9a",
            newId = "arm32_fallback",
            overrides = mapOf(
                "Platforms" to safeAbis,
                "Build.VERSION.SDK_INT" to safeSdk.toString(),
                "Build.VERSION.RELEASE" to safeRelease,
                "Build.CPU_ABI" to "armeabi-v7a",
                "Build.CPU_ABI2" to "armeabi",
                "Client" to "android-google",
                "Vending.version" to "84132030",
                "GSF.version" to "240913044",
                "Vending.versionString" to "45.4.10-31 [0] [PR] 709295832"
            )
        )
    }

    /**
     * Merges native device properties onto a bundled base profile so required long lists
     * (`Features`, `Locales`, `GL.Extensions`, `Vending.version`, `GSF.version`) are always
     * present. When [enforce32BitOnlyAbis] is non-null, strips any 64-bit ABI from `Platforms`.
     */
    fun fromNativeWithBundledDefaults(
        nativeProps: Properties,
        deviceId: String,
        enforce32BitOnlyAbis: List<String>? = null
    ): DeviceProfile {
        val base = DeviceRegistry.byId("px_9a") ?: DeviceRegistry.default
        val props = Properties()
        base.toProperties().forEach { (k, v) ->
            if (k is String && v is String) props.setProperty(k, v)
        }
        nativeProps.forEach { (k, v) ->
            if (k is String && v is String && v.isNotBlank()) {
                props.setProperty(k, v)
            }
        }
        if (enforce32BitOnlyAbis != null) {
            val safe32 = enforce32BitOnlyAbis
                .filter { it.isNotBlank() && !it.contains("64", ignoreCase = true) }
                .joinToString(",")
                .ifBlank { "armeabi-v7a,armeabi" }
            props.setProperty("Platforms", safe32)
            props.setProperty("Build.CPU_ABI", "armeabi-v7a")
            props.setProperty("Build.CPU_ABI2", "armeabi")
        }
        return DeviceRegistry.parse(deviceId, props)
    }

    /**
     * Starts from a bundled, known-good device profile (so all the long
     * Features/Locales/GL.Extensions lists stay intact) and overrides only the
     * identity fields above. gplayapi serialises the result into checkin and
     * uploadDeviceConfig requests verbatim.
     */
    private fun fromBundled(
        baseId: String,
        newId: String,
        overrides: Map<String, String>
    ): DeviceProfile {
        val base = DeviceRegistry.byId(baseId) ?: DeviceRegistry.default
        val props = Properties()
        base.toProperties().forEach { (k, v) ->
            if (k is String && v is String) props.setProperty(k, v)
        }
        overrides.forEach { (k, v) -> props.setProperty(k, v) }
        // DeviceProfile's constructor is `internal`; the public registry
        // factory is the supported way to build one from a Properties map.
        return DeviceRegistry.parse(newId, props)
    }
}
