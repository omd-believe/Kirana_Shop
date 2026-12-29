package com.omdkirana.app.core.catalog

/**
 * Normalizes Hindi, Marathi, English, and mixed-language product names and aliases
 * for offline search and voice matching without altering original display names.
 */
object ProductTextNormalizer {

    private val devanagariPhraseReplacements = listOf(
        "पार्ले जी" to "parle g",
        "पारले जी" to "parle g",
        "तुअर दाल" to "toor dal",
        "तूर डाळ" to "toor dal",
        "चाय पत्ती" to "chai patti",
        "चहा पावडर" to "chaha powder"
    )

    private val tokenSynonyms = mapOf(
        // Hindi & Marathi common Kirana words -> normalized canonical Latin tokens
        "साखर" to "sakhar",
        "चीनी" to "chini",
        "शक्कर" to "shakkar",
        "दूध" to "dudh",
        "तेल" to "tel",
        "तांदूळ" to "tandul",
        "चावल" to "chawal",
        "गहू" to "gahu",
        "आटा" to "ata",
        "पीठ" to "pith",
        "दाल" to "dal",
        "डाळ" to "dal",
        "मैगी" to "maggi",
        "मॅगी" to "maggi",
        "नमक" to "namak",
        "मीठ" to "mith",
        "चाय" to "chai",
        "चहा" to "chaha",
        "साबुन" to "sabun",
        "साबण" to "saban",
        "बिस्कुट" to "biscuit",
        "बिस्कीट" to "biscuit",
        "पोहा" to "poha",
        "पोहे" to "poha",
        "बेसन" to "besan",
        "रवा" to "rava",
        "सूजी" to "suji",
        "हल्दी" to "haldi",
        "हळद" to "halad",
        "मिर्च" to "mirch",
        "मिरची" to "mirchi",
        "जीरा" to "jira",
        "जिरे" to "jire",
        "शेंगदाणे" to "shengdane",
        "मूंगफली" to "mungfali",
        "बटाटा" to "batata",
        "आलू" to "alu",
        "कांदा" to "kanda",
        "प्याज" to "pyaz",
        "पार्ले" to "parle",
        "पारले" to "parle",
        "जी" to "g",
        "अमूल" to "amul",
        "टाटा" to "tata",
        "पतंजलि" to "patanjali",
        "पतंजली" to "patanjali",
        "ओरियो" to "oreo",
        "सर्फ" to "surf",
        "एक्सेल" to "excel",
        "लक्स" to "lux",
        "वाला" to "wala",
        "छोटा" to "chota",
        "बड़ा" to "bada",
        "मोठा" to "motha",
        "लहान" to "lahan",
        // Common Hinglish / English phonetic spelling variants
        "doodh" to "dudh",
        "cheeni" to "chini",
        "shakkar" to "sakhar",
        "sakkar" to "sakhar",
        "sakar" to "sakhar",
        "sakhar" to "sakhar",
        "aata" to "ata",
        "atta" to "ata",
        "daal" to "dal",
        "tail" to "tel",
        "jeera" to "jira",
        "pohe" to "poha",
        "sooji" to "suji",
        "raava" to "rava",
        "aloo" to "alu",
        "meeth" to "mith",
        "paani" to "pani",
        "parleg" to "parle g",
        "parleji" to "parle g",
        "parliji" to "parle g",
        "parli" to "parle",
        "ji" to "g",
        "biscut" to "biscuit",
        "biskut" to "biscuit"
    )

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.trim().lowercase()
        for ((src, dst) in devanagariPhraseReplacements) {
            text = text.replace(src, dst)
        }
        // Replace punctuation/hyphens/slashes with spaces, keeping Unicode letters, combining marks (Devanagari matras), digits, and ₹
        text = text.replace(Regex("[^\\p{L}\\p{M}\\p{Nd}₹]+"), " ").trim()
        if (text.isEmpty()) return ""

        val tokens = text.split(Regex("\\s+")).mapNotNull { token ->
            val clean = token.trim()
            if (clean.isEmpty()) null
            else tokenSynonyms[clean] ?: normalizeLatinVowels(clean)
        }
        return tokens.joinToString(" ").trim()
    }

    private fun normalizeLatinVowels(token: String): String {
        // Only apply gentle vowel normalization to ASCII/Latin tokens so Devanagari stays intact
        if (token.any { it.code > 127 }) return token
        return token
            .replace("oo", "u")
            .replace("ee", "i")
            .replace("aa", "a")
    }
}
