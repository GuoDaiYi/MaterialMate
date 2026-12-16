package com.materialmate.app.data.backup

/**
 * Single source of truth for the backup passphrase policy (shared by the UI
 * dialog and the archive layer so a short passphrase can never produce a file).
 */
object BackupPasswords {

    const val MIN_LENGTH: Int = BackupFormat.MIN_PASSWORD_LENGTH

    /** Returns a user-facing problem description, or null when acceptable. */
    fun problem(password: String): String? = when {
        password.length < MIN_LENGTH -> "口令至少需要 $MIN_LENGTH 个字符"
        password.isBlank() -> "口令不能全为空格"
        else -> null
    }

    fun acceptable(password: String): Boolean = problem(password) == null

    fun acceptable(password: CharArray): Boolean =
        password.size >= MIN_LENGTH && password.any { !it.isWhitespace() }

    /** Throws [BackupException.PasswordTooShort]; never logs or copies the passphrase. */
    fun requireValid(password: CharArray) {
        if (!acceptable(password)) throw BackupException.PasswordTooShort()
    }
}
