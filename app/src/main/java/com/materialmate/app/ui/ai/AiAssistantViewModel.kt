package com.materialmate.app.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.materialmate.app.data.ai.AiChatMessage
import com.materialmate.app.data.ai.AiConfig
import com.materialmate.app.data.ai.AiConversationRecord
import com.materialmate.app.data.ai.AiConversationSummary
import com.materialmate.app.data.ai.AiProviderPreset
import com.materialmate.app.data.ai.ChatRole
import com.materialmate.app.data.ai.PendingActionStatus
import com.materialmate.app.data.ai.deriveConversationTitle
import com.materialmate.app.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class AiTestConnectionResult(
    val success: Boolean,
    val message: String
)

data class AiAssistantUiState(
    val config: AiConfig = AiConfig(),
    val activeConversationId: String? = null,
    val messages: List<AiChatMessage> = emptyList(),
    val conversations: List<AiConversationSummary> = emptyList(),
    val isThinking: Boolean = false,
    val progressLabel: String = "",
    val testingConnection: Boolean = false,
    val testResult: AiTestConnectionResult? = null,
    val fetchingModels: Boolean = false,
    val fetchedModels: List<String> = emptyList(),
    val fetchModelsError: String? = null
)

class AiAssistantViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val configRepo = container.aiConfigRepository
    private val engine = container.aiAgentEngine
    private val aiClient = container.aiClient

    private val _state = MutableStateFlow(AiAssistantUiState())
    val state: StateFlow<AiAssistantUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessages: SharedFlow<String> = _messages.asSharedFlow()

    private var activeJob: Job? = null
    private var activeCreatedAtMillis: Long = 0L
    private var lastHandledNonce: Int = -1

    init {
        viewModelScope.launch {
            configRepo.config.collect { config ->
                _state.update { it.copy(config = config) }
            }
        }
        viewModelScope.launch {
            // Only load summaries for the History sheet; always start with a fresh blank chat.
            val summaries = configRepo.listConversationSummaries()
            _state.update { it.copy(conversations = summaries) }
        }
    }

    /**
     * Called with the monotonically increasing open nonce from `MaterialMateApp`.
     * Opening the AI screen increments the nonce -> starts a clean fresh chat;
     * configuration changes keep the same nonce -> preserve the active conversation.
     */
    fun ensureFreshSession(nonce: Int) {
        if (nonce == lastHandledNonce) return
        lastHandledNonce = nonce
        startNewConversation()
    }

    fun startNewConversation() {
        activeJob?.cancel()
        activeJob = null
        activeCreatedAtMillis = 0L
        engine.resetSession()
        _state.update {
            it.copy(
                activeConversationId = null,
                messages = emptyList(),
                isThinking = false,
                progressLabel = ""
            )
        }
        refreshConversations()
    }

    fun openConversation(id: String) {
        activeJob?.cancel()
        activeJob = null
        viewModelScope.launch {
            val record = configRepo.loadConversation(id) ?: return@launch
            activeCreatedAtMillis = record.createdAtMillis
            engine.restoreSession(record.messages)
            _state.update {
                it.copy(
                    activeConversationId = record.id,
                    messages = record.messages,
                    isThinking = false,
                    progressLabel = ""
                )
            }
        }
    }

    fun deleteConversation(id: String, isEnglish: Boolean) {
        viewModelScope.launch {
            configRepo.deleteConversation(id)
            if (_state.value.activeConversationId == id) {
                startNewConversation()
            } else {
                refreshConversations()
            }
            _messages.tryEmit(if (isEnglish) "Conversation deleted" else "已删除该条对话")
        }
    }

    fun clearAllConversations(isEnglish: Boolean) {
        activeJob?.cancel()
        activeJob = null
        activeCreatedAtMillis = 0L
        engine.resetSession()
        _state.update {
            it.copy(
                activeConversationId = null,
                messages = emptyList(),
                conversations = emptyList(),
                isThinking = false,
                progressLabel = ""
            )
        }
        viewModelScope.launch {
            configRepo.clearAllConversations()
            _messages.tryEmit(if (isEnglish) "All chat history cleared" else "已清空全部历史对话")
        }
    }

    fun sendMessage(rawText: String, isEnglish: Boolean) {
        val text = rawText.trim()
        if (text.isEmpty() || _state.value.isThinking) return
        val config = _state.value.config
        if (!config.hasApiKey) {
            _messages.tryEmit(if (isEnglish) "Please configure your API Key first." else "请先配置 API Key")
            return
        }

        val userMsg = AiChatMessage(
            id = UUID.randomUUID().toString(),
            role = ChatRole.USER,
            text = text,
            timestampMillis = System.currentTimeMillis()
        )
        appendMessageAndPersist(userMsg)
        _state.update {
            it.copy(
                isThinking = true,
                progressLabel = if (isEnglish) "Thinking…" else "正在思考…"
            )
        }

        activeJob = viewModelScope.launch {
            val apiKey = configRepo.readApiKey()
            if (apiKey.isEmpty()) {
                _state.update { it.copy(isThinking = false, progressLabel = "") }
                appendMessageAndPersist(
                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = ChatRole.ASSISTANT,
                        text = if (isEnglish) "API Key is missing or unreadable. Please re-enter it in settings." else "本机 API Key 缺失或已失效，请在设置中重新填写。",
                        timestampMillis = System.currentTimeMillis(),
                        isError = true
                    )
                )
                return@launch
            }

            val result = engine.sendUserMessage(
                userText = text,
                config = config,
                apiKey = apiKey,
                isEnglish = isEnglish,
                onProgress = { label ->
                    _state.update { it.copy(progressLabel = label) }
                }
            )
            _state.update { it.copy(isThinking = false, progressLabel = "") }
            appendMessageAndPersist(
                AiChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = ChatRole.ASSISTANT,
                    text = result.assistantText,
                    timestampMillis = System.currentTimeMillis(),
                    toolTraces = result.toolTraces,
                    pendingActions = result.pendingActions,
                    isError = result.isError
                )
            )
        }
    }

    fun cancelInFlight() {
        activeJob?.cancel()
        activeJob = null
        _state.update { it.copy(isThinking = false, progressLabel = "") }
    }

    fun resolveAction(messageId: String, callId: String, approved: Boolean, isEnglish: Boolean) {
        val currentMsg = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val action = currentMsg.pendingActions.firstOrNull { it.callId == callId } ?: return
        if (action.status != PendingActionStatus.PENDING) return

        updateActionStatus(messageId, callId, PendingActionStatus.EXECUTING, null)
        viewModelScope.launch {
            val config = _state.value.config
            val apiKey = configRepo.readApiKey()
            val resolution = engine.resolvePendingAction(
                action = action,
                approved = approved,
                config = config,
                apiKey = apiKey,
                isEnglish = isEnglish
            )
            val exec = resolution.executionResult
            val newStatus = when {
                !approved -> PendingActionStatus.REJECTED
                exec?.success == true -> PendingActionStatus.EXECUTED
                else -> PendingActionStatus.FAILED
            }
            updateActionStatus(messageId, callId, newStatus, exec?.displayMessage)
            if (approved && exec != null) {
                _messages.tryEmit(exec.displayMessage)
            }
            resolution.followUpText?.takeIf { it.isNotBlank() }?.let { followUp ->
                appendMessageAndPersist(
                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = ChatRole.ASSISTANT,
                        text = followUp,
                        timestampMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun resolveAllPendingActions(messageId: String, approved: Boolean, isEnglish: Boolean) {
        val currentMsg = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val targets = currentMsg.pendingActions.filter { it.status == PendingActionStatus.PENDING }
        if (targets.isEmpty()) return

        targets.forEach { action ->
            updateActionStatus(messageId, action.callId, PendingActionStatus.EXECUTING, null)
        }
        viewModelScope.launch {
            val config = _state.value.config
            val apiKey = configRepo.readApiKey()
            var okCount = 0
            var failCount = 0
            var followUp: String? = null
            for (action in targets) {
                val resolution = engine.resolvePendingAction(
                    action = action,
                    approved = approved,
                    config = config,
                    apiKey = apiKey,
                    isEnglish = isEnglish
                )
                val exec = resolution.executionResult
                val newStatus = when {
                    !approved -> PendingActionStatus.REJECTED
                    exec?.success == true -> {
                        okCount++
                        PendingActionStatus.EXECUTED
                    }
                    else -> {
                        failCount++
                        PendingActionStatus.FAILED
                    }
                }
                updateActionStatus(messageId, action.callId, newStatus, exec?.displayMessage)
                if (!resolution.followUpText.isNullOrBlank()) {
                    followUp = resolution.followUpText
                }
            }
            val toast = when {
                !approved -> if (isEnglish) "Cancelled all pending actions" else "已取消全部待确认操作"
                failCount == 0 -> if (isEnglish) "Batch done: $okCount succeeded" else "批量完成：成功 $okCount 项"
                else -> if (isEnglish) "Batch done: $okCount succeeded, $failCount failed" else "批量完成：成功 $okCount 项，失败 $failCount 项"
            }
            _messages.tryEmit(toast)
            followUp?.let { text ->
                appendMessageAndPersist(
                    AiChatMessage(
                        id = UUID.randomUUID().toString(),
                        role = ChatRole.ASSISTANT,
                        text = text,
                        timestampMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun saveConfig(
        provider: AiProviderPreset,
        baseUrl: String,
        model: String,
        customInstruction: String,
        newApiKey: String?,
        isEnglish: Boolean,
        onSaved: () -> Unit = {}
    ) {
        val cleanUrl = baseUrl.trim()
        val cleanModel = model.trim()
        if (cleanUrl.isEmpty() || !cleanUrl.lowercase().startsWith("https://")) {
            _messages.tryEmit(if (isEnglish) "Base URL must start with https://" else "API 地址必须以 https:// 开头")
            return
        }
        if (cleanModel.isEmpty()) {
            _messages.tryEmit(if (isEnglish) "Please enter a model name" else "请填写模型名称")
            return
        }
        viewModelScope.launch {
            configRepo.saveConfig(
                provider = provider,
                baseUrl = cleanUrl,
                model = cleanModel,
                customInstruction = customInstruction,
                newApiKey = newApiKey?.takeIf { it.isNotBlank() }
            )
            _state.update { it.copy(testResult = null) }
            _messages.tryEmit(if (isEnglish) "AI settings saved" else "AI 配置已保存")
            onSaved()
        }
    }

    fun clearApiKey(isEnglish: Boolean) {
        viewModelScope.launch {
            configRepo.clearApiKey()
            _state.update { it.copy(testResult = null, fetchedModels = emptyList(), fetchModelsError = null) }
            _messages.tryEmit(if (isEnglish) "Saved API Key cleared" else "已清除本机保存的 API Key")
        }
    }

    fun clearTestResult() {
        _state.update { it.copy(testResult = null, fetchedModels = emptyList(), fetchModelsError = null) }
    }

    fun clearFetchedModels() {
        _state.update { it.copy(fetchedModels = emptyList(), fetchModelsError = null) }
    }

    fun fetchAvailableModels(baseUrl: String, candidateApiKey: String, isEnglish: Boolean) {
        if (_state.value.fetchingModels) return
        _state.update { it.copy(fetchingModels = true, fetchModelsError = null) }
        viewModelScope.launch {
            val effectiveKey = candidateApiKey.trim().ifEmpty { configRepo.readApiKey() }
            if (effectiveKey.isEmpty()) {
                _state.update {
                    it.copy(
                        fetchingModels = false,
                        fetchModelsError = if (isEnglish) "Enter an API Key first" else "请先输入 API Key"
                    )
                }
                return@launch
            }
            val res = runCatching { aiClient.fetchModels(baseUrl = baseUrl, apiKey = effectiveKey) }
            _state.update {
                res.fold(
                    onSuccess = { models ->
                        it.copy(
                            fetchingModels = false,
                            fetchedModels = models,
                            fetchModelsError = if (models.isEmpty()) {
                                if (isEnglish) "No models returned" else "接口未返回可用模型"
                            } else null
                        )
                    },
                    onFailure = { err ->
                        it.copy(
                            fetchingModels = false,
                            fetchModelsError = err.message ?: if (isEnglish) "Failed to fetch models" else "拉取模型失败"
                        )
                    }
                )
            }
        }
    }

    fun testConnection(baseUrl: String, model: String, candidateApiKey: String, isEnglish: Boolean) {
        if (_state.value.testingConnection) return
        _state.update { it.copy(testingConnection = true, testResult = null) }
        viewModelScope.launch {
            val effectiveKey = candidateApiKey.trim().ifEmpty { configRepo.readApiKey() }
            if (effectiveKey.isEmpty()) {
                _state.update {
                    it.copy(
                        testingConnection = false,
                        testResult = AiTestConnectionResult(
                            success = false,
                            message = if (isEnglish) "Please enter an API Key first" else "请先输入 API Key"
                        )
                    )
                }
                return@launch
            }
            val result = runCatching {
                aiClient.testConnection(baseUrl = baseUrl, apiKey = effectiveKey, model = model)
            }
            _state.update {
                it.copy(
                    testingConnection = false,
                    testResult = result.fold(
                        onSuccess = { reply ->
                            AiTestConnectionResult(
                                success = true,
                                message = if (isEnglish) "Connected ($reply)" else "连接成功（$reply）"
                            )
                        },
                        onFailure = { error ->
                            AiTestConnectionResult(
                                success = false,
                                message = error.message ?: if (isEnglish) "Connection failed" else "连接失败"
                            )
                        }
                    )
                )
            }
        }
    }

    private fun refreshConversations() {
        viewModelScope.launch {
            val summaries = configRepo.listConversationSummaries()
            _state.update { it.copy(conversations = summaries) }
        }
    }

    private fun appendMessageAndPersist(message: AiChatMessage) {
        val now = System.currentTimeMillis()
        val id = _state.value.activeConversationId ?: UUID.randomUUID().toString()
        if (activeCreatedAtMillis == 0L) activeCreatedAtMillis = now
        val updated = (_state.value.messages + message).takeLast(60)
        _state.update { it.copy(activeConversationId = id, messages = updated) }
        persistConversation(id, activeCreatedAtMillis, now, updated)
    }

    private fun updateActionStatus(
        messageId: String,
        callId: String,
        status: PendingActionStatus,
        resultMessage: String?
    ) {
        val id = _state.value.activeConversationId ?: return
        val updated = _state.value.messages.map { msg ->
            if (msg.id != messageId) msg
            else msg.copy(
                pendingActions = msg.pendingActions.map { action ->
                    if (action.callId != callId) action
                    else action.copy(status = status, resultMessage = resultMessage)
                }
            )
        }
        _state.update { it.copy(messages = updated) }
        persistConversation(id, activeCreatedAtMillis, System.currentTimeMillis(), updated)
    }

    private fun persistConversation(
        id: String,
        createdAt: Long,
        updatedAt: Long,
        messages: List<AiChatMessage>
    ) {
        val record = AiConversationRecord(
            id = id,
            title = deriveConversationTitle(messages),
            createdAtMillis = createdAt,
            updatedAtMillis = updatedAt,
            messages = messages
        )
        viewModelScope.launch {
            configRepo.saveConversation(record)
            val summaries = configRepo.listConversationSummaries()
            _state.update { it.copy(conversations = summaries) }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AiAssistantViewModel(container) as T
            }
    }
}
