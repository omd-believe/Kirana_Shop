package com.omdkirana.app.core.export

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.database.entity.SaleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Generates RFC 4180 compliant UTF-8 CSV sales reports and shares them safely
 * via Android FileProvider and Sharesheet without requiring storage permissions.
 */
object CsvReportExporter {

    const val CSV_HEADER = "Invoice,DateTime,Customer,Payment,SubtotalINR,DiscountINR,TotalINR,PaidINR,CreditINR"

    fun escapeCsvField(value: String): String {
        val needsQuoting = value.indexOfAny(charArrayOf(',', '"', '\n', '\r')) >= 0
        if (!needsQuoting) return value
        return buildString(value.length + 4) {
            append('"')
            for (ch in value) {
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    fun buildSalesCsv(sales: List<SaleEntity>): String {
        val sb = StringBuilder()
        sb.appendLine(CSV_HEADER)
        for (s in sales) {
            sb.append(escapeCsvField(s.invoiceNumber)).append(',')
                .append(escapeCsvField(TimeUtils.formatDateTime(s.createdAt))).append(',')
                .append(escapeCsvField(s.customerNameSnapshot)).append(',')
                .append(escapeCsvField(s.paymentSummary)).append(',')
                .append(MoneyUtils.paiseToInputString(s.subtotalPaise)).append(',')
                .append(MoneyUtils.paiseToInputString(s.discountPaise)).append(',')
                .append(MoneyUtils.paiseToInputString(s.totalAmountPaise)).append(',')
                .append(MoneyUtils.paiseToInputString(s.paidAmountPaise)).append(',')
                .append(MoneyUtils.paiseToInputString(s.creditAmountPaise))
                .appendLine()
        }
        return sb.toString()
    }

    suspend fun writeSalesCsvFile(
        context: Context,
        sales: List<SaleEntity>,
        dayKey: String = TimeUtils.dayKey()
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "shared")
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("Unable to create export directory")
            }
            val file = File(dir, "omd_kirana_sales_$dayKey.csv")
            val csvContent = buildSalesCsv(sales)
            file.writeText(csvContent, Charsets.UTF_8)
            file
        }
    }

    fun getShareableCsvUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun createCsvShareIntent(
        context: Context,
        uri: Uri,
        chooserTitle: String = "Export CSV"
    ): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "OMD Kirana Sales Report")
            clipData = ClipData.newRawUri("OMD Kirana Sales Report", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (findActivity(context) == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return chooser
    }

    fun launchCsvShare(
        context: Context,
        file: File,
        chooserTitle: String = "Export CSV"
    ): Result<Unit> {
        return try {
            val uri = getShareableCsvUri(context, file)
            val chooser = createCsvShareIntent(context, uri, chooserTitle)
            val activity = findActivity(context)
            if (activity != null) {
                activity.startActivity(chooser)
            } else {
                context.startActivity(chooser)
            }
            Result.success(Unit)
        } catch (e: ActivityNotFoundException) {
            Result.failure(IllegalStateException("No compatible app found to share CSV files", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    tailrec fun findActivity(context: Context): Activity? {
        return when (context) {
            is Activity -> context
            is ContextWrapper -> findActivity(context.baseContext)
            else -> null
        }
    }
}
