# OMD Kirana — Project Status Audit

**Audit Date:** 2026-12-29  
**Git Checkpoint:** `b5a9a5e` (`main`) — `checkpoint: preserve OMD Kirana before product specification`  
**Database Schema:** `KiranaDatabase` `version = 4` (23 entities, non-destructive migrations `1→2→3→4`)

---

## 1. Current Implementation Status Summary

| Capability | Status | Evidence / Notes |
|---|---|---|
| **Offline Room POS & Atomic Checkout** | **Already implemented** | `SalesRepository.executeAtomicCheckout` (`Mutex` + `withTransaction`), integer paise & milli-units |
| **Manual Billing & Payment Modes** | **Already implemented** | `BillingScreen`, `PaymentScreen` (Cash, UPI, Khata, Split, Partial, item/bill discounts) |
| **Barcode Scanner (CameraX + ML Kit)** | **Already implemented** | `BarcodeScannerScreen`, `BarcodeScanGate`, continuous billing preview + manual `Scan / Add (+1)` |
| **Product Hierarchy & Multiple Barcodes** | **Already implemented** | `BrandEntity` → `ProductFamilyEntity` → `ProductEntity` → `ProductBarcodeEntity` (`UNIQUE(shopId, barcode)`) |
| **Inventory, Khata, Purchases, Expenses, Reports** | **Already implemented** | Full local Room CRUD, immutable ledgers, stock movements, daily closing |
| **Local PDF Invoices & Encrypted Backups** | **Already implemented** | `InvoicePdfGenerator` (`PdfDocument`), `BackupManager` (AES-256-GCM `.omdbak`) |
| **CSV Report Export & Sharesheet** | **Implemented (unverified on device)** | `CsvReportExporter` + `ReportsScreen` fixed after Redmi crash; unit tests pass, device test blocked by MIUI install restriction |
| **Firebase Auth & Firestore Sync** | **Partially implemented** | Passes 6/6 Firestore emulator tests; live `omd-kirana` logcat showed `PERMISSION_DENIED` on `SyncWorker` (shop not yet bootstrapped live / rules deploy needed); 2-device sync untested |
| **Held / Resumed Bills** | **Partially implemented** | Single draft cart in `SharedPreferences`; multi-bill hold/resume not implemented |
| **Google Sheets & Google Drive Integrations** | **Not implemented** | `oauth_client: []` in `google-services.json`; `play-services-auth` unused; no Sheets/Drive APIs or queues |
| **Voice Engine & Voice Billing** | **Not implemented** | No `RECORD_AUDIO` permission, STT, NLP parser, or `ProductAliasEntity` |

---

## 2. Verified vs. Unverified Features

### Verified (Executed & Passed)
- `./gradlew testDebugUnitTest assembleDebug --no-daemon`: **PASSED** (`MoneyAndQuantityTest`, `BillingAndSyncUnitTest`, `BarcodeScanGateTest`, `CsvReportExporterTest`).
- Firestore Emulator Security Rules (`firestore-tests/firestore.rules.test.mjs`): **6 / 6 PASSED** (auth isolation, atomic owner bootstrap, safe retry, hijacker rejection, role enforcement, invalid `shopId` rejection).

### Compiled Only / Unverified on Physical Device
- `KiranaDatabaseTest` and `CsvExportInstrumentedTest` compiled cleanly (`app-debug-androidTest.apk`), but `connectedDebugAndroidTest` failed on Redmi Android 13 (`5b5046680e7d`) with `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`.
- Live `omd-kirana` Firebase bootstrap, two-device cloud sync, and post-fix CSV Sharesheet flow on the physical phone are **not yet verified**.

---

## 3. Known Bugs, Discrepancies & Technical Risks

1. **Live Firestore `PERMISSION_DENIED` on `SyncWorker`:** Observed in Redmi `logcat` (`shops/4926c687-57c6-4459-a872-418ede8e0b26/...`). Caused by live shop membership not yet bootstrapped on `omd-kirana` (or live deployed rules not matching local `firestore.rules`). `SyncWorker` was updated to halt early on `PERMISSION_DENIED`, pending device install & live verification.
2. **Google Sign-In vs. Email/Password:** Current UI (`SettingsScreen`, `OnboardingScreen`) only supports Firebase Email/Password, not Google OAuth.
3. **Architecture Discrepancy:** Only `BillingViewModel` uses `androidx.lifecycle.ViewModel`; other screens observe `AppContainer` repositories directly from Compose.
4. **No GitHub Remote Yet:** Local checkpoint `b5a9a5e` exists on `main`, but `origin` is not configured and `gh auth login` has not been run.
5. **Single Draft Cart Only:** Cannot park multiple simultaneous customer bills yet.

---

## 4. Recommended Immediate Next Task (Phase 0)

1. **Deploy Firestore Rules & Install Updated Debug APK on Redmi:**
   - Run `firebase login && firebase deploy --only firestore:rules --project omd-kirana`
   - Unlock Redmi phone, allow MIUI USB install, and run `./gradlew installDebug --no-daemon`
   - Run `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.omdkirana.app.CsvExportInstrumentedTest --no-daemon`
2. **Verify on Device:**
   - Tap **Export CSV** on Reports screen → confirm Sharesheet opens cleanly without crashing.
   - Tap **Sync Cloud Shop** in Settings → confirm `Cloud shop verified & sync started.` with no `PERMISSION_DENIED` in `logcat`.
3. **Push GitHub Checkpoint:** Run `gh auth login` and push `main` (`b5a9a5e`) to GitHub before starting Phase 1 (`ProductAliasEntity` + Held Bills).
