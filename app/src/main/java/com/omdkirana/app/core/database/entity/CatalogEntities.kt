package com.omdkirana.app.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "categories",
    indices = [Index(value = ["shopId"])]
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "brands",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "name"], unique = true)
    ]
)
data class BrandEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "product_families",
    foreignKeys = [
        ForeignKey(
            entity = BrandEntity::class,
            parentColumns = ["id"],
            childColumns = ["brandId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["brandId"]),
        Index(value = ["shopId", "name"])
    ]
)
data class ProductFamilyEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val brandId: String? = null,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "barcode"]),
        Index(value = ["shopId", "name"]),
        Index(value = ["categoryId"]),
        Index(value = ["brandId"]),
        Index(value = ["familyId"])
    ]
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val brandId: String = "",
    val brandName: String = "",
    val familyId: String = "",
    val familyName: String = "",
    val variantLabel: String = "",
    val barcode: String = "",
    val categoryId: String = "",
    val categoryName: String = "",
    val unit: String = "pcs",
    val purchasePricePaise: Long = 0L,
    val sellingPricePaise: Long,
    val stockMillis: Long = 0L,
    val minStockMillis: Long = 5000L, // default 5 units
    val supplierId: String = "",
    val description: String = "",
    val expiryDateMillis: Long? = null,
    val imageUri: String = "",
    val isActive: Boolean = true,
    val stockConflictFlag: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "product_barcodes",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["productId"]),
        Index(value = ["shopId", "barcode"], unique = true)
    ]
)
data class ProductBarcodeEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val productId: String,
    val barcode: String,
    val isPrimary: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "product_aliases",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["productId"]),
        Index(value = ["shopId", "normalizedAlias"], unique = true)
    ]
)
data class ProductAliasEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val productId: String,
    val aliasText: String,
    val normalizedAlias: String,
    val languageTag: String = "mixed", // en, hi, mr, mixed
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "voice_corrections",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["chosenProductId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["chosenProductId"]),
        Index(value = ["shopId", "normalizedPhrase"], unique = true)
    ]
)
data class VoiceCorrectionEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val spokenPhrase: String,
    val normalizedPhrase: String,
    val chosenProductId: String,
    val hitCount: Int = 1,
    val lastUsedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "stock_movements",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["productId"]),
        Index(value = ["createdAt"])
    ]
)
data class StockMovementEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val productId: String,
    val productNameSnapshot: String,
    val movementType: String, // SALE, PURCHASE, ADD, REDUCE, CORRECTION, DAMAGED, EXPIRED
    val quantityDeltaMillis: Long, // positive for inflow, negative for outflow
    val balanceAfterMillis: Long,
    val referenceId: String = "", // saleId or purchaseId
    val note: String = "",
    val deviceId: String = "",
    val userId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "suppliers",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "name"])
    ]
)
data class SupplierEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val outstandingPaise: Long = 0L,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "purchases",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["supplierId"]),
        Index(value = ["purchasedAt"])
    ]
)
data class PurchaseEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val supplierId: String = "",
    val supplierNameSnapshot: String = "",
    val billNumber: String = "",
    val totalAmountPaise: Long,
    val paidAmountPaise: Long,
    val paymentMethod: String = "CASH",
    val note: String = "",
    val deviceId: String = "",
    val userId: String = "",
    val purchasedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "purchase_items",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["purchaseId"]),
        Index(value = ["productId"])
    ]
)
data class PurchaseItemEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val purchaseId: String,
    val productId: String,
    val productNameSnapshot: String,
    val unitSnapshot: String,
    val quantityMillis: Long,
    val unitCostPaise: Long,
    val totalCostPaise: Long
)

@Entity(
    tableName = "supplier_ledger",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["supplierId"]),
        Index(value = ["createdAt"])
    ]
)
data class SupplierLedgerEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val supplierId: String,
    val entryType: String, // PURCHASE_CREDIT, PAYMENT_MADE
    val amountPaise: Long,
    val balanceAfterPaise: Long,
    val referenceId: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "master_catalog",
    indices = [
        Index(value = ["category"]),
        Index(value = ["canonicalName"])
    ]
)
data class MasterCatalogEntity(
    @PrimaryKey val id: String,
    val canonicalName: String,
    val category: String,
    val brandName: String = "",
    val variantLabel: String = "",
    val defaultUnit: String = "pcs",
    val defaultPricePaise: Long,
    val packSizeLabel: String = "",
    val aliasesCsv: String = ""
)

@Entity(
    tableName = "purchase_list",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["isChecked", "createdAt"])
    ]
)
data class PurchaseListItemEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val masterCatalogId: String? = null,
    val productName: String,
    val quantityMillis: Long = 1000L,
    val unit: String = "pcs",
    val estimatedUnitPricePaise: Long = 0L,
    val isChecked: Boolean = false,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
