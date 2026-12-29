package com.omdkirana.app.core.data

import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.database.dao.BusinessDao
import com.omdkirana.app.core.database.dao.CustomerDao
import com.omdkirana.app.core.database.entity.CustomerEntity
import com.omdkirana.app.core.database.entity.CustomerLedgerEntity
import com.omdkirana.app.core.database.entity.PaymentEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

class CustomerRepository(
    private val customerDao: CustomerDao,
    private val businessDao: BusinessDao
) {
    fun observeCustomers(shopId: String): Flow<List<CustomerEntity>> = customerDao.observeCustomers(shopId)

    fun observeCustomersWithOutstanding(shopId: String): Flow<List<CustomerEntity>> =
        customerDao.observeCustomersWithOutstanding(shopId)

    fun observeTotalOutstanding(shopId: String): Flow<Long> = customerDao.observeTotalOutstanding(shopId)

    fun observeCustomerById(customerId: String): Flow<CustomerEntity?> = customerDao.observeCustomerById(customerId)

    fun observeLedger(customerId: String): Flow<List<CustomerLedgerEntity>> = customerDao.observeLedger(customerId)

    suspend fun getCustomerById(customerId: String): CustomerEntity? = customerDao.getCustomerById(customerId)

    suspend fun getLedgerOnce(customerId: String): List<CustomerLedgerEntity> = customerDao.getLedgerOnce(customerId)

    suspend fun saveCustomer(
        shopId: String,
        existingId: String? = null,
        name: String,
        phone: String,
        address: String
    ): CustomerEntity {
        val now = System.currentTimeMillis()
        val existing = existingId?.let { customerDao.getCustomerById(it) }
        val customer = CustomerEntity(
            id = existingId ?: IdGenerator.newUuid(),
            shopId = shopId,
            name = name.trim(),
            phone = phone.trim(),
            address = address.trim(),
            outstandingPaise = existing?.outstandingPaise ?: 0L,
            totalPurchasesPaise = existing?.totalPurchasesPaise ?: 0L,
            totalPaymentsPaise = existing?.totalPaymentsPaise ?: 0L,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        customerDao.upsertCustomer(customer)

        val payload = JSONObject().apply {
            put("id", customer.id)
            put("shopId", customer.shopId)
            put("name", customer.name)
            put("phone", customer.phone)
            put("outstandingPaise", customer.outstandingPaise)
            put("updatedAt", customer.updatedAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = shopId,
                entityType = "CUSTOMER",
                entityId = customer.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
        return customer
    }

    suspend fun recordKhataPayment(
        shopId: String,
        customerId: String,
        amountPaise: Long,
        method: String,
        note: String,
        deviceId: String,
        userId: String
    ) {
        if (amountPaise <= 0L) return
        val customer = customerDao.getCustomerById(customerId) ?: return
        val now = System.currentTimeMillis()
        val paymentId = IdGenerator.newUuid()
        val newBalance = customer.outstandingPaise - amountPaise

        val payment = PaymentEntity(
            id = paymentId,
            shopId = shopId,
            saleId = null,
            customerId = customerId,
            method = method,
            amountPaise = amountPaise,
            note = note.trim(),
            deviceId = deviceId,
            userId = userId,
            createdAt = now
        )

        val ledger = CustomerLedgerEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            customerId = customerId,
            entryType = "PAYMENT_RECEIVED",
            amountPaise = -amountPaise,
            balanceAfterPaise = newBalance,
            referenceId = paymentId,
            paymentMethod = method,
            note = note.trim().ifBlank { "Khata payment ($method)" },
            deviceId = deviceId,
            createdAt = now
        )

        val syncPayload = JSONObject().apply {
            put("id", paymentId)
            put("shopId", shopId)
            put("customerId", customerId)
            put("amountPaise", amountPaise)
            put("method", method)
            put("createdAt", now)
        }.toString()

        val syncEntry = SyncQueueEntity(
            id = paymentId,
            shopId = shopId,
            entityType = "PAYMENT",
            entityId = paymentId,
            operation = "UPSERT",
            payloadJson = syncPayload,
            createdAt = now,
            updatedAt = now
        )

        customerDao.recordKhataPayment(
            customerId = customerId,
            paidPaise = amountPaise,
            payment = payment,
            ledgerEntry = ledger,
            syncQueueEntry = syncEntry
        )
    }
}
