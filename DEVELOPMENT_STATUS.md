# OMD Kirana — Development Status (Firebase Auth + Two-Way Sync Complete)

**Product:** OMD Kirana  
**Tagline:** Simple shop management. Built for everyday business.  
**Platform:** Native Android (Kotlin, Jetpack Compose, Material 3, Room, WorkManager, CameraX, ML Kit, Firebase)

---

## Firebase Auth & Two-Way Synchronization
- **Firebase Auth & Atomic Shop-Owner Bootstrap (`FirebaseAuthManager` + `SettingsScreen` + `OnboardingScreen`)**:
  - Added Email/Password registration, login, logout, and atomic `WriteBatch` bootstrap (`shops/{shopId}` + `shops/{shopId}/users/{uid}`) matching `firestore.rules`.
- **Safe Retries & Two-Way Incremental Sync (`FirebaseCloudSyncGateway` + `SyncCoordinator`)**:
  - Immutable collections (`sales`, `payments`, `expenses`, `purchases`, `stock_movements`) check server existence before `create` so retries never fail with `PERMISSION_DENIED` or create duplicates.
  - Full entity coverage: `BRAND`, `FAMILY`, `PRODUCT`, `PRODUCT_BARCODE`, `CUSTOMER`, `SALE`, `PAYMENT`, `EXPENSE`, `PURCHASE`, `STOCK_MOVEMENT`, `SHOP`, `DEVICE`.
  - Incremental pull (`_syncedAt > cursor` with 60s clock-skew overlap) applied inside `database.withTransaction` with `shopId` validation, non-overwriting financial history, and automatic `stockConflictFlag = true` when concurrent offline sales cause negative stock.
- **Verification**:
  - `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, `./gradlew compileDebugAndroidTestKotlin` (including `twoWayPullSync_appliesRemoteSaleIdempotently_flagsStockConflict_andIsolatesShops`), and `./gradlew assembleRelease` all **PASSED**.
  - Live 2-device cloud sync still requires deploying `firestore.rules` (`firebase deploy --only firestore:rules`) and testing on two physical devices signed into the same shop.

---

## Critical Fix — Continuous Billing Scanner with Manual Scan / Add (+1) Authorization
- **Workflow Implemented (`BillingViewModel` + `BarcodeScannerScreen` + `MainActivity`)**:
  - Camera runs continuously in Billing mode and identifies products locally via `previewBarcodeInScanner(shopId, code)` **without** auto-adding to the cart (even if the camera detects the same barcode 100 times).
  - The scanner overlay displays the recognized product name, selling price/unit, and live cart quantity badge (e.g. `× 3`).
  - Tapping **Scan / Add (+1)** (`authorizeAddPreviewedProduct`) adds **exactly 1** unit to the cart, triggers haptic feedback, updates the `× N` badge live, and keeps the scanner open and detecting for the same product or the next product.
  - Unknown barcodes display an inline **Add Product** / **Cancel** card on the scanner.
  - Single-scan mode (Add Product / Edit Product / Add Alias) continues to use `BarcodeScanGate` to lock and return on the first valid scan.
  - **Feedback & Unknown Barcode Flow**: Haptic feedback (`HapticFeedbackType.LongPress`) and live recognized product name + cart quantity (`"✓ Parle-G Original ₹5 (2 pkt)"`) display directly on `BarcodeScannerScreen`; unknown barcodes scanned in Billing mode present an immediate inline prompt (**Add Product** or **Cancel**) without leaving the scanner.
- **POS Billing, Invoice & Optional Google Sheets Export**:
  - Added **Clear Cart** confirmation button and per-item discount badges on `BillingScreen`.
  - Added itemized **Receipt Summary Card** (shop name, invoice #, date/time, customer, items, discount, Cash/UPI/Khata breakdown) on `InvoiceSuccessScreen`.
  - Added **Export CSV (Google Sheets)** on `ReportsScreen` (Room remains the primary local DB; Firebase handles multi-device sync; CSV export shares business reports cleanly via Android Sharesheet).
- **Verification**:
  - `./gradlew testDebugUnitTest`: **PASSED** — including `BarcodeScanGateTest` (10s continuous visibility = 1 scan, brief focus flicker, 5 deliberate scans, consecutive different barcodes, 2 barcodes in one frame, single-scan mode, and 16-thread concurrent callback test).
  - `./gradlew assembleDebug`, `./gradlew compileDebugAndroidTestKotlin`, `./gradlew assembleRelease`: **PASSED**.
  - **Physical Device Status**: Not yet re-installed on the phone (`adb install` requires enabling MIUI "Install via USB" on `2201116SI`).

---

## Phase 7 — Real-World Validation & Data Integrity Audit
- **Bugs Fixed**:
  - Updated `BackupManager.BACKUP_FORMAT_VERSION` from `2` to `4` so v4 backups (with `brands`, `productFamilies`, `productBarcodes`, and full business tables) are version-aligned while retaining backward compatibility for v1–v4 backups.
- **Test Case List & Results**:
  - **Executed & PASSED (`./gradlew testDebugUnitTest`)**:
    - `MoneyAndQuantityTest`: Exact paise parsing/formatting, `1.25 kg` & `0.5 kg` fractional totals, invoice number formatting.
    - `BillingAndSyncUnitTest`: Per-item discount clamping, split payment & cash change math, sequential invoice numbering, role permissions, daily closing expected/difference math, PBKDF2 PIN hashing/verification.
  - **Compiled & FAILED TO INSTALL ON DEVICE (`./gradlew connectedDebugAndroidTest`)**:
    - `KiranaDatabaseTest` compiled cleanly (`compileDebugAndroidTestKotlin` **PASSED**), covering:
      1. Atomic offline checkout, stock deduction, Khata ledger, partial payment, sync queue entry.
      2. Purchase stock updates & supplier ledger.
      3. Per-shop barcode uniqueness & cross-shop isolation.
      4. Safe product deletion (deactivate if billed, delete + FK cascade if unused).
      5. Parle-G ₹5 / ₹10 variants, independent pricing/stock, multiple barcode aliases, duplicate rejection.
      6. Brand/Family/Variant hierarchy, offline search, and full backup/restore.
      7. Inconsistent payment total rejection (`paidAmount + creditAmount != totalAmount`) with zero stock/ledger mutation.
      8. Backup restore failure safety (wrong password, corrupted bytes).
      9. 1,000-product catalog offline search & barcode lookup.
    - Execution on physical device `2201116SI` (`5b5046680e7d`) failed at APK install: `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user` (MIUI USB install restriction / confirmation timeout).
- **Build Results**:
  - `./gradlew assembleDebug`: **PASSED** — `app/build/outputs/apk/debug/app-debug.apk` (**42 MB**)
  - `./gradlew assembleRelease`: **PASSED** (R8 + `lintVitalRelease`) — `app/build/outputs/apk/release/app-release-unsigned.apk` (**12 MB**)
- **Firebase Readiness**:
  - Implemented: `FirebaseCloudSyncGateway`, `SyncWorker`, `SyncCoordinator`, `firestore.rules`.
  - Not configured / not tested: `app/google-services.json` is absent; multi-device cloud sync is unverified against live Firebase.
- **Release Readiness Assessment**:
  - **Offline Single-Device Core**: Architecture, integer-paise financial math, Room v1–v4 non-destructive migrations, R8 release build, and unit tests are verified.
  - **Remaining Blockers Before Production Release**:
    1. Enable MIUI **"Install via USB"** on the test phone and run `./gradlew connectedDebugAndroidTest` + interactive UI/camera/PDF/locale QA.
    2. Configure `app/google-services.json`, deploy `firestore.rules`, and test 2-device sync.
    3. Configure a release signing keystore outside version control.

---

## Phase 6 — Smart Product Catalog, Brands, Families & Variants
- **Database Changes (Room `version = 4`, `4.json` exported)**:
  - Added `BrandEntity` (`brands`) with unique `(shopId, name)` index.
  - Added `ProductFamilyEntity` (`product_families`) with `ForeignKey` (`SET_NULL`) to `BrandEntity(id)` and indexes on `shopId`, `brandId`, `(shopId, name)`.
  - Extended `ProductEntity` (sellable variant) with `brandId`, `brandName`, `familyId`, `familyName`, `variantLabel`, plus indexes on `brandId` and `familyId`.
- **Migration Details (`MIGRATION_3_4`)**:
  - Non-destructive migration creates `brands` and `product_families` tables and alters `products` with default-empty columns and indexes, preserving all existing products, variants, barcodes, and invoices.
- **UI & Search Improvements**:
  - `ProductFormScreen`: Optional **Brand**, **Family**, and **Variant / Pack Size** fields with quick-pick chips from existing shop brands/families.
  - `ProductDetailScreen` & `ProductCard`: Displays Brand, Family, and Variant metadata cleanly.
  - `ProductDao.searchProducts`: Indexed offline search across product name, brand, family, variant label, category, primary barcode, and secondary barcode aliases.
  - `ReportsScreen`: Added **Brand-wise Sales** and **Product-Family Sales** summaries (revenue-based without merging incompatible unit quantities).
- **Barcode Workflow Changes**:
  - `BillingScreen` **Link to Existing** dialog now includes offline search (`searchProducts`) and displays product name, variant, price, and unit with an explicit confirmation dialog before saving the alias.
- **Backup & Restore**:
  - `BackupManager` exports and restores `brands`, `productFamilies`, and all variant hierarchy fields in encrypted `.omdbak` backups.
- **APK Outputs & Sizes**:
  - Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (**42 MB**)
  - Release APK: `app/build/outputs/apk/release/app-release-unsigned.apk` (**12 MB**)
- **Test Results**:
  - **Executed**: `./gradlew testDebugUnitTest` (**PASSED**), `./gradlew assembleDebug` (**PASSED**), `./gradlew assembleRelease` (**PASSED**).
  - **Compiled Only** (`adb devices -l` reported 0 attached devices at build completion): `./gradlew compileDebugAndroidTestKotlin` (**PASSED**), including `KiranaDatabaseTest.brandFamilyVariantHierarchy_searchAndFullBackupRestore`.

---

## 0. Barcode Intelligence & Product Recognition Audit
- **What Was Already Implemented**: Single `ProductEntity.barcode` column with `(shopId, barcode)` index, exact local Room lookup, duplicate-barcode rejection in `InventoryRepository.saveProduct`, and independent `ProductEntity` records for different pack-size variants.
- **What Was Missing & Implemented**:
  - **Normalized Barcode Alias Table (`ProductBarcodeEntity`)**: Added `product_barcodes` table with `ForeignKey` (`CASCADE`) to `ProductEntity(id)` and a database-level `UNIQUE` index on `(shopId, barcode)` so one product/variant can have multiple barcode aliases while preventing any barcode from mapping to multiple products within the same shop.
  - **Non-Destructive Room `MIGRATION_2_3`**: Creates `product_barcodes` and migrates all existing non-empty `products.barcode` values as primary aliases (`isPrimary = 1`), preserving existing shop data (`3.json` exported).
  - **Add Another Barcode (`ProductDetailScreen`)**: Scan a new barcode, verify it is unassigned, confirm target product/variant, and save the alias (or delete non-primary aliases).
  - **Unknown Barcode Linking (`BillingScreen`)**: When an unknown barcode is scanned during billing, offers **Add Product** or **Link to Existing** (associates barcode alias with an existing product/variant and adds it to the cart).
  - **Backup & Restore**: Updated `BackupManager` to export and restore `productBarcodes`.
- **Tested vs. Untested Behaviour**:
  - **Executed**: `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, `./gradlew assembleRelease`, and `./gradlew compileDebugAndroidTestKotlin` all **PASSED**.
  - **Compiled Only (not yet executed on a connected device)**: `KiranaDatabaseTest.parleGVariants_andBarcodeAliases_resolveIndependentlyAndPreventDuplicates` (covers Parle-G ₹5 / ₹10 independent variants, repeated scan lookup, adding an alias, and blocking duplicate barcode reassignment). Live camera scanning of physical Parle-G packets requires an attached Android phone.

---

## 1. Complete Screen Audit
- **Onboarding (`OnboardingScreen`)**: Verified 5-step flow (Welcome, Language, Shop Info, Owner/Device, Optional First Product) with skip option.
- **Home (`HomeScreen`)**: Displays greeting, shop name, sync status indicator, today's sales, bills count, Cash, UPI, Credit sales, Khata due, low-stock alerts, recent transactions, and 6 quick-action shortcuts (`New Bill`, `Scan Barcode`, `Add Product`, `Add Customer`, `Purchases`, `Add Expense`).
- **Bills (`BillsScreen`) & Invoice Success (`InvoiceSuccessScreen`)**: Searchable bill history, local PDF generation, Android Sharesheet sharing, View PDF, **Repeat Bill** (reloads previous bill items into a new cart), and New Bill.
- **New Bill (`BillingScreen`) & Payment (`PaymentScreen`)**: Instant local Room search, continuous barcode scanning with confirmation banner, unknown barcode → Add Product → auto-add to cart, fractional quantities (`0.5 kg`, `1.25 kg`), per-item & bill discounts, quick customer creation, Cash (with quick denomination chips `Exact`, `₹50`, `₹100`, `₹200`, `₹500` & change calculation), UPI, Khata credit, Split & Partial payments.
- **Barcode Scanner (`BarcodeScannerScreen`)**: CameraX + bundled ML Kit (EAN-13, EAN-8, UPC-A, UPC-E, Code 128, Code 39, QR), flashlight toggle, `Lifecycle.Event.ON_RESUME` permission re-check, `isDisposed` callback guard, and `ScannerFallbackPanel` (Retry, Open Settings, Manual Barcode Entry, Back).
- **Stock (`StockScreen`), Product Detail & Form (`ProductDetailAndFormScreens`)**: Barcode-first Add Product choice, existing-barcode duplicate prevention dialog, category & low-stock filters, live estimated margin (`₹` and `%`), stock movement history, active/inactive toggle, and safe deletion (`deleteProductSafely`).
- **Customers / Khata (`CustomersScreen`, `CustomerDetailScreen`)**: Customer search, outstanding balance, previous bills list, Credit Sale shortcut, partial/full payment recording, and shareable ledger statements.
- **Purchases & Suppliers (`PurchasesAndSuppliersScreens`)**: Multi-item atomic purchase entry (`executeAtomicPurchase`), supplier outstanding balances, and supplier payment recording (`recordSupplierPayment`).
- **Expenses & Reports (`ExpensesScreen`, `ReportsScreen`)**: Expense logging, Daily/Weekly/Monthly summaries, Best-Selling Products, low-stock/Khata summary, and Daily Closing with Expected Cash, Counted Cash, and Difference.
- **Settings (`SettingsScreen`)**: Shop profile, English/Marathi/Hindi language switching, Dark/Light theme, App Lock PIN setup, encrypted Backup & Restore (with confirmation dialog), Registered Devices & Users, Sync trigger, and About OMD Kirana.

## 2. UI Improvements Implemented
- Added 2-row 3-column Quick Actions grid on `HomeScreen` including **Scan Barcode** and **Purchases**.
- Added quick cash denomination chips (`Exact`, `₹50`, `₹100`, `₹200`, `₹500`) on `PaymentScreen`.
- Added **Repeat Bill** button on `InvoiceSuccessScreen`.
- Added **Restore Backup** confirmation dialog and **About OMD Kirana** card on `SettingsScreen`.
- Verified English, Marathi (`values-mr`), and Hindi (`values-hi`) string resources for all new UI elements.

## 3. Functionality Improvements
- **Complete Backup & Restore (`BackupManager` + `ProductDao`)**: Added `categories`, `purchases`, `purchaseItems`, `stockMovements`, `supplierLedger`, and `dailyClosings` to AES-256-GCM `.omdbak` export and transactional `restoreFromUri`/`restoreFromFile` so 100% of business data is backed up and restored.
- **Repeat Previous Bill (`BillingViewModel.loadItemsFromSale`)**: Loads items from any historical invoice into the active cart using current product prices where available.

## 4. Performance Improvements
- Memoized Room `searchProducts` Flows with `remember(shopId, query)` in `BillingScreen` and `StockScreen`.
- Deferred `observeCustomers` collection in `BillingScreen` until the customer picker dialog is opened.
- Stable `LazyColumn` keys across all list screens.
- CameraX `ResolutionSelector` + `STRATEGY_KEEP_ONLY_LATEST` and immediate `unbindAll()` on dispose.

## 5. Security Findings & Fixes
- **Upgraded PIN Hashing (`SecurityUtils`)**: Replaced plain SHA-256 with salted **PBKDF2WithHmacSHA256** (`65,536` iterations, 16-byte random `SecureRandom` salt, constant-time `MessageDigest.isEqual` comparison, with legacy SHA-256 fallback).
- **Backup Encryption**: AES-256-GCM with PBKDF2WithHmacSHA256 key derivation; `android:allowBackup="false"` in `AndroidManifest.xml`; `Log.v`/`Log.d` stripped in release ProGuard rules.

## 6. Tests Executed
- `./gradlew testDebugUnitTest`: **PASSED** (`MoneyAndQuantityTest`, `BillingAndSyncUnitTest`).
- `./gradlew compileDebugAndroidTestKotlin`: **PASSED** (`KiranaDatabaseTest` — atomic checkout, stock deduction, Khata ledger, partial payment, purchase stock update, per-shop barcode uniqueness, safe product deletion, encrypted backup/restore).
- `./gradlew assembleDebug`: **PASSED** (`app/build/outputs/apk/debug/app-debug.apk`).
- `./gradlew assembleRelease`: **PASSED** (`app/build/outputs/apk/release/app-release-unsigned.apk`, R8 + `lintVitalRelease`).

## 7. Bugs Discovered and Fixed (Cumulative)
- Fixed `IllegalStateException: No ActivityResultRegistryOwner was provided via LocalActivityResultRegistryOwner` in `MainActivity.kt` when overriding `LocalContext` for live language switching.
- Fixed blocking `ProcessCameraProvider.get()` in `BarcodeScannerScreen` `onDispose`, off-main-thread `NavController` callbacks, and missing permission-settings/manual-entry fallback.
- Fixed potential duplicate invoice number race via `checkoutMutex` in `SalesRepository.completeCheckout()`.
- Fixed partial backup omission by adding categories, purchases, purchase items, stock movements, supplier ledger, and daily closings to `BackupManager`.

## 8. Remaining Issues & Production Blockers
1. **Live Firebase Sync**: `app/google-services.json` is not configured; multi-device Firestore sync and `firestore.rules` have not been tested against live Firebase on two devices.
2. **Release Signing**: Configure a release keystore outside version control before distribution.
3. **Physical-Device Verification**: `adb install` failed due to USB disconnection (`adb: error: failed to get feature set: no devices/emulators found`), so interactive on-device QA and `connectedDebugAndroidTest` remain pending.

## 9. Physical-Device Test Results
- **Status**: Crash stack trace was captured from `2201116SI` (`5b5046680e7d`), but installation of the Phase 5 APK failed when the USB connection dropped (`adb: failed to install ...` / `no devices/emulators found`).
- **Next Command**: Reconnect the phone with USB debugging (and MIUI "Install via USB" enabled) and run:
  ```bash
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  ./gradlew connectedDebugAndroidTest
  ```

## 10. Release Readiness
- **Offline Single-Device POS**: Code, unit tests, R8 release build, encrypted backup/restore, PBKDF2 App Lock, and Marathi/Hindi localization are built and verified via JVM tests and compilation. Ready for on-device QA once installed on the physical phone.
- **Multi-Device Cloud Sync**: Pending `app/google-services.json` configuration and 2-device live Firestore testing.
