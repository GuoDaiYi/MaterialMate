package com.materialmate.app.data.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private val Context.aiSettingsDataStore by preferencesDataStore(name = "materialmate_ai_settings")

/**
 * Persists non-secret AI settings in a dedicated DataStore, delegates the API
 * key exclusively to [AiSecretStore], and delegates multi-conversation history
 * to [AiConversationStore]. Never stores API keys in chat transcripts or DataStore.
 */
class AiConfigRepository(
    private val context: Context,
    private val secretStore: AiSecretStore,
    private val conversationStore: AiConversationStore = AiConversationStore(
        conversationsFile = File(context.applicationContext.filesDir, "ai_conversations.json"),
        legacyHistoryFile = File(context.applicationContext.filesDir, "ai_chat_history.json")
    )
) {

    private val providerKey = stringPreferencesKey("provider")
    private val baseUrlKey = stringPreferencesKey("base_url")
    private val modelKey = stringPreferencesKey("model")
    private val customInstructionKey = stringPreferencesKey("custom_instruction")

    private val keyMeta = MutableStateFlow(readKeyMeta())

    private val safePreferences = context.aiSettingsDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val config: Flow<AiConfig> = combine(safePreferences, keyMeta) { prefs, meta ->
        val provider = prefs[providerKey]
            ?.let { name -> AiProviderPreset.entries.firstOrNull { it.name == name } }
            ?: AiProviderPreset.DEEPSEEK
        val baseUrl = prefs[baseUrlKey] ?: provider.defaultBaseUrl
        val model = prefs[modelKey] ?: provider.defaultModel
        val customInstruction = prefs[customInstructionKey].orEmpty()
        AiConfig(
            provider = provider,
            baseUrl = baseUrl,
            model = model,
            customInstruction = customInstruction,
            hasApiKey = meta.first,
            maskedApiKey = meta.second
        )
    }

    suspend fun saveConfig(
        provider: AiProviderPreset,
        baseUrl: String,
        model: String,
        customInstruction: String,
        newApiKey: String?
    ) {
        withContext(Dispatchers.IO) {
            if (newApiKey != null) {
                secretStore.saveApiKey(newApiKey)
                keyMeta.value = readKeyMeta()
            }
        }
        context.aiSettingsDataStore.edit { prefs ->
            prefs[providerKey] = provider.name
            prefs[baseUrlKey] = baseUrl.trim()
            prefs[modelKey] = model.trim()
            prefs[customInstructionKey] = customInstruction.trim().take(1_000)
        }
    }

    suspend fun clearApiKey() {
        withContext(Dispatchers.IO) {
            secretStore.clearApiKey()
            keyMeta.value = false to ""
        }
    }

    suspend fun readApiKey(): String = withContext(Dispatchers.IO) {
        secretStore.loadApiKey()
    }

    suspend fun listConversationSummaries(): List<AiConversationSummary> = withContext(Dispatchers.IO) {
        conversationStore.listSummaries()
    }

    suspend fun loadConversation(id: String): AiConversationRecord? = withContext(Dispatchers.IO) {
        conversationStore.loadConversation(id)
    }

    suspend fun saveConversation(record: AiConversationRecord) = withContext(Dispatchers.IO) {
        conversationStore.saveConversation(record)
    }

    suspend fun deleteConversation(id: String) = withContext(Dispatchers.IO) {
        conversationStore.deleteConversation(id)
    }

    suspend fun clearAllConversations() = withContext(Dispatchers.IO) {
        conversationStore.clearAll()
    }

    private fun readKeyMeta(): Pair<Boolean, String> {
        val raw = secretStore.loadApiKey()
        return if (raw.isNotEmpty()) true to maskApiKey(raw) else false to ""
    }
}
