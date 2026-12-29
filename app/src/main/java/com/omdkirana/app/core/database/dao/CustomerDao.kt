package com.omdkirana.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {

    @Query("SELECT * FROM customers WHERE shopId = :shopId AND isActive = 1 ORDER BY name ASC")
    fun observeCustomers(shopId: String): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE shopId = :shopId AND isActive = 1 AND outstandingPaise > 0 ORDER BY outstandingPaise DESC")
    fun observeCustomersWithOutstanding(shopId: String): Flow<List<CustomerEntity>>

    @Query("SELECT COALESCE(SUM(outstandingPaise), 0) FROM customers WHERE shopId = :shopId AND isActive = 1")
    fun observeTotalOutstanding(shopId: String): Flow<Long>

    @Query("SELECT * FROM customers WHERE id = :customerId LIMIT 1")
    fun observeCustomerById(customerId: String): Flow<CustomerEntity?>

    @Query("SELECT * FROM customers WHERE id = :customerId LIMIT 1")
    suspend fun getCustomerById(customerId: String): CustomerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomer(customer: CustomerEntity)

    @Query("SELECT * FROM customer_ledger WHERE customerId = :customerId ORDER BY createdAt DESC LIMIT 200")
    fun observeLedger(customerId: String): Flow<List<CustomerLedgerEntity>>

    @Query("SELECT * FROM customer_ledger WHERE customerId = :customerId ORDER BY createdAt DESC")
    suspend fun getLedgerOnce(customerId: String): List<CustomerLedgerEntity>

    @Query(
        """
        UPDATE customers 
        SET outstandingPaise = outstandingPaise - :paidPaise,
            totalPaymentsPaise = totalPaymentsPaise + :paidPaise,
            updatedAt = :now
        WHERE id = :customerId
        """
    )
    suspend fun applyPaymentToCustomer(customerId: String, paidPaise: Long, now: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(payment: PaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLedgerEntry(entry: CustomerLedgerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncQueueEntry(entry: SyncQueueEntity)

    @Transaction
    suspend fun recordKhataPayment(
        customerId: String,
        paidPaise: Long,
        payment: PaymentEntity,
        ledgerEntry: CustomerLedgerEntity,
        syncQueueEntry: SyncQueueEntity
    ) {
        applyPaymentToCustomer(customerId, paidPaise, payment.createdAt)
        insertPayment(payment)
        insertLedgerEntry(ledgerEntry)
        insertSyncQueueEntry(syncQueueEntry)
    }
}
