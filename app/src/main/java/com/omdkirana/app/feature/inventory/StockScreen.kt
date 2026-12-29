package com.omdkirana.app.feature.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.ui.components.BarcodeScanButton
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.ProductCard
import com.omdkirana.app.core.ui.components.SearchBar
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.theme.DeepGreen

@Composable
fun StockScreen(
    container: AppContainer,
    shopId: String,
    existingScannedProduct: ProductEntity?,
    onDismissExistingProduct: () -> Unit,
    onEditExistingProduct: (String) -> Unit,
    onOpenProduct: (String) -> Unit,
    onScanToAddProduct: () -> Unit,
    onEnterManually: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenMasterCatalog: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var lowStockOnly by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("") }
    var showAddChoiceDialog by remember { mutableStateOf(false) }

    val allMatching by remember(shopId, query) {
        container.inventoryRepository.searchProducts(shopId, query)
    }.collectAsState(initial = emptyList())

    val categories = remember(allMatching) {
        allMatching.mapNotNull { it.categoryName.takeIf { c -> c.isNotBlank() } }.distinct().sorted()
    }

    val products = remember(allMatching, lowStockOnly, selectedCategory) {
        allMatching.filter { p ->
            (!lowStockOnly || p.stockMillis <= p.minStockMillis) &&
                (selectedCategory.isBlank() || p.categoryName.equals(selectedCategory, ignoreCase = true))
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddChoiceDialog = true },
                containerColor = DeepGreen,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_product))
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.nav_stock), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onOpenMasterCatalog) {
                        Text("Master Catalogue & Buy List")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = stringResource(R.string.search_products_hint),
                        modifier = Modifier.weight(1f)
                    )
                    BarcodeScanButton(onClick = onOpenScanner)
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = lowStockOnly,
                            onClick = { lowStockOnly = !lowStockOnly },
                            label = { Text(stringResource(R.string.low_stock_only)) }
                        )
                    }
                    if (categories.isNotEmpty()) {
                        item {
                            FilterChip(
                                selected = selectedCategory.isBlank(),
                                onClick = { selectedCategory = "" },
                                label = { Text(stringResource(R.string.all_categories)) }
                            )
                        }
                        items(categories, key = { "cat_$it" }) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) "" else cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                }
            }

            if (products.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Inventory2,
                    title = stringResource(R.string.no_products_title),
                    subtitle = stringResource(R.string.no_products_subtitle),
                    actionLabel = stringResource(R.string.add_product),
                    onAction = { showAddChoiceDialog = true }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(products, key = { it.id }) { product ->
                        ProductCard(
                            product = product,
                            onClick = { onOpenProduct(product.id) }
                        )
                    }
                }
            }
        }
    }

    // Barcode-First Add Product Entry Dialog
    if (showAddChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showAddChoiceDialog = false },
            title = { Text(stringResource(R.string.add_product)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.add_product_method_hint))
                    PrimaryButton(
                        text = stringResource(R.string.scan_barcode),
                        icon = Icons.Default.QrCodeScanner,
                        onClick = {
                            showAddChoiceDialog = false
                            onScanToAddProduct()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecondaryButton(
                        text = stringResource(R.string.enter_manually),
                        onClick = {
                            showAddChoiceDialog = false
                            onEnterManually()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddChoiceDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Existing Barcode Found Dialog (prevents duplicate products)
    existingScannedProduct?.let { existing ->
        AlertDialog(
            onDismissRequest = onDismissExistingProduct,
            title = { Text(stringResource(R.string.existing_product_found)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(existing.name, style = MaterialTheme.typography.titleMedium)
                    Text("${stringResource(R.string.selling_price)}: ${MoneyUtils.formatPaise(existing.sellingPricePaise)}")
                    Text("${stringResource(R.string.available_stock)}: ${QuantityUtils.formatQuantity(existing.stockMillis, existing.unit)}")
                    Text(stringResource(R.string.barcode) + ": ${existing.barcode}", style = MaterialTheme.typography.labelMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onDismissExistingProduct()
                    onEditExistingProduct(existing.id)
                }) {
                    Text(stringResource(R.string.edit_product))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onDismissExistingProduct()
                        onOpenProduct(existing.id)
                    }) {
                        Text(stringResource(R.string.update_stock))
                    }
                    TextButton(onClick = onDismissExistingProduct) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }
}
