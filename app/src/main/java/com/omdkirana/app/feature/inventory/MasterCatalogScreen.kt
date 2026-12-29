package com.omdkirana.app.feature.inventory

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omdkirana.app.core.catalog.ProductTextNormalizer
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.SearchBar
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import kotlinx.coroutines.launch

@Composable
fun MasterCatalogScreen(
    container: AppContainer,
    shopId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("") }
    var bannerMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        container.inventoryRepository.ensureMasterCatalogSeeded(context)
    }

    val masterItems by container.inventoryRepository.observeMasterCatalog()
        .collectAsState(initial = emptyList())
    val purchaseList by container.inventoryRepository.observePurchaseList(shopId)
        .collectAsState(initial = emptyList())

    val categories = remember(masterItems) {
        masterItems.map { it.category }.distinct().sorted()
    }

    val filteredMaster = remember(masterItems, searchQuery, selectedCategory) {
        val normQ = ProductTextNormalizer.normalize(searchQuery)
        masterItems.filter { item ->
            val catOk = selectedCategory.isBlank() || item.category == selectedCategory
            val qOk = normQ.isBlank() ||
                ProductTextNormalizer.normalize(item.canonicalName).contains(normQ) ||
                ProductTextNormalizer.normalize(item.aliasesCsv).contains(normQ)
            catOk && qOk
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(title = "Maharashtra Catalogue & Buy List", onBack = onBack)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Master Catalogue (${masterItems.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Purchase List (${purchaseList.count { !it.isChecked }})") }
                )
            }

            bannerMessage?.let { msg ->
                Surface(color = SoftGreen, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, color = DeepGreen, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { bannerMessage = null }) { Text("OK", color = DeepGreen) }
                    }
                }
            }

            if (selectedTab == 0) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "Search sakhar, Parle-G, dal, oil…"
                    )
                    if (categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedCategory.isBlank(),
                                    onClick = { selectedCategory = "" },
                                    label = { Text("All") }
                                )
                            }
                            items(categories, key = { it }) { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) "" else cat },
                                    label = { Text(cat) }
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredMaster, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.canonicalName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${item.category} • ${MoneyUtils.formatPaise(item.defaultPricePaise)} / ${item.defaultUnit}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row {
                                    TextButton(onClick = {
                                        scope.launch {
                                            container.inventoryRepository.addMasterItemToShopStock(shopId, item)
                                            bannerMessage = "Added \"${item.canonicalName}\" to My Shop Stock"
                                        }
                                    }) { Text("+ Stock", color = DeepGreen) }
                                    TextButton(onClick = {
                                        scope.launch {
                                            container.inventoryRepository.addToPurchaseList(
                                                shopId = shopId,
                                                productName = item.canonicalName,
                                                quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                                                unit = item.defaultUnit,
                                                estimatedUnitPricePaise = item.defaultPricePaise,
                                                masterCatalogId = item.id
                                            )
                                            bannerMessage = "Added \"${item.canonicalName}\" to Purchase List"
                                        }
                                    }) { Text("+ Buy", color = PrimaryGreen) }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (purchaseList.any { it.isChecked }) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = {
                                    scope.launch { container.inventoryRepository.clearCheckedPurchaseListItems(shopId) }
                                }) { Text("Clear Checked") }
                            }
                        }
                    }
                    items(purchaseList, key = { it.id }) { pl ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = pl.isChecked,
                                    onCheckedChange = { checked ->
                                        scope.launch { container.inventoryRepository.togglePurchaseListItem(pl.id, checked) }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.productName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        QuantityUtils.formatQuantity(pl.quantityMillis, pl.unit),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (pl.estimatedUnitPricePaise > 0L) {
                                    MoneyText(paise = pl.estimatedUnitPricePaise, style = MaterialTheme.typography.labelLarge)
                                }
                                IconButton(onClick = {
                                    scope.launch { container.inventoryRepository.deletePurchaseListItem(pl.id) }
                                }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
