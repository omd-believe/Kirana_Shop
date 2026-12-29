# OMD Kirana — Implementation Roadmap

This roadmap sequences OMD Kirana from its current stabilized Room POS foundation to a voice-first, multi-device, shop-ready product.

---

## Phase 0 — Stabilize the Existing Application (Immediate)
- **Scope:**
  1. Deploy [firestore.rules](file:///home/omd24/Web%20Studio/OMD%20Kirana/Kirana_App/firestore.rules) to live `omd-kirana` (`firebase deploy --only firestore:rules --project omd-kirana`) and verify `FirebaseAuthManager.bootstrapShopOwner()` + `SyncWorker` on the live project.
  2. Enable MIUI USB install on the physical Redmi Android 13 device, install the latest debug APK, verify `CsvReportExporter` + Android Sharesheet manually, and run `CsvExportInstrumentedTest` + `KiranaDatabaseTest`.
  3. Verify `InvoicePdfGenerator` Share/View PDF on Android 13 (add `ClipData` / `ActivityNotFoundException` safety if needed).
  4. Verify GitHub remote push of the `b5a9a5e` checkpoint.
- **Dependencies:** Physical Redmi Android 13 device, Firebase CLI auth (`firebase login`), GitHub auth (`gh auth login`).
- **Files Likely to Change:** None required for CSV/Sync unless live device verification uncovers edge cases; `DEVELOPMENT_STATUS.md` after verification.
- **Database Implications:** None (`KiranaDatabase` stays `v4`).
- **Risks:** Live Firestore may already have a conflicting `shops/{shopId}` document from earlier testing; MIUI USB install restrictions.
- **Tests & Definition of Done:**
  - `CsvExportInstrumentedTest` and `KiranaDatabaseTest` execute and pass on Redmi Android 13.
  - CSV export opens Sharesheet without crashing.
  - `Sync Cloud Shop` succeeds on `omd-kirana` with zero `PERMISSION_DENIED` loops in `logcat`.

---

## Phase 1 — Smart Product Catalogue & Held Bills
- **Scope:**
  1. Add `ProductAliasEntity` (`product_aliases`) for spoken Hindi/Marathi/Hinglish/English nicknames.
  2. Add multi-bill Hold / Park & Resume support (e.g., `HeldBillEntity` or draft `SaleEntity` queue) replacing single-cart `SharedPreferences` limitation.
  3. Improve variant quick-pick UI and alias management in `ProductDetailAndFormScreens.kt`.
- **Dependencies:** Phase 0 complete.
- **Files Likely to Change:** `CatalogEntities.kt`, `KiranaDatabase.kt` (`MIGRATION_4_5`), `ProductDao.kt`, `InventoryRepository.kt`, `BackupManager.kt`, `BillingViewModel.kt`, `BillingScreen.kt`.
- **Database Implications:** Non-destructive `MIGRATION_4_5` + `5.json` schema export + `BackupManager` v5 update.
- **Risks:** Alias collision across variants (must reject duplicate normalized aliases per shop or route them cleanly to disambiguation).
- **Acceptance Criteria & DoD:** Migration `4→5` passes `MigrationTestHelper`; aliases resolve offline; multiple held bills survive app restart.

---

## Phase 2 — Voice Billing MVP
- **Scope:**
  1. Push-to-talk mic button on `BillingScreen` (`RECORD_AUDIO` runtime permission + fallback).
  2. Multilingual speech capture (`hi-IN`, `mr-IN`, `en-IN`) via Android `SpeechRecognizer` (on-device preferred when available, online optional).
  3. Deterministic `VoiceIntentParser` (numbers, Hindi/Marathi fractional idioms like *aadha/pav/dedh*, units, `ADD_ITEM`/`REMOVE_ITEM`/`UPDATE_QTY`).
  4. Local `VoiceProductMatcher` against `ProductEntity` + `ProductAliasEntity` with proposed confidence policy & variant disambiguation bottom sheet.
- **Dependencies:** Phase 1 (`ProductAliasEntity`).
- **Files Likely to Change:** `AndroidManifest.xml`, new `core/voice/` package, `BillingViewModel.kt`, `BillingScreen.kt`.
- **Database Implications:** Optional `VoiceCorrectionEntity` or deferred to Phase 6; voice settings fields in `AppSettingsEntity`.
- **Risks:** Background shop noise, mixed-language STT errors, regional accent variance.
- **Acceptance Criteria & DoD:** 50-phrase parser unit suite passes; zero auto-committed sales; zero AI-invented prices; ambiguous variants always prompt user.

---

## Phase 3 — Complete Shop Operations & Screen ViewModels
- **Scope:**
  1. Introduce dedicated ViewModels for `StockScreen`, `CustomersScreen`, `PurchasesAndSuppliersScreens`, `ReportsScreen`, and `SettingsScreen` for cleaner state isolation and testability.
  2. Enhance purchase price history, supplier statement sharing, and role-based UI gating (`OWNER/MANAGER/CASHIER/VIEWER`).
- **Dependencies:** Phase 1.
- **Files Likely to Change:** `feature/*` screens + new `*ViewModel.kt` files.
- **Database Implications:** None or minor indexes.
- **Risks:** Regressing working Compose flows during ViewModel extraction.
- **Acceptance Criteria & DoD:** All existing unit + instrumented tests pass; zero business logic in Composable lambdas.

---

## Phase 4 — Business Intelligence & Operational Reports
- **Scope:**
  1. Enhanced daily/weekly/monthly profit & margin reliability indicators, slow-moving/dead-stock report, and supplier payable aging.
  2. Exportable CSV reports for Inventory, Khata Outstanding, and Expenses alongside Sales CSV.
- **Dependencies:** Phase 3.
- **Files Likely to Change:** `SaleDao.kt`, `BusinessDao.kt`, `ReportsScreen.kt`, `CsvReportExporter.kt`.
- **Database Implications:** Read-only aggregate queries / indexes only.
- **Risks:** Slow queries on 5,000+ sales without proper `(shopId, createdAt)` index coverage.
- **Acceptance Criteria & DoD:** Reports render `< 200 ms` on 1,000+ products and 5,000+ sales; CSV tests pass for all report types.

---

## Phase 5 — Cloud Sync Verification, Google Sheets & Google Drive
- **Scope:**
  1. Two-device live Firestore sync validation (offline concurrent sales, stock conflict flagging, device revocation).
  2. Google OAuth (`play-services-auth` / Credential Manager + Android OAuth client in `google-services.json`).
  3. Real **Google Sheets** reporting integration (`ShopIntegrationEntity` + `SheetExportQueueEntity` + WorkManager) exporting Products, Stock, Sales, SaleItems, Purchases, Customers, Ledgers, Expenses, and DailyClosing tabs idempotently.
  4. Optional **Google Drive** encrypted `.omdbak` backup upload/restore.
- **Dependencies:** Phase 0 (live Firebase rules) & Google Cloud Console API enablement.
- **Files Likely to Change:** `app/build.gradle.kts`, `app/google-services.json`, `KiranaDatabase.kt` (`MIGRATION_5_6`), new `cloud/sheets/` and `cloud/drive/` packages, `SettingsScreen.kt`.
- **Database Implications:** Add `ShopIntegrationEntity` and `SheetExportQueueEntity`.
- **Risks:** OAuth consent verification, token expiry, duplicate row appends on retry.
- **Acceptance Criteria & DoD:** 2-device sync verified on physical phones; Sheets retry queue never duplicates rows on network drop.

---

## Phase 6 — Advanced Voice Assistant, Printing & Release Hardening
- **Scope:**
  1. Continuous bounded voice billing sessions with VAD & voice corrections (*"galat hai"*, *"ek kam karo"*).
  2. Voice commands for Khata payment lookup/drafting, stock checks, and expense drafts.
  3. Optional Bluetooth ESC/POS 58mm/80mm thermal receipt printing.
  4. Release signing, Play Integrity / Firebase App Check activation, R8 verification, and real-shop pilot.
- **Dependencies:** Phases 2 & 5.
- **Files Likely to Change:** `core/voice/`, new `feature/printing/`, `app/build.gradle.kts`.
- **Database Implications:** `VoiceCorrectionEntity` if adaptive ranking is enabled.
- **Risks:** Battery/thermal drain in continuous mic mode; Bluetooth printer vendor quirks.
- **Acceptance Criteria & DoD:** 7-day real-shop pilot completed with zero data/financial loss; release APK signed and smoke-tested.
