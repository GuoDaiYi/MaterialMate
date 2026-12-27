package com.materialmate.app.data.ai

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Abstraction for encrypting/decrypting the user's API key at rest. */
interface AiSecretCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * Hardware/OS-backed AES-256-GCM cipher using `AndroidKeyStore`.
 *
 * Output wire format: `[version=1 (1 byte) | iv (12 bytes) | ciphertext + tag (N + 16 bytes)]`.
 * Works on API 24+ (`minSdk = 24`) with zero third-party dependencies.
 */
class AndroidKeystoreSecretCipher(
    private val alias: String = KEY_ALIAS
) : AiSecretCipher {

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        require(iv.size == IV_LENGTH_BYTES) { "Unexpected GCM IV length: ${iv.size}" }
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(1 + IV_LENGTH_BYTES + encrypted.size).apply {
            this[0] = FORMAT_VERSION
            System.arraycopy(iv, 0, this, 1, IV_LENGTH_BYTES)
            System.arraycopy(encrypted, 0, this, 1 + IV_LENGTH_BYTES, encrypted.size)
        }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 1 + IV_LENGTH_BYTES + TAG_LENGTH_BYTES) { "Corrupt secret payload" }
        require(ciphertext[0] == FORMAT_VERSION) { "Unsupported secret format version" }
        val iv = ciphertext.copyOfRange(1, 1 + IV_LENGTH_BYTES)
        val body = ciphertext.copyOfRange(1 + IV_LENGTH_BYTES, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(TAG_LENGTH_BITS, iv)
        )
        return cipher.doFinal(body)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec, SecureRandom())
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "materialmate_ai_api_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT_VERSION: Byte = 1
        const val IV_LENGTH_BYTES = 12
        const val TAG_LENGTH_BITS = 128
        const val TAG_LENGTH_BYTES = 16
    }
}

/**
 * Local encrypted file store for the user-provided AI API key.
 *
 * Stored in `context.filesDir/ai_secret.bin`:
 * - NEVER stored in Room DB (so `.mmbak` backups never export it).
 * - NEVER stored in plaintext DataStore / SharedPreferences.
 * - Excluded from Android cloud backup & device transfer by `backup_rules.xml` / `data_extraction_rules.xml`.
 */
class AiSecretStore(
    private val secretFile: File,
    private val cipher: AiSecretCipher
) {

    private val lock = Any()

    fun saveApiKey(rawKey: String) {
        synchronized(lock) {
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) {
                clearApiKeyLocked()
                return
            }
            val plaintext = trimmed.toByteArray(Charsets.UTF_8)
            val encrypted = try {
                cipher.encrypt(plaintext)
            } finally {
                plaintext.fill(0)
            }
            val parent = secretFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tempFile = File(secretFile.parentFile, "${secretFile.name}.tmp")
            tempFile.writeBytes(encrypted)
            if (!tempFile.renameTo(secretFile)) {
                secretFile.writeBytes(encrypted)
                tempFile.delete()
            }
        }
    }

    fun loadApiKey(): String {
        synchronized(lock) {
            if (!secretFile.exists()) return ""
            return try {
                val ciphertext = secretFile.readBytes()
                if (ciphertext.isEmpty()) {
                    clearApiKeyLocked()
                    return ""
                }
                val plaintext = cipher.decrypt(ciphertext)
                try {
                    String(plaintext, Charsets.UTF_8).trim()
                } finally {
                    plaintext.fill(0)
                }
            } catch (_: Exception) {
                // Corrupt file or rotated OS keystore key: recover gracefully by clearing it.
                clearApiKeyLocked()
                ""
            }
        }
    }

    fun clearApiKey() {
        synchronized(lock) {
            clearApiKeyLocked()
        }
    }

    private fun clearApiKeyLocked() {
        if (secretFile.exists()) {
            runCatching { secretFile.delete() }
        }
    }
}
