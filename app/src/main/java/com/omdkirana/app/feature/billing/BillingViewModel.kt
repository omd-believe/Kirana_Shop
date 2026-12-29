package com.omdkirana.app.feature.billing

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.HeldBillEntity
import com.omdkirana.app.core.database.entity.MasterCatalogEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.domain.CheckoutRequest
import com.omdkirana.app.core.domain.PaymentAllocation
import com.omdkirana.app.core.voice.SpokenPriceMode
import com.omdkirana.app.core.voice.VoiceBillingProcessor
import com.omdkirana.app.core.voice.VoiceResolution
import com.omdkirana.app.core.voice.VoiceResolutionIntentType
import com.omdkirana.app.core.voice.VoiceTranscriptGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class BillingUiState(
    val searchQuery: String = "",
    val cartItems: List<CartItem> = emptyList(),
    val discountPaise: Long = 0L,
    val selectedCustomer: CustomerEntity? = null,
    val unknownScannedBarcode: String? = null,
    val lastScanConfirmation: String? = null,
    val scannerPreviewProduct: ProductEntity? = null,
    val scannerPreviewUnknownBarcode: String? = null,
    val voiceStatusMessage: String? = null,
    val voicePendingDisambiguation: VoiceResolution.NeedsDisambiguation? = null,
    val voicePendingAmbiguousPrice: VoiceResolution.AmbiguousPrice? = null,
    val voiceUnknownQuery: String? = null,
    val lastTranscript: String? = null,
    val canUndo: Boolean = false,
    val isCheckingOut: Boolean = false,
    val checkoutError: String? = null
) {
    val subtotalPaise: Long get() = cartItems.sumOf { it.lineTotalPaise }
    val effectiveDiscountPaise: Long get() = discountPaise.coerceIn(0L, subtotalPaise)
    val grandTotalPaise: Long get() = (subtotalPaise - effectiveDiscountPaise).coerceAtLeast(0L)
    val hasUnpricedCustomItems: Boolean get() = cartItems.any { it.isCustomWalkIn && it.unitPricePaise <= 0L }
}

class BillingViewModel(
    private val container: AppContainer,
    appContext: Context? = null
) : ViewModel() {

    private val appCtx = appContext?.applicationContext
    private val prefs = appCtx?.getSharedPreferences("omd_kirana_draft_cart", Context.MODE_PRIVATE)
    private val voiceGate = VoiceTranscriptGate()
    private val _uiState = MutableStateFlow(loadDraftCart())
    val uiState: StateFlow<BillingUiState> = _uiState.asStateFlow()

    private var undoSnapshot: BillingUiState? = null
    private var lastAddedProduct: Pair<ProductEntity, Long>? = null

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun addProductToCart(
        product: ProductEntity,
        quantityMillis: Long = QuantityUtils.ONE_UNIT_MILLIS,
        overrideUnitPricePaise: Long? = null
    ) {
        undoSnapshot = _uiState.value
        lastAddedProduct = product to quantityMillis
        updateAndPersist { state ->
            val effectivePrice = overrideUnitPricePaise ?: product.sellingPricePaise
            val existing = state.cartItems.find { it.productId == product.id }
            val updated = if (existing != null) {
                state.cartItems.map { item ->
                    if (item.productId == product.id) {
                        item.copy(
                            quantityMillis = item.quantityMillis + quantityMillis,
                            unitPricePaise = overrideUnitPricePaise ?: item.unitPricePaise
                        )
                    } else item
                }
            } else {
                state.cartItems + CartItem(
                    productId = product.id,
                    name = product.name,
                    unit = product.unit,
                    unitPricePaise = effectivePrice,
                    purchasePricePaise = product.purchasePricePaise,
                    quantityMillis = quantityMillis
                )
            }
            state.copy(
                cartItems = updated,
                searchQuery = "",
                unknownScannedBarcode = null,
                canUndo = true
            )
        }
    }

    fun updateItemUnitPrice(productId: String, newUnitPricePaise: Long) {
        if (newUnitPricePaise < 0L) return
        undoSnapshot = _uiState.value
        updateAndPersist { state ->
            val updated = state.cartItems.map {
                if (it.productId == productId) it.copy(unitPricePaise = newUnitPricePaise) else it
            }
            state.copy(cartItems = updated, canUndo = true)
        }
    }

    fun undoLastAction() {
        val snap = undoSnapshot ?: return
        undoSnapshot = null
        updateAndPersist { snap.copy(canUndo = false, voiceStatusMessage = "Undid last change") }
    }

    fun repeatLastAddedProduct() {
        val (product, qty) = lastAddedProduct ?: return
        addProductToCart(product, qty)
    }

    fun holdCurrentBill(shopId: String, customLabel: String = "") {
        val state = _uiState.value
        if (state.cartItems.isEmpty()) return
        val label = customLabel.ifBlank {
            state.selectedCustomer?.name?.takeIf { it.isNotBlank() }
                ?: "${state.cartItems.first().name} (+${(state.cartItems.size - 1).coerceAtLeast(0)})"
        }
        val itemsJson = JSONArray().apply {
            state.cartItems.forEach { item ->
                put(JSONObject().apply {
                    put("productId", item.productId)
                    put("name", item.name)
                    put("unit", item.unit)
                    put("unitPricePaise", item.unitPricePaise)
                    put("purchasePricePaise", item.purchasePricePaise)
                    put("quantityMillis", item.quantityMillis)
                    put("discountPaise", item.discountPaise)
                    put("isCustomWalkIn", item.isCustomWalkIn)
                    put("masterCatalogId", item.masterCatalogId ?: JSONObject.NULL)
                })
            }
        }.toString()
        val held = HeldBillEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            label = label,
            customerId = state.selectedCustomer?.id,
            customerName = state.selectedCustomer?.name.orEmpty(),
            discountPaise = state.discountPaise,
            itemsJson = itemsJson
        )
        viewModelScope.launch {
            container.salesRepository.saveHeldBill(held)
            clearCart()
            _uiState.update { it.copy(voiceStatusMessage = "Bill held: $label") }
        }
    }

    fun resumeHeldBill(held: HeldBillEntity) {
        viewModelScope.launch {
            val arr = JSONArray(held.itemsJson)
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CartItem(
                            productId = obj.getString("productId"),
                            name = obj.getString("name"),
                            unit = obj.getString("unit"),
                            unitPricePaise = obj.getLong("unitPricePaise"),
                            purchasePricePaise = obj.optLong("purchasePricePaise", 0L),
                            quantityMillis = obj.getLong("quantityMillis"),
                            discountPaise = obj.optLong("discountPaise", 0L),
                            isCustomWalkIn = obj.optBoolean("isCustomWalkIn", false),
                            masterCatalogId = if (obj.isNull("masterCatalogId")) null else obj.optString("masterCatalogId").ifBlank { null }
                        )
                    )
                }
            }
            val cust = held.customerId?.let { container.customerRepository.getCustomerById(it) }
            container.salesRepository.deleteHeldBill(held.id)
            updateAndPersist {
                BillingUiState(
                    cartItems = mergeLines(items),
                    discountPaise = held.discountPaise,
                    selectedCustomer = cust,
                    voiceStatusMessage = "Resumed: ${held.label}"
                )
            }
        }
    }

    fun updateItemQuantityAndDiscount(
        productId: String,
        newQuantityMillis: Long,
        newDiscountPaise: Long
    ) {
        updateAndPersist { state ->
            val updated = if (newQuantityMillis <= 0L) {
                state.cartItems.filterNot { it.productId == productId }
            } else {
                state.cartItems.map {
                    if (it.productId == productId) {
                        it.copy(
                            quantityMillis = newQuantityMillis,
                            discountPaise = newDiscountPaise.coerceAtLeast(0L)
                        )
                    } else it
                }
            }
            state.copy(cartItems = updated)
        }
    }

    fun updateItemQuantity(productId: String, newQuantityMillis: Long) {
        updateAndPersist { state ->
            val updated = if (newQuantityMillis <= 0L) {
                state.cartItems.filterNot { it.productId == productId }
            } else {
                state.cartItems.map {
                    if (it.productId == productId) it.copy(quantityMillis = newQuantityMillis) else it
                }
            }
            state.copy(cartItems = updated)
        }
    }

    fun removeItem(productId: String) {
        updateAndPersist { state ->
            state.copy(cartItems = state.cartItems.filterNot { it.productId == productId })
        }
    }

    fun setDiscountPaise(discountPaise: Long) {
        updateAndPersist { it.copy(discountPaise = discountPaise.coerceAtLeast(0L)) }
    }

    fun selectCustomer(customer: CustomerEntity?) {
        _uiState.update { it.copy(selectedCustomer = customer) }
    }

    fun onBarcodeScanned(shopId: String, barcode: String) {
        viewModelScope.launch {
            val product = container.inventoryRepository.findByBarcode(shopId, barcode)
            if (product != null) {
                addProductToCart(product)
                _uiState.update { state ->
                    val inCart = state.cartItems.find { it.productId == product.id }
                    val qtyLabel = inCart?.let {
                        QuantityUtils.formatQuantity(it.quantityMillis, it.unit)
                    } ?: QuantityUtils.formatQuantity(QuantityUtils.ONE_UNIT_MILLIS, product.unit)
                    state.copy(lastScanConfirmation = "${product.name} ($qtyLabel)")
                }
            } else {
                _uiState.update {
                    it.copy(unknownScannedBarcode = barcode, lastScanConfirmation = null)
                }
            }
        }
    }

    fun addProductByIdToCart(productId: String) {
        viewModelScope.launch {
            container.inventoryRepository.getProductById(productId)?.let { product ->
                addProductToCart(product)
                _uiState.update { it.copy(lastScanConfirmation = "${product.name} added") }
            }
        }
    }

    fun clearScanConfirmation() {
        _uiState.update { it.copy(lastScanConfirmation = null) }
    }

    private var lastPreviewedBarcode: String? = null

    /**
     * Identifies a product from a live camera frame WITHOUT adding it to the cart.
     * The shopkeeper must tap the Scan / Add button to authorize adding +1.
     */
    fun previewBarcodeInScanner(shopId: String, barcode: String) {
        val clean = barcode.trim()
        if (clean.isEmpty() || clean == lastPreviewedBarcode) return
        lastPreviewedBarcode = clean

        viewModelScope.launch {
            val product = container.inventoryRepository.findByBarcode(shopId, clean)
            _uiState.update { state ->
                if (product != null) {
                    state.copy(
                        scannerPreviewProduct = product,
                        scannerPreviewUnknownBarcode = null
                    )
                } else {
                    state.copy(
                        scannerPreviewProduct = null,
                        scannerPreviewUnknownBarcode = clean
                    )
                }
            }
        }
    }

    fun authorizeAddPreviewedProduct() {
        val product = _uiState.value.scannerPreviewProduct ?: return
        addProductToCart(product, QuantityUtils.ONE_UNIT_MILLIS)
        _uiState.update { state ->
            val inCart = state.cartItems.find { it.productId == product.id }
            val qtyLabel = inCart?.let {
                QuantityUtils.formatQuantity(it.quantityMillis, it.unit)
            } ?: QuantityUtils.formatQuantity(QuantityUtils.ONE_UNIT_MILLIS, product.unit)
            state.copy(lastScanConfirmation = "${product.name} ($qtyLabel)")
        }
    }

    fun clearScannerPreview() {
        lastPreviewedBarcode = null
        _uiState.update {
            it.copy(scannerPreviewProduct = null, scannerPreviewUnknownBarcode = null)
        }
    }

    fun loadItemsFromSale(saleId: String, onLoaded: () -> Unit) {
        viewModelScope.launch {
            val details = container.salesRepository.getInvoiceDetails(saleId) ?: return@launch
            val items = details.items.map { si ->
                val currentProd = container.inventoryRepository.getProductById(si.productId)
                CartItem(
                    productId = si.productId,
                    name = currentProd?.name ?: si.productNameSnapshot,
                    unit = currentProd?.unit ?: si.unitSnapshot,
                    unitPricePaise = currentProd?.sellingPricePaise ?: si.unitPricePaiseSnapshot,
                    purchasePricePaise = currentProd?.purchasePricePaise ?: si.purchasePricePaiseSnapshot,
                    quantityMillis = si.quantityMillis
                )
            }
            updateAndPersist {
                BillingUiState(
                    cartItems = items,
                    lastScanConfirmation = "Loaded ${items.size} items from ${details.sale.invoiceNumber}"
                )
            }
            onLoaded()
        }
    }

    fun clearUnknownBarcode() {
        _uiState.update { it.copy(unknownScannedBarcode = null) }
    }

    fun addWalkInCustomItem(
        name: String,
        unit: String,
        unitPricePaise: Long,
        quantityMillis: Long = QuantityUtils.ONE_UNIT_MILLIS,
        masterCatalogId: String? = null
    ) {
        val cleanName = name.trim().ifBlank { "Walk-in Item" }
        undoSnapshot = _uiState.value
        updateAndPersist { state ->
            val id = if (masterCatalogId != null) "mc_$masterCatalogId" else "custom_${IdGenerator.newUuid()}"
            val line = CartItem(
                productId = id,
                name = cleanName,
                unit = unit,
                unitPricePaise = unitPricePaise.coerceAtLeast(0L),
                purchasePricePaise = 0L,
                quantityMillis = quantityMillis.coerceAtLeast(1L),
                isCustomWalkIn = true,
                masterCatalogId = masterCatalogId
            )
            // Cart rows are keyed by productId: a duplicate key crashes LazyColumn.
            val updated = mergeLines(state.cartItems + line)
            state.copy(cartItems = updated, searchQuery = "", canUndo = true)
        }
    }

    fun addCartItemToPurchaseList(shopId: String, cartItem: CartItem) {
        viewModelScope.launch {
            container.inventoryRepository.addToPurchaseList(
                shopId = shopId,
                productName = cartItem.name,
                quantityMillis = cartItem.quantityMillis,
                unit = cartItem.unit,
                estimatedUnitPricePaise = cartItem.unitPricePaise,
                masterCatalogId = cartItem.masterCatalogId
            )
            _uiState.update {
                it.copy(voiceStatusMessage = "Added \"${cartItem.name}\" to Purchase List")
            }
        }
    }

    fun saveWalkInItemToCatalog(shopId: String, cartItem: CartItem) {
        if (!cartItem.isCustomWalkIn) return
        viewModelScope.launch {
            runCatching {
                container.inventoryRepository.saveProduct(
                    shopId = shopId,
                    name = cartItem.name,
                    barcode = "",
                    categoryName = "General",
                    unit = cartItem.unit,
                    purchasePricePaise = 0L,
                    sellingPricePaise = cartItem.unitPricePaise,
                    initialStockMillis = 0L,
                    minStockMillis = 0L
                )
            }.onSuccess { savedProduct ->
                updateAndPersist { state ->
                    val updated = state.cartItems.map {
                        if (it.productId == cartItem.productId) {
                            it.copy(productId = savedProduct.id, isCustomWalkIn = false)
                        } else it
                    }
                    state.copy(
                        cartItems = updated,
                        voiceStatusMessage = "Saved \"${savedProduct.name}\" to catalog"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(voiceStatusMessage = "Could not save to catalog: ${err.localizedMessage}")
                }
            }
        }
    }

    fun clearCart() {
        appCtx?.let {
            GeminiSpeechEngine.clearAudioCache(it)
            com.omdkirana.app.core.voice.AudioRecorderHelper.clearDrafts(it)
        }
        undoSnapshot = null
        _uiState.value = BillingUiState()
        prefs?.edit()?.remove("draft")?.apply()
    }

    fun processVoiceTranscript(shopId: String, transcript: String) {
        if (!voiceGate.shouldProcess(transcript)) return
        viewModelScope.launch {
            val products = container.inventoryRepository.getAllActiveProductsOnce(shopId)
            val aliases = container.inventoryRepository.getAllAliasesOnce(shopId)
            val corrections = container.inventoryRepository.getAllVoiceCorrectionsOnce(shopId)
            val masterCatalog = container.inventoryRepository.getMasterCatalogOnce(appCtx)
            val resolutions = VoiceBillingProcessor.processTranscript(
                transcript = transcript,
                products = products,
                aliases = aliases,
                voiceCorrections = corrections,
                masterCatalog = masterCatalog
            )
            if (resolutions.isEmpty()) {
                _uiState.update {
                    it.copy(lastTranscript = transcript, voiceStatusMessage = "Could not parse items from \"$transcript\".")
                }
                return@launch
            }
            val messages = mutableListOf<String>()
            var pendingDisambig: VoiceResolution.NeedsDisambiguation? = null
            var pendingPrice: VoiceResolution.AmbiguousPrice? = null
            var unknownQuery: String? = null

            for (res in resolutions) {
                when (res) {
                    is VoiceResolution.AddToCart -> {
                        addProductToCart(res.product, res.quantityMillis, res.overrideUnitPricePaise)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.UpdateCartQuantity -> {
                        updateItemQuantity(res.product.id, res.quantityMillis)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.UpdateCartPrice -> {
                        updateItemUnitPrice(res.product.id, res.newUnitPricePaise)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.RemoveFromCart -> {
                        removeItem(res.product.id)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.NeedsDisambiguation -> {
                        if (pendingDisambig == null) pendingDisambig = res
                        else messages.add("Say again: ${res.query}")
                    }
                    is VoiceResolution.AmbiguousPrice -> {
                        if (pendingPrice == null) pendingPrice = res
                        else messages.add("Say again: ${res.product.name}")
                    }
                    is VoiceResolution.MasterCatalogItem -> {
                        addWalkInCustomItem(
                            name = res.item.canonicalName,
                            unit = res.unit,
                            unitPricePaise = res.unitPricePaise,
                            quantityMillis = res.quantityMillis,
                            masterCatalogId = res.item.id
                        )
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.WalkInCustomItem -> {
                        addWalkInCustomItem(
                            name = res.name,
                            unit = res.unit,
                            unitPricePaise = res.unitPricePaise,
                            quantityMillis = res.quantityMillis
                        )
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.UnknownProduct -> {
                        if (unknownQuery == null) unknownQuery = res.query
                        messages.add("Not found: ${res.query}")
                    }
                    is VoiceResolution.NotAdded -> {
                        messages.add(res.reason)
                    }
                    is VoiceResolution.UnitMismatch -> {
                        messages.add("${res.product.name} is sold in ${res.productUnit}, not ${res.requestedUnit}.")
                    }
                    is VoiceResolution.ApplyDiscount -> {
                        val sub = _uiState.value.subtotalPaise
                        val disc = res.amountPaise ?: res.percent?.let { (sub * it) / 100L } ?: 0L
                        setDiscountPaise(disc)
                        messages.add("Discount applied")
                    }
                    is VoiceResolution.SelectCustomer -> {
                        messages.add("Tap Customer chip to confirm \"${res.customerQuery}\"")
                    }
                    is VoiceResolution.SelectPayment -> {
                        messages.add("Proceed to Checkout to pay via ${res.method}")
                    }
                    VoiceResolution.UndoLast -> {
                        undoLastAction()
                        messages.add("Undid last action")
                    }
                    VoiceResolution.RepeatLast -> {
                        repeatLastAddedProduct()
                        messages.add("Repeated last item")
                    }
                    VoiceResolution.HoldBill -> {
                        holdCurrentBill(shopId)
                        messages.add("Held current bill")
                    }
                    VoiceResolution.ResumeBill -> {
                        messages.add("Tap Held Bills to resume")
                    }
                }
            }
            _uiState.update {
                it.copy(
                    lastTranscript = transcript,
                    voiceStatusMessage = messages.joinToString(" • ").ifBlank { null },
                    voicePendingDisambiguation = pendingDisambig,
                    voicePendingAmbiguousPrice = pendingPrice,
                    voiceUnknownQuery = unknownQuery
                )
            }
        }
    }

    fun resolveVoiceDisambiguation(shopId: String, product: ProductEntity) {
        val pending = _uiState.value.voicePendingDisambiguation ?: return
        val convertedMillis = QuantityUtils.convertToProductUnitMillis(
            quantityMillis = pending.quantityMillis,
            fromUnit = pending.requestedUnit,
            toUnit = product.unit
        )
        if (convertedMillis == null) {
            _uiState.update {
                it.copy(
                    voicePendingDisambiguation = null,
                    voiceStatusMessage = "${product.name} is sold in ${product.unit}, not ${pending.requestedUnit}."
                )
            }
            return
        }
        val spoken = pending.spokenPricePaise
        if (spoken != null && pending.spokenPriceMode == SpokenPriceMode.AMBIGUOUS &&
            convertedMillis != QuantityUtils.ONE_UNIT_MILLIS
        ) {
            _uiState.update {
                it.copy(
                    voicePendingDisambiguation = null,
                    voicePendingAmbiguousPrice = VoiceResolution.AmbiguousPrice(product, convertedMillis, spoken)
                )
            }
            return
        }
        val unitPrice = if (spoken != null && pending.spokenPriceMode == SpokenPriceMode.TOTAL) {
            (spoken * 1000L) / convertedMillis.coerceAtLeast(1L)
        } else spoken
        viewModelScope.launch {
            container.inventoryRepository.recordConfirmedVoiceCorrection(shopId, pending.query, product.id)
        }
        when (pending.intentType) {
            VoiceResolutionIntentType.ADD -> {
                addProductToCart(product, convertedMillis, unitPrice)
                _uiState.update {
                    it.copy(
                        voicePendingDisambiguation = null,
                        voiceStatusMessage = "Added ${QuantityUtils.formatQuantity(convertedMillis, product.unit)} ${product.name}"
                    )
                }
            }
            VoiceResolutionIntentType.UPDATE_QTY -> {
                updateItemQuantity(product.id, convertedMillis)
                _uiState.update {
                    it.copy(
                        voicePendingDisambiguation = null,
                        voiceStatusMessage = "Set ${product.name} → ${QuantityUtils.formatQuantity(convertedMillis, product.unit)}"
                    )
                }
            }
            VoiceResolutionIntentType.REMOVE -> {
                removeItem(product.id)
                _uiState.update {
                    it.copy(
                        voicePendingDisambiguation = null,
                        voiceStatusMessage = "Removed ${product.name}"
                    )
                }
            }
        }
    }

    fun resolveMasterDisambiguation(item: MasterCatalogEntity) {
        val pending = _uiState.value.voicePendingDisambiguation ?: return
        val fitted = VoiceBillingProcessor.masterQuantity(item, pending.quantityMillis, pending.requestedUnit)
        val convertedMillis = fitted?.first
        val unit = fitted?.second ?: item.defaultUnit
        val spoken = pending.spokenPricePaise?.takeIf { it > 0L }
        val unclearPrice = spoken != null && pending.spokenPriceMode == SpokenPriceMode.AMBIGUOUS &&
            convertedMillis != QuantityUtils.ONE_UNIT_MILLIS
        if (convertedMillis == null || unclearPrice) {
            _uiState.update {
                it.copy(
                    voicePendingDisambiguation = null,
                    voiceStatusMessage = "Not added: check unit/price for ${item.canonicalName}"
                )
            }
            return
        }
        val unitPrice = when {
            spoken == null -> item.defaultPricePaise
            pending.spokenPriceMode == SpokenPriceMode.TOTAL -> (spoken * 1000L) / convertedMillis.coerceAtLeast(1L)
            else -> spoken
        }
        addWalkInCustomItem(
            name = item.canonicalName,
            unit = unit,
            unitPricePaise = unitPrice,
            quantityMillis = convertedMillis,
            masterCatalogId = item.id
        )
        _uiState.update {
            it.copy(
                voicePendingDisambiguation = null,
                voiceStatusMessage = "Added ${QuantityUtils.formatQuantity(convertedMillis, unit)} ${item.canonicalName}"
            )
        }
    }

    fun resolveAmbiguousPrice(isPerUnit: Boolean) {
        val pending = _uiState.value.voicePendingAmbiguousPrice ?: return
        val unitPrice = if (isPerUnit) {
            pending.spokenAmountPaise
        } else {
            (pending.spokenAmountPaise * 1000L) / pending.quantityMillis.coerceAtLeast(1L)
        }
        addProductToCart(pending.product, pending.quantityMillis, overrideUnitPricePaise = unitPrice)
        _uiState.update {
            it.copy(
                voicePendingAmbiguousPrice = null,
                voiceStatusMessage = "Added ${QuantityUtils.formatQuantity(pending.quantityMillis, pending.product.unit)} ${pending.product.name}"
            )
        }
    }

    fun dismissVoicePrompts() {
        _uiState.update {
            it.copy(
                voiceStatusMessage = null,
                voicePendingDisambiguation = null,
                voicePendingAmbiguousPrice = null,
                voiceUnknownQuery = null
            )
        }
    }

    fun completeCheckout(
        shopId: String,
        userId: String,
        deviceId: String,
        payments: List<PaymentAllocation>,
        creditPaise: Long,
        onSuccess: (String) -> Unit
    ) {
        val state = _uiState.value
        if (state.cartItems.isEmpty() || state.isCheckingOut) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingOut = true, checkoutError = null) }
            try {
                val sale = container.salesRepository.completeCheckout(
                    CheckoutRequest(
                        shopId = shopId,
                        userId = userId,
                        deviceId = deviceId,
                        customerId = state.selectedCustomer?.id,
                        customerName = state.selectedCustomer?.name.orEmpty(),
                        items = state.cartItems,
                        discountPaise = state.effectiveDiscountPaise,
                        payments = payments,
                        creditPaise = creditPaise
                    )
                )
                container.syncCoordinator.enqueueImmediateSync()
                clearCart()
                onSuccess(sale.id)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isCheckingOut = false, checkoutError = e.message ?: "Checkout failed")
                }
            }
        }
    }

    private fun mergeLines(items: List<CartItem>): List<CartItem> =
        items.groupBy { it.productId }.values.map { same ->
            same.last().copy(
                quantityMillis = same.sumOf { it.quantityMillis },
                discountPaise = same.sumOf { it.discountPaise }
            )
        }

    private inline fun updateAndPersist(transform: (BillingUiState) -> BillingUiState) {
        _uiState.update(transform)
        saveDraftCart(_uiState.value)
    }

    private fun saveDraftCart(state: BillingUiState) {
        val p = prefs ?: return
        if (state.cartItems.isEmpty()) {
            p.edit().remove("draft").apply()
            return
        }
        val json = JSONObject().apply {
            put("discountPaise", state.discountPaise)
            put("items", JSONArray().apply {
                state.cartItems.forEach { item ->
                    put(JSONObject().apply {
                        put("productId", item.productId)
                        put("name", item.name)
                        put("unit", item.unit)
                        put("unitPricePaise", item.unitPricePaise)
                        put("purchasePricePaise", item.purchasePricePaise)
                        put("quantityMillis", item.quantityMillis)
                        put("discountPaise", item.discountPaise)
                        put("isCustomWalkIn", item.isCustomWalkIn)
                        put("masterCatalogId", item.masterCatalogId ?: JSONObject.NULL)
                    })
                }
            })
        }.toString()
        p.edit().putString("draft", json).apply()
    }

    private fun loadDraftCart(): BillingUiState {
        val raw = prefs?.getString("draft", null) ?: return BillingUiState()
        return try {
            val json = JSONObject(raw)
            val discount = json.optLong("discountPaise", 0L)
            val arr = json.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CartItem(
                            productId = obj.getString("productId"),
                            name = obj.getString("name"),
                            unit = obj.getString("unit"),
                            unitPricePaise = obj.getLong("unitPricePaise"),
                            purchasePricePaise = obj.optLong("purchasePricePaise", 0L),
                            quantityMillis = obj.getLong("quantityMillis"),
                            discountPaise = obj.optLong("discountPaise", 0L),
                            isCustomWalkIn = obj.optBoolean("isCustomWalkIn", false),
                            masterCatalogId = if (obj.isNull("masterCatalogId")) null else obj.optString("masterCatalogId").ifBlank { null }
                        )
                    )
                }
            }
            BillingUiState(cartItems = mergeLines(items), discountPaise = discount)
        } catch (_: Exception) {
            BillingUiState()
        }
    }

    class Factory(
        private val container: AppContainer,
        private val appContext: Context? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BillingViewModel(container, appContext) as T
    }
}
