package com.omdkirana.app.feature.invoice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.omdkirana.app.R
import com.omdkirana.app.core.data.AppContainer
import com.omdkirana.app.core.domain.InvoiceDetails
import com.omdkirana.app.core.ui.components.LoadingState
import com.omdkirana.app.core.ui.components.MoneyText
import com.omdkirana.app.core.ui.components.PrimaryButton
import com.omdkirana.app.core.ui.components.SecondaryButton
import com.omdkirana.app.core.ui.theme.DeepGreen
import com.omdkirana.app.core.ui.theme.PrimaryGreen
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun InvoiceSuccessScreen(
    container: AppContainer,
    saleId: String,
    onRepeatBill: (String) -> Unit,
    onNewBill: () -> Unit,
    onGoHome: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var details by remember { mutableStateOf<InvoiceDetails?>(null) }
    var pdfFile by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(saleId) {
        val loaded = container.salesRepository.getInvoiceDetails(saleId)
        details = loaded
        if (loaded != null) {
            pdfFile = container.invoicePdfGenerator.generateInvoicePdf(loaded)
        }
    }

    Scaffold { padding ->
        val d = details
        if (d == null) {
            LoadingState(modifier = Modifier.padding(padding))
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = PrimaryGreen,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.bill_saved_success),
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(d.shop.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${d.sale.invoiceNumber} • ${com.omdkirana.app.core.common.TimeUtils.formatDateTime(d.sale.createdAt)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            MoneyText(
                                paise = d.sale.totalAmountPaise,
                                style = MaterialTheme.typography.titleLarge,
                                color = DeepGreen
                            )
                        }
                        if (d.sale.customerNameSnapshot.isNotBlank()) {
                            Text(
                                "Customer: ${d.sale.customerNameSnapshot}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        d.items.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${item.productNameSnapshot} (${com.omdkirana.app.core.common.QuantityUtils.formatQuantity(item.quantityMillis, item.unitSnapshot)})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                MoneyText(paise = item.lineTotalPaise, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        if (d.sale.discountPaise > 0L) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(stringResource(R.string.discount), style = MaterialTheme.typography.bodyMedium)
                                Text("-${com.omdkirana.app.core.common.MoneyUtils.formatPaise(d.sale.discountPaise)}")
                            }
                        }
                        d.payments.forEach { p ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(p.method, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                MoneyText(paise = p.amountPaise, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (d.sale.creditAmountPaise > 0L) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(stringResource(R.string.khata), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                MoneyText(paise = d.sale.creditAmountPaise, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                SecondaryButton(
                    text = stringResource(R.string.share_invoice),
                    icon = Icons.Default.Share,
                    onClick = {
                        scope.launch {
                            try {
                                val file = pdfFile ?: container.invoicePdfGenerator.generateInvoicePdf(d)
                                pdfFile = file
                                container.invoicePdfGenerator.sharePdf(file, d.sale.invoiceNumber)
                            } catch (e: Exception) {
                                errorMsg = e.message
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton(
                    text = stringResource(R.string.view_pdf),
                    icon = Icons.Default.PictureAsPdf,
                    onClick = {
                        scope.launch {
                            try {
                                val file = pdfFile ?: container.invoicePdfGenerator.generateInvoicePdf(d)
                                pdfFile = file
                                container.invoicePdfGenerator.viewPdf(file)
                            } catch (e: Exception) {
                                errorMsg = e.message
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(20.dp))
                PrimaryButton(
                    text = stringResource(R.string.nav_new_bill),
                    onClick = onNewBill,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = stringResource(R.string.repeat_bill),
                    onClick = { onRepeatBill(saleId) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = stringResource(R.string.nav_home),
                    onClick = onGoHome,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
