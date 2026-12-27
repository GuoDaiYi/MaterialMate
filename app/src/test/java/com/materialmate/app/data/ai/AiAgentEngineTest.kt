package com.materialmate.app.data.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AiAgentEngineTest {

    private val testConfig = AiConfig(
        provider = AiProviderPreset.DEEPSEEK,
        baseUrl = "https://api.deepseek.com/v1",
        model = "deepseek-chat",
        hasApiKey = true,
        maskedApiKey = "dum••••key"
    )

    private class FakeAiClient(
        private val responses: MutableList<AiCompletionResponse>
    ) : AiClient {
        val calls = mutableListOf<List<AiWireMessage>>()
        override suspend fun complete(
            baseUrl: String,
            apiKey: String,
            model: String,
            messages: List<AiWireMessage>,
            tools: List<AiToolDefinition>
        ): AiCompletionResponse {
            calls += messages.toList()
            return if (responses.isNotEmpty()) responses.removeAt(0)
            else AiCompletionResponse("done", emptyList())
        }

        override suspend fun testConnection(baseUrl: String, apiKey: String, model: String): String = "OK"

        override suspend fun fetchModels(baseUrl: String, apiKey: String): List<String> = emptyList()
    }

    private class FakeToolbox : AiToolbox {
        val readCalls = mutableListOf<String>()
        val preparedCalls = mutableListOf<String>()
        val executedCalls = mutableListOf<String>()
        var failValidationOnce = false

        override suspend fun executeReadTool(call: AiToolCall): ReadToolResult {
            readCalls += call.name
            return ReadToolResult(
                trace = ToolTraceItem(call.name, call.name, "ok"),
                jsonPayload = """{"ok":true,"tool":"${call.name}"}"""
            )
        }

        override suspend fun prepareMutation(call: AiToolCall): MutationPreparation {
            preparedCalls += call.name
            if (failValidationOnce) {
                failValidationOnce = false
                return MutationPreparation.ValidationError("grams exceeds remaining")
            }
            return MutationPreparation.Ready(
                PendingToolAction(
                    callId = call.id,
                    toolName = call.name,
                    title = "Action ${call.name}",
                    summary = "Preview ${call.name}",
                    details = listOf("tool" to call.name),
                    isDestructive = call.name == AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL,
                    rawArgumentsJson = call.argumentsJson
                )
            )
        }

        override suspend fun executeApprovedMutation(action: PendingToolAction): MutationExecutionResult {
            executedCalls += action.toolName
            return MutationExecutionResult(
                success = true,
                displayMessage = "executed ${action.toolName}",
                jsonPayload = """{"status":"ok"}"""
            )
        }
    }

    @Test
    fun runsReadOnlyMultiRoundAnalysisAndReturnsSummary() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse(
                    content = null,
                    toolCalls = listOf(
                        AiToolCall("r1", AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW, "{}"),
                        AiToolCall("r2", AiToolRegistry.TOOL_GET_CONSUMPTION_SUMMARY, """{"range":"30d"}""")
                    )
                ),
                AiCompletionResponse(
                    content = "Stock looks healthy; recommend ordering 2 rolls of Black PLA.",
                    toolCalls = emptyList()
                )
            )
        )
        val toolbox = FakeToolbox()
        val engine = AiAgentEngine(client, toolbox) { LocalDate.of(2026, 12, 27) }

        val result = engine.sendUserMessage("Give me restock advice", testConfig, "dummy", isEnglish = true)
        assertFalse(result.isError)
        assertTrue(result.pendingActions.isEmpty())
        assertEquals(2, result.toolTraces.size)
        assertEquals(listOf("get_inventory_overview", "get_consumption_summary"), toolbox.readCalls)
        assertTrue(toolbox.executedCalls.isEmpty())
        assertEquals("Stock looks healthy; recommend ordering 2 rolls of Black PLA.", result.assistantText)
    }

    @Test
    fun pausesWriteToolUntilUserConfirmsAndExecutesOnceOnApprove() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse(
                    content = "Please confirm adding consumption.",
                    toolCalls = listOf(
                        AiToolCall("w1", AiToolRegistry.TOOL_ADD_CONSUMPTION, """{"ticket_no":"T1","grams":100}""")
                    )
                ),
                AiCompletionResponse(
                    content = "All set, logged 100 g.",
                    toolCalls = emptyList()
                )
            )
        )
        val toolbox = FakeToolbox()
        val engine = AiAgentEngine(client, toolbox)

        val turn = engine.sendUserMessage("Log 100g on T1", testConfig, "dummy", isEnglish = true)
        assertEquals(1, turn.pendingActions.size)
        // Must NEVER execute before explicit approval
        assertTrue(toolbox.executedCalls.isEmpty())

        val resolution = engine.resolvePendingAction(
            action = turn.pendingActions.first(),
            approved = true,
            config = testConfig,
            apiKey = "dummy",
            isEnglish = true
        )
        assertTrue(resolution.batchCompleted)
        assertTrue(resolution.executionResult!!.success)
        assertEquals(listOf(AiToolRegistry.TOOL_ADD_CONSUMPTION), toolbox.executedCalls)
        assertEquals("All set, logged 100 g.", resolution.followUpText)
    }

    @Test
    fun rejectingWriteToolNeverTouchesDatabase() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse(
                    content = null,
                    toolCalls = listOf(
                        AiToolCall("d1", AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL, """{"ticket_no":"T1"}""")
                    )
                ),
                AiCompletionResponse(
                    content = "Understood, roll T1 was not deleted.",
                    toolCalls = emptyList()
                )
            )
        )
        val toolbox = FakeToolbox()
        val engine = AiAgentEngine(client, toolbox)

        val turn = engine.sendUserMessage("Delete T1", testConfig, "dummy", isEnglish = true)
        assertEquals(1, turn.pendingActions.size)
        assertTrue(turn.pendingActions.first().isDestructive)

        val resolution = engine.resolvePendingAction(
            action = turn.pendingActions.first(),
            approved = false,
            config = testConfig,
            apiKey = "dummy",
            isEnglish = true
        )
        assertTrue(toolbox.executedCalls.isEmpty())
        assertTrue(resolution.batchCompleted)
        assertFalse(resolution.executionResult!!.success)
        assertEquals("Understood, roll T1 was not deleted.", resolution.followUpText)
    }

    @Test
    fun feedsValidationErrorBackToModelWithoutCreatingBrokenCard() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse(
                    content = null,
                    toolCalls = listOf(
                        AiToolCall("w1", AiToolRegistry.TOOL_ADD_CONSUMPTION, """{"ticket_no":"T1","grams":9999}""")
                    )
                ),
                AiCompletionResponse(
                    content = "That exceeds the remaining weight on T1.",
                    toolCalls = emptyList()
                )
            )
        )
        val toolbox = FakeToolbox().apply { failValidationOnce = true }
        val engine = AiAgentEngine(client, toolbox)

        val turn = engine.sendUserMessage("Use 9999g on T1", testConfig, "dummy", isEnglish = true)
        assertTrue(turn.pendingActions.isEmpty())
        assertTrue(toolbox.executedCalls.isEmpty())
        assertEquals("That exceeds the remaining weight on T1.", turn.assistantText)
    }

    @Test
    fun guardsAgainstInfiniteToolLoop() = runBlocking {
        val infiniteCalls = MutableList(AiAgentEngine.MAX_READ_ROUNDS + 2) { idx ->
            AiCompletionResponse(
                content = null,
                toolCalls = listOf(AiToolCall("r$idx", AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW, "{}"))
            )
        }
        val client = FakeAiClient(infiniteCalls)
        val toolbox = FakeToolbox()
        val engine = AiAgentEngine(client, toolbox)

        val turn = engine.sendUserMessage("Loop forever", testConfig, "dummy", isEnglish = true)
        assertTrue(turn.isError)
        assertEquals(AiAgentEngine.MAX_READ_ROUNDS, toolbox.readCalls.size)
    }

    @Test
    fun batchesMultipleWriteToolsAndEmitsFollowUpOnlyAfterAllResolved() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse(
                    content = "Please confirm all 3 actions.",
                    toolCalls = listOf(
                        AiToolCall("b1", AiToolRegistry.TOOL_INBOUND_MATERIALS, """{"brand_name":"A","type_name":"PLA","color_names":["Black"]}"""),
                        AiToolCall("b2", AiToolRegistry.TOOL_INBOUND_MATERIALS, """{"brand_name":"A","type_name":"PLA","color_names":["White"]}"""),
                        AiToolCall("b3", AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL, """{"ticket_no":"T1"}""")
                    )
                ),
                AiCompletionResponse(
                    content = "Batch finished: 2 approved, 1 cancelled.",
                    toolCalls = emptyList()
                )
            )
        )
        val toolbox = FakeToolbox()
        val engine = AiAgentEngine(client, toolbox)

        val turn = engine.sendUserMessage("Batch modify 3 items", testConfig, "dummy", isEnglish = true)
        assertEquals(3, turn.pendingActions.size)
        assertTrue("Nothing may execute before confirmation", toolbox.executedCalls.isEmpty())

        val r1 = engine.resolvePendingAction(turn.pendingActions[0], true, testConfig, "dummy", isEnglish = true)
        assertFalse(r1.batchCompleted)
        assertEquals(1, toolbox.executedCalls.size)

        val r2 = engine.resolvePendingAction(turn.pendingActions[1], true, testConfig, "dummy", isEnglish = true)
        assertFalse(r2.batchCompleted)
        assertEquals(2, toolbox.executedCalls.size)

        // Reject the 3rd (destructive) action
        val r3 = engine.resolvePendingAction(turn.pendingActions[2], false, testConfig, "dummy", isEnglish = true)
        assertTrue(r3.batchCompleted)
        assertEquals(2, toolbox.executedCalls.size)
        assertFalse(r3.executionResult!!.success)
        assertEquals("Batch finished: 2 approved, 1 cancelled.", r3.followUpText)
    }

    @Test
    fun resetAndRestoreSessionKeepConversationContextsIsolated() = runBlocking {
        val client = FakeAiClient(
            mutableListOf(
                AiCompletionResponse("Reply A", emptyList()),
                AiCompletionResponse("Reply B", emptyList()),
                AiCompletionResponse("Reply Restored", emptyList())
            )
        )
        val engine = AiAgentEngine(client, FakeToolbox())

        engine.sendUserMessage("Thread A message", testConfig, "dummy", isEnglish = true)
        engine.resetSession()
        engine.sendUserMessage("Thread B message", testConfig, "dummy", isEnglish = true)

        // Second call must contain ONLY system + Thread B user message (no Thread A leakage)
        val threadBMessages = client.calls[1]
        assertEquals(2, threadBMessages.size)
        assertEquals("system", threadBMessages[0].role)
        assertEquals("Thread B message", threadBMessages[1].content)

        engine.restoreSession(
            listOf(
                AiChatMessage("1", ChatRole.USER, "Restored Q", 1L),
                AiChatMessage("2", ChatRole.ASSISTANT, "Restored A", 2L),
                AiChatMessage("3", ChatRole.ASSISTANT, "Ignored error", 3L, isError = true)
            )
        )
        engine.sendUserMessage("Follow-up", testConfig, "dummy", isEnglish = true)
        val restoredCall = client.calls[2]
        assertEquals(4, restoredCall.size) // system + Restored Q + Restored A + Follow-up
        assertEquals("Restored Q", restoredCall[1].content)
        assertEquals("Restored A", restoredCall[2].content)
        assertEquals("Follow-up", restoredCall[3].content)
    }
}
