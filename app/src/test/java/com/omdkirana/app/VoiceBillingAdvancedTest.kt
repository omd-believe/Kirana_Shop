package com.omdkirana.app

import com.omdkirana.app.core.catalog.ProductTextNormalizer
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.voice.VoiceBillingProcessor
import com.omdkirana.app.core.voice.VoiceResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBillingAdvancedTest {

    private val shengdana = ProductEntity(
        id = "p-shengdana",
        shopId = "shop-1",
        name = "Groundnut / Shengdana",
        unit = ProductUnits.KG,
        sellingPricePaise = 12000L,
        stockMillis = 20000L
    )
    private val maggi = ProductEntity(
        id = "p-maggi",
        shopId = "shop-1",
        name = "Maggi",
        unit = ProductUnits.PKT,
        sellingPricePaise = 1400L,
        stockMillis = 50000L
    )
    private val chawal = ProductEntity(
        id = "p-chawal",
        shopId = "shop-1",
        name = "Basmati Chawal",
        unit = ProductUnits.KG,
        sellingPricePaise = 8000L,
        stockMillis = 30000L
    )
    private val parle5 = ProductEntity(
        id = "p-parle-5",
        shopId = "shop-1",
        name = "Parle-G 5",
        familyId = "fam-parle",
        familyName = "Parle-G",
        unit = ProductUnits.PKT,
        sellingPricePaise = 500L,
        stockMillis = 40000L
    )
    private val parle10 = ProductEntity(
        id = "p-parle-10",
        shopId = "shop-1",
        name = "Parle-G 10",
        familyId = "fam-parle",
        familyName = "Parle-G",
        unit = ProductUnits.PKT,
        sellingPricePaise = 1000L,
        stockMillis = 40000L
    )

    private val catalog = listOf(shengdana, maggi, chawal, parle5, parle10)

    @Test
    fun spokenPerUnitPriceAppliesOnlyToBillAndComputesExactTotal() {
        val res = VoiceBillingProcessor.processTranscript(
            "Shengdana 2 kilo, 50 rupaye kilo.",
            catalog,
            emptyList()
        )
        assertEquals(1, res.size)
        val add = res[0] as VoiceResolution.AddToCart
        assertEquals(shengdana.id, add.product.id)
        assertEquals(2000L, add.quantityMillis)
        assertEquals(5000L, add.overrideUnitPricePaise)
        // Line total = 2.000 kg * ₹50 = ₹100 (10000 paise); catalogue default remains 12000L
        assertEquals(10000L, MoneyUtils.computeLineTotalPaise(add.quantityMillis, add.overrideUnitPricePaise!!))
        assertEquals(12000L, shengdana.sellingPricePaise)
    }

    @Test
    fun spokenEachPriceForPackagedProduct() {
        val res = VoiceBillingProcessor.processTranscript(
            "Maggi paanch packet, 15 rupaye each.",
            catalog,
            emptyList()
        )
        assertEquals(1, res.size)
        val add = res[0] as VoiceResolution.AddToCart
        assertEquals(5000L, add.quantityMillis)
        assertEquals(1500L, add.overrideUnitPricePaise)
        assertEquals(7500L, MoneyUtils.computeLineTotalPaise(add.quantityMillis, add.overrideUnitPricePaise!!))
    }

    @Test
    fun ambiguousSpokenPriceRequiresClarification() {
        val res = VoiceBillingProcessor.processTranscript(
            "Chawal 2 kilo 60 rupaye.",
            catalog,
            emptyList()
        )
        assertEquals(1, res.size)
        assertTrue(res[0] is VoiceResolution.AmbiguousPrice)
        val amb = res[0] as VoiceResolution.AmbiguousPrice
        assertEquals(2000L, amb.quantityMillis)
        assertEquals(6000L, amb.spokenAmountPaise)
    }

    @Test
    fun confirmedShopCorrectionResolvesAmbiguityDeterministically() {
        val correction = VoiceCorrectionEntity(
            id = "vc-1",
            shopId = "shop-1",
            spokenPhrase = "Parle-G",
            normalizedPhrase = ProductTextNormalizer.normalize("Parle-G"),
            chosenProductId = parle10.id
        )
        val res = VoiceBillingProcessor.processTranscript(
            "Do Parle-G",
            catalog,
            emptyList(),
            listOf(correction)
        )
        assertEquals(1, res.size)
        assertTrue(res[0] is VoiceResolution.AddToCart)
        assertEquals(parle10.id, (res[0] as VoiceResolution.AddToCart).product.id)
    }

    @Test
    fun sessionCommandsParseAndResolve() {
        assertTrue(VoiceBillingProcessor.processTranscript("Last item undo karo", catalog, emptyList())[0] is VoiceResolution.UndoLast)
        assertTrue(VoiceBillingProcessor.processTranscript("Bill hold karo", catalog, emptyList())[0] is VoiceResolution.HoldBill)
        assertTrue(VoiceBillingProcessor.processTranscript("Pichla bill resume karo", catalog, emptyList())[0] is VoiceResolution.ResumeBill)
        assertTrue(VoiceBillingProcessor.processTranscript("Customer Rahul", catalog, emptyList())[0] is VoiceResolution.SelectCustomer)
        assertTrue(VoiceBillingProcessor.processTranscript("UPI payment", catalog, emptyList())[0] is VoiceResolution.SelectPayment)
    }

    @Test
    fun multiProductCartPreservesAllDistinctProductsAndTotals() {
        val cart = listOf(
            CartItem(parle5.id, parle5.name, parle5.unit, parle5.sellingPricePaise, 0L, 2000L), // 2 * 5 = ₹10
            CartItem(maggi.id, maggi.name, maggi.unit, maggi.sellingPricePaise, 0L, 1000L),   // 1 * 14 = ₹14
            CartItem(shengdana.id, shengdana.name, shengdana.unit, 5000L, 0L, 500L)          // 0.5 kg * 50 = ₹25
        )
        assertEquals(3, cart.size)
        assertEquals(4900L, cart.sumOf { it.lineTotalPaise })
    }
}
