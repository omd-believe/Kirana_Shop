package com.omdkirana.app.feature.billing

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.domain.CheckoutRequest
import com.omdkirana.app.core.domain.PaymentAllocation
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
    val voiceUnknownQuery: String? = null,
    val isCheckingOut: Boolean = false,
    val checkoutError: String? = null
) {
    val subtotalPaise: Long get() = cartItems.sumOf { it.lineTotalPaise }
    val effectiveDiscountPaise: Long get() = discountPaise.coerceIn(0L, subtotalPaise)
    val grandTotalPaise: Long get() = (subtotalPaise - effectiveDiscountPaise).coerceAtLeast(0L)
}

class BillingViewModel(
    private val container: AppContainer,
    appContext: Context? = null
) : ViewModel() {

    private val prefs = appContext?.getSharedPreferences("omd_kirana_draft_cart", Context.MODE_PRIVATE)
    private val voiceGate = VoiceTranscriptGate()
    private val _uiState = MutableStateFlow(loadDraftCart())
    val uiState: StateFlow<BillingUiState> = _uiState.asStateFlow()

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun addProductToCart(product: ProductEntity, quantityMillis: Long = QuantityUtils.ONE_UNIT_MILLIS) {
        updateAndPersist { state ->
            val existing = state.cartItems.find { it.productId == product.id }
            val updated = if (existing != null) {
                state.cartItems.map { item ->
                    if (item.productId == product.id) {
                        item.copy(quantityMillis = item.quantityMillis + quantityMillis)
                    } else item
                }
            } else {
                state.cartItems + CartItem(
                    productId = product.id,
                    name = product.name,
                    unit = product.unit,
                    unitPricePaise = product.sellingPricePaise,
                    purchasePricePaise = product.purchasePricePaise,
                    quantityMillis = quantityMillis
                )
            }
            state.copy(cartItems = updated, searchQuery = "", unknownScannedBarcode = null)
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

    fun clearCart() {
        _uiState.value = BillingUiState()
        prefs?.edit()?.remove("draft")?.apply()
    }

    fun processVoiceTranscript(shopId: String, transcript: String) {
        if (!voiceGate.shouldProcess(transcript)) return
        viewModelScope.launch {
            val products = container.inventoryRepository.getAllActiveProductsOnce(shopId)
            val aliases = container.inventoryRepository.getAllAliasesOnce(shopId)
            val resolutions = VoiceBillingProcessor.processTranscript(transcript, products, aliases)
            if (resolutions.isEmpty()) {
                _uiState.update { it.copy(voiceStatusMessage = "Could not parse items from \"$transcript\".") }
                return@launch
            }
            val messages = mutableListOf<String>()
            var pendingDisambig: VoiceResolution.NeedsDisambiguation? = null
            var unknownQuery: String? = null

            for (res in resolutions) {
                when (res) {
                    is VoiceResolution.AddToCart -> {
                        addProductToCart(res.product, res.quantityMillis)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.UpdateCartQuantity -> {
                        updateItemQuantity(res.product.id, res.quantityMillis)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.RemoveFromCart -> {
                        removeItem(res.product.id)
                        messages.add(res.displayMessage)
                    }
                    is VoiceResolution.NeedsDisambiguation -> {
                        if (pendingDisambig == null) pendingDisambig = res
                    }
                    is VoiceResolution.UnknownProduct -> {
                        if (unknownQuery == null) unknownQuery = res.query
                        messages.add("Not found: ${res.query}")
                    }
                    is VoiceResolution.UnitMismatch -> {
                        messages.add("${res.product.name} is sold in ${res.productUnit}, not ${res.requestedUnit}.")
                    }
                }
            }
            _uiState.update {
                it.copy(
                    voiceStatusMessage = messages.joinToString(" • ").ifBlank { null },
                    voicePendingDisambiguation = pendingDisambig,
                    voiceUnknownQuery = unknownQuery
                )
            }
        }
    }

    fun resolveVoiceDisambiguation(product: ProductEntity) {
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
        when (pending.intentType) {
            VoiceResolutionIntentType.ADD -> {
                addProductToCart(product, convertedMillis)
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

    fun dismissVoicePrompts() {
        _uiState.update {
            it.copy(
                voiceStatusMessage = null,
                voicePendingDisambiguation = null,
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
                            discountPaise = obj.optLong("discountPaise", 0L)
                        )
                    )
                }
            }
            BillingUiState(cartItems = items, discountPaise = discount)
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
