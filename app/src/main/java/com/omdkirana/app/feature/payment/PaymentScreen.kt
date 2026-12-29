package com.omdkirana.app.feature.payment

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.PaymentAllocation
import com.omdkirana.app.core.domain.PaymentMethod
import com.omdkirana.app.core.ui.components.AppTopBar
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.ErrorRed
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import com.omdkirana.app.core.ui.theme.SoftGreen
import com.omdkirana.app.core.ui.theme.SoftRed
import com.omdkirana.app.feature.billing.BillingViewModel

private enum class PaymentMode { CASH, UPI, CREDIT, SPLIT }

@Composable
fun PaymentScreen(
    container: AppContainer,
    shopId: String,
    userId: String,
    deviceId: String,
    billingViewModel: BillingViewModel,
    onBack: () -> Unit,
    onSaleCompleted: (String) -> Unit
) {
    val state by billingViewModel.uiState.collectAsState()
    val customers by container.customerRepository.observeCustomers(shopId)
        .collectAsState(initial = emptyList())

    val payablePaise = state.grandTotalPaise
    var mode by remember { mutableStateOf(PaymentMode.CASH) }
    var cashTenderedInput by remember(payablePaise) {
        mutableStateOf(MoneyUtils.paiseToInputString(payablePaise))
    }
    var splitCashInput by remember { mutableStateOf("") }
    var splitUpiInput by remember { mutableStateOf("") }
    var showCustomerPicker by remember { mutableStateOf(false) }

    val cashTenderedPaise = MoneyUtils.parseRupeesToPaise(cashTenderedInput) ?: 0L
    val splitCashPaise = MoneyUtils.parseRupeesToPaise(splitCashInput) ?: 0L
    val splitUpiPaise = MoneyUtils.parseRupeesToPaise(splitUpiInput) ?: 0L

    val (paidCash, paidUpi, creditPaise, changePaise, modeValidationError) = when (mode) {
        PaymentMode.CASH -> {
            val effectiveCash = cashTenderedPaise.coerceAtMost(payablePaise)
            val change = (cashTenderedPaise - payablePaise).coerceAtLeast(0L)
            val rem = (payablePaise - effectiveCash).coerceAtLeast(0L)
            val err = when {
                rem > 0L && state.selectedCustomer == null ->
                    stringResource(R.string.error_select_customer_for_partial)
                else -> null
            }
            PaymentCalc(effectiveCash, 0L, rem, change, err)
        }
        PaymentMode.UPI -> {
            PaymentCalc(0L, payablePaise, 0L, 0L, null)
        }
        PaymentMode.CREDIT -> {
            val err = if (state.selectedCustomer == null) {
                stringResource(R.string.error_select_customer_for_khata)
            } else null
            PaymentCalc(0L, 0L, payablePaise, 0L, err)
        }
        PaymentMode.SPLIT -> {
            val sumPaid = splitCashPaise + splitUpiPaise
            val rem = (payablePaise - sumPaid).coerceAtLeast(0L)
            val err = when {
                sumPaid > payablePaise -> stringResource(R.string.error_split_exceeds_total)
                rem > 0L && state.selectedCustomer == null ->
                    stringResource(R.string.error_select_customer_for_partial)
                else -> null
            }
            PaymentCalc(splitCashPaise, splitUpiPaise, rem, 0L, err)
        }
    }

    val validationError = if (state.hasUnpricedCustomItems) {
        "Enter ₹ price for all walk-in items before checkout"
    } else {
        modeValidationError
    }

    Scaffold(
        topBar = {
            AppTopBar(title = stringResource(R.string.payment_title), onBack = onBack)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Prominent Payable Amount
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = SoftGreen
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.payable_amount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeepGreen
                    )
                    Spacer(Modifier.height(4.dp))
                    MoneyText(
                        paise = payablePaise,
                        style = MaterialTheme.typography.headlineMedium,
                        color = DeepGreen
                    )
                }
            }

            // Payment Mode Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    PaymentMode.CASH to stringResource(R.string.cash),
                    PaymentMode.UPI to stringResource(R.string.upi),
                    PaymentMode.CREDIT to stringResource(R.string.khata),
                    PaymentMode.SPLIT to stringResource(R.string.split)
                ).forEach { (m, label) ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(label) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DeepGreen,
                            selectedLabelColor = androidx.compose.ui.graphics.Color.White
                        )
                    )
                }
            }

            // Mode-specific inputs
            when (mode) {
                PaymentMode.CASH -> {
                    OutlinedTextField(
                        value = cashTenderedInput,
                        onValueChange = { cashTenderedInput = it },
                        label = { Text(stringResource(R.string.cash_received_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val exactStr = MoneyUtils.paiseToInputString(payablePaise)
                        listOf(
                            "Exact" to exactStr,
                            "₹50" to "50",
                            "₹100" to "100",
                            "₹200" to "200",
                            "₹500" to "500"
                        ).forEach { (label, valStr) ->
                            FilterChip(
                                selected = cashTenderedInput == valStr,
                                onClick = { cashTenderedInput = valStr },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                    if (changePaise > 0L) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = SoftGreen
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(stringResource(R.string.change_to_return), style = MaterialTheme.typography.titleMedium)
                                MoneyText(paise = changePaise, color = PrimaryGreen)
                            }
                        }
                    }
                }
                PaymentMode.UPI -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.upi_payment_full), style = MaterialTheme.typography.bodyLarge)
                            MoneyText(paise = payablePaise)
                        }
                    }
                }
                PaymentMode.CREDIT -> {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCustomerPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(stringResource(R.string.khata_customer), style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = state.selectedCustomer?.name ?: stringResource(R.string.tap_to_select_customer),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(stringResource(R.string.change), color = PrimaryGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                PaymentMode.SPLIT -> {
                    OutlinedTextField(
                        value = splitCashInput,
                        onValueChange = { splitCashInput = it },
                        label = { Text(stringResource(R.string.cash_amount_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = splitUpiInput,
                        onValueChange = { splitUpiInput = it },
                        label = { Text(stringResource(R.string.upi_amount_rupees)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (creditPaise > 0L) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCustomerPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            color = SoftRed
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = state.selectedCustomer?.name?.let { "Khata ($it)" }
                                        ?: stringResource(R.string.tap_to_select_customer_khata),
                                    color = ErrorRed
                                )
                                MoneyText(paise = creditPaise, color = ErrorRed)
                            }
                        }
                    }
                }
            }

            // Payment Summary
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.payment_summary), style = MaterialTheme.typography.titleMedium)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SummaryRow(stringResource(R.string.cash), paidCash)
                    SummaryRow(stringResource(R.string.upi), paidUpi)
                    SummaryRow(stringResource(R.string.khata), creditPaise)
                }
            }

            if (validationError != null) {
                Text(text = validationError, color = ErrorRed, style = MaterialTheme.typography.bodyMedium)
            }
            state.checkoutError?.let { err ->
                Text(text = err, color = ErrorRed, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                text = stringResource(R.string.confirm_save_bill),
                onClick = {
                    val allocs = buildList {
                        if (paidCash > 0L) add(PaymentAllocation(PaymentMethod.CASH, paidCash))
                        if (paidUpi > 0L) add(PaymentAllocation(PaymentMethod.UPI, paidUpi))
                    }
                    billingViewModel.completeCheckout(
                        shopId = shopId,
                        userId = userId,
                        deviceId = deviceId,
                        payments = allocs,
                        creditPaise = creditPaise,
                        onSuccess = onSaleCompleted
                    )
                },
                enabled = validationError == null && !state.isCheckingOut,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showCustomerPicker) {
        AlertDialog(
            onDismissRequest = { showCustomerPicker = false },
            title = { Text(stringResource(R.string.select_customer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    customers.forEach { cust ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    billingViewModel.selectCustomer(cust)
                                    showCustomerPicker = false
                                },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cust.name)
                                MoneyText(paise = cust.outstandingPaise)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCustomerPicker = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun SummaryRow(label: String, paise: Long) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoneyText(paise = paise, style = MaterialTheme.typography.bodyLarge)
    }
}

private data class PaymentCalc(
    val paidCash: Long,
    val paidUpi: Long,
    val creditPaise: Long,
    val changePaise: Long,
    val error: String?
)
