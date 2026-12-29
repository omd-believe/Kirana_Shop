package com.omdkirana.app.feature.bills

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.SearchBar

@Composable
fun BillsScreen(
    container: AppContainer,
    shopId: String,
    onOpenSale: (String) -> Unit
) {
    val sales by container.salesRepository.observeRecentSales(shopId, limit = 200)
        .collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }

    val filtered = remember(sales, query) {
        if (query.isBlank()) sales
        else sales.filter {
            it.invoiceNumber.contains(query, ignoreCase = true) ||
                it.customerNameSnapshot.contains(query, ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.nav_bills), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            SearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.search_bills_hint)
            )
        }

        if (filtered.isEmpty()) {
            EmptyState(
                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                title = stringResource(R.string.no_bills_yet),
                subtitle = stringResource(R.string.no_bills_subtitle)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { sale ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSale(sale.id) },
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
                                Text(sale.invoiceNumber, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${TimeUtils.formatDateTime(sale.createdAt)} • ${sale.paymentSummary}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (sale.customerNameSnapshot.isNotBlank()) {
                                    Text(
                                        text = sale.customerNameSnapshot,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            MoneyText(paise = sale.totalAmountPaise)
                        }
                    }
                }
            }
        }
    }
}
