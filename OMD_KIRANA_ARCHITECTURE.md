# OMD Kirana — System Architecture Specification

**Package:** `com.omdkirana.app`  
**Pattern:** Offline-First Native Android (Compose + ViewModel/State + Repositories + Room + WorkManager)  
**Backend Policy:** Managed Firebase for multi-device sync; **no** custom Spring Boot, Node.js, or VPS backend.

---

## 1. Actual Implemented Architecture (Inspected)

### 1.1 Dependency Injection (`AppContainer.kt`)
`KiranaApplication` holds a manual singleton `AppContainer` exposing lazy instances:
- `database`: `KiranaDatabase` (Room `version = 4`, WAL mode)
- `shopRepository`: `ShopRepository(shopDao, businessDao)`
- `inventoryRepository`: `InventoryRepository(productDao, businessDao)`
- `salesRepository`: `SalesRepository(saleDao, shopDao)`
- `customerRepository`: `CustomerRepository(customerDao, businessDao)`
- `businessRepository`: `BusinessRepository(businessDao, saleDao)`
- `invoicePdfGenerator`: `InvoicePdfGenerator(appContext)`
- `authManager`: `FirebaseAuthManager(appContext)`
- `cloudGateway`: `FirebaseCloudSyncGateway(appContext)`
- `syncCoordinator`: `SyncCoordinator(appContext, database, cloudGateway)`
- `backupManager`: `BackupManager(appContext, database)`

### 1.2 UI & State Management Discrepancy
- **Implemented:** `BillingViewModel` extends `androidx.lifecycle.ViewModel`, manages `StateFlow<BillingUiState>`, persists a single draft cart in `SharedPreferences` (`omd_kirana_draft_cart`), and handles barcode preview/authorization (`BarcodeScanGate`).
- **Discrepancy vs. Strict MVVM:** Other screens (`HomeScreen`, `BillsScreen`, `StockScreen`, `CustomersScreen`, `ReportsScreen`, `SettingsScreen`, `OnboardingScreen`, `PurchasesAndSuppliersScreens`, `ExpensesScreen`) do **not** have dedicated `ViewModel` classes; they collect `Flow`s directly from `AppContainer` repositories via `remember` + `collectAsState` and launch writes via `rememberCoroutineScope()`.

### 1.3 Local Persistence, Backup, Export & Hardware
- **Room (`KiranaDatabase`):** 23 entities, 5 DAOs (`ShopDao`, `ProductDao`, `SaleDao`, `CustomerDao`, `BusinessDao`), explicit non-destructive migrations `1→2→3→4`.
- **Barcode Scanning (`BarcodeScannerScreen.kt`, `BarcodeScanGate.kt`):** CameraX `Preview` + `ImageAnalysis` + bundled Google ML Kit (`com.google.mlkit:barcode-scanning:17.2.0`), flashlight control, lifecycle cleanup, and `ScannerFallbackPanel`.
- **PDF Invoices (`InvoicePdfGenerator.kt`):** Local `android.graphics.pdf.PdfDocument` written to `filesDir/invoices/` and shared via `FileProvider` (`${applicationId}.fileprovider`).
- **CSV Export (`CsvReportExporter.kt`, `ReportsScreen.kt`):** UTF-8 RFC 4180 CSV written to `cacheDir/shared/` and shared via `FileProvider` + `Intent.ACTION_SEND`. *(Fixed in code after Redmi crash; physical-device test pending.)*
- **Encrypted Backup (`BackupManager.kt`):** AES-256-GCM + PBKDF2WithHmacSHA256 `.omdbak` files written to `filesDir/backups/`.

### 1.4 Cloud Sync & Auth (`FirebaseAuthManager`, `FirebaseCloudSyncGateway`, `SyncWorker`)
- **Auth:** Firebase Email/Password (`createUserWithEmailAndPassword`, `signInWithEmailAndPassword`, `signOut`) and atomic `WriteBatch` owner bootstrap (`shops/{shopId}` + `shops/{shopId}/users/{uid}`).
- **Sync (`SyncCoordinator` + `SyncWorker`):** WorkManager periodic (15 min) + immediate one-time sync (`NetworkType.CONNECTED`), exponential backoff. Pushes up to 50 `sync_queue` entries, stops early on `PERMISSION_DENIED`, and pulls incremental changes (`_syncedAt > cursor - 60s`) into Room inside `database.withTransaction`.

---

## 2. Target Architecture

```mermaid
flowchart TB
    subgraph UI["Compose UI Layer (Material 3)"]
        S1[Billing / Voice UI]
        S2[Stock / Catalog UI]
        S3[Khata / Reports / Settings UI]
    end

    subgraph INTERACTION["Interaction & ViewModel Layer"]
        VM1[BillingViewModel]
        VM2[VoiceSessionController<br/>Planned]
        VM3[Screen ViewModels<br/>Target Refactor]
    end

    subgraph DOMAIN["Domain / Business Services"]
        D1[MoneyUtils & QuantityUtils<br/>Integer Paise & Milli-Units]
        D2[VoiceIntentParser & Matcher<br/>Planned]
        D3[InvoicePdfGenerator & CsvReportExporter]
    end

    subgraph REPO["Repository Layer"]
        R1[SalesRepository<br/>Mutex + Atomic Checkout]
        R2[InventoryRepository]
        R3[CustomerRepository & BusinessRepository]
        R4[ShopRepository]
    end

    subgraph LOCAL["Local Source of Truth"]
        DB[(Room / SQLite<br/>KiranaDatabase v4+)]
        BAK[BackupManager<br/>AES-256-GCM .omdbak]
    end

    subgraph CLOUD["Optional Cloud & Device Integrations"]
        WM[WorkManager SyncWorker]
        FB[Firebase Auth & Cloud Firestore<br/>Multi-Device Sync]
        GS[Google Sheets API<br/>Planned Reporting Only]
        GD[Google Drive API<br/>Planned Backup Only]
        HW[Android APIs<br/>CameraX, ML Kit, Audio, Sharesheet]
    end

    UI --> INTERACTION
    INTERACTION --> DOMAIN
    INTERACTION --> REPO
    DOMAIN --> REPO
    REPO --> DB
    DB --> WM --> FB
    REPO --> BAK
    BAK -. Planned .-> GD
    DB -. Planned .-> GS
    UI --> HW
```

---

## 3. Layer Responsibilities & Error Boundaries

1. **Compose UI Layer:** Stateless rendering of `UiState`, 48dp+ touch targets, Marathi/Hindi/English string resources, zero direct SQL or network calls.
2. **Interaction / ViewModel Layer:** Holds `StateFlow` across configuration changes, coordinates `BarcodeScanGate`, `VoiceSessionController` (planned), and user confirmations.
3. **Domain / Business Services:** Pure deterministic Kotlin (`MoneyUtils`, `QuantityUtils`, `CsvReportExporter`, planned `VoiceIntentParser` / `ProductMatcher`). No side effects on Room without repository calls.
4. **Repository Layer:** Enforces financial invariants (`paid + credit == total`), `Mutex` + `withTransaction` atomicity, and `SyncQueueEntity` enqueueing on every mutating transaction.
5. **Room / SQLite:** Primary source of truth. **All billing and inventory operations succeed offline.**
6. **Cloud & Export Boundaries:**
   - **Firebase Firestore:** Multi-device sync only; `PERMISSION_DENIED` or offline errors never block local POS and never drop `sync_queue` entries.
   - **Google Sheets (Planned):** Reporting/export only via a dedicated `SheetExportQueueEntity` + WorkManager; never part of checkout critical path.
   - **Google Drive (Planned):** Encrypted `.omdbak` backup upload/restore only.
