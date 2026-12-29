package com.omdkirana.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omdkirana.app.KiranaApplication
import com.omdkirana.app.cloud.FirebaseCloudSyncGateway
import com.omdkirana.app.cloud.PullSyncBatch
import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.database.KiranaDatabase
import com.omdkirana.app.core.database.entity.BrandEntity
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.DeviceEntity
import com.omdkirana.app.core.database.entity.ExpenseEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.ProductBarcodeEntity
import com.omdkirana.app.core.database.entity.ProductEntity
import com.omdkirana.app.core.database.entity.ProductFamilyEntity
import com.omdkirana.app.core.database.entity.PurchaseEntity
import com.omdkirana.app.core.database.entity.PurchaseItemEntity
import com.omdkirana.app.core.database.entity.SaleEntity
import com.omdkirana.app.core.database.entity.SaleItemEntity
import com.omdkirana.app.core.database.entity.StockMovementEntity
import com.omdkirana.app.core.domain.SyncBannerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? KiranaApplication ?: return Result.failure()
        val coordinator = app.container.syncCoordinator
        return coordinator.processPendingBatch()
    }
}

class SyncCoordinator(
    private val context: Context,
    private val database: KiranaDatabase,
    private val cloudGateway: FirebaseCloudSyncGateway
) {
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val cursorPrefs by lazy {
        context.getSharedPreferences("omd_kirana_sync_cursors", Context.MODE_PRIVATE)
    }

    fun getLastPullCursor(shopId: String): Long =
        cursorPrefs.getLong("pull_cursor_$shopId", 0L)

    private fun saveLastPullCursor(shopId: String, timestamp: Long) {
        cursorPrefs.edit().putLong("pull_cursor_$shopId", timestamp).apply()
    }

    fun schedulePeriodicSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "omd_kirana_periodic_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun enqueueImmediateSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "omd_kirana_immediate_sync",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun processPendingBatch(): androidx.work.ListenableWorker.Result {
        if (!isOnline() || !cloudGateway.isFirebaseConfigured() || !cloudGateway.isUserAuthenticated()) {
            return androidx.work.ListenableWorker.Result.retry()
        }
        val shop = database.shopDao().getFirstShop() ?: return androidx.work.ListenableWorker.Result.success()
        val settings = database.shopDao().getSettings()
        val currentDeviceId = settings?.currentDeviceId.orEmpty()
        val businessDao = database.businessDao()

        _isSyncing.value = true
        return try {
            // 1. Push local pending changes
            val batch = businessDao.getPendingSyncBatch(shop.id, batchSize = 50)
            var anyFailed = false
            var permissionDenied = false
            for (entry in batch) {
                val res = cloudGateway.pushSyncEntry(entry)
                if (res.isSuccess) {
                    businessDao.updateSyncStatus(entry.id, "SYNCED", entry.retryCount)
                    if (entry.entityType == "DEVICE") {
                        database.shopDao().updateDeviceLastSynced(entry.entityId, System.currentTimeMillis())
                    }
                } else {
                    anyFailed = true
                    val ex = res.exceptionOrNull()
                    businessDao.updateSyncStatus(
                        entry.id,
                        "FAILED",
                        entry.retryCount + 1,
                        ex?.message.orEmpty()
                    )
                    if (ex is FirebaseFirestoreException &&
                        ex.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    ) {
                        permissionDenied = true
                        break
                    }
                }
            }

            // 2. Pull incremental changes from Firestore since last successful pull
            if (!permissionDenied) {
                val lastCursor = getLastPullCursor(shop.id)
                val pullRes = cloudGateway.pullChangesSince(shop.id, lastCursor)
                if (pullRes.isSuccess) {
                    val pullBatch = pullRes.getOrThrow()
                    applyPulledChanges(shop.id, currentDeviceId, pullBatch)
                    saveLastPullCursor(shop.id, pullBatch.maxSyncedAt)
                } else {
                    anyFailed = true
                }
            }

            // Prune synced entries older than 7 days
            val sevenDaysAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
            businessDao.pruneSyncedEntries(sevenDaysAgo)

            if (anyFailed) androidx.work.ListenableWorker.Result.retry()
            else androidx.work.ListenableWorker.Result.success()
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Validates and applies incoming cloud records into Room inside a single transaction.
     * Room remains the local source of truth; historical financial records are never overwritten,
     * and offline stock conflicts are flagged via stockConflictFlag rather than discarding sales.
     */
    suspend fun applyPulledChanges(
        shopId: String,
        currentDeviceId: String,
        batch: PullSyncBatch
    ) {
        val productDao = database.productDao()
        val saleDao = database.saleDao()
        val customerDao = database.customerDao()
        val businessDao = database.businessDao()
        val shopDao = database.shopDao()

        database.withTransaction {
            // Brands
            batch.brands.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val id = map.str("id").ifBlank { return@forEach }
                val name = map.str("name").ifBlank { return@forEach }
                productDao.upsertBrand(BrandEntity(id = id, shopId = shopId, name = name, createdAt = map.lng("createdAt")))
            }

            // Families
            batch.families.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val id = map.str("id").ifBlank { return@forEach }
                val name = map.str("name").ifBlank { return@forEach }
                val brandId = map.str("brandId").ifBlank { null }
                productDao.upsertFamily(
                    ProductFamilyEntity(id = id, shopId = shopId, brandId = brandId, name = name, createdAt = map.lng("createdAt"))
                )
            }

            // Products (preserve local stock if negative/conflicting; update catalog metadata if newer)
            batch.products.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val id = map.str("id").ifBlank { return@forEach }
                val name = map.str("name").ifBlank { return@forEach }
                val remoteUpdated = map.lng("updatedAt")
                val local = productDao.getProductById(id)
                if (local == null) {
                    productDao.upsertProduct(
                        ProductEntity(
                            id = id,
                            shopId = shopId,
                            name = name,
                            brandId = map.str("brandId"),
                            brandName = map.str("brandName"),
                            familyId = map.str("familyId"),
                            familyName = map.str("familyName"),
                            variantLabel = map.str("variantLabel"),
                            barcode = map.str("barcode"),
                            categoryName = map.str("categoryName"),
                            unit = map.str("unit").ifBlank { "pcs" },
                            purchasePricePaise = map.lng("purchasePricePaise"),
                            sellingPricePaise = map.lng("sellingPricePaise"),
                            stockMillis = map.lng("stockMillis"),
                            minStockMillis = map.lng("minStockMillis", 5000L),
                            description = map.str("description"),
                            isActive = map.bool("isActive", true),
                            updatedAt = remoteUpdated
                        )
                    )
                } else if (remoteUpdated > local.updatedAt) {
                    val remoteStock = map.lng("stockMillis")
                    val hasConflict = local.stockConflictFlag || (local.stockMillis != remoteStock && local.stockMillis < 0L)
                    productDao.upsertProduct(
                        local.copy(
                            name = name,
                            brandId = map.str("brandId"),
                            brandName = map.str("brandName"),
                            familyId = map.str("familyId"),
                            familyName = map.str("familyName"),
                            variantLabel = map.str("variantLabel"),
                            barcode = map.str("barcode"),
                            categoryName = map.str("categoryName"),
                            unit = map.str("unit").ifBlank { local.unit },
                            purchasePricePaise = map.lng("purchasePricePaise"),
                            sellingPricePaise = map.lng("sellingPricePaise"),
                            minStockMillis = map.lng("minStockMillis", local.minStockMillis),
                            description = map.str("description"),
                            isActive = map.bool("isActive", true),
                            stockConflictFlag = hasConflict,
                            updatedAt = remoteUpdated
                        )
                    )
                }
            }

            // Product Barcodes (only if parent product exists locally)
            batch.barcodes.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val id = map.str("id").ifBlank { return@forEach }
                val productId = map.str("productId").ifBlank { return@forEach }
                val barcode = map.str("barcode").ifBlank { return@forEach }
                if (productDao.getProductById(productId) != null) {
                    val existing = productDao.findByBarcodeAnyStatus(shopId, barcode)
                    if (existing == null || existing.id == productId) {
                        productDao.upsertProductBarcode(
                            ProductBarcodeEntity(
                                id = id,
                                shopId = shopId,
                                productId = productId,
                                barcode = barcode,
                                isPrimary = map.bool("isPrimary", false),
                                createdAt = map.lng("createdAt")
                            )
                        )
                    }
                }
            }

            // Customers
            batch.customers.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val id = map.str("id").ifBlank { return@forEach }
                val name = map.str("name").ifBlank { return@forEach }
                val local = customerDao.getCustomerById(id)
                val remoteUpdated = map.lng("updatedAt")
                if (local == null) {
                    customerDao.upsertCustomer(
                        CustomerEntity(
                            id = id,
                            shopId = shopId,
                            name = name,
                            phone = map.str("phone"),
                            address = map.str("address"),
                            outstandingPaise = map.lng("outstandingPaise"),
                            updatedAt = remoteUpdated
                        )
                    )
                } else if (remoteUpdated > local.updatedAt) {
                    customerDao.upsertCustomer(
                        local.copy(
                            name = name,
                            phone = map.str("phone"),
                            updatedAt = remoteUpdated
                        )
                    )
                }
            }

            // Immutable Sales from other devices (never overwrite existing local sale)
            batch.sales.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val saleId = map.str("id").ifBlank { return@forEach }
                if (saleDao.getSaleById(saleId) != null) return@forEach

                val totalAmount = map.lng("totalAmountPaise")
                val paidAmount = map.lng("paidAmountPaise")
                val creditAmount = map.lng("creditAmountPaise")
                val customerId = map.str("customerId").ifBlank { null }
                val createdAt = map.lng("createdAt", System.currentTimeMillis())

                val sale = SaleEntity(
                    id = saleId,
                    shopId = shopId,
                    invoiceNumber = map.str("invoiceNumber"),
                    customerId = customerId,
                    customerNameSnapshot = map.str("customerNameSnapshot"),
                    subtotalPaise = map.lng("subtotalPaise", totalAmount),
                    discountPaise = map.lng("discountPaise", 0L),
                    totalAmountPaise = totalAmount,
                    paidAmountPaise = paidAmount,
                    creditAmountPaise = creditAmount,
                    estimatedCostPaise = map.lng("estimatedCostPaise", 0L),
                    hasCompleteCostData = map.bool("hasCompleteCostData", false),
                    paymentSummary = map.str("paymentSummary").ifBlank { "CASH" },
                    deviceId = map.str("deviceId"),
                    syncStatus = "SYNCED",
                    createdAt = createdAt
                )
                saleDao.insertSale(sale)

                @Suppress("UNCHECKED_CAST")
                val rawItems = (map["items"] as? List<Map<String, Any?>>).orEmpty()
                val saleItems = rawItems.mapIndexed { idx, itemMap ->
                    val prodId = itemMap.str("productId")
                    val qtyMillis = itemMap.lng("quantityMillis")
                    if (prodId.isNotBlank() && qtyMillis > 0L) {
                        saleDao.deductProductStock(prodId, qtyMillis, createdAt)
                    }
                    SaleItemEntity(
                        id = itemMap.str("id").ifBlank { "${saleId}_item_$idx" },
                        shopId = shopId,
                        saleId = saleId,
                        productId = prodId,
                        productNameSnapshot = itemMap.str("name"),
                        unitSnapshot = itemMap.str("unit").ifBlank { "pcs" },
                        quantityMillis = qtyMillis,
                        unitPricePaiseSnapshot = itemMap.lng("unitPricePaise"),
                        purchasePricePaiseSnapshot = itemMap.lng("purchasePricePaise"),
                        lineTotalPaise = itemMap.lng("lineTotalPaise")
                    )
                }
                if (saleItems.isNotEmpty()) saleDao.insertSaleItems(saleItems)

                @Suppress("UNCHECKED_CAST")
                val rawPayments = (map["payments"] as? List<Map<String, Any?>>).orEmpty()
                val paymentEntities = rawPayments.mapIndexed { idx, pMap ->
                    PaymentEntity(
                        id = pMap.str("id").ifBlank { "${saleId}_pay_$idx" },
                        shopId = shopId,
                        saleId = saleId,
                        customerId = customerId,
                        method = pMap.str("method").ifBlank { "CASH" },
                        amountPaise = pMap.lng("amountPaise"),
                        deviceId = sale.deviceId,
                        createdAt = pMap.lng("createdAt", createdAt)
                    )
                }
                if (paymentEntities.isNotEmpty()) saleDao.insertPayments(paymentEntities)

                if (customerId != null && customerDao.getCustomerById(customerId) != null) {
                    saleDao.updateCustomerTotalsOnSale(customerId, creditAmount, totalAmount, paidAmount, createdAt)
                    if (creditAmount > 0L) {
                        val bal = saleDao.getCustomerOutstanding(customerId) ?: creditAmount
                        saleDao.insertCustomerLedger(
                            CustomerLedgerEntity(
                                id = "cl_$saleId",
                                shopId = shopId,
                                customerId = customerId,
                                entryType = "CREDIT_SALE",
                                amountPaise = creditAmount,
                                balanceAfterPaise = bal,
                                referenceId = saleId,
                                paymentMethod = sale.paymentSummary,
                                note = "Bill ${sale.invoiceNumber}",
                                deviceId = sale.deviceId,
                                createdAt = createdAt
                            )
                        )
                    }
                }
            }

            // Standalone Khata Payments
            batch.payments.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val paymentId = map.str("id").ifBlank { return@forEach }
                if (saleDao.getPaymentById(paymentId) != null) return@forEach

                val customerId = map.str("customerId").ifBlank { return@forEach }
                val amount = map.lng("amountPaise")
                val method = map.str("method").ifBlank { "CASH" }
                val createdAt = map.lng("createdAt", System.currentTimeMillis())

                if (amount > 0L && customerDao.getCustomerById(customerId) != null) {
                    customerDao.applyPaymentToCustomer(customerId, amount, createdAt)
                    val newBal = customerDao.getCustomerById(customerId)?.outstandingPaise ?: 0L
                    customerDao.insertPayment(
                        PaymentEntity(
                            id = paymentId,
                            shopId = shopId,
                            saleId = null,
                            customerId = customerId,
                            method = method,
                            amountPaise = amount,
                            createdAt = createdAt
                        )
                    )
                    customerDao.insertLedgerEntry(
                        CustomerLedgerEntity(
                            id = "cl_pay_$paymentId",
                            shopId = shopId,
                            customerId = customerId,
                            entryType = "PAYMENT_RECEIVED",
                            amountPaise = -amount,
                            balanceAfterPaise = newBal,
                            referenceId = paymentId,
                            paymentMethod = method,
                            note = "Khata payment ($method)",
                            createdAt = createdAt
                        )
                    )
                }
            }

            // Expenses
            batch.expenses.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val expId = map.str("id").ifBlank { return@forEach }
                if (businessDao.getExpenseById(expId) != null) return@forEach
                businessDao.insertExpense(
                    ExpenseEntity(
                        id = expId,
                        shopId = shopId,
                        title = map.str("title"),
                        amountPaise = map.lng("amountPaise"),
                        incurredAt = map.lng("incurredAt", System.currentTimeMillis())
                    )
                )
            }

            // Purchases
            batch.purchases.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val purchaseId = map.str("id").ifBlank { return@forEach }
                if (productDao.getPurchaseById(purchaseId) != null) return@forEach
                val purchasedAt = map.lng("purchasedAt", System.currentTimeMillis())
                productDao.insertPurchase(
                    PurchaseEntity(
                        id = purchaseId,
                        shopId = shopId,
                        supplierId = map.str("supplierId"),
                        supplierNameSnapshot = map.str("supplierNameSnapshot"),
                        billNumber = map.str("billNumber"),
                        totalAmountPaise = map.lng("totalAmountPaise"),
                        paidAmountPaise = map.lng("paidAmountPaise"),
                        paymentMethod = map.str("paymentMethod").ifBlank { "CASH" },
                        note = map.str("note"),
                        deviceId = map.str("deviceId"),
                        purchasedAt = purchasedAt
                    )
                )
                @Suppress("UNCHECKED_CAST")
                val rawItems = (map["items"] as? List<Map<String, Any?>>).orEmpty()
                val pItems = rawItems.mapIndexed { idx, itemMap ->
                    PurchaseItemEntity(
                        id = itemMap.str("id").ifBlank { "${purchaseId}_pitem_$idx" },
                        shopId = shopId,
                        purchaseId = purchaseId,
                        productId = itemMap.str("productId"),
                        productNameSnapshot = itemMap.str("productNameSnapshot"),
                        unitSnapshot = itemMap.str("unitSnapshot").ifBlank { "pcs" },
                        quantityMillis = itemMap.lng("quantityMillis"),
                        unitCostPaise = itemMap.lng("unitCostPaise"),
                        totalCostPaise = itemMap.lng("totalCostPaise")
                    )
                }
                if (pItems.isNotEmpty()) productDao.insertPurchaseItems(pItems)
            }

            // Stock Movements
            batch.stockMovements.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val mId = map.str("id").ifBlank { return@forEach }
                if (productDao.getStockMovementById(mId) != null) return@forEach
                productDao.insertStockMovement(
                    StockMovementEntity(
                        id = mId,
                        shopId = shopId,
                        productId = map.str("productId"),
                        productNameSnapshot = map.str("productNameSnapshot"),
                        movementType = map.str("movementType"),
                        quantityDeltaMillis = map.lng("quantityDeltaMillis"),
                        balanceAfterMillis = map.lng("balanceAfterMillis"),
                        referenceId = map.str("referenceId"),
                        note = map.str("note"),
                        deviceId = map.str("deviceId"),
                        createdAt = map.lng("createdAt", System.currentTimeMillis())
                    )
                )
            }

            // Devices
            batch.devices.forEach { map ->
                if (map.str("shopId") != shopId) return@forEach
                val devId = map.str("id").ifBlank { return@forEach }
                shopDao.upsertDevice(
                    DeviceEntity(
                        id = devId,
                        shopId = shopId,
                        deviceName = map.str("deviceName"),
                        deviceModel = map.str("deviceModel"),
                        assignedUserId = map.str("assignedUserId"),
                        isCurrentDevice = (devId == currentDeviceId),
                        isRevoked = map.bool("isRevoked", false),
                        registeredAt = map.lng("registeredAt", System.currentTimeMillis())
                    )
                )
            }
        }
    }

    fun computeBannerState(pendingCount: Int, isSyncingNow: Boolean, lastBackupAt: Long): SyncBannerState {
        if (isSyncingNow) return SyncBannerState.SYNCING_CHANGES
        if (pendingCount > 0 && !isOnline()) return SyncBannerState.WAITING_FOR_INTERNET
        if (!cloudGateway.isFirebaseConfigured() && lastBackupAt == 0L && pendingCount > 0) {
            return SyncBannerState.BACKUP_REQUIRED
        }
        if (pendingCount > 0) return SyncBannerState.WAITING_FOR_INTERNET
        return SyncBannerState.ALL_SYNCED
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

private fun Map<String, Any?>.str(key: String): String =
    (this[key] as? String).orEmpty()

private fun Map<String, Any?>.lng(key: String, default: Long = 0L): Long =
    (this[key] as? Number)?.toLong() ?: default

private fun Map<String, Any?>.bool(key: String, default: Boolean = false): Boolean =
    (this[key] as? Boolean) ?: default
