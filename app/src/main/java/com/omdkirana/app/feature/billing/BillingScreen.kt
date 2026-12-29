package com.omdkirana.app.feature.billing

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Discount
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.ui.components.BarcodeScanButton
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.ProductCard
import com.omdkirana.app.core.ui.components.QuantitySelector
import com.omdkirana.app.core.ui.components.SearchBar
import com.omdkirana.app.core.ui.theme.AmberAccent
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen

@Composable
fun BillingScreen(
    container: AppContainer,
    shopId: String,
    viewModel: BillingViewModel,
    onOpenScanner: () -> Unit,
    onAddUnknownProduct: (String) -> Unit,
    onProceedToPayment: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val products by remember(shopId, state.searchQuery) {
        container.inventoryRepository.searchProducts(shopId, state.searchQuery)
    }.collectAsState(initial = emptyList())

    var editingQtyItem by remember { mutableStateOf<CartItem?>(null) }
    var showDiscountDialog by remember { mutableStateOf(false) }
    var showCustomerDialog by remember { mutableStateOf(false) }
    var showQuickAddCustomer by remember { mutableStateOf(false) }
    var showClearCartConfirm by remember { mutableStateOf(false) }
    var showHeldBillsDialog by remember { mutableStateOf(false) }
    var linkBarcodeTargetCode by remember { mutableStateOf<String?>(null) }
    var isVoiceListening by remember { mutableStateOf(false) }
    var voicePartialText by remember { mutableStateOf<String?>(null) }
    var voiceErrorText by remember { mutableStateOf<String?>(null) }
    var speechLangTag by remember { mutableStateOf("hi-IN") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val heldBills by remember(shopId) {
        container.salesRepository.observeHeldBills(shopId)
    }.collectAsState(initial = emptyList())

    val systemSpeechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isVoiceListening = false
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                voiceErrorText = null
                viewModel.processVoiceTranscript(shopId, spoken)
            }
        }
    }

    val speechHelper = remember(shopId) {
        AndroidSpeechHelper(
            context = context,
            onListeningChanged = { isVoiceListening = it },
            onPartialResult = { voicePartialText = it },
            onFinalResult = { finalText ->
                voicePartialText = null
                voiceErrorText = null
                viewModel.processVoiceTranscript(shopId, finalText)
            },
            onError = { err ->
                voicePartialText = null
                voiceErrorText = err
            },
            onLaunchSystemSpeechIntent = { intent ->
                runCatching { systemSpeechLauncher.launch(intent) }
                    .onFailure {
                        voiceErrorText = "Speech recognition unavailable on this device. Use search or barcode."
                    }
            }
        )
    }

    DisposableEffect(speechHelper) {
        onDispose { speechHelper.stopListening() }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceErrorText = null
            speechHelper.startListening(speechLangTag)
        } else {
            voiceErrorText = "Microphone permission denied. Use search or barcode scanning."
        }
    }

    val customers by remember(shopId, showCustomerDialog) {
        if (showCustomerDialog) container.customerRepository.observeCustomers(shopId)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        // TOP: Search + Barcode Scanner
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.nav_new_bill),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (state.canUndo) {
                            IconButton(onClick = viewModel::undoLastAction) {
                                Icon(Icons.Default.Undo, contentDescription = "Undo")
                            }
                        }
                        if (state.cartItems.isNotEmpty() || heldBills.isNotEmpty()) {
                            TextButton(onClick = {
                                if (state.cartItems.isNotEmpty() && heldBills.isEmpty()) {
                                    viewModel.holdCurrentBill(shopId)
                                } else {
                                    showHeldBillsDialog = true
                                }
                            }) {
                                Icon(Icons.Default.PauseCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (heldBills.isNotEmpty()) "Held (${heldBills.size})" else "Hold")
                            }
                        }
                        if (state.cartItems.isNotEmpty()) {
                            IconButton(onClick = { showClearCartConfirm = true }) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.clear_cart),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        TextButton(onClick = { showCustomerDialog = true }) {
                            Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = state.selectedCustomer?.name ?: stringResource(R.string.customer_optional),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchBar(
                        query = state.searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        placeholder = stringResource(R.string.search_products_hint),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isVoiceListening) MaterialTheme.colorScheme.errorContainer else SoftGreen
                    ) {
                        IconButton(
                            onClick = {
                                if (isVoiceListening) {
                                    speechHelper.stopListening()
                                } else {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        voiceErrorText = null
                                        speechHelper.startListening(speechLangTag)
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (isVoiceListening) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isVoiceListening) "Stop listening" else "Voice billing",
                                tint = if (isVoiceListening) MaterialTheme.colorScheme.error else DeepGreen
                            )
                        }
                    }
                    BarcodeScanButton(onClick = onOpenScanner)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Voice listening / draft / fallback banner
        if (isVoiceListening || voicePartialText != null || voiceErrorText != null || state.voiceStatusMessage != null) {
            Surface(
                color = if (voiceErrorText != null) MaterialTheme.colorScheme.errorContainer else SoftGreen,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val bannerText = when {
                        isVoiceListening -> "Listening… ${voicePartialText.orEmpty()}"
                        voiceErrorText != null -> voiceErrorText!!
                        else -> state.voiceStatusMessage.orEmpty()
                    }
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (voiceErrorText != null) MaterialTheme.colorScheme.onErrorContainer else DeepGreen,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isVoiceListening) {
                        TextButton(onClick = {
                            voiceErrorText = null
                            state.voiceUnknownQuery?.let { q -> viewModel.updateSearchQuery(q) }
                            viewModel.dismissVoicePrompts()
                        }) {
                            Text(if (state.voiceUnknownQuery != null) "Search" else stringResource(R.string.ok))
                        }
                    }
                }
            }
        }

        state.voicePendingDisambiguation?.let { pending ->
            AlertDialog(
                onDismissRequest = viewModel::dismissVoicePrompts,
                title = { Text("Select Variant") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pending.reason, style = MaterialTheme.typography.bodySmall)
                        pending.candidates.forEach { candidate ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.resolveVoiceDisambiguation(shopId, candidate) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(candidate.name, style = MaterialTheme.typography.titleSmall)
                                        val meta = listOf(candidate.variantLabel, candidate.unit)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    MoneyText(paise = candidate.sellingPricePaise, style = MaterialTheme.typography.titleSmall, color = DeepGreen)
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = viewModel::dismissVoicePrompts) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        // Ambiguous spoken price dialog (per-unit vs total)
        state.voicePendingAmbiguousPrice?.let { priceReq ->
            val rupeeStr = MoneyUtils.formatPaise(priceReq.spokenAmountPaise)
            val qtyStr = QuantityUtils.formatQuantity(priceReq.quantityMillis, priceReq.product.unit)
            AlertDialog(
                onDismissRequest = viewModel::dismissVoicePrompts,
                title = { Text("Clarify Price") },
                text = {
                    Text(
                        "You said $rupeeStr for $qtyStr ${priceReq.product.name}. Did you mean $rupeeStr per ${priceReq.product.unit} or $rupeeStr total?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.resolveAmbiguousPrice(isPerUnit = true) }) {
                        Text("$rupeeStr / ${priceReq.product.unit}")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.resolveAmbiguousPrice(isPerUnit = false) }) {
                        Text("$rupeeStr Total")
                    }
                }
            )
        }

        // Held bills dialog (Hold current / Resume saved)
        if (showHeldBillsDialog) {
            AlertDialog(
                onDismissRequest = { showHeldBillsDialog = false },
                title = { Text("Held Bills (${heldBills.size})") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.cartItems.isNotEmpty()) {
                            TextButton(onClick = {
                                viewModel.holdCurrentBill(shopId)
                                showHeldBillsDialog = false
                            }) {
                                Text("+ Hold Current Cart")
                            }
                        }
                        if (heldBills.isEmpty()) {
                            Text("No held bills.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            heldBills.forEach { hb ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.resumeHeldBill(hb)
                                            showHeldBillsDialog = false
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(hb.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        Text("Resume", color = PrimaryGreen, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showHeldBillsDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        // Scan confirmation banner
        val scanConfirm = state.lastScanConfirmation
        if (scanConfirm != null) {
            Surface(
                color = SoftGreen,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "✓ $scanConfirm",
                        style = MaterialTheme.typography.labelLarge,
                        color = DeepGreen,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::clearScanConfirmation) {
                        Text(stringResource(R.string.ok), color = DeepGreen)
                    }
                }
            }
        }

        // Unknown barcode banner
        val unknownCode = state.unknownScannedBarcode
        if (unknownCode != null) {
            Surface(
                color = AmberAccent.copy(alpha = 0.2f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = stringResource(R.string.unknown_barcode_msg, unknownCode),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            viewModel.clearUnknownBarcode()
                            onAddUnknownProduct(unknownCode)
                        }) {
                            Text(stringResource(R.string.add_product), color = DeepGreen, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = {
                            linkBarcodeTargetCode = unknownCode
                        }) {
                            Text(stringResource(R.string.link_to_existing), color = PrimaryGreen, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = viewModel::clearUnknownBarcode) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
            }
        }

        // MIDDLE: Search results when typing, OR Cart items + quick pick
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.searchQuery.isNotBlank()) {
                items(products, key = { "search_${it.id}" }) { product ->
                    ProductCard(
                        product = product,
                        onClick = { viewModel.addProductToCart(product) }
                    )
                }
            } else {
                if (state.cartItems.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Default.AddShoppingCart,
                            title = stringResource(R.string.cart_empty_title),
                            subtitle = stringResource(R.string.cart_empty_subtitle)
                        )
                    }
                    if (products.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.quick_add_products),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        items(products.take(10), key = { "quick_${it.id}" }) { product ->
                            ProductCard(
                                product = product,
                                onClick = { viewModel.addProductToCart(product) }
                            )
                        }
                    }
                } else {
                    items(state.cartItems, key = { it.productId }) { item ->
                        CartItemRow(
                            item = item,
                            onDecrement = {
                                val step = if (ProductUnits.isFractionalUnit(item.unit)) 500L else 1000L
                                viewModel.updateItemQuantity(item.productId, item.quantityMillis - step)
                            },
                            onIncrement = {
                                val step = if (ProductUnits.isFractionalUnit(item.unit)) 500L else 1000L
                                viewModel.updateItemQuantity(item.productId, item.quantityMillis + step)
                            },
                            onEditQuantity = { editingQtyItem = item },
                            onRemove = { viewModel.removeItem(item.productId) }
                        )
                    }
                    if (products.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.quick_add_products),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        items(products.take(15), key = { "more_${it.id}" }) { product ->
                            ProductCard(
                                product = product,
                                onClick = { viewModel.addProductToCart(product) }
                            )
                        }
                    }
                }
            }
        }

        // BOTTOM: Totals & Checkout
        if (state.cartItems.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.subtotal), style = MaterialTheme.typography.bodyMedium)
                        MoneyText(paise = state.subtotalPaise, style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDiscountDialog = true }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Discount, contentDescription = null, modifier = Modifier.size(16.dp), tint = PrimaryGreen)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.discount), style = MaterialTheme.typography.bodyMedium, color = PrimaryGreen)
                        }
                        Text(
                            text = if (state.effectiveDiscountPaise > 0) "-${MoneyUtils.formatPaise(state.effectiveDiscountPaise)}" else "Add",
                            style = MaterialTheme.typography.labelLarge,
                            color = PrimaryGreen
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(stringResource(R.string.total), style = MaterialTheme.typography.labelMedium)
                            MoneyText(
                                paise = state.grandTotalPaise,
                                style = MaterialTheme.typography.headlineMedium,
                                color = DeepGreen
                            )
                        }
                        PrimaryButton(
                            text = stringResource(R.string.checkout_btn),
                            onClick = onProceedToPayment
                        )
                    }
                }
            }
        }
    }

    // Quantity & Item Discount Editor Dialog (supports fractional 0.5 kg, 1.25 kg etc.)
    editingQtyItem?.let { item ->
        var qtyText by remember(item.productId) {
            mutableStateOf(QuantityUtils.millisToInputString(item.quantityMillis))
        }
        var itemDiscountText by remember(item.productId) {
            mutableStateOf(
                if (item.discountPaise > 0L) MoneyUtils.paiseToInputString(item.discountPaise) else ""
            )
        }
        AlertDialog(
            onDismissRequest = { editingQtyItem = null },
            title = { Text("${item.name} (${item.unit})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text(stringResource(R.string.enter_quantity)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    if (ProductUnits.isFractionalUnit(item.unit)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("0.25", "0.5", "1", "1.25", "2").forEach { preset ->
                                Surface(
                                    onClick = { qtyText = preset },
                                    shape = RoundedCornerShape(8.dp),
                                    color = SoftGreen
                                ) {
                                    Text(
                                        text = preset,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = itemDiscountText,
                        onValueChange = { itemDiscountText = it },
                        label = { Text(stringResource(R.string.discount_amount_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val millis = QuantityUtils.parseQuantityToMillis(qtyText)
                    val disc = MoneyUtils.parseRupeesToPaise(itemDiscountText) ?: 0L
                    if (millis != null) {
                        viewModel.updateItemQuantityAndDiscount(item.productId, millis, disc)
                    }
                    editingQtyItem = null
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingQtyItem = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Discount Dialog
    if (showDiscountDialog) {
        var discountText by remember {
            mutableStateOf(
                if (state.discountPaise > 0) MoneyUtils.paiseToInputString(state.discountPaise) else ""
            )
        }
        AlertDialog(
            onDismissRequest = { showDiscountDialog = false },
            title = { Text(stringResource(R.string.discount)) },
            text = {
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text(stringResource(R.string.discount_amount_rupees)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val paise = MoneyUtils.parseRupeesToPaise(discountText) ?: 0L
                    viewModel.setDiscountPaise(paise)
                    showDiscountDialog = false
                }) {
                    Text(stringResource(R.string.apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscountDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Customer Picker Dialog
    if (showCustomerDialog) {
        AlertDialog(
            onDismissRequest = { showCustomerDialog = false },
            title = { Text(stringResource(R.string.select_customer)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        TextButton(onClick = {
                            viewModel.selectCustomer(null)
                            showCustomerDialog = false
                        }) {
                            Text(stringResource(R.string.walk_in_customer))
                        }
                    }
                    items(customers, key = { it.id }) { cust ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectCustomer(cust)
                                    showCustomerDialog = false
                                },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cust.name, style = MaterialTheme.typography.bodyLarge)
                                MoneyText(paise = cust.outstandingPaise)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCustomerDialog = false
                    showQuickAddCustomer = true
                }) {
                    Text(stringResource(R.string.add_customer))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomerDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    linkBarcodeTargetCode?.let { codeToLink ->
        var linkSearch by remember { mutableStateOf("") }
        var confirmTargetProduct by remember { mutableStateOf<com.omdkirana.app.core.database.entity.ProductEntity?>(null) }
        val matchingProds by remember(shopId, linkSearch) {
            container.inventoryRepository.searchProducts(shopId, linkSearch)
        }.collectAsState(initial = emptyList())

        AlertDialog(
            onDismissRequest = { linkBarcodeTargetCode = null },
            title = { Text(stringResource(R.string.link_barcode_title, codeToLink)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchBar(
                        query = linkSearch,
                        onQueryChange = { linkSearch = it },
                        placeholder = stringResource(R.string.search_products_hint)
                    )
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(matchingProds, key = { "link_${it.id}" }) { prod ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmTargetProduct = prod },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.bodyLarge)
                                        val variantInfo = listOfNotNull(
                                            prod.variantLabel.takeIf { it.isNotBlank() },
                                            prod.unit
                                        ).joinToString(" • ")
                                        Text(variantInfo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    MoneyText(paise = prod.sellingPricePaise)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { linkBarcodeTargetCode = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )

        confirmTargetProduct?.let { target ->
            AlertDialog(
                onDismissRequest = { confirmTargetProduct = null },
                title = { Text(stringResource(R.string.confirm_add_barcode_title)) },
                text = { Text(stringResource(R.string.confirm_add_barcode_message, codeToLink, target.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                container.inventoryRepository.addBarcodeAlias(shopId, target.id, codeToLink)
                                viewModel.addProductToCart(target)
                            } catch (_: Exception) {
                            }
                            confirmTargetProduct = null
                            linkBarcodeTargetCode = null
                        }
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmTargetProduct = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }

    if (showClearCartConfirm) {
        com.omdkirana.app.core.ui.components.ConfirmationDialog(
            title = stringResource(R.string.clear_cart),
            message = stringResource(R.string.clear_cart_message),
            confirmText = stringResource(R.string.clear_cart),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showClearCartConfirm = false
                viewModel.clearCart()
            },
            onDismiss = { showClearCartConfirm = false }
        )
    }

    if (showQuickAddCustomer) {
        var cName by remember { mutableStateOf("") }
        var cPhone by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showQuickAddCustomer = false },
            title = { Text(stringResource(R.string.add_customer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cName,
                        onValueChange = { cName = it },
                        label = { Text(stringResource(R.string.customer_name)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cPhone,
                        onValueChange = { cPhone = it },
                        label = { Text(stringResource(R.string.phone_number)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            val created = container.customerRepository.saveCustomer(
                                shopId = shopId,
                                name = cName,
                                phone = cPhone,
                                address = ""
                            )
                            viewModel.selectCustomer(created)
                            showQuickAddCustomer = false
                        }
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showQuickAddCustomer = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun CartItemRow(
    item: CartItem,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onEditQuantity: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${MoneyUtils.formatPaise(item.unitPricePaise)} / ${item.unit}" +
                            if (item.effectiveDiscountPaise > 0L) " • -${MoneyUtils.formatPaise(item.effectiveDiscountPaise)}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuantitySelector(
                    quantityMillis = item.quantityMillis,
                    unit = item.unit,
                    onDecrement = onDecrement,
                    onIncrement = onIncrement,
                    onEditClick = onEditQuantity
                )
                MoneyText(
                    paise = item.lineTotalPaise,
                    style = MaterialTheme.typography.titleLarge,
                    color = DeepGreen
                )
            }
        }
    }
}
