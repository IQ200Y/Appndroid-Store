package com.ios27.appstore.integrity

import org.json.JSONObject

/**
 * Classifications the integrity engine is willing to ATTEST.
 *
 * Deliberately limited to binaries whose provenance can be established without
 * circumventing licensing or redistributing someone else's paid work:
 *  - UNTOUCHED_OFFICIAL: byte-for-byte official store artefact (signature valid).
 *  - OPEN_SOURCE:        built from a public source repo (F-Droid style).
 *  - FREE_PUBLIC:        free app published by its author on a public mirror.
 *
 *  There is intentionally NO "PRO_UNLOCKED" / "AD_REMOVED" / "paid-to-free"
 *  classification. Producing those means bypassing Google Play Licensing or
 *  redistributing modified third-party binaries, which this engine refuses to do.
 */
enum class ReleaseClassification {
    UNTOUCHED_OFFICIAL,
    OPEN_SOURCE,
    FREE_PUBLIC
}

/** Why a candidate was rejected. These are hard rejects, never warnings. */
enum class RejectionReason {
    PACKAGE_MISMATCH,       // manifest package != requested Play ID
    VERSION_REGRESSION,     // versionCode lower than the installed/expected one
    OVERLAY_PERMISSION,     // SYSTEM_ALERT_WINDOW — classic injectable-overlay vector
    MISSING_SIGNATURE,      // no v1/v2 signing block
    MOD_MENU_DEX,           // mod-menu / trainer classes in bytecode
    INJECTOR_DEX,           // Frida/Xposed/GG/injector stubs in bytecode
    LICENSE_BYPASS_DEX,     // LVL / billing patches in bytecode
    CHEAT_TAG,              // "unlimited money", "aimbot", etc. in listing metadata
    UNVERIFIED_SOURCE,      // mirror did not provide a checkable provenance
    BUNDLE_PARSE_ERROR,
    CHECKSUM_MISMATCH
}

/**
 * Final, normalized result. Mirrors the requested JSON schema but uses honest,
 * attested classifications and adds explicit rejection information.
 */
data class ResolvedPackage(
    val packageName: String,
    val displayName: String,
    val version: String,
    val sourcePlatform: SourcePlatform,
    val downloadUrl: String,
    val sha256: String,
    val releaseType: ReleaseClassification,
    val verifiedClean: Boolean,
    val hasSplitApks: Boolean,
    val rejectionReason: RejectionReason? = null,
    val detail: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("package_name", packageName)
        put("display_name", displayName)
        put("version", version)
        put("source_platform", sourcePlatform.label)
        put("download_url", downloadUrl)
        put("sha256", sha256)
        put("release_type", releaseType.name)
        put("verified_clean", verifiedClean)
        put("has_split_apks", hasSplitApks)
        if (rejectionReason != null) put("rejection_reason", rejectionReason.name)
        if (detail.isNotBlank()) put("detail", detail)
    }
}

enum class SourcePlatform(val label: String) {
    APTOIDE("Aptoide"),
    FDROID("F-Droid"),
    IZZYONDROID("IzzyOnDroid"),
    APKPURE("APKPure"),
    UPTODOWN("Uptodown"),
    APKCOMBO("APKCombo"),
    LITEAPKS("LiteAPKs"),
    HAPPYMOD("HappyMod"),
    MOBILISM("Mobilism"),
    APKMIRROR("APKMirror"),
    MIRROR("Mirror"),
    DIRECT("Mirror"),
    GOOGLE_PLAY("Google Play")
}

/** A download candidate produced by a source adapter, before validation. */
data class CandidatePackage(
    val packageName: String,
    val displayName: String,
    val version: String,
    val versionCode: Long = 0L,
    val sourcePlatform: SourcePlatform,
    val downloadUrl: String,
    val splitUrls: List<String> = emptyList(),
    val obbUrls: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val expectedSha256: String? = null
)

/** Maps a resolver's human-readable tier label back to a normalized platform. */
fun sourcePlatformFromLabel(label: String): SourcePlatform =
    SourcePlatform.entries.firstOrNull { it.label.equals(label, ignoreCase = true) }
        ?: SourcePlatform.DIRECT

fun rejected(
    candidate: CandidatePackage,
    reason: RejectionReason,
    sha256: String = "",
    detail: String = ""
) = ResolvedPackage(
    packageName = candidate.packageName,
    displayName = candidate.displayName,
    version = candidate.version,
    sourcePlatform = candidate.sourcePlatform,
    downloadUrl = candidate.downloadUrl,
    sha256 = sha256,
    releaseType = ReleaseClassification.UNTOUCHED_OFFICIAL,
    verifiedClean = false,
    hasSplitApks = candidate.splitUrls.isNotEmpty(),
    rejectionReason = reason,
    detail = detail
)
