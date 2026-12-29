package com.omdkirana.app

import com.omdkirana.app.core.catalog.ProductMatchResult
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.catalog.ProductTextNormalizer
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.voice.VoiceBillingProcessor
import com.omdkirana.app.core.voice.VoiceIntent
import com.omdkirana.app.core.voice.VoiceIntentParser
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

    @Test
    fun fuzzyTypoMatchingHandlesMessySttTranscripts() {
        val sakhar = ProductEntity(
            id = "p-sakhar",
            shopId = "shop-1",
            name = "Sugar Sakhar",
            unit = ProductUnits.KG,
            sellingPricePaise = 4500L,
            stockMillis = 10000L
        )
        val dudh = ProductEntity(
            id = "p-dudh",
            shopId = "shop-1",
            name = "Amul Dudh",
            unit = ProductUnits.LTR,
            sellingPricePaise = 6400L,
            stockMillis = 10000L
        )
        val tea = ProductEntity(
            id = "p-tea",
            shopId = "shop-1",
            name = "Society Chaha Patti",
            unit = ProductUnits.PKT,
            sellingPricePaise = 12000L,
            stockMillis = 10000L
        )
        val noisyCatalog = listOf(sakhar, dudh, tea, parle10)

        val m1 = ProductMatcher.match("sakkar", noisyCatalog)
        assertTrue(m1 is ProductMatchResult.ExactSingle)
        assertEquals(sakhar.id, (m1 as ProductMatchResult.ExactSingle).product.id)

        val m2 = ProductMatcher.match("dudh", noisyCatalog)
        assertTrue(m2 is ProductMatchResult.ExactSingle)
        assertEquals(dudh.id, (m2 as ProductMatchResult.ExactSingle).product.id)

        val m3 = ProductMatcher.match("chaha patti", noisyCatalog)
        assertTrue(m3 is ProductMatchResult.ExactSingle)
        assertEquals(tea.id, (m3 as ProductMatchResult.ExactSingle).product.id)

        val m4 = ProductMatcher.match("parli ji 10", listOf(parle5, parle10))
        assertTrue(m4 is ProductMatchResult.ExactSingle)
        assertEquals(parle10.id, (m4 as ProductMatchResult.ExactSingle).product.id)
    }

    @Test
    fun marathiHindiFractionalIdiomsAndMixedCatalogBilling() {
        val sakhar = ProductEntity(
            id = "p-sakhar",
            shopId = "shop-1",
            name = "Sakhar",
            unit = ProductUnits.KG,
            sellingPricePaise = 4400L,
            stockMillis = 20000L
        )
        val dudh = ProductEntity(
            id = "p-dudh",
            shopId = "shop-1",
            name = "Dudh",
            unit = ProductUnits.LTR,
            sellingPricePaise = 6000L,
            stockMillis = 20000L
        )
        val localCat = listOf(sakhar, dudh, parle5, parle10)

        val r1 = VoiceBillingProcessor.processTranscript("ardha kilo sakhar", localCat, emptyList())
        assertTrue(r1[0] is VoiceResolution.AddToCart)
        assertEquals(500L, (r1[0] as VoiceResolution.AddToCart).quantityMillis)

        val r2 = VoiceBillingProcessor.processTranscript("pav kilo sakhar", localCat, emptyList())
        assertTrue(r2[0] is VoiceResolution.AddToCart)
        assertEquals(250L, (r2[0] as VoiceResolution.AddToCart).quantityMillis)

        val r3 = VoiceBillingProcessor.processTranscript("dedh litre dudh", localCat, emptyList())
        assertTrue(r3[0] is VoiceResolution.AddToCart)
        assertEquals(1500L, (r3[0] as VoiceResolution.AddToCart).quantityMillis)

        val r4 = VoiceBillingProcessor.processTranscript("don kilo sakhar ani ek parle g 10", localCat, emptyList())
        assertEquals(2, r4.size)
        assertTrue(r4[0] is VoiceResolution.AddToCart)
        assertEquals(2000L, (r4[0] as VoiceResolution.AddToCart).quantityMillis)
        assertTrue(r4[1] is VoiceResolution.AddToCart)
        assertEquals(parle10.id, (r4[1] as VoiceResolution.AddToCart).product.id)
    }

    @Test
    fun walkInSpokenRateItemAndUnlistedItemWithoutPriceAddedToDraft() {
        val walkIn = VoiceBillingProcessor.processTranscript("ek dhaniya 20 rupaye", catalog, emptyList())
        assertEquals(1, walkIn.size)
        assertTrue(walkIn[0] is VoiceResolution.WalkInCustomItem)
        val custom = walkIn[0] as VoiceResolution.WalkInCustomItem
        assertEquals(2000L, custom.unitPricePaise)
        assertEquals(1000L, custom.quantityMillis)

        val noPrice = VoiceBillingProcessor.processTranscript("ek dhaniya", catalog, emptyList())
        assertEquals(1, noPrice.size)
        assertTrue(noPrice[0] is VoiceResolution.WalkInCustomItem)
        assertEquals(0L, (noPrice[0] as VoiceResolution.WalkInCustomItem).unitPricePaise)
    }

    @Test
    fun multiItemMarathiWithAndWithoutCommasAndBidirectionalOrders() {
        val sakhar = ProductEntity(id = "p-sakhar", shopId = "shop-1", name = "Sakhar", unit = ProductUnits.KG, sellingPricePaise = 4400L)
        val rava = ProductEntity(id = "p-rava", shopId = "shop-1", name = "Rava", unit = ProductUnits.KG, sellingPricePaise = 5200L)
        val mith = ProductEntity(id = "p-mith", shopId = "shop-1", name = "Mith", unit = ProductUnits.KG, sellingPricePaise = 2400L)
        val localCat = listOf(sakhar, rava, mith, parle10)

        // 1. With commas (Marathi order)
        val withCommas = VoiceBillingProcessor.processTranscript(
            "sakhar don kilo, rava char kilo, mith ek pav",
            localCat,
            emptyList()
        )
        assertEquals(3, withCommas.size)
        assertEquals(sakhar.id, (withCommas[0] as VoiceResolution.AddToCart).product.id)
        assertEquals(2000L, (withCommas[0] as VoiceResolution.AddToCart).quantityMillis)
        assertEquals(rava.id, (withCommas[1] as VoiceResolution.AddToCart).product.id)
        assertEquals(4000L, (withCommas[1] as VoiceResolution.AddToCart).quantityMillis)
        assertEquals(mith.id, (withCommas[2] as VoiceResolution.AddToCart).product.id)
        assertEquals(250L, (withCommas[2] as VoiceResolution.AddToCart).quantityMillis)

        // 2. Without commas (unpunctuated speech)
        val noCommas = VoiceBillingProcessor.processTranscript(
            "sakhar don kilo rava char kilo mith ek pav",
            localCat,
            emptyList()
        )
        assertEquals(3, noCommas.size)
        assertEquals(2000L, (noCommas[0] as VoiceResolution.AddToCart).quantityMillis)
        assertEquals(4000L, (noCommas[1] as VoiceResolution.AddToCart).quantityMillis)
        assertEquals(250L, (noCommas[2] as VoiceResolution.AddToCart).quantityMillis)

        // 3. Both word orders: "don kilo sakhar" AND "sakhar don kilo"
        val qtyFirst = VoiceIntentParser.parse("don kilo sakhar")[0] as VoiceIntent.AddItem
        val prodFirst = VoiceIntentParser.parse("sakhar don kilo")[0] as VoiceIntent.AddItem
        assertEquals(qtyFirst.productQuery, prodFirst.productQuery)
        assertEquals(2000L, qtyFirst.quantityMillis)
        assertEquals(2000L, prodFirst.quantityMillis)

        // 4. "two Parle-G" AND "Parle-G two biscuit"
        val pBefore = VoiceIntentParser.parse("two Parle-G")[0] as VoiceIntent.AddItem
        val pAfter = VoiceIntentParser.parse("Parle-G two biscuit")[0] as VoiceIntent.AddItem
        assertEquals("parle g", pBefore.productQuery)
        assertEquals(2000L, pBefore.quantityMillis)
        assertEquals("parle g", pAfter.productQuery)
        assertEquals(2000L, pAfter.quantityMillis)

        // 5. "sugar two kg"
        val engAfter = VoiceIntentParser.parse("sugar two kg")[0] as VoiceIntent.AddItem
        assertEquals("sugar", engAfter.productQuery)
        assertEquals(2000L, engAfter.quantityMillis)
        assertEquals(ProductUnits.KG, engAfter.unit)

        // 6. Misspelled/mispronounced matching: "sakkar", "parli ji", "meeth"
        assertEquals(sakhar.id, (ProductMatcher.match("sakkar", localCat) as ProductMatchResult.ExactSingle).product.id)
        assertEquals(parle10.id, (ProductMatcher.match("parli ji", listOf(parle10)) as ProductMatchResult.ExactSingle).product.id)
        assertEquals(mith.id, (ProductMatcher.match("meeth", localCat) as ProductMatchResult.ExactSingle).product.id)

        // 7. Unlisted item added cleanly alongside matched item
        val mixed = VoiceBillingProcessor.processTranscript(
            "don kilo sakhar ani ek dhaniya",
            localCat,
            emptyList()
        )
        assertEquals(2, mixed.size)
        assertTrue(mixed[0] is VoiceResolution.AddToCart)
        assertTrue(mixed[1] is VoiceResolution.WalkInCustomItem)
        assertEquals(0L, (mixed[1] as VoiceResolution.WalkInCustomItem).unitPricePaise)
    }
}
