package com.omdkirana.app.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "shops")
data class ShopEntity(
    @PrimaryKey val id: String,
    val name: String,
    val ownerName: String,
    val phone: String,
    val address: String = "",
    val upiId: String = "",
    val invoicePrefix: String = "OMD",
    val invoiceFooter: String = "",
    val nextInvoiceSeq: Long = 1L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "users",
    indices = [
        Index(value = ["shopId"]),
        Index(value = ["phone"])
    ]
)
data class UserEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val phone: String,
    val email: String = "",
    val role: String = "OWNER", // OWNER, MANAGER, CASHIER, VIEWER
    val firebaseUid: String = "",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "devices",
    indices = [Index(value = ["shopId"])]
)
data class DeviceEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val deviceName: String,
    val deviceModel: String = "",
    val assignedUserId: String = "",
    val isCurrentDevice: Boolean = false,
    val isRevoked: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val registeredAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: String = "default",
    val shopId: String = "",
    val currentUserId: String = "",
    val currentDeviceId: String = "",
    val languageCode: String = "en", // en, mr, hi
    val darkThemeEnabled: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appPinHash: String = "",
    val biometricEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val autoSyncEnabled: Boolean = true,
    val lastBackupAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)
