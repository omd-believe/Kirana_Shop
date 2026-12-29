package com.omdkirana.app

import com.omdkirana.app.core.catalog.MasterCatalogMatchResult
import com.omdkirana.app.core.catalog.MasterCatalogSeeder
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.database.entity.MasterCatalogEntity
import com.omdkirana.app.core.voice.VoiceBillingProcessor
import com.omdkirana.app.core.voice.VoiceResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MasterCatalogVoiceTest {

    private fun loadSeedCatalog(): List<MasterCatalogEntity> {
        val candidates = listOf(
            File("src/main/assets/maharashtra_master_catalog.json"),
            File("app/src/main/assets/maharashtra_master_catalog.json")
        )
        val jsonFile = candidates.firstOrNull { it.exists() }
            ?: error("maharashtra_master_catalog.json not found in test working dir")
        return MasterCatalogSeeder.parseFromJson(jsonFile.readText(Charsets.UTF_8))
    }

    @Test
    fun sttHomophoneTuneParleGResolvesToCleanCatalogNameAndQty2() {
        val master = loadSeedCatalog()
        // Empty shop products -> Tier 2 Maharashtra Master Catalogue must resolve cleanly
        val res = VoiceBillingProcessor.processTranscript(
            transcript = "tune Parle-G",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, res.size)
        assertTrue(res[0] is VoiceResolution.MasterCatalogItem)
        val item = res[0] as VoiceResolution.MasterCatalogItem
        assertFalse(item.item.canonicalName.contains("tune", ignoreCase = true))
        assertTrue(item.item.canonicalName.contains("Parle-G", ignoreCase = true))
        assertEquals(2000L, item.quantityMillis)
        assertEquals(500L, item.unitPricePaise)
        assertEquals(1000L, MoneyUtils.computeLineTotalPaise(item.quantityMillis, item.unitPricePaise))
    }

    @Test
    fun explicitTotalPriceRupayatAndPerUnitRupayalaWorkCleanly() {
        val master = loadSeedCatalog()

        val totalRes = VoiceBillingProcessor.processTranscript(
            transcript = "don Parle-G 10 rupayat",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, totalRes.size)
        val parle = totalRes[0] as VoiceResolution.MasterCatalogItem
        assertEquals(2000L, parle.quantityMillis)
        assertEquals(500L, parle.unitPricePaise)
        assertEquals(1000L, MoneyUtils.computeLineTotalPaise(parle.quantityMillis, parle.unitPricePaise))

        val perUnitRes = VoiceBillingProcessor.processTranscript(
            transcript = "ek Maggie masala 5 rupayala",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, perUnitRes.size)
        val maggiMasala = perUnitRes[0] as VoiceResolution.MasterCatalogItem
        assertTrue(maggiMasala.item.canonicalName.contains("Maggi Masala", ignoreCase = true))
        assertEquals(1000L, maggiMasala.quantityMillis)
        assertEquals(500L, maggiMasala.unitPricePaise)
    }

    @Test
    fun multiItemMarathiResolvesFromMasterCatalogWithDefaultPricesWhenShopStockEmpty() {
        val master = loadSeedCatalog()
        assertTrue(master.size >= 60)

        val res = VoiceBillingProcessor.processTranscript(
            transcript = "sakhar don kilo, rava char kilo, mith ek pav",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(3, res.size)

        val sugar = res[0] as VoiceResolution.MasterCatalogItem
        assertEquals("Sakhar / Sugar (Loose)", sugar.item.canonicalName)
        assertEquals(2000L, sugar.quantityMillis)
        assertEquals(4400L, sugar.unitPricePaise)

        val rava = res[1] as VoiceResolution.MasterCatalogItem
        assertEquals("Rava / Suji (Loose)", rava.item.canonicalName)
        assertEquals(4000L, rava.quantityMillis)
        assertEquals(5200L, rava.unitPricePaise)

        val salt = res[2] as VoiceResolution.MasterCatalogItem
        assertEquals("Tata Salt (1 kg)", salt.item.canonicalName)
        assertEquals(250L, salt.quantityMillis)
        assertEquals(2800L, salt.unitPricePaise)
    }

    @Test
    fun devanagariAliasesResolveCleanlyFromMasterCatalog() {
        val master = loadSeedCatalog()
        val res = VoiceBillingProcessor.processTranscript(
            transcript = "दोन किलो साखर आणि एक पॅकेट मैगी",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(2, res.size)
        val sugar = res[0] as VoiceResolution.MasterCatalogItem
        assertEquals("Sakhar / Sugar (Loose)", sugar.item.canonicalName)
        assertEquals(2000L, sugar.quantityMillis)

        val maggi = res[1] as VoiceResolution.MasterCatalogItem
        assertTrue(maggi.item.canonicalName.contains("Maggi", ignoreCase = true))
        assertEquals(1000L, maggi.quantityMillis)
    }

    @Test
    fun devanagariSttNoiseAndBrandOnlyDisambiguationNeverCreateZeroRupeeCards() {
        val master = loadSeedCatalog()
        val res = VoiceBillingProcessor.processTranscript(
            transcript = "डॉन'टी पारले-जी एक ओरियो एक पतंजलि",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(3, res.size)

        // 1. "डॉन'टी पारले-जी" -> Parle-G qty = 2, clean canonical name
        assertTrue(res[0] is VoiceResolution.MasterCatalogItem)
        val parle = res[0] as VoiceResolution.MasterCatalogItem
        assertFalse(parle.item.canonicalName.contains("डॉन"))
        assertTrue(parle.item.canonicalName.contains("Parle-G", ignoreCase = true))
        assertEquals(2000L, parle.quantityMillis)

        // 2. "एक ओरियो" -> Cadbury Oreo qty = 1
        assertTrue(res[1] is VoiceResolution.MasterCatalogItem)
        val oreo = res[1] as VoiceResolution.MasterCatalogItem
        assertTrue(oreo.item.canonicalName.contains("Oreo", ignoreCase = true))
        assertEquals(1000L, oreo.quantityMillis)

        // 3. "एक पतंजलि" -> VoiceAmbiguousPrompt (NeedsDisambiguation), NOT a ₹0 walk-in item!
        assertTrue(res[2] is VoiceResolution.NeedsDisambiguation)
        val patanjaliPrompt = res[2] as VoiceResolution.NeedsDisambiguation
        assertTrue(patanjaliPrompt.masterCandidates.size >= 3)

        // Completely unknown noise without spoken price does NOT add a ₹0 walk-in card
        val junk = VoiceBillingProcessor.processTranscript(
            transcript = "फलाना ढिमका",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, junk.size)
        assertTrue(junk[0] is VoiceResolution.UnknownProduct)

        // Explicit spoken price for a master-catalog item ("धनिया 20 रुपये") uses spoken ₹20
        val dhaniya = VoiceBillingProcessor.processTranscript(
            transcript = "धनिया 20 रुपये",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, dhaniya.size)
        assertTrue(dhaniya[0] is VoiceResolution.MasterCatalogItem)
        assertEquals(2000L, (dhaniya[0] as VoiceResolution.MasterCatalogItem).unitPricePaise)

        // Explicit spoken price for a truly unlisted item ("तुलसी अर्क 20 रुपये") works as WalkInCustomItem
        val walkIn = VoiceBillingProcessor.processTranscript(
            transcript = "तुलसी अर्क 20 रुपये",
            products = emptyList(),
            aliases = emptyList(),
            masterCatalog = master
        )
        assertEquals(1, walkIn.size)
        assertTrue("Expected WalkInCustomItem but got ${walkIn[0]}", walkIn[0] is VoiceResolution.WalkInCustomItem)
        assertEquals(2000L, (walkIn[0] as VoiceResolution.WalkInCustomItem).unitPricePaise)
    }

    @Test
    fun vidarbhaPhoneticSkeletonMatchesMaidaShengdanaAndSakhar() {
        val master = loadSeedCatalog()

        // Shared consonant phonetic skeleton across Devanagari and Latin spellings
        assertEquals("md", ProductMatcher.phoneticSkeleton("मैदा"))
        assertEquals("md", ProductMatcher.phoneticSkeleton("मेदा"))
        assertEquals("md", ProductMatcher.phoneticSkeleton("maida"))
        assertEquals("md", ProductMatcher.phoneticSkeleton("meda"))
        assertEquals("md", ProductMatcher.phoneticSkeleton("mayda"))
        assertEquals("skr", ProductMatcher.phoneticSkeleton("साखर"))
        assertEquals("skr", ProductMatcher.phoneticSkeleton("sakkar"))

        // End-to-end Master Catalogue resolution for Vidarbha terms
        for (maidaTerm in listOf("मेदा", "meda", "mayda")) {
            val m = ProductMatcher.matchMasterCatalog(maidaTerm, master)
            assertTrue("Expected ExactSingle for $maidaTerm", m is MasterCatalogMatchResult.ExactSingle)
            assertEquals("mc_maida_kg", (m as MasterCatalogMatchResult.ExactSingle).item.id)
        }

        val peanut = ProductMatcher.matchMasterCatalog("फल्लीदाणा", master)
        assertTrue(peanut is MasterCatalogMatchResult.ExactSingle)
        assertEquals("mc_shengdana_kg", (peanut as MasterCatalogMatchResult.ExactSingle).item.id)

        val sugar = ProductMatcher.matchMasterCatalog("sakkar", master)
        assertTrue(sugar is MasterCatalogMatchResult.ExactSingle)
        assertEquals("mc_sugar_kg", (sugar as MasterCatalogMatchResult.ExactSingle).item.id)
    }
}
