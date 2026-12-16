package com.materialmate.app.data.backup

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Plaintext, authenticated header of a `.mmbak` file and the constants of
 * format version 1. Pure Kotlin/JVM (no Android types) so it is unit-testable.
 *
 * File layout (all integers big-endian):
 *
 * ```
 * offset  size  field
 *      0     8  magic            "MMBAK5\r\n"
 *      8     2  formatVersion    1
 *     10     4  schemaVersion    Room schema version of the snapshotted db (16 for this build;
 *                                  historical backups 13-15 are accepted for authenticated upgrade)
 *     14     1  kdfId            1 = PBKDF2-HMAC-SHA256
 *     15     4  iterations       120000 (>= MIN_ITERATIONS)
 *     19     1  saltLength       16
 *     20    16  salt             random
 *     36     1  cipherId         1 = AES-256-GCM
 *     37     1  ivLength         12
 *     38    12  iv               random
 *     50     n  ciphertext       AES-256-GCM(plaintext payload) || 16-byte tag
 * ```
 *
 * The 50 header bytes are used verbatim as AES-GCM additional authenticated
 * data (AAD), so changing any header byte invalidates the tag in addition to
 * the structural checks below.
 */
object BackupFormat {
    const val MIN_PASSWORD_LENGTH = 8

    /** ASCII "MMBAK5\r\n" — an 8-byte versioned file signature. */
    val MAGIC: ByteArray = byteArrayOf(
        'M'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte(), 'A'.code.toByte(),
        'K'.code.toByte(), '5'.code.toByte(), 0x0D, 0x0A
    )

    const val FORMAT_VERSION = 1
    const val KDF_PBKDF2_HMAC_SHA256 = 1
    const val CIPHER_AES_256_GCM = 1

    const val SALT_LENGTH = 16
    const val IV_LENGTH = 12
    const val KEY_LENGTH_BYTES = 32
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = GCM_TAG_BITS / 8

    /** OWASP-era floor kept intentionally conservative for API 24 devices. */
    const val DEFAULT_ITERATIONS = 120_000
    const val MIN_ITERATIONS = 120_000
    const val MAX_ITERATIONS = 2_000_000

    const val HEADER_SIZE = 8 + 2 + 4 + 1 + 4 + 1 + SALT_LENGTH + 1 + 1 + IV_LENGTH

    /** Hard cap for a `.mmbak` file (ciphertext) as well as for decrypted payload bytes. */
    const val MAX_BACKUP_BYTES: Long = 32L * 1024 * 1024
}

/** Parsed header fields. Byte arrays are copied on construction/access where it matters. */
class BackupHeader(
    val formatVersion: Int,
    val schemaVersion: Int,
    val kdfId: Int,
    val iterations: Int,
    val salt: ByteArray,
    val cipherId: Int,
    val iv: ByteArray
) {
    /** Serializes the header; the returned bytes are also the AAD for the payload cipher. */
    fun encode(): ByteArray {
        val buffer = ByteBuffer.allocate(BackupFormat.HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        buffer.put(BackupFormat.MAGIC)
        buffer.putShort(formatVersion.toShort())
        buffer.putInt(schemaVersion)
        buffer.put(kdfId.toByte())
        buffer.putInt(iterations)
        buffer.put(salt.size.toByte())
        buffer.put(salt)
        buffer.put(cipherId.toByte())
        buffer.put(iv.size.toByte())
        buffer.put(iv)
        return buffer.array()
    }

    /**
     * Rejects backups that cannot be imported by a database at
     * [expectedSchemaVersion]. The current schema-16 application also accepts
     * historical schemas 13, 14 and 15 for authenticated upgrade; every other
     * version mismatch is rejected with [BackupException.SchemaMismatch].
     */
    fun requireSchema(expectedSchemaVersion: Int) {
        if (!LegacyBackupMigrator.isAcceptedSchema(schemaVersion, expectedSchemaVersion)) {
            throw BackupException.SchemaMismatch(schemaVersion, expectedSchemaVersion)
        }
    }

    companion object {
        /**
         * Parses and structurally validates a (possibly truncated) header prefix.
         * Throws [BackupException] subclasses; never returns a partially valid header.
         */
        fun parse(bytes: ByteArray): BackupHeader {
            val magic = BackupFormat.MAGIC
            if (bytes.size < magic.size) {
                val isMagicPrefix = bytes.indices.all { bytes[it] == magic[it] }
                if (isMagicPrefix) throw BackupException.Corrupted("文件头不完整")
                throw BackupException.NotABackupFile()
            }
            for (i in magic.indices) {
                if (bytes[i] != magic[i]) throw BackupException.NotABackupFile()
            }
            if (bytes.size < BackupFormat.HEADER_SIZE) throw BackupException.Corrupted("文件头不完整")

            val buffer = ByteBuffer.wrap(bytes, 0, BackupFormat.HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
            buffer.position(magic.size)

            val formatVersion = buffer.short.toInt() and 0xFFFF
            if (formatVersion != BackupFormat.FORMAT_VERSION) {
                throw BackupException.UnsupportedBackup("备份格式版本 $formatVersion 不受支持，请升级应用后再导入")
            }
            val schemaVersion = buffer.int
            if (schemaVersion <= 0) throw BackupException.Corrupted("备份的数据库版本无效")

            val kdfId = buffer.get().toInt() and 0xFF
            if (kdfId != BackupFormat.KDF_PBKDF2_HMAC_SHA256) {
                throw BackupException.UnsupportedBackup("不支持的密钥派生算法（$kdfId）")
            }
            val iterations = buffer.int
            if (iterations < BackupFormat.MIN_ITERATIONS || iterations > BackupFormat.MAX_ITERATIONS) {
                throw BackupException.UnsupportedBackup("不支持的密钥派生轮数（$iterations）")
            }
            val saltLength = buffer.get().toInt() and 0xFF
            if (saltLength != BackupFormat.SALT_LENGTH) {
                throw BackupException.Corrupted("盐长度异常（$saltLength）")
            }
            val salt = ByteArray(saltLength)
            buffer.get(salt)

            val cipherId = buffer.get().toInt() and 0xFF
            if (cipherId != BackupFormat.CIPHER_AES_256_GCM) {
                throw BackupException.UnsupportedBackup("不支持的加密算法（$cipherId）")
            }
            val ivLength = buffer.get().toInt() and 0xFF
            if (ivLength != BackupFormat.IV_LENGTH) {
                throw BackupException.Corrupted("IV 长度异常（$ivLength）")
            }
            val iv = ByteArray(ivLength)
            buffer.get(iv)

            return BackupHeader(formatVersion, schemaVersion, kdfId, iterations, salt, cipherId, iv)
        }
    }
}
