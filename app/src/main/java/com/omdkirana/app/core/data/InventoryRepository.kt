package com.omdkirana.app.core.data

import android.content.Context
import com.omdkirana.app.core.catalog.MasterCatalogSeeder
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.catalog.ProductTextNormalizer
import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.database.dao.BusinessDao
import com.omdkirana.app.core.database.dao.ProductDao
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
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import com.omdkirana.app.core.domain.PurchaseCartItem
import com.omdkirana.app.core.domain.StockMovementType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONObject

class DuplicateBarcodeException(val barcode: String, val existingProductName: String) :
    IllegalArgumentException("Barcode $barcode already assigned to $existingProductName")

class DuplicateAliasException(val aliasText: String, val existingProductName: String) :
    IllegalArgumentException("Alias \"$aliasText\" is already assigned to $existingProductName")

class InventoryRepository(
    private val productDao: ProductDao,
    private val businessDao: BusinessDao
) {
    fun observeAllProducts(shopId: String): Flow<List<ProductEntity>> = productDao.observeAllProducts(shopId)

    fun observeAllProductsIncludingInactive(shopId: String): Flow<List<ProductEntity>> =
        productDao.observeAllProductsIncludingInactive(shopId)

    fun searchProducts(shopId: String, query: String): Flow<List<ProductEntity>> {
        return if (query.isBlank()) {
            productDao.observeAllProducts(shopId)
        } else {
            kotlinx.coroutines.flow.combine(
                productDao.observeAllProducts(shopId),
                productDao.observeAllAliases(shopId)
            ) { allProducts, allAliases ->
                ProductMatcher.filterAndRank(query, allProducts, allAliases)
            }
        }
    }

    fun observeLowStockProducts(shopId: String): Flow<List<ProductEntity>> = productDao.observeLowStockProducts(shopId)

    fun observeCategories(shopId: String): Flow<List<CategoryEntity>> = productDao.observeCategories(shopId)

    fun observeBrands(shopId: String): Flow<List<BrandEntity>> = productDao.observeBrands(shopId)

    fun observeFamilies(shopId: String): Flow<List<ProductFamilyEntity>> = productDao.observeFamilies(shopId)

    suspend fun getOrCreateBrand(shopId: String, name: String): BrandEntity {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Brand name cannot be empty" }
        return productDao.getBrandByName(shopId, clean) ?: BrandEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            name = clean
        ).also { brand ->
            productDao.upsertBrand(brand)
            enqueueBrandSync(brand)
        }
    }

    suspend fun getOrCreateFamily(shopId: String, brandId: String?, name: String): ProductFamilyEntity {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Family name cannot be empty" }
        return productDao.getFamilyByName(shopId, brandId, clean) ?: ProductFamilyEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            brandId = brandId,
            name = clean
        ).also { family ->
            productDao.upsertFamily(family)
            enqueueFamilySync(family)
        }
    }

    fun observeProductById(productId: String): Flow<ProductEntity?> = productDao.observeProductById(productId)

    fun observeStockMovements(productId: String): Flow<List<StockMovementEntity>> =
        productDao.observeStockMovementsForProduct(productId)

    fun observeBarcodesForProduct(productId: String): Flow<List<ProductBarcodeEntity>> =
        productDao.observeBarcodesForProduct(productId)

    fun observeAliasesForProduct(productId: String): Flow<List<ProductAliasEntity>> =
        productDao.observeAliasesForProduct(productId)

    fun observeAllAliases(shopId: String): Flow<List<ProductAliasEntity>> =
        productDao.observeAllAliases(shopId)

    suspend fun getAllAliasesOnce(shopId: String): List<ProductAliasEntity> =
        productDao.getAllAliasesOnce(shopId)

    suspend fun getAllActiveProductsOnce(shopId: String): List<ProductEntity> =
        productDao.observeAllProducts(shopId).firstOrNull() ?: emptyList()

    suspend fun addProductAlias(
        shopId: String,
        productId: String,
        aliasText: String,
        languageTag: String = "mixed"
    ): ProductAliasEntity {
        val clean = aliasText.trim()
        val normalized = ProductTextNormalizer.normalize(clean)
        require(clean.isNotEmpty() && normalized.isNotEmpty()) { "Enter a valid product alias" }

        val existing = productDao.findAliasByNormalized(shopId, normalized)
        if (existing != null) {
            val ownerName = productDao.getProductById(existing.productId)?.name ?: "another product"
            throw DuplicateAliasException(clean, ownerName)
        }
        val alias = ProductAliasEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            productId = productId,
            aliasText = clean,
            normalizedAlias = normalized,
            languageTag = languageTag
        )
        productDao.insertProductAlias(alias)
        return alias
    }

    suspend fun updateProductAlias(
        shopId: String,
        aliasId: String,
        productId: String,
        newAliasText: String,
        languageTag: String = "mixed"
    ): ProductAliasEntity {
        val clean = newAliasText.trim()
        val normalized = ProductTextNormalizer.normalize(clean)
        require(clean.isNotEmpty() && normalized.isNotEmpty()) { "Enter a valid product alias" }

        val existing = productDao.findAliasByNormalized(shopId, normalized)
        if (existing != null && existing.id != aliasId) {
            val ownerName = productDao.getProductById(existing.productId)?.name ?: "another product"
            throw DuplicateAliasException(clean, ownerName)
        }
        val updated = ProductAliasEntity(
            id = aliasId,
            shopId = shopId,
            productId = productId,
            aliasText = clean,
            normalizedAlias = normalized,
            languageTag = languageTag
        )
        productDao.upsertProductAlias(updated)
        return updated
    }

    suspend fun deleteProductAlias(aliasId: String) {
        productDao.deleteProductAlias(aliasId)
    }

    suspend fun getAllVoiceCorrectionsOnce(shopId: String): List<VoiceCorrectionEntity> =
        productDao.getAllVoiceCorrectionsOnce(shopId)

    // Master Catalogue & Purchase / Restock List
    fun observeMasterCatalog(): Flow<List<MasterCatalogEntity>> = productDao.observeMasterCatalog()

    suspend fun getMasterCatalogOnce(context: Context? = null): List<MasterCatalogEntity> {
        if (context != null && productDao.countMasterCatalog() == 0) {
            val seed = MasterCatalogSeeder.loadFromAssets(context)
            if (seed.isNotEmpty()) productDao.insertMasterCatalog(seed)
        }
        return productDao.getMasterCatalogOnce()
    }

    suspend fun ensureMasterCatalogSeeded(context: Context) {
        if (productDao.countMasterCatalog() == 0) {
            val seed = MasterCatalogSeeder.loadFromAssets(context)
            if (seed.isNotEmpty()) productDao.insertMasterCatalog(seed)
        }
    }

    fun observePurchaseList(shopId: String): Flow<List<PurchaseListItemEntity>> =
        productDao.observePurchaseList(shopId)

    suspend fun addToPurchaseList(
        shopId: String,
        productName: String,
        quantityMillis: Long = 1000L,
        unit: String = "pcs",
        estimatedUnitPricePaise: Long = 0L,
        masterCatalogId: String? = null,
        notes: String = ""
    ) {
        productDao.upsertPurchaseListItem(
            PurchaseListItemEntity(
                id = IdGenerator.newUuid(),
                shopId = shopId,
                masterCatalogId = masterCatalogId,
                productName = productName.trim(),
                quantityMillis = quantityMillis,
                unit = unit,
                estimatedUnitPricePaise = estimatedUnitPricePaise,
                notes = notes
            )
        )
    }

    suspend fun togglePurchaseListItem(itemId: String, checked: Boolean) =
        productDao.setPurchaseListItemChecked(itemId, checked)

    suspend fun deletePurchaseListItem(itemId: String) =
        productDao.deletePurchaseListItem(itemId)

    suspend fun clearCheckedPurchaseListItems(shopId: String) =
        productDao.clearCheckedPurchaseListItems(shopId)

    suspend fun addMasterItemToShopStock(
        shopId: String,
        item: MasterCatalogEntity,
        openingStockMillis: Long = 0L
    ): ProductEntity {
        val saved = saveProduct(
            shopId = shopId,
            name = item.canonicalName,
            barcode = "",
            categoryName = item.category,
            unit = item.defaultUnit,
            purchasePricePaise = 0L,
            sellingPricePaise = item.defaultPricePaise,
            initialStockMillis = openingStockMillis,
            minStockMillis = 5000L,
            brandName = item.brandName,
            variantLabel = item.variantLabel
        )
        item.aliasesCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(8).forEach { alias ->
            runCatching { addProductAlias(shopId, saved.id, alias) }
        }
        return saved
    }

    /**
     * Records a shop-isolated confirmed voice correction ONLY after explicit shopkeeper confirmation.
     * Never alters original product names or leaks across shops.
     */
    suspend fun recordConfirmedVoiceCorrection(
        shopId: String,
        spokenPhrase: String,
        chosenProductId: String
    ) {
        val clean = spokenPhrase.trim()
        val norm = ProductTextNormalizer.normalize(clean)
        if (clean.isEmpty() || norm.isEmpty()) return
        val existing = productDao.findVoiceCorrection(shopId, norm)
        val now = System.currentTimeMillis()
        val updated = if (existing != null && existing.chosenProductId == chosenProductId) {
            existing.copy(hitCount = existing.hitCount + 1, lastUsedAt = now)
        } else {
            VoiceCorrectionEntity(
                id = existing?.id ?: IdGenerator.newUuid(),
                shopId = shopId,
                spokenPhrase = clean,
                normalizedPhrase = norm,
                chosenProductId = chosenProductId,
                hitCount = 1,
                lastUsedAt = now
            )
        }
        productDao.upsertVoiceCorrection(updated)
    }

    suspend fun findByBarcode(shopId: String, barcode: String): ProductEntity? {
        val clean = barcode.trim()
        if (clean.isEmpty()) return null
        return productDao.findByBarcode(shopId, clean)
    }

    suspend fun findByBarcodeAnyStatus(shopId: String, barcode: String): ProductEntity? {
        val clean = barcode.trim()
        if (clean.isEmpty()) return null
        return productDao.findByBarcodeAnyStatus(shopId, clean)
    }

    suspend fun addBarcodeAlias(shopId: String, productId: String, barcode: String): ProductBarcodeEntity {
        val clean = barcode.trim()
        require(clean.isNotEmpty() && !clean.any { it.isWhitespace() }) { "Enter a valid barcode" }
        val existing = productDao.findByBarcodeAnyStatus(shopId, clean)
        if (existing != null) {
            throw DuplicateBarcodeException(clean, existing.name)
        }
        val alias = ProductBarcodeEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            productId = productId,
            barcode = clean,
            isPrimary = false
        )
        productDao.insertProductBarcode(alias)
        enqueueBarcodeSync(alias)
        productDao.getProductById(productId)?.let { enqueueProductSync(it) }
        return alias
    }

    suspend fun removeBarcodeAlias(barcodeId: String) {
        productDao.deleteNonPrimaryBarcode(barcodeId)
    }

    suspend fun getProductById(productId: String): ProductEntity? = productDao.getProductById(productId)

    suspend fun saveProduct(
        shopId: String,
        existingId: String? = null,
        name: String,
        barcode: String,
        categoryName: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        initialStockMillis: Long,
        minStockMillis: Long,
        supplierId: String = "",
        brandName: String = "",
        familyName: String = "",
        variantLabel: String = "",
        description: String = "",
        expiryDateMillis: Long? = null,
        imageUri: String = "",
        isActive: Boolean = true,
        deviceId: String = "",
        userId: String = ""
    ): ProductEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Product name is required" }
        require(sellingPricePaise >= 0L && purchasePricePaise >= 0L) { "Prices cannot be negative" }

        val cleanBarcode = barcode.trim()
        if (cleanBarcode.isNotEmpty()) {
            val existingWithBarcode = productDao.findByBarcodeAnyStatus(shopId, cleanBarcode)
            if (existingWithBarcode != null && existingWithBarcode.id != existingId) {
                throw DuplicateBarcodeException(cleanBarcode, existingWithBarcode.name)
            }
        }

        val now = System.currentTimeMillis()
        val isNew = existingId == null
        val existing = existingId?.let { productDao.getProductById(it) }
        val productId = existingId ?: IdGenerator.newUuid()

        val cleanBrand = brandName.trim()
        val brandEntity = if (cleanBrand.isNotEmpty()) getOrCreateBrand(shopId, cleanBrand) else null
        val cleanFamily = familyName.trim()
        val familyEntity = if (cleanFamily.isNotEmpty()) {
            getOrCreateFamily(shopId, brandEntity?.id, cleanFamily)
        } else null

        val product = ProductEntity(
            id = productId,
            shopId = shopId,
            name = cleanName,
            brandId = brandEntity?.id.orEmpty(),
            brandName = brandEntity?.name.orEmpty(),
            familyId = familyEntity?.id.orEmpty(),
            familyName = familyEntity?.name.orEmpty(),
            variantLabel = variantLabel.trim(),
            barcode = cleanBarcode,
            categoryName = categoryName.trim(),
            unit = unit.trim().ifBlank { "pcs" },
            purchasePricePaise = purchasePricePaise,
            sellingPricePaise = sellingPricePaise,
            stockMillis = existing?.stockMillis ?: initialStockMillis,
            minStockMillis = minStockMillis,
            supplierId = supplierId,
            description = description.trim(),
            expiryDateMillis = expiryDateMillis,
            imageUri = imageUri.trim(),
            isActive = isActive,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        productDao.upsertProduct(product)
        productDao.deletePrimaryBarcodeForProduct(productId)
        if (cleanBarcode.isNotEmpty()) {
            val primaryAlias = ProductBarcodeEntity(
                id = "pb_$productId",
                shopId = shopId,
                productId = productId,
                barcode = cleanBarcode,
                isPrimary = true,
                createdAt = now
            )
            productDao.upsertProductBarcode(primaryAlias)
            enqueueBarcodeSync(primaryAlias)
        }

        if (isNew && initialStockMillis != 0L) {
            productDao.insertStockMovement(
                StockMovementEntity(
                    id = IdGenerator.newUuid(),
                    shopId = shopId,
                    productId = productId,
                    productNameSnapshot = product.name,
                    movementType = StockMovementType.ADD.key,
                    quantityDeltaMillis = initialStockMillis,
                    balanceAfterMillis = initialStockMillis,
                    note = "Opening stock",
                    deviceId = deviceId,
                    userId = userId,
                    createdAt = now
                )
            )
        }

        enqueueProductSync(product)
        return product
    }

    suspend fun setProductActive(productId: String, active: Boolean) {
        val now = System.currentTimeMillis()
        productDao.setProductActive(productId, active, now)
        productDao.getProductById(productId)?.let { enqueueProductSync(it) }
    }

    /**
     * Safely deletes a product only if it has never been billed.
     * If historical bills reference it, deactivates it instead so financial records remain intact.
     * Returns true if hard-deleted, false if deactivated.
     */
    suspend fun deleteProductSafely(productId: String): Boolean {
        val saleCount = productDao.countSaleItemsForProduct(productId)
        return if (saleCount == 0) {
            productDao.deleteStockMovementsForProduct(productId)
            productDao.deleteProductById(productId)
            true
        } else {
            setProductActive(productId, false)
            false
        }
    }

    suspend fun adjustStock(
        productId: String,
        movementType: StockMovementType,
        quantityMillis: Long,
        note: String,
        deviceId: String,
        userId: String
    ) {
        val product = productDao.getProductById(productId) ?: return
        val now = System.currentTimeMillis()
        val delta = when (movementType) {
            StockMovementType.ADD, StockMovementType.PURCHASE -> kotlin.math.abs(quantityMillis)
            StockMovementType.REDUCE, StockMovementType.DAMAGED, StockMovementType.EXPIRED, StockMovementType.SALE ->
                -kotlin.math.abs(quantityMillis)
            StockMovementType.CORRECTION -> quantityMillis - product.stockMillis
        }
        val newStock = if (movementType == StockMovementType.CORRECTION) {
            quantityMillis
        } else {
            product.stockMillis + delta
        }

        val movement = StockMovementEntity(
            id = IdGenerator.newUuid(),
            shopId = product.shopId,
            productId = product.id,
            productNameSnapshot = product.name,
            movementType = movementType.key,
            quantityDeltaMillis = delta,
            balanceAfterMillis = newStock,
            note = note.trim(),
            deviceId = deviceId,
            userId = userId,
            createdAt = now
        )
        productDao.adjustStockWithMovement(product.id, newStock, movement, now)
        if (product.stockConflictFlag && newStock >= 0) {
            productDao.setStockConflictFlag(product.id, false, now)
        }
        enqueueStockMovementSync(movement)
        enqueueProductSync(product.copy(stockMillis = newStock, updatedAt = now))
    }

    // Suppliers & Purchases
    fun observeSuppliers(shopId: String): Flow<List<SupplierEntity>> = productDao.observeSuppliers(shopId)

    fun observePurchases(shopId: String): Flow<List<PurchaseEntity>> = productDao.observePurchases(shopId)

    suspend fun saveSupplier(shopId: String, name: String, phone: String, address: String): SupplierEntity {
        val supplier = SupplierEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            name = name.trim(),
            phone = phone.trim(),
            address = address.trim()
        )
        productDao.upsertSupplier(supplier)
        return supplier
    }

    suspend fun recordSupplierPayment(
        shopId: String,
        supplierId: String,
        amountPaise: Long,
        note: String
    ) {
        if (amountPaise <= 0L) return
        val supplier = productDao.getSupplierById(supplierId) ?: return
        val now = System.currentTimeMillis()
        val entry = SupplierLedgerEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            supplierId = supplierId,
            entryType = "PAYMENT_MADE",
            amountPaise = -amountPaise,
            balanceAfterPaise = supplier.outstandingPaise - amountPaise,
            note = note.trim().ifBlank { "Supplier payment" },
            createdAt = now
        )
        productDao.recordSupplierPayment(supplierId, amountPaise, entry)
    }

    suspend fun recordMultiItemPurchase(
        shopId: String,
        supplierId: String?,
        supplierName: String,
        billNumber: String,
        cartItems: List<PurchaseCartItem>,
        paidAmountPaise: Long,
        paymentMethod: String,
        note: String,
        deviceId: String,
        userId: String
    ) {
        if (cartItems.isEmpty()) return
        val now = System.currentTimeMillis()
        val totalCostPaise = cartItems.sumOf { it.totalCostPaise }
        val purchaseId = IdGenerator.newUuid()

        val purchase = PurchaseEntity(
            id = purchaseId,
            shopId = shopId,
            supplierId = supplierId.orEmpty(),
            supplierNameSnapshot = supplierName,
            billNumber = billNumber.trim(),
            totalAmountPaise = totalCostPaise,
            paidAmountPaise = paidAmountPaise,
            paymentMethod = paymentMethod,
            note = note.trim(),
            deviceId = deviceId,
            userId = userId,
            purchasedAt = now
        )

        val purchaseItems = cartItems.map { ci ->
            PurchaseItemEntity(
                id = IdGenerator.newUuid(),
                shopId = shopId,
                purchaseId = purchaseId,
                productId = ci.product.id,
                productNameSnapshot = ci.product.name,
                unitSnapshot = ci.product.unit,
                quantityMillis = ci.quantityMillis,
                unitCostPaise = ci.unitCostPaise,
                totalCostPaise = ci.totalCostPaise
            )
        }

        val movements = cartItems.map { ci ->
            StockMovementEntity(
                id = IdGenerator.newUuid(),
                shopId = shopId,
                productId = ci.product.id,
                productNameSnapshot = ci.product.name,
                movementType = StockMovementType.PURCHASE.key,
                quantityDeltaMillis = ci.quantityMillis,
                balanceAfterMillis = ci.product.stockMillis + ci.quantityMillis,
                referenceId = purchaseId,
                note = "Purchase ${billNumber.ifBlank { "" }}".trim(),
                deviceId = deviceId,
                userId = userId,
                createdAt = now
            )
        }

        val creditDelta = totalCostPaise - paidAmountPaise
        val supplierLedger = if (!supplierId.isNullOrBlank()) {
            val supplier = productDao.getSupplierById(supplierId)
            if (supplier != null) {
                SupplierLedgerEntity(
                    id = IdGenerator.newUuid(),
                    shopId = shopId,
                    supplierId = supplierId,
                    entryType = "PURCHASE_CREDIT",
                    amountPaise = creditDelta,
                    balanceAfterPaise = supplier.outstandingPaise + creditDelta,
                    referenceId = purchaseId,
                    note = note.ifBlank { "Purchase $billNumber".trim() },
                    createdAt = now
                )
            } else null
        } else null

        productDao.executeAtomicPurchase(
            purchase = purchase,
            items = purchaseItems,
            movements = movements,
            supplierLedger = supplierLedger,
            supplierCreditDeltaPaise = creditDelta
        )
        enqueuePurchaseSync(purchase, purchaseItems)
        movements.forEach { enqueueStockMovementSync(it) }
    }

    suspend fun recordPurchase(
        shopId: String,
        supplierId: String?,
        supplierName: String,
        billNumber: String,
        product: ProductEntity,
        quantityMillis: Long,
        unitCostPaise: Long,
        paidAmountPaise: Long,
        paymentMethod: String,
        note: String,
        deviceId: String,
        userId: String
    ) {
        recordMultiItemPurchase(
            shopId = shopId,
            supplierId = supplierId,
            supplierName = supplierName,
            billNumber = billNumber,
            cartItems = listOf(PurchaseCartItem(product, quantityMillis, unitCostPaise)),
            paidAmountPaise = paidAmountPaise,
            paymentMethod = paymentMethod,
            note = note,
            deviceId = deviceId,
            userId = userId
        )
    }

    private suspend fun enqueueProductSync(product: ProductEntity) {
        val payload = JSONObject().apply {
            put("id", product.id)
            put("shopId", product.shopId)
            put("name", product.name)
            put("brandId", product.brandId)
            put("brandName", product.brandName)
            put("familyId", product.familyId)
            put("familyName", product.familyName)
            put("variantLabel", product.variantLabel)
            put("barcode", product.barcode)
            put("categoryName", product.categoryName)
            put("unit", product.unit)
            put("purchasePricePaise", product.purchasePricePaise)
            put("sellingPricePaise", product.sellingPricePaise)
            put("stockMillis", product.stockMillis)
            put("minStockMillis", product.minStockMillis)
            put("description", product.description)
            put("isActive", product.isActive)
            put("updatedAt", product.updatedAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = product.shopId,
                entityType = "PRODUCT",
                entityId = product.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueueBrandSync(brand: BrandEntity) {
        val payload = JSONObject().apply {
            put("id", brand.id)
            put("shopId", brand.shopId)
            put("name", brand.name)
            put("createdAt", brand.createdAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = brand.shopId,
                entityType = "BRAND",
                entityId = brand.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueueFamilySync(family: ProductFamilyEntity) {
        val payload = JSONObject().apply {
            put("id", family.id)
            put("shopId", family.shopId)
            put("brandId", family.brandId ?: JSONObject.NULL)
            put("name", family.name)
            put("createdAt", family.createdAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = family.shopId,
                entityType = "FAMILY",
                entityId = family.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueueBarcodeSync(alias: ProductBarcodeEntity) {
        val payload = JSONObject().apply {
            put("id", alias.id)
            put("shopId", alias.shopId)
            put("productId", alias.productId)
            put("barcode", alias.barcode)
            put("isPrimary", alias.isPrimary)
            put("createdAt", alias.createdAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = alias.shopId,
                entityType = "PRODUCT_BARCODE",
                entityId = alias.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueueStockMovementSync(movement: StockMovementEntity) {
        val payload = JSONObject().apply {
            put("id", movement.id)
            put("shopId", movement.shopId)
            put("productId", movement.productId)
            put("productNameSnapshot", movement.productNameSnapshot)
            put("movementType", movement.movementType)
            put("quantityDeltaMillis", movement.quantityDeltaMillis)
            put("balanceAfterMillis", movement.balanceAfterMillis)
            put("referenceId", movement.referenceId)
            put("note", movement.note)
            put("deviceId", movement.deviceId)
            put("createdAt", movement.createdAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = movement.id,
                shopId = movement.shopId,
                entityType = "STOCK_MOVEMENT",
                entityId = movement.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueuePurchaseSync(purchase: PurchaseEntity, items: List<PurchaseItemEntity>) {
        val payload = JSONObject().apply {
            put("id", purchase.id)
            put("shopId", purchase.shopId)
            put("supplierId", purchase.supplierId)
            put("supplierNameSnapshot", purchase.supplierNameSnapshot)
            put("billNumber", purchase.billNumber)
            put("totalAmountPaise", purchase.totalAmountPaise)
            put("paidAmountPaise", purchase.paidAmountPaise)
            put("paymentMethod", purchase.paymentMethod)
            put("note", purchase.note)
            put("deviceId", purchase.deviceId)
            put("purchasedAt", purchase.purchasedAt)
            put("items", org.json.JSONArray().apply {
                items.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("productId", item.productId)
                        put("productNameSnapshot", item.productNameSnapshot)
                        put("unitSnapshot", item.unitSnapshot)
                        put("quantityMillis", item.quantityMillis)
                        put("unitCostPaise", item.unitCostPaise)
                        put("totalCostPaise", item.totalCostPaise)
                    })
                }
            })
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = purchase.id,
                shopId = purchase.shopId,
                entityType = "PURCHASE",
                entityId = purchase.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }
}
