package com.omdkirana.app.feature.reports

import android.content.Intent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.PeriodSalesSummary
import com.omdkirana.app.core.export.CsvReportExporter
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import com.omdkirana.app.core.ui.theme.SoftRed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private enum class ReportPeriod { DAILY, WEEKLY, MONTHLY }

@Composable
fun ReportsScreen(
    container: AppContainer,
    shopId: String,
    userId: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var period by remember { mutableStateOf(ReportPeriod.DAILY) }
    val endMillis = remember(period) { TimeUtils.endOfDayMillis() }
    val startMillis = remember(period) {
        when (period) {
            ReportPeriod.DAILY -> TimeUtils.startOfDayMillis()
            ReportPeriod.WEEKLY -> TimeUtils.startOfDayMillis(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(6))
            ReportPeriod.MONTHLY -> TimeUtils.startOfDayMillis(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(29))
        }
    }

    val periodSummary by remember(shopId, startMillis, endMillis) {
        container.salesRepository.observePeriodSummary(shopId, startMillis, endMillis)
    }.collectAsState(initial = PeriodSalesSummary())

    val topProducts by remember(shopId, startMillis, endMillis) {
        container.salesRepository.observeTopSellingProducts(shopId, startMillis, endMillis, limit = 5)
    }.collectAsState(initial = emptyList())

    val brandSales by remember(shopId, startMillis, endMillis) {
        container.salesRepository.observeBrandSalesSummary(shopId, startMillis, endMillis, limit = 5)
    }.collectAsState(initial = emptyList())

    val familySales by remember(shopId, startMillis, endMillis) {
        container.salesRepository.observeFamilySalesSummary(shopId, startMillis, endMillis, limit = 5)
    }.collectAsState(initial = emptyList())

    val todayExpenses by container.businessRepository.observeTodayExpensesTotal(shopId)
        .collectAsState(initial = 0L)
    val totalOutstanding by container.customerRepository.observeTotalOutstanding(shopId)
        .collectAsState(initial = 0L)
    val lowStock by container.inventoryRepository.observeLowStockProducts(shopId)
        .collectAsState(initial = emptyList())
    val allProducts by container.inventoryRepository.observeAllProducts(shopId)
        .collectAsState(initial = emptyList())
    val closings by container.businessRepository.observeDailyClosings(shopId)
        .collectAsState(initial = emptyList())

    var showClosingDialog by remember { mutableStateOf(false) }
    var isExportingCsv by remember { mutableStateOf(false) }
    var csvExportMessage by remember { mutableStateOf<String?>(null) }
    var csvExportIsError by remember { mutableStateOf(false) }

    val totalStockValuePaise = remember(allProducts) {
        allProducts.sumOf {
            val price = if (it.purchasePricePaise > 0L) it.purchasePricePaise else it.sellingPricePaise
            MoneyUtils.computeLineTotalPaise(it.stockMillis.coerceAtLeast(0L), price)
        }
    }

    Scaffold(
        topBar = { AppTopBar(title = stringResource(R.string.reports), onBack = onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = period == ReportPeriod.DAILY,
                        onClick = { period = ReportPeriod.DAILY },
                        label = { Text(stringResource(R.string.period_daily)) }
                    )
                    FilterChip(
                        selected = period == ReportPeriod.WEEKLY,
                        onClick = { period = ReportPeriod.WEEKLY },
                        label = { Text(stringResource(R.string.period_weekly)) }
                    )
                    FilterChip(
                        selected = period == ReportPeriod.MONTHLY,
                        onClick = { period = ReportPeriod.MONTHLY },
                        label = { Text(stringResource(R.string.period_monthly)) }
                    )
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.sales_and_payments))
                ReportCard {
                    ReportRow(stringResource(R.string.total_sales), periodSummary.totalSalesPaise)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.nav_bills), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${periodSummary.billCount}", style = MaterialTheme.typography.titleMedium)
                    }
                    ReportRow(stringResource(R.string.cash_received), periodSummary.cashPaise)
                    ReportRow(stringResource(R.string.upi_received), periodSummary.upiPaise)
                    ReportRow(stringResource(R.string.credit_sales), periodSummary.creditPaise)
                    ReportRow(stringResource(R.string.today_expenses), todayExpenses, isNegative = true)
                    periodSummary.estimatedProfitPaise?.let { profit ->
                        ReportRow(stringResource(R.string.estimated_profit), profit)
                    }
                }
            }

            if (topProducts.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.best_selling_products))
                    ReportCard {
                        topProducts.forEach { tp ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${tp.productName} (${QuantityUtils.formatQuantity(tp.totalQuantityMillis, tp.unit)})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                MoneyText(paise = tp.totalRevenuePaise)
                            }
                        }
                    }
                }
            }

            if (brandSales.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.brand_sales))
                    ReportCard {
                        brandSales.forEach { bs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${bs.groupName} (${bs.billCount})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                MoneyText(paise = bs.totalRevenuePaise)
                            }
                        }
                    }
                }
            }

            if (familySales.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.family_sales))
                    ReportCard {
                        familySales.forEach { fs ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${fs.groupName} (${fs.billCount})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                MoneyText(paise = fs.totalRevenuePaise)
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader(title = stringResource(R.string.stock_and_khata_report))
                ReportCard {
                    ReportRow(stringResource(R.string.total_stock_value), totalStockValuePaise)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.low_stock_items_count), style = MaterialTheme.typography.bodyMedium)
                        Text("${lowStock.size}", style = MaterialTheme.typography.titleMedium, color = if (lowStock.isNotEmpty()) ErrorRed else DeepGreen)
                    }
                    ReportRow(stringResource(R.string.customer_outstanding), totalOutstanding, isNegative = totalOutstanding > 0)
                }
            }

            item {
                PrimaryButton(
                    text = stringResource(R.string.close_today_register),
                    onClick = { showClosingDialog = true },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        text = if (isExportingCsv) "Exporting CSV..." else stringResource(R.string.export_csv_sheets),
                        enabled = !isExportingCsv,
                        onClick = {
                            if (isExportingCsv) return@SecondaryButton
                            isExportingCsv = true
                            csvExportMessage = null
                            csvExportIsError = false
                            scope.launch {
                                val salesResult = runCatching {
                                    container.salesRepository
                                        .observeSalesInRange(shopId, startMillis, endMillis)
                                        .first()
                                }
                                if (salesResult.isFailure) {
                                    isExportingCsv = false
                                    csvExportIsError = true
                                    csvExportMessage = "Export failed: ${salesResult.exceptionOrNull()?.localizedMessage ?: "Unable to read sales"}"
                                    return@launch
                                }
                                val sales = salesResult.getOrThrow()
                                val fileResult = CsvReportExporter.writeSalesCsvFile(context, sales)
                                if (fileResult.isFailure) {
                                    isExportingCsv = false
                                    csvExportIsError = true
                                    csvExportMessage = "Export failed: ${fileResult.exceptionOrNull()?.localizedMessage ?: "Unable to write CSV file"}"
                                    return@launch
                                }
                                val file = fileResult.getOrThrow()
                                csvExportIsError = false
                                csvExportMessage = "CSV ready (${sales.size} rows): ${file.name}"
                                isExportingCsv = false

                                val shareResult = CsvReportExporter.launchCsvShare(context, file)
                                if (shareResult.isFailure) {
                                    csvExportIsError = true
                                    csvExportMessage = "CSV saved (${file.name}), but sharing failed: ${shareResult.exceptionOrNull()?.localizedMessage ?: "No compatible app found"}"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isExportingCsv) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Preparing UTF-8 CSV...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    csvExportMessage?.let { msg ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (csvExportIsError) SoftRed else SoftGreen,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                color = if (csvExportIsError) ErrorRed else DeepGreen,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            if (closings.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.daily_closing_history))
                }
                items(closings, key = { it.id }) { closing ->
                    val expectedCash = closing.openingCashPaise + closing.cashReceivedPaise - closing.expensesPaise
                    val diff = closing.closingCashPaise - expectedCash
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(closing.dayKey, style = MaterialTheme.typography.titleMedium)
                                MoneyText(paise = closing.totalSalesPaise, color = DeepGreen)
                            }
                            Text(
                                "Bills: ${closing.billCount} • Expected Cash: ${MoneyUtils.formatPaise(expectedCash)} • Counted: ${MoneyUtils.formatPaise(closing.closingCashPaise)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Diff: ${MoneyUtils.formatPaise(diff)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (diff == 0L) PrimaryGreen else ErrorRed
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClosingDialog) {
        var openingCash by remember { mutableStateOf("0") }
        var closingCash by remember { mutableStateOf(MoneyUtils.paiseToInputString(periodSummary.cashPaise)) }
        var note by remember { mutableStateOf("") }

        val openPaise = MoneyUtils.parseRupeesToPaise(openingCash) ?: 0L
        val countedPaise = MoneyUtils.parseRupeesToPaise(closingCash) ?: 0L
        val expectedPaise = openPaise + periodSummary.cashPaise - todayExpenses
        val diffPaise = countedPaise - expectedPaise

        AlertDialog(
            onDismissRequest = { showClosingDialog = false },
            title = { Text(stringResource(R.string.daily_closing)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = openingCash, onValueChange = { openingCash = it }, label = { Text(stringResource(R.string.opening_cash_rupees)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = closingCash, onValueChange = { closingCash = it }, label = { Text(stringResource(R.string.closing_cash_rupees)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Text("Expected Cash: ${MoneyUtils.formatPaise(expectedPaise)}", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Difference: ${MoneyUtils.formatPaise(diffPaise)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (diffPaise == 0L) PrimaryGreen else ErrorRed
                    )
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text(stringResource(R.string.note_optional)) }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.businessRepository.createDailyClosing(
                            shopId = shopId,
                            openingCashPaise = openPaise,
                            closingCashPaise = countedPaise,
                            note = note,
                            userId = userId
                        )
                        showClosingDialog = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showClosingDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun ReportCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
private fun ReportRow(label: String, paise: Long, isNegative: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoneyText(paise = paise, color = if (isNegative) ErrorRed else DeepGreen)
    }
}
