package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val cipherText: String,
    val iv: String,
    val version: String = E2eeCryptoManager.ENCRYPTION_VERSION
)

class E2eeCryptoManager {

    companion object {
        const val ENCRYPTION_VERSION = "AES-256-GCM-v1"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val LOCAL_KEY_ALIAS = "personachat_e2ee_master_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val IV_LENGTH_BYTES = 12
        private const val PBKDF2_ITERATIONS = 10_000
    }

    private val secureRandom = SecureRandom()

    fun deriveSyncKey(userId: String, passphrase: String): SecretKey {
        val effectiveSecret = if (passphrase.isNotBlank()) passphrase else "personachat-sync-$userId"
        val salt = sha256Bytes("personachat-e2ee-salt-$userId")
        val spec = PBEKeySpec(effectiveSecret.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derivedBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(derivedBytes, "AES")
    }

    fun getOrCreateDeviceHardwareKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(LOCAL_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                LOCAL_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    fun encrypt(plainText: String, userId: String, passphrase: String): EncryptedPayload {
        val key = deriveSyncKey(userId, passphrase)
        val iv = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val encryptedBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            cipherText = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP),
            iv = Base64.encodeToString(iv, Base64.NO_WRAP),
            version = ENCRYPTION_VERSION
        )
    }

    fun decrypt(cipherText: String, ivBase64: String, userId: String, passphrase: String): String {
        return try {
            val key = deriveSyncKey(userId, passphrase)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val encryptedBytes = Base64.decode(cipherText, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encryptedBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            "[Encrypted message - verify sync passphrase]"
        }
    }

    fun computeSafetyFingerprint(userId: String, passphrase: String): String {
        val digest = sha256Bytes("fingerprint:$userId:${passphrase.ifBlank { "default" }}")
        return digest.take(12).joinToString(":") { byte ->
            "%02X".format(byte)
        }
    }

    private fun sha256Bytes(input: String): ByteArray {
        return MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
    }
}
