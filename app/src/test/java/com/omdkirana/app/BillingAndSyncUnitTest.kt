package com.omdkirana.app

import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.domain.CartItem
import com.omdkirana.app.core.domain.PaymentAllocation
import com.omdkirana.app.core.domain.PaymentMethod
import com.omdkirana.app.core.domain.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingAndSyncUnitTest {

    @Test
    fun cartItem_productDiscount_clampsAndComputesExactTotal() {
        val item = CartItem(
            productId = "p1",
            name = "Sugar",
            unit = "kg",
            unitPricePaise = 4400L, // ₹44/kg
            purchasePricePaise = 4000L,
            quantityMillis = 2500L, // 2.5 kg -> ₹110.00
            discountPaise = 1000L // ₹10.00 off
        )
        assertEquals(11000L, item.grossTotalPaise)
        assertEquals(1000L, item.effectiveDiscountPaise)
        assertEquals(10000L, item.lineTotalPaise)
    }

    @Test
    fun cartItem_excessiveDiscount_neverGoesNegative() {
        val item = CartItem(
            productId = "p2",
            name = "Biscuit",
            unit = "pkt",
            unitPricePaise = 1000L,
            purchasePricePaise = 800L,
            quantityMillis = 1000L,
            discountPaise = 5000L
        )
        assertEquals(1000L, item.effectiveDiscountPaise)
        assertEquals(0L, item.lineTotalPaise)
    }

    @Test
    fun splitPayment_andCashChange_calculations() {
        val billTotal = 25000L // ₹250.00
        val cashTendered = 50000L // ₹500.00
        val change = (cashTendered - billTotal).coerceAtLeast(0L)
        assertEquals(25000L, change)

        val split = listOf(
            PaymentAllocation(PaymentMethod.CASH, 10000L),
            PaymentAllocation(PaymentMethod.UPI, 10000L)
        )
        val paid = split.sumOf { it.amountPaise }
        val remainingCredit = (billTotal - paid).coerceAtLeast(0L)
        assertEquals(20000L, paid)
        assertEquals(5000L, remainingCredit)
    }

    @Test
    fun invoiceNumbering_sequentialAndUnique() {
        val now = 1735390000000L
        val inv1 = IdGenerator.newInvoiceNumber("omd", 1L, now)
        val inv2 = IdGenerator.newInvoiceNumber("omd", 2L, now)
        assertNotEquals(inv1, inv2)
        assertTrue(inv1.endsWith("-0001"))
        assertTrue(inv2.endsWith("-0002"))
    }

    @Test
    fun rolePermissions_enforcedCorrectly() {
        assertTrue(UserRole.OWNER.canManageDevices())
        assertTrue(UserRole.OWNER.canEditStock())
        assertFalse(UserRole.CASHIER.canEditStock())
        assertTrue(UserRole.CASHIER.canBill())
        assertFalse(UserRole.VIEWER.canBill())
    }

    @Test
    fun dailyClosing_expectedAndDifference_math() {
        val openingCash = 100000L // ₹1,000
        val cashSales = 250000L // ₹2,500
        val expenses = 30000L // ₹300
        val expectedCash = openingCash + cashSales - expenses // ₹3,200
        val countedCash = 315000L // ₹3,150
        val diff = countedCash - expectedCash // -₹50
        assertEquals(320000L, expectedCash)
        assertEquals(-5000L, diff)
    }

    @Test
    fun securityUtils_pinHashing_verifiesCorrectAndRejectsWrong() {
        val hash = com.omdkirana.app.core.common.SecurityUtils.hashPin("1234")
        assertTrue(com.omdkirana.app.core.common.SecurityUtils.verifyPin("1234", hash))
        assertFalse(com.omdkirana.app.core.common.SecurityUtils.verifyPin("9999", hash))
    }
}
