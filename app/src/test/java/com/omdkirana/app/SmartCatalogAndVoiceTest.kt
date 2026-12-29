package com.omdkirana.app

import com.omdkirana.app.core.catalog.ProductMatchResult
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.catalog.ProductTextNormalizer
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.voice.VoiceBillingProcessor
import com.omdkirana.app.core.voice.VoiceIntent
import com.omdkirana.app.core.voice.VoiceIntentParser
import com.omdkirana.app.core.voice.VoiceResolution
import com.omdkirana.app.core.voice.VoiceTranscriptGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCatalogAndVoiceTest {

    private val parle5 = ProductEntity(
        id = "p-parle-5",
        shopId = "shop-1",
        name = "Parle-G 5",
        brandName = "Parle",
        familyId = "fam-parle-g",
        familyName = "Parle-G",
        variantLabel = "₹5 Pack",
        unit = ProductUnits.PKT,
        sellingPricePaise = 500L,
        stockMillis = 50000L
    )
    private val parle10 = ProductEntity(
        id = "p-parle-10",
        shopId = "shop-1",
        name = "Parle-G 10",
        brandName = "Parle",
        familyId = "fam-parle-g",
        familyName = "Parle-G",
        variantLabel = "₹10 Pack",
        unit = ProductUnits.PKT,
        sellingPricePaise = 1000L,
        stockMillis = 30000L
    )
    private val parle20 = ProductEntity(
        id = "p-parle-20",
        shopId = "shop-1",
        name = "Parle-G 20",
        brandName = "Parle",
        familyId = "fam-parle-g",
        familyName = "Parle-G",
        variantLabel = "₹20 Family Pack",
        unit = ProductUnits.PKT,
        sellingPricePaise = 2000L,
        stockMillis = 20000L
    )
    private val maggi = ProductEntity(
        id = "p-maggi",
        shopId = "shop-1",
        name = "Maggi Noodles",
        brandName = "Nestle",
        familyName = "Maggi",
        variantLabel = "70g",
        unit = ProductUnits.PKT,
        sellingPricePaise = 1400L,
        stockMillis = 40000L
    )
    private val sugar = ProductEntity(
        id = "p-sugar",
        shopId = "shop-1",
        name = "Loose Sugar",
        unit = ProductUnits.KG,
        sellingPricePaise = 4400L,
        stockMillis = 25000L
    )
    private val oil = ProductEntity(
        id = "p-oil",
        shopId = "shop-1",
        name = "Sunflower Oil",
        unit = ProductUnits.LTR,
        sellingPricePaise = 15000L,
        stockMillis = 15000L
    )

    private val catalog = listOf(parle5, parle10, parle20, maggi, sugar, oil)

    private val aliases = listOf(
        ProductAliasEntity("a1", "shop-1", sugar.id, "साखर", ProductTextNormalizer.normalize("साखर"), "mr"),
        ProductAliasEntity("a2", "shop-1", sugar.id, "चीनी", ProductTextNormalizer.normalize("चीनी"), "hi"),
        ProductAliasEntity("a3", "shop-1", sugar.id, "sugar", ProductTextNormalizer.normalize("sugar"), "en"),
        ProductAliasEntity("a4", "shop-1", maggi.id, "मैगी", ProductTextNormalizer.normalize("मैगी"), "hi")
    )

    @Test
    fun normalizesHindiMarathiAndHinglishSpellingVariations() {
        assertEquals("sakhar", ProductTextNormalizer.normalize("साखर"))
        assertEquals("chini", ProductTextNormalizer.normalize("Cheeni"))
        assertEquals("dudh", ProductTextNormalizer.normalize("Doodh"))
        assertEquals("parle g 10", ProductTextNormalizer.normalize("  Parle-G   10 "))
    }

    @Test
    fun resolvesHindiMarathiEnglishAliasesWithoutAlteringProductNames() {
        val mrMatch = ProductMatcher.match("साखर", catalog, aliases)
        assertTrue(mrMatch is ProductMatchResult.ExactSingle)
        assertEquals(sugar.id, (mrMatch as ProductMatchResult.ExactSingle).product.id)
        assertEquals("Loose Sugar", mrMatch.product.name)

        val hiMatch = ProductMatcher.match("चीनी", catalog, aliases)
        assertTrue(hiMatch is ProductMatchResult.ExactSingle)
        assertEquals(sugar.id, (hiMatch as ProductMatchResult.ExactSingle).product.id)

        val enMatch = ProductMatcher.match("sugar", catalog, aliases)
        assertTrue(enMatch is ProductMatchResult.ExactSingle)
        assertEquals(sugar.id, (enMatch as ProductMatchResult.ExactSingle).product.id)
    }

    @Test
    fun detectsVariantAmbiguityAndNeverSilentlyPicksPackSize() {
        val ambiguous = ProductMatcher.match("Parle-G", catalog, aliases)
        assertTrue(ambiguous is ProductMatchResult.AmbiguousVariants)
        assertEquals(3, (ambiguous as ProductMatchResult.AmbiguousVariants).candidates.size)

        val specific = ProductMatcher.match("Parle-G 10", catalog, aliases)
        assertTrue(specific is ProductMatchResult.ExactSingle)
        assertEquals(parle10.id, (specific as ProductMatchResult.ExactSingle).product.id)
        assertEquals(1000L, specific.product.sellingPricePaise)
    }

    @Test
    fun deterministicLooseUnitConversion() {
        assertEquals(500L, QuantityUtils.convertToProductUnitMillis(500000L, "gm", ProductUnits.KG))
        assertEquals(1250000L, QuantityUtils.convertToProductUnitMillis(1250L, "kg", ProductUnits.GM))
        assertEquals(500L, QuantityUtils.convertToProductUnitMillis(500000L, "ml", ProductUnits.LTR))
        assertEquals(12000L, QuantityUtils.convertToProductUnitMillis(1000L, "doz", ProductUnits.PCS))
        assertNull(QuantityUtils.convertToProductUnitMillis(1000L, "kg", ProductUnits.PCS))
    }

    @Test
    fun parsesAndResolvesMixedLanguageVoiceExamples() {
        // 1. "Do Parle-G aur ek Maggi." -> Parle-G is ambiguous (5/10/20), Maggi is exact
        val res1 = VoiceBillingProcessor.processTranscript("Do Parle-G aur ek Maggi.", catalog, aliases)
        assertEquals(2, res1.size)
        assertTrue(res1[0] is VoiceResolution.NeedsDisambiguation)
        assertEquals(2000L, (res1[0] as VoiceResolution.NeedsDisambiguation).quantityMillis)
        assertTrue(res1[1] is VoiceResolution.AddToCart)
        assertEquals(maggi.id, (res1[1] as VoiceResolution.AddToCart).product.id)
        assertEquals(1000L, (res1[1] as VoiceResolution.AddToCart).quantityMillis)

        // 2. "Ek kilo sugar add karo."
        val res2 = VoiceBillingProcessor.processTranscript("Ek kilo sugar add karo.", catalog, aliases)
        assertEquals(1, res2.size)
        assertTrue(res2[0] is VoiceResolution.AddToCart)
        assertEquals(sugar.id, (res2[0] as VoiceResolution.AddToCart).product.id)
        assertEquals(1000L, (res2[0] as VoiceResolution.AddToCart).quantityMillis)

        // 3. Marathi: "आणखी एक Maggi टाका."
        val res3 = VoiceBillingProcessor.processTranscript("आणखी एक Maggi टाका.", catalog, aliases)
        assertEquals(1, res3.size)
        assertTrue(res3[0] is VoiceResolution.AddToCart)
        assertEquals(1000L, (res3[0] as VoiceResolution.AddToCart).quantityMillis)

        // 4. Remove: "Maggi hatao."
        val res4 = VoiceBillingProcessor.processTranscript("Maggi hatao.", catalog, aliases)
        assertEquals(1, res4.size)
        assertTrue(res4[0] is VoiceResolution.RemoveFromCart)
        assertEquals(maggi.id, (res4[0] as VoiceResolution.RemoveFromCart).product.id)

        // 5. Correction: "Sugar aadha kilo kar do."
        val res5 = VoiceBillingProcessor.processTranscript("Sugar aadha kilo kar do.", catalog, aliases)
        assertEquals(1, res5.size)
        assertTrue(res5[0] is VoiceResolution.UpdateCartQuantity)
        assertEquals(500L, (res5[0] as VoiceResolution.UpdateCartQuantity).quantityMillis)
    }

    @Test
    fun unknownProductAndRepeatedSpeechCallbackGate() {
        val unknown = VoiceBillingProcessor.processTranscript("Ek dragon fruit jam", catalog, aliases)
        assertEquals(1, unknown.size)
        assertTrue(unknown[0] is VoiceResolution.WalkInCustomItem)
        assertEquals(0L, (unknown[0] as VoiceResolution.WalkInCustomItem).unitPricePaise)

        val gate = VoiceTranscriptGate(debounceWindowMs = 1500L)
        assertTrue(gate.shouldProcess("Ek Maggi", nowMs = 1000L))
        assertFalse(gate.shouldProcess("  ek maggi ", nowMs = 1500L))
        assertTrue(gate.shouldProcess("Ek Maggi", nowMs = 3000L))
    }

    @Test
    fun parsesPureIntentsDeterministically() {
        val intents = VoiceIntentParser.parse("250 gm sugar")
        assertEquals(1, intents.size)
        val add = intents[0] as VoiceIntent.AddItem
        assertEquals(250000L, add.quantityMillis)
        assertEquals(ProductUnits.GM, add.unit)
    }
}
