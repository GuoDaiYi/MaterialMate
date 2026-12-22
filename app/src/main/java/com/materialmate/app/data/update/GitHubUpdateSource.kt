package com.materialmate.app.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

/**
 * Reads the latest stable Release of the public MaterialMate repository.
 * No token, account or self-hosted server is required.
 */
class GitHubUpdateSource(
    private val latestReleaseUrl: String = DEFAULT_LATEST_URL,
    private val userAgent: String = "MaterialMate-Android"
) : UpdateSource {

    override suspend fun fetchLatestRelease(): UpdateRelease = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            coroutineContext.ensureActive()
            connection = (URL(latestReleaseUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", userAgent)
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val rateLimited = code == 403 &&
                    (connection.getHeaderField("X-RateLimit-Remaining") == "0" ||
                        connection.readErrorText().contains("rate limit", ignoreCase = true))
                throw httpFailure(code, stage = UpdateFailureStage.CHECK, rateLimited = rateLimited)
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readAtMost(MAX_RELEASE_JSON_CHARS)
            }
            coroutineContext.ensureActive()
            try {
                GitHubReleaseParser.parse(body)
            } catch (error: UpdateFormatException) {
                throw UpdateException(error.message ?: "更新信息格式异常", UpdateFailureStage.CHECK, cause = error)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: UpdateException) {
            throw error
        } catch (error: IOException) {
            throw networkFailure(error, UpdateFailureStage.CHECK)
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val DEFAULT_LATEST_URL: String =
            "https://api.github.com/repos/GuoDaiYi/MaterialMate/releases/latest"

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_RELEASE_JSON_CHARS = 1_000_000
    }
}

/**
 * Streams the APK selected by the Release API into app-private cache storage.
 * Redirects are followed manually so every hop stays HTTPS; redirects are capped.
 */
class HttpUpdateDownloader(
    private val userAgent: String = "MaterialMate-Android"
) : UpdateDownloader {

    override suspend fun download(
        release: UpdateRelease,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
            throw UpdateException("无法创建更新缓存目录，请检查存储空间", UpdateFailureStage.DOWNLOAD, release)
        }
        if (targetFile.exists() && !targetFile.delete()) {
            throw UpdateException("无法清理旧的下载缓存，请重试", UpdateFailureStage.DOWNLOAD, release)
        }

        var connection: HttpURLConnection? = null
        var completed = false
        try {
            var currentUrl = URL(release.downloadUrl)
            if (!currentUrl.protocol.equals("https", ignoreCase = true)) {
                throw UpdateException("下载地址不安全，已取消更新", UpdateFailureStage.DOWNLOAD, release)
            }
            var redirects = 0
            while (true) {
                coroutineContext.ensureActive()
                val candidate = (currentUrl.openConnection() as? HttpURLConnection)
                    ?: throw UpdateException("无法打开安装包下载地址", UpdateFailureStage.DOWNLOAD, release)
                candidate.requestMethod = "GET"
                candidate.connectTimeout = CONNECT_TIMEOUT_MS
                candidate.readTimeout = READ_TIMEOUT_MS
                candidate.instanceFollowRedirects = false
                candidate.useCaches = false
                candidate.setRequestProperty("Accept", "application/octet-stream")
                candidate.setRequestProperty("User-Agent", userAgent)
                connection = candidate
                val code = candidate.responseCode
                if (code in 300..399) {
                    val location = candidate.getHeaderField("Location")
                        ?: throw UpdateException("安装包下载重定向地址缺失", UpdateFailureStage.DOWNLOAD, release)
                    candidate.disconnect()
                    connection = null
                    redirects++
                    if (redirects > MAX_REDIRECTS) {
                        throw UpdateException("安装包下载重定向次数过多，请稍后重试", UpdateFailureStage.DOWNLOAD, release)
                    }
                    currentUrl = URL(currentUrl, location)
                    if (!currentUrl.protocol.equals("https", ignoreCase = true)) {
                        throw UpdateException("下载地址不安全，已取消更新", UpdateFailureStage.DOWNLOAD, release)
                    }
                    continue
                }
                if (code !in 200..299) {
                    val rateLimited = code == 429 || code == 403 &&
                        candidate.readErrorText().contains("rate limit", ignoreCase = true)
                    throw httpFailure(
                        code = code,
                        stage = UpdateFailureStage.DOWNLOAD,
                        rateLimited = rateLimited,
                        release = release
                    )
                }
                break
            }

            val active = connection
                ?: throw UpdateException("无法连接安装包下载服务", UpdateFailureStage.DOWNLOAD, release)
            val expectedBytes = release.sizeBytes
            var downloaded = 0L
            var lastReported = 0L
            onProgress(0L, expectedBytes)
            active.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded > UPDATE_MAX_APK_BYTES) {
                            throw UpdateException("安装包大小异常，已取消下载", UpdateFailureStage.DOWNLOAD, release)
                        }
                        if (downloaded - lastReported >= PROGRESS_STEP_BYTES) {
                            onProgress(downloaded, expectedBytes)
                            lastReported = downloaded
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, expectedBytes)
            if (downloaded != expectedBytes) {
                throw UpdateException("安装包下载不完整，请重试", UpdateFailureStage.DOWNLOAD, release)
            }
            completed = true
        } catch (error: CancellationException) {
            throw error
        } catch (error: UpdateException) {
            throw error
        } catch (error: IOException) {
            throw networkFailure(error, UpdateFailureStage.DOWNLOAD, release)
        } finally {
            connection?.disconnect()
            if (!completed) runCatching { targetFile.delete() }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val COPY_BUFFER_BYTES = 32 * 1024
        private const val PROGRESS_STEP_BYTES = 64L * 1024L
    }
}

internal object UpdateHashes {
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xFF
            append(HEX[value ushr 4])
            append(HEX[value and 0x0F])
        }
    }

    private const val HEX = "0123456789abcdef"
}

private fun httpFailure(
    code: Int,
    stage: UpdateFailureStage,
    rateLimited: Boolean = false,
    release: UpdateRelease? = null
): UpdateException {
    val message = when {
        rateLimited -> "GitHub 更新服务访问受限，请稍后重试"
        code == 404 && stage == UpdateFailureStage.CHECK -> "尚未找到可用的发布版本"
        code == 404 -> "安装包下载地址不存在，请稍后重试"
        code == 403 || code == 429 -> "更新请求被暂时限制，请稍后重试"
        code in 500..599 -> "更新服务暂时不可用（HTTP $code），请稍后重试"
        stage == UpdateFailureStage.CHECK -> "检查更新失败（HTTP $code），请稍后重试"
        else -> "下载安装包失败（HTTP $code），请稍后重试"
    }
    return UpdateException(message, stage, release)
}

private fun networkFailure(
    error: IOException,
    stage: UpdateFailureStage,
    release: UpdateRelease? = null
): UpdateException {
    val action = if (stage == UpdateFailureStage.CHECK) "检查更新" else "下载安装包"
    val message = when (error) {
        is SocketTimeoutException -> "${action}超时，请检查网络后重试"
        is UnknownHostException, is ConnectException -> "无法连接更新服务，请检查网络后重试"
        is SSLException -> "无法建立安全连接，请检查网络或系统时间后重试"
        else -> "${action}失败，请检查网络后重试"
    }
    return UpdateException(message, stage, release, error)
}

private fun HttpURLConnection.readErrorText(): String = runCatching {
    errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readAtMost(8_192) }.orEmpty()
}.getOrDefault("")

private fun BufferedReader.readAtMost(limit: Int): String {
    val result = StringBuilder()
    val buffer = CharArray(4_096)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        if (result.length + read > limit) throw IOException("更新服务响应过大")
        result.append(buffer, 0, read)
    }
    return result.toString()
}
