package com.omdkirana.app

import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.domain.CartItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyAndQuantityTest {

    @Test
    fun parseAndFormatPaise_exactArithmetic() {
        assertEquals(12550L, MoneyUtils.parseRupeesToPaise("125.50"))
        assertEquals(10000L, MoneyUtils.parseRupeesToPaise("100"))
        assertNull(MoneyUtils.parseRupeesToPaise("abc"))
        assertEquals("₹125.50", MoneyUtils.formatPaise(12550L))
        assertEquals("₹1,000", MoneyUtils.formatPaise(100000L))
    }

    @Test
    fun fractionalLooseQuantity_calculatesExactLineTotal() {
        // 1.25 kg at ₹80/kg = ₹100.00 (10000 paise)
        val qtyMillis = QuantityUtils.parseQuantityToMillis("1.25")!!
        assertEquals(1250L, qtyMillis)
        val item = CartItem(
            productId = "p1",
            name = "Toor Dal",
            unit = "kg",
            unitPricePaise = 8000L,
            purchasePricePaise = 7000L,
            quantityMillis = qtyMillis
        )
        assertEquals(10000L, item.lineTotalPaise)
        assertEquals("1.25 kg", QuantityUtils.formatQuantity(qtyMillis, "kg"))
    }

    @Test
    fun halfKgQuantity_calculatesExactLineTotal() {
        // 0.5 kg at ₹45/kg = ₹22.50 (2250 paise)
        val qtyMillis = QuantityUtils.parseQuantityToMillis("0.5")!!
        assertEquals(500L, qtyMillis)
        assertEquals(2250L, MoneyUtils.computeLineTotalPaise(qtyMillis, 4500L))
    }

    @Test
    fun invoiceNumberGeneration_isDeterministicAndFormatted() {
        val inv = IdGenerator.newInvoiceNumber("OMD", 42L, 1735390000000L)
        assert(inv.startsWith("OMD-"))
        assert(inv.endsWith("-0042"))
    }
}
