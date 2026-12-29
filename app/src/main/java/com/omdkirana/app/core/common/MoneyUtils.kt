package com.omdkirana.app.core.common

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Utility functions for exact integer-paise financial calculations.
 * ₹1.00 = 100 paise. Never uses floating-point arithmetic for money.
 */
object MoneyUtils {

    private val indianLocale = Locale("en", "IN")

    fun formatPaise(paise: Long, includeSymbol: Boolean = true): String {
        val absPaise = kotlin.math.abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100
        val numberFormat = NumberFormat.getNumberInstance(indianLocale)
        val formattedRupees = numberFormat.format(rupees)
        val sign = if (paise < 0) "-" else ""
        val prefix = if (includeSymbol) "₹" else ""
        return if (remPaise == 0L) {
            "$sign$prefix$formattedRupees"
        } else {
            val paiseStr = remPaise.toString().padStart(2, '0')
            "$sign$prefix$formattedRupees.$paiseStr"
        }
    }

    fun formatPaiseExact(paise: Long, includeSymbol: Boolean = true): String {
        val absPaise = kotlin.math.abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100
        val numberFormat = NumberFormat.getNumberInstance(indianLocale)
        val formattedRupees = numberFormat.format(rupees)
        val sign = if (paise < 0) "-" else ""
        val prefix = if (includeSymbol) "₹" else ""
        val paiseStr = remPaise.toString().padStart(2, '0')
        return "$sign$prefix$formattedRupees.$paiseStr"
    }

    /**
     * Parses a user-entered rupee string (e.g., "125.50" or "125") into exact paise.
     * Returns null if invalid.
     */
    fun parseRupeesToPaise(input: String): Long? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            bd.multiply(BigDecimal(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun paiseToInputString(paise: Long): String {
        val rupees = paise / 100
        val rem = kotlin.math.abs(paise % 100)
        return if (rem == 0L) {
            rupees.toString()
        } else {
            "$rupees.${rem.toString().padStart(2, '0').trimEnd('0')}"
        }
    }

    /**
     * Computes line total in paise from milli-quantity and unit price in paise.
     * Example: 1250 milli-kg (1.25 kg) * 8000 paise/kg (₹80) = 10000 paise (₹100).
     */
    fun computeLineTotalPaise(quantityMillis: Long, unitPricePaise: Long): Long {
        val qty = BigDecimal(quantityMillis)
        val price = BigDecimal(unitPricePaise)
        return qty.multiply(price)
            .divide(BigDecimal(1000), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }
}
