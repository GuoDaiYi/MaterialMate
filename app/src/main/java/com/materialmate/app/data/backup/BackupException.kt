package com.materialmate.app.data.backup

/**
 * User-facing failures of the local encrypted backup pipeline.
 *
 * Security notes:
 * - Messages never contain the password or any decrypted payload content.
 * - A wrong password, a modified ciphertext/tag or a modified (but still
 *   well-formed) header produce the same [WrongPasswordOrTampered] failure.
 * - Every failure happens before the restore transaction starts, or inside it
 *   (in which case SQLite rolls the whole transaction back).
 */
sealed class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    class PasswordTooShort :
        BackupException("口令至少需要 ${BackupFormat.MIN_PASSWORD_LENGTH} 个字符，且不能全为空格")

    /** Deliberately does not distinguish a wrong password from tampered content. */
    class WrongPasswordOrTampered(cause: Throwable? = null) :
        BackupException("口令错误，或备份文件已损坏 / 被篡改，当前数据未作修改", cause)

    class NotABackupFile :
        BackupException("这不是材小管加密备份文件（.mmbak）")

    class UnsupportedBackup(val detail: String) :
        BackupException("无法导入该备份：$detail")

    class SchemaMismatch(val backupSchema: Int, val currentSchema: Int) :
        BackupException("备份来自数据库版本 v$backupSchema，当前应用为 v$currentSchema，版本不一致，无法恢复")

    class Corrupted(val detail: String) :
        BackupException("备份文件已损坏：$detail")

    class FileTooLarge(val limitBytes: Long) :
        BackupException("数据量超出备份支持上限（${limitBytes / (1024 * 1024)} MB），无法处理")

    /** The live database contains tables that this backup version does not know about. */
    class UnsupportedDatabase(val detail: String) :
        BackupException("当前数据库结构不受备份支持：$detail")

    class Io(cause: Throwable) :
        BackupException("读写备份文件失败：${cause.message ?: "请检查存储空间后重试"}", cause)

    /** The restore transaction threw; SQLite rolled the entire transaction back. */
    class RestoreFailed(cause: Throwable) :
        BackupException("恢复失败，已回滚到原有数据：${cause.message ?: "数据库错误"}", cause)

    class Failed(val detail: String, cause: Throwable? = null) : BackupException(detail, cause)
}
