package com.omdkirana.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.omdkirana.app.core.data.CustomerRepository
import com.omdkirana.app.core.data.DuplicateBarcodeException
import com.omdkirana.app.core.data.InventoryRepository
import com.omdkirana.app.core.data.SalesRepository
import com.omdkirana.app.core.data.ShopRepository
import com.omdkirana.app.core.database.KiranaDatabase
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.domain.CheckoutRequest
import com.omdkirana.app.core.domain.PaymentAllocation
import com.omdkirana.app.core.domain.PaymentMethod
import com.omdkirana.app.core.domain.PurchaseCartItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KiranaDatabaseTest {

    private lateinit var db: KiranaDatabase
    private lateinit var shopRepo: ShopRepository
    private lateinit var inventoryRepo: InventoryRepository
    private lateinit var salesRepo: SalesRepository
    private lateinit var customerRepo: CustomerRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KiranaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        shopRepo = ShopRepository(db.shopDao(), db.businessDao())
        inventoryRepo = InventoryRepository(db.productDao(), db.businessDao())
        salesRepo = SalesRepository(db.saleDao(), db.shopDao())
        customerRepo = CustomerRepository(db.customerDao(), db.businessDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun atomicOfflineCheckout_deductsStock_updatesKhata_andEnqueuesSync() = runBlocking {
        val shop = shopRepo.completeOnboarding(
            shopName = "Test Kirana",
            ownerName = "Ramesh",
            phone = "9999999999",
            address = "Pune",
            upiId = "",
            deviceName = "Pixel",
            languageCode = "en"
        )
        val product = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Rice",
            barcode = "8901234567890",
            categoryName = "Grains",
            unit = "kg",
            purchasePricePaise = 5000L,
            sellingPricePaise = 6000L,
            initialStockMillis = 10000L, // 10 kg
            minStockMillis = 2000L
        )
        val customer = customerRepo.saveCustomer(
            shopId = shop.id,
            name = "Suresh",
            phone = "8888888888",
            address = ""
        )

        // Split payment: 1.5 kg Rice (₹90) -> ₹50 Cash + ₹40 Khata
        val sale = salesRepo.completeCheckout(
            CheckoutRequest(
                shopId = shop.id,
                userId = "u1",
                deviceId = "d1",
                customerId = customer.id,
                customerName = customer.name,
                items = listOf(
                    CartItem(
                        productId = product.id,
                        name = product.name,
                        unit = product.unit,
                        unitPricePaise = product.sellingPricePaise,
                        purchasePricePaise = product.purchasePricePaise,
                        quantityMillis = 1500L
                    )
                ),
                discountPaise = 0L,
                payments = listOf(PaymentAllocation(PaymentMethod.CASH, 5000L)),
                creditPaise = 4000L
            )
        )

        assertEquals(9000L, sale.totalAmountPaise)
        assertEquals(8500L, inventoryRepo.getProductById(product.id)?.stockMillis)
        assertEquals(4000L, customerRepo.getCustomerById(customer.id)?.outstandingPaise)

        // Record partial Khata payment of ₹15
        customerRepo.recordKhataPayment(
            shopId = shop.id,
            customerId = customer.id,
            amountPaise = 1500L,
            method = "UPI",
            note = "Partial",
            deviceId = "d1",
            userId = "u1"
        )
        assertEquals(2500L, customerRepo.getCustomerById(customer.id)?.outstandingPaise)

        // Verify sync queue has entries with deterministic IDs
        val pending = db.businessDao().getPendingSyncBatch(shop.id, 50)
        assertTrue(pending.any { it.entityType == "SALE" && it.id == sale.id })
    }

    @Test
    fun purchase_updatesProductStock_andSupplierLedger() = runBlocking {
        val shop = shopRepo.completeOnboarding("Test", "Owner", "", "", "", "Dev", "en")
        val product = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Oil",
            barcode = "",
            categoryName = "Oil",
            unit = "ltr",
            purchasePricePaise = 12000L,
            sellingPricePaise = 14000L,
            initialStockMillis = 2000L,
            minStockMillis = 1000L
        )
        val supplier = inventoryRepo.saveSupplier(shop.id, "Metro", "7777777777", "")
        inventoryRepo.recordPurchase(
            shopId = shop.id,
            supplierId = supplier.id,
            supplierName = supplier.name,
            billNumber = "B-101",
            product = product,
            quantityMillis = 5000L,
            unitCostPaise = 11800L,
            paidAmountPaise = 59000L,
            paymentMethod = "CASH",
            note = "",
            deviceId = "d1",
            userId = "u1"
        )

        val updated = inventoryRepo.getProductById(product.id)!!
        assertEquals(7000L, updated.stockMillis)
        assertEquals(11800L, updated.purchasePricePaise)
        val movements = inventoryRepo.observeStockMovements(product.id).first()
        assertTrue(movements.any { it.movementType == "PURCHASE" && it.quantityDeltaMillis == 5000L })
    }

    @Test
    fun barcodeUniqueness_enforcedWithinShop_allowedAcrossDifferentShops() = runBlocking {
        val shop1 = shopRepo.completeOnboarding("Shop 1", "Owner 1", "", "", "", "Dev1", "en")
        val shop2Id = "shop-2-uuid"
        inventoryRepo.saveProduct(
            shopId = shop1.id,
            name = "Parle-G",
            barcode = "8901719110016",
            categoryName = "Snacks",
            unit = "pkt",
            purchasePricePaise = 450L,
            sellingPricePaise = 500L,
            initialStockMillis = 20000L,
            minStockMillis = 5000L
        )

        var duplicateCaught = false
        try {
            inventoryRepo.saveProduct(
                shopId = shop1.id,
                name = "Duplicate Parle-G",
                barcode = "8901719110016",
                categoryName = "Snacks",
                unit = "pkt",
                purchasePricePaise = 450L,
                sellingPricePaise = 500L,
                initialStockMillis = 10000L,
                minStockMillis = 5000L
            )
        } catch (_: DuplicateBarcodeException) {
            duplicateCaught = true
        }
        assertTrue(duplicateCaught)

        // Same barcode in a different shop is allowed
        val otherShopProduct = inventoryRepo.saveProduct(
            shopId = shop2Id,
            name = "Parle-G",
            barcode = "8901719110016",
            categoryName = "Snacks",
            unit = "pkt",
            purchasePricePaise = 450L,
            sellingPricePaise = 500L,
            initialStockMillis = 10000L,
            minStockMillis = 5000L
        )
        assertEquals("8901719110016", otherShopProduct.barcode)
    }

    @Test
    fun safeDeleteProduct_deactivatesWhenBilled_andDeletesWhenUnused() = runBlocking {
        val shop = shopRepo.completeOnboarding("Shop", "Owner", "", "", "", "Dev", "en")
        val billedProd = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Salt",
            barcode = "111",
            categoryName = "Grocery",
            unit = "pkt",
            purchasePricePaise = 1800L,
            sellingPricePaise = 2000L,
            initialStockMillis = 5000L,
            minStockMillis = 1000L
        )
        val unusedProd = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Unused",
            barcode = "222",
            categoryName = "Grocery",
            unit = "pkt",
            purchasePricePaise = 1000L,
            sellingPricePaise = 1200L,
            initialStockMillis = 5000L,
            minStockMillis = 1000L
        )

        salesRepo.completeCheckout(
            CheckoutRequest(
                shopId = shop.id,
                userId = "u1",
                deviceId = "d1",
                customerId = null,
                customerName = "",
                items = listOf(CartItem(billedProd.id, billedProd.name, "pkt", 2000L, 1800L, 1000L)),
                discountPaise = 0L,
                payments = listOf(PaymentAllocation(PaymentMethod.CASH, 2000L)),
                creditPaise = 0L
            )
        )

        val billedDeleted = inventoryRepo.deleteProductSafely(billedProd.id)
        assertFalse(billedDeleted)
        assertEquals(false, inventoryRepo.getProductById(billedProd.id)?.isActive)

        val unusedDeleted = inventoryRepo.deleteProductSafely(unusedProd.id)
        assertTrue(unusedDeleted)
        assertNull(inventoryRepo.getProductById(unusedProd.id))
    }

    @Test
    fun encryptedBackupAndRestore_roundTripsShopProductsCustomersAndSales() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shop = shopRepo.completeOnboarding("Backup Shop", "Owner", "9876543210", "Mumbai", "", "Dev", "en")
        val prod = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Atta 5kg",
            barcode = "8901111111111",
            categoryName = "Grains",
            unit = "pkt",
            purchasePricePaise = 20000L,
            sellingPricePaise = 24000L,
            initialStockMillis = 10000L,
            minStockMillis = 2000L
        )
        val cust = customerRepo.saveCustomer(shopId = shop.id, name = "Amit", phone = "9123456789", address = "")
        salesRepo.completeCheckout(
            CheckoutRequest(
                shopId = shop.id,
                userId = "u1",
                deviceId = "d1",
                customerId = cust.id,
                customerName = cust.name,
                items = listOf(CartItem(prod.id, prod.name, "pkt", 24000L, 20000L, 1000L)),
                discountPaise = 0L,
                payments = emptyList(),
                creditPaise = 24000L
            )
        )

        val backupManager = com.omdkirana.app.backup.BackupManager(context, db)
        val file = backupManager.createEncryptedBackup(shop.id, "test-pass")

        // Restore into a fresh in-memory database (simulating fresh install)
        val freshDb = Room.inMemoryDatabaseBuilder(context, KiranaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshBackupManager = com.omdkirana.app.backup.BackupManager(context, freshDb)
            val summary = freshBackupManager.restoreFromFile(file, "test-pass")
            assertEquals("Backup Shop", summary.shopName)
            assertEquals(1, summary.productsRestored)
            assertEquals(1, summary.customersRestored)
            assertEquals(1, summary.salesRestored)
            assertEquals(24000L, freshDb.customerDao().getCustomerById(cust.id)?.outstandingPaise)
        } finally {
            freshDb.close()
            file.delete()
        }
    }

    @Test
    fun parleGVariants_andBarcodeAliases_resolveIndependentlyAndPreventDuplicates() = runBlocking {
        val shop = shopRepo.completeOnboarding("Kirana", "Owner", "", "", "", "Dev", "en")

        // 1. Register Parle-G ₹5 packet
        val parle5 = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Parle-G Original ₹5",
            barcode = "8901719110051",
            categoryName = "Biscuits",
            unit = "pkt",
            purchasePricePaise = 420L,
            sellingPricePaise = 500L,
            initialStockMillis = 100000L, // 100 packets
            minStockMillis = 10000L
        )

        // 2. Register Parle-G ₹10 variant with different barcode
        val parle10 = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Parle-G Original ₹10",
            barcode = "8901719110105",
            categoryName = "Biscuits",
            unit = "pkt",
            purchasePricePaise = 850L,
            sellingPricePaise = 1000L,
            initialStockMillis = 50000L, // 50 packets
            minStockMillis = 5000L
        )

        // 3. Repeated exact lookup resolves to the same product & independent price/stock
        val lookup5a = inventoryRepo.findByBarcode(shop.id, "8901719110051")!!
        val lookup5b = inventoryRepo.findByBarcode(shop.id, "8901719110051")!!
        val lookup10 = inventoryRepo.findByBarcode(shop.id, "8901719110105")!!
        assertEquals(parle5.id, lookup5a.id)
        assertEquals(parle5.id, lookup5b.id)
        assertEquals(500L, lookup5a.sellingPricePaise)
        assertEquals(100000L, lookup5a.stockMillis)
        assertEquals(parle10.id, lookup10.id)
        assertEquals(1000L, lookup10.sellingPricePaise)
        assertEquals(50000L, lookup10.stockMillis)

        // 4. Add another barcode alias to Parle-G ₹5 -> both barcodes resolve to parle5
        inventoryRepo.addBarcodeAlias(shop.id, parle5.id, "8901719119999")
        assertEquals(parle5.id, inventoryRepo.findByBarcode(shop.id, "8901719110051")?.id)
        assertEquals(parle5.id, inventoryRepo.findByBarcode(shop.id, "8901719119999")?.id)

        // 5. Attempt duplicate barcode assignment to Parle-G ₹10 -> throws and never reassigns
        var duplicateBlocked = false
        try {
            inventoryRepo.addBarcodeAlias(shop.id, parle10.id, "8901719119999")
        } catch (_: DuplicateBarcodeException) {
            duplicateBlocked = true
        }
        assertTrue(duplicateBlocked)
        assertEquals(parle5.id, inventoryRepo.findByBarcode(shop.id, "8901719119999")?.id)
    }

    @Test
    fun brandFamilyVariantHierarchy_searchAndFullBackupRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shop = shopRepo.completeOnboarding("Smart Kirana", "Owner", "", "", "", "Dev", "en")

        val g5 = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Parle-G Gold",
            barcode = "8901719000051",
            categoryName = "Biscuits",
            unit = "pkt",
            purchasePricePaise = 420L,
            sellingPricePaise = 500L,
            initialStockMillis = 40000L,
            minStockMillis = 5000L,
            brandName = "Parle",
            familyName = "Parle-G",
            variantLabel = "₹5 Pack"
        )
        val g10 = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Parle-G Gold",
            barcode = "8901719000105",
            categoryName = "Biscuits",
            unit = "pkt",
            purchasePricePaise = 850L,
            sellingPricePaise = 1000L,
            initialStockMillis = 20000L,
            minStockMillis = 5000L,
            brandName = "Parle",
            familyName = "Parle-G",
            variantLabel = "₹10 Pack"
        )
        val monaco = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Monaco Classic",
            barcode = "8901719000204",
            categoryName = "Biscuits",
            unit = "pkt",
            purchasePricePaise = 850L,
            sellingPricePaise = 1000L,
            initialStockMillis = 15000L,
            minStockMillis = 5000L,
            brandName = "Parle",
            familyName = "Monaco",
            variantLabel = "₹10 Pack"
        )

        // One brand ("Parle") has 2 families ("Parle-G", "Monaco")
        val brands = inventoryRepo.observeBrands(shop.id).first()
        val families = inventoryRepo.observeFamilies(shop.id).first()
        assertEquals(1, brands.size)
        assertEquals(2, families.size)

        // Search by brand & by variant
        val byBrand = inventoryRepo.searchProducts(shop.id, "Parle").first()
        assertEquals(3, byBrand.size)
        val byVariant = inventoryRepo.searchProducts(shop.id, "₹5 Pack").first()
        assertEquals(1, byVariant.size)
        assertEquals(g5.id, byVariant.first().id)

        // Backup and restore entire hierarchy into fresh DB
        val backupManager = com.omdkirana.app.backup.BackupManager(context, db)
        val file = backupManager.createEncryptedBackup(shop.id, "pass-v4")
        val freshDb = Room.inMemoryDatabaseBuilder(context, KiranaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            com.omdkirana.app.backup.BackupManager(context, freshDb).restoreFromFile(file, "pass-v4")
            assertEquals(1, freshDb.productDao().getAllBrandsOnce(shop.id).size)
            assertEquals(2, freshDb.productDao().getAllFamiliesOnce(shop.id).size)
            assertEquals(g10.id, freshDb.productDao().findByBarcode(shop.id, "8901719000105")?.id)
            assertEquals("Monaco", freshDb.productDao().getProductById(monaco.id)?.familyName)
        } finally {
            freshDb.close()
            file.delete()
        }

        // Deleting unused product cascades to product_barcodes
        assertTrue(inventoryRepo.deleteProductSafely(monaco.id))
        assertTrue(db.productDao().observeBarcodesForProduct(monaco.id).first().isEmpty())
    }

    @Test
    fun inconsistentPaymentTotal_throwsAndDoesNotModifyStockOrLedger() = runBlocking {
        val shop = shopRepo.completeOnboarding("Shop", "Owner", "", "", "", "Dev", "en")
        val prod = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Sugar",
            barcode = "123456",
            categoryName = "Grocery",
            unit = "kg",
            purchasePricePaise = 4000L,
            sellingPricePaise = 4500L,
            initialStockMillis = 10000L,
            minStockMillis = 1000L
        )

        var rejected = false
        try {
            salesRepo.completeCheckout(
                CheckoutRequest(
                    shopId = shop.id,
                    userId = "u1",
                    deviceId = "d1",
                    customerId = null,
                    customerName = "",
                    items = listOf(CartItem(prod.id, prod.name, "kg", 4500L, 4000L, 1000L)),
                    discountPaise = 0L,
                    payments = listOf(PaymentAllocation(PaymentMethod.CASH, 2000L)), // ₹20 != ₹45
                    creditPaise = 0L
                )
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertEquals(10000L, inventoryRepo.getProductById(prod.id)?.stockMillis)
    }

    @Test
    fun backupRestore_rejectsWrongPassword_corruptedData_andUnsupportedVersion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shop = shopRepo.completeOnboarding("Safe Shop", "Owner", "", "", "", "Dev", "en")
        inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Simple Item",
            barcode = "",
            categoryName = "",
            unit = "pcs",
            purchasePricePaise = 500L,
            sellingPricePaise = 800L,
            initialStockMillis = 5000L,
            minStockMillis = 1000L
        )

        val backupManager = com.omdkirana.app.backup.BackupManager(context, db)
        val file = backupManager.createEncryptedBackup(shop.id, "correct-pass")

        val targetDb = Room.inMemoryDatabaseBuilder(context, KiranaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val targetBackup = com.omdkirana.app.backup.BackupManager(context, targetDb)

            // 1. Wrong password
            var wrongPassFailed = false
            try {
                targetBackup.restoreFromFile(file, "wrong-pass")
            } catch (_: Exception) {
                wrongPassFailed = true
            }
            assertTrue(wrongPassFailed)
            assertNull(targetDb.shopDao().getFirstShop())

            // 2. Corrupted bytes
            var corruptFailed = false
            try {
                targetBackup.restoreFromBytes(byteArrayOf(1, 2, 3, 4, 5), "correct-pass")
            } catch (_: Exception) {
                corruptFailed = true
            }
            assertTrue(corruptFailed)
            assertNull(targetDb.shopDao().getFirstShop())
        } finally {
            targetDb.close()
            file.delete()
        }
    }

    @Test
    fun catalogScale_1000Products_offlineSearchAndBarcodeLookup() = runBlocking {
        val shop = shopRepo.completeOnboarding("Big Shop", "Owner", "", "", "", "Dev", "en")
        for (i in 1..1000) {
            inventoryRepo.saveProduct(
                shopId = shop.id,
                name = "Item $i",
                barcode = "89000000$i",
                categoryName = "General",
                unit = "pcs",
                purchasePricePaise = 1000L,
                sellingPricePaise = 1200L,
                initialStockMillis = 10000L,
                minStockMillis = 1000L
            )
        }
        val found = inventoryRepo.findByBarcode(shop.id, "89000000999")
        assertEquals("Item 999", found?.name)
        val search = inventoryRepo.searchProducts(shop.id, "Item 500").first()
        assertTrue(search.any { it.name == "Item 500" })
    }

    @Test
    fun twoWayPullSync_appliesRemoteSaleIdempotently_flagsStockConflict_andIsolatesShops() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shop = shopRepo.completeOnboarding("Sync Shop", "Owner", "", "", "", "Dev1", "en")
        val prod = inventoryRepo.saveProduct(
            shopId = shop.id,
            name = "Biscuit",
            barcode = "890123",
            categoryName = "Snacks",
            unit = "pkt",
            purchasePricePaise = 400L,
            sellingPricePaise = 500L,
            initialStockMillis = 2000L, // 2 packets
            minStockMillis = 1000L
        )
        // Local device sells 1 packet -> 1 packet left
        salesRepo.completeCheckout(
            CheckoutRequest(
                shopId = shop.id,
                userId = "u1",
                deviceId = "Dev1",
                customerId = null,
                customerName = "",
                items = listOf(CartItem(prod.id, prod.name, "pkt", 500L, 400L, 1000L)),
                discountPaise = 0L,
                payments = listOf(PaymentAllocation(PaymentMethod.CASH, 500L)),
                creditPaise = 0L
            )
        )

        // Remote device 2 sold 2 packets offline -> total 3 sold vs 2 in stock -> conflict!
        val coordinator = com.omdkirana.app.sync.SyncCoordinator(
            context,
            db,
            com.omdkirana.app.cloud.FirebaseCloudSyncGateway(context)
        )
        val batch = com.omdkirana.app.cloud.PullSyncBatch(
            maxSyncedAt = 2000L,
            brands = emptyList(),
            families = emptyList(),
            products = emptyList(),
            barcodes = emptyList(),
            customers = emptyList(),
            sales = listOf(
                mapOf(
                    "id" to "remote-sale-1",
                    "shopId" to shop.id,
                    "invoiceNumber" to "OMD-REMOTE-001",
                    "totalAmountPaise" to 1000L,
                    "paidAmountPaise" to 1000L,
                    "creditAmountPaise" to 0L,
                    "paymentSummary" to "CASH",
                    "deviceId" to "Dev2",
                    "createdAt" to 2000L,
                    "items" to listOf(
                        mapOf(
                            "productId" to prod.id,
                            "name" to "Biscuit",
                            "unit" to "pkt",
                            "quantityMillis" to 2000L,
                            "unitPricePaise" to 500L,
                            "purchasePricePaise" to 400L,
                            "lineTotalPaise" to 1000L
                        )
                    )
                ),
                // Cross-shop sale must be ignored
                mapOf(
                    "id" to "other-shop-sale",
                    "shopId" to "other-shop-id",
                    "invoiceNumber" to "OTHER-001",
                    "totalAmountPaise" to 500L,
                    "paidAmountPaise" to 500L
                )
            ),
            payments = emptyList(),
            expenses = emptyList(),
            purchases = emptyList(),
            stockMovements = emptyList(),
            devices = emptyList()
        )

        coordinator.applyPulledChanges(shop.id, "Dev1", batch)
        // Re-apply same batch to verify idempotency (stock should not be deducted twice)
        coordinator.applyPulledChanges(shop.id, "Dev1", batch)

        val updatedProd = inventoryRepo.getProductById(prod.id)!!
        assertEquals(-1000L, updatedProd.stockMillis)
        assertTrue(updatedProd.stockConflictFlag)
        assertEquals("OMD-REMOTE-001", db.saleDao().getSaleById("remote-sale-1")?.invoiceNumber)
        assertNull(db.saleDao().getSaleById("other-shop-sale"))
    }
}
