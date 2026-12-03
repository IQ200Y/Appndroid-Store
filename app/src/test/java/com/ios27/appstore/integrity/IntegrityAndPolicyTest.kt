package com.ios27.appstore.integrity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class IntegrityAndPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun variantPolicyAllowsPlainLicenseTextAndRejectsModifiedClaims() {
        // Regression test: "license" alone (e.g. Apache License / MIT License) must NOT be rejected.
        assertTrue(
            VariantPolicy.isUntouchedRelease(
                "Open Source Utility — Apache License 2.0",
                listOf("open-source", "license")
            )
        )
        assertTrue(VariantPolicy.isUntouchedRelease("Minecraft", listOf("adventure")))

        assertFalse(VariantPolicy.isUntouchedRelease("Spotify Pro Unlocked APK", emptyList()))
        assertFalse(VariantPolicy.isUntouchedRelease("Game Mod — No Ads", emptyList()))
        assertFalse(VariantPolicy.isUntouchedRelease("App with License Bypass", emptyList()))
        assertFalse(VariantPolicy.isUntouchedRelease("Subway Surfers Unlimited Money", emptyList()))
    }

    @Test
    fun officialPlayBillingLibraryDoesNotTriggerLicenseBypassFalsePositive() {
        val apk = tempFolder.newFile("official_billing.apk")
        writeZip(
            apk,
            mapOf(
                "META-INF/CERT.RSA" to "sig".toByteArray(),
                "classes.dex" to ("header" + "Lcom/android/billingclient/api/BillingClient;").toByteArray()
            )
        )
        val (hasSig, dexCount, hit) = ApkIntegrityGate.inspectArchiveFile(apk)
        assertTrue(hasSig)
        assertEquals(1, dexCount)
        assertNull("Official Google Play Billing library must not be flagged as bypass", hit)
    }

    @Test
    fun detectsModMenuAndBoundarySpanningDexMarkers() {
        val apk = tempFolder.newFile("modded.apk")
        // Place marker across the 64KB chunk boundary to verify carry-over scanning.
        val filler = ByteArray(64 * 1024 - 6) { 0x41 }
        val marker = "Lcom/mod/menu/FloatingMenu;".toByteArray()
        writeZip(
            apk,
            mapOf(
                "META-INF/CERT.RSA" to "sig".toByteArray(),
                "classes.dex" to (filler + marker)
            )
        )
        val (hasSig, dexCount, hit) = ApkIntegrityGate.inspectArchiveFile(apk)
        assertTrue(hasSig)
        assertEquals(1, dexCount)
        assertEquals("Lcom/mod/menu/", hit)
    }

    @Test
    fun detectsMissingSignatureAndV2SigningMagic() {
        val unsigned = tempFolder.newFile("unsigned.apk")
        writeZip(unsigned, mapOf("classes.dex" to "clean-dex".toByteArray()))
        val (hasSigUnsigned, _, _) = ApkIntegrityGate.inspectArchiveFile(unsigned)
        assertFalse(hasSigUnsigned)

        val v2Signed = tempFolder.newFile("v2.apk")
        writeZip(v2Signed, mapOf("classes.dex" to "clean-dex".toByteArray()))
        v2Signed.appendBytes("APK Sig Block 42".toByteArray())
        val (hasSigV2, dexCountV2, hitV2) = ApkIntegrityGate.inspectArchiveFile(v2Signed)
        assertTrue(hasSigV2)
        assertEquals(1, dexCountV2)
        assertNull(hitV2)
        assertEquals(64, ApkIntegrityGate.sha256File(v2Signed).length)
    }

    @Test
    fun mirrorHealthMonitorTracksFailuresAndCloudflare() {
        val health = MirrorHealthMonitor()
        val dead = "https://dead.example.org/file.apk"
        assertTrue(health.isHealthy(dead))
        repeat(2) { health.recordFailure(dead) }
        assertTrue(health.isHealthy(dead))
        health.recordFailure(dead)
        assertFalse(health.isHealthy(dead))

        health.recordSuccess(dead, 120L)
        assertTrue(health.isHealthy(dead))

        val cf = "https://cf.example.org/file.apk"
        health.recordFailure(cf, cloudflare = true)
        assertFalse(health.isHealthy(cf))
        assertNotNull(health["cf.example.org"])
    }

    private fun writeZip(file: File, entries: Map<String, ByteArray>) {
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }
}
