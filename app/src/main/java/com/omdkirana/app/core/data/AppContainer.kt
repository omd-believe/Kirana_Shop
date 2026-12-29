package com.omdkirana.app.core.data

import android.content.Context
import com.omdkirana.app.backup.BackupManager
import com.omdkirana.app.cloud.FirebaseAuthManager
import com.omdkirana.app.cloud.FirebaseCloudSyncGateway
import com.omdkirana.app.core.database.KiranaDatabase
import com.omdkirana.app.feature.invoice.InvoicePdfGenerator
import com.omdkirana.app.sync.SyncCoordinator

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: KiranaDatabase by lazy { KiranaDatabase.getInstance(appContext) }

    val shopRepository: ShopRepository by lazy {
        ShopRepository(database.shopDao(), database.businessDao())
    }
    val inventoryRepository: InventoryRepository by lazy {
        InventoryRepository(database.productDao(), database.businessDao())
    }
    val salesRepository: SalesRepository by lazy {
        SalesRepository(database.saleDao(), database.shopDao())
    }
    val customerRepository: CustomerRepository by lazy {
        CustomerRepository(database.customerDao(), database.businessDao())
    }
    val businessRepository: BusinessRepository by lazy {
        BusinessRepository(database.businessDao(), database.saleDao())
    }
    val invoicePdfGenerator: InvoicePdfGenerator by lazy {
        InvoicePdfGenerator(appContext)
    }
    val authManager: FirebaseAuthManager by lazy {
        FirebaseAuthManager(appContext)
    }
    val cloudGateway: FirebaseCloudSyncGateway by lazy {
        FirebaseCloudSyncGateway(appContext)
    }
    val syncCoordinator: SyncCoordinator by lazy {
        SyncCoordinator(appContext, database, cloudGateway)
    }
    val backupManager: BackupManager by lazy {
        BackupManager(appContext, database)
    }
}
