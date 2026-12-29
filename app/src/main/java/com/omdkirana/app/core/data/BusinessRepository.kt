package com.omdkirana.app.core.data

import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.common.TimeUtils
import com.omdkirana.app.core.database.dao.BusinessDao
import com.omdkirana.app.core.database.dao.SaleDao
import com.omdkirana.app.core.database.entity.DailyClosingEntity
import com.omdkirana.app.core.database.entity.ExpenseEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import com.omdkirana.app.core.domain.PaymentMethod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import org.json.JSONObject

class BusinessRepository(
    private val businessDao: BusinessDao,
    private val saleDao: SaleDao
) {
    fun observeExpenses(shopId: String): Flow<List<ExpenseEntity>> = businessDao.observeExpenses(shopId)

    fun observeTodayExpensesTotal(shopId: String): Flow<Long> =
        businessDao.observeExpensesTotalInRange(
            shopId,
            TimeUtils.startOfDayMillis(),
            TimeUtils.endOfDayMillis()
        )

    fun observeDailyClosings(shopId: String): Flow<List<DailyClosingEntity>> =
        businessDao.observeDailyClosings(shopId)

    fun observePendingSyncCount(shopId: String): Flow<Int> =
        businessDao.observePendingSyncCount(shopId)

    suspend fun addExpense(
        shopId: String,
        title: String,
        category: String,
        amountPaise: Long,
        paymentMethod: String,
        note: String,
        deviceId: String,
        userId: String
    ) {
        val now = System.currentTimeMillis()
        val expenseId = IdGenerator.newUuid()
        val expense = ExpenseEntity(
            id = expenseId,
            shopId = shopId,
            title = title.trim(),
            category = category.trim().ifBlank { "General" },
            amountPaise = amountPaise,
            paymentMethod = paymentMethod,
            note = note.trim(),
            deviceId = deviceId,
            userId = userId,
            incurredAt = now
        )
        businessDao.insertExpense(expense)

        val payload = JSONObject().apply {
            put("id", expenseId)
            put("shopId", shopId)
            put("title", expense.title)
            put("amountPaise", expense.amountPaise)
            put("incurredAt", now)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = expenseId,
                shopId = shopId,
                entityType = "EXPENSE",
                entityId = expenseId,
                operation = "UPSERT",
                payloadJson = payload,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun createDailyClosing(
        shopId: String,
        openingCashPaise: Long,
        closingCashPaise: Long,
        note: String,
        userId: String
    ): DailyClosingEntity {
        val now = System.currentTimeMillis()
        val dayKey = TimeUtils.dayKey(now)
        val start = TimeUtils.startOfDayMillis(now)
        val end = TimeUtils.endOfDayMillis(now)

        val sales = saleDao.observeSalesInRange(shopId, start, end).first()
        val payments = saleDao.observePaymentsInRange(shopId, start, end).first()
        val expenses = businessDao.observeExpensesTotalInRange(shopId, start, end).first()

        val cash = payments.filter { it.method == PaymentMethod.CASH.key && it.saleId != null }.sumOf { it.amountPaise }
        val upi = payments.filter { it.method == PaymentMethod.UPI.key && it.saleId != null }.sumOf { it.amountPaise }
        val khataCollected = payments.filter { it.saleId == null }.sumOf { it.amountPaise }
        val creditGiven = sales.sumOf { it.creditAmountPaise }

        val existing = businessDao.getDailyClosing(shopId, dayKey)
        val closing = DailyClosingEntity(
            id = existing?.id ?: IdGenerator.newUuid(),
            shopId = shopId,
            dayKey = dayKey,
            totalSalesPaise = sales.sumOf { it.totalAmountPaise },
            billCount = sales.size,
            cashReceivedPaise = cash,
            upiReceivedPaise = upi,
            creditGivenPaise = creditGiven,
            khataCollectedPaise = khataCollected,
            expensesPaise = expenses,
            openingCashPaise = openingCashPaise,
            closingCashPaise = closingCashPaise,
            note = note.trim(),
            closedByUserId = userId,
            closedAt = now
        )
        businessDao.upsertDailyClosing(closing)
        return closing
    }
}
