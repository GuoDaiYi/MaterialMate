package com.materialmate.app.data.update

/** A stable GitHub Release that contains a downloadable MaterialMate APK. */
data class UpdateRelease(
    /** Normalized versionName without the leading `v`, e.g. `5.7`. */
    val versionName: String,
    /** Original Git tag, e.g. `v5.7`. */
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    /** Lower-case hex SHA-256 published by the GitHub API, when available. */
    val sha256: String?
)

enum class UpdateFailureStage {
    CHECK,
    DOWNLOAD,
    VERIFY
}

/**
 * User-presentable update failure. [release] is set when the failure happened
 * after a release was already selected, so the caller can retry the download.
 */
class UpdateException(
    message: String,
    val stage: UpdateFailureStage,
    val release: UpdateRelease? = null,
    cause: Throwable? = null
) : Exception(message, cause)

/** Current update workflow phase. Never contains Android UI or Activity references. */
sealed interface UpdatePhase {
    data object Idle : UpdatePhase
    data object Checking : UpdatePhase
    data class UpToDate(val remoteVersionName: String) : UpdatePhase

    /** Newer release waiting for confirmation (either auto-update off or cellular with Wi-Fi-only on). */
    data class Available(
        val release: UpdateRelease,
        val awaitingCellularConfirmation: Boolean = false
    ) : UpdatePhase

    data class Downloading(
        val release: UpdateRelease,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdatePhase

    data class Ready(
        val release: UpdateRelease,
        val filePath: String,
        val sizeBytes: Long
    ) : UpdatePhase

    data class Failed(
        val stage: UpdateFailureStage,
        val message: String,
        val release: UpdateRelease? = null
    ) : UpdatePhase
}

/** Modal questions shown above the app shell; dismissal never deletes a verified APK. */
sealed interface UpdateDialog {
    data class NewVersion(
        val release: UpdateRelease,
        val onCellular: Boolean = false
    ) : UpdateDialog
    data class ReadyToInstall(val release: UpdateRelease, val sizeBytes: Long) : UpdateDialog
    data class DownloadFailed(val release: UpdateRelease, val message: String) : UpdateDialog
    data class InstallFailed(val release: UpdateRelease, val message: String) : UpdateDialog
}

data class UpdateUiState(
    val autoUpdateEnabled: Boolean = false,
    val wifiOnlyAutoDownload: Boolean = true,
    val phase: UpdatePhase = UpdatePhase.Idle,
    val dialog: UpdateDialog? = null
)
