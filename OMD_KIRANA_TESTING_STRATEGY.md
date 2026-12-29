# OMD Kirana — Testing Strategy

---

## 1. Current Test Reality (Verified vs. Compiled Only)

| Test Suite | Location | Status |
|---|---|---|
| `MoneyAndQuantityTest` | `app/src/test/...` | **Executed & Passed** (`./gradlew testDebugUnitTest`) |
| `BillingAndSyncUnitTest` | `app/src/test/...` | **Executed & Passed** (`./gradlew testDebugUnitTest`) |
| `BarcodeScanGateTest` | `app/src/test/...` | **Executed & Passed** (`./gradlew testDebugUnitTest`) |
| `CsvReportExporterTest` | `app/src/test/...` | **Executed & Passed** (`./gradlew testDebugUnitTest`) |
| `firestore.rules.test.mjs` | `firestore-tests/` | **Executed & Passed** (6/6 in Firestore Emulator) |
| `KiranaDatabaseTest` | `app/src/androidTest/...` | **Compiled Only** (blocked on Redmi by `INSTALL_FAILED_USER_RESTRICTED`) |
| `CsvExportInstrumentedTest` | `app/src/androidTest/...` | **Compiled Only** (blocked on Redmi by `INSTALL_FAILED_USER_RESTRICTED`) |

---

## 2. Test Layers & Coverage Plan

1. **Unit Tests (`src/test/`):** Money/paise math, quantity milli-unit conversions, CSV escaping, `BarcodeScanGate` thread safety, invoice numbering, role checks, `VoiceIntentParser`, and `VoiceProductMatcher`.
2. **Room DAO & Transaction Integrity Tests (`src/androidTest/`):** Atomic checkout rollback on invalid payment totals, concurrent `Mutex` checkout safety, `StockMovementEntity` ledger consistency, `CustomerLedgerEntity` & `SupplierLedgerEntity` invariants, safe product deletion.
3. **Migration Tests (`MigrationTestHelper`):** Non-destructive `1→2→3→4` (existing schemas `1.json`–`4.json`) and future `4→5`, `5→6` migrations verifying zero lost products, barcodes, or invoices.
4. **Offline Operation Tests:** Airplane-mode billing, barcode lookup, product creation, Khata updates, PDF generation, CSV export, and `sync_queue` persistence across process death.
5. **Firebase Emulator & Multi-Device Sync Tests:** Rules isolation (`firestore.rules.test.mjs`), idempotent push retries for immutable collections, incremental pull conflict flagging (`stockConflictFlag`), and 2-device physical sync.
6. **CSV & Google Sheets Export Tests:** Empty/normal/special-char/Unicode CSV, `FileProvider` URI & `ClipData`, Sheets queue deduplication, offline queuing, and retry recovery.
7. **Backup & Restore Tests:** Export + decrypt, wrong passphrase rejection, corrupted payload rejection, unsupported version rejection, and full hierarchy restore into a clean database.
8. **Physical Device, Performance & Battery Tests (Redmi Android 13+):** Startup time, 1,000-product search latency, CameraX lifecycle & flashlight, Marathi/Hindi text clipping, thermal/battery profiling during scanning and voice sessions.
9. **Real-Shop Pilot Testing:** Shadow-run in a live Kirana shop verifying daily closing accuracy, noisy-counter voice recognition, and zero lost bills.

---

## 3. Proposed Multilingual Voice Test Dataset (55 Phrases)

*(Proposed test cases for Phase 2 `VoiceIntentParser` + `VoiceProductMatcher`; voice engine is not yet implemented.)*

### A. Hindi (15 phrases)
1. `एक पारले जी पांच वाला` (Single packaged item + ₹5 variant)
2. `दो किलो चीनी दे दो` (Loose weight kg)
3. `आधा किलो तुअर दाल` (Fractional idiom `0.5 kg`)
4. `पाव किलो पोहा` (Fractional idiom `0.25 kg`)
5. `डेढ़ लीटर अमूल दूध` (Fractional `1.5 l`)
6. `ढाई सौ ग्राम चाय पत्ती` (`250 g` loose item)
7. `तीन मैगी और दो बिस्कुट` (Multi-item conjunction)
8. `सौ ग्राम जीरा` (`100 g`)
9. `एक सर्फ एक्सेल बड़ा पैक` (Brand + family + variant)
10. `चीनी हटाओ` (Remove item intent)
11. `दो नहीं तीन करो` (Correction / update quantity)
12. `दस रुपये डिस्काउंट दो` (Bill discount — requires confirmation)
13. `रमेश के खाते में लिखो` (Customer Khata selection)
14. `गलत है कैंसल करो` (Undo last voice action)
15. `पूरा बिल खाली करो` (Clear cart — requires confirmation)

### B. Marathi (15 phrases)
16. `दोन किलो साखर` (`2 kg` sugar)
17. `अर्धा किलो तूर डाळ` (`0.5 kg`)
18. `पाव किलो शेंगदाणे` (`0.25 kg`)
19. `दीड लिटर दूध` (`1.5 l`)
20. `एक पार्ले जी दहा वाला` (Variant ₹10)
21. `सव्वा किलो तांदूळ` (`1.25 kg`)
22. `पाऊण किलो बेसन` (`0.75 kg`)
23. `तीन साबण आणि एक तेल` (Multi-item Marathi `आणि`)
24. `साखर काढून टाका` (Remove item)
25. `दोन नाही चार पॅकेट करा` (Quantity correction)
26. `सुरेशच्या उधारीवर टाका` (Customer Khata)
27. `शंभर ग्रॅम काजू` (`100 g`)
28. `एक लक्स छोटा पॅक` (Small pack variant)
29. `चूक झाली मागचं रद्द करा` (Undo last item)
30. `पाच मिनिटं थांबा बिल होल्ड करा` (Hold bill intent)

### C. English (10 phrases)
31. `two packets parle g five rupees`
32. `one point five kg basmati rice`
33. `half litre sunflower oil`
34. `three bottles cold drink`
35. `remove maggi from bill`
36. `change sugar quantity to two kg`
37. `add customer patil`
38. `two hundred fifty grams tea powder`
39. `one surf excel family pack`
40. `undo last item`

### D. Mixed-Language & Difficult Edge Cases (15 phrases)
41. `2 kilo sakhar ani ek Parle-G 10 wala` (Marathi + English + Hindi)
42. `aadha kg poha aur 1 Amul butter` (Hindi + English)
43. `Parle-G` (Ambiguous variant — ₹5 vs ₹10 vs Family pack → **must prompt**)
44. `chota pack` (Unclear product name → **must ask clarification**)
45. `kilo chini` (Unclear quantity → **default 1 or clarify, never guess 10**)
46. `ek sabun` (Similar product names: Lux/Lifebuoy/Santoor → **must disambiguate**)
47. `das rupaye wala biscuit` (Similar prices across brands → **must disambiguate**)
48. `ek dragon fruit jam` (Unknown product → **must offer Add Product / Manual Search**)
49. `Ramesh` (Ambiguous customer name when 2 Rameshes exist → **must show phone/area picker**)
50. `[horn/mixer noise] ... do kilo ...` (Background noise / partial transcript → **reject low confidence, allow retry**)
51. `Parle-G` followed immediately by `Parle-G` within 300ms callback (Repeated speech callback → **debounce/deduplicate**)
52. `do kilo aata... nahi teen kilo aata` (Self-correction mid-utterance)
53. `500 gram sugar` when catalog unit is `kg` (`0.5 kg` unit conversion)
54. `ek kilo tel aur ek litre doodh` (Weight vs volume unit preservation)
55. `Ramesh ne 500 diye` (Phase 6 Khata payment draft — **must require confirmation**)

---

## 4. Measurable Acceptance Criteria (Targets)
- **Unit & Migration Suites:** 100% pass rate on every build.
- **Financial & Sync Invariants:** 0 duplicate invoices, 0 lost offline bills, 0 floating-point rounding drift.
- **Voice Safety (Target):** 0 auto-committed bills, 0 AI-invented prices, 100% of ambiguous variant cases routed to disambiguation UI.
- **Performance (Target):** Local Room product search `< 100 ms`; checkout transaction `< 150 ms`; voice transcript-to-draft `< 150 ms`.
