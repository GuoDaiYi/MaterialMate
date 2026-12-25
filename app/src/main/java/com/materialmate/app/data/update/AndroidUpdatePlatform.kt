package com.materialmate.app.data.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Checks a downloaded APK before it is exposed to the package installer:
 * exact file size, GitHub SHA-256 digest (when published), package identity,
 * release versionName, signing certificate continuity and a strictly newer versionCode.
 */
class AndroidUpdateVerifier(context: Context) : UpdateVerifier {
    private val appContext = context.applicationContext

    @Suppress("DEPRECATION")
    override fun verify(apkFile: File, release: UpdateRelease): ApkVerification {
        if (!apkFile.isFile) return ApkVerification.Invalid("安装包文件不存在，请重新下载")
        if (apkFile.length() != release.sizeBytes) {
            return ApkVerification.Invalid("安装包大小与发布信息不一致，请重新下载")
        }
        val expectedSha256 = release.sha256
        if (expectedSha256 != null) {
            val actual = runCatching { UpdateHashes.sha256Hex(apkFile) }.getOrNull()
                ?: return ApkVerification.Invalid("无法读取安装包，请重新下载")
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                return ApkVerification.Invalid("安装包完整性校验失败，文件可能损坏或被篡改，请重新下载")
            }
        }

        val packageManager = appContext.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return ApkVerification.Invalid("安装包无法解析，可能已损坏")
        val installed = try {
            packageManager.getPackageInfo(appContext.packageName, flags)
        } catch (error: Exception) {
            return ApkVerification.Invalid("无法读取当前应用信息，暂不能安装更新")
        }

        if (archive.packageName != appContext.packageName) {
            return ApkVerification.Invalid("安装包不是材小管，已拒绝安装")
        }
        val archiveVersionName = archive.versionName
            ?: return ApkVerification.Invalid("安装包缺少版本信息，已拒绝安装")
        if (!UpdateVersion.sameVersion(archiveVersionName, release.versionName)) {
            return ApkVerification.Invalid("安装包版本与发布信息不一致，已拒绝安装")
        }
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        if (archiveSigners.isEmpty() || installedSigners.isEmpty() || archiveSigners != installedSigners) {
            return ApkVerification.Invalid("安装包签名与当前应用不一致，无法覆盖安装")
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installed.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            installed.versionCode.toLong()
        }
        if (archiveVersionCode <= installedVersionCode) {
            return ApkVerification.Invalid("安装包版本不高于当前版本，无需安装")
        }
        return ApkVerification.Valid
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(packageInfo: PackageInfo): Set<String> {
        val signatures: Array<out Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return emptySet()
            val currentSigners = signingInfo.apkContentsSigners
            if (!currentSigners.isNullOrEmpty()) {
                currentSigners
            } else {
                signingInfo.signingCertificateHistory ?: emptyArray()
            }
        } else {
            packageInfo.signatures ?: emptyArray()
        }
        return signatures.map { signature ->
            UpdateHashes.sha256Hex(signature.toByteArray())
        }.toSet()
    }
}

/** Opens Android's package installer; uses a FileProvider URI so no storage permission is needed. */
class AndroidUpdateInstaller(context: Context) : UpdateInstaller {
    private val appContext = context.applicationContext

    override fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            appContext.packageManager.canRequestPackageInstalls()

    override fun install(apkFile: File): InstallLaunchResult {
        if (!apkFile.isFile) return InstallLaunchResult.FAILED
        return try {
            if (!canInstallPackages()) {
                val permissionIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(permissionIntent)
                InstallLaunchResult.NEEDS_PERMISSION
            } else {
                val authority = "${appContext.packageName}.fileprovider"
                val apkUri = FileProvider.getUriForFile(appContext, authority, apkFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, APK_MIME_TYPE)
                    clipData = ClipData.newUri(appContext.contentResolver, apkFile.name, apkUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(installIntent)
                InstallLaunchResult.STARTED
            }
        } catch (error: Exception) {
            InstallLaunchResult.FAILED
        }
    }

    private companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}

class AndroidAppVersionProvider(context: Context) : AppVersionProvider {
    private val appContext = context.applicationContext

    @Suppress("DEPRECATION")
    override fun current(): AppVersion {
        val packageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        return AppVersion(
            versionName = packageInfo.versionName.orEmpty(),
            versionCode = versionCode
        )
    }
}

/**
 * Classifies active connectivity so automatic APK downloads stay on Wi-Fi/unmetered
 * networks when the user enables "仅 Wi-Fi 自动下载".
 */
class AndroidUpdateNetworkChecker(context: Context) : UpdateNetworkChecker {
    private val appContext = context.applicationContext

    override fun currentNetwork(): UpdateNetworkType {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return UpdateNetworkType.OTHER
        val network = manager.activeNetwork ?: return UpdateNetworkType.NONE
        val capabilities = manager.getNetworkCapabilities(network) ?: return UpdateNetworkType.NONE
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> UpdateNetworkType.CELLULAR
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> UpdateNetworkType.WIFI
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> UpdateNetworkType.OTHER
            else -> UpdateNetworkType.NONE
        }
    }
}
