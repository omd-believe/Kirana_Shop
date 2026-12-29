package com.omdkirana.app

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.export.CsvReportExporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CsvExportInstrumentedTest {

    @Test
    fun writeSalesCsvFileAndGenerateFileProviderUri() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sales = listOf(
            SaleEntity(
                id = "sale-1",
                shopId = "shop-1",
                invoiceNumber = "INV-2026-01",
                customerNameSnapshot = "रमेश किराणा, \"पुणे\"",
                subtotalPaise = 15000L,
                discountPaise = 500L,
                totalAmountPaise = 14500L,
                paidAmountPaise = 14500L,
                creditAmountPaise = 0L,
                paymentSummary = "UPI"
            )
        )

        val fileResult = CsvReportExporter.writeSalesCsvFile(context, sales, dayKey = "test_export")
        assertTrue(fileResult.isSuccess)
        val file = fileResult.getOrThrow()
        assertTrue(file.exists())

        val readBack = file.readText(Charsets.UTF_8)
        assertTrue(readBack.contains(CsvReportExporter.CSV_HEADER))
        assertTrue(readBack.contains("\"रमेश किराणा, \"\"पुणे\"\"\""))

        val uri = CsvReportExporter.getShareableCsvUri(context, file)
        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.fileprovider", uri.authority)

        context.contentResolver.openInputStream(uri)?.use { stream ->
            val viaProvider = stream.bufferedReader(Charsets.UTF_8).readText()
            assertEquals(readBack, viaProvider)
        } ?: error("Failed to open URI from FileProvider")

        val chooser = CsvReportExporter.createCsvShareIntent(context, uri)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue((chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        @Suppress("DEPRECATION")
        val targetIntent = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND, targetIntent!!.action)
        assertEquals("text/csv", targetIntent.type)
        assertNotNull(targetIntent.clipData)
        assertTrue((targetIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        file.delete()
    }

    @Test
    fun launchCsvShareHandlesInvalidFileGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val outsideFile = File("/nonexistent/outside/path/report.csv")
        val result = CsvReportExporter.launchCsvShare(context, outsideFile)
        assertTrue(result.isFailure)
    }
}
