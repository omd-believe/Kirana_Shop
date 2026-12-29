package com.omdkirana.app.feature.purchases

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.SupplierEntity
import com.omdkirana.app.core.domain.PurchaseCartItem
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import kotlinx.coroutines.launch

@Composable
fun SuppliersScreen(
    container: AppContainer,
    shopId: String,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val suppliers by container.inventoryRepository.observeSuppliers(shopId)
        .collectAsState(initial = emptyList())
    var showAdd by remember { mutableStateOf(false) }
    var payingSupplier by remember { mutableStateOf<SupplierEntity?>(null) }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.suppliers), onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = DeepGreen,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_supplier))
            }
        }
    ) { padding ->
        if (suppliers.isEmpty()) {
            EmptyState(
                icon = Icons.Default.LocalShipping,
                title = stringResource(R.string.no_suppliers_title),
                subtitle = stringResource(R.string.no_suppliers_subtitle),
                actionLabel = stringResource(R.string.add_supplier),
                onAction = { showAdd = true },
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(suppliers, key = { it.id }) { s ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (s.outstandingPaise > 0L) payingSupplier = s },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                if (s.phone.isNotBlank()) {
                                    Text(s.phone, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (s.outstandingPaise > 0L) {
                                    Text(stringResource(R.string.tap_to_record_payment), style = MaterialTheme.typography.labelMedium, color = PrimaryGreen)
                                }
                            }
                            MoneyText(
                                paise = s.outstandingPaise,
                                color = if (s.outstandingPaise > 0L) ErrorRed else PrimaryGreen
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(stringResource(R.string.add_supplier)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.supplier_name)) }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(stringResource(R.string.phone_number)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text(stringResource(R.string.address_optional)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch {
                        container.inventoryRepository.saveSupplier(shopId, name, phone, address)
                        showAdd = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    payingSupplier?.let { supplier ->
        var amountInput by remember { mutableStateOf(MoneyUtils.paiseToInputString(supplier.outstandingPaise)) }
        var noteInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { payingSupplier = null },
            title = { Text("${stringResource(R.string.record_payment)} • ${supplier.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text(stringResource(R.string.amount_rupees)) },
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
                    val paise = MoneyUtils.parseRupeesToPaise(amountInput) ?: 0L
                    if (paise > 0L) {
                        scope.launch {
                            container.inventoryRepository.recordSupplierPayment(shopId, supplier.id, paise, noteInput)
                            payingSupplier = null
                        }
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { payingSupplier = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
fun PurchasesScreen(
    container: AppContainer,
    shopId: String,
    deviceId: String,
    userId: String,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val purchases by container.inventoryRepository.observePurchases(shopId)
        .collectAsState(initial = emptyList())
    val products by container.inventoryRepository.observeAllProducts(shopId)
        .collectAsState(initial = emptyList())
    val suppliers by container.inventoryRepository.observeSuppliers(shopId)
        .collectAsState(initial = emptyList())

    var showRecordDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.purchases), onBack = onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showRecordDialog = true },
                containerColor = DeepGreen,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.record_purchase))
            }
        }
    ) { padding ->
        if (purchases.isEmpty()) {
            EmptyState(
                icon = Icons.Default.ShoppingBag,
                title = stringResource(R.string.no_purchases_title),
                subtitle = stringResource(R.string.no_purchases_subtitle),
                actionLabel = stringResource(R.string.record_purchase),
                onAction = { showRecordDialog = true },
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(purchases, key = { it.id }) { p ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.supplierNameSnapshot.ifBlank { "Purchase" }, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${TimeUtils.formatDate(p.purchasedAt)}${if (p.billNumber.isNotBlank()) " • #${p.billNumber}" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            MoneyText(paise = p.totalAmountPaise)
                        }
                    }
                }
            }
        }
    }

    if (showRecordDialog) {
        var selectedProduct by remember { mutableStateOf<ProductEntity?>(products.firstOrNull()) }
        var selectedSupplier by remember { mutableStateOf<SupplierEntity?>(suppliers.firstOrNull()) }
        val purchaseItems = remember { mutableStateListOf<PurchaseCartItem>() }
        var qtyText by remember { mutableStateOf("10") }
        var costText by remember { mutableStateOf("") }
        var paidText by remember { mutableStateOf("") }
        var billNo by remember { mutableStateOf("") }

        val totalPurchasePaise = purchaseItems.sumOf { it.totalCostPaise }

        AlertDialog(
            onDismissRequest = { showRecordDialog = false },
            title = { Text(stringResource(R.string.record_purchase)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (products.isEmpty()) {
                        Text(stringResource(R.string.add_product_before_purchase))
                    } else {
                        if (suppliers.isNotEmpty()) {
                            Text("Supplier: ${selectedSupplier?.name ?: "Direct"}", style = MaterialTheme.typography.labelLarge)
                        }
                        Text("Pick Product: ${selectedProduct?.name ?: ""}", style = MaterialTheme.typography.labelLarge)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(products.take(30), key = { "pick_${it.id}" }) { prod ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth().clickable { selectedProduct = prod },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selectedProduct?.id == prod.id) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Text(prod.name, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = qtyText,
                                onValueChange = { qtyText = it },
                                label = { Text(stringResource(R.string.enter_quantity)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = costText,
                                onValueChange = { costText = it },
                                label = { Text(stringResource(R.string.unit_cost_rupees)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TextButton(onClick = {
                            val prod = selectedProduct ?: return@TextButton
                            val qtyMillis = QuantityUtils.parseQuantityToMillis(qtyText) ?: 0L
                            val costPaise = MoneyUtils.parseRupeesToPaise(costText) ?: prod.purchasePricePaise
                            if (qtyMillis > 0L) {
                                purchaseItems.add(PurchaseCartItem(prod, qtyMillis, costPaise))
                                qtyText = "1"
                                costText = ""
                            }
                        }) {
                            Text("+ ${stringResource(R.string.add_item_to_purchase)} (${purchaseItems.size})")
                        }
                        if (purchaseItems.isNotEmpty()) {
                            Text(
                                "Items: ${purchaseItems.size} • Total: ${MoneyUtils.formatPaise(totalPurchasePaise)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = DeepGreen
                            )
                        }
                        OutlinedTextField(value = paidText, onValueChange = { paidText = it }, label = { Text(stringResource(R.string.paid_amount_rupees)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                        OutlinedTextField(value = billNo, onValueChange = { billNo = it }, label = { Text(stringResource(R.string.supplier_bill_no)) }, singleLine = true)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = purchaseItems.isNotEmpty() || (selectedProduct != null && (QuantityUtils.parseQuantityToMillis(qtyText) ?: 0L) > 0L),
                    onClick = {
                        val itemsToSave = if (purchaseItems.isNotEmpty()) {
                            purchaseItems.toList()
                        } else {
                            val prod = selectedProduct ?: return@TextButton
                            val qtyMillis = QuantityUtils.parseQuantityToMillis(qtyText) ?: 0L
                            val costPaise = MoneyUtils.parseRupeesToPaise(costText) ?: prod.purchasePricePaise
                            listOf(PurchaseCartItem(prod, qtyMillis, costPaise))
                        }
                        val total = itemsToSave.sumOf { it.totalCostPaise }
                        val paidPaise = MoneyUtils.parseRupeesToPaise(paidText) ?: total
                        scope.launch {
                            container.inventoryRepository.recordMultiItemPurchase(
                                shopId = shopId,
                                supplierId = selectedSupplier?.id,
                                supplierName = selectedSupplier?.name ?: "Direct Purchase",
                                billNumber = billNo,
                                cartItems = itemsToSave,
                                paidAmountPaise = paidPaise,
                                paymentMethod = "CASH",
                                note = "",
                                deviceId = deviceId,
                                userId = userId
                            )
                            showRecordDialog = false
                        }
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showRecordDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
