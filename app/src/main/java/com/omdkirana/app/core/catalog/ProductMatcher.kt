package com.omdkirana.app.core.catalog

import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductEntity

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

/**
 * Reusable offline product matcher shared by manual billing search and voice billing.
 * Never silently selects a different pack size or variant when multiple variants match.
 */
object ProductMatcher {

    fun match(
        rawQuery: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity> = emptyList()
    ): ProductMatchResult {
        val cleanQuery = rawQuery.trim()
        val normalizedQuery = ProductTextNormalizer.normalize(cleanQuery)
        if (normalizedQuery.isEmpty()) return ProductMatchResult.NotFound(rawQuery)

        val activeProducts = products.filter { it.isActive }
        if (activeProducts.isEmpty()) return ProductMatchResult.NotFound(rawQuery)

        val productById = activeProducts.associateBy { it.id }

        // 1. Exact alias match (normalized)
        val exactAliasMatches = aliases
            .filter { it.normalizedAlias == normalizedQuery || ProductTextNormalizer.normalize(it.aliasText) == normalizedQuery }
            .mapNotNull { productById[it.productId] }
            .distinctBy { it.id }

        if (exactAliasMatches.size == 1) {
            return ProductMatchResult.ExactSingle(exactAliasMatches.first(), 1.0, "alias")
        }
        if (exactAliasMatches.size > 1) {
            return ProductMatchResult.AmbiguousVariants(
                query = cleanQuery,
                candidates = exactAliasMatches,
                reason = "Multiple variants match alias \"$cleanQuery\""
            )
        }

        // 2. Score each active product across name, brand, family, variantLabel, and aliases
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

            val exactNameOrFull = normName == normalizedQuery || normFull == normalizedQuery
            if (exactNameOrFull) {
                return@mapNotNull Scored(product, 0.98, "exact_name")
            }

            // Check if query matches family name (e.g. "Parle-G" when ₹5, ₹10, ₹20 exist)
            if (normFamily.isNotEmpty() && normFamily == normalizedQuery) {
                return@mapNotNull Scored(product, 0.85, "family")
            }

            // Token overlap across full searchable text + aliases
            val candidateTokens = buildSet {
                addAll(normFull.split(' ').filter { it.isNotEmpty() })
                productAliases.forEach { a ->
                    addAll(a.normalizedAlias.split(' ').filter { it.isNotEmpty() })
                }
            }
            val matchedTokens = queryTokens.count { qt ->
                candidateTokens.any { ct -> ct == qt || (qt.length >= 3 && ct.startsWith(qt)) }
            }
            if (matchedTokens == 0) return@mapNotNull null

            val recall = matchedTokens.toDouble() / queryTokens.size.toDouble()
            val containsBoost = if (normFull.contains(normalizedQuery) ||
                productAliases.any { it.normalizedAlias.contains(normalizedQuery) }
            ) 0.15 else 0.0

            val score = (recall * 0.78 + containsBoost).coerceAtMost(0.95)
            if (score >= 0.55) Scored(product, score, "tokens") else null
        }.sortedByDescending { it.score }

        if (scored.isEmpty()) return ProductMatchResult.NotFound(cleanQuery)

        val top = scored.first()
        // If multiple variants/products share a close top score or share the same family, require disambiguation
        val closeMatches = scored.filter { top.score - it.score <= 0.12 }
        if (closeMatches.size > 1) {
            return ProductMatchResult.AmbiguousVariants(
                query = cleanQuery,
                candidates = closeMatches.map { it.product }.take(6),
                reason = "Multiple products/variants match \"$cleanQuery\""
            )
        }

        // Even if one scored slightly higher, if user asked for a family with multiple variants and didn't include variant tokens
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
     * Ranks products for manual search UI using normalized text & aliases while preserving
     * deterministic ordering.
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
            val aliasNorms = aliasesByProduct[product.id].orEmpty().map { it.normalizedAlias }
            val allMatch = queryTokens.all { tok ->
                searchable.contains(tok) ||
                    product.barcode.contains(rawQuery.trim(), ignoreCase = true) ||
                    aliasNorms.any { it.contains(tok) }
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
}
