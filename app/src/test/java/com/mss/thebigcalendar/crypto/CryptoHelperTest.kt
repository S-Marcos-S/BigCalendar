package com.mss.thebigcalendar.crypto

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class CryptoHelperTest {

    @Test
    fun encryptAndDecryptRoundTripUsesV2Iterations() {
        val plain = """{"activities":[{"id":"1","title":"Meeting"}]}"""
        val password = "correct-horse-battery-staple"

        val encrypted = CryptoHelper.encrypt(plain, password)
        assertTrue(CryptoHelper.isEncrypted(encrypted))

        val envelope = JSONObject(encrypted)
        assertEquals(2, envelope.getInt("v"))
        assertEquals(210_000, envelope.getInt("iter"))

        val decrypted = CryptoHelper.decrypt(encrypted, password)
        assertEquals(plain, decrypted)
    }

    @Test
    fun decryptSupportsLegacyV1TenThousandIterations() {
        val plain = """{"activities":[{"id":"legacy-1","title":"Old backup"}]}"""
        val password = "legacy-password"
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }

        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val tmp = factory.generateSecret(PBEKeySpec(password.toCharArray(), salt, 10_000, 256))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(tmp.encoded, "AES"), GCMParameterSpec(128, iv))
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))

        val enc = Base64.getEncoder()
        val legacyPayload = """{"encrypted":true,"salt":"${enc.encodeToString(salt)}","iv":"${enc.encodeToString(iv)}","ciphertext":"${enc.encodeToString(cipherText)}"}"""

        assertTrue(CryptoHelper.isEncrypted(legacyPayload))
        assertEquals(plain, CryptoHelper.decrypt(legacyPayload, password))
    }

    @Test(expected = RuntimeException::class)
    fun decryptFailsWithWrongPassword() {
        val encrypted = CryptoHelper.encrypt("""{"ok":true}""", "right-password")
        CryptoHelper.decrypt(encrypted, "wrong-password")
    }

    @Test
    fun isEncryptedIgnoresPlainActivityJsonContainingEncryptedSubstring() {
        val falsePositiveRiskJson = """{"activities":[{"title":"Notes about \"encrypted\": true flag","isCompleted":true}]}"""
        assertFalse(CryptoHelper.isEncrypted(falsePositiveRiskJson))
        assertFalse(CryptoHelper.isEncrypted("not json \"encrypted\" true"))
    }
}
