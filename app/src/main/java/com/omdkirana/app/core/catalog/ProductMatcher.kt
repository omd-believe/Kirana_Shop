package com.omdkirana.app.core.catalog

import com.omdkirana.app.core.database.entity.MasterCatalogEntity
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity
import kotlin.math.max
import kotlin.math.min

sealed class ProductMatchResult {
    data class ExactSingle(
        val product: ProductEntity,
        val score: Double,
        val matchedBy: String
    ) : ProductMatchResult()

    data class AmbiguousVariants(
        val query: String,
        val candidates: List<ProductEntity>,
        val reason: String
    ) : ProductMatchResult()

    data class NotFound(val query: String) : ProductMatchResult()
}

sealed class MasterCatalogMatchResult {
    data class ExactSingle(
        val item: MasterCatalogEntity,
        val score: Double,
        val matchedBy: String
    ) : MasterCatalogMatchResult()

    data class AmbiguousVariants(
        val query: String,
        val candidates: List<MasterCatalogEntity>
    ) : MasterCatalogMatchResult()

    data class NotFound(val query: String) : MasterCatalogMatchResult()
}

/**
 * Reusable offline product matcher shared by manual billing search and voice billing.
 * Ranking order:
 *   1. Confirmed VoiceCorrectionEntity learned phrase boost (shop-isolated)
 *   2. Exact ProductAliasEntity match
 *   3. Exact name / brand+family+name+variant match
 *   4. Token overlap + pure-Kotlin Jaro-Winkler / Levenshtein fuzzy similarity
 * Never silently selects a different pack size or variant when multiple variants match.
 */
object ProductMatcher {

    fun match(
        rawQuery: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity> = emptyList(),
        voiceCorrections: List<VoiceCorrectionEntity> = emptyList()
    ): ProductMatchResult {
        val cleanQuery = rawQuery.trim()
        val normalizedQuery = ProductTextNormalizer.normalize(cleanQuery)
        if (normalizedQuery.isEmpty()) return ProductMatchResult.NotFound(rawQuery)

        val activeProducts = products.filter { it.isActive }
        if (activeProducts.isEmpty()) return ProductMatchResult.NotFound(rawQuery)

        val productById = activeProducts.associateBy { it.id }

        // 1. Confirmed VoiceCorrectionEntity learned phrase boost
        val learnedMatch = voiceCorrections
            .filter { it.normalizedPhrase == normalizedQuery }
            .sortedByDescending { it.hitCount }
            .firstNotNullOfOrNull { productById[it.chosenProductId] }
        if (learnedMatch != null) {
            return ProductMatchResult.ExactSingle(learnedMatch, 1.0, "learned_correction")
        }

        // 2. Exact alias match (normalized)
        val exactAliasMatches = aliases
            .filter { it.normalizedAlias == normalizedQuery || ProductTextNormalizer.normalize(it.aliasText) == normalizedQuery }
            .mapNotNull { productById[it.productId] }
            .distinctBy { it.id }

        if (exactAliasMatches.size == 1) {
            return ProductMatchResult.ExactSingle(exactAliasMatches.first(), 0.99, "alias")
        }
        if (exactAliasMatches.size > 1) {
            return ProductMatchResult.AmbiguousVariants(
                query = cleanQuery,
                candidates = exactAliasMatches,
                reason = "Multiple variants match alias \"$cleanQuery\""
            )
        }

        // 2b. Brand-only query check (e.g. "पतंजलि", "अमूल", "पारले") -> always prompt picker
        val brandMatches = activeProducts.filter {
            it.brandName.isNotBlank() && ProductTextNormalizer.normalize(it.brandName) == normalizedQuery
        }
        if (brandMatches.size > 1) {
            return ProductMatchResult.AmbiguousVariants(
                query = cleanQuery,
                candidates = brandMatches.take(5),
                reason = "Which $cleanQuery item?"
            )
        }

        // 3. Score each active product across name, brand, family, variantLabel, aliases & fuzzy similarity
        val aliasesByProduct = aliases.groupBy { it.productId }
        val queryTokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }.toSet()

        data class Scored(val product: ProductEntity, val score: Double, val matchedBy: String)

        val scored = activeProducts.mapNotNull { product ->
            val normName = ProductTextNormalizer.normalize(product.name)
            val normFull = ProductTextNormalizer.normalize(
                listOf(product.brandName, product.familyName, product.name, product.variantLabel)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            )
            val normFamily = ProductTextNormalizer.normalize(product.familyName)
            val productAliases = aliasesByProduct[product.id].orEmpty()

            if (normName == normalizedQuery || normFull == normalizedQuery) {
                return@mapNotNull Scored(product, 0.97, "exact_name")
            }

            val qSkel = phoneticSkeleton(cleanQuery)
            if (qSkel.length >= 2) {
                val pSkel = phoneticSkeleton(product.name)
                val aliasSkelMatch = productAliases.any { phoneticSkeleton(it.aliasText) == qSkel }
                if (pSkel == qSkel || aliasSkelMatch) {
                    return@mapNotNull Scored(product, 0.91, "phonetic_skeleton")
                }
            }

            if (normFamily.isNotEmpty() && normFamily == normalizedQuery) {
                return@mapNotNull Scored(product, 0.88, "family")
            }

            val candidateTokens = buildSet {
                addAll(normFull.split(' ').filter { it.isNotEmpty() })
                productAliases.forEach { a ->
                    addAll(a.normalizedAlias.split(' ').filter { it.isNotEmpty() })
                }
            }

            // Token overlap (with per-token fuzzy tolerance for typos like "parli"->"parle", "sakkar"->"sakhar")
            var tokenScoreSum = 0.0
            for (qt in queryTokens) {
                var bestTok = 0.0
                for (ct in candidateTokens) {
                    val sim = when {
                        ct == qt -> 1.0
                        qt.length >= 3 && ct.startsWith(qt) -> 0.92
                        else -> fuzzySimilarity(qt, ct)
                    }
                    if (sim > bestTok) bestTok = sim
                }
                if (bestTok >= 0.78) {
                    tokenScoreSum += bestTok
                }
            }
            val tokenOverlapScore = (tokenScoreSum / queryTokens.size.toDouble()) * 0.84

            // Whole-phrase fuzzy similarity against name, full string, and aliases
            val bestPhraseFuzzy = maxOf(
                fuzzySimilarity(normalizedQuery, normName),
                fuzzySimilarity(normalizedQuery, normFull),
                productAliases.maxOfOrNull { fuzzySimilarity(normalizedQuery, it.normalizedAlias) } ?: 0.0
            ) * 0.86

            val containsBoost = if (normFull.contains(normalizedQuery) ||
                productAliases.any { it.normalizedAlias.contains(normalizedQuery) }
            ) 0.10 else 0.0

            val finalScore = (max(tokenOverlapScore, bestPhraseFuzzy) + containsBoost).coerceAtMost(0.95)
            val matchedBy = if (tokenOverlapScore >= bestPhraseFuzzy) "tokens" else "fuzzy"
            if (finalScore >= 0.60) Scored(product, finalScore, matchedBy) else null
        }.sortedByDescending { it.score }

        if (scored.isEmpty()) return ProductMatchResult.NotFound(cleanQuery)

        val top = scored.first()
        val closeMatches = scored.filter { top.score - it.score <= 0.10 }
        if (closeMatches.size > 1) {
            return ProductMatchResult.AmbiguousVariants(
                query = cleanQuery,
                candidates = closeMatches.map { it.product }.take(6),
                reason = "Multiple products/variants match \"$cleanQuery\""
            )
        }

        if (top.matchedBy == "family") {
            val familySiblings = activeProducts.filter {
                it.familyId.isNotBlank() && it.familyId == top.product.familyId
            }
            if (familySiblings.size > 1) {
                return ProductMatchResult.AmbiguousVariants(
                    query = cleanQuery,
                    candidates = familySiblings.take(6),
                    reason = "Choose pack size / variant for \"$cleanQuery\""
                )
            }
        }

        return ProductMatchResult.ExactSingle(top.product, top.score, top.matchedBy)
    }

    /**
     * Devanagari + Latin consonant phonetic skeleton converter.
     * Maps sound-alikes like maida/meda/mayda/मैदा/मेदा/मायदा -> "md"
     * and sakhar/sakkar/saakhar/साखर/सखर -> "skr".
     */
    fun phoneticSkeleton(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder()
        for (ch in raw.lowercase()) {
            val mapped = when (ch) {
                'क', 'ख' -> 'k'
                'ग', 'घ' -> 'g'
                'च', 'छ' -> 'c'
                'ज', 'झ' -> 'j'
                'ट', 'ठ', 'त', 'थ' -> 't'
                'ड', 'ढ', 'द', 'ध' -> 'd'
                'ण', 'न' -> 'n'
                'प' -> 'p'
                'फ' -> 'f'
                'ब', 'भ' -> 'b'
                'म' -> 'm'
                'य' -> null // glide often dropped between vowels ("mayda" vs "meda")
                'र' -> 'r'
                'ल', 'ळ' -> 'l'
                'व' -> 'v'
                'श', 'ष', 'स' -> 's'
                'ह' -> 'h'
                in 'a'..'z', in '0'..'9' -> ch
                else -> null
            }
            if (mapped != null) sb.append(mapped)
        }
        var s = sb.toString()
            .replace("ph", "f")
            .replace("sh", "s")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("bh", "b")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("ch", "c")
            .replace("w", "v")
            .replace("y", "")
            .replace(Regex("[aeiou]"), "")
        // Collapse repeated consecutive consonants (e.g. "sakkar" -> "skr")
        val collapsed = StringBuilder()
        for (c in s) {
            if (collapsed.isEmpty() || collapsed.last() != c) {
                collapsed.append(c)
            }
        }
        return collapsed.toString()
    }

    /**
     * Combined Jaro-Winkler and normalized Levenshtein similarity in [0.0, 1.0].
     */
    fun fuzzySimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val jw = jaroWinkler(a, b)
        val lev = normalizedLevenshtein(a, b)
        return (jw * 0.6 + lev * 0.4)
    }

    private fun normalizedLevenshtein(a: String, b: String): Double {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
    }

    private fun jaroWinkler(s1: String, s2: String): Double {
        val maxDist = max(0, max(s1.length, s2.length) / 2 - 1)
        val s1Matches = BooleanArray(s1.length)
        val s2Matches = BooleanArray(s2.length)
        var matches = 0
        for (i in s1.indices) {
            val start = max(0, i - maxDist)
            val end = min(i + maxDist + 1, s2.length)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0
        var transpositions = 0
        var k = 0
        for (i in s1.indices) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }
        val m = matches.toDouble()
        val jaro = ((m / s1.length) + (m / s2.length) + ((m - transpositions / 2.0) / m)) / 3.0
        var prefix = 0
        for (i in 0 until min(4, min(s1.length, s2.length))) {
            if (s1[i] == s2[i]) prefix++ else break
        }
        return jaro + prefix * 0.1 * (1.0 - jaro)
    }

    /**
     * Ranks products for manual search UI using normalized text, aliases & fuzzy fallback.
     */
    fun filterAndRank(
        rawQuery: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity> = emptyList()
    ): List<ProductEntity> {
        val normQuery = ProductTextNormalizer.normalize(rawQuery)
        if (normQuery.isEmpty()) return products
        val aliasesByProduct = aliases.groupBy { it.productId }
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }

        return products.mapNotNull { product ->
            val searchable = ProductTextNormalizer.normalize(
                listOf(
                    product.name,
                    product.brandName,
                    product.familyName,
                    product.variantLabel,
                    product.categoryName,
                    product.barcode
                ).joinToString(" ")
            )
            val searchableTokens = searchable.split(' ').filter { it.isNotEmpty() }
            val aliasNorms = aliasesByProduct[product.id].orEmpty().map { it.normalizedAlias }
            val allMatch = queryTokens.all { tok ->
                searchable.contains(tok) ||
                    product.barcode.contains(rawQuery.trim(), ignoreCase = true) ||
                    aliasNorms.any { it.contains(tok) } ||
                    searchableTokens.any { st -> fuzzySimilarity(tok, st) >= 0.80 }
            }
            if (!allMatch) return@mapNotNull null

            val exactBoost = when {
                ProductTextNormalizer.normalize(product.name) == normQuery -> 3
                aliasNorms.any { it == normQuery } -> 2
                searchable.startsWith(normQuery) -> 1
                else -> 0
            }
            product to exactBoost
        }.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * Tier-2 lookup against Maharashtra Master Catalogue (maharashtra_master_catalog.json).
     * Never returns raw STT noise as a product name — always returns clean canonicalName.
     */
    fun matchMasterCatalog(
        rawQuery: String,
        masterCatalog: List<MasterCatalogEntity>
    ): MasterCatalogMatchResult {
        val cleanQuery = rawQuery.trim()
        val normalizedQuery = ProductTextNormalizer.normalize(cleanQuery)
        if (normalizedQuery.isEmpty() || masterCatalog.isEmpty()) {
            return MasterCatalogMatchResult.NotFound(rawQuery)
        }

        val queryTokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }.toSet()

        // Brand-only check in Master Catalogue (e.g. "पतंजलि", "अमूल", "पारले")
        val masterBrandMatches = masterCatalog.filter {
            it.brandName.isNotBlank() && ProductTextNormalizer.normalize(it.brandName) == normalizedQuery
        }
        if (masterBrandMatches.size > 1) {
            return MasterCatalogMatchResult.AmbiguousVariants(cleanQuery, masterBrandMatches.take(5))
        }

        data class ScoredMaster(val item: MasterCatalogEntity, val score: Double, val matchedBy: String)

        val scored = masterCatalog.mapNotNull { item ->
            val aliases = item.aliasesCsv.split(',')
                .map { ProductTextNormalizer.normalize(it) }
                .filter { it.isNotEmpty() }
            val normName = ProductTextNormalizer.normalize(item.canonicalName)
            val normFull = ProductTextNormalizer.normalize(
                listOf(item.brandName, item.canonicalName, item.variantLabel).filter { it.isNotBlank() }.joinToString(" ")
            )

            if (normName == normalizedQuery) return@mapNotNull ScoredMaster(item, 0.99, "master_name")
            if (aliases.any { it == normalizedQuery }) return@mapNotNull ScoredMaster(item, 0.98, "master_alias")

            val qSkel = phoneticSkeleton(cleanQuery)
            if (qSkel.length >= 2) {
                val mSkel = phoneticSkeleton(item.canonicalName)
                val aliasSkelMatch = item.aliasesCsv.split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .any { phoneticSkeleton(it) == qSkel }
                if (mSkel == qSkel || aliasSkelMatch) {
                    return@mapNotNull ScoredMaster(item, 0.91, "master_phonetic")
                }
            }

            val candidateTokens = buildSet {
                addAll(normFull.split(' ').filter { it.isNotEmpty() })
                aliases.forEach { a -> addAll(a.split(' ').filter { it.isNotEmpty() }) }
            }

            var tokenScoreSum = 0.0
            for (qt in queryTokens) {
                var bestTok = 0.0
                for (ct in candidateTokens) {
                    val sim = when {
                        ct == qt -> 1.0
                        qt.length >= 3 && ct.startsWith(qt) -> 0.92
                        else -> fuzzySimilarity(qt, ct)
                    }
                    if (sim > bestTok) bestTok = sim
                }
                if (bestTok >= 0.78) tokenScoreSum += bestTok
            }
            val tokenOverlapScore = (tokenScoreSum / queryTokens.size.toDouble()) * 0.85

            val bestPhraseFuzzy = maxOf(
                fuzzySimilarity(normalizedQuery, normName),
                aliases.maxOfOrNull { fuzzySimilarity(normalizedQuery, it) } ?: 0.0
            ) * 0.86

            val containsBoost = if (normFull.contains(normalizedQuery) ||
                aliases.any { it.contains(normalizedQuery) }
            ) 0.08 else 0.0

            val finalScore = (max(tokenOverlapScore, bestPhraseFuzzy) + containsBoost).coerceAtMost(0.95)
            if (finalScore >= 0.62) ScoredMaster(item, finalScore, "master_fuzzy") else null
        }.sortedByDescending { it.score }

        if (scored.isEmpty()) return MasterCatalogMatchResult.NotFound(cleanQuery)
        val top = scored.first()
        val close = scored.filter { top.score - it.score <= 0.06 }
        if (close.size > 1 && top.score < 0.97) {
            return MasterCatalogMatchResult.AmbiguousVariants(cleanQuery, close.map { it.item }.take(5))
        }
        return MasterCatalogMatchResult.ExactSingle(top.item, top.score, top.matchedBy)
    }
}
