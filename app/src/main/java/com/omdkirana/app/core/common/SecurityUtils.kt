package com.omdkirana.app.core.common

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object SecurityUtils {
    private const val PREFIX = "pbkdf2"
    private const val ITERATIONS = 65536
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    fun hashPin(pin: String): String {
        val salt = ByteArray(SALT_BYTES).apply { SecureRandom().nextBytes(this) }
        val hash = pbkdf2(pin.trim(), salt)
        return "$PREFIX$${salt.toHex()}$${hash.toHex()}"
    }

    fun verifyPin(pin: String, storedHash: String): Boolean {
        if (storedHash.isBlank()) return true
        val trimmedPin = pin.trim()
        return if (storedHash.startsWith("$PREFIX$")) {
            val parts = storedHash.split("$")
            if (parts.size != 3) return false
            val salt = parts[1].fromHex() ?: return false
            val expected = parts[2].fromHex() ?: return false
            val actual = pbkdf2(trimmedPin, salt)
            MessageDigest.isEqual(actual, expected)
        } else {
            // Legacy SHA-256 fallback
            val digest = MessageDigest.getInstance("SHA-256")
            val legacy = digest.digest(trimmedPin.toByteArray(Charsets.UTF_8)).toHex()
            MessageDigest.isEqual(legacy.toByteArray(), storedHash.toByteArray())
        }
    }

    private fun pbkdf2(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.fromHex(): ByteArray? {
        if (length % 2 != 0) return null
        return try {
            ByteArray(length / 2) { i ->
                substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
