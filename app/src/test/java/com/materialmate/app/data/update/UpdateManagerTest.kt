package com.materialmate.app.data.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }

    @Test
    fun autoUpdateDefaultsOffAndNeverTouchesNetwork() {
        val harness = Harness()
        val state = harness.manager.state.value
        assertFalse(state.autoUpdateEnabled)
        assertEquals(UpdatePhase.Idle, state.phase)
        assertNull(state.dialog)
        assertEquals(0, harness.source.calls)
        assertEquals(0, harness.downloader.calls)
    }

    @Test
    fun enablingAutoUpdateChecksDownloadsVerifiesAndPromptsInstall() {
        val harness = Harness()
        harness.preferences.autoUpdateEnabled.value = true

        val state = harness.manager.state.value
        assertTrue(state.autoUpdateEnabled)
        assertEquals(1, harness.source.calls)
        assertEquals(1, harness.downloader.calls)
        val ready = state.phase as UpdatePhase.Ready
        assertEquals(harness.release, ready.release)
        assertEquals(harness.release.sizeBytes, ready.sizeBytes)
        val readyFile = File(ready.filePath)
        assertTrue(readyFile.isFile)
        assertEquals(harness.release.sizeBytes, readyFile.length())
        assertEquals(UpdateDialog.ReadyToInstall(harness.release, harness.release.sizeBytes), state.dialog)
        assertEquals(1, harness.verifier.calls)
        assertFalse(harness.downloadDirectory.listFiles().orEmpty().any { it.name.endsWith(".part") })

        harness.manager.installReadyUpdate()
        assertEquals(1, harness.installer.calls)
        assertEquals(readyFile.absolutePath, harness.installer.installedPath)
        assertNull(harness.manager.state.value.dialog)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
    }

    @Test
    fun sameRemoteVersionIsUpToDateAndDoesNotDownload() {
        val harness = Harness(currentVersionName = "5.7", release = release("5.7"))
        harness.preferences.autoUpdateEnabled.value = true

        val state = harness.manager.state.value
        assertTrue(state.phase is UpdatePhase.UpToDate)
        assertEquals(0, harness.downloader.calls)
        assertNull(state.dialog)
    }

    @Test
    fun manualCheckWhileAutoUpdateOffAsksBeforeDownloadingThenOffersInstall() {
        val harness = Harness()
        harness.manager.checkForUpdates()

        val available = harness.manager.state.value
        assertEquals(UpdatePhase.Available(harness.release), available.phase)
        assertEquals(UpdateDialog.NewVersion(harness.release), available.dialog)
        assertEquals(1, harness.source.calls)
        assertEquals(0, harness.downloader.calls)

        harness.manager.dismissDialog()
        assertNull(harness.manager.state.value.dialog)
        assertEquals(UpdatePhase.Available(harness.release), harness.manager.state.value.phase)

        harness.manager.downloadUpdate()
        val ready = harness.manager.state.value
        assertTrue(ready.phase is UpdatePhase.Ready)
        assertEquals(UpdateDialog.ReadyToInstall(harness.release, harness.release.sizeBytes), ready.dialog)
        assertEquals(1, harness.downloader.calls)

        harness.manager.installReadyUpdate()
        assertEquals(1, harness.installer.calls)
        assertNull(harness.manager.state.value.dialog)
    }

    @Test
    fun wifiOnlyAutoDownloadPausesOnCellularAndPromptsUserConfirmation() {
        val harness = Harness(networkType = UpdateNetworkType.CELLULAR)
        harness.preferences.wifiOnlyAutoDownload.value = true
        harness.preferences.autoUpdateEnabled.value = true

        val state = harness.manager.state.value
        assertEquals(1, harness.source.calls)
        assertEquals(0, harness.downloader.calls)
        assertEquals(UpdatePhase.Available(harness.release, awaitingCellularConfirmation = true), state.phase)
        assertEquals(UpdateDialog.NewVersion(harness.release, onCellular = true), state.dialog)

        // Manual confirmation downloads even on cellular
        harness.manager.downloadUpdate()
        assertEquals(1, harness.downloader.calls)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
    }

    @Test
    fun disablingWifiOnlyAllowsAutoDownloadOnCellular() {
        val harness = Harness(networkType = UpdateNetworkType.CELLULAR)
        harness.preferences.wifiOnlyAutoDownload.value = false
        harness.preferences.autoUpdateEnabled.value = true

        assertEquals(1, harness.source.calls)
        assertEquals(1, harness.downloader.calls)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
    }

    @Test
    fun wifiNetworkAutoDownloadsNormallyWhenWifiOnlyEnabled() {
        val harness = Harness(networkType = UpdateNetworkType.WIFI)
        harness.preferences.wifiOnlyAutoDownload.value = true
        harness.preferences.autoUpdateEnabled.value = true

        assertEquals(1, harness.source.calls)
        assertEquals(1, harness.downloader.calls)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
    }

    @Test
    fun staleReadyFileIsReplacedBeforeDownloading() {
        val directory = tempFolder.newFolder("updates")
        val release = release("5.7")
        File(directory, "ready-5.7.apk").writeBytes(ByteArray(7))
        val harness = Harness(autoUpdateEnabled = true, release = release, directory = directory)

        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
        assertEquals(1, harness.downloader.calls)
        assertEquals(release.sizeBytes, File(directory, "ready-5.7.apk").length())
    }

    @Test
    fun cancellingDownloadReturnsToAvailableAndCanRetryImmediately() {
        val harness = Harness()
        harness.manager.checkForUpdates()
        harness.downloader.suspendUntilCancelled = true
        harness.manager.downloadUpdate()

        val downloading = harness.manager.state.value.phase as UpdatePhase.Downloading
        assertEquals(harness.release.sizeBytes / 4, downloading.downloadedBytes)
        assertTrue(harness.partialFile(harness.release.versionName).isFile)

        harness.manager.cancelDownload()
        assertEquals(UpdatePhase.Available(harness.release), harness.manager.state.value.phase)
        assertNull(harness.manager.state.value.dialog)
        assertFalse(harness.partialFile(harness.release.versionName).exists())

        harness.downloader.suspendUntilCancelled = false
        harness.manager.downloadUpdate()
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
        assertEquals(2, harness.downloader.calls)
        assertEquals(UpdateDialog.ReadyToInstall(harness.release, harness.release.sizeBytes), harness.manager.state.value.dialog)
    }

    @Test
    fun turningAutoUpdateOffDuringDownloadCancelsWorkAndCleansPartialFile() {
        val harness = Harness()
        harness.downloader.suspendUntilCancelled = true
        harness.preferences.autoUpdateEnabled.value = true

        assertTrue(harness.manager.state.value.phase is UpdatePhase.Downloading)
        assertTrue(harness.partialFile(harness.release.versionName).isFile)

        harness.preferences.autoUpdateEnabled.value = false
        val state = harness.manager.state.value
        assertFalse(state.autoUpdateEnabled)
        assertEquals(UpdatePhase.Idle, state.phase)
        assertNull(state.dialog)
        assertFalse(harness.partialFile(harness.release.versionName).exists())
    }

    @Test
    fun verificationFailureDeletesDownloadAndRetryOffersInstallAgain() {
        val harness = Harness()
        harness.manager.checkForUpdates()
        harness.verifier.result = ApkVerification.Invalid("安装包签名与当前应用不一致，无法覆盖安装")
        harness.manager.downloadUpdate()

        val failed = harness.manager.state.value
        val phase = failed.phase as UpdatePhase.Failed
        assertEquals(UpdateFailureStage.VERIFY, phase.stage)
        assertEquals("安装包签名与当前应用不一致，无法覆盖安装", phase.message)
        assertEquals(harness.release, phase.release)
        assertEquals(
            UpdateDialog.DownloadFailed(harness.release, "安装包签名与当前应用不一致，无法覆盖安装"),
            failed.dialog
        )
        assertTrue(harness.downloadDirectory.listFiles().orEmpty().isEmpty())

        harness.verifier.result = ApkVerification.Valid
        harness.manager.retry()
        assertEquals(2, harness.downloader.calls)
        assertEquals(UpdateDialog.ReadyToInstall(harness.release, harness.release.sizeBytes), harness.manager.state.value.dialog)
    }

    @Test
    fun automaticDownloadFailureIsShownInCardWithoutBlockingDialog() {
        val harness = Harness()
        harness.downloader.failure = UpdateException("下载安装包超时，请检查网络后重试", UpdateFailureStage.DOWNLOAD)
        harness.preferences.autoUpdateEnabled.value = true

        val state = harness.manager.state.value
        val phase = state.phase as UpdatePhase.Failed
        assertEquals(UpdateFailureStage.DOWNLOAD, phase.stage)
        assertNull(state.dialog)
        assertTrue(harness.downloadDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun checkFailureIsReportedInCardWithoutDownloading() {
        val harness = Harness()
        harness.source.failure = UpdateException("无法连接更新服务，请检查网络后重试", UpdateFailureStage.CHECK)
        harness.manager.checkForUpdates()

        val state = harness.manager.state.value
        val phase = state.phase as UpdatePhase.Failed
        assertEquals(UpdateFailureStage.CHECK, phase.stage)
        assertNull(phase.release)
        assertNull(state.dialog)
        assertEquals(0, harness.downloader.calls)

        harness.source.failure = null
        harness.manager.retry()
        assertEquals(UpdateDialog.NewVersion(harness.release), harness.manager.state.value.dialog)
    }

    @Test
    fun verifiedApkIsReusedAfterRestartWithoutDownloadingAgain() {
        val first = Harness(autoUpdateEnabled = true)
        val readyPath = (first.manager.state.value.phase as UpdatePhase.Ready).filePath
        assertTrue(File(readyPath).isFile)
        first.scope.cancel()

        val second = Harness(autoUpdateEnabled = true, directory = first.downloadDirectory)
        val state = second.manager.state.value
        assertEquals(readyPath, (state.phase as UpdatePhase.Ready).filePath)
        assertEquals(UpdateDialog.ReadyToInstall(second.release, second.release.sizeBytes), state.dialog)
        assertEquals(0, second.downloader.calls)
        assertEquals(1, second.source.calls)
        assertTrue(second.verifier.calls >= 1)
    }

    @Test
    fun installPermissionFlowContinuesWhenUserReturns() {
        val harness = Harness(autoUpdateEnabled = true)
        harness.installer.canInstall = false
        harness.manager.installReadyUpdate()

        assertEquals(1, harness.installer.calls)
        assertNull(harness.manager.state.value.dialog)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)

        harness.installer.canInstall = true
        harness.manager.onAppResumed()
        assertEquals(2, harness.installer.calls)
        assertNull(harness.manager.state.value.dialog)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
    }

    @Test
    fun returningWithoutInstallPermissionKeepsPackageAndShowsRetryDialog() {
        val harness = Harness(autoUpdateEnabled = true)
        harness.installer.canInstall = false
        harness.manager.installReadyUpdate()
        assertNull(harness.manager.state.value.dialog)

        harness.manager.onAppResumed()
        val state = harness.manager.state.value
        val dialog = state.dialog as UpdateDialog.InstallFailed
        assertEquals(harness.release, dialog.release)
        assertTrue(dialog.message.contains("尚未允许安装未知应用"))
        assertTrue(state.phase is UpdatePhase.Ready)
        assertEquals(1, harness.installer.calls)
    }

    @Test
    fun togglingAutoUpdateBackOnRestoresReadyPromptWithoutNetwork() {
        val harness = Harness(autoUpdateEnabled = true)
        harness.manager.dismissDialog()
        assertNull(harness.manager.state.value.dialog)
        assertEquals(1, harness.source.calls)

        harness.preferences.autoUpdateEnabled.value = false
        assertNull(harness.manager.state.value.dialog)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)

        harness.preferences.autoUpdateEnabled.value = true
        assertEquals(UpdateDialog.ReadyToInstall(harness.release, harness.release.sizeBytes), harness.manager.state.value.dialog)
        assertEquals(1, harness.source.calls)
        assertEquals(1, harness.downloader.calls)
    }

    @Test
    fun installLauncherFailureKeepsPackageAndAllowsManualRetry() {
        val harness = Harness(autoUpdateEnabled = true)
        val readyPath = (harness.manager.state.value.phase as UpdatePhase.Ready).filePath
        harness.installer.result = InstallLaunchResult.FAILED
        harness.manager.installReadyUpdate()

        val failedDialog = harness.manager.state.value.dialog as UpdateDialog.InstallFailed
        assertEquals(harness.release, failedDialog.release)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
        assertTrue(File(readyPath).isFile)

        harness.installer.result = InstallLaunchResult.STARTED
        harness.manager.dismissDialog()
        harness.manager.installReadyUpdate()
        assertEquals(2, harness.installer.calls)
        assertNull(harness.manager.state.value.dialog)
    }

    @Test
    fun missingReadyFileAsksToDownloadAgain() {
        val harness = Harness(autoUpdateEnabled = true)
        val ready = harness.manager.state.value.phase as UpdatePhase.Ready
        assertTrue(File(ready.filePath).delete())
        harness.manager.installReadyUpdate()

        val state = harness.manager.state.value
        val phase = state.phase as UpdatePhase.Failed
        assertEquals(UpdateFailureStage.VERIFY, phase.stage)
        assertEquals(harness.release, phase.release)
        assertEquals(UpdateDialog.DownloadFailed(harness.release, "安装包已不存在，请重新下载"), state.dialog)
        assertEquals(0, harness.installer.calls)
    }

    @Test
    fun persistedPreferenceUsesUpdatePreferencesSetter() {
        val harness = Harness()
        harness.manager.setAutoUpdateEnabled(true)
        assertTrue(harness.preferences.autoUpdateEnabled.value)
        assertTrue(harness.manager.state.value.phase is UpdatePhase.Ready)
        assertEquals(1, harness.downloader.calls)
    }

    private inner class Harness(
        autoUpdateEnabled: Boolean = false,
        currentVersionName: String = "5.6",
        currentVersionCode: Long = 56,
        val release: UpdateRelease = release("5.7"),
        directory: File? = null,
        networkType: UpdateNetworkType = UpdateNetworkType.WIFI
    ) {
        val downloadDirectory: File = directory ?: tempFolder.newFolder()
        val preferences = FakePreferences(autoUpdateEnabled)
        val source = FakeSource(release)
        val downloader = FakeDownloader()
        val verifier = FakeVerifier()
        val installer = FakeInstaller()
        val versionProvider = AppVersionProvider { AppVersion(currentVersionName, currentVersionCode) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { scopes += it }
        val manager = UpdateManager(
            source = source,
            downloader = downloader,
            verifier = verifier,
            installer = installer,
            preferences = preferences,
            appVersionProvider = versionProvider,
            updateDirectory = downloadDirectory,
            ioDispatcher = Dispatchers.Unconfined,
            scope = scope,
            networkChecker = UpdateNetworkChecker { networkType }
        )

        fun partialFile(versionName: String): File =
            File(downloadDirectory, "download-$versionName.apk.part")
    }

    private class FakePreferences(initial: Boolean) : UpdatePreferences {
        override val autoUpdateEnabled = MutableStateFlow(initial)
        override val wifiOnlyAutoDownload = MutableStateFlow(true)
        override suspend fun setAutoUpdateEnabled(enabled: Boolean) {
            autoUpdateEnabled.value = enabled
        }
        override suspend fun setWifiOnlyAutoDownload(enabled: Boolean) {
            wifiOnlyAutoDownload.value = enabled
        }
    }

    private class FakeSource(private val release: UpdateRelease) : UpdateSource {
        var calls = 0
        var failure: Exception? = null
        override suspend fun fetchLatestRelease(): UpdateRelease {
            calls++
            failure?.let { throw it }
            return release
        }
    }

    private class FakeDownloader : UpdateDownloader {
        var calls = 0
        var failure: Exception? = null
        var suspendUntilCancelled = false
        override suspend fun download(
            release: UpdateRelease,
            targetFile: File,
            onProgress: (Long, Long) -> Unit
        ) {
            calls++
            if (suspendUntilCancelled) {
                targetFile.parentFile?.mkdirs()
                targetFile.writeBytes(ByteArray(256) { 1 })
                onProgress(release.sizeBytes / 4, release.sizeBytes)
                awaitCancellation()
            }
            failure?.let { throw it }
            targetFile.parentFile?.mkdirs()
            targetFile.writeBytes(ByteArray(release.sizeBytes.toInt()) { 2 })
            onProgress(release.sizeBytes / 2, release.sizeBytes)
            onProgress(release.sizeBytes, release.sizeBytes)
        }
    }

    private class FakeVerifier : UpdateVerifier {
        var calls = 0
        var result: ApkVerification = ApkVerification.Valid
        override fun verify(apkFile: File, release: UpdateRelease): ApkVerification {
            calls++
            if (result == ApkVerification.Valid && apkFile.length() != release.sizeBytes) {
                return ApkVerification.Invalid("安装包大小与发布信息不一致，请重新下载")
            }
            return result
        }
    }

    private class FakeInstaller : UpdateInstaller {
        var calls = 0
        var canInstall = true
        var result: InstallLaunchResult = InstallLaunchResult.STARTED
        var installedPath: String? = null
        override fun canInstallPackages(): Boolean = canInstall
        override fun install(apkFile: File): InstallLaunchResult {
            calls++
            installedPath = apkFile.absolutePath
            return if (!canInstall) InstallLaunchResult.NEEDS_PERMISSION else result
        }
    }

    private companion object {
        fun release(version: String, size: Long = 4096L): UpdateRelease = UpdateRelease(
            versionName = version,
            tagName = "v$version",
            title = "v$version",
            notes = "修复问题并改进体验",
            releaseUrl = "https://github.com/GuoDaiYi/MaterialMate/releases/tag/v$version",
            assetName = "MaterialMate-v$version-debug.apk",
            downloadUrl = "https://github.com/GuoDaiYi/MaterialMate/releases/download/v$version/MaterialMate-v$version-debug.apk",
            sizeBytes = size,
            sha256 = "ab".repeat(32)
        )
    }
}
