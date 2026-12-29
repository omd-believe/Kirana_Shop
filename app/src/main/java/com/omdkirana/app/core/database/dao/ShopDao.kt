package com.omdkirana.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omdkirana.app.core.database.entity.AppSettingsEntity
import com.omdkirana.app.core.database.entity.DeviceEntity
import com.omdkirana.app.core.database.entity.ShopEntity
import com.omdkirana.app.core.database.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ShopDao {

    @Query("SELECT * FROM app_settings WHERE id = 'default' LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 'default' LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM shops WHERE id = :shopId LIMIT 1")
    fun observeShop(shopId: String): Flow<ShopEntity?>

    @Query("SELECT * FROM shops WHERE id = :shopId LIMIT 1")
    suspend fun getShop(shopId: String): ShopEntity?

    @Query("SELECT * FROM shops LIMIT 1")
    suspend fun getFirstShop(): ShopEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShop(shop: ShopEntity)

    @Query("UPDATE shops SET nextInvoiceSeq = nextInvoiceSeq + 1, updatedAt = :now WHERE id = :shopId")
    suspend fun incrementInvoiceSequence(shopId: String, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM users WHERE shopId = :shopId AND isActive = 1 ORDER BY name ASC")
    fun observeUsers(shopId: String): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE id = :userId LIMIT 1")
    suspend fun getUser(userId: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: UserEntity)

    @Query("SELECT * FROM devices WHERE shopId = :shopId ORDER BY registeredAt DESC")
    fun observeDevices(shopId: String): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE id = :deviceId LIMIT 1")
    suspend fun getDevice(deviceId: String): DeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("UPDATE devices SET isRevoked = 1 WHERE id = :deviceId")
    suspend fun revokeDevice(deviceId: String)

    @Query("UPDATE devices SET lastSyncedAt = :timestamp WHERE id = :deviceId")
    suspend fun updateDeviceLastSynced(deviceId: String, timestamp: Long)
}
