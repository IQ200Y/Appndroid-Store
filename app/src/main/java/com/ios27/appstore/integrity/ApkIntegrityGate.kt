package com.ios27.appstore.integrity

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Defensive, on-device static analysis gate.
 *
 * A candidate APK (or XAPK/APKM bundle) is validated WITHOUT executing it:
 *  1. SHA-256 of the artefact,
 *  2. manifest validation via PackageManager — package ID, version continuity,
 *     and intrusive overlay permissions,
 *  3. signing-block presence (v1 META-INF or v2 signing block),
 *  4. a streaming DEX scan for mod-menu / injector / licence-bypass classes,
 *  5. anti-cheat tag filter over the listing metadata.
 *
 * The gate never "unlocks" or modifies anything. It only decides whether a
 * third-party binary is safe enough to hand to the installer, and returns a
 * [ResolvedPackage] suitable for the normalized JSON output.
 */
class ApkIntegrityGate(private val context: Context) {

    data class GateResult(
        val resolved: ResolvedPackage,
        val sha256: String,
        val dexFilesScanned: Int
    )

    suspend fun inspect(
        candidate: CandidatePackage,
        file: File,
        minExpectedVersionCode: Long = 0L
    ): GateResult = withContext(Dispatchers.IO) {
        val sha = sha256(file)
        Log.d(TAG, "inspect pkg=${candidate.packageName} sha256=$sha size=${file.length()}")

        // 5. Anti-cheat metadata filter — cheapest, do it first.
        val metadata = (listOf(candidate.displayName) + candidate.tags).joinToString(" ")
        ThreatSignatures.cheatTagMatch(metadata)?.let { pattern ->
            return@withContext GateResult(
                rejected(candidate, RejectionReason.CHEAT_TAG, sha, "matched cheat tag: $pattern"),
                sha, 0
            )
        }

        // 2. Manifest validation through the platform's own archive parser.
        val sigFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val flags = PackageManager.GET_PERMISSIONS or sigFlag
        val info = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
        }.getOrNull()

        if (info == null) {
            return@withContext GateResult(
                rejected(
                    candidate, RejectionReason.BUNDLE_PARSE_ERROR, sha,
                    "PackageManager could not parse the archive (bundles are validated by the backend scanner)"
                ), sha, 0
            )
        }
        if (!candidate.packageName.equals(info.packageName, ignoreCase = true)) {
            return@withContext GateResult(
                rejected(
                    candidate, RejectionReason.PACKAGE_MISMATCH, sha,
                    "manifest=${info.packageName} expected=${candidate.packageName}"
                ), sha, 0
            )
        }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        if (minExpectedVersionCode > 0L && versionCode < minExpectedVersionCode) {
            return@withContext GateResult(
                rejected(
                    candidate, RejectionReason.VERSION_REGRESSION, sha,
                    "versionCode=$versionCode expected>=$minExpectedVersionCode"
                ), sha, 0
            )
        }
        val intrusive = info.requestedPermissions?.firstOrNull {
            it != null && ThreatSignatures.INTRUSIVE_PERMISSIONS.contains(it.uppercase(Locale.ROOT))
        }
        if (intrusive != null) {
            return@withContext GateResult(
                rejected(candidate, RejectionReason.OVERLAY_PERMISSION, sha, "requests $intrusive"),
                sha, 0
            )
        }

        // 3 + 4. ZIP-level signature presence and streaming DEX marker scan.
        val (hasSignature, dexCount, dexHit) = inspectArchive(file)
        if (!hasSignature) {
            return@withContext GateResult(
                rejected(candidate, RejectionReason.MISSING_SIGNATURE, sha), sha, dexCount
            )
        }
        if (dexHit != null) {
            val reason = when {
                ThreatSignatures.MOD_MENU_DEX.any { dexHit.contains(it, true) } ->
                    RejectionReason.MOD_MENU_DEX
                ThreatSignatures.INJECTOR_DEX.any { dexHit.contains(it, true) } ->
                    RejectionReason.INJECTOR_DEX
                else -> RejectionReason.LICENSE_BYPASS_DEX
            }
            return@withContext GateResult(
                rejected(candidate, reason, sha, "DEX marker: $dexHit"), sha, dexCount
            )
        }

        // Provenance-based classification. No cracked/redistributed class exists.
        val classification = when (candidate.sourcePlatform) {
            SourcePlatform.FDROID -> ReleaseClassification.OPEN_SOURCE
            SourcePlatform.GOOGLE_PLAY -> ReleaseClassification.UNTOUCHED_OFFICIAL
            else -> ReleaseClassification.FREE_PUBLIC
        }
        val resolved = ResolvedPackage(
            packageName = candidate.packageName,
            displayName = candidate.displayName,
            version = candidate.version.ifBlank { info.versionName.orEmpty() },
            sourcePlatform = candidate.sourcePlatform,
            downloadUrl = candidate.downloadUrl,
            sha256 = sha,
            releaseType = classification,
            verifiedClean = true,
            hasSplitApks = candidate.splitUrls.isNotEmpty() || dexCount > 1
        )
        GateResult(resolved, sha, dexCount)
    }

    private fun inspectArchive(file: File): Triple<Boolean, Int, String?> = inspectArchiveFile(file)

    private fun sha256(file: File): String = sha256File(file)

    internal companion object {
        const val TAG = "ApkIntegrity"

        /** Returns (hasSignature, dexFileCount, firstMatchingMarker). Pure-JVM testable. */
        internal fun inspectArchiveFile(file: File): Triple<Boolean, Int, String?> {
            var dexCount = 0
            var hit: String? = null
            var hasSignature = false
            runCatching {
                ZipFile(file).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        if (name.startsWith("META-INF/") &&
                            (name.endsWith(".RSA", true) || name.endsWith(".DSA", true) ||
                                name.endsWith(".EC", true))
                        ) hasSignature = true
                        if (!name.endsWith(".dex", true)) continue
                        dexCount++
                        if (hit == null) {
                            hit = zip.getInputStream(entry).use { scanDex(it) }
                        }
                    }
                }
            }.onFailure { runCatching { Log.w(TAG, "ZIP scan failed: ${it.message}") } }
            // v2/v3 signing block carries the magic string "APK Sig Block 42".
            if (!hasSignature) hasSignature = file.containsAscii("APK Sig Block 42")
            return Triple(hasSignature, dexCount, hit)
        }

        /** Chunked marker scan with overlap so matches spanning a boundary are found. */
        private fun scanDex(stream: InputStream): String? {
            val markers = (ThreatSignatures.MOD_MENU_DEX +
                ThreatSignatures.INJECTOR_DEX + ThreatSignatures.LICENSE_BYPASS_DEX)
                .map { it.toByteArray(Charsets.US_ASCII) }
            val maxLen = markers.maxOf { it.size }
            val buffer = ByteArray(64 * 1024 + maxLen)
            var carry = 0
            while (true) {
                val read = stream.read(buffer, carry, 64 * 1024)
                if (read <= 0) break
                val total = carry + read
                for (marker in markers) {
                    if (indexOf(buffer, total, marker) >= 0) {
                        return String(marker, Charsets.US_ASCII)
                    }
                }
                carry = minOf(maxLen - 1, total)
                if (carry > 0) {
                    System.arraycopy(buffer, total - carry, buffer, 0, carry)
                }
            }
            return null
        }

        private fun indexOf(haystack: ByteArray, length: Int, needle: ByteArray): Int {
            outer@ for (i in 0..length - needle.size) {
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) continue@outer
                }
                return i
            }
            return -1
        }

        internal fun sha256File(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun File.containsAscii(text: String): Boolean {
            val needle = text.toByteArray(Charsets.US_ASCII)
            inputStream().use { return scanDexForNeedle(it, needle) }
        }

        private fun scanDexForNeedle(stream: InputStream, needle: ByteArray): Boolean {
            val buffer = ByteArray(64 * 1024 + needle.size)
            var carry = 0
            while (true) {
                val read = stream.read(buffer, carry, 64 * 1024)
                if (read <= 0) break
                val total = carry + read
                if (indexOf(buffer, total, needle) >= 0) return true
                carry = minOf(needle.size - 1, total)
                if (carry > 0) System.arraycopy(buffer, total - carry, buffer, 0, carry)
            }
            return false
        }
    }
}
