package com.omdkirana.app.cloud

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.omdkirana.app.core.database.entity.SyncQueueEntity
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

data class PullSyncBatch(
    val maxSyncedAt: Long,
    val brands: List<Map<String, Any?>>,
    val families: List<Map<String, Any?>>,
    val products: List<Map<String, Any?>>,
    val barcodes: List<Map<String, Any?>>,
    val customers: List<Map<String, Any?>>,
    val sales: List<Map<String, Any?>>,
    val payments: List<Map<String, Any?>>,
    val expenses: List<Map<String, Any?>>,
    val purchases: List<Map<String, Any?>>,
    val stockMovements: List<Map<String, Any?>>,
    val devices: List<Map<String, Any?>>
)

/**
 * Cloud synchronization gateway backed by Firebase Authentication & Cloud Firestore.
 * Uses deterministic document IDs (shops/{shopId}/{collection}/{entityId}) for idempotent writes.
 * Immutable collections (sales, payments, expenses, purchases, stock_movements) check existence
 * before create so retries never fail with PERMISSION_DENIED or create duplicates.
 */
class FirebaseCloudSyncGateway(private val context: Context) {

    companion object {
        private val IMMUTABLE_COLLECTIONS = setOf(
            "sales", "payments", "expenses", "purchases", "stock_movements"
        )
    }

    fun isFirebaseConfigured(): Boolean {
        return try {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        } catch (_: Exception) {
            false
        }
    }

    fun isUserAuthenticated(): Boolean {
        if (!isFirebaseConfigured()) return false
        return try {
            FirebaseAuth.getInstance().currentUser != null
        } catch (_: Exception) {
            false
        }
    }

    suspend fun pushSyncEntry(entry: SyncQueueEntity): Result<Unit> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase not configured"))
        }
        if (!isUserAuthenticated()) {
            return Result.failure(IllegalStateException("Sign in required for cloud sync"))
        }
        return try {
            val firestore = FirebaseFirestore.getInstance()
            val collectionName = when (entry.entityType) {
                "SALE" -> "sales"
                "PRODUCT" -> "products"
                "PRODUCT_BARCODE" -> "product_barcodes"
                "BRAND" -> "brands"
                "FAMILY" -> "product_families"
                "CUSTOMER" -> "customers"
                "PAYMENT" -> "payments"
                "EXPENSE" -> "expenses"
                "PURCHASE" -> "purchases"
                "STOCK_MOVEMENT" -> "stock_movements"
                "SHOP" -> "shop_meta"
                "DEVICE" -> "devices"
                else -> "other"
            }
            val dataMap = jsonToMap(JSONObject(entry.payloadJson)).toMutableMap()
            dataMap["shopId"] = entry.shopId
            dataMap["_syncOperationId"] = entry.id
            dataMap["_syncedAt"] = System.currentTimeMillis()

            val docRef = firestore.collection("shops")
                .document(entry.shopId)
                .collection(collectionName)
                .document(entry.entityId)

            if (collectionName in IMMUTABLE_COLLECTIONS) {
                // Safe retry: if document already exists on Firestore from an earlier attempt,
                // treat as already synced rather than attempting an update (blocked by security rules).
                val snapshot = docRef.get().await()
                if (!snapshot.exists()) {
                    docRef.set(dataMap).await()
                }
            } else {
                docRef.set(dataMap, SetOptions.merge()).await()
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pullChangesSince(shopId: String, sinceMillis: Long): Result<PullSyncBatch> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase not configured"))
        }
        if (!isUserAuthenticated()) {
            return Result.failure(IllegalStateException("Sign in required"))
        }
        return try {
            val firestore = FirebaseFirestore.getInstance()
            val shopRef = firestore.collection("shops").document(shopId)
            // 60s overlap window handles minor device clock skew; Room deduplicates idempotently.
            val cursor = (sinceMillis - 60_000L).coerceAtLeast(0L)

            suspend fun queryCollection(name: String): List<DocumentSnapshot> {
                return shopRef.collection(name)
                    .whereGreaterThan("_syncedAt", cursor)
                    .orderBy("_syncedAt")
                    .limit(200)
                    .get()
                    .await()
                    .documents
            }

            val brandsDocs = queryCollection("brands")
            val familiesDocs = queryCollection("product_families")
            val productsDocs = queryCollection("products")
            val barcodesDocs = queryCollection("product_barcodes")
            val customersDocs = queryCollection("customers")
            val salesDocs = queryCollection("sales")
            val paymentsDocs = queryCollection("payments")
            val expensesDocs = queryCollection("expenses")
            val purchasesDocs = queryCollection("purchases")
            val movementsDocs = queryCollection("stock_movements")
            val devicesDocs = queryCollection("devices")

            val allDocs = brandsDocs + familiesDocs + productsDocs + barcodesDocs +
                customersDocs + salesDocs + paymentsDocs + expensesDocs +
                purchasesDocs + movementsDocs + devicesDocs

            val maxSynced = allDocs.maxOfOrNull { it.getLong("_syncedAt") ?: 0L } ?: sinceMillis

            Result.success(
                PullSyncBatch(
                    maxSyncedAt = maxOf(sinceMillis, maxSynced),
                    brands = brandsDocs.mapNotNull { it.data },
                    families = familiesDocs.mapNotNull { it.data },
                    products = productsDocs.mapNotNull { it.data },
                    barcodes = barcodesDocs.mapNotNull { it.data },
                    customers = customersDocs.mapNotNull { it.data },
                    sales = salesDocs.mapNotNull { it.data },
                    payments = paymentsDocs.mapNotNull { it.data },
                    expenses = expensesDocs.mapNotNull { it.data },
                    purchases = purchasesDocs.mapNotNull { it.data },
                    stockMovements = movementsDocs.mapNotNull { it.data },
                    devices = devicesDocs.mapNotNull { it.data }
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun jsonToMap(json: JSONObject): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.get(key)
            map[key] = when (value) {
                JSONObject.NULL -> null
                is JSONObject -> jsonToMap(value)
                is JSONArray -> jsonToList(value)
                else -> value
            }
        }
        return map
    }

    private fun jsonToList(arr: JSONArray): List<Any?> {
        val list = mutableListOf<Any?>()
        for (i in 0 until arr.length()) {
            val value = arr.get(i)
            list.add(
                when (value) {
                    JSONObject.NULL -> null
                    is JSONObject -> jsonToMap(value)
                    is JSONArray -> jsonToList(value)
                    else -> value
                }
            )
        }
        return list
    }
}
