package com.materialmate.app.data.backup

import java.io.OutputStream
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure JCE crypto for the local backup format (no Android imports, runs on a
 * desktop JVM and on API 24+):
 *
 * - PBKDF2-HMAC-SHA256 is implemented by hand on top of `Mac("HmacSHA256")`
 *   because `SecretKeyFactory("PBKDF2WithHmacSHA256")` only exists from API 26.
 *   It follows RFC 8018 §5.2 and produces the same bytes as the JDK provider.
 * - Encryption is AES-256-GCM with a 96-bit IV and a 128-bit tag. JCE appends
 *   the tag to the ciphertext, so every ciphertext byte is authenticated.
 * - Streaming is done with explicit [Cipher.update] / [Cipher.doFinal] calls
 *   instead of `CipherInputStream`, because the latter is known to swallow
 *   `AEADBadTagException` on close on several providers. Callers decrypt into a
 *   temporary file and only trust it after [decrypt] has returned normally.
 */
object BackupCrypto {

    const val HMAC_SHA256 = "HmacSHA256"
    const val AES_GCM = "AES/GCM/NoPadding"
    const val AES = "AES"
    private const val BUFFER_SIZE = 16 * 1024
    private const val HMAC_OUTPUT_BYTES = 32

    fun randomBytes(length: Int, random: SecureRandom = SecureRandom()): ByteArray {
        val bytes = ByteArray(length)
        random.nextBytes(bytes)
        return bytes
    }

    /** UTF-8 bytes of a char array without creating an intermediate String. */
    fun passwordBytes(password: CharArray): ByteArray {
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val buffer = encoder.encode(CharBuffer.wrap(password))
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return bytes
    }

    /** Derives the 256-bit archive key. The caller owns (and should zero) the returned array. */
    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val passwordBytes = passwordBytes(password)
        try {
            return pbkdf2HmacSha256(passwordBytes, salt, iterations, BackupFormat.KEY_LENGTH_BYTES)
        } finally {
            passwordBytes.fill(0)
        }
    }

    /**
     * RFC 8018 PBKDF2 with PRF HMAC-SHA256.
     *
     * @param iterations must be >= 1; the archive layer enforces the >= 120000 policy.
     * @param keyLengthBytes derived key length in bytes (32 for the archive key).
     */
    fun pbkdf2HmacSha256(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int
    ): ByteArray {
        require(iterations >= 1) { "iterations must be positive" }
        require(keyLengthBytes in 1..(1 shl 20)) { "invalid derived key length" }

        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(password, HMAC_SHA256))
        val hLen = mac.macLength
        check(hLen == HMAC_OUTPUT_BYTES) { "unexpected HmacSHA256 output length: $hLen" }

        val blocks = (keyLengthBytes + hLen - 1) / hLen
        val derived = ByteArray(blocks * hLen)
        val t = ByteArray(hLen)
        val counter = ByteArray(4)

        for (block in 1..blocks) {
            counter[0] = (block ushr 24).toByte()
            counter[1] = (block ushr 16).toByte()
            counter[2] = (block ushr 8).toByte()
            counter[3] = block.toByte()

            mac.update(salt)
            mac.update(counter)
            var u = mac.doFinal()
            System.arraycopy(u, 0, t, 0, hLen)
            for (round in 2..iterations) {
                u = mac.doFinal(u)
                for (i in 0 until hLen) {
                    t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, derived, (block - 1) * hLen, hLen)
        }

        t.fill(0)
        if (derived.size == keyLengthBytes) return derived
        val shortened = derived.copyOf(keyLengthBytes)
        derived.fill(0)
        return shortened
    }

    /**
     * Initializes an AES-256-GCM cipher for encryption with [aad] bound as
     * additional authenticated data. Exposed for low-level JVM tests.
     */
    fun newEncryptCipher(key: ByteArray, iv: ByteArray, aad: ByteArray): Cipher {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, AES),
            GCMParameterSpec(BackupFormat.GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(aad)
        return cipher
    }

    /** Initializes an AES-256-GCM cipher for decryption with [aad] bound as AAD. */
    fun newDecryptCipher(key: ByteArray, iv: ByteArray, aad: ByteArray): Cipher {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, AES),
            GCMParameterSpec(BackupFormat.GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(aad)
        return cipher
    }

    /**
     * Decrypts [input] (ciphertext followed by the 16-byte GCM tag) into [out].
     *
     * WARNING: GCM releases plaintext before the tag is verified. Bytes written
     * to [out] are only trustworthy once this function returns normally; on an
     * authentication failure [BackupException.WrongPasswordOrTampered] is
     * thrown and the caller must discard [out] (the archive layer uses a
     * temporary file and deletes it in `finally`).
     *
     * @throws BackupException.WrongPasswordOrTampered when the key, IV, AAD or
     *   any ciphertext/tag byte is wrong.
     */
    fun decrypt(
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
        input: java.io.InputStream,
        out: OutputStream,
        maxPlainBytes: Long = BackupFormat.MAX_BACKUP_BYTES
    ): Long {
        val cipher = newDecryptCipher(key, iv, aad)
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        var ciphertextBytesRead = 0L
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                ciphertextBytesRead += read
                val chunk = cipher.update(buffer, 0, read)
                if (chunk != null && chunk.isNotEmpty()) {
                    total += chunk.size
                    if (total > maxPlainBytes) throw BackupException.FileTooLarge(maxPlainBytes)
                    out.write(chunk)
                }
            }
            // A valid archive always carries a 16-byte GCM tag. Refuse shorter
            // input before doFinal(): some providers throw a ProviderException
            // (ShortBufferException) rather than AEADBadTagException for this
            // case; both mean "not an authentic archive".
            if (ciphertextBytesRead < BackupFormat.GCM_TAG_BYTES) {
                throw BackupException.WrongPasswordOrTampered()
            }
            val tail = cipher.doFinal()
            if (tail != null && tail.isNotEmpty()) {
                total += tail.size
                if (total > maxPlainBytes) throw BackupException.FileTooLarge(maxPlainBytes)
                out.write(tail)
            }
            out.flush()
            return total
        } catch (e: BackupException) {
            throw e
        } catch (e: GeneralSecurityException) {
            // AEADBadTagException / BadPaddingException / IllegalBlockSizeException:
            // never reveal whether it was the password, the IV, the AAD or the tag.
            throw BackupException.WrongPasswordOrTampered(e)
        } catch (e: ProviderException) {
            // Defensive: e.g. SunJCE's GCM throws ProviderException(ShortBufferException)
            // for some degenerate inputs instead of an authenticated failure.
            throw BackupException.WrongPasswordOrTampered(e)
        }
    }

    /**
     * Streaming encryption sink: plaintext written here is fed through the
     * GCM cipher and the ciphertext is written to [target]. [close] finalizes
     * the cipher (appending the authentication tag) and flushes [target]
     * without closing it, so the caller keeps ownership of the underlying
     * SAF / file stream.
     */
    class EncryptingSink(
        private val target: OutputStream,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
        private val maxCipherBytes: Long = BackupFormat.MAX_BACKUP_BYTES
    ) : OutputStream() {

        private val cipher: Cipher = newEncryptCipher(key, iv, aad)
        private var finished = false
        private var total = 0L

        val cipherBytesWritten: Long get() = total

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            check(!finished) { "cipher sink already finalized" }
            if (len == 0) return
            val chunk = cipher.update(b, off, len) ?: return
            if (chunk.isNotEmpty()) emit(chunk)
        }

        override fun flush() {
            target.flush()
        }

        override fun close() {
            finish()
            target.flush()
        }

        /** Finalizes the cipher exactly once and appends the GCM tag. */
        fun finish() {
            if (finished) return
            finished = true
            val tail = cipher.doFinal()
            if (tail != null && tail.isNotEmpty()) emit(tail)
            target.flush()
        }

        private fun emit(chunk: ByteArray) {
            total += chunk.size
            if (total > maxCipherBytes) throw BackupException.FileTooLarge(maxCipherBytes)
            target.write(chunk)
        }
    }
}
