package com.omdkirana.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omdkirana.app.core.database.entity.AuditLogEntity
import com.omdkirana.app.core.database.entity.DailyClosingEntity
import com.omdkirana.app.core.database.entity.ExpenseEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BusinessDao {

    // Expenses
    @Query("SELECT * FROM expenses WHERE shopId = :shopId ORDER BY incurredAt DESC LIMIT 200")
    fun observeExpenses(shopId: String): Flow<List<ExpenseEntity>>

    @Query("SELECT COALESCE(SUM(amountPaise), 0) FROM expenses WHERE shopId = :shopId AND incurredAt BETWEEN :startMillis AND :endMillis")
    fun observeExpensesTotalInRange(shopId: String, startMillis: Long, endMillis: Long): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: ExpenseEntity)

    @Query("SELECT * FROM expenses WHERE id = :expenseId LIMIT 1")
    suspend fun getExpenseById(expenseId: String): ExpenseEntity?

    // Daily Closing
    @Query("SELECT * FROM daily_closings WHERE shopId = :shopId ORDER BY dayKey DESC LIMIT 60")
    fun observeDailyClosings(shopId: String): Flow<List<DailyClosingEntity>>

    @Query("SELECT * FROM daily_closings WHERE shopId = :shopId AND dayKey = :dayKey LIMIT 1")
    suspend fun getDailyClosing(shopId: String, dayKey: String): DailyClosingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyClosing(closing: DailyClosingEntity)

    // Sync Queue
    @Query("SELECT COUNT(*) FROM sync_queue WHERE shopId = :shopId AND status IN ('PENDING', 'FAILED')")
    fun observePendingSyncCount(shopId: String): Flow<Int>

    @Query("SELECT * FROM sync_queue WHERE shopId = :shopId AND status IN ('PENDING', 'FAILED') ORDER BY createdAt ASC LIMIT :batchSize")
    suspend fun getPendingSyncBatch(shopId: String, batchSize: Int = 50): List<SyncQueueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueSync(entry: SyncQueueEntity)

    @Query("UPDATE sync_queue SET status = :status, retryCount = :retryCount, lastError = :error, updatedAt = :now WHERE id = :id")
    suspend fun updateSyncStatus(
        id: String,
        status: String,
        retryCount: Int,
        error: String = "",
        now: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM sync_queue WHERE status = 'SYNCED' AND updatedAt < :olderThanMillis")
    suspend fun pruneSyncedEntries(olderThanMillis: Long)

    // Audit Logs
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(log: AuditLogEntity)

    @Query("SELECT * FROM audit_logs WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 100")
    fun observeAuditLogs(shopId: String): Flow<List<AuditLogEntity>>
}
