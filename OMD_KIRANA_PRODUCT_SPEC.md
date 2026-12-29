# OMD Kirana — Product Specification

**Product Name:** OMD Kirana  
**Tagline:** Simple shop management. Built for everyday business.  
**Package:** `com.omdkirana.app`  
**Platform:** Native Android (Kotlin, Jetpack Compose, Material 3, Room)  
**Target Market:** Indian local Kirana and general grocery shops  
**Languages:** English (`en`), Marathi (`mr`), Hindi (`hi`), plus natural mixed-language speech (target)

---

## 1. Product Vision, Target Users & Principles

### 1.1 Vision
OMD Kirana is a **voice-first, offline-first** Android POS and shop-management assistant built for Indian Kirana shopkeepers who want to bill customers in seconds without navigating complex ERP menus.

- **Primary billing interaction (Target):** Voice (Hindi, Marathi, English, and mixed-language code-switching).
- **Secondary interaction (Implemented):** Touch / manual search and quick-add.
- **Optional identification (Implemented):** CameraX + bundled ML Kit barcode scanning.

### 1.2 Target Users
1. **Shop Owner (`OWNER`):** Full access to billing, inventory, purchases, suppliers, expenses, reports, daily closing, staff/devices, backups, and cloud sync.
2. **Shop Manager (`MANAGER`):** Billing, inventory, purchases, expenses, customer Khata, and reports.
3. **Counter Cashier (`CASHIER`):** Fast billing, payments, customer Khata credit/collections, and stock movement creation via sales.
4. **Viewer (`VIEWER`):** Read-only visibility into reports and balances.

### 1.3 Core Principles
1. **Room-first, offline-first:** Billing, search, stock updates, Khata, and PDF generation must never require internet access.
2. **Minimum taps & zero friction:** 48dp+ touch targets, large readable INR amounts, and instant local Room queries.
3. **Financial accuracy:** All money is stored as integer **paise** (`Long`), all quantities as **milli-units** (`Long`, 1 unit = `1000L` millis for `0.5 kg`, `1.25 kg`, etc.).
4. **Deterministic safety:** Voice/AI may propose draft items, but **never** invents prices, silently picks ambiguous variants, or auto-commits sales.

---

## 2. Implementation Status Legend

Throughout this specification, every capability is marked honestly:
- **Already implemented:** Code exists and is wired in the app.
- **Implemented (unverified on device):** Code and unit/compilation checks exist, but physical Redmi Android 13 execution is pending.
- **Partially implemented:** Core structure exists, but target UX or edge cases are incomplete.
- **Planned / Not implemented:** Target direction not yet built.

---

## 3. Home Screen & Navigation

### 3.1 Main Bottom Navigation (**Already implemented**)
Five destinations in `BottomNavTab` (`NavRoutes.kt`):
1. **Home** (`home`)
2. **Bills** (`bills`)
3. **New Bill** (`billing`) — visually prominent center action
4. **Stock** (`stock`)
5. **More** (`more`) — Customers/Khata, Suppliers, Purchases, Expenses, Reports, Settings

### 3.2 Home Dashboard (`HomeScreen.kt`) — **Already implemented**
- **Displays:** Greeting, shop name, `SyncStatusIndicator`, today's sales total, bill count, Cash received, UPI received, Credit sales, total Customer Khata outstanding, low-stock alerts, and recent transactions.
- **Quick Actions (2×3 grid):** New Bill, Scan Barcode, Add Product, Add Customer, Purchases, Add Expense.
- **Target Voice Addition (Not implemented):** Prominent **Speak to Bill** mic action on Home and New Bill.

---

## 4. Core Billing Workflows

### 4.1 Voice-First Billing — **Not implemented (Target Phase 2 & 6)**
- **Screens & Actions:** Push-to-talk / continuous session mic control on `BillingScreen` showing live transcript, recognized intent, and parsed draft items (`Product + Variant + Quantity + Unit + Catalog Price`).
- **Validation Rules:**
  - Every matched item must resolve to a local `ProductEntity` in the active `shopId`.
  - Prices come strictly from `ProductEntity.sellingPricePaise` (never spoken/AI-invented unless shopkeeper explicitly edits price with permission).
  - Ambiguous variants (e.g., "Parle-G" when ₹5 and ₹10 variants exist) require a single-tap disambiguation sheet.
  - Unknown items prompt quick creation or manual fallback.
  - User must review draft and tap Checkout / Confirm Payment before committing.

### 4.2 Manual & Barcode Billing (`BillingScreen.kt`, `BillingViewModel.kt`) — **Already implemented**
- **Actions:** Instant local Room search, continuous barcode scanner with manual **Scan / Add (+1)** authorization (`previewBarcodeInScanner` → `authorizeAddPreviewedProduct`), quantity +/- and fractional decimal editor (`0.5 kg`, `1.25 kg`), per-item discount, bill-level discount, customer picker + quick customer creation, Clear Cart confirmation.
- **Draft Persistence:** Single active cart persisted to `SharedPreferences` (`omd_kirana_draft_cart`).
- **Payment (`PaymentScreen.kt`):** Cash (with quick chips `Exact`, `₹50`, `₹100`, `₹200`, `₹500` and change calculation), UPI, Credit/Khata, Split, and Partial payments.
- **Validation:** `paidAmountPaise + creditAmountPaise == totalAmountPaise` enforced before commit; `SalesRepository.executeAtomicCheckout` runs inside `KiranaDatabase.withTransaction` protected by a `Mutex`.

### 4.3 Held & Resumed Bills — **Partially implemented**
- **Current:** Single draft cart survives process death via `SharedPreferences`.
- **Target (Planned):** Support multiple simultaneous held/parked bills (e.g., Customer A steps aside while Customer B is billed), stored in Room (`held_bills` or draft `SaleEntity` state) with timestamp and customer label, resumable in 1 tap.

---

## 5. Product Catalogue, Hierarchy & Loose Goods

### 5.1 Product Hierarchy — **Already implemented**
`BrandEntity` → `ProductFamilyEntity` → `ProductEntity` (sellable variant) → `ProductBarcodeEntity` (1..N barcodes).
- **Rules:** Brand and Family are optional; every variant tracks its own `sellingPricePaise`, `purchasePricePaise`, `stockMillis`, `unit`, and `minStockMillis`. Incompatible units across variants are never summed.
- **Product Aliases (`ProductAliasEntity`) — Not implemented (Target Phase 1):** Hinglish/Marathi/local nicknames (e.g., *"sakhar"*, *"chaha patti"*, *"batata"*) mapped to `ProductEntity` for voice and search matching.

### 5.2 Loose Goods & Weighing — **Already implemented (Manual) / Planned (Voice)**
- **Units (`ProductUnits`):** `pcs`, `pkt`, `kg`, `g`, `l`, `ml`, `box`, and custom units.
- **Precision:** `QuantityUtils` stores quantities in milli-units (`1000L` = `1.0`), supporting `0.25 kg` (250g), `0.5 kg`, `1.25 kg`, etc.
- **Validation:** Negative prices and invalid/zero quantities are rejected; loose-weight voice phrases like *"pav kilo"*, *"aadha kilo"*, *"250 gram"* must normalize deterministically to milli-units.

### 5.3 Barcode Scanning (`BarcodeScannerScreen.kt`) — **Already implemented**
- CameraX + bundled Google ML Kit (EAN-13, EAN-8, UPC-A, UPC-E, Code 128, Code 39, QR).
- Exact per-shop lookup across `products.barcode` and `product_barcodes` (`UNIQUE(shopId, barcode)`).
- Unknown barcode offers **Add Product** or **Link to Existing** (with explicit confirmation).
- Includes flashlight toggle, lifecycle-safe disposal, permission-denied/settings fallback, and manual barcode entry.

---

## 6. Inventory, Customers, Suppliers & Accounting

### 6.1 Inventory & Stock Adjustments (`StockScreen.kt`, `ProductDetailAndFormScreens.kt`) — **Already implemented**
- Search by name, brand, family, variant, category, or barcode; category & low-stock filters; live estimated margin (`₹` and `%`).
- Stock actions (`ADD`, `REDUCE`, `CORRECTION`, `DAMAGED`, `EXPIRED`) create immutable `StockMovementEntity` records.
- Safe deletion (`deleteProductSafely`): deactivates products referenced in historical `sale_items`; hard-deletes only unreferenced products.

### 6.2 Customers & Khata (`CustomersScreen.kt`, `CustomerDetailScreen.kt`) — **Already implemented**
- Customer list with search and outstanding balance; phone validation.
- Customer detail shows previous bills, total purchases, total payments, immutable `CustomerLedgerEntity` entries, full/partial payment recording, Credit Sale shortcut, and shareable text/statement.

### 6.3 Suppliers & Purchases (`PurchasesAndSuppliersScreens.kt`) — **Already implemented**
- Supplier management with outstanding balance and payment recording (`SupplierLedgerEntity`).
- Multi-item atomic purchase entry (`executeAtomicPurchase`) updates stock, creates `StockMovementEntity` records, updates supplier balance, and queues sync.

### 6.4 Expenses, Reports & Daily Closing (`ExpensesScreen.kt`, `ReportsScreen.kt`) — **Already implemented**
- Expense logging by category and payment method.
- Daily / Weekly / Monthly summaries, payment breakdown, top-selling products, brand-wise & family-wise revenue, low-stock list, and estimated profit (shown only when `hasCompleteCostData` is true for all bills in range).
- **Daily Closing (`DailyClosingEntity`):** Expected cash (`opening + cashReceived - expenses`), counted cash, and variance.

---

## 7. Receipts, Backups, Multi-Device & Offline Behavior

### 7.1 Receipt Generation & Sharing (`InvoicePdfGenerator.kt`, `InvoiceSuccessScreen.kt`) — **Already implemented**
- Local Android `PdfDocument` generation stored in `filesDir/invoices/` and shared via `FileProvider` + Android Sharesheet (`Intent.ACTION_SEND`).
- **Repeat Bill:** Reloads historical bill items into a new cart.
- **CSV Export (`CsvReportExporter.kt`):** **Implemented (unverified on device)** — UTF-8 RFC 4180 CSV written to `cacheDir/shared/` and shared via Sharesheet (`Export CSV`).

### 7.2 Staff, Devices & Permissions — **Partially implemented**
- Local `UserEntity` (`OWNER`, `MANAGER`, `CASHIER`, `VIEWER`), `DeviceEntity` revocation, and `firestore.rules` role enforcement exist.
- Multi-device live testing and role-switching UI on a single device remain incomplete/unverified.

### 7.3 Backups & Cloud Integrations
- **Encrypted Local Backup (`BackupManager.kt`):** **Already implemented** — AES-256-GCM + PBKDF2 `.omdbak` export/restore across all business tables.
- **Firebase Cloud Sync (`FirebaseAuthManager`, `FirebaseCloudSyncGateway`, `SyncWorker`):** **Partially implemented** — passes 6/6 Firestore emulator tests; live `omd-kirana` deployment/bootstrap and 2-device sync require verification.
- **Google Sheets & Google Drive Integrations:** **Not implemented** (no OAuth client, no Sheets/Drive dependencies, no `spreadsheetId` or export queue).

### 7.4 Offline Behavior & Error Recovery
- All core POS operations read/write Room locally.
- Failed/offline cloud syncs remain in `sync_queue` (`PENDING`/`FAILED`) and retry via WorkManager with exponential backoff without blocking billing.
- App Lock uses PBKDF2-salted PIN hashing + optional Android Biometric prompt (`SecurityUtils.kt`).

---

## 8. MVP vs. Later Features

| Scope | Features |
|---|---|
| **Current Core (Implemented)** | Offline Room POS, manual + barcode billing, variants/brands/families, Khata, purchases/suppliers, expenses, reports, daily closing, PDF receipts, encrypted local `.omdbak` backup, CSV export (code fixed, device test pending), Firebase Auth + sync foundation. |
| **Phase 1–2 (Next MVP)** | Live Firebase rules deployment & 2-device sync verification, `ProductAliasEntity`, multi-bill Hold/Resume, Voice Billing MVP (push-to-talk, Hindi/Marathi/English, quantity/unit normalization, variant disambiguation, draft review). |
| **Phase 3–6 (Later)** | Voice commands for Khata/stock/expenses, Google Sheets automated reporting queue, Google Drive backup upload, thermal Bluetooth ESC/POS printing, continuous hands-free voice sessions. |

---

## 9. Acceptance Criteria
1. **Offline Billing:** 100% of checkout, search, barcode lookup, Khata, and PDF generation succeeds in Airplane Mode.
2. **Financial Invariants:** Zero floating-point math in money/quantity calculations; `paid + credit == total` on every `SaleEntity`.
3. **Voice Safety (Target):** Zero auto-committed sales from speech; zero AI-invented prices; explicit disambiguation on multi-variant matches.
4. **Data Preservation:** App updates and Room migrations (`1 → 4+`) never drop shop data.
