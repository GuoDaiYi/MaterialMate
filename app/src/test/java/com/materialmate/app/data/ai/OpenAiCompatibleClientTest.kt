package com.materialmate.app.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleClientTest {

    @Test
    fun normalizesValidHttpsEndpoints() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeEndpoint("https://api.deepseek.com/v1").toString()
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeEndpoint("https://api.openai.com/v1/").toString()
        )
        assertEquals(
            "https://example.com/proxy/chat/completions",
            OpenAiCompatibleClient.normalizeEndpoint("https://example.com/proxy/chat/completions").toString()
        )
    }

    @Test(expected = AiClientException::class)
    fun rejectsPlainHttpEndpoint() {
        OpenAiCompatibleClient.normalizeEndpoint("http://api.example.com/v1")
    }

    @Test(expected = AiClientException::class)
    fun rejectsBlankEndpoint() {
        OpenAiCompatibleClient.normalizeEndpoint("   ")
    }

    @Test
    fun serializesToolSchemasAndMessages() {
        val body = OpenAiCompatibleClient.buildRequestBody(
            model = "test-model",
            messages = listOf(
                AiWireMessage(role = "system", content = "You are helpful."),
                AiWireMessage(role = "user", content = "Check stock"),
                AiWireMessage(
                    role = "assistant",
                    content = null,
                    toolCalls = listOf(AiToolCall("c1", "get_inventory_overview", "{}"))
                ),
                AiWireMessage(role = "tool", content = """{"rolls":5}""", toolCallId = "c1", toolName = "get_inventory_overview")
            ),
            tools = listOf(AiToolRegistry.allTools.first())
        )
        val parsed = AiJson.parseObject(body)
        assertEquals("test-model", parsed.str("model"))
        assertEquals("auto", parsed.str("tool_choice"))
        assertEquals(4, parsed.arr("messages")!!.size)
        assertEquals(1, parsed.arr("tools")!!.size)
        val fn = (parsed.arr("tools")!![0] as Map<*, *>).obj("function")!!
        assertEquals("get_inventory_overview", fn.str("name"))
    }

    @Test
    fun parsesToolCallsResponse() {
        val json = """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": null,
                  "tool_calls": [{
                    "id": "call_abc",
                    "type": "function",
                    "function": {
                      "name": "add_consumption",
                      "arguments": "{\"ticket_no\":\"261208-BAM-BK-PLA-Basic-01\",\"grams\":120}"
                    }
                  }]
                }
              }]
            }
        """.trimIndent()
        val parsed = OpenAiCompatibleClient.parseCompletionResponse(json)
        assertEquals(1, parsed.toolCalls.size)
        assertEquals("call_abc", parsed.toolCalls[0].id)
        assertEquals("add_consumption", parsed.toolCalls[0].name)
        val args = AiJson.parseObject(parsed.toolCalls[0].argumentsJson)
        assertEquals("261208-BAM-BK-PLA-Basic-01", args.str("ticket_no"))
        assertEquals(120, args.int("grams"))
    }

    @Test
    fun redactsApiKeyAndBearerTokensFromErrors() {
        val fakeKey = "sk-test-placeholder-value-9999"
        val raw = "Invalid key $fakeKey with header Authorization: Bearer other-secret-token"
        val sanitized = OpenAiCompatibleClient.sanitizeErrorText(raw, fakeKey)
        assertFalse(sanitized.contains(fakeKey))
        assertFalse(sanitized.contains("other-secret-token"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun normalizesModelsEndpointsAndParsesModelList() {
        assertEquals(
            "https://api.deepseek.com/v1/models",
            OpenAiCompatibleClient.normalizeModelsEndpoint("https://api.deepseek.com/v1").toString()
        )
        assertEquals(
            "https://api.deepseek.com/v1/models",
            OpenAiCompatibleClient.normalizeModelsEndpoint("https://api.deepseek.com/v1/chat/completions").toString()
        )
        val parsed = OpenAiCompatibleClient.parseModelsResponse(
            """{"object":"list","data":[{"id":"deepseek-v4-pro"},{"id":"deepseek-flash"},{"id":"deepseek-flash"}]}"""
        )
        assertEquals(listOf("deepseek-flash", "deepseek-v4-pro"), parsed)
    }

    @Test
    fun presetsUseUpdatedActiveModelIds() {
        assertEquals("deepseek-flash", AiProviderPreset.DEEPSEEK.defaultModel)
        assertEquals("gpt-6-luna", AiProviderPreset.OPENAI.defaultModel)
        assertEquals("qwen-plus", AiProviderPreset.QWEN.defaultModel)
        assertEquals("gemini-3.5-flash-lite", AiProviderPreset.GEMINI.defaultModel)
        assertEquals("Qwen/Qwen3-32B", AiProviderPreset.SILICONFLOW.defaultModel)
        assertEquals("glm-4.7-flash", AiProviderPreset.ZHIPU.defaultModel)
    }
}
