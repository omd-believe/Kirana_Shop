package com.omdkirana.app.feature.home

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.SyncBannerState
import com.omdkirana.app.core.domain.TodayDashboardStats
import com.omdkirana.app.core.ui.components.EmptyState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.components.SyncStatusIndicator
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import com.omdkirana.app.core.ui.theme.SoftRed
import java.util.Calendar

@Composable
fun HomeScreen(
    container: AppContainer,
    shopId: String,
    syncState: SyncBannerState,
    pendingSyncCount: Int,
    onNewBill: () -> Unit,
    onScanBarcode: () -> Unit,
    onAddProduct: () -> Unit,
    onAddCustomer: () -> Unit,
    onAddPurchase: () -> Unit,
    onAddExpense: () -> Unit,
    onOpenSale: (String) -> Unit,
    onOpenProduct: (String) -> Unit,
    onSyncNow: () -> Unit
) {
    val shop by container.shopRepository.observeShop(shopId).collectAsState(initial = null)
    val todayStats by container.salesRepository.observeTodayStats(shopId)
        .collectAsState(initial = TodayDashboardStats())
    val totalOutstanding by container.customerRepository.observeTotalOutstanding(shopId)
        .collectAsState(initial = 0L)
    val lowStock by container.inventoryRepository.observeLowStockProducts(shopId)
        .collectAsState(initial = emptyList())
    val recentSales by container.salesRepository.observeRecentSales(shopId, limit = 8)
        .collectAsState(initial = emptyList())

    val greetingRes = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> R.string.greeting_morning
        in 12..16 -> R.string.greeting_afternoon
        else -> R.string.greeting_evening
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(greetingRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = shop?.name ?: stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SyncStatusIndicator(
                    state = syncState,
                    pendingCount = pendingSyncCount,
                    onClick = onSyncNow
                )
            }
        }

        // Today's Sales Summary Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = DeepGreen
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.today_sales),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SoftGreen
                        )
                        Text(
                            text = stringResource(R.string.bills_count, todayStats.billCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = SoftGreen
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    MoneyText(
                        paise = todayStats.totalSalesPaise,
                        style = MaterialTheme.typography.headlineMedium,
                        color = androidx.compose.ui.graphics.Color.White
                    )
                    if (todayStats.estimatedGrossProfitPaise != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${stringResource(R.string.estimated_profit)}: " +
                                com.omdkirana.app.core.common.MoneyUtils.formatPaise(todayStats.estimatedGrossProfitPaise!!),
                            style = MaterialTheme.typography.labelMedium,
                            color = SoftGreen
                        )
                    }
                }
            }
        }

        // Hero Voice-First CTA ("No-Barcode" Kirana workflow)
        item {
            PrimaryButton(
                text = "Speak to Bill (Hindi / Marathi / English)",
                onClick = onNewBill,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Cash / UPI / Credit / Khata row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniCard(
                        label = stringResource(R.string.cash_received),
                        paise = todayStats.cashReceivedPaise,
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniCard(
                        label = stringResource(R.string.upi_received),
                        paise = todayStats.upiReceivedPaise,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniCard(
                        label = stringResource(R.string.credit_sales),
                        paise = todayStats.creditSalesPaise,
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniCard(
                        label = stringResource(R.string.khata_due),
                        paise = totalOutstanding,
                        isWarning = totalOutstanding > 0L,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Quick Actions (2 clean rows of 3 shortcuts)
        item {
            SectionHeader(title = stringResource(R.string.quick_actions))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile(
                        icon = Icons.Default.AddShoppingCart,
                        label = stringResource(R.string.nav_new_bill),
                        onClick = onNewBill,
                        highlight = true,
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        icon = Icons.Default.QrCodeScanner,
                        label = stringResource(R.string.scan_barcode),
                        onClick = onScanBarcode,
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        icon = Icons.Default.AddBox,
                        label = stringResource(R.string.add_product),
                        onClick = onAddProduct,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile(
                        icon = Icons.Default.PersonAdd,
                        label = stringResource(R.string.add_customer),
                        onClick = onAddCustomer,
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        icon = Icons.Default.ShoppingBag,
                        label = stringResource(R.string.purchases),
                        onClick = onAddPurchase,
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionTile(
                        icon = Icons.Default.Receipt,
                        label = stringResource(R.string.add_expense),
                        onClick = onAddExpense,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Low stock alerts
        if (lowStock.isNotEmpty()) {
            item {
                SectionHeader(title = stringResource(R.string.low_stock_alert, lowStock.size))
            }
            items(lowStock.take(4), key = { "low_${it.id}" }) { product ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenProduct(product.id) },
                    shape = RoundedCornerShape(12.dp),
                    color = SoftRed,
                    border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(18.dp))
                            Text(
                                text = product.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = QuantityUtils.formatQuantity(product.stockMillis, product.unit),
                            style = MaterialTheme.typography.labelLarge,
                            color = ErrorRed
                        )
                    }
                }
            }
        }

        // Recent Transactions
        item {
            SectionHeader(title = stringResource(R.string.recent_transactions))
        }
        if (recentSales.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    title = stringResource(R.string.no_bills_yet),
                    subtitle = stringResource(R.string.no_bills_subtitle),
                    actionLabel = stringResource(R.string.create_first_bill),
                    onAction = onNewBill
                )
            }
        } else {
            items(recentSales, key = { it.id }) { sale ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSale(sale.id) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sale.invoiceNumber,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${TimeUtils.formatTime(sale.createdAt)} • ${sale.paymentSummary}" +
                                    if (sale.customerNameSnapshot.isNotBlank()) " • ${sale.customerNameSnapshot}" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MoneyText(paise = sale.totalAmountPaise)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricMiniCard(
    label: String,
    paise: Long,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            MoneyText(
                paise = paise,
                style = MaterialTheme.typography.titleMedium,
                color = if (isWarning) ErrorRed else PrimaryGreen
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (highlight) SoftGreen else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (highlight) PrimaryGreen.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = DeepGreen, modifier = Modifier.size(22.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
