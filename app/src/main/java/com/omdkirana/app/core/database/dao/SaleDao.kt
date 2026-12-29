package com.omdkirana.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.HeldBillEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.database.entity.SaleItemEntity
import com.omdkirana.app.core.database.entity.StockMovementEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SaleDao {

    @Query("SELECT * FROM sales WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentSales(shopId: String, limit: Int = 100): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE shopId = :shopId AND createdAt BETWEEN :startMillis AND :endMillis ORDER BY createdAt DESC")
    fun observeSalesInRange(shopId: String, startMillis: Long, endMillis: Long): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE shopId = :shopId AND customerId = :customerId ORDER BY createdAt DESC")
    fun observeSalesForCustomer(shopId: String, customerId: String): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSaleById(saleId: String): SaleEntity?

    @Query("SELECT * FROM sale_items WHERE saleId = :saleId")
    suspend fun getSaleItems(saleId: String): List<SaleItemEntity>

    @Query("SELECT * FROM payments WHERE saleId = :saleId")
    suspend fun getPaymentsForSale(saleId: String): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE id = :paymentId LIMIT 1")
    suspend fun getPaymentById(paymentId: String): PaymentEntity?

    @Query("SELECT * FROM payments WHERE shopId = :shopId AND createdAt BETWEEN :startMillis AND :endMillis")
    fun observePaymentsInRange(shopId: String, startMillis: Long, endMillis: Long): Flow<List<PaymentEntity>>

    @Query(
        """
        SELECT si.productId AS productId,
               si.productNameSnapshot AS productName,
               si.unitSnapshot AS unit,
               SUM(si.quantityMillis) AS totalQuantityMillis,
               SUM(si.lineTotalPaise) AS totalRevenuePaise
        FROM sale_items si
        INNER JOIN sales s ON s.id = si.saleId
        WHERE s.shopId = :shopId AND s.createdAt BETWEEN :startMillis AND :endMillis
        GROUP BY si.productId
        ORDER BY totalRevenuePaise DESC
        LIMIT :limit
        """
    )
    fun observeTopSellingProducts(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ): Flow<List<com.omdkirana.app.core.domain.TopProductSummary>>

    @Query(
        """
        SELECT COALESCE(NULLIF(p.brandName, ''), 'Unbranded') AS groupName,
               COUNT(DISTINCT s.id) AS billCount,
               SUM(si.lineTotalPaise) AS totalRevenuePaise
        FROM sale_items si
        INNER JOIN sales s ON s.id = si.saleId
        LEFT JOIN products p ON p.id = si.productId
        WHERE s.shopId = :shopId AND s.createdAt BETWEEN :startMillis AND :endMillis
        GROUP BY groupName
        ORDER BY totalRevenuePaise DESC
        LIMIT :limit
        """
    )
    fun observeBrandSalesSummary(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ): Flow<List<com.omdkirana.app.core.domain.GroupSalesSummary>>

    @Query(
        """
        SELECT COALESCE(NULLIF(p.familyName, ''), si.productNameSnapshot) AS groupName,
               COUNT(DISTINCT s.id) AS billCount,
               SUM(si.lineTotalPaise) AS totalRevenuePaise
        FROM sale_items si
        INNER JOIN sales s ON s.id = si.saleId
        LEFT JOIN products p ON p.id = si.productId
        WHERE s.shopId = :shopId AND s.createdAt BETWEEN :startMillis AND :endMillis
        GROUP BY groupName
        ORDER BY totalRevenuePaise DESC
        LIMIT :limit
        """
    )
    fun observeFamilySalesSummary(
        shopId: String,
        startMillis: Long,
        endMillis: Long,
        limit: Int = 10
    ): Flow<List<com.omdkirana.app.core.domain.GroupSalesSummary>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSale(sale: SaleEntity)

    @Query("SELECT * FROM held_bills WHERE shopId = :shopId ORDER BY updatedAt DESC")
    fun observeHeldBills(shopId: String): Flow<List<HeldBillEntity>>

    @Query("SELECT * FROM held_bills WHERE shopId = :shopId ORDER BY updatedAt DESC")
    suspend fun getHeldBillsOnce(shopId: String): List<HeldBillEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHeldBill(heldBill: HeldBillEntity)

    @Query("DELETE FROM held_bills WHERE id = :heldBillId")
    suspend fun deleteHeldBill(heldBillId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSaleItems(items: List<SaleItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayments(payments: List<PaymentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStockMovements(movements: List<StockMovementEntity>)

    @Query(
        """
        UPDATE products 
        SET stockMillis = stockMillis - :deductMillis,
            stockConflictFlag = CASE WHEN (stockMillis - :deductMillis) < 0 THEN 1 ELSE stockConflictFlag END,
            updatedAt = :now
        WHERE id = :productId
        """
    )
    suspend fun deductProductStock(productId: String, deductMillis: Long, now: Long)

    @Query("SELECT stockMillis FROM products WHERE id = :productId LIMIT 1")
    suspend fun getProductStockMillis(productId: String): Long?

    @Query(
        """
        UPDATE customers 
        SET outstandingPaise = outstandingPaise + :creditAddedPaise,
            totalPurchasesPaise = totalPurchasesPaise + :totalPurchasePaise,
            totalPaymentsPaise = totalPaymentsPaise + :paidPaise,
            updatedAt = :now
        WHERE id = :customerId
        """
    )
    suspend fun updateCustomerTotalsOnSale(
        customerId: String,
        creditAddedPaise: Long,
        totalPurchasePaise: Long,
        paidPaise: Long,
        now: Long
    )

    @Query("SELECT outstandingPaise FROM customers WHERE id = :customerId LIMIT 1")
    suspend fun getCustomerOutstanding(customerId: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomerLedger(entry: CustomerLedgerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncQueueEntry(entry: SyncQueueEntity)

    @Query("UPDATE shops SET nextInvoiceSeq = nextInvoiceSeq + 1, updatedAt = :now WHERE id = :shopId")
    suspend fun incrementShopInvoiceSeq(shopId: String, now: Long)

    /**
     * Atomic checkout transaction:
     * Creates sale, sale items, payment records, stock movements, updates local stock,
     * updates customer ledger if credit is involved, increments invoice sequence,
     * and enqueues sync entry. Rolls back completely if any step fails.
     */
    @Transaction
    suspend fun executeAtomicCheckout(
        sale: SaleEntity,
        items: List<SaleItemEntity>,
        payments: List<PaymentEntity>,
        stockMovements: List<StockMovementEntity>,
        customerLedgerEntry: CustomerLedgerEntity?,
        syncQueueEntry: SyncQueueEntity
    ) {
        val now = sale.createdAt
        insertSale(sale)
        insertSaleItems(items)
        if (payments.isNotEmpty()) {
            insertPayments(payments)
        }
        items.forEach { item ->
            deductProductStock(item.productId, item.quantityMillis, now)
        }
        if (stockMovements.isNotEmpty()) {
            insertStockMovements(stockMovements)
        }
        if (sale.customerId != null) {
            updateCustomerTotalsOnSale(
                customerId = sale.customerId,
                creditAddedPaise = sale.creditAmountPaise,
                totalPurchasePaise = sale.totalAmountPaise,
                paidPaise = sale.paidAmountPaise,
                now = now
            )
            if (customerLedgerEntry != null) {
                insertCustomerLedger(customerLedgerEntry)
            }
        }
        incrementShopInvoiceSeq(sale.shopId, now)
        insertSyncQueueEntry(syncQueueEntry)
    }
}
