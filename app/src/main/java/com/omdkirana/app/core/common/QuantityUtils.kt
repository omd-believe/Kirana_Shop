package com.omdkirana.app.core.common

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Exact milli-unit quantity representation (1.000 unit = 1000L).
 * Supports pieces (1000L) as well as fractional loose weights/volumes like 0.5 kg (500L), 1.25 kg (1250L).
 */
object QuantityUtils {

    const val ONE_UNIT_MILLIS: Long = 1000L

    fun formatQuantity(quantityMillis: Long, unit: String = ""): String {
        val sign = if (quantityMillis < 0) "-" else ""
        val absMillis = kotlin.math.abs(quantityMillis)
        val whole = absMillis / 1000L
        val frac = absMillis % 1000L
        val numStr = if (frac == 0L) {
            "$sign$whole"
        } else {
            val fracStr = frac.toString().padStart(3, '0').trimEnd('0')
            "$sign$whole.$fracStr"
        }
        return if (unit.isBlank()) numStr else "$numStr $unit"
    }

    fun parseQuantityToMillis(input: String): Long? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned)
            bd.multiply(BigDecimal(1000))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    fun millisToInputString(quantityMillis: Long): String {
        val whole = quantityMillis / 1000L
        val frac = kotlin.math.abs(quantityMillis % 1000L)
        return if (frac == 0L) {
            whole.toString()
        } else {
            "$whole.${frac.toString().padStart(3, '0').trimEnd('0')}"
        }
    }
}

object ProductUnits {
    const val PCS = "pcs"
    const val PKT = "pkt"
    const val KG = "kg"
    const val GM = "gm"
    const val LTR = "ltr"
    const val ML = "ml"
    const val BOX = "box"
    const val DOZEN = "doz"

    val defaultUnits = listOf(PCS, PKT, KG, GM, LTR, ML, BOX, DOZEN)

    fun isFractionalUnit(unit: String): Boolean {
        return unit == KG || unit == LTR || unit == GM || unit == ML
    }
}
