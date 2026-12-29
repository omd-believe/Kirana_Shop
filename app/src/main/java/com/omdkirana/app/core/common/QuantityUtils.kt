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

    /**
     * Deterministic conversion between compatible Kirana units in milli-units.
     * Example: 500 gm -> 500L milli-kg (0.5 kg); 1.25 kg -> 1250000L milli-gm (1250 gm).
     * Returns null if units are incompatible (e.g., kg vs pcs).
     */
    fun convertToProductUnitMillis(
        quantityMillis: Long,
        fromUnit: String?,
        toUnit: String
    ): Long? {
        val src = normalizeUnit(fromUnit)
        val dst = normalizeUnit(toUnit)
        if (src.isEmpty() || src == dst) return quantityMillis

        return when {
            src == ProductUnits.GM && dst == ProductUnits.KG ->
                BigDecimal(quantityMillis).divide(BigDecimal(1000), 0, RoundingMode.HALF_UP).longValueExact()
            src == ProductUnits.KG && dst == ProductUnits.GM ->
                BigDecimal(quantityMillis).multiply(BigDecimal(1000)).longValueExact()
            src == ProductUnits.ML && dst == ProductUnits.LTR ->
                BigDecimal(quantityMillis).divide(BigDecimal(1000), 0, RoundingMode.HALF_UP).longValueExact()
            src == ProductUnits.LTR && dst == ProductUnits.ML ->
                BigDecimal(quantityMillis).multiply(BigDecimal(1000)).longValueExact()
            src == ProductUnits.DOZEN && dst == ProductUnits.PCS ->
                BigDecimal(quantityMillis).multiply(BigDecimal(12)).longValueExact()
            src == ProductUnits.PCS && dst == ProductUnits.DOZEN ->
                BigDecimal(quantityMillis).divide(BigDecimal(12), 0, RoundingMode.HALF_UP).longValueExact()
            else -> null
        }
    }

    fun normalizeUnit(raw: String?): String {
        return when (raw?.trim()?.lowercase().orEmpty()) {
            "", "unit" -> ""
            "kg", "kilo", "kilogram", "kilograms", "किलो" -> ProductUnits.KG
            "g", "gm", "gms", "gram", "grams", "ग्राम", "ग्रॅम" -> ProductUnits.GM
            "l", "lt", "ltr", "litre", "litres", "liter", "liters", "लिटर", "लीटर" -> ProductUnits.LTR
            "ml", "millilitre", "milliliter", "मिली" -> ProductUnits.ML
            "pc", "pcs", "piece", "pieces", "nag", "नग", "पीस" -> ProductUnits.PCS
            "pkt", "pkts", "packet", "packets", "pack", "pudi", "पुडी", "पैकेट", "पॅकेट" -> ProductUnits.PKT
            "btl", "bottle", "bottles", "बॉटल", "बोतल" -> ProductUnits.BOTTLE
            "box", "boxes", "बॉक्स" -> ProductUnits.BOX
            "doz", "dozen", "दर्जन", "डझन" -> ProductUnits.DOZEN
            else -> raw?.trim()?.lowercase().orEmpty()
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
    const val BOTTLE = "btl"
    const val BOX = "box"
    const val DOZEN = "doz"

    val defaultUnits = listOf(PCS, PKT, KG, GM, LTR, ML, BOTTLE, BOX, DOZEN)

    fun isFractionalUnit(unit: String): Boolean {
        return unit == KG || unit == LTR || unit == GM || unit == ML
    }
}
