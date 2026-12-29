package com.omdkirana.app.core.data

import android.os.Build
import com.omdkirana.app.core.common.IdGenerator
import com.omdkirana.app.core.database.dao.BusinessDao
import com.omdkirana.app.core.database.dao.ShopDao
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.database.entity.DeviceEntity
import com.omdkirana.app.core.database.entity.ShopEntity
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import com.omdkirana.app.core.database.entity.UserEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONObject

class ShopRepository(
    private val shopDao: ShopDao,
    private val businessDao: BusinessDao
) {
    fun observeSettings(): Flow<AppSettingsEntity?> = shopDao.observeSettings()

    suspend fun getOrCreateSettings(): AppSettingsEntity {
        return shopDao.getSettings() ?: AppSettingsEntity().also {
            shopDao.upsertSettings(it)
        }
    }

    fun observeShop(shopId: String): Flow<ShopEntity?> = shopDao.observeShop(shopId)

    suspend fun getShop(shopId: String): ShopEntity? = shopDao.getShop(shopId)

    suspend fun getDevice(deviceId: String): DeviceEntity? = shopDao.getDevice(deviceId)

    suspend fun linkFirebaseAccountToCurrentUser(firebaseUid: String, email: String) {
        val settings = getOrCreateSettings()
        val existing = shopDao.getUser(settings.currentUserId) ?: return
        shopDao.upsertUser(
            existing.copy(
                firebaseUid = firebaseUid,
                email = email.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    fun observeUsers(shopId: String): Flow<List<UserEntity>> = shopDao.observeUsers(shopId)

    fun observeDevices(shopId: String): Flow<List<DeviceEntity>> = shopDao.observeDevices(shopId)

    suspend fun updateLanguage(languageCode: String) {
        val current = getOrCreateSettings()
        shopDao.upsertSettings(current.copy(languageCode = languageCode, updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateDarkTheme(enabled: Boolean) {
        val current = getOrCreateSettings()
        shopDao.upsertSettings(current.copy(darkThemeEnabled = enabled, updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateAppLock(enabled: Boolean, pinHash: String = "", biometric: Boolean = false) {
        val current = getOrCreateSettings()
        shopDao.upsertSettings(
            current.copy(
                appLockEnabled = enabled,
                appPinHash = pinHash.ifBlank { current.appPinHash },
                biometricEnabled = biometric,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateLastBackup(timestamp: Long) {
        val current = getOrCreateSettings()
        shopDao.upsertSettings(current.copy(lastBackupAt = timestamp, updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateShopProfile(shop: ShopEntity) {
        val updated = shop.copy(updatedAt = System.currentTimeMillis())
        shopDao.upsertShop(updated)
        enqueueShopSync(updated)
    }

    suspend fun completeOnboarding(
        shopName: String,
        ownerName: String,
        phone: String,
        address: String,
        upiId: String,
        deviceName: String,
        languageCode: String
    ): ShopEntity {
        val now = System.currentTimeMillis()
        val existingSettings = getOrCreateSettings()
        val shopId = existingSettings.shopId.ifBlank { IdGenerator.newUuid() }
        val userId = existingSettings.currentUserId.ifBlank { IdGenerator.newUuid() }
        val deviceId = existingSettings.currentDeviceId.ifBlank { IdGenerator.newUuid() }

        val shop = ShopEntity(
            id = shopId,
            name = shopName.trim().ifBlank { "My Kirana Shop" },
            ownerName = ownerName.trim().ifBlank { "Owner" },
            phone = phone.trim(),
            address = address.trim(),
            upiId = upiId.trim(),
            createdAt = now,
            updatedAt = now
        )
        val user = UserEntity(
            id = userId,
            shopId = shopId,
            name = shop.ownerName,
            phone = shop.phone,
            role = "OWNER",
            createdAt = now,
            updatedAt = now
        )
        val device = DeviceEntity(
            id = deviceId,
            shopId = shopId,
            deviceName = deviceName.trim().ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}" },
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            assignedUserId = userId,
            isCurrentDevice = true,
            registeredAt = now
        )
        val settings = existingSettings.copy(
            shopId = shopId,
            currentUserId = userId,
            currentDeviceId = deviceId,
            languageCode = languageCode,
            onboardingCompleted = true,
            updatedAt = now
        )

        shopDao.upsertShop(shop)
        shopDao.upsertUser(user)
        shopDao.upsertDevice(device)
        shopDao.upsertSettings(settings)
        enqueueShopSync(shop)
        enqueueDeviceSync(device)
        return shop
    }

    suspend fun addUser(shopId: String, name: String, phone: String, role: String) {
        val user = UserEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            name = name.trim(),
            phone = phone.trim(),
            role = role
        )
        shopDao.upsertUser(user)
    }

    suspend fun registerAdditionalDevice(shopId: String, deviceName: String, assignedUserId: String) {
        val device = DeviceEntity(
            id = IdGenerator.newUuid(),
            shopId = shopId,
            deviceName = deviceName.trim(),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            assignedUserId = assignedUserId,
            isCurrentDevice = false
        )
        shopDao.upsertDevice(device)
        enqueueDeviceSync(device)
    }

    suspend fun revokeDevice(deviceId: String) {
        shopDao.revokeDevice(deviceId)
    }

    suspend fun getActiveShopId(): String {
        val settings = shopDao.observeSettings().firstOrNull()
        return settings?.shopId?.ifBlank { shopDao.getFirstShop()?.id.orEmpty() }.orEmpty()
    }

    private suspend fun enqueueShopSync(shop: ShopEntity) {
        val payload = JSONObject().apply {
            put("id", shop.id)
            put("name", shop.name)
            put("ownerName", shop.ownerName)
            put("phone", shop.phone)
            put("address", shop.address)
            put("upiId", shop.upiId)
            put("updatedAt", shop.updatedAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = IdGenerator.newUuid(),
                shopId = shop.id,
                entityType = "SHOP",
                entityId = shop.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }

    private suspend fun enqueueDeviceSync(device: DeviceEntity) {
        val payload = JSONObject().apply {
            put("id", device.id)
            put("shopId", device.shopId)
            put("deviceName", device.deviceName)
            put("deviceModel", device.deviceModel)
            put("assignedUserId", device.assignedUserId)
            put("isRevoked", device.isRevoked)
            put("registeredAt", device.registeredAt)
        }.toString()
        businessDao.enqueueSync(
            SyncQueueEntity(
                id = device.id,
                shopId = device.shopId,
                entityType = "DEVICE",
                entityId = device.id,
                operation = "UPSERT",
                payloadJson = payload
            )
        )
    }
}
