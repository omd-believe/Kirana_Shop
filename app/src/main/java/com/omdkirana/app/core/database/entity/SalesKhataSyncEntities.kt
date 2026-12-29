package com.omdkirana.app.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "name"]),
        Index(value = ["shopId", "phone"])
    ]
)
data class CustomerEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val outstandingPaise: Long = 0L,
    val totalPurchasesPaise: Long = 0L,
    val totalPaymentsPaise: Long = 0L,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sales",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "invoiceNumber"], unique = true),
        Index(value = ["customerId"]),
        Index(value = ["createdAt"])
    ]
)
data class SaleEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val invoiceNumber: String,
    val customerId: String? = null,
    val customerNameSnapshot: String = "",
    val subtotalPaise: Long,
    val discountPaise: Long = 0L,
    val totalAmountPaise: Long,
    val paidAmountPaise: Long,
    val creditAmountPaise: Long = 0L,
    val estimatedCostPaise: Long = 0L,
    val hasCompleteCostData: Boolean = false,
    val paymentSummary: String = "CASH", // CASH, UPI, CREDIT, SPLIT
    val deviceId: String = "",
    val userId: String = "",
    val syncStatus: String = "PENDING", // PENDING, SYNCED, FAILED
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sale_items",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["saleId"]),
        Index(value = ["productId"])
    ]
)
data class SaleItemEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val saleId: String,
    val productId: String,
    val productNameSnapshot: String,
    val unitSnapshot: String,
    val quantityMillis: Long,
    val unitPricePaiseSnapshot: Long,
    val purchasePricePaiseSnapshot: Long = 0L,
    val lineTotalPaise: Long
)

@Entity(
    tableName = "payments",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["saleId"]),
        Index(value = ["customerId"]),
        Index(value = ["createdAt"])
    ]
)
data class PaymentEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val saleId: String? = null,
    val customerId: String? = null,
    val method: String, // CASH, UPI, CREDIT
    val amountPaise: Long,
    val note: String = "",
    val deviceId: String = "",
    val userId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "customer_ledger",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["customerId"]),
        Index(value = ["createdAt"])
    ]
)
data class CustomerLedgerEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val customerId: String,
    val entryType: String, // CREDIT_SALE, PAYMENT_RECEIVED
    val amountPaise: Long, // positive for credit added, negative for payment received
    val balanceAfterPaise: Long,
    val referenceId: String = "", // saleId or paymentId
    val paymentMethod: String = "",
    val note: String = "",
    val deviceId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["incurredAt"])
    ]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val title: String,
    val category: String = "General",
    val amountPaise: Long,
    val paymentMethod: String = "CASH",
    val note: String = "",
    val deviceId: String = "",
    val userId: String = "",
    val incurredAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "daily_closings",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["shopId", "dayKey"], unique = true)
    ]
)
data class DailyClosingEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val dayKey: String, // yyyy-MM-dd
    val totalSalesPaise: Long,
    val billCount: Int,
    val cashReceivedPaise: Long,
    val upiReceivedPaise: Long,
    val creditGivenPaise: Long,
    val khataCollectedPaise: Long,
    val expensesPaise: Long,
    val openingCashPaise: Long = 0L,
    val closingCashPaise: Long = 0L,
    val note: String = "",
    val closedByUserId: String = "",
    val closedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sync_queue",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["status", "createdAt"])
    ]
)
data class SyncQueueEntity(
    @PrimaryKey val id: String, // deterministic UUID for idempotency
    val shopId: String,
    val entityType: String, // SALE, PRODUCT, CUSTOMER, PAYMENT, STOCK_MOVEMENT, EXPENSE, PURCHASE, SUPPLIER, SHOP, DEVICE
    val entityId: String,
    val operation: String, // UPSERT, DELETE
    val payloadJson: String,
    val status: String = "PENDING", // PENDING, IN_PROGRESS, SYNCED, FAILED
    val retryCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "audit_logs",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["createdAt"])
    ]
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val userId: String = "",
    val deviceId: String = "",
    val action: String,
    val entityType: String,
    val entityId: String,
    val details: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "held_bills",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["updatedAt"])
    ]
)
data class HeldBillEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val label: String,
    val customerId: String? = null,
    val customerName: String = "",
    val discountPaise: Long = 0L,
    val itemsJson: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
