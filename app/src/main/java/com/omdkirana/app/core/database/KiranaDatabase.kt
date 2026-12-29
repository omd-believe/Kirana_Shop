package com.omdkirana.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omdkirana.app.core.database.dao.BusinessDao
import com.omdkirana.app.core.database.dao.CustomerDao
import com.omdkirana.app.core.database.dao.ProductDao
import com.omdkirana.app.core.database.dao.SaleDao
import com.omdkirana.app.core.database.dao.ShopDao
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.database.entity.AuditLogEntity
import com.omdkirana.app.core.database.entity.BrandEntity
import com.omdkirana.app.core.database.entity.CategoryEntity
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.DailyClosingEntity
import com.omdkirana.app.core.database.entity.DeviceEntity
import com.omdkirana.app.core.database.entity.ExpenseEntity
import com.omdkirana.app.core.database.entity.HeldBillEntity
import com.omdkirana.app.core.database.entity.MasterCatalogEntity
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
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import com.omdkirana.app.core.database.entity.UserEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity

@Database(
    entities = [
        ShopEntity::class,
        UserEntity::class,
        DeviceEntity::class,
        BrandEntity::class,
        ProductFamilyEntity::class,
        ProductEntity::class,
        ProductBarcodeEntity::class,
        ProductAliasEntity::class,
        VoiceCorrectionEntity::class,
        MasterCatalogEntity::class,
        CategoryEntity::class,
        CustomerEntity::class,
        SupplierEntity::class,
        SaleEntity::class,
        SaleItemEntity::class,
        PaymentEntity::class,
        PurchaseEntity::class,
        PurchaseItemEntity::class,
        PurchaseListItemEntity::class,
        StockMovementEntity::class,
        CustomerLedgerEntity::class,
        SupplierLedgerEntity::class,
        ExpenseEntity::class,
        DailyClosingEntity::class,
        HeldBillEntity::class,
        SyncQueueEntity::class,
        AuditLogEntity::class,
        AppSettingsEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class KiranaDatabase : RoomDatabase() {

    abstract fun shopDao(): ShopDao
    abstract fun productDao(): ProductDao
    abstract fun saleDao(): SaleDao
    abstract fun customerDao(): CustomerDao
    abstract fun businessDao(): BusinessDao

    companion object {
        private const val DB_NAME = "omd_kirana.db"

        @Volatile
        private var INSTANCE: KiranaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN description TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN expiryDateMillis INTEGER")
                db.execSQL("ALTER TABLE products ADD COLUMN imageUri TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `product_barcodes` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `productId` TEXT NOT NULL,
                        `barcode` TEXT NOT NULL,
                        `isPrimary` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_barcodes_shopId` ON `product_barcodes` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_barcodes_productId` ON `product_barcodes` (`productId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_barcodes_shopId_barcode` ON `product_barcodes` (`shopId`, `barcode`)")
                // Migrate existing non-empty product barcodes as primary aliases
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `product_barcodes` (`id`, `shopId`, `productId`, `barcode`, `isPrimary`, `createdAt`)
                    SELECT 'pb_' || `id`, `shopId`, `id`, TRIM(`barcode`), 1, `createdAt`
                    FROM `products`
                    WHERE TRIM(`barcode`) != ''
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `brands` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_brands_shopId` ON `brands` (`shopId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_brands_shopId_name` ON `brands` (`shopId`, `name`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `product_families` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `brandId` TEXT,
                        `name` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`brandId`) REFERENCES `brands`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_families_shopId` ON `product_families` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_families_brandId` ON `product_families` (`brandId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_families_shopId_name` ON `product_families` (`shopId`, `name`)")

                db.execSQL("ALTER TABLE `products` ADD COLUMN `brandId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `brandName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `familyId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `familyName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `variantLabel` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_brandId` ON `products` (`brandId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_familyId` ON `products` (`familyId`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `product_aliases` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `productId` TEXT NOT NULL,
                        `aliasText` TEXT NOT NULL,
                        `normalizedAlias` TEXT NOT NULL,
                        `languageTag` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_aliases_shopId` ON `product_aliases` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_aliases_productId` ON `product_aliases` (`productId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_product_aliases_shopId_normalizedAlias` ON `product_aliases` (`shopId`, `normalizedAlias`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `voice_corrections` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `spokenPhrase` TEXT NOT NULL,
                        `normalizedPhrase` TEXT NOT NULL,
                        `chosenProductId` TEXT NOT NULL,
                        `hitCount` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`chosenProductId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_corrections_shopId` ON `voice_corrections` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_corrections_chosenProductId` ON `voice_corrections` (`chosenProductId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_voice_corrections_shopId_normalizedPhrase` ON `voice_corrections` (`shopId`, `normalizedPhrase`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `held_bills` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `customerId` TEXT,
                        `customerName` TEXT NOT NULL,
                        `discountPaise` INTEGER NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_held_bills_shopId` ON `held_bills` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_held_bills_updatedAt` ON `held_bills` (`updatedAt`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `master_catalog` (
                        `id` TEXT NOT NULL,
                        `canonicalName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `brandName` TEXT NOT NULL,
                        `variantLabel` TEXT NOT NULL,
                        `defaultUnit` TEXT NOT NULL,
                        `defaultPricePaise` INTEGER NOT NULL,
                        `packSizeLabel` TEXT NOT NULL,
                        `aliasesCsv` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_master_catalog_category` ON `master_catalog` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_master_catalog_canonicalName` ON `master_catalog` (`canonicalName`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `purchase_list` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `masterCatalogId` TEXT,
                        `productName` TEXT NOT NULL,
                        `quantityMillis` INTEGER NOT NULL,
                        `unit` TEXT NOT NULL,
                        `estimatedUnitPricePaise` INTEGER NOT NULL,
                        `isChecked` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_list_shopId` ON `purchase_list` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_purchase_list_isChecked_createdAt` ON `purchase_list` (`isChecked`, `createdAt`)")
            }
        }

        /**
         * Explicit migration registry. Never use fallbackToDestructiveMigration in production.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7
        )

        fun getInstance(context: Context): KiranaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KiranaDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(*MIGRATIONS)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
