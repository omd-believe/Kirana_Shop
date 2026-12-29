package com.omdkirana.app.cloud

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omdkirana.app.core.database.entity.DeviceEntity
import com.omdkirana.app.core.database.entity.ShopEntity
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

/**
 * Manages Firebase Authentication (register, login, logout) and atomic shop-owner bootstrap
 * matching firestore.rules (WriteBatch creating shops/{shopId} and shops/{shopId}/users/{uid}).
 */
class FirebaseAuthManager(private val context: Context) {

    fun isFirebaseConfigured(): Boolean {
        return try {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        } catch (_: Exception) {
            false
        }
    }

    fun currentUser(): FirebaseUser? {
        if (!isFirebaseConfigured()) return null
        return try {
            FirebaseAuth.getInstance().currentUser
        } catch (_: Exception) {
            null
        }
    }

    fun observeAuthUser(): Flow<FirebaseUser?> {
        if (!isFirebaseConfigured()) return flowOf(null)
        return callbackFlow {
            val auth = FirebaseAuth.getInstance()
            val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                trySend(firebaseAuth.currentUser)
            }
            auth.addAuthStateListener(listener)
            trySend(auth.currentUser)
            awaitClose { auth.removeAuthStateListener(listener) }
        }
    }

    suspend fun registerWithEmail(email: String, password: String): Result<FirebaseUser> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase is not configured"))
        }
        val cleanEmail = email.trim()
        require(cleanEmail.isNotEmpty() && password.length >= 6) {
            "Enter a valid email and a password of at least 6 characters"
        }
        return try {
            val authResult = FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(cleanEmail, password)
                .await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Registration succeeded but user is null"))
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loginWithEmail(email: String, password: String): Result<FirebaseUser> {
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("Firebase is not configured"))
        }
        val cleanEmail = email.trim()
        require(cleanEmail.isNotEmpty() && password.isNotEmpty()) {
            "Email and password are required"
        }
        return try {
            val authResult = FirebaseAuth.getInstance()
                .signInWithEmailAndPassword(cleanEmail, password)
                .await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Login succeeded but user is null"))
            Result.success(user)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun signOut() {
        if (!isFirebaseConfigured()) return
        try {
            FirebaseAuth.getInstance().signOut()
        } catch (_: Exception) {
        }
    }

    /**
     * Atomically bootstraps shops/{shopId} and shops/{shopId}/users/{uid} in a single WriteBatch,
     * satisfying firestore.rules owner-bootstrap rules.
     * Note: Does NOT read shops/{shopId} before committing, because security rules deny reads
     * until shops/{shopId}/users/{uid} exists. On PERMISSION_DENIED, verifies whether the
     * current user is already an active member for safe idempotent retry.
     */
    suspend fun bootstrapShopOwner(shop: ShopEntity): Result<Unit> {
        val user = currentUser()
            ?: return Result.failure(IllegalStateException("Sign in required before cloud shop setup"))
        val db = FirebaseFirestore.getInstance()
        val shopRef = db.collection("shops").document(shop.id)
        val userRef = shopRef.collection("users").document(user.uid)

        val now = System.currentTimeMillis()
        val batch = db.batch()
        batch.set(
            shopRef,
            mapOf(
                "id" to shop.id,
                "name" to shop.name,
                "ownerName" to shop.ownerName,
                "ownerUid" to user.uid,
                "phone" to shop.phone,
                "address" to shop.address,
                "upiId" to shop.upiId,
                "createdAt" to shop.createdAt,
                "updatedAt" to now
            )
        )
        batch.set(
            userRef,
            mapOf(
                "id" to user.uid,
                "shopId" to shop.id,
                "name" to shop.ownerName,
                "phone" to shop.phone,
                "email" to user.email.orEmpty(),
                "role" to "OWNER",
                "isActive" to true,
                "createdAt" to now,
                "updatedAt" to now
            )
        )

        return try {
            batch.commit().await()
            Result.success(Unit)
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                // Shop may already exist on server; check if this user is already an active member.
                return try {
                    val memberSnap = userRef.get().await()
                    if (memberSnap.exists() && memberSnap.getBoolean("isActive") == true) {
                        Result.success(Unit)
                    } else {
                        Result.failure(IllegalStateException("Shop already exists in cloud; ask the shop owner to add your account"))
                    }
                } catch (readEx: Exception) {
                    Result.failure(
                        IllegalStateException(
                            "Cloud shop permission denied (${e.code}). Ensure Firestore rules are deployed for project omd-kirana and this shop is not owned by another account.",
                            readEx
                        )
                    )
                }
            }
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun registerDeviceInCloud(shopId: String, device: DeviceEntity): Result<Unit> {
        currentUser()
            ?: return Result.failure(IllegalStateException("Sign in required"))
        return try {
            val db = FirebaseFirestore.getInstance()
            db.collection("shops")
                .document(shopId)
                .collection("devices")
                .document(device.id)
                .set(
                    mapOf(
                        "id" to device.id,
                        "shopId" to shopId,
                        "deviceName" to device.deviceName,
                        "deviceModel" to device.deviceModel,
                        "assignedUserId" to device.assignedUserId,
                        "isRevoked" to device.isRevoked,
                        "registeredAt" to device.registeredAt
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
