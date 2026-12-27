package com.materialmate.app.data.ai

import java.io.File
import java.util.UUID

/**
 * Pure-Kotlin multi-conversation persistence store (zero Android imports, fully
 * JVM unit-testable). Never stores API keys — only UI chat transcripts and
 * resolved/expired action card snapshots.
 */
class AiConversationStore(
    private val conversationsFile: File,
    private val legacyHistoryFile: File? = null
) {

    private val lock = Any()

    fun listSummaries(): List<AiConversationSummary> = synchronized(lock) {
        loadAllLocked()
            .sortedByDescending { it.updatedAtMillis }
            .map { rec ->
                AiConversationSummary(
                    id = rec.id,
                    title = rec.title,
                    updatedAtMillis = rec.updatedAtMillis,
                    messageCount = rec.messages.size
                )
            }
    }

    fun loadConversation(id: String): AiConversationRecord? = synchronized(lock) {
        loadAllLocked().firstOrNull { it.id == id }
    }

    fun saveConversation(record: AiConversationRecord) = synchronized(lock) {
        val current = loadAllLocked().toMutableList()
        val trimmedMessages = record.messages.takeLast(MAX_MESSAGES_PER_CONVERSATION)
        val normalized = record.copy(
            title = record.title.ifBlank { deriveConversationTitle(trimmedMessages) },
            messages = trimmedMessages
        )
        val existingIdx = current.indexOfFirst { it.id == normalized.id }
        if (existingIdx >= 0) {
            current[existingIdx] = normalized
        } else {
            current += normalized
        }
        val capped = current
            .sortedByDescending { it.updatedAtMillis }
            .take(MAX_CONVERSATIONS)
        writeAllLocked(capped)
    }

    fun deleteConversation(id: String) = synchronized(lock) {
        val remaining = loadAllLocked().filterNot { it.id == id }
        writeAllLocked(remaining)
    }

    fun clearAll() = synchronized(lock) {
        if (conversationsFile.exists()) {
            runCatching { conversationsFile.delete() }
        }
        legacyHistoryFile?.let { legacy ->
            if (legacy.exists()) runCatching { legacy.delete() }
        }
    }

    private fun loadAllLocked(): List<AiConversationRecord> {
        val records = mutableListOf<AiConversationRecord>()
        if (conversationsFile.exists()) {
            runCatching {
                val root = AiJson.parseObject(conversationsFile.readText(Charsets.UTF_8))
                root.arr("conversations").orEmpty().forEach { entry ->
                    val map = entry as? Map<*, *> ?: return@forEach
                    deserializeConversation(map)?.let { records += it }
                }
            }
        }
        // One-time migration from legacy single-thread `ai_chat_history.json`
        val legacy = legacyHistoryFile
        if (legacy != null && legacy.exists()) {
            val migrated = runCatching {
                val root = AiJson.parseObject(legacy.readText(Charsets.UTF_8))
                val msgs = root.arr("messages").orEmpty().mapNotNull { entry ->
                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                    deserializeMessage(map)
                }.takeLast(MAX_MESSAGES_PER_CONVERSATION)
                if (msgs.isNotEmpty()) {
                    val created = msgs.first().timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val updated = msgs.last().timestampMillis.takeIf { it > 0L } ?: created
                    AiConversationRecord(
                        id = UUID.randomUUID().toString(),
                        title = deriveConversationTitle(msgs),
                        createdAtMillis = created,
                        updatedAtMillis = updated,
                        messages = msgs
                    )
                } else null
            }.getOrNull()
            if (migrated != null) {
                records += migrated
                writeAllLocked(records.sortedByDescending { it.updatedAtMillis }.take(MAX_CONVERSATIONS))
            }
            runCatching { legacy.delete() }
        }
        return records
    }

    private fun writeAllLocked(records: List<AiConversationRecord>) {
        runCatching {
            val parent = conversationsFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val payload = mapOf(
                "version" to 1,
                "conversations" to records.map(::serializeConversation)
            )
            val json = AiJson.stringify(payload)
            val temp = File(conversationsFile.parentFile, "${conversationsFile.name}.tmp")
            temp.writeText(json, Charsets.UTF_8)
            if (!temp.renameTo(conversationsFile)) {
                conversationsFile.writeText(json, Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    private fun serializeConversation(record: AiConversationRecord): Map<String, Any?> = mapOf(
        "id" to record.id,
        "title" to record.title,
        "createdAt" to record.createdAtMillis,
        "updatedAt" to record.updatedAtMillis,
        "messages" to record.messages.map(::serializeMessage)
    )

    private fun deserializeConversation(map: Map<*, *>): AiConversationRecord? {
        val id = map.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val messages = map.arr("messages").orEmpty().mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            deserializeMessage(m)
        }.takeLast(MAX_MESSAGES_PER_CONVERSATION)
        val created = map.long("createdAt") ?: messages.firstOrNull()?.timestampMillis ?: 0L
        val updated = map.long("updatedAt") ?: messages.lastOrNull()?.timestampMillis ?: created
        val title = map.str("title")?.takeIf { it.isNotBlank() } ?: deriveConversationTitle(messages)
        return AiConversationRecord(
            id = id,
            title = title,
            createdAtMillis = created,
            updatedAtMillis = updated,
            messages = messages
        )
    }

    private fun serializeMessage(message: AiChatMessage): Map<String, Any?> = mapOf(
        "id" to message.id,
        "role" to message.role.name,
        "text" to message.text,
        "ts" to message.timestampMillis,
        "isError" to message.isError,
        "traces" to message.toolTraces.map { trace ->
            mapOf(
                "tool" to trace.toolName,
                "label" to trace.label,
                "summary" to trace.summary
            )
        },
        "actions" to message.pendingActions.map { action ->
            mapOf(
                "callId" to action.callId,
                "tool" to action.toolName,
                "title" to action.title,
                "summary" to action.summary,
                "details" to action.details.map { (k, v) -> mapOf("k" to k, "v" to v) },
                "destructive" to action.isDestructive,
                "args" to action.rawArgumentsJson,
                "status" to action.status.name,
                "result" to action.resultMessage
            )
        }
    )

    private fun deserializeMessage(map: Map<*, *>): AiChatMessage? {
        val id = map.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val role = map.str("role")
            ?.let { name -> ChatRole.entries.firstOrNull { it.name == name } }
            ?: return null
        val text = map.str("text").orEmpty()
        val ts = map.long("ts") ?: 0L
        val isError = map.bool("isError") ?: false
        val traces = map.arr("traces").orEmpty().mapNotNull { entry ->
            val t = entry as? Map<*, *> ?: return@mapNotNull null
            ToolTraceItem(
                toolName = t.str("tool").orEmpty(),
                label = t.str("label").orEmpty(),
                summary = t.str("summary").orEmpty()
            )
        }
        val actions = map.arr("actions").orEmpty().mapNotNull { entry ->
            val a = entry as? Map<*, *> ?: return@mapNotNull null
            val callId = a.str("callId") ?: return@mapNotNull null
            val toolName = a.str("tool") ?: return@mapNotNull null
            val storedStatus = a.str("status")
                ?.let { name -> PendingActionStatus.entries.firstOrNull { it.name == name } }
                ?: PendingActionStatus.REJECTED
            // Any unresolved PENDING action from a previous session becomes REJECTED on restore
            // so opening an archived conversation can never fire a stale mutation.
            val safeStatus = when (storedStatus) {
                PendingActionStatus.PENDING, PendingActionStatus.EXECUTING -> PendingActionStatus.REJECTED
                else -> storedStatus
            }
            val details = a.arr("details").orEmpty().mapNotNull { pair ->
                val p = pair as? Map<*, *> ?: return@mapNotNull null
                val k = p.str("k") ?: return@mapNotNull null
                val v = p.str("v").orEmpty()
                k to v
            }
            PendingToolAction(
                callId = callId,
                toolName = toolName,
                title = a.str("title").orEmpty(),
                summary = a.str("summary").orEmpty(),
                details = details,
                isDestructive = a.bool("destructive") ?: false,
                rawArgumentsJson = a.str("args").orEmpty(),
                status = safeStatus,
                resultMessage = a.str("result") ?: if (safeStatus != storedStatus) "会话已结束，操作已过期" else null
            )
        }
        return AiChatMessage(
            id = id,
            role = role,
            text = text,
            timestampMillis = ts,
            toolTraces = traces,
            pendingActions = actions,
            isError = isError
        )
    }

    companion object {
        const val MAX_CONVERSATIONS = 30
        const val MAX_MESSAGES_PER_CONVERSATION = 60
    }
}
