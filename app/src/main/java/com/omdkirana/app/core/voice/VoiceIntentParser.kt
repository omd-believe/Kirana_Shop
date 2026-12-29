package com.omdkirana.app.core.voice

import com.omdkirana.app.core.common.QuantityUtils
import java.math.BigDecimal
import java.math.RoundingMode

sealed class VoiceIntent {
    data class AddItem(
        val productQuery: String,
        val quantityMillis: Long = QuantityUtils.ONE_UNIT_MILLIS,
        val unit: String? = null
    ) : VoiceIntent()

    data class RemoveItem(val productQuery: String) : VoiceIntent()

    data class UpdateQuantity(
        val productQuery: String,
        val quantityMillis: Long,
        val unit: String? = null
    ) : VoiceIntent()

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
 * Never invents prices, products, or commits sales.
 */
object VoiceIntentParser {

    private val clauseSplitRegex = Regex("\\s*(?:,|\\band\\b|\\baur\\b|\\bani\\b|आणि|और)\\s*", RegexOption.IGNORE_CASE)

    private val numberWordsMillis = mapOf(
        "ek" to 1000L, "एक" to 1000L, "one" to 1000L, "a" to 1000L,
        "do" to 2000L, "don" to 2000L, "दो" to 2000L, "दोन" to 2000L, "two" to 2000L,
        "teen" to 3000L, "tin" to 3000L, "तीन" to 3000L, "three" to 3000L,
        "char" to 4000L, "चार" to 4000L, "four" to 4000L,
        "paach" to 5000L, "pach" to 5000L, "पाच" to 5000L, "पाँच" to 5000L, "five" to 5000L,
        "chhah" to 6000L, "saha" to 6000L, "सहा" to 6000L, "छह" to 6000L, "six" to 6000L,
        "saat" to 7000L, "sat" to 7000L, "सात" to 7000L, "seven" to 7000L,
        "aath" to 8000L, "ath" to 8000L, "आठ" to 8000L, "eight" to 8000L,
        "nau" to 9000L, "नऊ" to 9000L, "नौ" to 9000L, "nine" to 9000L,
        "das" to 10000L, "daha" to 10000L, "दस" to 10000L, "दहा" to 10000L, "ten" to 10000L,
        "sau" to 100000L, "शंभर" to 100000L, "सौ" to 100000L, "hundred" to 100000L,
        // Kirana fractional idioms
        "aadha" to 500L, "adha" to 500L, "ardha" to 500L, "आधा" to 500L, "अर्धा" to 500L, "half" to 500L,
        "pav" to 250L, "पाव" to 250L, "quarter" to 250L,
        "pauna" to 750L, "paun" to 750L, "पाऊण" to 750L, "पौन" to 750L,
        "dedh" to 1500L, "deed" to 1500L, "दीड" to 1500L, "डेढ़" to 1500L,
        "sava" to 1250L, "savva" to 1250L, "सव्वा" to 1250L, "सवा" to 1250L,
        "dhai" to 2500L, "adich" to 2500L, "अडीच" to 2500L, "ढाई" to 2500L
    )

    private val removeKeywords = setOf(
        "hatao", "hatav", "nikalo", "kadha", "kadun", "remove", "delete", "cancel",
        "हटाओ", "निकालो", "काढा", "काढून", "टाका" // note: टाका is add in Marathi; handled below
    ).minus("टाका")

    private val addFillerWords = setOf(
        "add", "karo", "de", "do", "dena", "dya", "taka", "tak", "ankhi", "aankhi",
        "और", "आणखी", "टाका", "द्या", "दे", "दो", "करो", "जोड़ो", "जोडा", "wala", "वाला"
    )

    private val updateMarkers = listOf("kar do", "karo", "kara", "change", "set", "कर दो", "करा", "करो")

    fun parse(transcript: String): List<VoiceIntent> {
        val cleaned = transcript.trim()
        if (cleaned.isEmpty()) return emptyList()

        val clauses = cleaned.split(clauseSplitRegex).map { it.trim() }.filter { it.isNotEmpty() }
        return clauses.map { parseClause(it) }
    }

    private fun parseClause(clause: String): VoiceIntent {
        val lower = clause.trim().lowercase()
        val tokens = lower.replace(Regex("[.?!]+$"), "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return VoiceIntent.Unknown(clause)

        val isRemove = tokens.any { it in setOf("hatao", "hatav", "nikalo", "kadha", "remove", "delete", "हटाओ", "निकालो", "काढा") }
        val isExplicitAdd = tokens.any { it in setOf("add", "taka", "ankhi", "aankhi", "टाका", "आणखी", "जोड़ो", "जोडा") }
        val isUpdate = !isRemove && !isExplicitAdd && updateMarkers.any { lower.contains(it) }

        // Extract quantity & unit tokens, leaving product query tokens
        var extractedQtyMillis: Long? = null
        var extractedUnit: String? = null
        val productTokens = mutableListOf<String>()

        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val nextTok = tokens.getOrNull(i + 1)

            // Handle compound "dhai sau" = 250, "ek sau" = 100
            if ((tok == "dhai" || tok == "ढाई") && (nextTok == "sau" || nextTok == "सौ")) {
                extractedQtyMillis = 250000L
                i += 2
                continue
            }

            val numericMillis = parseNumericTokenMillis(tok)
            if (numericMillis != null && extractedQtyMillis == null) {
                extractedQtyMillis = numericMillis
                i++
                continue
            }

            val wordMillis = numberWordsMillis[tok]
            if (wordMillis != null && extractedQtyMillis == null) {
                extractedQtyMillis = wordMillis
                i++
                continue
            }

            val unit = QuantityUtils.normalizeUnit(tok)
            if (unit.isNotEmpty() && tok != "a" && extractedUnit == null && isKnownUnitToken(tok)) {
                extractedUnit = unit
                i++
                continue
            }

            if (tok in setOf("hatao", "hatav", "nikalo", "kadha", "remove", "delete", "हटाओ", "निकालो", "काढा", "kar", "kara", "change", "to", "from", "bill", "के", "में", "से") ||
                tok in addFillerWords
            ) {
                i++
                continue
            }

            productTokens.add(tok)
            i++
        }

        val productQuery = productTokens.joinToString(" ").trim()
        if (productQuery.isEmpty()) return VoiceIntent.Unknown(clause)

        return when {
            isRemove -> VoiceIntent.RemoveItem(productQuery)
            isUpdate && extractedQtyMillis != null ->
                VoiceIntent.UpdateQuantity(productQuery, extractedQtyMillis, extractedUnit)
            else -> VoiceIntent.AddItem(
                productQuery = productQuery,
                quantityMillis = extractedQtyMillis ?: QuantityUtils.ONE_UNIT_MILLIS,
                unit = extractedUnit
            )
        }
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
