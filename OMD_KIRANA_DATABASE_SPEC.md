# OMD Kirana — Database Specification

**Database:** `KiranaDatabase` (`omd_kirana.db`, WAL mode, `exportSchema = true`)  
**Current Schema Version:** `4` (exported schemas `1.json`–`4.json` in `app/schemas/`)  
**Migration Policy:** Explicit non-destructive `Migration` objects only (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`); `fallbackToDestructiveMigration` is **never** used.

---

## 1. Core Design Rules (Already Implemented)

1. **UUID Primary Keys:** `IdGenerator.newId()` (`String` UUIDs) on all business entities.
2. **Shop Isolation:** Every business entity includes `shopId: String` with `Index(value = ["shopId"])` and composite shop indexes.
3. **Integer Paise Money:** All monetary values are `Long` in paise (`₹10.50` = `1050L`); zero floating-point arithmetic.
4. **Milli-Unit Quantities:** All quantities/stock are `Long` in milli-units (`1.0` = `1000L`, `0.5 kg` = `500L`, `1.25 kg` = `1250L`).
5. **Historical Snapshots:** `SaleItemEntity` stores `productNameSnapshot`, `unitSnapshot`, `unitPricePaiseSnapshot`, and `purchasePricePaiseSnapshot`; `SaleEntity` stores `customerNameSnapshot`. Editing/deactivating a product never alters past invoices.
6. **Atomic Checkout (`SalesRepository.executeAtomicCheckout`):** Protected by `Mutex` and `KiranaDatabase.withTransaction`, atomically inserts `SaleEntity`, `SaleItemEntity` list, `PaymentEntity` list, `StockMovementEntity` list, updates `ProductEntity.stockMillis`, updates `CustomerEntity` + `CustomerLedgerEntity` (if credit), increments `ShopEntity.nextInvoiceSeq`, and enqueues `SyncQueueEntity` items.

---

## 2. Existing Entities (23 Tables in `KiranaDatabase` v4)

### 2.1 Tenancy, Auth & Settings (`ShopUserDeviceEntities.kt`)
| Entity | Table | Key Fields & Indexes |
|---|---|---|
| `ShopEntity` | `shops` | `id` (PK), `name`, `ownerName`, `phone`, `address`, `upiId`, `invoicePrefix`, `nextInvoiceSeq` |
| `UserEntity` | `users` | `id` (PK), `shopId` (idx), `name`, `phone` (idx), `email`, `role` (`OWNER/MANAGER/CASHIER/VIEWER`), `firebaseUid`, `isActive` |
| `DeviceEntity` | `devices` | `id` (PK), `shopId` (idx), `deviceName`, `deviceModel`, `assignedUserId`, `isCurrentDevice`, `isRevoked`, `lastSyncedAt` |
| `AppSettingsEntity` | `app_settings` | `id` (`"default"` PK), `shopId`, `currentUserId`, `currentDeviceId`, `languageCode`, `darkThemeEnabled`, `appLockEnabled`, `appPinHash`, `biometricEnabled`, `onboardingCompleted`, `autoSyncEnabled`, `lastBackupAt` |

### 2.2 Product Catalog, Stock & Suppliers (`CatalogEntities.kt`)
| Entity | Table | Key Fields, Foreign Keys & Indexes |
|---|---|---|
| `CategoryEntity` | `categories` | `id` (PK), `shopId` (idx), `name`, `sortOrder` |
| `BrandEntity` | `brands` | `id` (PK), `shopId` (idx), `name`; **UNIQUE** `(shopId, name)` |
| `ProductFamilyEntity` | `product_families` | `id` (PK), `shopId` (idx), `brandId` (FK → `brands.id` `SET_NULL`, idx), `name`; idx `(shopId, name)` |
| `ProductEntity` | `products` | `id` (PK), `shopId`, `name`, `brandId` (idx), `brandName`, `familyId` (idx), `familyName`, `variantLabel`, `barcode`, `categoryId` (idx), `unit`, `purchasePricePaise`, `sellingPricePaise`, `stockMillis`, `minStockMillis`, `supplierId`, `isActive`, `stockConflictFlag`; idx `(shopId, barcode)`, `(shopId, name)` |
| `ProductBarcodeEntity` | `product_barcodes` | `id` (PK), `shopId` (idx), `productId` (FK → `products.id` `CASCADE`, idx), `barcode`, `isPrimary`; **UNIQUE** `(shopId, barcode)` |
| `StockMovementEntity` | `stock_movements` | `id` (PK), `shopId` (idx), `productId` (idx), `productNameSnapshot`, `movementType` (`SALE/PURCHASE/ADD/REDUCE/CORRECTION/DAMAGED/EXPIRED`), `quantityDeltaMillis`, `balanceAfterMillis`, `referenceId`, `createdAt` (idx) |
| `SupplierEntity` | `suppliers` | `id` (PK), `shopId`, `name`, `phone`, `outstandingPaise`, `isActive`; idx `(shopId, name)` |
| `PurchaseEntity` | `purchases` | `id` (PK), `shopId` (idx), `supplierId` (idx), `billNumber`, `totalAmountPaise`, `paidAmountPaise`, `purchasedAt` (idx) |
| `PurchaseItemEntity` | `purchase_items` | `id` (PK), `shopId` (idx), `purchaseId` (idx), `productId` (idx), `quantityMillis`, `unitCostPaise`, `totalCostPaise` |
| `SupplierLedgerEntity` | `supplier_ledger` | `id` (PK), `shopId` (idx), `supplierId` (idx), `entryType`, `amountPaise`, `balanceAfterPaise`, `createdAt` (idx) |

### 2.3 Sales, Khata, Accounting & Sync (`SalesKhataSyncEntities.kt`)
| Entity | Table | Key Fields & Indexes |
|---|---|---|
| `CustomerEntity` | `customers` | `id` (PK), `shopId`, `name`, `phone`, `outstandingPaise`, `totalPurchasesPaise`, `totalPaymentsPaise`; idx `(shopId, name)`, `(shopId, phone)` |
| `SaleEntity` | `sales` | `id` (PK), `shopId`, `invoiceNumber`, `customerId` (idx), `subtotalPaise`, `discountPaise`, `totalAmountPaise`, `paidAmountPaise`, `creditAmountPaise`, `estimatedCostPaise`, `hasCompleteCostData`, `paymentSummary`, `syncStatus`, `createdAt` (idx); **UNIQUE** `(shopId, invoiceNumber)` |
| `SaleItemEntity` | `sale_items` | `id` (PK), `shopId` (idx), `saleId` (idx), `productId` (idx), `productNameSnapshot`, `unitSnapshot`, `quantityMillis`, `unitPricePaiseSnapshot`, `purchasePricePaiseSnapshot`, `lineTotalPaise` |
| `PaymentEntity` | `payments` | `id` (PK), `shopId` (idx), `saleId` (idx), `customerId` (idx), `method` (`CASH/UPI/CREDIT`), `amountPaise`, `createdAt` (idx) |
| `CustomerLedgerEntity` | `customer_ledger` | `id` (PK), `shopId` (idx), `customerId` (idx), `entryType` (`CREDIT_SALE/PAYMENT_RECEIVED`), `amountPaise`, `balanceAfterPaise`, `referenceId`, `createdAt` (idx) |
| `ExpenseEntity` | `expenses` | `id` (PK), `shopId` (idx), `title`, `category`, `amountPaise`, `paymentMethod`, `incurredAt` (idx) |
| `DailyClosingEntity` | `daily_closings` | `id` (PK), `shopId`, `dayKey`, `totalSalesPaise`, `billCount`, `cashReceivedPaise`, `upiReceivedPaise`, `creditGivenPaise`, `khataCollectedPaise`, `expensesPaise`, `openingCashPaise`, `closingCashPaise`; **UNIQUE** `(shopId, dayKey)` |
| `SyncQueueEntity` | `sync_queue` | `id` (PK), `shopId` (idx), `entityType`, `entityId`, `operation`, `payloadJson`, `status`, `retryCount`, `lastError`; idx `(status, createdAt)` |
| `AuditLogEntity` | `audit_logs` | `id` (PK), `shopId` (idx), `userId`, `deviceId`, `action`, `entityType`, `entityId`, `createdAt` (idx) |

---

## 3. Entity Relationship Diagram

```mermaid
erDiagram
    SHOPS ||--o{ USERS : "has"
    SHOPS ||--o{ DEVICES : "registers"
    SHOPS ||--o{ BRANDS : "owns"
    BRANDS ||--o{ PRODUCT_FAMILIES : "groups"
    PRODUCT_FAMILIES ||--o{ PRODUCTS : "contains variants"
    PRODUCTS ||--o{ PRODUCT_BARCODES : "has aliases"
    PRODUCTS ||--o{ STOCK_MOVEMENTS : "tracks"
    CUSTOMERS ||--o{ SALES : "places"
    CUSTOMERS ||--o{ CUSTOMER_LEDGER : "records"
    SALES ||--|{ SALE_ITEMS : "contains"
    SALES ||--o{ PAYMENTS : "settled by"
    SUPPLIERS ||--o{ PURCHASES : "supplies"
    SUPPLIERS ||--o{ SUPPLIER_LEDGER : "records"
    PURCHASES ||--|{ PURCHASE_ITEMS : "contains"
```

---

## 4. Evaluation of Proposed Future Entities (Not Yet Added)

| Proposed Entity | Existing Equivalent? | Recommendation & Rationale |
|---|---|---|
| `ProductAliasEntity` | **No** (only `ProductBarcodeEntity` exists for barcodes) | **Add in Phase 1 (v5 migration).** Needed for spoken Hinglish/Marathi/local nicknames (e.g., *"sakhar"*, *"chaha"*) with `UNIQUE(shopId, normalizedAlias)` or `(shopId, productId, normalizedAlias)`. |
| `VoicePreferenceEntity` | **Partial** (`AppSettingsEntity` holds global preferences) | **Defer / Merge into `AppSettingsEntity`.** Simple flags (`voiceEnabled`, `preferredSpeechLocale`, `autoSpeakConfirmation`) fit in `AppSettingsEntity` without a separate table. |
| `VoiceCorrectionEntity` | **No** | **Add in Phase 2/6 if adaptive learning is enabled.** Stores `(shopId, spokenPhrase, chosenProductId, hitCount)` locally to improve disambiguation ranking over time. |
| `SheetExportQueueEntity` | **No** (`SyncQueueEntity` is Firestore-specific) | **Add in Phase 5.** Keeps Google Sheets retry/deduplication decoupled from Firestore `sync_queue`. |
| `ShopIntegrationEntity` | **No** | **Add in Phase 5.** Stores per-shop `spreadsheetId`, `driveFolderId`, `sheetsAutoExportEnabled`, and `lastSheetSyncAt` cleanly without bloating `ShopEntity`. |

---

## 5. Backup Compatibility (`BackupManager.kt`)
- `BACKUP_FORMAT_VERSION = 4` exports all core business tables (`shops`, `brands`, `productFamilies`, `products`, `productBarcodes`, `categories`, `customers`, `suppliers`, `sales`, `saleItems`, `payments`, `purchases`, `purchaseItems`, `stockMovements`, `customerLedger`, `supplierLedger`, `expenses`, `dailyClosings`).
- Future migrations (`v5+`) must update `BackupManager` in lockstep and preserve backward compatibility for v1–v4 `.omdbak` files.
