package com.materialmate.app.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiSecretStoreTest {

    private class XorFakeCipher : AiSecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray =
            ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor 0x5A).toByte() }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            require(ciphertext.isNotEmpty()) { "empty" }
            return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor 0x5A).toByte() }
        }
    }

    @Test
    fun encryptsAndLoadsApiKeyWithoutPlaintextOnDisk() {
        val tempDir = Files.createTempDirectory("ai_secret_test").toFile()
        try {
            val file = File(tempDir, "ai_secret.bin")
            val store = AiSecretStore(file, XorFakeCipher())
            val sampleKey = "demo-local-only-value-123456"
            store.saveApiKey(sampleKey)

            assertTrue(file.exists())
            val rawDisk = file.readText(Charsets.ISO_8859_1)
            assertFalse("Plaintext must not appear on disk", rawDisk.contains(sampleKey))
            assertEquals(sampleKey, store.loadApiKey())

            store.saveApiKey("   ")
            assertFalse("Blank key must delete file", file.exists())
            assertEquals("", store.loadApiKey())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun recoversCleanlyFromCorruptFile() {
        val tempDir = Files.createTempDirectory("ai_secret_corrupt").toFile()
        try {
            val file = File(tempDir, "ai_secret.bin")
            file.writeBytes(byteArrayOf())
            val store = AiSecretStore(file, XorFakeCipher())
            assertEquals("", store.loadApiKey())
            assertFalse(file.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun masksApiKeysSafely() {
        assertEquals("", maskApiKey(""))
        assertEquals("", maskApiKey("   "))
        assertEquals("••••", maskApiKey("short"))
        assertEquals("123••••7890", maskApiKey("1234567890"))
    }
}
