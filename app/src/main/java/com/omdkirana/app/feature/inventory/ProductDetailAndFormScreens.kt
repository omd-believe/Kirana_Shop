package com.omdkirana.app.feature.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.data.DuplicateAliasException
import com.omdkirana.app.core.data.DuplicateBarcodeException
import com.omdkirana.app.core.domain.StockMovementType
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.BarcodeScanButton
import com.omdkirana.app.core.ui.components.ConfirmationDialog
import com.omdkirana.app.core.ui.components.LoadingState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import com.omdkirana.app.core.ui.theme.SoftRed
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductDetailScreen(
    container: AppContainer,
    productId: String,
    deviceId: String,
    userId: String,
    pendingAliasBarcode: String? = null,
    onConsumePendingAliasBarcode: () -> Unit = {},
    onScanAliasBarcode: () -> Unit = {},
    onBack: () -> Unit,
    onEditProduct: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val product by container.inventoryRepository.observeProductById(productId)
        .collectAsState(initial = null)
    val movements by container.inventoryRepository.observeStockMovements(productId)
        .collectAsState(initial = emptyList())
    val barcodes by container.inventoryRepository.observeBarcodesForProduct(productId)
        .collectAsState(initial = emptyList())
    val aliases by container.inventoryRepository.observeAliasesForProduct(productId)
        .collectAsState(initial = emptyList())

    var activeAdjustmentType by remember { mutableStateOf<StockMovementType?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var aliasError by remember { mutableStateOf<String?>(null) }
    var confirmAliasCode by remember { mutableStateOf<String?>(null) }
    var showAddTextAliasDialog by remember { mutableStateOf(false) }

    LaunchedEffect(pendingAliasBarcode, product?.id) {
        val code = pendingAliasBarcode?.trim()
        val p = product
        if (!code.isNullOrBlank() && p != null) {
            val existing = container.inventoryRepository.findByBarcodeAnyStatus(p.shopId, code)
            if (existing != null) {
                aliasError = "Barcode $code is already assigned to ${existing.name}."
            } else {
                confirmAliasCode = code
            }
            onConsumePendingAliasBarcode()
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = product?.name ?: stringResource(R.string.product_details),
                onBack = onBack,
                actions = {
                    IconButton(onClick = { onEditProduct(productId) }) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit))
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = stringResource(R.string.delete),
                            tint = ErrorRed
                        )
                    }
                }
            )
        }
    ) { padding ->
        val p = product
        if (p == null) {
            LoadingState(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                infoMessage?.let { msg ->
                    item {
                        Surface(color = SoftGreen, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(msg, modifier = Modifier.padding(12.dp), color = DeepGreen)
                        }
                    }
                }

                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(stringResource(R.string.available_stock), style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = QuantityUtils.formatQuantity(p.stockMillis, p.unit),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = if (p.stockMillis <= p.minStockMillis) ErrorRed else DeepGreen
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(stringResource(R.string.selling_price), style = MaterialTheme.typography.labelMedium)
                                    MoneyText(paise = p.sellingPricePaise, style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                            if (p.brandName.isNotBlank() || p.familyName.isNotBlank() || p.variantLabel.isNotBlank()) {
                                val meta = listOfNotNull(
                                    p.brandName.takeIf { it.isNotBlank() }?.let { "Brand: $it" },
                                    p.familyName.takeIf { it.isNotBlank() }?.let { "Family: $it" },
                                    p.variantLabel.takeIf { it.isNotBlank() }?.let { "Variant: $it" }
                                ).joinToString(" • ")
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (p.barcode.isNotBlank()) {
                                Text(
                                    text = "${stringResource(R.string.barcode)}: ${p.barcode}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (p.purchasePricePaise > 0L) {
                                val marginPaise = p.sellingPricePaise - p.purchasePricePaise
                                Text(
                                    text = "${stringResource(R.string.purchase_price)}: ${MoneyUtils.formatPaise(p.purchasePricePaise)} • ${stringResource(R.string.margin)}: ${MoneyUtils.formatPaise(marginPaise)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (p.description.isNotBlank()) {
                                Text(
                                    text = p.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.product_active), style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = p.isActive,
                                    onCheckedChange = { active ->
                                        scope.launch { container.inventoryRepository.setProductActive(p.id, active) }
                                    }
                                )
                            }
                            if (p.stockConflictFlag) {
                                Surface(color = SoftRed, shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.stock_conflict_warning),
                                        color = ErrorRed,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeader(title = stringResource(R.string.barcodes_section))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        aliasError?.let { err ->
                            Surface(color = SoftRed, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(err, color = ErrorRed, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                            }
                        }
                        barcodes.forEach { pb ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(pb.barcode, style = MaterialTheme.typography.bodyLarge)
                                    if (pb.isPrimary) {
                                        Text(stringResource(R.string.primary_badge), style = MaterialTheme.typography.labelMedium, color = PrimaryGreen)
                                    } else {
                                        IconButton(onClick = {
                                            scope.launch { container.inventoryRepository.removeBarcodeAlias(pb.id) }
                                        }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete), tint = ErrorRed)
                                        }
                                    }
                                }
                            }
                        }
                        SecondaryButton(
                            text = stringResource(R.string.add_another_barcode),
                            onClick = {
                                aliasError = null
                                onScanAliasBarcode()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                item {
                    SectionHeader(title = "Voice & Search Aliases")
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (aliases.isEmpty()) {
                                Text(
                                    text = "No spoken/local aliases yet (e.g. साखर, chini, sakhar).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                aliases.forEach { alias ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(alias.aliasText, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                "Normalized: ${alias.normalizedAlias}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = {
                                            scope.launch { container.inventoryRepository.deleteProductAlias(alias.id) }
                                        }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.delete), tint = ErrorRed)
                                        }
                                    }
                                }
                            }
                            SecondaryButton(
                                text = "Add Alias (Hindi / Marathi / English)",
                                onClick = {
                                    aliasError = null
                                    showAddTextAliasDialog = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                item {
                    SectionHeader(title = stringResource(R.string.adjust_stock))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SecondaryButton(text = stringResource(R.string.stock_add), onClick = { activeAdjustmentType = StockMovementType.ADD })
                        SecondaryButton(text = stringResource(R.string.stock_reduce), onClick = { activeAdjustmentType = StockMovementType.REDUCE })
                        SecondaryButton(text = stringResource(R.string.stock_correct), onClick = { activeAdjustmentType = StockMovementType.CORRECTION })
                        SecondaryButton(text = stringResource(R.string.stock_damaged), onClick = { activeAdjustmentType = StockMovementType.DAMAGED })
                        SecondaryButton(text = stringResource(R.string.stock_expired), onClick = { activeAdjustmentType = StockMovementType.EXPIRED })
                    }
                }

                item {
                    SectionHeader(title = stringResource(R.string.stock_movement_history))
                }

                items(movements, key = { it.id }) { m ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.movementType, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${TimeUtils.formatDateTime(m.createdAt)}${if (m.note.isNotBlank()) " • ${m.note}" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val deltaStr = (if (m.quantityDeltaMillis >= 0) "+" else "") +
                                QuantityUtils.formatQuantity(m.quantityDeltaMillis, p.unit)
                            Text(
                                text = deltaStr,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (m.quantityDeltaMillis >= 0) PrimaryGreen else ErrorRed
                            )
                        }
                    }
                }
            }
        }
    }

            confirmAliasCode?.let { code ->
        val p = product
        if (p != null) {
            ConfirmationDialog(
                title = stringResource(R.string.confirm_add_barcode_title),
                message = stringResource(R.string.confirm_add_barcode_message, code, p.name),
                confirmText = stringResource(R.string.save),
                dismissText = stringResource(R.string.cancel),
                onConfirm = {
                    confirmAliasCode = null
                    scope.launch {
                        try {
                            container.inventoryRepository.addBarcodeAlias(p.shopId, p.id, code)
                            infoMessage = "Barcode $code linked to ${p.name}."
                        } catch (e: DuplicateBarcodeException) {
                            aliasError = "Barcode ${e.barcode} is already assigned to ${e.existingProductName}."
                        }
                    }
                },
                onDismiss = { confirmAliasCode = null }
            )
        }
    }

    if (showDeleteConfirm) {
        ConfirmationDialog(
            title = stringResource(R.string.delete_product_title),
            message = stringResource(R.string.delete_product_message),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showDeleteConfirm = false
                scope.launch {
                    val deleted = container.inventoryRepository.deleteProductSafely(productId)
                    if (deleted) {
                        onBack()
                    } else {
                        infoMessage = "Product has past bills so it was deactivated instead of deleted."
                    }
                }
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    if (showAddTextAliasDialog) {
        val p = product
        if (p != null) {
            var aliasInput by remember { mutableStateOf("") }
            var dialogErr by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { showAddTextAliasDialog = false },
                title = { Text("Add Product Alias") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = aliasInput,
                            onValueChange = { aliasInput = it; dialogErr = null },
                            label = { Text("Alias (e.g. साखर, चीनी, sakhar)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        dialogErr?.let { err ->
                            Text(err, color = ErrorRed, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            try {
                                val saved = container.inventoryRepository.addProductAlias(p.shopId, p.id, aliasInput)
                                infoMessage = "Alias \"${saved.aliasText}\" saved."
                                showAddTextAliasDialog = false
                            } catch (e: DuplicateAliasException) {
                                dialogErr = e.message
                            } catch (e: Exception) {
                                dialogErr = e.message ?: "Invalid alias"
                            }
                        }
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(onClick = { showAddTextAliasDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }

    activeAdjustmentType?.let { type ->
        var qtyInput by remember { mutableStateOf("") }
        var noteInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { activeAdjustmentType = null },
            title = { Text("${type.key} Stock") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyInput,
                        onValueChange = { qtyInput = it },
                        label = {
                            Text(
                                if (type == StockMovementType.CORRECTION) stringResource(R.string.new_stock_quantity)
                                else stringResource(R.string.enter_quantity)
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text(stringResource(R.string.note_optional)) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val millis = QuantityUtils.parseQuantityToMillis(qtyInput)
                    if (millis != null && millis >= 0L) {
                        scope.launch {
                            container.inventoryRepository.adjustStock(
                                productId = productId,
                                movementType = type,
                                quantityMillis = millis,
                                note = noteInput,
                                deviceId = deviceId,
                                userId = userId
                            )
                            activeAdjustmentType = null
                        }
                    }
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { activeAdjustmentType = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductFormScreen(
    container: AppContainer,
    shopId: String,
    deviceId: String,
    userId: String,
    productId: String?,
    prefilledBarcode: String?,
    scannedBarcodeFlow: String?,
    onOpenScanner: () -> Unit,
    onSaved: (String) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val existingBrands by remember(shopId) {
        container.inventoryRepository.observeBrands(shopId)
    }.collectAsState(initial = emptyList())
    val existingFamilies by remember(shopId) {
        container.inventoryRepository.observeFamilies(shopId)
    }.collectAsState(initial = emptyList())

    var name by remember { mutableStateOf("") }
    var brandName by remember { mutableStateOf("") }
    var familyName by remember { mutableStateOf("") }
    var variantLabel by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf(prefilledBarcode.orEmpty()) }
    var category by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(ProductUnits.PCS) }
    var customUnit by remember { mutableStateOf("") }
    var purchasePrice by remember { mutableStateOf("") }
    var sellingPrice by remember { mutableStateOf("") }
    var initialStock by remember { mutableStateOf("0") }
    var minStock by remember { mutableStateOf("5") }
    var description by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(productId) {
        if (!productId.isNullOrBlank()) {
            container.inventoryRepository.getProductById(productId)?.let { p ->
                name = p.name
                brandName = p.brandName
                familyName = p.familyName
                variantLabel = p.variantLabel
                barcode = p.barcode
                category = p.categoryName
                if (ProductUnits.defaultUnits.contains(p.unit)) {
                    unit = p.unit
                } else {
                    unit = "custom"
                    customUnit = p.unit
                }
                purchasePrice = if (p.purchasePricePaise > 0) MoneyUtils.paiseToInputString(p.purchasePricePaise) else ""
                sellingPrice = MoneyUtils.paiseToInputString(p.sellingPricePaise)
                initialStock = QuantityUtils.millisToInputString(p.stockMillis)
                minStock = QuantityUtils.millisToInputString(p.minStockMillis)
                description = p.description
            }
        }
    }

    LaunchedEffect(scannedBarcodeFlow) {
        if (!scannedBarcodeFlow.isNullOrBlank()) {
            barcode = scannedBarcodeFlow
        }
    }

    val purchasePaise = MoneyUtils.parseRupeesToPaise(purchasePrice) ?: 0L
    val sellingPaise = MoneyUtils.parseRupeesToPaise(sellingPrice)
    val effectiveUnit = if (unit == "custom") customUnit.trim().ifBlank { ProductUnits.PCS } else unit

    Scaffold(
        topBar = {
            AppTopBar(
                title = if (productId.isNullOrBlank()) stringResource(R.string.add_product) else stringResource(R.string.edit_product),
                onBack = onBack
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(title = stringResource(R.string.basic_info))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it; errorText = null },
                label = { Text(stringResource(R.string.product_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it; errorText = null },
                    label = { Text(stringResource(R.string.barcode_optional)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                BarcodeScanButton(onClick = onOpenScanner)
            }

            OutlinedTextField(
                value = category,
                onValueChange = { category = it },
                label = { Text(stringResource(R.string.category_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = brandName,
                onValueChange = { brandName = it },
                label = { Text(stringResource(R.string.brand_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (existingBrands.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    existingBrands.take(6).forEach { b ->
                        FilterChip(
                            selected = brandName.equals(b.name, ignoreCase = true),
                            onClick = { brandName = b.name },
                            label = { Text(b.name) }
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = familyName,
                    onValueChange = { familyName = it },
                    label = { Text(stringResource(R.string.family_optional)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = variantLabel,
                    onValueChange = { variantLabel = it },
                    label = { Text(stringResource(R.string.variant_optional)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            if (existingFamilies.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    existingFamilies.take(6).forEach { f ->
                        FilterChip(
                            selected = familyName.equals(f.name, ignoreCase = true),
                            onClick = { familyName = f.name },
                            label = { Text(f.name) }
                        )
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Grains", "Oil & Ghee", "Snacks", "Beverages", "Dairy", "Personal Care").forEach { cat ->
                    FilterChip(
                        selected = category.equals(cat, ignoreCase = true),
                        onClick = { category = cat },
                        label = { Text(cat) }
                    )
                }
            }

            SectionHeader(title = stringResource(R.string.pricing_and_margin))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = purchasePrice,
                    onValueChange = { purchasePrice = it; errorText = null },
                    label = { Text(stringResource(R.string.purchase_price_rupees)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = sellingPrice,
                    onValueChange = { sellingPrice = it; errorText = null },
                    label = { Text(stringResource(R.string.selling_price_rupees)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (purchasePaise > 0L && sellingPaise != null && sellingPaise > 0L) {
                val marginPaise = sellingPaise - purchasePaise
                val marginPct = (marginPaise * 100.0) / purchasePaise
                val isLoss = marginPaise < 0L
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isLoss) SoftRed else SoftGreen,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${stringResource(R.string.estimated_margin)}: ${MoneyUtils.formatPaise(marginPaise)} (${String.format("%.1f", marginPct)}%)",
                        color = if (isLoss) ErrorRed else DeepGreen,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            SectionHeader(title = stringResource(R.string.stock_and_unit))

            Text(stringResource(R.string.unit), style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ProductUnits.defaultUnits.forEach { u ->
                    FilterChip(
                        selected = unit == u,
                        onClick = { unit = u },
                        label = { Text(u) }
                    )
                }
                FilterChip(
                    selected = unit == "custom",
                    onClick = { unit = "custom" },
                    label = { Text(stringResource(R.string.custom_unit)) }
                )
            }
            if (unit == "custom") {
                OutlinedTextField(
                    value = customUnit,
                    onValueChange = { customUnit = it },
                    label = { Text(stringResource(R.string.enter_custom_unit)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (productId.isNullOrBlank()) {
                    OutlinedTextField(
                        value = initialStock,
                        onValueChange = { initialStock = it; errorText = null },
                        label = { Text(stringResource(R.string.opening_stock)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = minStock,
                    onValueChange = { minStock = it; errorText = null },
                    label = { Text(stringResource(R.string.min_stock_alert)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(stringResource(R.string.description_optional)) },
                modifier = Modifier.fillMaxWidth()
            )

            errorText?.let { err ->
                Text(text = err, color = ErrorRed, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                text = stringResource(R.string.save_product),
                enabled = !isSaving,
                onClick = {
                    val sellP = MoneyUtils.parseRupeesToPaise(sellingPrice)
                    val purchP = if (purchasePrice.isBlank()) 0L else MoneyUtils.parseRupeesToPaise(purchasePrice)
                    val initQty = QuantityUtils.parseQuantityToMillis(initialStock)
                    val minQty = QuantityUtils.parseQuantityToMillis(minStock)

                    when {
                        name.isBlank() -> errorText = "Product name is required."
                        sellP == null || sellP < 0L -> errorText = "Enter a valid selling price."
                        purchP == null || purchP < 0L -> errorText = "Enter a valid purchase price."
                        productId.isNullOrBlank() && (initQty == null || initQty < 0L) -> errorText = "Enter a valid opening stock."
                        minQty == null || minQty < 0L -> errorText = "Enter a valid min stock threshold."
                        barcode.trim().any { it.isWhitespace() } -> errorText = "Barcode cannot contain spaces."
                        else -> {
                            isSaving = true
                            scope.launch {
                                try {
                                    val saved = container.inventoryRepository.saveProduct(
                                        shopId = shopId,
                                        existingId = productId?.ifBlank { null },
                                        name = name,
                                        barcode = barcode,
                                        categoryName = category,
                                        unit = effectiveUnit,
                                        purchasePricePaise = purchP,
                                        sellingPricePaise = sellP,
                                        initialStockMillis = initQty ?: 0L,
                                        minStockMillis = minQty,
                                        brandName = brandName,
                                        familyName = familyName,
                                        variantLabel = variantLabel,
                                        description = description,
                                        deviceId = deviceId,
                                        userId = userId
                                    )
                                    isSaving = false
                                    onSaved(saved.id)
                                } catch (e: DuplicateBarcodeException) {
                                    isSaving = false
                                    errorText = "Barcode ${e.barcode} is already used by ${e.existingProductName}."
                                } catch (e: Exception) {
                                    isSaving = false
                                    errorText = e.message ?: "Failed to save product."
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
