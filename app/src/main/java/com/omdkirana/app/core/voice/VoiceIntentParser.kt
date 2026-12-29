package com.omdkirana.app.core.voice

import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import java.math.BigDecimal
import java.math.RoundingMode

enum class SpokenPriceMode {
    NONE,
    PER_UNIT,
    TOTAL,
    AMBIGUOUS
}

sealed class VoiceIntent {
    data class AddItem(
        val productQuery: String,
        val quantityMillis: Long = QuantityUtils.ONE_UNIT_MILLIS,
        val unit: String? = null,
        val spokenPricePaise: Long? = null,
        val spokenPriceMode: SpokenPriceMode = SpokenPriceMode.NONE
    ) : VoiceIntent()

    data class RemoveItem(val productQuery: String) : VoiceIntent()

    data class UpdateQuantity(
        val productQuery: String,
        val quantityMillis: Long,
        val unit: String? = null
    ) : VoiceIntent()

    data class UpdatePrice(
        val productQuery: String,
        val pricePaise: Long,
        val priceMode: SpokenPriceMode
    ) : VoiceIntent()

    data class SelectCustomer(val customerQuery: String) : VoiceIntent()
    data class SelectPayment(val method: String) : VoiceIntent()
    data class ApplyDiscount(val amountPaise: Long? = null, val percent: Int? = null) : VoiceIntent()
    object RepeatLast : VoiceIntent()
    object UndoLast : VoiceIntent()
    object HoldBill : VoiceIntent()
    object ResumeBill : VoiceIntent()
    data class Unknown(val rawClause: String) : VoiceIntent()
}

/**
 * Prevents duplicate processing when Android SpeechRecognizer emits repeated partial/final callbacks.
 */
class VoiceTranscriptGate(private val debounceWindowMs: Long = 1500L) {
    private var lastNormalized: String = ""
    private var lastTimestampMs: Long = 0L

    @Synchronized
    fun shouldProcess(transcript: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val norm = transcript.trim().lowercase()
        if (norm.isEmpty()) return false
        if (norm == lastNormalized && (nowMs - lastTimestampMs) < debounceWindowMs) {
            return false
        }
        lastNormalized = norm
        lastTimestampMs = nowMs
        return true
    }

    @Synchronized
    fun reset() {
        lastNormalized = ""
        lastTimestampMs = 0L
    }
}

/**
 * Deterministic multilingual voice intent parser for Hindi, Marathi, English, and mixed speech.
 * Supports both delimited and unpunctuated multi-item utterances, as well as both
 * [QTY] [UNIT?] [PRODUCT] and [PRODUCT] [QTY] [UNIT?] word orders.
 * Never invents prices, products, or commits sales.
 */
object VoiceIntentParser {

    private val clauseSplitRegex = Regex(
        "\\s*(?:;|\\band\\b|\\baur\\b|\\bani\\b|\\bthen\\b|\\bnantar\\b|आणि|और|नंतर|,(?!\\s*(?:₹|rs\\b|rupaye\\b|\\d+(?:\\.\\d+)?\\s*(?:rupaye|rupees|rs|₹))))\\s*",
        RegexOption.IGNORE_CASE
    )

    private val numberWordsMillis = mapOf(
        "ek" to 1000L, "एक" to 1000L, "one" to 1000L, "a" to 1000L, "won" to 1000L, "van" to 1000L, "वन" to 1000L,
        "do" to 2000L, "don" to 2000L, "dono" to 2000L, "दो" to 2000L, "दोनों" to 2000L, "दोन" to 2000L, "two" to 2000L,
        "tune" to 2000L, "too" to 2000L, "tu" to 2000L,
        "डॉन'टी" to 2000L, "डॉन" to 2000L, "डोण" to 2000L,
        "teen" to 3000L, "tin" to 3000L, "तीन" to 3000L, "three" to 3000L, "tree" to 3000L, "ट्री" to 3000L,
        "char" to 4000L, "chaar" to 4000L, "चार" to 4000L, "four" to 4000L, "फोर" to 4000L,
        "paach" to 5000L, "paanch" to 5000L, "pach" to 5000L, "पाच" to 5000L, "पाँच" to 5000L, "five" to 5000L,
        "chhah" to 6000L, "saha" to 6000L, "सहा" to 6000L, "छह" to 6000L, "six" to 6000L,
        "saat" to 7000L, "sat" to 7000L, "सात" to 7000L, "seven" to 7000L,
        "aath" to 8000L, "ath" to 8000L, "आठ" to 8000L, "eight" to 8000L,
        "nau" to 9000L, "नऊ" to 9000L, "नौ" to 9000L, "nine" to 9000L,
        "das" to 10000L, "daha" to 10000L, "दस" to 10000L, "दहा" to 10000L, "ten" to 10000L,
        "pandrah" to 15000L, "pandhra" to 15000L, "पंधरा" to 15000L, "पंद्रह" to 15000L, "fifteen" to 15000L,
        "bees" to 20000L, "vis" to 20000L, "वीस" to 20000L, "बीस" to 20000L, "twenty" to 20000L,
        "pachas" to 50000L, "pannas" to 50000L, "पन्नास" to 50000L, "पचास" to 50000L, "fifty" to 50000L,
        "sau" to 100000L, "शंभर" to 100000L, "सौ" to 100000L, "hundred" to 100000L
    )

    private val fractionWordsMillis = mapOf(
        "aadha" to 500L, "adha" to 500L, "ardha" to 500L, "आधा" to 500L, "अर्धा" to 500L, "half" to 500L,
        "pav" to 250L, "paav" to 250L, "पाव" to 250L, "quarter" to 250L,
        "pauna" to 750L, "paun" to 750L, "पाऊण" to 750L, "पौन" to 750L,
        "dedh" to 1500L, "deed" to 1500L, "दीड" to 1500L, "डेढ़" to 1500L,
        "sava" to 1250L, "savva" to 1250L, "सव्वा" to 1250L, "सवा" to 1250L,
        "dhai" to 2500L, "adich" to 2500L, "अडीच" to 2500L, "ढाई" to 2500L
    )

    private val fillerWords = setOf(
        "add", "karo", "kar", "de", "do", "dena", "dya", "dyacha", "dyaycha", "mala",
        "taka", "tak", "ankhi", "aankhi", "wala", "ke", "ka", "ki", "to", "from", "bill",
        "मला", "द्या", "दे", "दो", "करो", "आणखी", "टाका", "जोड़ो", "जोडा", "और", "के", "का", "की", "वाला"
    )

    private val trailingCategoryFillers = setOf("biscuit", "biskut", "biscut", "बिस्कुट", "बिस्कीट")

    private val updateMarkers = listOf("kar do", "karo", "kara", "change", "set", "कर दो", "करा", "करो")
    private val currencyTokens = setOf(
        "rupaye", "rupayat", "rupayala", "rupees", "rupee", "rs", "inr",
        "रुपये", "रुपए", "रुपयात", "रुपयाला", "₹"
    )

    fun parse(transcript: String): List<VoiceIntent> {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return emptyList()

        val chunks = cleaned.split(clauseSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<VoiceIntent>()
        for (chunk in chunks) {
            result.addAll(parseChunk(chunk))
        }
        return result
    }

    private fun parseChunk(chunk: String): List<VoiceIntent> {
        val lower = chunk.trim().lowercase().replace("’", "'").replace("-", " ").replace(",", " ")
        val tokens = lower.replace(Regex("[.?!]+$"), "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return listOf(VoiceIntent.Unknown(chunk))

        // Commands must match whole words: "coffee" is not "off", "karachi" is not "kara".
        val padded = " " + tokens.joinToString(" ") + " "
        fun said(phrase: String) = padded.contains(" $phrase ")

        // Session-level commands
        if (said("undo") || said("galat hai") || said("चूक झाली") || said("गलत है")) {
            return listOf(VoiceIntent.UndoLast)
        }
        if (said("hold") || said("होल्ड")) {
            return listOf(VoiceIntent.HoldBill)
        }
        if (said("resume") || said("पुन्हा सुरू") || said("wapas lao")) {
            return listOf(VoiceIntent.ResumeBill)
        }
        if (tokens.size <= 3 && (lower.contains("repeat") || lower == "ek aur" || lower == "same")) {
            return listOf(VoiceIntent.RepeatLast)
        }
        if (said("upi")) return listOf(VoiceIntent.SelectPayment("UPI"))
        if (lower.contains("cash payment") || lower == "cash") return listOf(VoiceIntent.SelectPayment("CASH"))
        if (lower.contains("khata payment") || lower == "credit" || lower == "udhari") return listOf(VoiceIntent.SelectPayment("CREDIT"))

        if (tokens.firstOrNull() == "customer" && tokens.size >= 2) {
            return listOf(VoiceIntent.SelectCustomer(tokens.drop(1).joinToString(" ")))
        }
        if (lower.contains("ke naam") || lower.contains("khata") || lower.contains("उधारीवर")) {
            val custTokens = tokens.filterNot {
                it in setOf("customer", "ke", "naam", "pe", "par", "khata", "mein", "likho", "उधारीवर", "टाका", "खाते", "में")
            }
            if (custTokens.isNotEmpty()) return listOf(VoiceIntent.SelectCustomer(custTokens.joinToString(" ")))
        }

        if (said("discount") || said("off") || said("छूट")) {
            val pctMatch = Regex("(\\d+)\\s*%").find(lower)
            if (pctMatch != null) {
                return listOf(VoiceIntent.ApplyDiscount(percent = pctMatch.groupValues[1].toIntOrNull()))
            }
            val amtToken = tokens.firstNotNullOfOrNull { parseAnyNumberMillis(it) }
            if (amtToken != null) {
                return listOf(VoiceIntent.ApplyDiscount(amountPaise = amtToken / 10L))
            }
        }

        // If the chunk has explicit remove/update/price markers, parse as a single command clause
        val isRemove = tokens.any { it in setOf("hatao", "hatav", "nikalo", "kadha", "remove", "delete", "हटाओ", "निकालो", "काढा") }
        val isExplicitAdd = tokens.any { it in setOf("add", "taka", "ankhi", "aankhi", "टाका", "आणखी", "जोड़ो", "जोडा") }
        val isUpdate = !isRemove && !isExplicitAdd && updateMarkers.any { said(it) }
        val hasCurrency = tokens.any { it in currencyTokens || it.startsWith("₹") } ||
            Regex("\\bfor\\s+\\d+|\\d+\\s+la\\b").containsMatchIn(lower)

        if (isRemove || isUpdate || hasCurrency) {
            return listOf(parseSingleCommandClause(lower, tokens, isRemove, isUpdate, hasCurrency, chunk))
        }

        // Otherwise, run the multi-item state-machine token scanner (handles unpunctuated lists & both word orders)
        return scanMultiItemTokens(tokens, chunk)
    }

    private fun scanMultiItemTokens(tokens: List<String>, rawChunk: String): List<VoiceIntent> {
        data class ItemDraft(
            val productTokens: MutableList<String> = mutableListOf(),
            var qtyMillis: Long? = null,
            var unit: String? = null,
            var inferredWeightUnitFromFraction: Boolean = false,
            var qtyAppearedBeforeProduct: Boolean = false
        )

        val drafts = mutableListOf<ItemDraft>()
        var current = ItemDraft()

        fun flushCurrent() {
            if (current.productTokens.isNotEmpty()) {
                drafts.add(current)
            }
            current = ItemDraft()
        }

        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val nextTok = tokens.getOrNull(i + 1)
            val prevTok = tokens.getOrNull(i - 1)

            // Handle compound "ek pav" / "एक पाव" -> 0.25, "dhai sau" -> 250
            if ((tok == "ek" || tok == "एक" || tok == "one") && nextTok != null && fractionWordsMillis.containsKey(nextTok)) {
                if (current.productTokens.isNotEmpty() && current.qtyMillis != null) {
                    flushCurrent()
                }
                if (current.productTokens.isEmpty()) current.qtyAppearedBeforeProduct = true
                current.qtyMillis = fractionWordsMillis[nextTok]
                current.inferredWeightUnitFromFraction = true
                i += 2
                continue
            }
            if ((tok == "dhai" || tok == "ढाई") && (nextTok == "sau" || nextTok == "सौ")) {
                if (current.productTokens.isNotEmpty() && current.qtyMillis != null) {
                    flushCurrent()
                }
                if (current.productTokens.isEmpty()) current.qtyAppearedBeforeProduct = true
                current.qtyMillis = 250000L
                i += 2
                continue
            }

            // "de do" / "kar do" = "give / do it", not the number 2
            if ((tok == "do" || tok == "दो") && prevTok in setOf("de", "दे", "kar", "कर")) {
                i++
                continue
            }

            val qtyVal = parseAnyNumberMillis(tok)
            if (qtyVal != null) {
                // If qty appeared BEFORE product (e.g. "ek parle g 10") and a bare DIGIT follows with no unit,
                // treat it as a pack-size suffix of the product name (never swallow word numbers like "एक"/"do").
                val isDigitPackSize = tok.all { it.isDigit() }
                val nextIsUnit = nextTok != null && isKnownUnitToken(nextTok)
                if (isDigitPackSize && current.productTokens.isNotEmpty() && current.qtyMillis != null && current.qtyAppearedBeforeProduct && !nextIsUnit) {
                    current.productTokens.add(tok)
                    i++
                    continue
                }
                if (current.productTokens.isNotEmpty() && current.qtyMillis != null) {
                    flushCurrent()
                }
                if (current.qtyMillis == null) {
                    if (current.productTokens.isEmpty()) current.qtyAppearedBeforeProduct = true
                    current.qtyMillis = qtyVal
                    if (fractionWordsMillis.containsKey(tok)) {
                        current.inferredWeightUnitFromFraction = true
                    }
                    i++
                    continue
                }
            }

            val unitNorm = QuantityUtils.normalizeUnit(tok)
            val prevWasNumber = prevTok != null && parseAnyNumberMillis(prevTok) != null
            val isSingleLetter = tok.length == 1
            if (unitNorm.isNotEmpty() && tok != "a" && isKnownUnitToken(tok) &&
                (!isSingleLetter || prevWasNumber || current.productTokens.isEmpty())
            ) {
                if (current.unit == null) {
                    current.unit = unitNorm
                }
                i++
                continue
            }

            if (tok in fillerWords) {
                i++
                continue
            }

            // Trailing category word after product + qty (e.g. "Parle-G two biscuit")
            if (tok in trailingCategoryFillers && current.productTokens.isNotEmpty() && current.qtyMillis != null) {
                i++
                continue
            }

            // New product word after [PRODUCT] [QTY] (Product-First order) -> closes previous item and starts next item!
            if (current.productTokens.isNotEmpty() && current.qtyMillis != null && !current.qtyAppearedBeforeProduct) {
                flushCurrent()
            }

            current.productTokens.add(tok)
            i++
        }
        flushCurrent()

        if (drafts.isEmpty()) return listOf(VoiceIntent.Unknown(rawChunk))

        return drafts.map { d ->
            val inferredUnit = d.unit ?: if (d.inferredWeightUnitFromFraction) ProductUnits.KG else null
            VoiceIntent.AddItem(
                productQuery = d.productTokens.joinToString(" ").trim(),
                quantityMillis = d.qtyMillis ?: QuantityUtils.ONE_UNIT_MILLIS,
                unit = inferredUnit
            )
        }
    }

    private fun parseSingleCommandClause(
        lower: String,
        tokens: List<String>,
        isRemove: Boolean,
        isUpdate: Boolean,
        hasCurrency: Boolean,
        rawClause: String
    ): VoiceIntent {
        val hasPerUnitMarker = tokens.any { it in setOf("each", "per", "prati", "प्रति", "rupayala", "रुपयाला", "wala", "वाला") } ||
            Regex("(?:rupaye|rupayala|rs|₹)\\s*(?:kilo|kg|litre|ltr|piece|pc|packet|pkt)").containsMatchIn(lower)
        val hasTotalMarker = tokens.any { it in setOf("total", "kul", "कुल", "एकूण", "rupayat", "रुपयात", "la", "for") }

        var extractedQtyMillis: Long? = null
        var extractedUnit: String? = null
        var extractedPricePaise: Long? = null
        val productTokens = mutableListOf<String>()

        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val nextTok = tokens.getOrNull(i + 1)
            val prevTok = tokens.getOrNull(i - 1)

            if (tok.startsWith("₹") && tok.length > 1) {
                val pMillis = parseNumericTokenMillis(tok.removePrefix("₹"))
                if (pMillis != null) {
                    extractedPricePaise = pMillis / 10L
                    i++
                    continue
                }
            }

            if ((tok == "dhai" || tok == "ढाई") && (nextTok == "sau" || nextTok == "सौ")) {
                extractedQtyMillis = 250000L
                i += 2
                continue
            }

            val numericMillis = parseAnyNumberMillis(tok)
            if (numericMillis != null) {
                val isPriceContext = nextTok in currencyTokens ||
                    nextTok == "la" ||
                    prevTok == "for" ||
                    (extractedQtyMillis != null && hasCurrency && extractedPricePaise == null)
                if (isPriceContext) {
                    extractedPricePaise = numericMillis / 10L
                    i++
                    continue
                }
                if (extractedQtyMillis == null) {
                    extractedQtyMillis = numericMillis
                    i++
                    continue
                }
            }

            if (tok in currencyTokens) {
                i++
                continue
            }

            val unit = QuantityUtils.normalizeUnit(tok)
            val prevWasNumber = prevTok != null && parseAnyNumberMillis(prevTok) != null
            val isSingleLetter = tok.length == 1
            if (unit.isNotEmpty() && tok != "a" && isKnownUnitToken(tok) &&
                (!isSingleLetter || prevWasNumber || productTokens.isEmpty())
            ) {
                if (extractedUnit == null) extractedUnit = unit
                i++
                continue
            }

            if (tok in setOf("hatao", "hatav", "nikalo", "kadha", "remove", "delete", "हटाओ", "निकालो", "काढा", "kar", "kara", "change", "each", "per", "prati", "प्रति", "total", "kul", "कुल", "for", "la") ||
                tok in fillerWords
            ) {
                i++
                continue
            }

            productTokens.add(tok)
            i++
        }

        val productQuery = productTokens.joinToString(" ").trim()
        if (productQuery.isEmpty()) return VoiceIntent.Unknown(rawClause)

        val priceMode = when {
            extractedPricePaise == null -> SpokenPriceMode.NONE
            hasPerUnitMarker -> SpokenPriceMode.PER_UNIT
            hasTotalMarker -> SpokenPriceMode.TOTAL
            else -> SpokenPriceMode.AMBIGUOUS
        }

        if (extractedPricePaise != null && extractedQtyMillis == null && !isRemove && (isUpdate || extractedUnit != null)) {
            return VoiceIntent.UpdatePrice(
                productQuery = productQuery,
                pricePaise = extractedPricePaise,
                priceMode = if (priceMode == SpokenPriceMode.AMBIGUOUS && extractedUnit != null) SpokenPriceMode.PER_UNIT else priceMode
            )
        }

        return when {
            isRemove -> VoiceIntent.RemoveItem(productQuery)
            isUpdate && extractedQtyMillis != null ->
                VoiceIntent.UpdateQuantity(productQuery, extractedQtyMillis, extractedUnit)
            else -> VoiceIntent.AddItem(
                productQuery = productQuery,
                quantityMillis = extractedQtyMillis ?: QuantityUtils.ONE_UNIT_MILLIS,
                unit = extractedUnit,
                spokenPricePaise = extractedPricePaise,
                spokenPriceMode = priceMode
            )
        }
    }

    private fun parseAnyNumberMillis(token: String): Long? {
        return parseNumericTokenMillis(token) ?: numberWordsMillis[token] ?: fractionWordsMillis[token]
    }

    private fun parseNumericTokenMillis(token: String): Long? {
        if (!token.matches(Regex("^\\d+(?:\\.\\d+)?$"))) return null
        return try {
            BigDecimal(token)
                .multiply(BigDecimal(1000))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: Exception) {
            null
        }
    }

    private fun isKnownUnitToken(tok: String): Boolean {
        return tok in setOf(
            "kg", "kilo", "kilogram", "kilograms", "किलो",
            "g", "gm", "gms", "gram", "grams", "ग्राम", "ग्रॅम",
            "l", "lt", "ltr", "litre", "litres", "liter", "liters", "लिटर", "लीटर",
            "ml", "millilitre", "milliliter", "मिली",
            "pc", "pcs", "piece", "pieces", "nag", "नग", "पीस",
            "pkt", "pkts", "packet", "packets", "pack", "pudi", "पुडी", "पैकेट", "पॅकेट",
            "btl", "bottle", "bottles", "बॉटल", "बोतल",
            "box", "boxes", "बॉक्स",
            "doz", "dozen", "दर्जन", "डझन"
        )
    }
}
