package com.materialmate.app.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiConversationStoreTest {

    private fun userMsg(id: String, text: String, ts: Long) =
        AiChatMessage(id = id, role = ChatRole.USER, text = text, timestampMillis = ts)

    private fun assistantMsg(
        id: String,
        text: String,
        ts: Long,
        actions: List<PendingToolAction> = emptyList()
    ) = AiChatMessage(id = id, role = ChatRole.ASSISTANT, text = text, timestampMillis = ts, pendingActions = actions)

    @Test
    fun savesListsLoadsDeletesAndOrdersNewestFirst() {
        val dir = Files.createTempDirectory("ai_conv_store").toFile()
        try {
            val store = AiConversationStore(File(dir, "conversations.json"))
            val older = AiConversationRecord(
                id = "c1",
                title = "Older",
                createdAtMillis = 100L,
                updatedAtMillis = 200L,
                messages = listOf(userMsg("m1", "First question", 100L), assistantMsg("m2", "First answer", 200L))
            )
            val newer = AiConversationRecord(
                id = "c2",
                title = "Newer",
                createdAtMillis = 300L,
                updatedAtMillis = 400L,
                messages = listOf(userMsg("m3", "Second question", 300L))
            )
            store.saveConversation(older)
            store.saveConversation(newer)

            val summaries = store.listSummaries()
            assertEquals(listOf("c2", "c1"), summaries.map { it.id })
            assertEquals(1, summaries[0].messageCount)
            assertEquals(2, summaries[1].messageCount)

            val loaded = store.loadConversation("c1")
            assertNotNull(loaded)
            assertEquals(2, loaded!!.messages.size)
            assertEquals("First answer", loaded.messages[1].text)

            store.deleteConversation("c2")
            assertEquals(listOf("c1"), store.listSummaries().map { it.id })
            assertNull(store.loadConversation("c2"))

            store.clearAll()
            assertTrue(store.listSummaries().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun migratesLegacyHistoryAndNormalizesPendingActions() {
        val dir = Files.createTempDirectory("ai_conv_migrate").toFile()
        try {
            val legacy = File(dir, "ai_chat_history.json")
            val pending = PendingToolAction(
                callId = "w1",
                toolName = AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL,
                title = "删除料卷",
                summary = "删除 T1",
                details = listOf("单号" to "T1"),
                isDestructive = true,
                rawArgumentsJson = """{"ticket_no":"T1"}""",
                status = PendingActionStatus.PENDING
            )
            legacy.writeText(
                AiJson.stringify(
                    mapOf(
                        "version" to 1,
                        "messages" to listOf(
                            mapOf("id" to "u1", "role" to "USER", "text" to "Legacy chat question", "ts" to 1000L, "isError" to false, "traces" to emptyList<Any>(), "actions" to emptyList<Any>()),
                            mapOf(
                                "id" to "a1",
                                "role" to "ASSISTANT",
                                "text" to "Confirm?",
                                "ts" to 2000L,
                                "isError" to false,
                                "traces" to emptyList<Any>(),
                                "actions" to listOf(
                                    mapOf(
                                        "callId" to pending.callId,
                                        "tool" to pending.toolName,
                                        "title" to pending.title,
                                        "summary" to pending.summary,
                                        "details" to listOf(mapOf("k" to "单号", "v" to "T1")),
                                        "destructive" to true,
                                        "args" to pending.rawArgumentsJson,
                                        "status" to "PENDING",
                                        "result" to null
                                    )
                                )
                            )
                        )
                    )
                ),
                Charsets.UTF_8
            )

            val store = AiConversationStore(File(dir, "conversations.json"), legacyHistoryFile = legacy)
            val summaries = store.listSummaries()
            assertEquals(1, summaries.size)
            assertEquals("Legacy chat question", summaries[0].title)
            assertFalse("Legacy file must be removed after migration", legacy.exists())

            val loaded = store.loadConversation(summaries[0].id)!!
            assertEquals(PendingActionStatus.REJECTED, loaded.messages[1].pendingActions[0].status)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun capsStoredConversationsAndTruncatesTitle() {
        val dir = Files.createTempDirectory("ai_conv_cap").toFile()
        try {
            val store = AiConversationStore(File(dir, "conversations.json"))
            repeat(AiConversationStore.MAX_CONVERSATIONS + 5) { idx ->
                store.saveConversation(
                    AiConversationRecord(
                        id = "c$idx",
                        title = "",
                        createdAtMillis = idx.toLong(),
                        updatedAtMillis = idx.toLong(),
                        messages = listOf(userMsg("u$idx", "Prompt $idx", idx.toLong()))
                    )
                )
            }
            assertEquals(AiConversationStore.MAX_CONVERSATIONS, store.listSummaries().size)
            assertEquals("c34", store.listSummaries().first().id)

            val longTitle = deriveConversationTitle(listOf(userMsg("u", "123456789012345678901234567890", 1L)))
            assertEquals("123456789012345678901234…", longTitle)
        } finally {
            dir.deleteRecursively()
        }
    }
}
