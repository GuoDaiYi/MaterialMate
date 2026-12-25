package com.materialmate.app.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * App-scoped update coordinator.
 *
 * - Auto-update is opt-in (off by default). Turning it on immediately checks
 *   GitHub Releases and, when a newer version exists, downloads it in the
 *   background. Turning it off cancels in-flight automatic work.
 * - Manual check always works; when auto-update is off it asks for confirmation
 *   before downloading, then offers the system installer once verification passes.
 * - Only one download/check may run at a time. Verified APKs stay in app cache
 *   until a newer build is installed or the system clears the cache.
 */
class UpdateManager(
    private val source: UpdateSource,
    private val downloader: UpdateDownloader,
    private val verifier: UpdateVerifier,
    private val installer: UpdateInstaller,
    private val preferences: UpdatePreferences,
    private val appVersionProvider: AppVersionProvider,
    private val updateDirectory: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val networkChecker: UpdateNetworkChecker = UpdateNetworkChecker { UpdateNetworkType.WIFI }
) {
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: Flow<String> = _messages.asSharedFlow()

    private val workMutex = Mutex()
    private var workJob: Job? = null
    private var awaitingInstallPermission = false

    init {
        scope.launch {
            preferences.wifiOnlyAutoDownload
                .distinctUntilChanged()
                .collect { wifiOnly ->
                    _state.update { it.copy(wifiOnlyAutoDownload = wifiOnly) }
                }
        }
        scope.launch {
            preferences.autoUpdateEnabled
                .distinctUntilChanged()
                .collect { enabled -> applyPreference(enabled) }
        }
    }

    /** Persists the opt-in switch. The active state updates when DataStore emits the new value. */
    fun setAutoUpdateEnabled(enabled: Boolean) {
        scope.launch { preferences.setAutoUpdateEnabled(enabled) }
    }

    /** Persists whether auto-downloads require Wi-Fi (cellular shows a confirmation prompt). */
    fun setWifiOnlyAutoDownload(enabled: Boolean) {
        scope.launch { preferences.setWifiOnlyAutoDownload(enabled) }
    }

    /** Explicit user request: always allowed, even when auto-update is off. */
    fun checkForUpdates() {
        if (workJob?.isActive == true) {
            emitMessage("正在检查或下载更新，请稍候")
            return
        }
        awaitingInstallPermission = false
        launchCheck(userInitiated = true)
    }

    /** Confirms the "new version found" dialog (auto-update off) or retries a failed download. */
    fun downloadUpdate() {
        val phase = _state.value.phase
        val release = when (phase) {
            is UpdatePhase.Available -> phase.release
            is UpdatePhase.Failed -> phase.release
            else -> null
        } ?: return
        if (workJob?.isActive == true) {
            emitMessage("正在检查或下载更新，请稍候")
            return
        }
        awaitingInstallPermission = false
        launchDownload(release, userInitiated = true)
    }

    /** Cancels an in-flight download, keeping the release card ready for another attempt. */
    fun cancelDownload() {
        val phase = _state.value.phase as? UpdatePhase.Downloading ?: return
        val job = workJob ?: return
        job.cancel()
        // Allow a new download to be queued immediately; workMutex makes it wait
        // for the cancelled job's partial-file cleanup before it starts writing.
        if (workJob === job) workJob = null
        _state.update { current ->
            val active = current.phase as? UpdatePhase.Downloading
            if (active != null && active.release.versionName == phase.release.versionName) {
                current.copy(phase = UpdatePhase.Available(phase.release), dialog = null)
            } else {
                current
            }
        }
        emitMessage("已取消下载更新")
    }

    /** Launches Android's package installer for a verified APK, requesting unknown-source permission first if needed. */
    fun installReadyUpdate() {
        val phase = _state.value.phase as? UpdatePhase.Ready ?: return
        val apkFile = File(phase.filePath)
        if (!apkFile.isFile) {
            val message = "安装包已不存在，请重新下载"
            _state.update {
                it.copy(
                    phase = UpdatePhase.Failed(UpdateFailureStage.VERIFY, message, phase.release),
                    dialog = UpdateDialog.DownloadFailed(phase.release, message)
                )
            }
            return
        }
        when (installer.install(apkFile)) {
            InstallLaunchResult.STARTED -> {
                _state.update { it.copy(dialog = null) }
            }
            InstallLaunchResult.NEEDS_PERMISSION -> {
                awaitingInstallPermission = true
                _state.update { it.copy(dialog = null) }
                emitMessage("请允许材小管安装未知应用，授权后返回会自动继续安装")
            }
            InstallLaunchResult.FAILED -> {
                _state.update {
                    it.copy(dialog = UpdateDialog.InstallFailed(phase.release, "无法启动系统安装程序，请稍后重试"))
                }
            }
        }
    }

    /** Call from Activity.onResume; continues installation after the user returns from unknown-source settings. */
    fun onAppResumed() {
        if (!awaitingInstallPermission) return
        awaitingInstallPermission = false
        val phase = _state.value.phase
        if (phase !is UpdatePhase.Ready) return
        if (installer.canInstallPackages()) {
            installReadyUpdate()
        } else {
            val message = "尚未允许安装未知应用，更新包已保留，可稍后重试安装"
            _state.update {
                it.copy(dialog = UpdateDialog.InstallFailed(phase.release, message))
            }
            emitMessage(message)
        }
    }

    /** Primary action for a failed card, routed by the failed stage. */
    fun retry() {
        when (val phase = _state.value.phase) {
            is UpdatePhase.Ready -> installReadyUpdate()
            is UpdatePhase.Failed -> {
                if (phase.release != null) downloadUpdate() else checkForUpdates()
            }
            is UpdatePhase.Available -> downloadUpdate()
            else -> checkForUpdates()
        }
    }

    fun dismissDialog() {
        _state.update { it.copy(dialog = null) }
    }

    // ------------------------------------------------------------ preference

    private fun applyPreference(enabled: Boolean) {
        val previous = _state.value.autoUpdateEnabled
        _state.update { it.copy(autoUpdateEnabled = enabled) }
        if (enabled && !previous) {
            val ready = _state.value.phase as? UpdatePhase.Ready
            if (ready != null && File(ready.filePath).isFile) {
                // Re-enabling with an already verified package needs no network.
                _state.update {
                    it.copy(dialog = UpdateDialog.ReadyToInstall(ready.release, ready.sizeBytes))
                }
            } else if (workJob?.isActive != true) {
                launchCheck(userInitiated = false)
            }
        } else if (!enabled && previous) {
            val activeJob = workJob
            val hadActiveWork = activeJob?.isActive == true
            if (hadActiveWork) activeJob?.cancel()
            awaitingInstallPermission = false
            _state.update { current ->
                val stoppable = current.phase is UpdatePhase.Checking || current.phase is UpdatePhase.Downloading
                when {
                    hadActiveWork && stoppable -> current.copy(phase = UpdatePhase.Idle, dialog = null)
                    else -> current.copy(dialog = null)
                }
            }
        }
    }

    // ----------------------------------------------------------- work launch

    private fun launchCheck(userInitiated: Boolean) {
        if (!launchWork {
                try {
                    runCheck(userInitiated)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: UpdateException) {
                    handleWorkFailure(error, userInitiated)
                } catch (error: Exception) {
                    handleWorkFailure(
                        UpdateException("检查更新失败，请检查网络后重试", UpdateFailureStage.CHECK, cause = error),
                        userInitiated
                    )
                }
            }
        ) {
            if (userInitiated) emitMessage("正在检查或下载更新，请稍候")
        }
    }

    private fun launchDownload(release: UpdateRelease, userInitiated: Boolean) {
        if (!launchWork {
                try {
                    val readyFile = readyFile(release.versionName)
                    if (isUsableReadyFile(readyFile, release)) {
                        showReady(release, readyFile)
                    } else {
                        downloadAndPrepare(release)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: UpdateException) {
                    handleWorkFailure(error, userInitiated)
                } catch (error: Exception) {
                    handleWorkFailure(
                        UpdateException("下载或校验更新包失败，请稍后重试", UpdateFailureStage.DOWNLOAD, release, error),
                        userInitiated
                    )
                }
            }
        ) {
            if (userInitiated) emitMessage("正在检查或下载更新，请稍候")
        }
    }

    private fun launchWork(block: suspend () -> Unit): Boolean {
        if (workJob?.isActive == true) return false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                workMutex.withLock {
                    coroutineContext.ensureActive()
                    block()
                }
            } catch (error: CancellationException) {
                throw error
            } finally {
                if (workJob === coroutineContext[Job]) workJob = null
            }
        }
        workJob = job
        job.start()
        return true
    }

    // ------------------------------------------------------------- workflow

    private suspend fun runCheck(userInitiated: Boolean) {
        val current = appVersionProvider.current()
        cleanupObsolete(current)
        _state.update { it.copy(phase = UpdatePhase.Checking, dialog = null) }
        val release = try {
            source.fetchLatestRelease()
        } catch (error: UpdateException) {
            throw error
        } catch (error: Exception) {
            throw UpdateException("检查更新失败，请检查网络后重试", UpdateFailureStage.CHECK, cause = error)
        }
        coroutineContext.ensureActive()

        if (!UpdateVersion.isNewer(release.versionName, current.versionName)) {
            _state.update { it.copy(phase = UpdatePhase.UpToDate(release.versionName), dialog = null) }
            if (userInitiated) emitMessage("已是最新版本 v${current.versionName}")
            return
        }

        val autoDownload = !userInitiated || _state.value.autoUpdateEnabled
        if (!autoDownload) {
            _state.update {
                it.copy(phase = UpdatePhase.Available(release), dialog = UpdateDialog.NewVersion(release))
            }
            return
        }

        val readyFile = readyFile(release.versionName)
        if (isUsableReadyFile(readyFile, release)) {
            showReady(release, readyFile)
            return
        }

        val onCellular = networkChecker.currentNetwork() == UpdateNetworkType.CELLULAR
        if (_state.value.wifiOnlyAutoDownload && onCellular) {
            _state.update {
                it.copy(
                    phase = UpdatePhase.Available(release, awaitingCellularConfirmation = true),
                    dialog = UpdateDialog.NewVersion(release, onCellular = true)
                )
            }
            emitMessage("检测到移动网络，已暂停自动下载，确认后可使用流量下载")
            return
        }
        downloadAndPrepare(release)
    }

    private suspend fun downloadAndPrepare(release: UpdateRelease) {
        val readyFile = readyFile(release.versionName)
        val partialFile = partialFile(release.versionName)
        _state.update {
            it.copy(
                phase = UpdatePhase.Downloading(release, downloadedBytes = 0L, totalBytes = release.sizeBytes),
                dialog = null
            )
        }
        try {
            withContext(ioDispatcher) {
                val parent = updateDirectory
                if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                    throw UpdateException("无法创建更新缓存目录，请检查存储空间", UpdateFailureStage.DOWNLOAD, release)
                }
                if (partialFile.exists()) partialFile.delete()
                if (readyFile.exists() && !readyFile.delete()) {
                    throw UpdateException("无法清理旧的更新缓存，请检查存储空间", UpdateFailureStage.DOWNLOAD, release)
                }
                downloader.download(release, partialFile) { downloaded, total ->
                    _state.update { current ->
                        val phase = current.phase
                        if (phase is UpdatePhase.Downloading && phase.release.versionName == release.versionName) {
                            current.copy(
                                phase = phase.copy(
                                    downloadedBytes = downloaded.coerceAtLeast(0L),
                                    totalBytes = total.takeIf { it > 0L } ?: release.sizeBytes
                                )
                            )
                        } else {
                            current
                        }
                    }
                }
                coroutineContext.ensureActive()
                when (val verification = verifier.verify(partialFile, release)) {
                    ApkVerification.Valid -> Unit
                    is ApkVerification.Invalid -> {
                        runCatching { partialFile.delete() }
                        throw UpdateException(verification.message, UpdateFailureStage.VERIFY, release)
                    }
                }
                if (!partialFile.renameTo(readyFile)) {
                    runCatching { partialFile.copyTo(readyFile, overwrite = true) }
                        .onSuccess { partialFile.delete() }
                        .onFailure {
                            runCatching { readyFile.delete() }
                            throw UpdateException("保存安装包失败，请检查存储空间后重试", UpdateFailureStage.DOWNLOAD, release, it)
                        }
                }
                coroutineContext.ensureActive()
            }
            showReady(release, readyFile)
        } catch (error: CancellationException) {
            withContext(NonCancellable + ioDispatcher) { runCatching { partialFile.delete() } }
            throw error
        } catch (error: UpdateException) {
            withContext(NonCancellable + ioDispatcher) { runCatching { partialFile.delete() } }
            throw error.withRelease(release)
        } catch (error: Exception) {
            withContext(NonCancellable + ioDispatcher) { runCatching { partialFile.delete() } }
            throw UpdateException("下载或保存安装包失败，请检查网络与存储空间后重试", UpdateFailureStage.DOWNLOAD, release, error)
        }
    }

    private suspend fun showReady(release: UpdateRelease, readyFile: File) {
        val size = withContext(ioDispatcher) { readyFile.length() }
        _state.update {
            it.copy(
                phase = UpdatePhase.Ready(release, readyFile.absolutePath, size),
                dialog = UpdateDialog.ReadyToInstall(release, size)
            )
        }
    }

    private suspend fun isUsableReadyFile(readyFile: File, release: UpdateRelease): Boolean =
        withContext(ioDispatcher) {
            if (!readyFile.isFile) return@withContext false
            when (val verification = verifier.verify(readyFile, release)) {
                ApkVerification.Valid -> true
                is ApkVerification.Invalid -> {
                    runCatching { readyFile.delete() }
                    false
                }
            }
        }

    private suspend fun cleanupObsolete(current: AppVersion) {
        withContext(ioDispatcher) {
            val files = updateDirectory.listFiles().orEmpty()
            for (file in files) {
                val name = file.name
                if (!file.isFile) continue
                if (name.endsWith(PARTIAL_SUFFIX)) {
                    // New downloads are already serialized behind workMutex, so
                    // any .part file seen here is stale from an earlier session.
                    runCatching { file.delete() }
                } else if (name.startsWith(READY_PREFIX) && name.endsWith(".apk")) {
                    val version = name.removePrefix(READY_PREFIX).removeSuffix(".apk")
                    if (!UpdateVersion.isNewer(version, current.versionName)) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    private suspend fun handleWorkFailure(error: UpdateException, userInitiated: Boolean) {
        // A cancelled job must never overwrite the state chosen by its canceller.
        coroutineContext.ensureActive()
        val release = error.release
        val message = error.message?.takeIf { it.isNotBlank() } ?: "更新失败，请稍后重试"
        val dialog = if (userInitiated && release != null) {
            UpdateDialog.DownloadFailed(release, message)
        } else {
            null
        }
        _state.update {
            it.copy(
                phase = UpdatePhase.Failed(error.stage, message, release),
                dialog = dialog
            )
        }
        if (userInitiated) emitMessage(message)
    }

    private fun UpdateException.withRelease(release: UpdateRelease): UpdateException =
        if (this.release != null) this else UpdateException(message ?: "更新失败", stage, release, this)

    private fun readyFile(versionName: String): File =
        File(updateDirectory, "$READY_PREFIX$versionName.apk")

    private fun partialFile(versionName: String): File =
        File(updateDirectory, "$PARTIAL_PREFIX$versionName$PARTIAL_SUFFIX")

    private fun emitMessage(text: String) {
        _messages.tryEmit(text)
    }

    private companion object {
        const val READY_PREFIX = "ready-"
        const val PARTIAL_PREFIX = "download-"
        const val PARTIAL_SUFFIX = ".apk.part"
    }
}
