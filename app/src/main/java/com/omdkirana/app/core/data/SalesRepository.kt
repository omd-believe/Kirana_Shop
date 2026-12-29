package com.omdkirana.app.core.data

import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.database.dao.SaleDao
import com.omdkirana.app.core.database.dao.ShopDao
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.HeldBillEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.database.entity.SaleItemEntity
import com.omdkirana.app.core.database.entity.StockMovementEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import com.omdkirana.app.core.domain.CheckoutRequest
import com.omdkirana.app.core.domain.InvoiceDetails
import com.omdkirana.app.core.domain.PaymentMethod
import com.omdkirana.app.core.domain.StockMovementType
import com.omdkirana.app.core.domain.TodayDashboardStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

class SalesRepository(
    private val saleDao: SaleDao,
    private val shopDao: ShopDao
) {
    private val checkoutMutex = Mutex()
    fun observeRecentSales(shopId: String, limit: Int = 100): Flow<List<SaleEntity>> =
        saleDao.observeRecentSales(shopId, limit)

    fun observeHeldBills(shopId: String): Flow<List<HeldBillEntity>> =
        saleDao.observeHeldBills(shopId)

    suspend fun saveHeldBill(heldBill: HeldBillEntity) =
        saleDao.upsertHeldBill(heldBill)

    suspend fun deleteHeldBill(heldBillId: String) =
        saleDao.deleteHeldBill(heldBillId)

    fun observeSalesForCustomer(shopId: String, customerId: String): Flow<List<SaleEntity>> =
        saleDao.observeSalesForCustomer(shopId, customerId)

    fun observeSalesInRange(shopId: String, startMillis: Long, endMillis: Long): Flow<List<SaleEntity>> =
        saleDao.observeSalesInRange(shopId, startMillis, endMillis)

    fun observeTodayStats(shopId: String): Flow<TodayDashboardStats> {
        val start = TimeUtils.startOfDayMillis()
        val end = TimeUtils.endOfDayMillis()
        return combine(
            saleDao.observeSalesInRange(shopId, start, end),
            saleDao.observePaymentsInRange(shopId, start, end)
        ) { sales, payments ->
            val totalSales = sales.sumOf { it.totalAmountPaise }
            val cash = payments.filter { it.method == PaymentMethod.CASH.key }.sumOf { it.amountPaise }
            val upi = payments.filter { it.method == PaymentMethod.UPI.key }.sumOf { it.amountPaise }
            val credit = sales.sumOf { it.creditAmountPaise }
            val completeCostSales = sales.filter { it.hasCompleteCostData }
            val estimatedProfit = if (completeCostSales.isNotEmpty() && completeCostSales.size == sales.size) {
                completeCostSales.sumOf { it.totalAmountPaise - it.estimatedCostPaise }
            } else {
                null
            }
            TodayDashboardStats(
                totalSalesPaise = totalSales,
                billCount = sales.size,
                cashReceivedPaise = cash,
                upiReceivedPaise = upi,
                creditSalesPaise = credit,
                estimatedGrossProfitPaise = estimatedProfit
            )
        }
    }

    fun observePeriodSummary(
        shopId: String,
        startMillis: Long,
        endMillis: Long
    ): Flow<com.omdkirana.app.core.domain.PeriodSalesSummary> {
        return combine(
            saleDao.observeSalesInRange(shopId, startMillis, endMillis),
            saleDao.observePaymentsInRange(shopId, startMillis, endMillis)
        ) { sales, payments ->
            val cash = payments.filter { it.method == PaymentMethod.CASH.key && it.saleId != null }.sumOf { it.amountPaise }
            val upi = payments.filter { it.method == PaymentMethod.UPI.key && it.saleId != null }.sumOf { it.amountPaise }
            val credit = sales.sumOf { it.creditAmountPaise }
            val completeCostSales = sales.filter { it.hasCompleteCostData }
            val estimatedProfit = if (completeCostSales.isNotEmpty() && completeCostSales.size == sales.size) {
                completeCostSales.sumOf { it.totalAmountPaise - it.estimatedCostPaise }
            } else null
            com.omdkirana.app.core.domain.PeriodSalesSummary(
                totalSalesPaise = sales.sumOf { it.totalAmountPaise },
                billCount = sales.size,
                cashPaise = cash,
                upiPaise = upi,
                creditPaise = credit,
                estimatedProfitPaise = estimatedProfit
            )
        }
    }

    fun observeTopSellingProducts(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ) = saleDao.observeTopSellingProducts(shopId, startMillis, endMillis, limit)

    fun observeBrandSalesSummary(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ) = saleDao.observeBrandSalesSummary(shopId, startMillis, endMillis, limit)

    fun observeFamilySalesSummary(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ) = saleDao.observeFamilySalesSummary(shopId, startMillis, endMillis, limit)

    suspend fun getInvoiceDetails(saleId: String): InvoiceDetails? {
        val sale = saleDao.getSaleById(saleId) ?: return null
        val shop = shopDao.getShop(sale.shopId) ?: return null
        val items = saleDao.getSaleItems(saleId)
        val payments = saleDao.getPaymentsForSale(saleId)
        return InvoiceDetails(shop = shop, sale = sale, items = items, payments = payments)
    }

    /**
     * Executes an atomic checkout inside a single Room transaction.
     * Returns the persisted SaleEntity on success.
     */
    suspend fun completeCheckout(request: CheckoutRequest): SaleEntity = checkoutMutex.withLock {
        require(request.items.isNotEmpty()) { "Cart cannot be empty" }
        val now = System.currentTimeMillis()
        val shop = shopDao.getShop(request.shopId)
            ?: throw IllegalStateException("Shop not found")

        val saleId = IdGenerator.newUuid()
        val invoiceNumber = IdGenerator.newInvoiceNumber(shop.invoicePrefix, shop.nextInvoiceSeq, now)

        val subtotal = request.items.sumOf { it.lineTotalPaise }
        val discount = request.discountPaise.coerceIn(0L, subtotal)
        val totalAmount = (subtotal - discount).coerceAtLeast(0L)
        val paidAmount = request.payments.sumOf { it.amountPaise }
        val creditAmount = request.creditPaise.coerceAtLeast(0L)
        require(paidAmount + creditAmount == totalAmount) {
            "Payment total (${paidAmount + creditAmount}) must equal bill total ($totalAmount)"
        }

        var estimatedCost = 0L
        var hasCompleteCost = request.items.isNotEmpty()

        val saleItems = request.items.map { cartItem ->
            if (cartItem.purchasePricePaise <= 0L) {
                hasCompleteCost = false
            } else {
                estimatedCost += MoneyUtils.computeLineTotalPaise(
                    cartItem.quantityMillis,
                    cartItem.purchasePricePaise
                )
            }
            SaleItemEntity(
                id = IdGenerator.newUuid(),
                shopId = request.shopId,
                saleId = saleId,
                productId = cartItem.productId,
                productNameSnapshot = cartItem.name,
                unitSnapshot = cartItem.unit,
                quantityMillis = cartItem.quantityMillis,
                unitPricePaiseSnapshot = cartItem.unitPricePaise,
                purchasePricePaiseSnapshot = cartItem.purchasePricePaise,
                lineTotalPaise = cartItem.lineTotalPaise
            )
        }

        val paymentEntities = request.payments
            .filter { it.amountPaise > 0L }
            .map { alloc ->
                PaymentEntity(
                    id = IdGenerator.newUuid(),
                    shopId = request.shopId,
                    saleId = saleId,
                    customerId = request.customerId,
                    method = alloc.method.key,
                    amountPaise = alloc.amountPaise,
                    deviceId = request.deviceId,
                    userId = request.userId,
                    createdAt = now
                )
            }

        val stockMovements = request.items
            .filterNot { it.isCustomWalkIn }
            .map { cartItem ->
                val currentStock = saleDao.getProductStockMillis(cartItem.productId) ?: 0L
                StockMovementEntity(
                    id = IdGenerator.newUuid(),
                    shopId = request.shopId,
                    productId = cartItem.productId,
                    productNameSnapshot = cartItem.name,
                    movementType = StockMovementType.SALE.key,
                    quantityDeltaMillis = -cartItem.quantityMillis,
                    balanceAfterMillis = currentStock - cartItem.quantityMillis,
                    referenceId = saleId,
                    note = "Bill $invoiceNumber",
                    deviceId = request.deviceId,
                    userId = request.userId,
                    createdAt = now
                )
            }

        val paymentSummary = when {
            creditAmount > 0L && paidAmount == 0L -> "CREDIT"
            creditAmount > 0L && paidAmount > 0L -> "SPLIT"
            paymentEntities.size > 1 -> "SPLIT"
            paymentEntities.size == 1 -> paymentEntities.first().method
            else -> "CASH"
        }

        val customerLedger = if (request.customerId != null && creditAmount > 0L) {
            val prevBalance = saleDao.getCustomerOutstanding(request.customerId) ?: 0L
            CustomerLedgerEntity(
                id = IdGenerator.newUuid(),
                shopId = request.shopId,
                customerId = request.customerId,
                entryType = "CREDIT_SALE",
                amountPaise = creditAmount,
                balanceAfterPaise = prevBalance + creditAmount,
                referenceId = saleId,
                paymentMethod = paymentSummary,
                note = "Bill $invoiceNumber",
                deviceId = request.deviceId,
                createdAt = now
            )
        } else null

        val sale = SaleEntity(
            id = saleId,
            shopId = request.shopId,
            invoiceNumber = invoiceNumber,
            customerId = request.customerId,
            customerNameSnapshot = request.customerName,
            subtotalPaise = subtotal,
            discountPaise = discount,
            totalAmountPaise = totalAmount,
            paidAmountPaise = paidAmount,
            creditAmountPaise = creditAmount,
            estimatedCostPaise = estimatedCost,
            hasCompleteCostData = hasCompleteCost,
            paymentSummary = paymentSummary,
            deviceId = request.deviceId,
            userId = request.userId,
            syncStatus = "PENDING",
            createdAt = now
        )

        val syncPayload = JSONObject().apply {
            put("id", sale.id)
            put("shopId", sale.shopId)
            put("invoiceNumber", sale.invoiceNumber)
            put("customerId", sale.customerId ?: JSONObject.NULL)
            put("customerNameSnapshot", sale.customerNameSnapshot)
            put("subtotalPaise", sale.subtotalPaise)
            put("discountPaise", sale.discountPaise)
            put("totalAmountPaise", sale.totalAmountPaise)
            put("paidAmountPaise", sale.paidAmountPaise)
            put("creditAmountPaise", sale.creditAmountPaise)
            put("estimatedCostPaise", sale.estimatedCostPaise)
            put("hasCompleteCostData", sale.hasCompleteCostData)
            put("paymentSummary", sale.paymentSummary)
            put("deviceId", sale.deviceId)
            put("createdAt", sale.createdAt)
            put("items", JSONArray().apply {
                saleItems.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("productId", item.productId)
                        put("name", item.productNameSnapshot)
                        put("unit", item.unitSnapshot)
                        put("quantityMillis", item.quantityMillis)
                        put("unitPricePaise", item.unitPricePaiseSnapshot)
                        put("purchasePricePaise", item.purchasePricePaiseSnapshot)
                        put("lineTotalPaise", item.lineTotalPaise)
                    })
                }
            })
            put("payments", JSONArray().apply {
                paymentEntities.forEach { pay ->
                    put(JSONObject().apply {
                        put("id", pay.id)
                        put("method", pay.method)
                        put("amountPaise", pay.amountPaise)
                        put("createdAt", pay.createdAt)
                    })
                }
            })
        }.toString()

        val syncEntry = SyncQueueEntity(
            id = saleId, // deterministic UUID for idempotency
            shopId = request.shopId,
            entityType = "SALE",
            entityId = saleId,
            operation = "UPSERT",
            payloadJson = syncPayload,
            createdAt = now,
            updatedAt = now
        )

        saleDao.executeAtomicCheckout(
            sale = sale,
            items = saleItems,
            payments = paymentEntities,
            stockMovements = stockMovements,
            customerLedgerEntry = customerLedger,
            syncQueueEntry = syncEntry
        )

        sale
    }
}
