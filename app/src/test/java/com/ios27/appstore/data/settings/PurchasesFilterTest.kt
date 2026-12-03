package com.ios27.appstore.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PurchasesFilterTest {

    @Test
    fun isGenuinePaidPurchaseRejectsAllFreeAndZeroVariants() {
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = true, rawPrice = "$4.99"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = true, rawPrice = "Free"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = null))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = ""))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "   "))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "Free"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "FREE"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "0"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "$0.00"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "€0,00"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "IQD 0"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "£0.00"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "Purchased"))
        assertFalse(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "-$1.99"))
    }

    @Test
    fun isGenuinePaidPurchaseAcceptsRealPaidPricesAcrossCurrencies() {
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "$6.99"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "€1,99"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "IQD 9,500"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "IQD 9,500.00"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "1.299,50 €"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "£4.99"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "¥600"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "0.99 USD"))
        assertTrue(PurchasesRepository.isGenuinePaidPurchase(isFree = false, rawPrice = "TRY 49,99"))
    }

    @Test
    fun perAccountCacheFileNameIsDeterministicAndIsolated() {
        val nameA1 = PurchasesRepository.cacheFileNameForAccount("Alice@Gmail.com")
        val nameA2 = PurchasesRepository.cacheFileNameForAccount("  alice@gmail.com ")
        val nameB = PurchasesRepository.cacheFileNameForAccount("bob@gmail.com")

        assertTrue(nameA1.startsWith("purchases_"))
        assertTrue(nameA1.endsWith(".json"))
        assertEquals(31, nameA1.length)
        assertEquals(nameA1, nameA2)
        assertNotEquals(nameA1, nameB)
    }
}
