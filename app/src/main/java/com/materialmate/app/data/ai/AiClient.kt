package com.materialmate.app.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

class AiClientException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface AiClient {
    suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<AiWireMessage>,
        tools: List<AiToolDefinition>
    ): AiCompletionResponse

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ): String

    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String
    ): List<String>
}

/**
 * Dependency-free OpenAI-compatible Chat Completions client built on
 * `HttpURLConnection` (works with DeepSeek, OpenAI, Qwen/DashScope, Gemini
 * OpenAI endpoint, SiliconFlow, Zhipu GLM, and custom HTTPS proxies).
 *
 * Security guarantees:
 * - Strictly requires `https://` URLs.
 * - Never logs request headers or API keys.
 * - Redacts the API key from all surfaced error snippets.
 */
class OpenAiCompatibleClient : AiClient {

    override suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<AiWireMessage>,
        tools: List<AiToolDefinition>
    ): AiCompletionResponse = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        if (cleanKey.isEmpty()) throw AiClientException("请先配置 API Key")
        if (cleanModel.isEmpty()) throw AiClientException("请先填写模型名称")
        val endpoint = normalizeEndpoint(baseUrl)
        val bodyJson = buildRequestBody(cleanModel, messages, tools)

        var connection: HttpURLConnection? = null
        try {
            coroutineContext.ensureActive()
            connection = (endpoint.openConnection() as? HttpURLConnection)
                ?: throw AiClientException("无法建立 HTTP 连接")
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.doOutput = true
            connection.useCaches = false
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $cleanKey")
            connection.setRequestProperty("User-Agent", USER_AGENT)

            connection.outputStream.use { out ->
                out.write(bodyJson.toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                val errBody = connection.readErrorSnippet()
                throw mapHttpError(code, errBody, cleanKey)
            }

            val responseBody = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readAtMost(MAX_RESPONSE_CHARS)
            }
            coroutineContext.ensureActive()
            parseCompletionResponse(responseBody)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiClientException) {
            throw error
        } catch (error: IOException) {
            throw mapIoError(error)
        } finally {
            connection?.disconnect()
        }
    }

    override suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ): String {
        val response = complete(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            messages = listOf(
                AiWireMessage(role = "user", content = "Reply with only OK.")
            ),
            tools = emptyList()
        )
        return response.content?.trim().takeIf { !it.isNullOrEmpty() } ?: "OK"
    }

    override suspend fun fetchModels(
        baseUrl: String,
        apiKey: String
    ): List<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) throw AiClientException("请先填写 API Key")
        val endpoint = normalizeModelsEndpoint(baseUrl)
        var connection: HttpURLConnection? = null
        try {
            coroutineContext.ensureActive()
            connection = (endpoint.openConnection() as? HttpURLConnection)
                ?: throw AiClientException("无法建立 HTTP 连接")
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = CONNECT_TIMEOUT_MS
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $cleanKey")
            connection.setRequestProperty("User-Agent", USER_AGENT)

            val code = connection.responseCode
            if (code !in 200..299) {
                val errBody = connection.readErrorSnippet()
                throw mapHttpError(code, errBody, cleanKey)
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readAtMost(MAX_RESPONSE_CHARS)
            }
            coroutineContext.ensureActive()
            parseModelsResponse(body)
        } catch (error: CancellationException) {
            throw error
        } catch (error: AiClientException) {
            throw error
        } catch (error: IOException) {
            throw mapIoError(error)
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_RESPONSE_CHARS = 2_000_000
        private const val MAX_ERROR_CHARS = 8_192
        private const val USER_AGENT = "MaterialMate-Android"

        /**
         * Validates and normalizes an OpenAI-compatible base URL into the full
         * `/chat/completions` HTTPS endpoint.
         */
        fun normalizeEndpoint(rawBaseUrl: String): URL {
            val trimmed = rawBaseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) throw AiClientException("请先填写 API 地址（Base URL）")
            val uri = try {
                URI(trimmed)
            } catch (e: Exception) {
                throw AiClientException("API 地址格式不正确", e)
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https") {
                throw AiClientException("为保护 API Key 安全，仅支持 HTTPS 地址")
            }
            if (uri.host.isNullOrBlank()) {
                throw AiClientException("API 地址缺少主机名")
            }
            val full = if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/chat/completions"
            }
            return try {
                URL(full)
            } catch (e: Exception) {
                throw AiClientException("API 地址格式不正确", e)
            }
        }

        fun normalizeModelsEndpoint(rawBaseUrl: String): URL {
            val chatUrl = normalizeEndpoint(rawBaseUrl).toString()
            val base = chatUrl.removeSuffix("/chat/completions").trimEnd('/')
            val modelsUrl = if (base.endsWith("/models", ignoreCase = true)) base else "$base/models"
            return try {
                URL(modelsUrl)
            } catch (e: Exception) {
                throw AiClientException("API 地址格式不正确", e)
            }
        }

        fun parseModelsResponse(json: String): List<String> {
            val root = try {
                AiJson.parseObject(json)
            } catch (e: Exception) {
                throw AiClientException("模型列表格式异常，无法解析 JSON", e)
            }
            root.obj("error")?.let { err ->
                val msg = err.str("message")?.takeIf { it.isNotBlank() } ?: "未知服务错误"
                throw AiClientException("拉取模型列表失败：$msg")
            }
            return root.arr("data").orEmpty()
                .mapNotNull { entry -> (entry as? Map<*, *>)?.str("id")?.trim()?.takeIf { it.isNotEmpty() } }
                .distinct()
                .sorted()
                .take(40)
        }

        fun buildRequestBody(
            model: String,
            messages: List<AiWireMessage>,
            tools: List<AiToolDefinition>
        ): String {
            val wireMessages = messages.map { msg ->
                val map = LinkedHashMap<String, Any?>()
                map["role"] = msg.role
                if (msg.content != null) {
                    map["content"] = msg.content
                } else if (msg.role == "assistant" && msg.toolCalls.isNotEmpty()) {
                    map["content"] = null
                }
                if (msg.toolCalls.isNotEmpty()) {
                    map["tool_calls"] = msg.toolCalls.map { call ->
                        mapOf(
                            "id" to call.id,
                            "type" to "function",
                            "function" to mapOf(
                                "name" to call.name,
                                "arguments" to call.argumentsJson.ifBlank { "{}" }
                            )
                        )
                    }
                }
                if (msg.toolCallId != null) {
                    map["tool_call_id"] = msg.toolCallId
                }
                if (msg.toolName != null && msg.role == "tool") {
                    map["name"] = msg.toolName
                }
                map
            }
            val payload = LinkedHashMap<String, Any?>()
            payload["model"] = model
            payload["messages"] = wireMessages
            payload["temperature"] = 0.3
            if (tools.isNotEmpty()) {
                payload["tools"] = tools.map { def ->
                    mapOf(
                        "type" to "function",
                        "function" to mapOf(
                            "name" to def.name,
                            "description" to def.description,
                            "parameters" to def.parametersSchema
                        )
                    )
                }
                payload["tool_choice"] = "auto"
            }
            return AiJson.stringify(payload)
        }

        fun parseCompletionResponse(json: String): AiCompletionResponse {
            val root = try {
                AiJson.parseObject(json)
            } catch (e: Exception) {
                throw AiClientException("模型返回格式异常，无法解析 JSON", e)
            }
            root.obj("error")?.let { err ->
                val msg = err.str("message")?.takeIf { it.isNotBlank() } ?: "未知服务错误"
                throw AiClientException("AI 服务返回错误：$msg")
            }
            val choices = root.arr("choices").orEmpty()
            val firstChoice = choices.firstOrNull() as? Map<*, *>
                ?: throw AiClientException("AI 服务未返回候选回复")
            val message = firstChoice.obj("message")
                ?: throw AiClientException("AI 服务返回缺少 message 字段")

            val content = when (val rawContent = message["content"]) {
                is String -> rawContent
                is List<*> -> rawContent.mapNotNull { part ->
                    (part as? Map<*, *>)?.str("text")
                }.joinToString("").takeIf { it.isNotEmpty() }
                else -> null
            }

            val rawToolCalls = message.arr("tool_calls").orEmpty()
            val toolCalls = rawToolCalls.mapIndexedNotNull { idx, entry ->
                val callMap = entry as? Map<*, *> ?: return@mapIndexedNotNull null
                val fn = callMap.obj("function") ?: return@mapIndexedNotNull null
                val name = fn.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
                val id = callMap.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: "call_$idx"
                val argsRaw = fn["arguments"]
                val argsJson = when (argsRaw) {
                    is String -> argsRaw.ifBlank { "{}" }
                    is Map<*, *> -> AiJson.stringify(argsRaw)
                    else -> "{}"
                }
                AiToolCall(id = id, name = name, argumentsJson = argsJson)
            }

            return AiCompletionResponse(content = content, toolCalls = toolCalls)
        }

        fun sanitizeErrorText(raw: String, apiKey: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            var safe = trimmed
            val cleanKey = apiKey.trim()
            if (cleanKey.length >= 4) {
                safe = safe.replace(cleanKey, "[REDACTED]")
            }
            // Strip any accidental bearer tokens echoed back by a proxy.
            safe = safe.replace(Regex("(?i)Bearer\\s+\\S+"), "Bearer [REDACTED]")
            return safe.replace('\n', ' ').replace('\r', ' ').take(240)
        }

        private fun mapHttpError(code: Int, rawBody: String, apiKey: String): AiClientException {
            val extractedMessage = runCatching {
                val root = AiJson.parseObject(rawBody)
                root.obj("error")?.str("message") ?: root.str("message")
            }.getOrNull().orEmpty()
            val detail = sanitizeErrorText(extractedMessage.ifBlank { rawBody }, apiKey)
            val baseMessage = when (code) {
                401 -> "API Key 无效或未授权（HTTP 401）"
                403 -> "没有访问权限或账户受限（HTTP 403）"
                404 -> "API 地址或模型名称不存在（HTTP 404）"
                429 -> "请求过于频繁或额度不足（HTTP 429）"
                in 500..599 -> "AI 服务暂时不可用（HTTP $code）"
                else -> "AI 请求失败（HTTP $code）"
            }
            return AiClientException(if (detail.isNotEmpty()) "$baseMessage：$detail" else baseMessage)
        }

        private fun mapIoError(error: IOException): AiClientException {
            val message = when (error) {
                is SocketTimeoutException -> "AI 请求超时，请检查网络或稍后重试"
                is UnknownHostException, is ConnectException -> "无法连接到 AI 服务，请检查网络与 API 地址"
                is SSLException -> "无法建立 HTTPS 安全连接，请检查网络或系统时间"
                else -> "网络请求失败，请检查网络后重试"
            }
            return AiClientException(message, error)
        }

        private fun HttpURLConnection.readErrorSnippet(): String = runCatching {
            errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readAtMost(MAX_ERROR_CHARS) }.orEmpty()
        }.getOrDefault("")

        private fun BufferedReader.readAtMost(limit: Int): String {
            val result = StringBuilder()
            val buffer = CharArray(4_096)
            while (true) {
                val read = read(buffer)
                if (read < 0) break
                if (result.length + read > limit) throw IOException("Response exceeds maximum allowed size")
                result.append(buffer, 0, read)
            }
            return result.toString()
        }
    }
}
