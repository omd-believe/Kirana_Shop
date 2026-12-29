package com.omdkirana.app.feature.invoice

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.domain.InvoiceDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class InvoicePdfGenerator(private val context: Context) {

    suspend fun generateInvoicePdf(details: InvoiceDetails): File = withContext(Dispatchers.IO) {
        val invoicesDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val file = File(invoicesDir, "${details.sale.invoiceNumber}.pdf")

        val pageWidth = 420 // Clean A5-like width for mobile & WhatsApp viewing
        val rowHeight = 20
        val baseHeight = 280 + (details.items.size * rowHeight) + (details.payments.size * 18)
        val pageHeight = baseHeight.coerceAtLeast(420)

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = document.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint().apply {
            color = Color.parseColor("#172B27")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerPaint = Paint().apply {
            color = Color.parseColor("#18231F")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#18231F")
            textSize = 11f
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#78817C")
            textSize = 10f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#E7EAE6")
            strokeWidth = 1f
        }

        var y = 32f
        val left = 24f
        val right = pageWidth - 24f

        // Shop Header
        canvas.drawText(details.shop.name, left, y, titlePaint)
        y += 16f
        if (details.shop.address.isNotBlank()) {
            canvas.drawText(details.shop.address, left, y, mutedPaint)
            y += 14f
        }
        if (details.shop.phone.isNotBlank()) {
            canvas.drawText("Ph: ${details.shop.phone}", left, y, mutedPaint)
            y += 14f
        }
        y += 6f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 18f

        // Invoice Meta
        canvas.drawText("Invoice: ${details.sale.invoiceNumber}", left, y, headerPaint)
        y += 15f
        canvas.drawText("Date: ${TimeUtils.formatDateTime(details.sale.createdAt)}", left, y, bodyPaint)
        y += 15f
        if (details.sale.customerNameSnapshot.isNotBlank()) {
            canvas.drawText("Customer: ${details.sale.customerNameSnapshot}", left, y, bodyPaint)
            y += 15f
        }
        y += 6f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 16f

        // Items Header
        canvas.drawText("Item", left, y, headerPaint)
        canvas.drawText("Qty", 210f, y, headerPaint)
        canvas.drawText("Rate", 275f, y, headerPaint)
        canvas.drawText("Total", 345f, y, headerPaint)
        y += 8f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 16f

        details.items.forEach { item ->
            val name = if (item.productNameSnapshot.length > 26) {
                item.productNameSnapshot.take(25) + "…"
            } else item.productNameSnapshot
            canvas.drawText(name, left, y, bodyPaint)
            canvas.drawText(QuantityUtils.formatQuantity(item.quantityMillis, item.unitSnapshot), 210f, y, bodyPaint)
            canvas.drawText(MoneyUtils.formatPaise(item.unitPricePaiseSnapshot), 275f, y, bodyPaint)
            canvas.drawText(MoneyUtils.formatPaise(item.lineTotalPaise), 345f, y, bodyPaint)
            y += rowHeight.toFloat()
        }

        y += 4f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 18f

        // Totals
        canvas.drawText("Subtotal:", 230f, y, bodyPaint)
        canvas.drawText(MoneyUtils.formatPaise(details.sale.subtotalPaise), 345f, y, bodyPaint)
        y += 16f
        if (details.sale.discountPaise > 0L) {
            canvas.drawText("Discount:", 230f, y, bodyPaint)
            canvas.drawText("-${MoneyUtils.formatPaise(details.sale.discountPaise)}", 345f, y, bodyPaint)
            y += 16f
        }
        canvas.drawText("Grand Total:", 230f, y, titlePaint.apply { textSize = 14f })
        canvas.drawText(MoneyUtils.formatPaise(details.sale.totalAmountPaise), 345f, y, titlePaint)
        y += 22f

        // Payment Breakdown
        canvas.drawText("Payments:", left, y, headerPaint)
        y += 15f
        details.payments.forEach { p ->
            canvas.drawText("${p.method}: ${MoneyUtils.formatPaise(p.amountPaise)}", left, y, bodyPaint)
            y += 14f
        }
        if (details.sale.creditAmountPaise > 0L) {
            canvas.drawText("Khata (Credit): ${MoneyUtils.formatPaise(details.sale.creditAmountPaise)}", left, y, bodyPaint)
            y += 14f
        }

        y += 16f
        val footer = details.shop.invoiceFooter.ifBlank { "Thank you for shopping with ${details.shop.name}!" }
        canvas.drawText(footer, left, y, mutedPaint)

        document.finishPage(page)
        FileOutputStream(file).use { out ->
            document.writeTo(out)
        }
        document.close()
        file
    }

    fun sharePdf(file: File, invoiceNumber: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Invoice $invoiceNumber")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Invoice $invoiceNumber").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun viewPdf(file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
