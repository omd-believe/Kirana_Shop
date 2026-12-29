package com.omdkirana.app.core.voice

import com.omdkirana.app.core.catalog.MasterCatalogMatchResult
import com.omdkirana.app.core.catalog.ProductMatchResult
import com.omdkirana.app.core.catalog.ProductMatcher
import com.omdkirana.app.core.common.ProductUnits
import com.omdkirana.app.core.common.QuantityUtils
import com.omdkirana.app.core.database.entity.MasterCatalogEntity
import com.omdkirana.app.core.database.entity.ProductAliasEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.VoiceCorrectionEntity

enum class VoiceResolutionIntentType { ADD, REMOVE, UPDATE_QTY }

sealed class VoiceResolution {
    data class AddToCart(
        val product: ProductEntity,
        val quantityMillis: Long,
        val overrideUnitPricePaise: Long? = null,
        val displayMessage: String
    ) : VoiceResolution()

    data class UpdateCartQuantity(
        val product: ProductEntity,
        val quantityMillis: Long,
        val displayMessage: String
    ) : VoiceResolution()

    data class UpdateCartPrice(
        val product: ProductEntity,
        val newUnitPricePaise: Long,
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
        val spokenPricePaise: Long? = null,
        val spokenPriceMode: SpokenPriceMode = SpokenPriceMode.NONE,
        val intentType: VoiceResolutionIntentType,
        val candidates: List<ProductEntity>,
        val masterCandidates: List<MasterCatalogEntity> = emptyList(),
        val reason: String
    ) : VoiceResolution()

    data class AmbiguousPrice(
        val product: ProductEntity,
        val quantityMillis: Long,
        val spokenAmountPaise: Long
    ) : VoiceResolution()

    data class UnknownProduct(
        val query: String,
        val quantityMillis: Long,
        val requestedUnit: String?
    ) : VoiceResolution()

    data class WalkInCustomItem(
        val name: String,
        val quantityMillis: Long,
        val unit: String,
        val unitPricePaise: Long,
        val displayMessage: String
    ) : VoiceResolution()

    data class MasterCatalogItem(
        val item: MasterCatalogEntity,
        val quantityMillis: Long,
        val unit: String,
        val unitPricePaise: Long,
        val displayMessage: String
    ) : VoiceResolution()

    data class UnitMismatch(
        val product: ProductEntity,
        val requestedUnit: String,
        val productUnit: String
    ) : VoiceResolution()

    data class SelectCustomer(val customerQuery: String) : VoiceResolution()
    data class SelectPayment(val method: String) : VoiceResolution()
    data class ApplyDiscount(val amountPaise: Long? = null, val percent: Int? = null) : VoiceResolution()
    object RepeatLast : VoiceResolution()
    object UndoLast : VoiceResolution()
    object HoldBill : VoiceResolution()
    object ResumeBill : VoiceResolution()
}

/**
 * Resolves parsed voice intents against local Room products, aliases, and confirmed shop corrections.
 * Never invents prices, never silently picks ambiguous variants, never overwrites catalogue prices,
 * and never commits sales.
 */
object VoiceBillingProcessor {

    fun processTranscript(
        transcript: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>,
        voiceCorrections: List<VoiceCorrectionEntity> = emptyList(),
        masterCatalog: List<MasterCatalogEntity> = emptyList()
    ): List<VoiceResolution> {
        val intents = VoiceIntentParser.parse(transcript)
        return intents.map { intent ->
            when (intent) {
                is VoiceIntent.AddItem -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = intent.quantityMillis,
                    requestedUnit = intent.unit,
                    spokenPricePaise = intent.spokenPricePaise,
                    spokenPriceMode = intent.spokenPriceMode,
                    intentType = VoiceResolutionIntentType.ADD,
                    products = products,
                    aliases = aliases,
                    voiceCorrections = voiceCorrections,
                    masterCatalog = masterCatalog
                )
                is VoiceIntent.UpdateQuantity -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = intent.quantityMillis,
                    requestedUnit = intent.unit,
                    spokenPricePaise = null,
                    spokenPriceMode = SpokenPriceMode.NONE,
                    intentType = VoiceResolutionIntentType.UPDATE_QTY,
                    products = products,
                    aliases = aliases,
                    voiceCorrections = voiceCorrections
                )
                is VoiceIntent.UpdatePrice -> resolvePriceUpdate(
                    query = intent.productQuery,
                    pricePaise = intent.pricePaise,
                    products = products,
                    aliases = aliases,
                    voiceCorrections = voiceCorrections
                )
                is VoiceIntent.RemoveItem -> resolveMatch(
                    query = intent.productQuery,
                    quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                    requestedUnit = null,
                    spokenPricePaise = null,
                    spokenPriceMode = SpokenPriceMode.NONE,
                    intentType = VoiceResolutionIntentType.REMOVE,
                    products = products,
                    aliases = aliases,
                    voiceCorrections = voiceCorrections
                )
                is VoiceIntent.SelectCustomer -> VoiceResolution.SelectCustomer(intent.customerQuery)
                is VoiceIntent.SelectPayment -> VoiceResolution.SelectPayment(intent.method)
                is VoiceIntent.ApplyDiscount -> VoiceResolution.ApplyDiscount(intent.amountPaise, intent.percent)
                VoiceIntent.RepeatLast -> VoiceResolution.RepeatLast
                VoiceIntent.UndoLast -> VoiceResolution.UndoLast
                VoiceIntent.HoldBill -> VoiceResolution.HoldBill
                VoiceIntent.ResumeBill -> VoiceResolution.ResumeBill
                is VoiceIntent.Unknown -> VoiceResolution.UnknownProduct(
                    query = intent.rawClause,
                    quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                    requestedUnit = null
                )
            }
        }
    }

    private fun matchWithCorrections(
        query: String,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>,
        voiceCorrections: List<VoiceCorrectionEntity>
    ): ProductMatchResult {
        return ProductMatcher.match(query, products, aliases, voiceCorrections)
    }

    private fun resolvePriceUpdate(
        query: String,
        pricePaise: Long,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>,
        voiceCorrections: List<VoiceCorrectionEntity>
    ): VoiceResolution {
        return when (val match = matchWithCorrections(query, products, aliases, voiceCorrections)) {
            is ProductMatchResult.ExactSingle -> VoiceResolution.UpdateCartPrice(
                product = match.product,
                newUnitPricePaise = pricePaise,
                displayMessage = "Bill price for ${match.product.name} set to ₹${pricePaise / 100}"
            )
            is ProductMatchResult.AmbiguousVariants -> VoiceResolution.NeedsDisambiguation(
                query = query,
                quantityMillis = QuantityUtils.ONE_UNIT_MILLIS,
                requestedUnit = null,
                spokenPricePaise = pricePaise,
                spokenPriceMode = SpokenPriceMode.PER_UNIT,
                intentType = VoiceResolutionIntentType.ADD,
                candidates = match.candidates,
                reason = match.reason
            )
            is ProductMatchResult.NotFound -> VoiceResolution.UnknownProduct(query, QuantityUtils.ONE_UNIT_MILLIS, null)
        }
    }

    private fun resolveMatch(
        query: String,
        quantityMillis: Long,
        requestedUnit: String?,
        spokenPricePaise: Long?,
        spokenPriceMode: SpokenPriceMode,
        intentType: VoiceResolutionIntentType,
        products: List<ProductEntity>,
        aliases: List<ProductAliasEntity>,
        voiceCorrections: List<VoiceCorrectionEntity>,
        masterCatalog: List<MasterCatalogEntity> = emptyList()
    ): VoiceResolution {
        return when (val match = matchWithCorrections(query, products, aliases, voiceCorrections)) {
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

                // If price was spoken without clear per-unit vs total indicator and qty != 1, ask!
                if (spokenPricePaise != null && spokenPriceMode == SpokenPriceMode.AMBIGUOUS &&
                    convertedMillis != QuantityUtils.ONE_UNIT_MILLIS
                ) {
                    return VoiceResolution.AmbiguousPrice(
                        product = product,
                        quantityMillis = convertedMillis,
                        spokenAmountPaise = spokenPricePaise
                    )
                }

                val overrideUnitPrice = when {
                    spokenPricePaise == null -> null
                    spokenPriceMode == SpokenPriceMode.PER_UNIT || convertedMillis == QuantityUtils.ONE_UNIT_MILLIS -> spokenPricePaise
                    spokenPriceMode == SpokenPriceMode.TOTAL ->
                        (spokenPricePaise * 1000L) / convertedMillis.coerceAtLeast(1L)
                    else -> null
                }

                val qtyLabel = QuantityUtils.formatQuantity(convertedMillis, product.unit)
                if (intentType == VoiceResolutionIntentType.UPDATE_QTY) {
                    VoiceResolution.UpdateCartQuantity(product, convertedMillis, "Set ${product.name} → $qtyLabel")
                } else {
                    VoiceResolution.AddToCart(product, convertedMillis, overrideUnitPrice, "Added $qtyLabel ${product.name}")
                }
            }
            is ProductMatchResult.AmbiguousVariants -> {
                VoiceResolution.NeedsDisambiguation(
                    query = query,
                    quantityMillis = quantityMillis,
                    requestedUnit = requestedUnit,
                    spokenPricePaise = spokenPricePaise,
                    spokenPriceMode = spokenPriceMode,
                    intentType = intentType,
                    candidates = match.candidates,
                    reason = match.reason
                )
            }
            is ProductMatchResult.NotFound -> {
                if (intentType == VoiceResolutionIntentType.ADD) {
                    // Tier 2: Check Maharashtra Master Catalogue for clean canonical name + default price
                    if (masterCatalog.isNotEmpty()) {
                        when (val masterMatch = ProductMatcher.matchMasterCatalog(query, masterCatalog)) {
                            is MasterCatalogMatchResult.ExactSingle -> {
                                val mc = masterMatch.item
                                val convertedMillis = QuantityUtils.convertToProductUnitMillis(
                                    quantityMillis = quantityMillis,
                                    fromUnit = requestedUnit,
                                    toUnit = mc.defaultUnit
                                ) ?: quantityMillis
                                val targetUnit = if (QuantityUtils.convertToProductUnitMillis(quantityMillis, requestedUnit, mc.defaultUnit) != null) mc.defaultUnit else (requestedUnit ?: mc.defaultUnit)
                                val unitPrice = when {
                                    spokenPricePaise != null && spokenPricePaise > 0L -> {
                                        if (spokenPriceMode == SpokenPriceMode.PER_UNIT || convertedMillis == QuantityUtils.ONE_UNIT_MILLIS) spokenPricePaise
                                        else (spokenPricePaise * 1000L) / convertedMillis.coerceAtLeast(1L)
                                    }
                                    else -> mc.defaultPricePaise
                                }
                                val qtyLabel = QuantityUtils.formatQuantity(convertedMillis, targetUnit)
                                return VoiceResolution.MasterCatalogItem(
                                    item = mc,
                                    quantityMillis = convertedMillis,
                                    unit = targetUnit,
                                    unitPricePaise = unitPrice,
                                    displayMessage = "Added $qtyLabel ${mc.canonicalName}"
                                )
                            }
                            is MasterCatalogMatchResult.AmbiguousVariants -> {
                                return VoiceResolution.NeedsDisambiguation(
                                    query = query,
                                    quantityMillis = quantityMillis,
                                    requestedUnit = requestedUnit,
                                    spokenPricePaise = spokenPricePaise,
                                    spokenPriceMode = spokenPriceMode,
                                    intentType = intentType,
                                    candidates = emptyList(),
                                    masterCandidates = masterMatch.candidates,
                                    reason = "Which $query item?"
                                )
                            }
                            is MasterCatalogMatchResult.NotFound -> {
                                // Prefix/suffix junk stripping: try sub-phrases when STT prepends/appends noise
                                val subWords = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                                if (subWords.size >= 2) {
                                    for (dropStart in 1 until subWords.size) {
                                        val subQuery = subWords.drop(dropStart).joinToString(" ")
                                        val subStock = ProductMatcher.match(subQuery, products, aliases, voiceCorrections)
                                        if (subStock is ProductMatchResult.ExactSingle && subStock.score >= 0.85 && subStock.matchedBy != "phonetic") {
                                            val p = subStock.product
                                            val conv = QuantityUtils.convertToProductUnitMillis(quantityMillis, requestedUnit, p.unit) ?: quantityMillis
                                            val qtyLbl = QuantityUtils.formatQuantity(conv, p.unit)
                                            return VoiceResolution.AddToCart(p, conv, null, "Added $qtyLbl ${p.name}")
                                        }
                                        val subMaster = ProductMatcher.matchMasterCatalog(subQuery, masterCatalog)
                                        if (subMaster is MasterCatalogMatchResult.ExactSingle && subMaster.score >= 0.85 && subMaster.matchedBy != "master_phonetic") {
                                            val mc = subMaster.item
                                            val conv = QuantityUtils.convertToProductUnitMillis(quantityMillis, requestedUnit, mc.defaultUnit) ?: quantityMillis
                                            val qtyLbl = QuantityUtils.formatQuantity(conv, mc.defaultUnit)
                                            return VoiceResolution.MasterCatalogItem(mc, conv, mc.defaultUnit, mc.defaultPricePaise, "Added $qtyLbl ${mc.canonicalName}")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Only create a walk-in custom item when user explicitly spoke a price (> ₹0).
                    // Never insert ₹0 STT noise cards into cartItems!
                    if (spokenPricePaise != null && spokenPricePaise > 0L) {
                        val unit = requestedUnit?.takeIf { it.isNotBlank() } ?: ProductUnits.PCS
                        val unitPrice = when {
                            spokenPriceMode == SpokenPriceMode.PER_UNIT || quantityMillis == QuantityUtils.ONE_UNIT_MILLIS -> spokenPricePaise
                            else -> (spokenPricePaise * 1000L) / quantityMillis.coerceAtLeast(1L)
                        }
                        val displayName = query.trim().replaceFirstChar { it.uppercase() }
                        val qtyLabel = QuantityUtils.formatQuantity(quantityMillis, unit)
                        VoiceResolution.WalkInCustomItem(
                            name = displayName,
                            quantityMillis = quantityMillis,
                            unit = unit,
                            unitPricePaise = unitPrice,
                            displayMessage = "Added walk-in $qtyLabel $displayName"
                        )
                    } else {
                        VoiceResolution.UnknownProduct(
                            query = query,
                            quantityMillis = quantityMillis,
                            requestedUnit = requestedUnit
                        )
                    }
                } else {
                    VoiceResolution.UnknownProduct(
                        query = query,
                        quantityMillis = quantityMillis,
                        requestedUnit = requestedUnit
                    )
                }
            }
        }
    }
}
