package com.omdkirana.app.feature.invoice

import android.content.ClipData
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

/**
 * Generates clean, paginated A4 PDF invoices from persisted sale & sale-item snapshots.
 * Supports Devanagari (Marathi/Hindi) and English text, wrapped item names, and right-aligned amounts.
 */
class InvoicePdfGenerator(private val context: Context) {

    companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        private const val MARGIN_X = 36f
        private const val BOTTOM_SAFE_Y = PAGE_HEIGHT - 54f
    }

    suspend fun generateInvoicePdf(details: InvoiceDetails): File = withContext(Dispatchers.IO) {
        val invoicesDir = File(context.filesDir, "invoices").apply { mkdirs() }
        val file = File(invoicesDir, "${details.sale.invoiceNumber}.pdf")

        val document = PdfDocument()
        var pageNumber = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#172B27")
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#18231F")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerRightPaint = Paint(headerPaint).apply {
            textAlign = Paint.Align.RIGHT
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#18231F")
            textSize = 11f
        }
        val bodyRightPaint = Paint(bodyPaint).apply {
            textAlign = Paint.Align.RIGHT
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#78817C")
            textSize = 10f
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#D6DCD4")
            strokeWidth = 1f
        }

        val left = MARGIN_X
        val right = PAGE_WIDTH - MARGIN_X
        val colQtyRight = 360f
        val colRateRight = 460f
        val colAmtRight = right
        val maxItemWidth = 250f
        var y = 44f

        fun drawTableHeader() {
            canvas.drawText("Item", left, y, headerPaint)
            canvas.drawText("Qty", colQtyRight, y, headerRightPaint)
            canvas.drawText("Rate", colRateRight, y, headerRightPaint)
            canvas.drawText("Amount", colAmtRight, y, headerRightPaint)
            y += 8f
            canvas.drawLine(left, y, right, y, linePaint)
            y += 16f
        }

        fun ensureSpace(neededHeight: Float, redrawTableHeader: Boolean = false) {
            if (y + neededHeight > BOTTOM_SAFE_Y) {
                document.finishPage(page)
                pageNumber++
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = 44f
                canvas.drawText("${details.shop.name} • ${details.sale.invoiceNumber} (Page $pageNumber)", left, y, mutedPaint)
                y += 18f
                if (redrawTableHeader) drawTableHeader()
            }
        }

        // Shop Header
        canvas.drawText(details.shop.name, left, y, titlePaint)
        y += 18f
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
        y += 20f

        // Invoice Meta & Payment Status
        val paymentStatus = when {
            details.sale.creditAmountPaise <= 0L -> "PAID"
            details.sale.paidAmountPaise > 0L -> "PARTIALLY PAID"
            else -> "CREDIT SALE"
        }
        canvas.drawText("Invoice: ${details.sale.invoiceNumber}", left, y, headerPaint)
        canvas.drawText("Status: $paymentStatus", right, y, headerRightPaint)
        y += 16f
        canvas.drawText("Date: ${TimeUtils.formatDateTime(details.sale.createdAt)}", left, y, bodyPaint)
        y += 16f
        if (details.sale.customerNameSnapshot.isNotBlank()) {
            canvas.drawText("Customer: ${details.sale.customerNameSnapshot}", left, y, bodyPaint)
            y += 16f
        }
        y += 6f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 16f

        drawTableHeader()

        // Item Rows (using historical snapshots; wrapped cleanly)
        details.items.forEach { item ->
            val wrappedLines = wrapText(item.productNameSnapshot, bodyPaint, maxItemWidth)
            val rowHeight = (wrappedLines.size * 15f) + 6f
            ensureSpace(rowHeight, redrawTableHeader = true)

            val qtyText = QuantityUtils.formatQuantity(item.quantityMillis, item.unitSnapshot)
            val rateText = "${MoneyUtils.formatPaise(item.unitPricePaiseSnapshot)}/${item.unitSnapshot}"
            val amtText = MoneyUtils.formatPaise(item.lineTotalPaise)

            wrappedLines.forEachIndexed { idx, line ->
                canvas.drawText(line, left, y + (idx * 14f), bodyPaint)
            }
            canvas.drawText(qtyText, colQtyRight, y, bodyRightPaint)
            canvas.drawText(rateText, colRateRight, y, bodyRightPaint)
            canvas.drawText(amtText, colAmtRight, y, bodyRightPaint)
            y += rowHeight
        }

        ensureSpace(140f)
        y += 6f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 18f

        // Totals
        canvas.drawText("Subtotal", 360f, y, bodyPaint)
        canvas.drawText(MoneyUtils.formatPaise(details.sale.subtotalPaise), colAmtRight, y, bodyRightPaint)
        y += 16f
        if (details.sale.discountPaise > 0L) {
            canvas.drawText("Discount", 360f, y, bodyPaint)
            canvas.drawText("-${MoneyUtils.formatPaise(details.sale.discountPaise)}", colAmtRight, y, bodyRightPaint)
            y += 16f
        }
        val grandPaint = Paint(titlePaint).apply { textSize = 14f }
        val grandRightPaint = Paint(grandPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("Grand Total", 360f, y, grandPaint)
        canvas.drawText(MoneyUtils.formatPaise(details.sale.totalAmountPaise), colAmtRight, y, grandRightPaint)
        y += 18f

        canvas.drawText("Amount Paid", 360f, y, bodyPaint)
        canvas.drawText(MoneyUtils.formatPaise(details.sale.paidAmountPaise), colAmtRight, y, bodyRightPaint)
        y += 16f
        if (details.sale.creditAmountPaise > 0L) {
            canvas.drawText("Balance Due (Khata)", 360f, y, headerPaint)
            canvas.drawText(MoneyUtils.formatPaise(details.sale.creditAmountPaise), colAmtRight, y, headerRightPaint)
            y += 18f
        }

        // Payment Breakdown
        y += 8f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 16f
        canvas.drawText("Payment Details", left, y, headerPaint)
        y += 15f
        if (details.payments.isEmpty() && details.sale.creditAmountPaise > 0L) {
            canvas.drawText("Credit / Khata: ${MoneyUtils.formatPaise(details.sale.creditAmountPaise)}", left, y, bodyPaint)
            y += 14f
        } else {
            details.payments.forEach { p ->
                canvas.drawText("${p.method}: ${MoneyUtils.formatPaise(p.amountPaise)}", left, y, bodyPaint)
                y += 14f
            }
            if (details.sale.creditAmountPaise > 0L) {
                canvas.drawText("Khata (Credit): ${MoneyUtils.formatPaise(details.sale.creditAmountPaise)}", left, y, bodyPaint)
                y += 14f
            }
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

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (paint.measureText(text) <= maxWidth) return listOf(text)
        val words = text.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "${current} $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return if (lines.isEmpty()) listOf(text) else lines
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
            clipData = ClipData.newRawUri("Invoice $invoiceNumber", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Invoice $invoiceNumber").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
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
        runCatching { context.startActivity(intent) }
    }
}
