package com.materialmate.app.data.backup

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Random

/**
 * End-to-end JVM tests of the `.mmbak` archive codec: encryption round trips,
 * wrong passphrase, tampering, truncation, header validation, fresh salt/IV,
 * schema gating and temporary-plaintext hygiene. Only the pure-Kotlin/JCE layer
 * is used here; the Room/SQLite side is covered by the instrumented tests.
 */
class BackupArchiveTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var tempDirectory: File

    @Before
    fun setUp() {
        tempDirectory = temporaryFolder.newFolder("decrypted")
    }

    @After
    fun tearDown() {
        assertEquals("no decrypted payload may be left behind", 0, tempDirectory.listFiles()?.size ?: 0)
    }

    private fun writeArchive(
        snapshot: BackupSnapshot = BackupTestData.typedSnapshot(),
        password: CharArray = BackupTestData.passwordChars,
        iterations: Int = BackupFormat.DEFAULT_ITERATIONS
    ): ByteArray {
        val out = ByteArrayOutputStream()
        BackupArchive.write(snapshot, password, out, iterations)
        return out.toByteArray()
    }

    private fun readArchive(
        bytes: ByteArray,
        password: CharArray = BackupTestData.passwordChars,
        expectedSchema: Int = BackupTestData.SCHEMA
    ): BackupSnapshot = BackupArchive.read(ByteArrayInputStream(bytes), password, expectedSchema, tempDirectory)

    private fun flip(bytes: ByteArray, index: Int): ByteArray = bytes.copyOf().also {
        it[index] = (it[index].toInt() xor 0x01).toByte()
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (start in 0..haystack.size - needle.size) {
            for (i in needle.indices) if (haystack[start + i] != needle[i]) continue@outer
            return true
        }
        return false
    }

    @Test
    fun roundTripPreservesSnapshotAndWritesDocumentedHeader() {
        val snapshot = BackupTestData.typedSnapshot()
        val out = ByteArrayOutputStream()
        val header = BackupArchive.write(snapshot, BackupTestData.passwordChars, out)
        val archive = out.toByteArray()

        assertEquals(BackupFormat.FORMAT_VERSION, header.formatVersion)
        assertEquals(BackupTestData.SCHEMA, header.schemaVersion)
        assertEquals(BackupFormat.KDF_PBKDF2_HMAC_SHA256, header.kdfId)
        assertEquals(BackupFormat.DEFAULT_ITERATIONS, header.iterations)
        assertEquals(16, header.salt.size)
        assertEquals(BackupFormat.CIPHER_AES_256_GCM, header.cipherId)
        assertEquals(12, header.iv.size)
        assertEquals(BackupFormat.HEADER_SIZE, 50)
        assertArrayEquals(header.encode(), archive.copyOfRange(0, BackupFormat.HEADER_SIZE))
        assertEquals(BackupFormat.HEADER_SIZE + 16, BackupFormat.HEADER_SIZE + BackupFormat.GCM_TAG_BYTES)

        val parsed = BackupHeader.parse(archive.copyOfRange(0, BackupFormat.HEADER_SIZE))
        assertEquals(120_000, parsed.iterations)
        assertEquals(BackupTestData.SCHEMA, parsed.schemaVersion)

        val restored = readArchive(archive)
        assertEquals(snapshot, restored)
        // Reading is repeatable (no hidden one-shot state, usable across instances).
        assertEquals(snapshot, readArchive(archive))
    }

    @Test
    fun archiveRoundTripsThroughRealFiles() {
        val snapshot = BackupTestData.typedSnapshot()
        val source = File(temporaryFolder.root, "export.mmbak")
        val header = BackupArchive.write(snapshot, BackupTestData.passwordChars, FileOutputStream(source))
        assertTrue(source.length() > BackupFormat.HEADER_SIZE + BackupFormat.GCM_TAG_BYTES)

        val restored = FileInputStream(source).use { input ->
            BackupArchive.read(input, BackupTestData.passwordChars, BackupTestData.SCHEMA, tempDirectory)
        }
        assertEquals(snapshot, restored)
        assertEquals(header.schemaVersion, restored.schemaVersion)

        // A different "application instance" (fresh stream) restores the same data.
        val second = FileInputStream(source).use { input ->
            BackupArchive.read(input, BackupTestData.passwordChars, BackupTestData.SCHEMA, tempDirectory)
        }
        assertEquals(snapshot, second)
    }

    @Test
    fun emptyMaterialMateLibraryRoundTrips() {
        val snapshot = BackupTestData.emptyLibrarySnapshot()
        assertEquals(snapshot, readArchive(writeArchive(snapshot)))
    }

    @Test
    fun wrongPassphraseFailsWithoutReturningDataAndKeepsArchiveIntact() {
        val archive = writeArchive()
        val wrong = "correct-horse-battery-2027".toCharArray()
        val error = assertThrows(BackupException.WrongPasswordOrTampered::class.java) { readArchive(archive, wrong) }
        assertFalse(error.message!!.contains(String(wrong)))
        assertFalse(error.message!!.contains(BackupTestData.PASSWORD))
        // The original archive is still decryptable with the right passphrase.
        assertEquals(BackupTestData.typedSnapshot(), readArchive(archive))
    }

    @Test
    fun shortOrBlankPassphrasesAreRejectedForWriteAndRead() {
        val out = ByteArrayOutputStream()
        for (bad in listOf("", "1234567", "        ")) {
            assertThrows(BackupException.PasswordTooShort::class.java) {
                BackupArchive.write(BackupTestData.typedSnapshot(), bad.toCharArray(), ByteArrayOutputStream())
            }
            assertThrows(BackupException.PasswordTooShort::class.java) {
                BackupArchive.read(ByteArrayInputStream(ByteArray(0)), bad.toCharArray(), BackupTestData.SCHEMA, tempDirectory)
            }
        }
        assertEquals(0, out.size())
        // Exactly the minimum length is accepted.
        val archive = writeArchive(password = "12345678".toCharArray())
        assertEquals(BackupTestData.typedSnapshot(), readArchive(archive, "12345678".toCharArray()))
        // Two passphrases differing only by a trailing space are different secrets.
        val spaced = writeArchive(password = "12345678 ".toCharArray())
        assertThrows(BackupException.WrongPasswordOrTampered::class.java) { readArchive(spaced, "12345678".toCharArray()) }
        assertEquals(BackupTestData.typedSnapshot(), readArchive(spaced, "12345678 ".toCharArray()))
    }

    @Test
    fun eachWriteUsesFreshRandomSaltAndIvAndProducesDifferentCiphertext() {
        val snapshot = BackupTestData.typedSnapshot()
        val first = ByteArrayOutputStream()
        val second = ByteArrayOutputStream()
        val headerA = BackupArchive.write(snapshot, BackupTestData.passwordChars, first)
        val headerB = BackupArchive.write(snapshot, BackupTestData.passwordChars, second)
        assertFalse(headerA.salt.contentEquals(headerB.salt))
        assertFalse(headerA.iv.contentEquals(headerB.iv))
        val bytesA = first.toByteArray()
        val bytesB = second.toByteArray()
        assertNotEquals(bytesA.size, 0)
        assertEquals(bytesA.size, bytesB.size)
        assertFalse(bytesA.contentEquals(bytesB))
        // Even the ciphertext body differs (not just the header).
        assertFalse(
            bytesA.copyOfRange(BackupFormat.HEADER_SIZE, bytesA.size)
                .contentEquals(bytesB.copyOfRange(BackupFormat.HEADER_SIZE, bytesB.size))
        )
        assertEquals(snapshot, readArchive(bytesA))
        assertEquals(snapshot, readArchive(bytesB))
    }

    @Test
    fun archiveDoesNotContainThePasswordOrPlaintextPayload() {
        val archive = writeArchive()
        val passwordBytes = BackupTestData.PASSWORD.toByteArray(Charsets.UTF_8)
        val markerBytes = "SECRET-PLAINTEXT-MARKER-7f3a".toByteArray(Charsets.UTF_8)
        assertFalse("passphrase must not be stored in the archive", contains(archive, passwordBytes))
        assertFalse("plaintext rows must be encrypted", contains(archive, markerBytes))
        assertFalse("payload magic must not be visible in plaintext", contains(archive, "MMPL".toByteArray()))
        assertFalse("table names must not leak", contains(archive, "sample".toByteArray()))
        // The header itself is not encrypted but must not carry secrets either.
        val header = archive.copyOfRange(0, BackupFormat.HEADER_SIZE)
        assertFalse(contains(header, passwordBytes))
        assertFalse(contains(header, markerBytes))
    }

    @Test
    fun everyHeaderByteTamperFailsAuthenticationOrStructure() {
        val archive = writeArchive(BackupTestData.emptyLibrarySnapshot())
        for (index in 0 until BackupFormat.HEADER_SIZE) {
            val tampered = flip(archive, index)
            val error = runCatching { readArchive(tampered) }.exceptionOrNull()
            assertTrue("tampered header byte $index must fail, got $error", error is BackupException)
            if (index in 17..18 || index in 20..35 || index in 38..49) {
                // Parameter bytes are structurally valid after a one-bit flip;
                // only the GCM authentication of the header-as-AAD catches them.
                assertTrue("header byte $index should fail authentication, got $error", error is BackupException.WrongPasswordOrTampered)
            }
        }
        // The untampered archive still decrypts.
        assertEquals(BackupTestData.emptyLibrarySnapshot(), readArchive(archive))
    }

    @Test
    fun ciphertextAndTagTamperingFailsAuthentication() {
        val archive = writeArchive(BackupTestData.emptyLibrarySnapshot())
        val ciphertextLength = archive.size - BackupFormat.HEADER_SIZE
        assertTrue(ciphertextLength > BackupFormat.GCM_TAG_BYTES)
        val positions = setOf(
            BackupFormat.HEADER_SIZE,
            BackupFormat.HEADER_SIZE + 1,
            BackupFormat.HEADER_SIZE + ciphertextLength / 2,
            archive.size - BackupFormat.GCM_TAG_BYTES - 1,
            archive.size - BackupFormat.GCM_TAG_BYTES,
            archive.size - BackupFormat.GCM_TAG_BYTES + 7,
            archive.size - 2,
            archive.size - 1
        )
        for (index in positions) {
            val error = runCatching { readArchive(flip(archive, index)) }.exceptionOrNull()
            assertTrue("tampered ciphertext byte $index must fail with authentication error, got $error", error is BackupException.WrongPasswordOrTampered)
        }
    }

    @Test
    fun truncatedArchiveAtAnyLengthFails() {
        val archive = writeArchive(BackupTestData.emptyLibrarySnapshot())
        val lengths = LinkedHashSet<Int>()
        lengths.addAll(listOf(0, 1, 7, 8, 9, 20, 49, 50, 51, 55, 56, 57, 58, BackupFormat.HEADER_SIZE + 1))
        lengths.add(archive.size / 2)
        lengths.add(archive.size - BackupFormat.GCM_TAG_BYTES - 1)
        lengths.add(archive.size - BackupFormat.GCM_TAG_BYTES)
        lengths.add(archive.size - 1)
        for (length in lengths) {
            if (length < 0 || length >= archive.size) continue
            val error = runCatching { readArchive(archive.copyOf(length)) }.exceptionOrNull()
            assertTrue("archive truncated to $length bytes must fail, got $error", error is BackupException)
        }
        // Header-only / tag-less files fail authentication rather than yielding an empty snapshot.
        assertTrue(runCatching { readArchive(archive.copyOf(BackupFormat.HEADER_SIZE)) }.exceptionOrNull() is BackupException.WrongPasswordOrTampered)
        // Any extra trailing byte is treated as tampered ciphertext.
        val extended = archive + byteArrayOf(0x00)
        assertTrue(runCatching { readArchive(extended) }.exceptionOrNull() is BackupException.WrongPasswordOrTampered)
    }

    @Test
    fun backupsOutsideTheSupportedSchemaRangeAreRejectedBeforeDecryption() {
        // Current v16 apps accept historical schemas 13–15 (upgraded after GCM
        // authentication; covered by LegacyBackupMigratorTest). Below 13 and
        // above 16 stays rejected before any decryption or upgrade work.
        for (schema in listOf(1, 12, 17, 42)) {
            val archive = writeArchive(BackupTestData.typedSnapshot(schemaVersion = schema))
            val error = assertThrows(BackupException.SchemaMismatch::class.java) {
                readArchive(archive, expectedSchema = 16)
            }
            assertEquals(schema, error.backupSchema)
            assertEquals(16, error.currentSchema)
            assertTrue(error.message!!.contains("v$schema"))
            assertTrue(error.message!!.contains("v16"))
        }

        // The current schema-16 archive is accepted unchanged.
        assertEquals(
            BackupTestData.typedSnapshot(schemaVersion = 16),
            readArchive(writeArchive(BackupTestData.typedSnapshot(schemaVersion = 16)), expectedSchema = 16)
        )
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun nonBackupFilesAreRejectedWithAClearError() {
        for (garbage in listOf(ByteArray(0), "hello".toByteArray(), ByteArray(200) { it.toByte() })) {
            assertThrows(BackupException::class.java) {
                BackupArchive.read(ByteArrayInputStream(garbage), BackupTestData.passwordChars, BackupTestData.SCHEMA, tempDirectory)
            }
        }
    }

    @Test
    fun writeRefusesIterationsBelowTheSecurityFloor() {
        for (iterations in listOf(1, 1000, 119_999, 2_000_001)) {
            assertThrows(IllegalArgumentException::class.java) {
                BackupArchive.write(BackupTestData.typedSnapshot(), BackupTestData.passwordChars, ByteArrayOutputStream(), iterations)
            }
        }
    }

    // ---- authenticated but malformed payloads (defense in depth) ----

    private fun sealRawPayload(payload: ByteArray, headerSchema: Int = BackupTestData.SCHEMA, iterations: Int = BackupFormat.DEFAULT_ITERATIONS): ByteArray {
        val random = java.security.SecureRandom()
        val salt = ByteArray(BackupFormat.SALT_LENGTH).also(random::nextBytes)
        val iv = ByteArray(BackupFormat.IV_LENGTH).also(random::nextBytes)
        val header = BackupHeader(
            BackupFormat.FORMAT_VERSION, headerSchema, BackupFormat.KDF_PBKDF2_HMAC_SHA256,
            iterations, salt, BackupFormat.CIPHER_AES_256_GCM, iv
        )
        val headerBytes = header.encode()
        val key = BackupCrypto.deriveKey(BackupTestData.passwordChars, salt, iterations)
        val out = ByteArrayOutputStream()
        out.write(headerBytes)
        try {
            BackupCrypto.EncryptingSink(out, key, iv, headerBytes).use { it.write(payload) }
        } finally {
            key.fill(0)
        }
        return out.toByteArray()
    }

    @Test
    fun validlyEncryptedNonPayloadFailsAsCorruptedAndCleansTempFile() {
        val archive = sealRawPayload("this is authenticated but not a MaterialMate payload".toByteArray())
        assertThrows(BackupException.Corrupted::class.java) { readArchive(archive) }
    }

    @Test
    fun payloadSchemaVersionIsAlsoCheckedAgainstCurrentSchema() {
        // Header claims the current schema, but the authenticated payload claims another one.
        val payload = BackupPayload.encode(BackupTestData.typedSnapshot(schemaVersion = 17))
        val archive = sealRawPayload(payload, headerSchema = BackupTestData.SCHEMA)
        assertThrows(BackupException.SchemaMismatch::class.java) { readArchive(archive, expectedSchema = BackupTestData.SCHEMA) }
    }

    @Test
    fun payloadWithTrailingBytesFailsEvenWhenEncryptionIsValid() {
        val payload = BackupPayload.encode(BackupTestData.typedSnapshot()) + byteArrayOf(1, 2, 3)
        val archive = sealRawPayload(payload)
        assertThrows(BackupException.Corrupted::class.java) { readArchive(archive) }
    }

    @Test
    fun randomizedSingleByteTamperOfWholeArchiveAlwaysFails() {
        val archive = writeArchive(BackupTestData.typedSnapshot(schemaVersion = BackupTestData.SCHEMA))
        val random = Random(20261216L)
        // Deterministic pseudo-random positions across header and ciphertext:
        // a modified archive must never decrypt to the original snapshot.
        repeat(12) {
            val index = random.nextInt(archive.size)
            val error = runCatching { readArchive(flip(archive, index)) }.exceptionOrNull()
            assertTrue("tampered byte $index must fail, got $error", error is BackupException)
        }
    }
}
