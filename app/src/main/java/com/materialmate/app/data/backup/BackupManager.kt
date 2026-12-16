package com.materialmate.app.data.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.materialmate.app.data.local.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Callable

/** Row counts of a completed export/import. Contains no user rows and no secrets. */
data class BackupSummary(
    val schemaVersion: Int,
    val rowCounts: Map<String, Int>
) {
    val totalRows: Int get() = rowCounts.values.sum()

    fun count(table: String): Int = rowCounts[table] ?: 0

    /** Short content summary for the success Snackbar (never includes user text). */
    fun describeContent(): String =
        "库存 ${count("inventory_item")} 卷、消耗流水 ${count("consumption_log")} 条、" +
            "采购记录 ${count("purchase_record")} 条、料盘 ${count("spool")} 个"
}

/**
 * Local, password-encrypted backup/restore over SAF documents or plain files.
 *
 * - No network, no extra permissions: URIs come from the system document
 *   picker (`CreateDocument` / `OpenDocument`) and are only opened for the
 *   duration of the export/import.
 * - Passwords are never stored, logged or written into the archive; callers
 *   hand in a mutable `CharArray` and should zero it afterwards.
 * - The passphrase is verified (GCM tag) and the whole payload parsed and
 *   structurally validated before the restore transaction starts. Any failure
 *   before that leaves the database untouched; any failure inside the single
 *   restore transaction rolls it back completely.
 * - All blocking I/O and KDF/decryption work runs on [Dispatchers.IO].
 */
class BackupManager(
    context: Context,
    private val database: AppDatabase,
    private val resolver: ContentResolver = context.applicationContext.contentResolver,
    private val tempDirectory: File = context.applicationContext.cacheDir
) {

    // ---------------------------------------------------------------- export

    /** Encrypts a fresh snapshot into the SAF document at [uri]. */
    suspend fun exportTo(uri: Uri, password: CharArray): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            exportResult {
                exportInternal(
                    password = password,
                    open = { resolver.openOutputStream(uri) ?: throw IOException("无法打开所选位置的写入流") },
                    onFailure = { runCatching { resolver.delete(uri, null, null) } }
                )
            }
        }

    /** Encrypts a fresh snapshot into [file] (used by tests and local file workflows). */
    suspend fun exportTo(file: File, password: CharArray): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            exportResult {
                exportInternal(
                    password = password,
                    open = { FileOutputStream(file) },
                    onFailure = { runCatching { file.delete() } }
                )
            }
        }

    private fun exportInternal(
        password: CharArray,
        open: () -> OutputStream,
        onFailure: () -> Unit
    ): BackupSummary {
        BackupPasswords.requireValid(password)
        // Consistent multi-table snapshot: reads happen inside ONE Room
        // transaction, which holds the single transaction thread, so writers
        // either committed completely before it or wait until after it.
        val snapshot = captureSnapshot()
        try {
            open().use { out ->
                BackupArchive.write(snapshot, password, out)
                out.flush()
            }
        } catch (error: Throwable) {
            // A partial document is never a valid backup (no GCM tag); remove
            // it best-effort so a failed export does not leave junk behind.
            runCatching { onFailure() }
            throw error
        }
        return summaryOf(snapshot)
    }

    private fun captureSnapshot(): BackupSnapshot =
        database.runInTransaction(
            Callable<BackupSnapshot> { LogicalBackup.capture(database.openHelper.writableDatabase) }
        )

    // ---------------------------------------------------------------- import

    /** Authenticates and restores the SAF document at [uri], replacing all user data. */
    suspend fun importFrom(uri: Uri, password: CharArray): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            importResult {
                importInternal(password) {
                    resolver.openInputStream(uri) ?: throw IOException("无法读取所选文件")
                }
            }
        }

    /** Authenticates and restores [file], replacing all user data (used by tests). */
    suspend fun importFrom(file: File, password: CharArray): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            importResult { importInternal(password) { FileInputStream(file) } }
        }

    private fun importInternal(password: CharArray, open: () -> InputStream): BackupSummary {
        BackupPasswords.requireValid(password)
        val expectedSchema = currentSchemaVersion()
        // Header validation → KDF → authenticated decrypt to a temp file →
        // payload parse. Nothing here touches the live database.
        val snapshot = open().use { input ->
            BackupArchive.read(input, password, expectedSchema, tempDirectory)
        }
        applySnapshot(snapshot)
        return summaryOf(snapshot)
    }

    private fun currentSchemaVersion(): Int = database.openHelper.writableDatabase.version

    /**
     * Applies the verified snapshot in one Room transaction. Room refreshes its
     * InvalidationTracker when the transaction ends, so dictionary flows,
     * inventory flows and Stats (watching `data_revision`) all re-query; the
     * existing SQLite triggers rebuild `usage_daily` inside the same transaction.
     */
    private fun applySnapshot(snapshot: BackupSnapshot) {
        try {
            database.runInTransaction(
                Runnable { LogicalBackup.restore(database.openHelper.writableDatabase, snapshot) }
            )
        } catch (error: BackupException) {
            throw error
        } catch (error: Exception) {
            throw BackupException.RestoreFailed(error)
        }
    }

    // --------------------------------------------------------------- helpers

    private fun summaryOf(snapshot: BackupSnapshot): BackupSummary =
        BackupSummary(snapshot.schemaVersion, snapshot.tables.associate { it.name to it.rows.size })

    private inline fun exportResult(block: () -> BackupSummary): Result<BackupSummary> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: BackupException) {
        Result.failure(error)
    } catch (error: IOException) {
        Result.failure(BackupException.Io(error))
    } catch (error: Exception) {
        Result.failure(BackupException.Failed("导出失败：${error.message ?: "未知错误"}", error))
    }

    private inline fun importResult(block: () -> BackupSummary): Result<BackupSummary> = try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: BackupException) {
        Result.failure(error)
    } catch (error: IOException) {
        Result.failure(BackupException.Io(error))
    } catch (error: Exception) {
        Result.failure(BackupException.Failed("导入失败：${error.message ?: "未知错误"}", error))
    }
}
