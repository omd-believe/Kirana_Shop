package com.omdkirana.app.feature.customers

import android.content.Intent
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.PaymentMethod
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.LoadingState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.components.SectionHeader
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import com.omdkirana.app.core.ui.theme.SoftRed
import kotlinx.coroutines.launch

@Composable
fun CustomerDetailScreen(
    container: AppContainer,
    shopId: String,
    customerId: String,
    deviceId: String,
    userId: String,
    onBack: () -> Unit,
    onCreateCreditSale: (com.omdkirana.app.core.database.entity.CustomerEntity) -> Unit,
    onOpenSale: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val customer by container.customerRepository.observeCustomerById(customerId)
        .collectAsState(initial = null)
    val ledger by container.customerRepository.observeLedger(customerId)
        .collectAsState(initial = emptyList())
    val customerSales by container.salesRepository.observeSalesForCustomer(shopId, customerId)
        .collectAsState(initial = emptyList())
    val shop by container.shopRepository.observeShop(shopId).collectAsState(initial = null)

    var showPaymentDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppTopBar(
                title = customer?.name ?: stringResource(R.string.customer_details),
                subtitle = customer?.phone,
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        val c = customer ?: return@IconButton
                        val summary = buildString {
                            appendLine("${shop?.name ?: "OMD Kirana"} - Khata Statement")
                            appendLine("Customer: ${c.name}")
                            appendLine("Outstanding Balance: ${MoneyUtils.formatPaise(c.outstandingPaise)}")
                            appendLine("Recent Entries:")
                            ledger.take(10).forEach { entry ->
                                val amt = MoneyUtils.formatPaise(kotlin.math.abs(entry.amountPaise))
                                val sign = if (entry.amountPaise > 0) "+" else "-"
                                appendLine("• ${TimeUtils.formatDate(entry.createdAt)}: $sign$amt (Bal: ${MoneyUtils.formatPaise(entry.balanceAfterPaise)})")
                            }
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, summary)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Statement"))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share_statement))
                    }
                }
            )
        }
    ) { padding ->
        val c = customer
        if (c == null) {
            LoadingState(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (c.outstandingPaise > 0) SoftRed else SoftGreen
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(stringResource(R.string.outstanding_balance), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            MoneyText(
                                paise = c.outstandingPaise,
                                style = MaterialTheme.typography.headlineMedium,
                                color = if (c.outstandingPaise > 0) ErrorRed else PrimaryGreen
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Purchases: ${MoneyUtils.formatPaise(c.totalPurchasesPaise)}", style = MaterialTheme.typography.labelMedium)
                                Text("Paid: ${MoneyUtils.formatPaise(c.totalPaymentsPaise)}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PrimaryButton(
                            text = stringResource(R.string.record_payment),
                            onClick = { showPaymentDialog = true },
                            modifier = Modifier.weight(1f)
                        )
                        SecondaryButton(
                            text = stringResource(R.string.credit_sale),
                            onClick = { onCreateCreditSale(c) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (customerSales.isNotEmpty()) {
                    item {
                        SectionHeader(title = stringResource(R.string.nav_bills))
                    }
                    items(customerSales.take(10), key = { "sale_${it.id}" }) { sale ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSale(sale.id) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(sale.invoiceNumber, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        TimeUtils.formatDateTime(sale.createdAt),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                MoneyText(paise = sale.totalAmountPaise)
                            }
                        }
                    }
                }

                item {
                    SectionHeader(title = stringResource(R.string.ledger))
                }

                items(ledger, key = { it.id }) { entry ->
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
                                Text(entry.note.ifBlank { entry.entryType }, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${TimeUtils.formatDateTime(entry.createdAt)} • Bal: ${MoneyUtils.formatPaise(entry.balanceAfterPaise)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val isCredit = entry.amountPaise > 0
                            Text(
                                text = (if (isCredit) "+" else "-") + MoneyUtils.formatPaise(kotlin.math.abs(entry.amountPaise)),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isCredit) ErrorRed else PrimaryGreen
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPaymentDialog && customer != null) {
        var amountInput by remember {
            mutableStateOf(
                if (customer!!.outstandingPaise > 0) MoneyUtils.paiseToInputString(customer!!.outstandingPaise) else ""
            )
        }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        var note by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showPaymentDialog = false },
            title = { Text(stringResource(R.string.record_payment)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text(stringResource(R.string.amount_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(PaymentMethod.CASH, PaymentMethod.UPI).forEach { m ->
                            FilterChip(
                                selected = method == m,
                                onClick = { method = m },
                                label = { Text(m.key) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(stringResource(R.string.note_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val paise = MoneyUtils.parseRupeesToPaise(amountInput) ?: 0L
                    if (paise > 0L) {
                        scope.launch {
                            container.customerRepository.recordKhataPayment(
                                shopId = shopId,
                                customerId = customerId,
                                amountPaise = paise,
                                method = method.key,
                                note = note,
                                deviceId = deviceId,
                                userId = userId
                            )
                            container.syncCoordinator.enqueueImmediateSync()
                            showPaymentDialog = false
                        }
                    }
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPaymentDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
