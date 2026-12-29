package com.omdkirana.app.core.voice

import com.omdkirana.app.core.catalog.ProductMatchResult
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductEntity

enum class VoiceResolutionIntentType { ADD, REMOVE, UPDATE_QTY }

sealed class VoiceResolution {
    data class AddToCart(
        val product: ProductEntity,
        val quantityMillis: Long,
        val displayMessage: String
    ) : VoiceResolution()

    data class UpdateCartQuantity(
        val product: ProductEntity,
        val quantityMillis: Long,
        val displayMessage: String
    ) : VoiceResolution()

    data class RemoveFromCart(
        val product: ProductEntity,
        val displayMessage: String
    ) : VoiceResolution()

    data class NeedsDisambiguation(
        val query: String,
        val quantityMillis: Long,
        val requestedUnit: String?,
        val intentType: VoiceResolutionIntentType,
        val candidates: List<ProductEntity>,
        val reason: String
    ) : VoiceResolution()

    data class UnknownProduct(
        val query: String,
        val quantityMillis: Long,
        val requestedUnit: String?
    ) : VoiceResolution()

    data class UnitMismatch(
        val product: ProductEntity,
        val requestedUnit: String,
        val productUnit: String
    ) : VoiceResolution()
}

/**
 * Resolves parsed voice intents against local Room products and aliases.
 * Never invents prices, never silently picks ambiguous variants, and never commits sales.
 */
object VoiceBillingProcessor {

    fun processTranscript(
        transcript: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>
    ): List<VoiceResolution> {
        val intents = VoiceIntentParser.parse(transcript)
        return intents.mapNotNull { intent ->
            when (intent) {
                is VoiceIntent.AddItem -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = intent.quantityMillis,
                    requestedUnit = intent.unit,
                    intentType = VoiceResolutionIntentType.ADD,
                    products = products,
                    aliases = aliases
                )
                is VoiceIntent.UpdateQuantity -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = intent.quantityMillis,
                    requestedUnit = intent.unit,
                    intentType = VoiceResolutionIntentType.UPDATE_QTY,
                    products = products,
                    aliases = aliases
                )
                is VoiceIntent.RemoveItem -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                    requestedUnit = null,
                    intentType = VoiceResolutionIntentType.REMOVE,
                    products = products,
                    aliases = aliases
                )
                is VoiceIntent.Unknown -> VoiceResolution.UnknownProduct(
                    query = intent.rawClause,
                    quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                    requestedUnit = null
                )
            }
        }
    }

    private fun resolveMatch(
        query: String,
        quantityMillis: Long,
        requestedUnit: String?,
        intentType: VoiceResolutionIntentType,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>
    ): VoiceResolution {
        return when (val match = ProductMatcher.match(query, products, aliases)) {
            is ProductMatchResult.ExactSingle -> {
                val product = match.product
                if (intentType == VoiceResolutionIntentType.REMOVE) {
                    return VoiceResolution.RemoveFromCart(product, "Removed ${product.name}")
                }
                val convertedMillis = QuantityUtils.convertToProductUnitMillis(
                    quantityMillis = quantityMillis,
                    fromUnit = requestedUnit,
                    toUnit = product.unit
                ) ?: return VoiceResolution.UnitMismatch(
                    product = product,
                    requestedUnit = requestedUnit.orEmpty(),
                    productUnit = product.unit
                )

                val qtyLabel = QuantityUtils.formatQuantity(convertedMillis, product.unit)
                if (intentType == VoiceResolutionIntentType.UPDATE_QTY) {
                    VoiceResolution.UpdateCartQuantity(product, convertedMillis, "Set ${product.name} → $qtyLabel")
                } else {
                    VoiceResolution.AddToCart(product, convertedMillis, "Added $qtyLabel ${product.name}")
                }
            }
            is ProductMatchResult.AmbiguousVariants -> {
                VoiceResolution.NeedsDisambiguation(
                    query = query,
                    quantityMillis = quantityMillis,
                    requestedUnit = requestedUnit,
                    intentType = intentType,
                    candidates = match.candidates,
                    reason = match.reason
                )
            }
            is ProductMatchResult.NotFound -> {
                VoiceResolution.UnknownProduct(
                    query = query,
                    quantityMillis = quantityMillis,
                    requestedUnit = requestedUnit
                )
            }
        }
    }
}
