package com.materialmate.app.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** JVM checks for the plaintext header layout, structural validation and version gate. */
class BackupFormatTest {

    private fun header(
        formatVersion: Int = BackupFormat.FORMAT_VERSION,
        schemaVersion: Int = BackupTestData.SCHEMA,
        kdfId: Int = BackupFormat.KDF_PBKDF2_HMAC_SHA256,
        iterations: Int = BackupFormat.DEFAULT_ITERATIONS,
        salt: ByteArray = ByteArray(16) { it.toByte() },
        cipherId: Int = BackupFormat.CIPHER_AES_256_GCM,
        iv: ByteArray = ByteArray(12) { (it + 1).toByte() }
    ) = BackupHeader(formatVersion, schemaVersion, kdfId, iterations, salt, cipherId, iv).encode()

    private fun replaceInt(bytes: ByteArray, offset: Int, value: Int): ByteArray =
        bytes.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN).putInt(offset, value) }

    @Test
    fun headerLayoutMatchesDocumentedOffsetsAndRoundTrips() {
        val bytes = header()
        assertEquals(50, BackupFormat.HEADER_SIZE)
        assertEquals(50, bytes.size)
        assertArrayEquals(BackupFormat.MAGIC, bytes.copyOfRange(0, 8))
        // formatVersion @8 (2 bytes), schemaVersion @10 (4), kdf @14, iterations @15 (4), saltLen @19, salt @20..35
        assertEquals(1, ByteBuffer.wrap(bytes).getShort(8).toInt())
        assertEquals(BackupTestData.SCHEMA, ByteBuffer.wrap(bytes).getInt(10))
        assertEquals(1, bytes[14].toInt())
        assertEquals(120_000, ByteBuffer.wrap(bytes).getInt(15))
        assertEquals(16, bytes[19].toInt())
        assertArrayEquals(ByteArray(16) { it.toByte() }, bytes.copyOfRange(20, 36))
        assertEquals(1, bytes[36].toInt())
        assertEquals(12, bytes[37].toInt())
        assertArrayEquals(ByteArray(12) { (it + 1).toByte() }, bytes.copyOfRange(38, 50))

        val parsed = BackupHeader.parse(bytes)
        assertEquals(BackupFormat.FORMAT_VERSION, parsed.formatVersion)
        assertEquals(BackupTestData.SCHEMA, parsed.schemaVersion)
        assertEquals(BackupFormat.KDF_PBKDF2_HMAC_SHA256, parsed.kdfId)
        assertEquals(120_000, parsed.iterations)
        assertArrayEquals(ByteArray(16) { it.toByte() }, parsed.salt)
        assertEquals(BackupFormat.CIPHER_AES_256_GCM, parsed.cipherId)
        assertArrayEquals(ByteArray(12) { (it + 1).toByte() }, parsed.iv)
        assertArrayEquals(bytes, parsed.encode())
    }

    @Test
    fun everyHeaderByteMustMatchTheExpectedStructure() {
        val original = header()
        for (index in original.indices) {
            val tampered = original.copyOf()
            tampered[index] = (tampered[index].toInt() xor 0x01).toByte()
            val error = runCatching {
                BackupHeader.parse(tampered).requireSchema(BackupTestData.SCHEMA)
            }.exceptionOrNull()
            if (index in 17..18 || index in 20..35 || index in 38..49) {
                // Flipping a low bit inside the low iteration bytes, salt or IV only
                // yields another structurally valid header; authenticity is enforced
                // by the GCM AAD binding (covered by BackupArchiveTest).
                // (Bytes 15..16 are the high bytes of 120000; flipping them leaves
                // the supported range, so the structural bounds catch those.)
                assertTrue("parameter byte $index should still parse structurally", error == null)
            } else {
                assertTrue("header byte $index must be rejected, got $error", error is BackupException)
            }
        }
    }

    @Test
    fun wrongMagicIsNotABackupFile() {
        assertThrows(BackupException.NotABackupFile::class.java) { BackupHeader.parse("not a backup at all, just some text padding padding".toByteArray()) }
        val changed = header()
        changed[0] = 'X'.code.toByte()
        assertThrows(BackupException.NotABackupFile::class.java) { BackupHeader.parse(changed) }
    }

    @Test
    fun unsupportedFormatVersionIsRejectedExplicitly() {
        val error = assertThrows(BackupException.UnsupportedBackup::class.java) {
            BackupHeader.parse(header(formatVersion = 2))
        }
        assertTrue(error.message!!.contains("格式版本"))
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(formatVersion = 0)) }
    }

    @Test
    fun schemaVersionMismatchIsReportedWithBothVersions() {
        // The current schema-16 application also accepts historical schemas
        // 13–15 (they are authenticated first and then upgraded).
        for (legacy in 13..15) {
            BackupHeader.parse(header(schemaVersion = legacy)).requireSchema(16)
        }
        // Schemas below 13 and above 16 remain rejected with both versions in the message.
        val older = BackupHeader.parse(header(schemaVersion = 12))
        val error = assertThrows(BackupException.SchemaMismatch::class.java) { older.requireSchema(16) }
        assertEquals(12, error.backupSchema)
        assertEquals(16, error.currentSchema)
        assertTrue(error.message!!.contains("v12"))
        assertTrue(error.message!!.contains("v16"))
        val newer = BackupHeader.parse(header(schemaVersion = 17))
        val newerError = assertThrows(BackupException.SchemaMismatch::class.java) { newer.requireSchema(16) }
        assertEquals(17, newerError.backupSchema)
        assertEquals(16, newerError.currentSchema)
        assertTrue(newerError.message!!.contains("v17"))
        assertTrue(newerError.message!!.contains("v16"))
        // Accepting the current schema must not throw.
        BackupHeader.parse(header(schemaVersion = 16)).requireSchema(16)
        // Legacy schemas are only accepted by the current schema-16 target;
        // a hypothetical older target still rejects a newer backup.
        assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupHeader.parse(header(schemaVersion = 15)).requireSchema(14)
        }
        val nonPositive = header(schemaVersion = 0)
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(nonPositive) }
    }

    @Test
    fun kdfAndCipherArePinned() {
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(kdfId = 2)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(kdfId = 0)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(cipherId = 2)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(cipherId = 0)) }
    }

    @Test
    fun iterationBoundsAreEnforced() {
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(iterations = 119_999)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(iterations = 0)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(iterations = -1)) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(header(iterations = 2_000_001)) }
        assertEquals(120_000, BackupHeader.parse(header(iterations = 120_000)).iterations)
        assertEquals(2_000_000, BackupHeader.parse(header(iterations = 2_000_000)).iterations)
    }

    @Test
    fun saltAndIvLengthsArePinned() {
        val shortSalt = header().also { it[19] = 15 }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(shortSalt) }
        val longSalt = header().also { it[19] = 17 }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(longSalt) }
        val longIv = header().also { it[37] = 11 }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(longIv) }
    }

    @Test
    fun everyTruncatedHeaderPrefixFailsWithABackupException() {
        val full = header()
        for (length in 0 until full.size) {
            val error = runCatching { BackupHeader.parse(full.copyOf(length)) }.exceptionOrNull()
            assertTrue("truncated header of $length bytes must fail, got $error", error is BackupException)
        }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(full.copyOf(20)) }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(ByteArray(0)) }
        assertThrows(BackupException.Corrupted::class.java) { BackupHeader.parse(BackupFormat.MAGIC.copyOfRange(0, 5)) }
    }

    @Test
    fun replacingRawFieldsWithOtherValuesIsStillCaughtStructurallyOrByVersion() {
        val original = header()
        val changedIterations = replaceInt(original, 15, 100_000)
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupHeader.parse(changedIterations) }
        val changedSchema = replaceInt(original, 10, BackupTestData.SCHEMA + 1)
        assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupHeader.parse(changedSchema).requireSchema(BackupTestData.SCHEMA)
        }
        // A header rewritten to look like a legacy schema is still not accepted
        // by the payload/archive layer unless its GCM tag authenticates it.
        val changedToLegacy = replaceInt(original, 10, 15)
        assertEquals(15, BackupHeader.parse(changedToLegacy).schemaVersion)
        val changedMagic = original.copyOf().also { it[7] = 0 }
        assertThrows(BackupException.NotABackupFile::class.java) { BackupHeader.parse(changedMagic) }
    }
}
