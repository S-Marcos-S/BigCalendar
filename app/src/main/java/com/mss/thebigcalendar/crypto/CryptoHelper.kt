package com.mss.thebigcalendar.crypto

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object CryptoHelper {
    private const val LEGACY_ITERATIONS = 10_000
    private const val CURRENT_ITERATIONS = 210_000
    private const val MIN_ALLOWED_ITERATIONS = 1_000
    private const val MAX_ALLOWED_ITERATIONS = 2_000_000
    private const val KEY_LENGTH = 256
    private const val SALT_LENGTH = 16
    private const val IV_LENGTH = 12
    private const val FORMAT_VERSION = 2

    fun encrypt(plainText: String, password: String): String {
        val random = SecureRandom()
        val salt = ByteArray(SALT_LENGTH).also { random.nextBytes(it) }
        val iv = ByteArray(IV_LENGTH).also { random.nextBytes(it) }

        val keyBytes = deriveAesKeyBytes(password, salt, CURRENT_ITERATIONS)
        return try {
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

            val encoder = Base64.getEncoder()
            JSONObject().apply {
                put("encrypted", true)
                put("v", FORMAT_VERSION)
                put("iter", CURRENT_ITERATIONS)
                put("salt", encoder.encodeToString(salt))
                put("iv", encoder.encodeToString(iv))
                put("ciphertext", encoder.encodeToString(cipherText))
            }.toString()
        } catch (e: Exception) {
            throw RuntimeException("Encryption failed", e)
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(encryptedText: String, password: String): String {
        var keyBytes: ByteArray? = null
        return try {
            val json = JSONObject(encryptedText.trim())
            if (!json.optBoolean("encrypted", false)) {
                throw IllegalArgumentException("Payload is not marked as encrypted")
            }
            val salt = json.optString("salt", "").takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing encryption salt")
            val iv = json.optString("iv", "").takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing encryption IV")
            val ciphertext = json.optString("ciphertext", "").takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing ciphertext")

            val iterations = json.optInt("iter", LEGACY_ITERATIONS)
            if (iterations !in MIN_ALLOWED_ITERATIONS..MAX_ALLOWED_ITERATIONS) {
                throw IllegalArgumentException("Unsupported PBKDF2 iteration count: $iterations")
            }

            val decoder = Base64.getDecoder()
            val saltBytes = decoder.decode(salt)
            val ivBytes = decoder.decode(iv)
            val cipherTextBytes = decoder.decode(ciphertext)

            keyBytes = deriveAesKeyBytes(password, saltBytes, iterations)
            val secretKey = SecretKeySpec(keyBytes, "AES")

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, ivBytes))

            val decryptedBytes = cipher.doFinal(cipherTextBytes)
            String(decryptedBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            throw RuntimeException("Decryption failed (verify password)", e)
        } finally {
            keyBytes?.fill(0)
        }
    }

    private fun deriveAesKeyBytes(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val passwordChars = password.toCharArray()
        val spec = PBEKeySpec(passwordChars, salt, iterations, KEY_LENGTH)
        return try {
            val tmp = factory.generateSecret(spec)
            tmp.encoded ?: ByteArray(0)
        } finally {
            passwordChars.fill('\u0000')
            spec.clearPassword()
        }
    }

    /**
     * Checks strictly whether [text] is a valid encrypted JSON envelope rather than
     * matching substrings that may appear inside plain user event titles or descriptions.
     */
    fun isEncrypted(text: String): Boolean {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return false
        return try {
            val json = JSONObject(trimmed)
            json.optBoolean("encrypted", false) &&
                json.optString("salt", "").isNotBlank() &&
                json.optString("iv", "").isNotBlank() &&
                json.optString("ciphertext", "").isNotBlank()
        } catch (_: Exception) {
            false
        }
    }
}

class DecryptionRequiredException(message: String) : Exception(message)
class DecryptionFailedException(message: String) : Exception(message)
