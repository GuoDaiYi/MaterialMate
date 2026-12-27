package com.materialmate.app.data.ai

enum class AiProviderPreset(
    val displayNameZh: String,
    val displayNameEn: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>
) {
    DEEPSEEK(
        displayNameZh = "DeepSeek",
        displayNameEn = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-flash",
        suggestedModels = listOf("deepseek-flash", "deepseek-v4-pro")
    ),
    OPENAI(
        displayNameZh = "OpenAI",
        displayNameEn = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-6-luna",
        suggestedModels = listOf("gpt-6-luna", "gpt-6.1-terra", "gpt-6.2-sol")
    ),
    QWEN(
        displayNameZh = "通义千问",
        displayNameEn = "Qwen",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-plus",
        suggestedModels = listOf("qwen-plus", "qwen-flash", "qwen-turbo")
    ),
    GEMINI(
        displayNameZh = "Gemini",
        displayNameEn = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-3.5-flash-lite",
        suggestedModels = listOf("gemini-3.5-flash-lite", "gemini-3.5-flash")
    ),
    SILICONFLOW(
        displayNameZh = "硅基流动",
        displayNameEn = "SiliconFlow",
        defaultBaseUrl = "https://api.siliconflow.cn/v1",
        defaultModel = "Qwen/Qwen3-32B",
        suggestedModels = listOf("Qwen/Qwen3-32B", "deepseek-ai/DeepSeek-V3.2", "Qwen/Qwen3-8B")
    ),
    ZHIPU(
        displayNameZh = "智谱 GLM",
        displayNameEn = "Zhipu GLM",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        defaultModel = "glm-4.7-flash",
        suggestedModels = listOf("glm-4.7-flash", "glm-4.5-flash", "glm-4-plus")
    ),
    CUSTOM(
        displayNameZh = "自定义",
        displayNameEn = "Custom",
        defaultBaseUrl = "",
        defaultModel = "",
        suggestedModels = emptyList()
    );

    fun displayName(isEnglish: Boolean): String = if (isEnglish) displayNameEn else displayNameZh
}

/**
 * Non-secret AI configuration exposed to the UI. Never carries the raw API key;
 * only [hasApiKey] and [maskedApiKey] are exposed outside the secret store.
 */
data class AiConfig(
    val provider: AiProviderPreset = AiProviderPreset.DEEPSEEK,
    val baseUrl: String = AiProviderPreset.DEEPSEEK.defaultBaseUrl,
    val model: String = AiProviderPreset.DEEPSEEK.defaultModel,
    val customInstruction: String = "",
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = ""
)

fun maskApiKey(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.length <= 8) return "••••"
    return "${trimmed.take(3)}••••${trimmed.takeLast(4)}"
}

/** OpenAI-compatible wire message sent to / received from `/chat/completions`. */
data class AiWireMessage(
    val role: String,
    val content: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null
)

data class AiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class AiToolDefinition(
    val name: String,
    val description: String,
    val parametersSchema: Map<String, Any?>,
    val isMutation: Boolean,
    val isDestructive: Boolean = false
)

data class AiCompletionResponse(
    val content: String?,
    val toolCalls: List<AiToolCall>
)

enum class PendingActionStatus {
    PENDING,
    EXECUTING,
    EXECUTED,
    REJECTED,
    FAILED
}

data class PendingToolAction(
    val callId: String,
    val toolName: String,
    val title: String,
    val summary: String,
    val details: List<Pair<String, String>>,
    val isDestructive: Boolean,
    val rawArgumentsJson: String,
    val status: PendingActionStatus = PendingActionStatus.PENDING,
    val resultMessage: String? = null
)

data class ToolTraceItem(
    val toolName: String,
    val label: String,
    val summary: String
)

enum class ChatRole {
    USER,
    ASSISTANT
}

data class AiChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val timestampMillis: Long,
    val toolTraces: List<ToolTraceItem> = emptyList(),
    val pendingActions: List<PendingToolAction> = emptyList(),
    val isError: Boolean = false
)

data class AiConversationSummary(
    val id: String,
    val title: String,
    val updatedAtMillis: Long,
    val messageCount: Int
)

data class AiConversationRecord(
    val id: String,
    val title: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val messages: List<AiChatMessage>
)

fun deriveConversationTitle(messages: List<AiChatMessage>, fallback: String = "新对话"): String {
    val firstUser = messages.firstOrNull { it.role == ChatRole.USER && it.text.isNotBlank() }?.text
        ?: return fallback
    val singleLine = firstUser.replace(Regex("\\s+"), " ").trim()
    if (singleLine.isEmpty()) return fallback
    return if (singleLine.length <= 24) singleLine else singleLine.take(24).trimEnd() + "…"
}
