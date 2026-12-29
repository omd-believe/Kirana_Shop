package com.omdkirana.app

import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.export.CsvReportExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvReportExporterTest {

    private fun sampleSale(
        id: String = "s1",
        invoice: String = "INV-001",
        customer: String = "Walk-in",
        subtotalPaise: Long = 10000L,
        discountPaise: Long = 500L,
        totalPaise: Long = 9500L,
        paidPaise: Long = 9500L,
        creditPaise: Long = 0L,
        paymentSummary: String = "CASH",
        createdAt: Long = 1735449600000L
    ) = SaleEntity(
        id = id,
        shopId = "shop-1",
        invoiceNumber = invoice,
        customerNameSnapshot = customer,
        subtotalPaise = subtotalPaise,
        discountPaise = discountPaise,
        totalAmountPaise = totalPaise,
        paidAmountPaise = paidPaise,
        creditAmountPaise = creditPaise,
        paymentSummary = paymentSummary,
        createdAt = createdAt
    )

    @Test
    fun emptySalesProducesHeaderOnly() {
        val csv = CsvReportExporter.buildSalesCsv(emptyList())
        val lines = csv.trimEnd('\r', '\n').lines()
        assertEquals(1, lines.size)
        assertEquals(CsvReportExporter.CSV_HEADER, lines[0])
    }

    @Test
    fun normalSalesProducesCorrectHeaderAndRowCounts() {
        val sales = listOf(
            sampleSale(id = "s1", invoice = "INV-101", customer = "Ramesh", totalPaise = 25050L, paidPaise = 25050L),
            sampleSale(id = "s2", invoice = "INV-102", customer = "Suresh", totalPaise = 12000L, paidPaise = 5000L, creditPaise = 7000L, paymentSummary = "SPLIT")
        )
        val csv = CsvReportExporter.buildSalesCsv(sales)
        val lines = csv.trimEnd('\r', '\n').lines()
        assertEquals(3, lines.size)
        assertEquals(CsvReportExporter.CSV_HEADER, lines[0])
        assertTrue(lines[1].startsWith("INV-101,"))
        assertTrue(lines[1].contains(",Ramesh,CASH,"))
        assertTrue(lines[2].startsWith("INV-102,"))
        assertTrue(lines[2].contains(",Suresh,SPLIT,"))
    }

    @Test
    fun escapesCommasQuotesAndMultilineText() {
        val escaped = CsvReportExporter.escapeCsvField("Patil, \"Kirana\"\nLine2")
        assertEquals("\"Patil, \"\"Kirana\"\"\nLine2\"", escaped)

        val csv = CsvReportExporter.buildSalesCsv(
            listOf(sampleSale(customer = "Patil, \"Kirana\"\nShop"))
        )
        assertTrue(csv.contains("\"Patil, \"\"Kirana\"\"\nShop\""))
    }

    @Test
    fun preservesMarathiAndHindiUnicodeText() {
        val marathi = "रमेश किराणा स्टोअर"
        val hindi = "सुरेश जनरल स्टोर"
        val csv = CsvReportExporter.buildSalesCsv(
            listOf(
                sampleSale(id = "s1", invoice = "INV-M1", customer = marathi),
                sampleSale(id = "s2", invoice = "INV-H1", customer = hindi)
            )
        )
        assertTrue(csv.contains(marathi))
        assertTrue(csv.contains(hindi))
    }
}
