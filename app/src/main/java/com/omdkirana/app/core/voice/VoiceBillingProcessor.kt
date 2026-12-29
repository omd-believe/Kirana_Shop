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

    /** Recognised, but unit or price is unclear: tell the shopkeeper, never guess. */
    data class NotAdded(val query: String, val reason: String) : VoiceResolution()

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

    private val countUnits = setOf(ProductUnits.PCS, ProductUnits.PKT, ProductUnits.BOTTLE, ProductUnits.BOX)
    private val genericWords = setOf("biscuit", "biskut", "बिस्कुट", "chips", "चिप्स", "oil", "tel", "तेल", "dal", "डाळ", "दाल")

    /** Quantity and unit for a catalogue item, or null when the spoken unit does not fit it. */
    fun masterQuantity(mc: MasterCatalogEntity, quantityMillis: Long, requestedUnit: String?): Pair<Long, String>? {
        val unit = QuantityUtils.normalizeUnit(requestedUnit)
        QuantityUtils.convertToProductUnitMillis(quantityMillis, unit, mc.defaultUnit)
            ?.let { return it to mc.defaultUnit }
        if (mc.defaultUnit !in countUnits) return null
        if (unit in countUnits) return quantityMillis to mc.defaultUnit
        // A "1 kg" or "1 L" pack costs the same per kg or litre
        val base = when (mc.packSizeLabel.lowercase()) {
            "1 kg" -> ProductUnits.KG
            "1 l" -> ProductUnits.LTR
            else -> return null
        }
        return QuantityUtils.convertToProductUnitMillis(quantityMillis, unit, base)?.let { it to base }
    }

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
                                val (convertedMillis, targetUnit) = masterQuantity(mc, quantityMillis, requestedUnit)
                                    ?: return VoiceResolution.NotAdded(
                                        query,
                                        "Not added: ${mc.canonicalName} is sold in ${mc.defaultUnit}, not $requestedUnit"
                                    )
                                val spoken = spokenPricePaise?.takeIf { it > 0L }
                                if (spoken != null && spokenPriceMode == SpokenPriceMode.AMBIGUOUS &&
                                    convertedMillis != QuantityUtils.ONE_UNIT_MILLIS
                                ) {
                                    return VoiceResolution.NotAdded(query, "Not added: say price 'per' or 'total' for $query")
                                }
                                val unitPrice = when {
                                    spoken == null -> mc.defaultPricePaise
                                    spokenPriceMode == SpokenPriceMode.TOTAL ->
                                        (spoken * 1000L) / convertedMillis.coerceAtLeast(1L)
                                    else -> spoken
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
                                        if (subQuery.lowercase() in genericWords) continue
                                        val subStock = ProductMatcher.match(subQuery, products, aliases, voiceCorrections)
                                        val stockOk = subStock is ProductMatchResult.ExactSingle &&
                                            subStock.score >= 0.85 && subStock.matchedBy != "phonetic_skeleton"
                                        val subMaster = ProductMatcher.matchMasterCatalog(subQuery, masterCatalog)
                                        val masterOk = subMaster is MasterCatalogMatchResult.ExactSingle &&
                                            subMaster.score >= 0.85 && subMaster.matchedBy != "master_phonetic"
                                        if (stockOk || masterOk) {
                                            // Same unit and price rules as a direct match
                                            return resolveMatch(
                                                subQuery, quantityMillis, requestedUnit, spokenPricePaise, spokenPriceMode,
                                                intentType, products, aliases, voiceCorrections, masterCatalog
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Only create a walk-in custom item when user explicitly spoke a price (> ₹0).
                    // Never insert ₹0 STT noise cards into cartItems!
                    if (spokenPricePaise != null && spokenPricePaise > 0L) {
                        if (spokenPriceMode == SpokenPriceMode.AMBIGUOUS && quantityMillis != QuantityUtils.ONE_UNIT_MILLIS) {
                            return VoiceResolution.NotAdded(query, "Not added: say price 'per' or 'total' for $query")
                        }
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
