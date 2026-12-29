package com.omdkirana.app.core.domain

import com.omdkirana.app.core.common.MoneyUtils
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.database.entity.SaleItemEntity
import com.omdkirana.app.core.database.entity.ShopEntity

enum class UserRole(val key: String) {
    OWNER("OWNER"),
    MANAGER("MANAGER"),
    CASHIER("CASHIER"),
    VIEWER("VIEWER");

    fun canBill(): Boolean = this != VIEWER
    fun canEditStock(): Boolean = this == OWNER || this == MANAGER
    fun canManageDevices(): Boolean = this == OWNER
    fun canViewReports(): Boolean = this == OWNER || this == MANAGER
}

enum class PaymentMethod(val key: String) {
    CASH("CASH"),
    UPI("UPI"),
    CREDIT("CREDIT")
}

enum class StockMovementType(val key: String, val isAddition: Boolean) {
    SALE("SALE", false),
    PURCHASE("PURCHASE", true),
    ADD("ADD", true),
    REDUCE("REDUCE", false),
    CORRECTION("CORRECTION", true),
    DAMAGED("DAMAGED", false),
    EXPIRED("EXPIRED", false)
}

enum class SyncBannerState {
    ALL_SYNCED,
    WAITING_FOR_INTERNET,
    SYNCING_CHANGES,
    BACKUP_REQUIRED
}

data class CartItem(
    val productId: String,
    val name: String,
    val unit: String,
    val unitPricePaise: Long,
    val purchasePricePaise: Long,
    val quantityMillis: Long,
    val discountPaise: Long = 0L,
    val isCustomWalkIn: Boolean = false,
    val masterCatalogId: String? = null
) {
    val grossTotalPaise: Long
        get() = MoneyUtils.computeLineTotalPaise(quantityMillis, unitPricePaise)

    val effectiveDiscountPaise: Long
        get() = discountPaise.coerceIn(0L, grossTotalPaise)

    val lineTotalPaise: Long
        get() = (grossTotalPaise - effectiveDiscountPaise).coerceAtLeast(0L)
}

data class PaymentAllocation(
    val method: PaymentMethod,
    val amountPaise: Long
)

data class CheckoutRequest(
    val shopId: String,
    val userId: String,
    val deviceId: String,
    val customerId: String?,
    val customerName: String,
    val items: List<CartItem>,
    val discountPaise: Long,
    val payments: List<PaymentAllocation>,
    val creditPaise: Long
)

data class InvoiceDetails(
    val shop: ShopEntity,
    val sale: SaleEntity,
    val items: List<SaleItemEntity>,
    val payments: List<PaymentEntity>
)

data class TodayDashboardStats(
    val totalSalesPaise: Long = 0L,
    val billCount: Int = 0,
    val cashReceivedPaise: Long = 0L,
    val upiReceivedPaise: Long = 0L,
    val creditSalesPaise: Long = 0L,
    val estimatedGrossProfitPaise: Long? = null
)

data class PurchaseCartItem(
    val product: com.omdkirana.app.core.database.entity.ProductEntity,
    val quantityMillis: Long,
    val unitCostPaise: Long
) {
    val totalCostPaise: Long
        get() = MoneyUtils.computeLineTotalPaise(quantityMillis, unitCostPaise)
}

data class TopProductSummary(
    val productId: String,
    val productName: String,
    val unit: String,
    val totalQuantityMillis: Long,
    val totalRevenuePaise: Long
)

data class GroupSalesSummary(
    val groupName: String,
    val billCount: Int,
    val totalRevenuePaise: Long
)

data class PeriodSalesSummary(
    val totalSalesPaise: Long = 0L,
    val billCount: Int = 0,
    val cashPaise: Long = 0L,
    val upiPaise: Long = 0L,
    val creditPaise: Long = 0L,
    val estimatedProfitPaise: Long? = null
)
