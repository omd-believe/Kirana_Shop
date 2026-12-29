package com.omdkirana.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.omdkirana.app.core.database.entity.BrandEntity
import com.omdkirana.app.core.database.entity.CategoryEntity
import com.omdkirana.app.core.database.entity.MasterCatalogEntity
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductBarcodeEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.ProductFamilyEntity
import com.omdkirana.app.core.database.entity.PurchaseEntity
import com.omdkirana.app.core.database.entity.PurchaseItemEntity
import com.omdkirana.app.core.database.entity.PurchaseListItemEntity
import com.omdkirana.app.core.database.entity.StockMovementEntity
import com.omdkirana.app.core.database.entity.SupplierEntity
import com.omdkirana.app.core.database.entity.SupplierLedgerEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProductDao {

    @Query("SELECT * FROM categories WHERE shopId = :shopId ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(shopId: String): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: CategoryEntity)

    // Brands & Product Families
    @Query("SELECT * FROM brands WHERE shopId = :shopId ORDER BY name ASC")
    fun observeBrands(shopId: String): Flow<List<BrandEntity>>

    @Query("SELECT * FROM brands WHERE shopId = :shopId")
    suspend fun getAllBrandsOnce(shopId: String): List<BrandEntity>

    @Query("SELECT * FROM brands WHERE shopId = :shopId AND LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getBrandByName(shopId: String, name: String): BrandEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBrand(brand: BrandEntity)

    @Query("SELECT * FROM product_families WHERE shopId = :shopId ORDER BY name ASC")
    fun observeFamilies(shopId: String): Flow<List<ProductFamilyEntity>>

    @Query("SELECT * FROM product_families WHERE shopId = :shopId")
    suspend fun getAllFamiliesOnce(shopId: String): List<ProductFamilyEntity>

    @Query("SELECT * FROM product_families WHERE shopId = :shopId AND LOWER(name) = LOWER(:name) AND COALESCE(brandId, '') = COALESCE(:brandId, '') LIMIT 1")
    suspend fun getFamilyByName(shopId: String, brandId: String?, name: String): ProductFamilyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFamily(family: ProductFamilyEntity)

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isActive = 1 ORDER BY name ASC")
    fun observeAllProducts(shopId: String): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE shopId = :shopId ORDER BY isActive DESC, name ASC")
    fun observeAllProductsIncludingInactive(shopId: String): Flow<List<ProductEntity>>

    @Query(
        """
        SELECT * FROM products 
        WHERE shopId = :shopId AND isActive = 1 
        AND (
            name LIKE '%' || :query || '%' 
            OR brandName LIKE '%' || :query || '%'
            OR familyName LIKE '%' || :query || '%'
            OR variantLabel LIKE '%' || :query || '%'
            OR barcode LIKE '%' || :query || '%' 
            OR categoryName LIKE '%' || :query || '%'
            OR EXISTS (
                SELECT 1 FROM product_barcodes pb 
                WHERE pb.productId = products.id AND pb.barcode LIKE '%' || :query || '%'
            )
            OR EXISTS (
                SELECT 1 FROM product_aliases pa
                WHERE pa.productId = products.id
                AND (pa.aliasText LIKE '%' || :query || '%' OR pa.normalizedAlias LIKE '%' || :query || '%')
            )
        )
        ORDER BY name ASC
        LIMIT :limit
        """
    )
    fun searchProducts(shopId: String, query: String, limit: Int = 100): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isActive = 1 AND stockMillis <= minStockMillis ORDER BY stockMillis ASC")
    fun observeLowStockProducts(shopId: String): Flow<List<ProductEntity>>

    @Query(
        """
        SELECT p.* FROM products p
        LEFT JOIN product_barcodes pb ON pb.productId = p.id
        WHERE p.shopId = :shopId AND p.isActive = 1
        AND (pb.barcode = :barcode OR p.barcode = :barcode)
        LIMIT 1
        """
    )
    suspend fun findByBarcode(shopId: String, barcode: String): ProductEntity?

    @Query(
        """
        SELECT p.* FROM products p
        LEFT JOIN product_barcodes pb ON pb.productId = p.id
        WHERE p.shopId = :shopId
        AND (pb.barcode = :barcode OR p.barcode = :barcode)
        LIMIT 1
        """
    )
    suspend fun findByBarcodeAnyStatus(shopId: String, barcode: String): ProductEntity?

    @Query("SELECT * FROM product_barcodes WHERE productId = :productId ORDER BY isPrimary DESC, createdAt ASC")
    fun observeBarcodesForProduct(productId: String): Flow<List<ProductBarcodeEntity>>

    @Query("SELECT * FROM product_barcodes WHERE shopId = :shopId")
    suspend fun getAllProductBarcodesOnce(shopId: String): List<ProductBarcodeEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProductBarcode(alias: ProductBarcodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProductBarcode(alias: ProductBarcodeEntity)

    @Query("DELETE FROM product_barcodes WHERE productId = :productId AND isPrimary = 1")
    suspend fun deletePrimaryBarcodeForProduct(productId: String)

    @Query("DELETE FROM product_barcodes WHERE id = :barcodeId AND isPrimary = 0")
    suspend fun deleteNonPrimaryBarcode(barcodeId: String)

    // Product Aliases (Hindi/Marathi/English/Mixed-language search & voice matching)
    @Query("SELECT * FROM product_aliases WHERE productId = :productId ORDER BY createdAt ASC")
    fun observeAliasesForProduct(productId: String): Flow<List<ProductAliasEntity>>

    @Query("SELECT * FROM product_aliases WHERE shopId = :shopId ORDER BY createdAt ASC")
    fun observeAllAliases(shopId: String): Flow<List<ProductAliasEntity>>

    @Query("SELECT * FROM product_aliases WHERE shopId = :shopId")
    suspend fun getAllAliasesOnce(shopId: String): List<ProductAliasEntity>

    @Query("SELECT * FROM product_aliases WHERE shopId = :shopId AND normalizedAlias = :normalizedAlias LIMIT 1")
    suspend fun findAliasByNormalized(shopId: String, normalizedAlias: String): ProductAliasEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProductAlias(alias: ProductAliasEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProductAlias(alias: ProductAliasEntity)

    @Query("DELETE FROM product_aliases WHERE id = :aliasId")
    suspend fun deleteProductAlias(aliasId: String)

    // Shop-Adaptive Confirmed Voice Corrections
    @Query("SELECT * FROM voice_corrections WHERE shopId = :shopId ORDER BY hitCount DESC, lastUsedAt DESC")
    suspend fun getAllVoiceCorrectionsOnce(shopId: String): List<VoiceCorrectionEntity>

    @Query("SELECT * FROM voice_corrections WHERE shopId = :shopId AND normalizedPhrase = :normalizedPhrase LIMIT 1")
    suspend fun findVoiceCorrection(shopId: String, normalizedPhrase: String): VoiceCorrectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVoiceCorrection(correction: VoiceCorrectionEntity)

    @Query("DELETE FROM voice_corrections WHERE id = :correctionId")
    suspend fun deleteVoiceCorrection(correctionId: String)

    // Maharashtra Master Catalogue & Purchase / Restock List
    @Query("SELECT * FROM master_catalog ORDER BY category ASC, canonicalName ASC")
    fun observeMasterCatalog(): Flow<List<MasterCatalogEntity>>

    @Query("SELECT * FROM master_catalog")
    suspend fun getMasterCatalogOnce(): List<MasterCatalogEntity>

    @Query("SELECT COUNT(*) FROM master_catalog")
    suspend fun countMasterCatalog(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMasterCatalog(items: List<MasterCatalogEntity>)

    @Query("SELECT * FROM purchase_list WHERE shopId = :shopId ORDER BY isChecked ASC, createdAt DESC")
    fun observePurchaseList(shopId: String): Flow<List<PurchaseListItemEntity>>

    @Query("SELECT * FROM purchase_list WHERE shopId = :shopId ORDER BY createdAt DESC")
    suspend fun getAllPurchaseListOnce(shopId: String): List<PurchaseListItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPurchaseListItem(item: PurchaseListItemEntity)

    @Query("UPDATE purchase_list SET isChecked = :checked WHERE id = :itemId")
    suspend fun setPurchaseListItemChecked(itemId: String, checked: Boolean)

    @Query("DELETE FROM purchase_list WHERE id = :itemId")
    suspend fun deletePurchaseListItem(itemId: String)

    @Query("DELETE FROM purchase_list WHERE shopId = :shopId AND isChecked = 1")
    suspend fun clearCheckedPurchaseListItems(shopId: String)

    @Query("UPDATE products SET isActive = :active, updatedAt = :now WHERE id = :productId")
    suspend fun setProductActive(productId: String, active: Boolean, now: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM sale_items WHERE productId = :productId")
    suspend fun countSaleItemsForProduct(productId: String): Int

    @Query("DELETE FROM stock_movements WHERE productId = :productId")
    suspend fun deleteStockMovementsForProduct(productId: String)

    @Query("DELETE FROM products WHERE id = :productId")
    suspend fun deleteProductById(productId: String)

    @Query("SELECT * FROM products WHERE id = :productId LIMIT 1")
    suspend fun getProductById(productId: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id = :productId LIMIT 1")
    fun observeProductById(productId: String): Flow<ProductEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(product: ProductEntity)

    @Query("UPDATE products SET stockMillis = :newStockMillis, updatedAt = :now WHERE id = :productId")
    suspend fun updateStock(productId: String, newStockMillis: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE products SET stockConflictFlag = :flagged, updatedAt = :now WHERE id = :productId")
    suspend fun setStockConflictFlag(productId: String, flagged: Boolean, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM stock_movements WHERE productId = :productId ORDER BY createdAt DESC LIMIT 100")
    fun observeStockMovementsForProduct(productId: String): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE shopId = :shopId ORDER BY createdAt DESC")
    suspend fun getAllStockMovementsOnce(shopId: String): List<StockMovementEntity>

    @Query("SELECT * FROM purchase_items WHERE shopId = :shopId")
    suspend fun getAllPurchaseItemsOnce(shopId: String): List<PurchaseItemEntity>

    @Query("SELECT * FROM supplier_ledger WHERE shopId = :shopId ORDER BY createdAt DESC")
    suspend fun getAllSupplierLedgersOnce(shopId: String): List<SupplierLedgerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStockMovement(movement: StockMovementEntity)

    @Transaction
    suspend fun adjustStockWithMovement(
        productId: String,
        newStockMillis: Long,
        movement: StockMovementEntity,
        now: Long = System.currentTimeMillis()
    ) {
        updateStock(productId, newStockMillis, now)
        insertStockMovement(movement)
    }

    // Suppliers & Purchases
    @Query("SELECT * FROM suppliers WHERE shopId = :shopId AND isActive = 1 ORDER BY name ASC")
    fun observeSuppliers(shopId: String): Flow<List<SupplierEntity>>

    @Query("SELECT * FROM suppliers WHERE id = :supplierId LIMIT 1")
    suspend fun getSupplierById(supplierId: String): SupplierEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplier(supplier: SupplierEntity)

    @Query("SELECT * FROM purchases WHERE shopId = :shopId ORDER BY purchasedAt DESC LIMIT 100")
    fun observePurchases(shopId: String): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE id = :purchaseId LIMIT 1")
    suspend fun getPurchaseById(purchaseId: String): PurchaseEntity?

    @Query("SELECT * FROM stock_movements WHERE id = :movementId LIMIT 1")
    suspend fun getStockMovementById(movementId: String): StockMovementEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPurchase(purchase: PurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPurchaseItems(items: List<PurchaseItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSupplierLedger(entry: SupplierLedgerEntity)

    @Query("UPDATE suppliers SET outstandingPaise = outstandingPaise - :paidPaise, updatedAt = :now WHERE id = :supplierId")
    suspend fun applyPaymentToSupplier(supplierId: String, paidPaise: Long, now: Long)

    @Transaction
    suspend fun executeAtomicPurchase(
        purchase: PurchaseEntity,
        items: List<PurchaseItemEntity>,
        movements: List<StockMovementEntity>,
        supplierLedger: SupplierLedgerEntity?,
        supplierCreditDeltaPaise: Long
    ) {
        val now = purchase.purchasedAt
        insertPurchase(purchase)
        insertPurchaseItems(items)
        items.forEach { item ->
            val current = getProductById(item.productId)
            if (current != null) {
                upsertProduct(
                    current.copy(
                        purchasePricePaise = item.unitCostPaise,
                        stockMillis = current.stockMillis + item.quantityMillis,
                        updatedAt = now
                    )
                )
            }
        }
        movements.forEach { insertStockMovement(it) }
        if (purchase.supplierId.isNotBlank() && supplierLedger != null) {
            val supplier = getSupplierById(purchase.supplierId)
            if (supplier != null) {
                upsertSupplier(
                    supplier.copy(
                        outstandingPaise = supplier.outstandingPaise + supplierCreditDeltaPaise,
                        updatedAt = now
                    )
                )
                insertSupplierLedger(supplierLedger)
            }
        }
    }

    @Transaction
    suspend fun recordSupplierPayment(
        supplierId: String,
        paidPaise: Long,
        ledgerEntry: SupplierLedgerEntity
    ) {
        applyPaymentToSupplier(supplierId, paidPaise, ledgerEntry.createdAt)
        insertSupplierLedger(ledgerEntry)
    }
}
