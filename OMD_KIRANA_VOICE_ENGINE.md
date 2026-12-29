# OMD Kirana — Voice Engine Technical Specification

**Status:** **Not implemented** (0 audio/speech dependencies or `RECORD_AUDIO` permissions currently exist in the repository).  
**Target:** Voice-first billing and shop-assistant engine supporting Hindi (`hi`), Marathi (`mr`), English (`en`), and natural mixed-language code-switching (Hinglish / Marathish).

---

## 1. Design Goals & Non-Negotiable Safeguards

### 1.1 Safeguards
1. **AI/NLP must never invent product prices.** Prices are always read from `ProductEntity.sellingPricePaise` in local Room.
2. **AI/NLP must never silently choose ambiguous product variants.** If a spoken term matches multiple active variants (e.g., *Parle-G ₹5* vs *Parle-G ₹10*), the UI must prompt the shopkeeper to pick one.
3. **Speech recognition must never directly commit a sale.** Voice populates a reviewable draft cart; only explicit shopkeeper confirmation commits `SalesRepository.executeAtomicCheckout`.
4. **Deterministic calculations:** All totals, discounts, and fractional quantities use `MoneyUtils` (integer paise) and `QuantityUtils` (milli-units).
5. **Local catalog first:** Product matching runs against local Room data (`products`, `product_families`, `brands`, `product_aliases`).
6. **Unknown products require clarification:** Never auto-create fake products from unrecognized speech.
7. **Shared business logic:** Voice and manual billing feed the exact same `BillingViewModel` cart operations and `SalesRepository`.
8. **No mandatory cloud AI API for ordinary billing:** Basic billing must remain functional offline.

---

## 2. End-to-End Processing Pipeline

```mermaid
flowchart LR
    A[Voice Capture<br/>Push-to-Talk] --> B[Speech Recognition<br/>On-Device / Online STT]
    B --> C[Intent Parsing<br/>Add / Remove / Qty / Khata]
    C --> D[Entity Extraction<br/>Product, Variant, Qty, Unit]
    D --> E[Local Product Matching<br/>Room + Aliases + Fuzzy]
    E --> F{Ambiguous or<br/>Low Confidence?}
    F -- Yes --> G[Clarification Sheet<br/>Pick Variant / Confirm]
    F -- No --> H[Validation &<br/>Deterministic Calc]
    G --> H
    H --> I[Draft Cart Review]
    I --> J[Explicit Tap Checkout<br/>Room Transaction]
```

---

## 3. Speech Capture & Permissions

### 3.1 Capture Modes
- **Push-to-Talk (MVP — Phase 2):** Hold-to-speak or tap-to-start/stop mic button on `BillingScreen`. Minimizes battery drain, thermal load, and accidental background pickup.
- **Continuous Billing Session (Phase 6):** Bounded session mode with voice activity detection (VAD) and automatic idle timeout (e.g., 15 seconds of silence) to prevent battery drain.

### 3.2 Privacy & Microphone Permissions
- Declare `<uses-permission android:name="android.permission.RECORD_AUDIO" />` only when Voice MVP is implemented.
- Request runtime permission only when the shopkeeper taps the mic button, with a clear explanation in English/Marathi/Hindi and permanent-denial fallback to App Settings + manual billing.
- **Privacy:** Raw audio is never stored permanently or uploaded to third-party servers without explicit user consent.

---

## 4. Speech-to-Text (STT) Strategy

### 4.1 On-Device vs. Online Recognition
| Mode | Engine Options | Behavior |
|---|---|---|
| **Offline / Primary (Kirana-safe)** | Android `SpeechRecognizer` (on-device pack when available) / Vosk or Whisper-tiny-int8 (future evaluation) | Works without internet; zero per-request cost; lower latency for short item phrases. |
| **Online Fallback (Optional)** | Android cloud `SpeechRecognizer` when network is present | Better handling of rare vocabulary/code-switching when user enables online STT; never blocks offline billing. |

### 4.2 Multilingual & Code-Switching Handling
Indian Kirana speech routinely mixes languages in a single utterance:
- *"2 kilo sakhar ani ek Parle-G 10 wala"* (Marathi + English/Hindi)
- *"Aadha litre Amul doodh, 250 gram poha"* (Hindi + English)
- *"Ek Maggi family pack hatao"* (Correction)

**Normalization pipeline before parsing:**
1. Lowercase & Unicode normalization (Devanagari + Latin).
2. Devanagari/spoken number word → numeric mapping:
   - Hindi/Marathi: `ek/एक -> 1`, `do/don/दो/दोन -> 2`, `teen/तीन -> 3`, `char/चार -> 4`, `paach/पाच/पाँच -> 5`, `das/दस/दहा -> 10`.
   - Fractional idioms: `aadha/अर्धा/आधा -> 0.5`, `pav/पाव -> 0.25`, `pauna/पाऊण -> 0.75`, `dedh/दीड/डेढ़ -> 1.5`, `dhai/अडीच/ढाई -> 2.5`, `sava/सव्वा/सवा -> 1.25`.
3. Unit synonym normalization → `ProductUnits` constants:
   - `kg / kilo / किलो` → `kg`
   - `g / gm / gram / ग्राम` → `g` (or converted to `kg` if catalog item is stocked in `kg`: `250 g` → `250L` milli-kg when `ProductEntity.unit == "kg"`)
   - `l / ltr / litre / liter / लिटर / लीटर` → `l`
   - `ml / मिली` → `ml`
   - `pcs / piece / nag / नग / पीस` → `pcs`
   - `pkt / packet / pudi / पुडी / पैकेट` → `pkt`

---

## 5. Intent Classification & Slot Extraction

### 5.1 Supported Intents
1. **Billing Intents (Phase 2 MVP):**
   - `ADD_ITEM` (default when product + optional qty detected)
   - `REMOVE_ITEM` (*"hatao"*, *"nikalo"*, *"kadha"*, *"remove"*)
   - `UPDATE_QTY` (*"2 nahi 3 karo"*, *"change sugar to 1 kg"*)
   - `APPLY_DISCOUNT` (*"10 rupaye discount"*, *"5% off"*) — requires confirmation
   - `SELECT_CUSTOMER` (*"Ramesh ke naam pe"*, *"Ramesh Khata"*)
   - `CLEAR_CART` (always requires confirmation dialog)
2. **Shop Operations Intents (Phase 6):**
   - `RECORD_KHATA_PAYMENT` (*"Ramesh ne 500 diye"*)
   - `CHECK_STOCK` (*"Chini kitni bachi hai?"*)
   - `ADD_EXPENSE` (*"200 chai nasta kharch"*)
   - `ADD_PURCHASE` (opens prefilled purchase draft, never auto-commits)

### 5.2 Multi-Item Utterance Splitting
Split compound utterances on conjunctions and pauses (`aur`, `ani`, `आणि`, `और`, `and`, commas) before extracting `(quantity, unit, productQuery, variantHint)` per clause.

---

## 6. Local Product Matching & Ambiguity Resolution

### 6.1 Matching Order (Local Room)
1. **Exact Alias Match:** `ProductAliasEntity` (normalized spoken alias within `shopId`).
2. **Exact Name / Brand+Family+Variant Match:** `ProductDao.searchProducts`.
3. **Token Overlap + Phonetic/Fuzzy Match:** Handles common spelling variations (*"sakhar"* / *"shakkar"*, *"dudh"* / *"doodh"*, *"tel"* / *"tail"*).

### 6.2 Proposed Confidence Policy
*(Note: Thresholds below are proposed design targets to be tuned during Phase 2 & pilot testing; no verified accuracy metrics exist yet.)*

| Confidence Tier | Proposed Score Range | System Behavior |
|---|---|---|
| **High** | `>= 0.85` & single variant match | Add to draft cart with subtle toast/chip + undo action. |
| **Medium / Ambiguous** | `0.55 .. 0.84` OR multiple variants match | Do **not** add silently; show bottom-sheet picker with top 2–4 matching variants (showing name, pack size, price, stock). |
| **Low / Unknown** | `< 0.55` OR zero matches | Show *"Not found: '<spoken text>'"* with **Search Manually** and **Add New Product** actions. |

---

## 7. Voice Corrections & Failure Recovery
- **Undo / Voice Correction:** Every voice-added item displays a quick `Undo` / `-` / `Remove` chip; phrases like *"galat hai"*, *"cancel last"*, *"ek kam karo"* undo or decrement the last voice action.
- **Noisy Shop Environment:** Show partial/final transcript clearly so the shopkeeper can tap to edit or fall back to touch/barcode without losing the current cart.
- **Recognizer Error / Timeout:** Gracefully display a non-blocking retry prompt; never crash or block manual billing.

---

## 8. Performance Targets (Proposed)
- Mic tap to active listening: `< 300 ms`
- Local transcript parsing + Room matching: `< 150 ms` on mid-range Android (e.g., Redmi/Snapdragon 695 class)
- Zero main-thread database or audio-processing blocks.
