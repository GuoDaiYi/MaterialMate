package com.materialmate.app.data.backup

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom

/**
 * Encrypted `.mmbak` archive codec (format version 1). Pure Kotlin/JCE so the
 * complete write → read path is covered by JVM unit tests:
 *
 * ```
 * archive := header (50 bytes, plaintext, authenticated as GCM AAD)
 *          | AES-256-GCM(payload) || tag(16 bytes)
 * ```
 *
 * Random 128-bit salt and 96-bit IV are generated for every write; the key is
 * PBKDF2-HMAC-SHA256(passphrase, salt, 120000) → 256 bits. The header also
 * pins the Room schema version. The current schema-16 build accepts its own
 * schema and, after GCM authentication, historical schemas 13-15, which are
 * strictly profile-validated and upgraded by [LegacyBackupMigrator]; all
 * other schema versions are rejected before decryption.
 */
object BackupArchive {

    private const val PAYLOAD_BUFFER = 16 * 1024

    /**
     * Writes an encrypted backup to [out]. Does not close [out] (flushes it).
     * The passphrase is never written to the archive, stored or logged.
     *
     * @throws BackupException.PasswordTooShort when the passphrase violates the policy.
     * @throws BackupException.FileTooLarge when the data exceeds the archive cap.
     */
    fun write(
        snapshot: BackupSnapshot,
        password: CharArray,
        out: OutputStream,
        iterations: Int = BackupFormat.DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom()
    ): BackupHeader {
        BackupPasswords.requireValid(password)
        if (iterations !in BackupFormat.MIN_ITERATIONS..BackupFormat.MAX_ITERATIONS) {
            throw IllegalArgumentException("iterations out of supported range")
        }
        snapshot.validate()

        val salt = BackupCrypto.randomBytes(BackupFormat.SALT_LENGTH, random)
        val iv = BackupCrypto.randomBytes(BackupFormat.IV_LENGTH, random)
        val header = BackupHeader(
            formatVersion = BackupFormat.FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            kdfId = BackupFormat.KDF_PBKDF2_HMAC_SHA256,
            iterations = iterations,
            salt = salt,
            cipherId = BackupFormat.CIPHER_AES_256_GCM,
            iv = iv
        )
        val headerBytes = header.encode()

        var key: ByteArray? = null
        try {
            val derivedKey = BackupCrypto.deriveKey(password, salt, iterations)
            key = derivedKey
            out.write(headerBytes)
            // The sink authenticates the exact header bytes as AAD and appends
            // the GCM tag when the buffered wrapper is closed.
            val sink = BackupCrypto.EncryptingSink(out, derivedKey, iv, headerBytes)
            BufferedOutputStream(sink, PAYLOAD_BUFFER).use { buffered ->
                BackupPayload.write(snapshot, buffered)
            }
            out.flush()
        } finally {
            key?.fill(0)
        }
        return header
    }

    /**
     * Reads and authenticates an archive from [input], returning the snapshot.
     *
     * Decryption is streamed into a private temporary file; that file is only
     * parsed after the GCM tag has been verified, and is always deleted in
     * `finally`. On any failure nothing is returned to the caller and the
     * caller's database has not been touched.
     *
     * @param expectedSchemaVersion Room schema version of the live database;
     *   the archive header and payload must agree with each other and be
     *   either that version or a legacy 13-15 version importable by the
     *   current schema-16 application. Legacy snapshots are returned after
     *   upgrade as schema-16 snapshots.
     * @param tempDirectory where to place the transient decrypted payload
     *   (defaults to `java.io.tmpdir`).
     */
    fun read(
        input: InputStream,
        password: CharArray,
        expectedSchemaVersion: Int,
        tempDirectory: File? = null
    ): BackupSnapshot {
        BackupPasswords.requireValid(password)

        val headerBytes = readUpTo(input, BackupFormat.HEADER_SIZE)
        val header = BackupHeader.parse(headerBytes)
        header.requireSchema(expectedSchemaVersion)

        val plainFile = File.createTempFile("mmbak-restore-", ".payload", tempDirectory)
        try {
            var key: ByteArray? = null
            try {
                val derivedKey = BackupCrypto.deriveKey(password, header.salt, header.iterations)
                key = derivedKey
                FileOutputStream(plainFile).use { fileOut ->
                    BackupCrypto.decrypt(
                        key = derivedKey,
                        iv = header.iv,
                        aad = headerBytes,
                        input = input,
                        out = fileOut,
                        maxPlainBytes = BackupFormat.MAX_BACKUP_BYTES
                    )
                }
            } finally {
                key?.fill(0)
            }
            return FileInputStream(plainFile).use { parsed ->
                // Parse against the header's schema so the header and the
                // authenticated payload must agree on the exact version
                // (prevents mixing a legacy header with a current payload or
                // vice versa). Only after GCM authentication do we upgrade a
                // legacy 13–15 snapshot for the current schema-16 database.
                val raw = BackupPayload.readRaw(parsed, header.schemaVersion)
                if (raw.schemaVersion != header.schemaVersion) {
                    throw BackupException.SchemaMismatch(raw.schemaVersion, header.schemaVersion)
                }
                when {
                    raw.schemaVersion == expectedSchemaVersion -> raw
                    expectedSchemaVersion == LegacyBackupMigrator.CURRENT_SCHEMA_VERSION &&
                        LegacyBackupMigrator.isLegacySchema(raw.schemaVersion) ->
                        LegacyBackupMigrator.upgrade(raw)
                    else -> throw BackupException.SchemaMismatch(raw.schemaVersion, expectedSchemaVersion)
                }
            }
        } finally {
            plainFile.delete()
        }
    }

    /** Reads until [size] bytes are collected or EOF is reached. */
    private fun readUpTo(input: InputStream, size: Int): ByteArray {
        val buffer = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(buffer, offset, size - offset)
            if (read < 0) break
            offset += read
        }
        return if (offset == size) buffer else buffer.copyOf(offset)
    }
}
