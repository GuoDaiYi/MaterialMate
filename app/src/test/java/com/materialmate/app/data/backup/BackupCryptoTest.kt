package com.materialmate.app.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Low-level JVM checks for the hand-written PBKDF2-HMAC-SHA256 and the
 * AES-256-GCM streaming helpers. No Android framework classes are touched.
 */
class BackupCryptoTest {

    private val salt = ByteArray(16) { (0xA0 + it).toByte() }
    private val iv = ByteArray(12) { (0x10 + it).toByte() }
    private val aad = "authenticated-header".toByteArray()
    private val plaintext = "MaterialMate encrypted backup payload \u4e2d\u6587".toByteArray()

    private fun testKey(iterations: Int = 64): ByteArray =
        BackupCrypto.pbkdf2HmacSha256("unit-test-password".toByteArray(), salt, iterations, 32)

    private fun encrypt(key: ByteArray = testKey(), iv: ByteArray = this.iv, aad: ByteArray = this.aad): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCrypto.EncryptingSink(out, key, iv, aad).use { sink -> sink.write(plaintext) }
        return out.toByteArray()
    }

    @Test
    fun pbkdf2MatchesJdkProviderForShortAndLongKeys() {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val password = "Correct-Horse-Battery-9".toCharArray()
        val passwordBytes = String(password).toByteArray(Charsets.UTF_8)
        val testSalt = ByteArray(16) { (it * 7 + 3).toByte() }
        for (keyBytes in listOf(32, 48, 20)) {
            for (iterations in listOf(1, 2, 1000, 4096)) {
                val expected = factory.generateSecret(
                    PBEKeySpec(password, testSalt, iterations, keyBytes * 8)
                ).encoded
                val actual = BackupCrypto.pbkdf2HmacSha256(passwordBytes, testSalt, iterations, keyBytes)
                assertArrayEquals("iterations=$iterations keyBytes=$keyBytes", expected, actual)
            }
        }
    }

    @Test
    fun derivedKeyIs32BytesDeterministicAndSensitiveToPasswordSaltAndIterations() {
        val first = BackupCrypto.deriveKey("correct-horse-battery-2026".toCharArray(), salt, 120_000)
        val second = BackupCrypto.deriveKey("correct-horse-battery-2026".toCharArray(), salt, 120_000)
        assertEquals(32, first.size)
        assertArrayEquals(first, second)

        val otherPassword = BackupCrypto.deriveKey("correct-horse-battery-2027".toCharArray(), salt, 120_000)
        val otherSalt = BackupCrypto.deriveKey(
            "correct-horse-battery-2026".toCharArray(),
            salt.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() },
            120_000
        )
        val otherIterations = BackupCrypto.deriveKey("correct-horse-battery-2026".toCharArray(), salt, 120_001)
        assertFalse(first.contentEquals(otherPassword))
        assertFalse(first.contentEquals(otherSalt))
        assertFalse(first.contentEquals(otherIterations))
    }

    @Test
    fun encryptingSinkProducesCiphertextWithFullLengthGcmTag() {
        val key = testKey()
        val cipherBytes = encrypt(key)
        assertEquals(plaintext.size + BackupFormat.GCM_TAG_BYTES, cipherBytes.size)
        assertFalse(cipherBytes.contentEquals(plaintext))

        val out = ByteArrayOutputStream()
        val written = BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(cipherBytes), out)
        assertEquals(plaintext.size.toLong(), written)
        assertArrayEquals(plaintext, out.toByteArray())
    }

    @Test
    fun everyCiphertextByteIsAuthenticated() {
        val key = testKey()
        val cipherBytes = encrypt(key)
        for (index in cipherBytes.indices) {
            val tampered = cipherBytes.copyOf()
            tampered[index] = (tampered[index].toInt() xor 0x01).toByte()
            val out = ByteArrayOutputStream()
            val error = runCatching {
                BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(tampered), out)
            }.exceptionOrNull()
            assertTrue("ciphertext byte $index must be authenticated, got $error", error is BackupException.WrongPasswordOrTampered)
        }
    }

    @Test
    fun wrongKeyWrongIvWrongAadAndModifiedTagAllFailWithIndistinguishableError() {
        val key = testKey()
        val cipherBytes = encrypt(key)
        val wrongKey = key.copyOf().also { it[31] = (it[31].toInt() xor 0x80).toByte() }
        val wrongIv = iv.copyOf().also { it[11] = (it[11].toInt() xor 1).toByte() }
        val wrongAad = aad.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val badTag = cipherBytes.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0x40).toByte() }

        val cases = listOf(
            Triple(wrongKey, iv, aad),
            Triple(key, wrongIv, aad),
            Triple(key, iv, wrongAad)
        )
        for ((k, i, a) in cases) {
            val error = runCatching {
                BackupCrypto.decrypt(k, i, a, ByteArrayInputStream(cipherBytes), ByteArrayOutputStream())
            }.exceptionOrNull()
            assertTrue("expected authentication failure, got $error", error is BackupException.WrongPasswordOrTampered)
        }
        val tagError = runCatching {
            BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(badTag), ByteArrayOutputStream())
        }.exceptionOrNull()
        assertTrue(tagError is BackupException.WrongPasswordOrTampered)
    }

    @Test
    fun truncatedOrExtendedCiphertextFailsAuthentication() {
        val key = testKey()
        val cipherBytes = encrypt(key)
        for (length in listOf(0, 1, 15, 16, cipherBytes.size - 17, cipherBytes.size - 16, cipherBytes.size - 1)) {
            if (length < 0) continue
            val error = runCatching {
                BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(cipherBytes.copyOf(length)), ByteArrayOutputStream())
            }.exceptionOrNull()
            assertTrue("length $length should fail, got $error", error is BackupException.WrongPasswordOrTampered)
        }
        val extended = cipherBytes + byteArrayOf(0x00)
        val error = runCatching {
            BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(extended), ByteArrayOutputStream())
        }.exceptionOrNull()
        assertTrue(error is BackupException.WrongPasswordOrTampered)
    }

    @Test
    fun randomIvProducesDifferentCiphertextForTheSamePlaintextAndKey() {
        val key = testKey()
        val first = encrypt(key, iv = ByteArray(12) { 1 })
        val second = encrypt(key, iv = ByteArray(12) { 2 })
        assertFalse(first.contentEquals(second))
        assertArrayEquals(
            plaintext,
            ByteArrayOutputStream().also {
                BackupCrypto.decrypt(key, ByteArray(12) { 2 }, aad, ByteArrayInputStream(second), it)
            }.toByteArray()
        )
    }

    @Test
    fun encryptingSinkEnforcesOutputCap() {
        val key = testKey()
        val error = runCatching {
            BackupCrypto.EncryptingSink(ByteArrayOutputStream(), key, iv, aad, maxCipherBytes = 8).use { sink ->
                sink.write(plaintext)
            }
        }.exceptionOrNull()
        assertTrue(error is BackupException.FileTooLarge)
    }

    @Test
    fun decryptEnforcesPlaintextCap() {
        val key = testKey()
        val cipherBytes = encrypt(key)
        val error = runCatching {
            BackupCrypto.decrypt(key, iv, aad, ByteArrayInputStream(cipherBytes), ByteArrayOutputStream(), maxPlainBytes = 4)
        }.exceptionOrNull()
        assertTrue(error is BackupException.FileTooLarge)
    }

    @Test
    fun passwordEncodingHandlesUnicodeAndIsNotStoredInKey() {
        val chars = "口令-🙂-passphrase".toCharArray()
        val bytes = BackupCrypto.passwordBytes(chars)
        assertArrayEquals("口令-🙂-passphrase".toByteArray(Charsets.UTF_8), bytes)
        val key = BackupCrypto.deriveKey(chars, salt, 100)
        assertEquals(32, key.size)
        assertNotEquals(0, key.count { it.toInt() != 0 })
    }
}
