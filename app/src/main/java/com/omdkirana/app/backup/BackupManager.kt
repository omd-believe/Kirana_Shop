package com.omdkirana.app.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.database.KiranaDatabase
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.database.entity.BrandEntity
import com.omdkirana.app.core.database.entity.CategoryEntity
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.DailyClosingEntity
import com.omdkirana.app.core.database.entity.ExpenseEntity
import com.omdkirana.app.core.database.entity.HeldBillEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductBarcodeEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.ProductFamilyEntity
import com.omdkirana.app.core.database.entity.PurchaseEntity
import com.omdkirana.app.core.database.entity.PurchaseItemEntity
import com.omdkirana.app.core.database.entity.PurchaseListItemEntity
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.database.entity.SaleItemEntity
import com.omdkirana.app.core.database.entity.ShopEntity
import com.omdkirana.app.core.database.entity.StockMovementEntity
import com.omdkirana.app.core.database.entity.SupplierEntity
import com.omdkirana.app.core.database.entity.SupplierLedgerEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class RestoreSummary(
    val shopName: String,
    val productsRestored: Int,
    val customersRestored: Int,
    val salesRestored: Int
)

/**
 * Creates and restores AES-256-GCM encrypted backups using PBKDF2WithHmacSHA256.
 * Portable across devices and fresh installations when the same backup passphrase is provided.
 */
class BackupManager(
    private val context: Context,
    private val database: KiranaDatabase
) {
    companion object {
        private const val BACKUP_FORMAT_VERSION = 7
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val PBKDF2_ITERATIONS = 10000
    }

    suspend fun createEncryptedBackup(shopId: String, passphrase: String = "omd-kirana-default"): File =
        withContext(Dispatchers.IO) {
            val backupsDir = File(context.filesDir, "backups").apply { mkdirs() }
            val fileName = "omd_kirana_backup_${TimeUtils.dayKey()}.omdbak"
            val file = File(backupsDir, fileName)
            if (file.exists()) file.delete()

            val plainBytes = buildBackupJson(shopId).toString().toByteArray(Charsets.UTF_8)
            val encryptedBytes = encryptBytes(plainBytes, passphrase.ifBlank { "omd-kirana-default" })
            file.writeBytes(encryptedBytes)
            file
        }

    suspend fun restoreFromUri(uri: Uri, passphrase: String = "omd-kirana-default"): RestoreSummary =
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Unable to read backup file")
            restoreFromBytes(bytes, passphrase)
        }

    suspend fun restoreFromFile(file: File, passphrase: String = "omd-kirana-default"): RestoreSummary =
        withContext(Dispatchers.IO) {
            restoreFromBytes(file.readBytes(), passphrase)
        }

    suspend fun restoreFromBytes(encryptedBytes: ByteArray, passphrase: String): RestoreSummary {
        val plainBytes = decryptBytes(encryptedBytes, passphrase.ifBlank { "omd-kirana-default" })
        val root = JSONObject(String(plainBytes, Charsets.UTF_8))
        val version = root.optInt("version", 0)
        require(version in 1..BACKUP_FORMAT_VERSION) { "Unsupported backup version: $version" }

        val shopJson = root.getJSONObject("shop")
        val shop = ShopEntity(
            id = shopJson.getString("id"),
            name = shopJson.getString("name"),
            ownerName = shopJson.optString("ownerName", "Owner"),
            phone = shopJson.optString("phone", ""),
            address = shopJson.optString("address", ""),
            upiId = shopJson.optString("upiId", ""),
            invoicePrefix = shopJson.optString("invoicePrefix", "OMD"),
            invoiceFooter = shopJson.optString("invoiceFooter", ""),
            nextInvoiceSeq = shopJson.optLong("nextInvoiceSeq", 1L),
            createdAt = shopJson.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = shopJson.optLong("updatedAt", System.currentTimeMillis())
        )

        val brands = parseBrands(root.optJSONArray("brands") ?: JSONArray(), shop.id)
        val families = parseFamilies(root.optJSONArray("productFamilies") ?: JSONArray(), shop.id)
        val categories = parseCategories(root.optJSONArray("categories") ?: JSONArray(), shop.id)
        val products = parseProducts(root.optJSONArray("products") ?: JSONArray(), shop.id)
        val productBarcodes = parseProductBarcodes(root.optJSONArray("productBarcodes") ?: JSONArray(), shop.id)
        val productAliases = parseProductAliases(root.optJSONArray("productAliases") ?: JSONArray(), shop.id)
        val voiceCorrections = parseVoiceCorrections(root.optJSONArray("voiceCorrections") ?: JSONArray(), shop.id)
        val heldBills = parseHeldBills(root.optJSONArray("heldBills") ?: JSONArray(), shop.id)
        val purchaseList = parsePurchaseList(root.optJSONArray("purchaseList") ?: JSONArray(), shop.id)
        val customers = parseCustomers(root.optJSONArray("customers") ?: JSONArray(), shop.id)
        val suppliers = parseSuppliers(root.optJSONArray("suppliers") ?: JSONArray(), shop.id)
        val purchases = parsePurchases(root.optJSONArray("purchases") ?: JSONArray(), shop.id)
        val purchaseItems = parsePurchaseItems(root.optJSONArray("purchaseItems") ?: JSONArray(), shop.id)
        val stockMovements = parseStockMovements(root.optJSONArray("stockMovements") ?: JSONArray(), shop.id)
        val supplierLedgers = parseSupplierLedgers(root.optJSONArray("supplierLedger") ?: JSONArray(), shop.id)
        val sales = parseSales(root.optJSONArray("sales") ?: JSONArray(), shop.id)
        val saleItems = parseSaleItems(root.optJSONArray("saleItems") ?: JSONArray(), shop.id)
        val payments = parsePayments(root.optJSONArray("payments") ?: JSONArray(), shop.id)
        val ledgers = parseLedgers(root.optJSONArray("customerLedger") ?: JSONArray(), shop.id)
        val expenses = parseExpenses(root.optJSONArray("expenses") ?: JSONArray(), shop.id)
        val dailyClosings = parseDailyClosings(root.optJSONArray("dailyClosings") ?: JSONArray(), shop.id)

        database.withTransaction {
            database.shopDao().upsertShop(shop)
            val currentSettings = database.shopDao().getSettings() ?: AppSettingsEntity()
            database.shopDao().upsertSettings(
                currentSettings.copy(
                    shopId = shop.id,
                    onboardingCompleted = true,
                    lastBackupAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            brands.forEach { database.productDao().upsertBrand(it) }
            families.forEach { database.productDao().upsertFamily(it) }
            categories.forEach { database.productDao().upsertCategory(it) }
            products.forEach { database.productDao().upsertProduct(it) }
            productBarcodes.forEach { database.productDao().upsertProductBarcode(it) }
            productAliases.forEach { database.productDao().upsertProductAlias(it) }
            voiceCorrections.forEach { database.productDao().upsertVoiceCorrection(it) }
            heldBills.forEach { database.saleDao().upsertHeldBill(it) }
            purchaseList.forEach { database.productDao().upsertPurchaseListItem(it) }
            customers.forEach { database.customerDao().upsertCustomer(it) }
            suppliers.forEach { database.productDao().upsertSupplier(it) }
            purchases.forEach { database.productDao().insertPurchase(it) }
            if (purchaseItems.isNotEmpty()) database.productDao().insertPurchaseItems(purchaseItems)
            stockMovements.forEach { database.productDao().insertStockMovement(it) }
            supplierLedgers.forEach { database.productDao().insertSupplierLedger(it) }
            sales.forEach { database.saleDao().insertSale(it) }
            if (saleItems.isNotEmpty()) database.saleDao().insertSaleItems(saleItems)
            if (payments.isNotEmpty()) database.saleDao().insertPayments(payments)
            ledgers.forEach { database.customerDao().insertLedgerEntry(it) }
            expenses.forEach { database.businessDao().insertExpense(it) }
            dailyClosings.forEach { database.businessDao().upsertDailyClosing(it) }
        }

        return RestoreSummary(
            shopName = shop.name,
            productsRestored = products.size,
            customersRestored = customers.size,
            salesRestored = sales.size
        )
    }

    private suspend fun buildBackupJson(shopId: String): JSONObject {
        val shop = database.shopDao().getShop(shopId)
            ?: throw IllegalStateException("Shop not found for backup")
        val brands = database.productDao().getAllBrandsOnce(shopId)
        val families = database.productDao().getAllFamiliesOnce(shopId)
        val categories = database.productDao().observeCategories(shopId).first()
        val products = database.productDao().observeAllProductsIncludingInactive(shopId).first()
        val productBarcodes = database.productDao().getAllProductBarcodesOnce(shopId)
        val productAliases = database.productDao().getAllAliasesOnce(shopId)
        val voiceCorrections = database.productDao().getAllVoiceCorrectionsOnce(shopId)
        val heldBills = database.saleDao().getHeldBillsOnce(shopId)
        val purchaseList = database.productDao().getAllPurchaseListOnce(shopId)
        val customers = database.customerDao().observeCustomers(shopId).first()
        val suppliers = database.productDao().observeSuppliers(shopId).first()
        val purchases = database.productDao().observePurchases(shopId).first()
        val purchaseItems = database.productDao().getAllPurchaseItemsOnce(shopId)
        val stockMovements = database.productDao().getAllStockMovementsOnce(shopId)
        val supplierLedgers = database.productDao().getAllSupplierLedgersOnce(shopId)
        val sales = database.saleDao().observeRecentSales(shopId, limit = 10000).first()
        val expenses = database.businessDao().observeExpenses(shopId).first()
        val dailyClosings = database.businessDao().observeDailyClosings(shopId).first()

        val allSaleItems = mutableListOf<SaleItemEntity>()
        val allPayments = mutableListOf<PaymentEntity>()
        sales.forEach { s ->
            allSaleItems.addAll(database.saleDao().getSaleItems(s.id))
            allPayments.addAll(database.saleDao().getPaymentsForSale(s.id))
        }
        val allLedgers = mutableListOf<CustomerLedgerEntity>()
        customers.forEach { c ->
            allLedgers.addAll(database.customerDao().getLedgerOnce(c.id))
        }

        return JSONObject().apply {
            put("version", BACKUP_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("shop", JSONObject().apply {
                put("id", shop.id)
                put("name", shop.name)
                put("ownerName", shop.ownerName)
                put("phone", shop.phone)
                put("address", shop.address)
                put("upiId", shop.upiId)
                put("invoicePrefix", shop.invoicePrefix)
                put("invoiceFooter", shop.invoiceFooter)
                put("nextInvoiceSeq", shop.nextInvoiceSeq)
                put("createdAt", shop.createdAt)
                put("updatedAt", shop.updatedAt)
            })
            put("brands", JSONArray().apply {
                brands.forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("name", b.name)
                        put("createdAt", b.createdAt)
                    })
                }
            })
            put("productFamilies", JSONArray().apply {
                families.forEach { f ->
                    put(JSONObject().apply {
                        put("id", f.id)
                        put("brandId", f.brandId ?: JSONObject.NULL)
                        put("name", f.name)
                        put("createdAt", f.createdAt)
                    })
                }
            })
            put("categories", JSONArray().apply {
                categories.forEach { cat ->
                    put(JSONObject().apply {
                        put("id", cat.id)
                        put("name", cat.name)
                        put("sortOrder", cat.sortOrder)
                    })
                }
            })
            put("products", JSONArray().apply {
                products.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("brandId", p.brandId)
                        put("brandName", p.brandName)
                        put("familyId", p.familyId)
                        put("familyName", p.familyName)
                        put("variantLabel", p.variantLabel)
                        put("barcode", p.barcode)
                        put("categoryName", p.categoryName)
                        put("unit", p.unit)
                        put("purchasePricePaise", p.purchasePricePaise)
                        put("sellingPricePaise", p.sellingPricePaise)
                        put("stockMillis", p.stockMillis)
                        put("minStockMillis", p.minStockMillis)
                        put("description", p.description)
                        put("isActive", p.isActive)
                    })
                }
            })
            put("productBarcodes", JSONArray().apply {
                productBarcodes.forEach { pb ->
                    put(JSONObject().apply {
                        put("id", pb.id)
                        put("productId", pb.productId)
                        put("barcode", pb.barcode)
                        put("isPrimary", pb.isPrimary)
                        put("createdAt", pb.createdAt)
                    })
                }
            })
            put("productAliases", JSONArray().apply {
                productAliases.forEach { pa ->
                    put(JSONObject().apply {
                        put("id", pa.id)
                        put("productId", pa.productId)
                        put("aliasText", pa.aliasText)
                        put("normalizedAlias", pa.normalizedAlias)
                        put("languageTag", pa.languageTag)
                        put("createdAt", pa.createdAt)
                    })
                }
            })
            put("voiceCorrections", JSONArray().apply {
                voiceCorrections.forEach { vc ->
                    put(JSONObject().apply {
                        put("id", vc.id)
                        put("spokenPhrase", vc.spokenPhrase)
                        put("normalizedPhrase", vc.normalizedPhrase)
                        put("chosenProductId", vc.chosenProductId)
                        put("hitCount", vc.hitCount)
                        put("lastUsedAt", vc.lastUsedAt)
                    })
                }
            })
            put("heldBills", JSONArray().apply {
                heldBills.forEach { hb ->
                    put(JSONObject().apply {
                        put("id", hb.id)
                        put("label", hb.label)
                        put("customerId", hb.customerId ?: JSONObject.NULL)
                        put("customerName", hb.customerName)
                        put("discountPaise", hb.discountPaise)
                        put("itemsJson", hb.itemsJson)
                        put("createdAt", hb.createdAt)
                        put("updatedAt", hb.updatedAt)
                    })
                }
            })
            put("purchaseList", JSONArray().apply {
                purchaseList.forEach { pl ->
                    put(JSONObject().apply {
                        put("id", pl.id)
                        put("masterCatalogId", pl.masterCatalogId ?: JSONObject.NULL)
                        put("productName", pl.productName)
                        put("quantityMillis", pl.quantityMillis)
                        put("unit", pl.unit)
                        put("estimatedUnitPricePaise", pl.estimatedUnitPricePaise)
                        put("isChecked", pl.isChecked)
                        put("notes", pl.notes)
                        put("createdAt", pl.createdAt)
                    })
                }
            })
            put("customers", JSONArray().apply {
                customers.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("phone", c.phone)
                        put("address", c.address)
                        put("outstandingPaise", c.outstandingPaise)
                        put("totalPurchasesPaise", c.totalPurchasesPaise)
                        put("totalPaymentsPaise", c.totalPaymentsPaise)
                    })
                }
            })
            put("suppliers", JSONArray().apply {
                suppliers.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("phone", s.phone)
                        put("address", s.address)
                        put("outstandingPaise", s.outstandingPaise)
                    })
                }
            })
            put("sales", JSONArray().apply {
                sales.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("invoiceNumber", s.invoiceNumber)
                        put("customerId", s.customerId ?: JSONObject.NULL)
                        put("customerNameSnapshot", s.customerNameSnapshot)
                        put("subtotalPaise", s.subtotalPaise)
                        put("discountPaise", s.discountPaise)
                        put("totalAmountPaise", s.totalAmountPaise)
                        put("paidAmountPaise", s.paidAmountPaise)
                        put("creditAmountPaise", s.creditAmountPaise)
                        put("estimatedCostPaise", s.estimatedCostPaise)
                        put("hasCompleteCostData", s.hasCompleteCostData)
                        put("paymentSummary", s.paymentSummary)
                        put("createdAt", s.createdAt)
                    })
                }
            })
            put("saleItems", JSONArray().apply {
                allSaleItems.forEach { si ->
                    put(JSONObject().apply {
                        put("id", si.id)
                        put("saleId", si.saleId)
                        put("productId", si.productId)
                        put("productNameSnapshot", si.productNameSnapshot)
                        put("unitSnapshot", si.unitSnapshot)
                        put("quantityMillis", si.quantityMillis)
                        put("unitPricePaiseSnapshot", si.unitPricePaiseSnapshot)
                        put("purchasePricePaiseSnapshot", si.purchasePricePaiseSnapshot)
                        put("lineTotalPaise", si.lineTotalPaise)
                    })
                }
            })
            put("payments", JSONArray().apply {
                allPayments.forEach { pay ->
                    put(JSONObject().apply {
                        put("id", pay.id)
                        put("saleId", pay.saleId ?: JSONObject.NULL)
                        put("customerId", pay.customerId ?: JSONObject.NULL)
                        put("method", pay.method)
                        put("amountPaise", pay.amountPaise)
                        put("createdAt", pay.createdAt)
                    })
                }
            })
            put("customerLedger", JSONArray().apply {
                allLedgers.forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id)
                        put("customerId", l.customerId)
                        put("entryType", l.entryType)
                        put("amountPaise", l.amountPaise)
                        put("balanceAfterPaise", l.balanceAfterPaise)
                        put("referenceId", l.referenceId)
                        put("note", l.note)
                        put("createdAt", l.createdAt)
                    })
                }
            })
            put("expenses", JSONArray().apply {
                expenses.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id)
                        put("title", e.title)
                        put("category", e.category)
                        put("amountPaise", e.amountPaise)
                        put("paymentMethod", e.paymentMethod)
                        put("note", e.note)
                        put("incurredAt", e.incurredAt)
                    })
                }
            })
            put("purchases", JSONArray().apply {
                purchases.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id)
                        put("supplierId", p.supplierId)
                        put("supplierNameSnapshot", p.supplierNameSnapshot)
                        put("billNumber", p.billNumber)
                        put("totalAmountPaise", p.totalAmountPaise)
                        put("paidAmountPaise", p.paidAmountPaise)
                        put("paymentMethod", p.paymentMethod)
                        put("note", p.note)
                        put("purchasedAt", p.purchasedAt)
                    })
                }
            })
            put("purchaseItems", JSONArray().apply {
                purchaseItems.forEach { pi ->
                    put(JSONObject().apply {
                        put("id", pi.id)
                        put("purchaseId", pi.purchaseId)
                        put("productId", pi.productId)
                        put("productNameSnapshot", pi.productNameSnapshot)
                        put("unitSnapshot", pi.unitSnapshot)
                        put("quantityMillis", pi.quantityMillis)
                        put("unitCostPaise", pi.unitCostPaise)
                        put("totalCostPaise", pi.totalCostPaise)
                    })
                }
            })
            put("stockMovements", JSONArray().apply {
                stockMovements.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("productId", m.productId)
                        put("productNameSnapshot", m.productNameSnapshot)
                        put("movementType", m.movementType)
                        put("quantityDeltaMillis", m.quantityDeltaMillis)
                        put("balanceAfterMillis", m.balanceAfterMillis)
                        put("referenceId", m.referenceId)
                        put("note", m.note)
                        put("createdAt", m.createdAt)
                    })
                }
            })
            put("supplierLedger", JSONArray().apply {
                supplierLedgers.forEach { sl ->
                    put(JSONObject().apply {
                        put("id", sl.id)
                        put("supplierId", sl.supplierId)
                        put("entryType", sl.entryType)
                        put("amountPaise", sl.amountPaise)
                        put("balanceAfterPaise", sl.balanceAfterPaise)
                        put("referenceId", sl.referenceId)
                        put("note", sl.note)
                        put("createdAt", sl.createdAt)
                    })
                }
            })
            put("dailyClosings", JSONArray().apply {
                dailyClosings.forEach { dc ->
                    put(JSONObject().apply {
                        put("id", dc.id)
                        put("dayKey", dc.dayKey)
                        put("totalSalesPaise", dc.totalSalesPaise)
                        put("billCount", dc.billCount)
                        put("cashReceivedPaise", dc.cashReceivedPaise)
                        put("upiReceivedPaise", dc.upiReceivedPaise)
                        put("creditGivenPaise", dc.creditGivenPaise)
                        put("khataCollectedPaise", dc.khataCollectedPaise)
                        put("expensesPaise", dc.expensesPaise)
                        put("openingCashPaise", dc.openingCashPaise)
                        put("closingCashPaise", dc.closingCashPaise)
                        put("note", dc.note)
                        put("closedAt", dc.closedAt)
                    })
                }
            })
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun encryptBytes(plain: ByteArray, passphrase: String): ByteArray {
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).apply { rng.nextBytes(this) }
        val iv = ByteArray(IV_BYTES).apply { rng.nextBytes(this) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherText = cipher.doFinal(plain)
        return salt + iv + cipherText
    }

    private fun decryptBytes(blob: ByteArray, passphrase: String): ByteArray {
        require(blob.size > SALT_BYTES + IV_BYTES) { "Invalid backup file" }
        val salt = blob.copyOfRange(0, SALT_BYTES)
        val iv = blob.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val cipherText = blob.copyOfRange(SALT_BYTES + IV_BYTES, blob.size)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }

    private fun parseProducts(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                ProductEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    name = o.getString("name"),
                    brandId = o.optString("brandId", ""),
                    brandName = o.optString("brandName", ""),
                    familyId = o.optString("familyId", ""),
                    familyName = o.optString("familyName", ""),
                    variantLabel = o.optString("variantLabel", ""),
                    barcode = o.optString("barcode", ""),
                    categoryName = o.optString("categoryName", ""),
                    unit = o.optString("unit", "pcs"),
                    purchasePricePaise = o.optLong("purchasePricePaise", 0L),
                    sellingPricePaise = o.getLong("sellingPricePaise"),
                    stockMillis = o.optLong("stockMillis", 0L),
                    minStockMillis = o.optLong("minStockMillis", 5000L),
                    description = o.optString("description", ""),
                    isActive = o.optBoolean("isActive", true)
                )
            )
        }
    }

    private fun parseBrands(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                BrandEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    name = o.getString("name"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseFamilies(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val bId = if (o.isNull("brandId")) null else o.optString("brandId").ifBlank { null }
            add(
                ProductFamilyEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    brandId = bId,
                    name = o.getString("name"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseProductBarcodes(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                ProductBarcodeEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    productId = o.getString("productId"),
                    barcode = o.getString("barcode"),
                    isPrimary = o.optBoolean("isPrimary", false),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseProductAliases(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val aliasText = o.getString("aliasText")
            add(
                ProductAliasEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    productId = o.getString("productId"),
                    aliasText = aliasText,
                    normalizedAlias = o.optString(
                        "normalizedAlias",
                        com.omdkirana.app.core.catalog.ProductTextNormalizer.normalize(aliasText)
                    ),
                    languageTag = o.optString("languageTag", "mixed"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseVoiceCorrections(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val phrase = o.getString("spokenPhrase")
            add(
                VoiceCorrectionEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    spokenPhrase = phrase,
                    normalizedPhrase = o.optString(
                        "normalizedPhrase",
                        com.omdkirana.app.core.catalog.ProductTextNormalizer.normalize(phrase)
                    ),
                    chosenProductId = o.getString("chosenProductId"),
                    hitCount = o.optInt("hitCount", 1),
                    lastUsedAt = o.optLong("lastUsedAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseHeldBills(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val custId = if (o.isNull("customerId")) null else o.optString("customerId").ifBlank { null }
            add(
                HeldBillEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    label = o.optString("label", "Held Bill"),
                    customerId = custId,
                    customerName = o.optString("customerName", ""),
                    discountPaise = o.optLong("discountPaise", 0L),
                    itemsJson = o.getString("itemsJson"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parsePurchaseList(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val mcId = if (o.isNull("masterCatalogId")) null else o.optString("masterCatalogId").ifBlank { null }
            add(
                PurchaseListItemEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    masterCatalogId = mcId,
                    productName = o.getString("productName"),
                    quantityMillis = o.optLong("quantityMillis", 1000L),
                    unit = o.optString("unit", "pcs"),
                    estimatedUnitPricePaise = o.optLong("estimatedUnitPricePaise", 0L),
                    isChecked = o.optBoolean("isChecked", false),
                    notes = o.optString("notes", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseCustomers(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                CustomerEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    name = o.getString("name"),
                    phone = o.optString("phone", ""),
                    address = o.optString("address", ""),
                    outstandingPaise = o.optLong("outstandingPaise", 0L),
                    totalPurchasesPaise = o.optLong("totalPurchasesPaise", 0L),
                    totalPaymentsPaise = o.optLong("totalPaymentsPaise", 0L)
                )
            )
        }
    }

    private fun parseSuppliers(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                SupplierEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    name = o.getString("name"),
                    phone = o.optString("phone", ""),
                    address = o.optString("address", ""),
                    outstandingPaise = o.optLong("outstandingPaise", 0L)
                )
            )
        }
    }

    private fun parseSales(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val custId = if (o.isNull("customerId")) null else o.optString("customerId").ifBlank { null }
            add(
                SaleEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    invoiceNumber = o.getString("invoiceNumber"),
                    customerId = custId,
                    customerNameSnapshot = o.optString("customerNameSnapshot", ""),
                    subtotalPaise = o.getLong("subtotalPaise"),
                    discountPaise = o.optLong("discountPaise", 0L),
                    totalAmountPaise = o.getLong("totalAmountPaise"),
                    paidAmountPaise = o.getLong("paidAmountPaise"),
                    creditAmountPaise = o.optLong("creditAmountPaise", 0L),
                    estimatedCostPaise = o.optLong("estimatedCostPaise", 0L),
                    hasCompleteCostData = o.optBoolean("hasCompleteCostData", false),
                    paymentSummary = o.optString("paymentSummary", "CASH"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseSaleItems(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                SaleItemEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    saleId = o.getString("saleId"),
                    productId = o.getString("productId"),
                    productNameSnapshot = o.getString("productNameSnapshot"),
                    unitSnapshot = o.getString("unitSnapshot"),
                    quantityMillis = o.getLong("quantityMillis"),
                    unitPricePaiseSnapshot = o.getLong("unitPricePaiseSnapshot"),
                    purchasePricePaiseSnapshot = o.optLong("purchasePricePaiseSnapshot", 0L),
                    lineTotalPaise = o.getLong("lineTotalPaise")
                )
            )
        }
    }

    private fun parsePayments(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                PaymentEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    saleId = if (o.isNull("saleId")) null else o.optString("saleId").ifBlank { null },
                    customerId = if (o.isNull("customerId")) null else o.optString("customerId").ifBlank { null },
                    method = o.getString("method"),
                    amountPaise = o.getLong("amountPaise"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseLedgers(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                CustomerLedgerEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    customerId = o.getString("customerId"),
                    entryType = o.getString("entryType"),
                    amountPaise = o.getLong("amountPaise"),
                    balanceAfterPaise = o.getLong("balanceAfterPaise"),
                    referenceId = o.optString("referenceId", ""),
                    note = o.optString("note", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseExpenses(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                ExpenseEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    title = o.getString("title"),
                    category = o.optString("category", "General"),
                    amountPaise = o.getLong("amountPaise"),
                    paymentMethod = o.optString("paymentMethod", "CASH"),
                    note = o.optString("note", ""),
                    incurredAt = o.optLong("incurredAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseCategories(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                CategoryEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    name = o.getString("name"),
                    sortOrder = o.optInt("sortOrder", 0)
                )
            )
        }
    }

    private fun parsePurchases(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                PurchaseEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    supplierId = o.optString("supplierId", ""),
                    supplierNameSnapshot = o.optString("supplierNameSnapshot", ""),
                    billNumber = o.optString("billNumber", ""),
                    totalAmountPaise = o.getLong("totalAmountPaise"),
                    paidAmountPaise = o.getLong("paidAmountPaise"),
                    paymentMethod = o.optString("paymentMethod", "CASH"),
                    note = o.optString("note", ""),
                    purchasedAt = o.optLong("purchasedAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parsePurchaseItems(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                PurchaseItemEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    purchaseId = o.getString("purchaseId"),
                    productId = o.getString("productId"),
                    productNameSnapshot = o.getString("productNameSnapshot"),
                    unitSnapshot = o.getString("unitSnapshot"),
                    quantityMillis = o.getLong("quantityMillis"),
                    unitCostPaise = o.getLong("unitCostPaise"),
                    totalCostPaise = o.getLong("totalCostPaise")
                )
            )
        }
    }

    private fun parseStockMovements(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                StockMovementEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    productId = o.getString("productId"),
                    productNameSnapshot = o.getString("productNameSnapshot"),
                    movementType = o.getString("movementType"),
                    quantityDeltaMillis = o.getLong("quantityDeltaMillis"),
                    balanceAfterMillis = o.getLong("balanceAfterMillis"),
                    referenceId = o.optString("referenceId", ""),
                    note = o.optString("note", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseSupplierLedgers(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                SupplierLedgerEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    supplierId = o.getString("supplierId"),
                    entryType = o.getString("entryType"),
                    amountPaise = o.getLong("amountPaise"),
                    balanceAfterPaise = o.getLong("balanceAfterPaise"),
                    referenceId = o.optString("referenceId", ""),
                    note = o.optString("note", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            )
        }
    }

    private fun parseDailyClosings(arr: JSONArray, shopId: String) = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            add(
                DailyClosingEntity(
                    id = o.getString("id"),
                    shopId = shopId,
                    dayKey = o.getString("dayKey"),
                    totalSalesPaise = o.getLong("totalSalesPaise"),
                    billCount = o.optInt("billCount", 0),
                    cashReceivedPaise = o.getLong("cashReceivedPaise"),
                    upiReceivedPaise = o.getLong("upiReceivedPaise"),
                    creditGivenPaise = o.getLong("creditGivenPaise"),
                    khataCollectedPaise = o.getLong("khataCollectedPaise"),
                    expensesPaise = o.getLong("expensesPaise"),
                    openingCashPaise = o.optLong("openingCashPaise", 0L),
                    closingCashPaise = o.optLong("closingCashPaise", 0L),
                    note = o.optString("note", ""),
                    closedAt = o.optLong("closedAt", System.currentTimeMillis())
                )
            )
        }
    }
}
