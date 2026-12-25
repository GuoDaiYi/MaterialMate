package com.materialmate.app.data.update

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.File

data class AppVersion(
    val versionName: String,
    val versionCode: Long
)

fun interface AppVersionProvider {
    fun current(): AppVersion
}

enum class UpdateNetworkType {
    WIFI,
    CELLULAR,
    OTHER,
    NONE
}

fun interface UpdateNetworkChecker {
    fun currentNetwork(): UpdateNetworkType
}

fun interface UpdateSource {
    suspend fun fetchLatestRelease(): UpdateRelease
}

fun interface UpdateDownloader {
    suspend fun download(
        release: UpdateRelease,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    )
}

sealed interface ApkVerification {
    data object Valid : ApkVerification
    data class Invalid(val message: String) : ApkVerification
}

fun interface UpdateVerifier {
    fun verify(apkFile: File, release: UpdateRelease): ApkVerification
}

enum class InstallLaunchResult {
    /** The system package installer activity was started. */
    STARTED,
    /** The system permission screen was opened; install again after the user returns. */
    NEEDS_PERMISSION,
    FAILED
}

interface UpdateInstaller {
    fun canInstallPackages(): Boolean
    fun install(apkFile: File): InstallLaunchResult
}

interface UpdatePreferences {
    val autoUpdateEnabled: Flow<Boolean>
    suspend fun setAutoUpdateEnabled(enabled: Boolean)
    val wifiOnlyAutoDownload: Flow<Boolean> get() = flowOf(true)
    suspend fun setWifiOnlyAutoDownload(enabled: Boolean) {}
}
