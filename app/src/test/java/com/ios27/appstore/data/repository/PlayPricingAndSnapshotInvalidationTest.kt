package com.ios27.appstore.data.repository

import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPricingAndSnapshotInvalidationTest {

    @Test
    fun staleSnapshotInvalidatesOnSchemaBumpOrAccountOrCountryChange() {
        assertTrue(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = 0,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-1",
                previousCountryCode = "IQ",
                currentCountryCode = "IQ"
            )
        )
        assertTrue(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-2",
                previousCountryCode = "IQ",
                currentCountryCode = "IQ"
            )
        )
        assertTrue(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-1",
                previousCountryCode = "US",
                currentCountryCode = "IQ"
            )
        )
        assertFalse(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-1",
                previousCountryCode = "iq",
                currentCountryCode = "IQ"
            )
        )
        assertTrue(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-1",
                previousCountryCode = "IQ",
                currentCountryCode = "IQ",
                previousLanguageKey = "ar",
                currentLanguageKey = "en"
            )
        )
        assertFalse(
            PlayAppRepository.shouldInvalidatePricingSnapshot(
                previousVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                currentVersion = PlayAppRepository.PRICING_SCHEMA_VERSION,
                previousAccountId = "acct-1",
                currentAccountId = "acct-1",
                previousCountryCode = "IQ",
                currentCountryCode = "IQ",
                previousLanguageKey = "en",
                currentLanguageKey = "EN"
            )
        )
        assertEquals(
            "acct-1:IQ:ar",
            PlayAppRepository.buildPricingContextKey("acct-1", "iq", "ar")
        )
        assertEquals(
            "acct-1:IQ:en",
            PlayAppRepository.buildPricingContextKey("acct-1", "iq", "en")
        )
    }

    @Test
    fun purgeStaleTabSnapshotsDeletesV1SnapshotsAndPreservesOtherFiles() {
        val tempDir = Files.createTempDirectory("play_pricing_purge_test").toFile()
        try {
            val cacheDir = File(tempDir, "cache").apply { mkdirs() }
            val staleFiles = PlayAppRepository.STALE_TAB_SNAPSHOT_FILES.map { name ->
                File(tempDir, name).apply { writeText("{\"stale\":true}") }
            }
            val nestedOfferSnapshot = File(cacheDir, "play_pricing_snapshot_v2.json")
                .apply { writeText("{\"entries\":[]}") }
            val unrelated = File(tempDir, "keep_me.txt").apply { writeText("ok") }

            PlayAppRepository.purgeStaleTabSnapshots(tempDir)

            staleFiles.forEach { file ->
                assertFalse("Expected ${file.name} to be purged", file.exists())
            }
            assertFalse("Expected offer snapshot to be purged", nestedOfferSnapshot.exists())
            assertTrue("Expected unrelated file to stay intact", unrelated.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun fdfeWireParserPreservesRegionalMicrosSalesAnd100PercentDiscounts() {
        val iqdOfferBytes = protoMessage {
            varintField(1, 1_500_000_000L)
            stringField(2, "IQD")
            stringField(3, "IQD 1,500")
            varintField(8, 1L)
        }
        val iqdItemBytes = protoMessage {
            stringField(1, "com.mojang.minecraftpe")
            bytesField(8, iqdOfferBytes)
            bytesField(13, protoMessage {
                bytesField(1, protoMessage {
                    varintField(3, 982100400L)
                    stringField(4, "1.21.50")
                    varintField(9, 150_000_000L)
                    stringField(14, "com.mojang.minecraftpe")
                })
            })
        }

        val detailsWrapper = protoMessage {
            bytesField(1, protoMessage {
                bytesField(2, protoMessage {
                    bytesField(4, iqdItemBytes)
                })
            })
        }

        val iqdOffer = GooglePlayAuthManager.parseDetailsOfferFromResponseWrapper(detailsWrapper)
        assertNotNull(iqdOffer)
        assertEquals("com.mojang.minecraftpe", iqdOffer!!.packageName)
        assertFalse(iqdOffer.isFree)
        assertEquals(1_500_000_000L, iqdOffer.rawPriceMicros)
        assertEquals("IQD", iqdOffer.rawCurrencyCode)
        assertEquals("IQD 1,500", iqdOffer.formattedPrice)
        assertEquals(982100400L, iqdOffer.versionCode)
        assertEquals("1.21.50", iqdOffer.versionName)
        assertEquals(150_000_000L, iqdOffer.sizeBytes)
        assertNull(iqdOffer.originalPrice)
        assertFalse(iqdOffer.isFullDiscountFree)

        val saleItemBytes = protoMessage {
            stringField(1, "com.example.sale")
            bytesField(8, protoMessage {
                varintField(1, 650_000_000L)
                stringField(2, "IQD")
                stringField(3, "IQD 650")
                varintField(6, 1_500_000_000L)
                stringField(7, "IQD 1,500")
                varintField(8, 1L)
                varintField(22, 1L)
            })
        }
        val hundredOffItemBytes = protoMessage {
            stringField(1, "com.example.free.promo")
            bytesField(8, protoMessage {
                varintField(1, 0L)
                stringField(2, "USD")
                stringField(3, "Free")
                varintField(6, 6_990_000L)
                stringField(7, "$6.99")
                varintField(8, 1L)
                varintField(22, 1L)
            })
        }

        val bulkWrapper = protoMessage {
            bytesField(1, protoMessage {
                bytesField(19, protoMessage {
                    bytesField(1, protoMessage { bytesField(1, saleItemBytes) })
                    bytesField(1, protoMessage { bytesField(1, hundredOffItemBytes) })
                })
            })
        }

        val bulkOffers = GooglePlayAuthManager.parseBulkOffersFromResponseWrapper(bulkWrapper)
        val saleOffer = bulkOffers["com.example.sale"]
        assertNotNull(saleOffer)
        assertFalse(saleOffer!!.isFree)
        assertEquals(650_000_000L, saleOffer.rawPriceMicros)
        assertEquals(1_500_000_000L, saleOffer.rawOriginalPriceMicros)
        assertEquals("IQD", saleOffer.rawCurrencyCode)
        assertEquals("IQD 650", saleOffer.formattedPrice)
        assertEquals("IQD 1,500", saleOffer.originalPrice)
        assertFalse(saleOffer.isFullDiscountFree)

        val hundredOffOffer = bulkOffers["com.example.free.promo"]
        assertNotNull(hundredOffOffer)
        assertTrue(hundredOffOffer!!.isFree)
        assertTrue(hundredOffOffer.isFullDiscountFree)
        assertEquals("Free", hundredOffOffer.formattedPrice)
        assertEquals("$6.99", hundredOffOffer.originalPrice)
        assertEquals(6_990_000L, hundredOffOffer.rawOriginalPriceMicros)
        assertEquals("USD", hundredOffOffer.rawCurrencyCode)
    }

    private class ProtoBuilder {
        private val out = ByteArrayOutputStream()

        fun varintField(fieldNumber: Int, value: Long) {
            writeVarint((fieldNumber.toLong() shl 3) or 0L)
            writeVarint(value)
        }

        fun stringField(fieldNumber: Int, value: String) {
            bytesField(fieldNumber, value.encodeToByteArray())
        }

        fun bytesField(fieldNumber: Int, value: ByteArray) {
            writeVarint((fieldNumber.toLong() shl 3) or 2L)
            writeVarint(value.size.toLong())
            out.write(value)
        }

        private fun writeVarint(v: Long) {
            var remaining = v
            while (true) {
                if ((remaining and 0x7FL.inv()) == 0L) {
                    out.write(remaining.toInt())
                    return
                }
                out.write((remaining.toInt() and 0x7F) or 0x80)
                remaining = remaining ushr 7
            }
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun protoMessage(block: ProtoBuilder.() -> Unit): ByteArray =
        ProtoBuilder().apply(block).toByteArray()
}
