package com.omdkirana.app

import com.omdkirana.app.core.catalog.MasterCatalogSeeder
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
}
