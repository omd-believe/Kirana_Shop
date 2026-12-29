package com.omdkirana.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.data.DuplicateAliasException
import com.omdkirana.app.core.data.InventoryRepository
import com.omdkirana.app.core.database.KiranaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProductAliasMigrationTest {

    private lateinit var db: KiranaDatabase
    private lateinit var inventoryRepo: InventoryRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KiranaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        inventoryRepo = InventoryRepository(db.productDao(), db.businessDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun aliasCrudAndDuplicatePreventionPerShop() = runBlocking {
        val sugar = inventoryRepo.saveProduct(
            shopId = "shop-a",
            name = "Loose Sugar",
            barcode = "",
            categoryName = "Groceries",
            unit = ProductUnits.KG,
            purchasePricePaise = 4000L,
            sellingPricePaise = 4500L,
            initialStockMillis = 10000L,
            minStockMillis = 2000L
        )
        val jaggery = inventoryRepo.saveProduct(
            shopId = "shop-a",
            name = "Organic Jaggery",
            barcode = "",
            categoryName = "Groceries",
            unit = ProductUnits.KG,
            purchasePricePaise = 6000L,
            sellingPricePaise = 7000L,
            initialStockMillis = 5000L,
            minStockMillis = 1000L
        )

        val alias = inventoryRepo.addProductAlias("shop-a", sugar.id, "साखर", "mr")
        assertEquals("sakhar", alias.normalizedAlias)

        val fetched = inventoryRepo.observeAliasesForProduct(sugar.id).first()
        assertEquals(1, fetched.size)

        var duplicateBlocked = false
        try {
            inventoryRepo.addProductAlias("shop-a", jaggery.id, "sakhar", "en")
        } catch (_: DuplicateAliasException) {
            duplicateBlocked = true
        }
        assertTrue(duplicateBlocked)

        // Same alias is permitted in a different shop (shop isolation)
        val otherShopProduct = inventoryRepo.saveProduct(
            shopId = "shop-b",
            name = "Sugar",
            barcode = "",
            categoryName = "Groceries",
            unit = ProductUnits.KG,
            purchasePricePaise = 4000L,
            sellingPricePaise = 4500L,
            initialStockMillis = 5000L,
            minStockMillis = 1000L
        )
        val otherAlias = inventoryRepo.addProductAlias("shop-b", otherShopProduct.id, "साखर", "mr")
        assertEquals("sakhar", otherAlias.normalizedAlias)
    }
}
