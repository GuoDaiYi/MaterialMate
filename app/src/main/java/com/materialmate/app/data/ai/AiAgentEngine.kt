package com.materialmate.app.data.ai

import java.time.LocalDate

data class AgentTurnResult(
    val assistantText: String,
    val toolTraces: List<ToolTraceItem> = emptyList(),
    val pendingActions: List<PendingToolAction> = emptyList(),
    val isError: Boolean = false
)

data class AgentResolutionResult(
    val executionResult: MutationExecutionResult?,
    val followUpText: String? = null,
    val batchCompleted: Boolean = false
)

/**
 * Multi-turn OpenAI-compatible tool-calling orchestrator with a strict
 * human-in-the-loop safety gate:
 * - Read-only tools execute automatically inside a bounded loop (max 6 rounds).
 * - Any write tool (`isMutation = true`) NEVER executes automatically; it is
 *   validated, converted into a [PendingToolAction] confirmation card, and
 *   paused until the user explicitly approves or rejects it.
 */
class AiAgentEngine(
    private val aiClient: AiClient,
    private val toolbox: AiToolbox,
    private val todayProvider: () -> LocalDate = { LocalDate.now() }
) {

    private val lock = Any()
    private val wireHistory = mutableListOf<AiWireMessage>()

    private data class PausedBatch(
        val assistantCallIds: Set<String>,
        val resolvedToolMessages: MutableMap<String, AiWireMessage> = LinkedHashMap()
    )

    private var pausedBatch: PausedBatch? = null

    fun resetSession() {
        synchronized(lock) {
            wireHistory.clear()
            pausedBatch = null
        }
    }

    /**
     * Rebuilds the in-memory wire context from one saved conversation's UI
     * messages, discarding any prior session context and omitting dangling
     * tool calls or error bubbles so the resumed thread stays protocol-valid.
     */
    fun restoreSession(messages: List<AiChatMessage>) {
        synchronized(lock) {
            wireHistory.clear()
            pausedBatch = null
            messages.forEach { msg ->
                if (msg.isError || msg.text.isBlank()) return@forEach
                val role = when (msg.role) {
                    ChatRole.USER -> "user"
                    ChatRole.ASSISTANT -> "assistant"
                }
                wireHistory += AiWireMessage(role = role, content = msg.text)
            }
            trimHistoryLocked()
        }
    }

    suspend fun sendUserMessage(
        userText: String,
        config: AiConfig,
        apiKey: String,
        isEnglish: Boolean,
        onProgress: (String) -> Unit = {}
    ): AgentTurnResult {
        val cleanInput = userText.trim()
        if (cleanInput.isEmpty()) {
            return AgentTurnResult(
                assistantText = if (isEnglish) "Please enter a message." else "请输入问题或指令。",
                isError = true
            )
        }

        val workingMessages = synchronized(lock) {
            // If the user sends a new message while an old confirmation batch was
            // still open, close the dangling tool_calls with cancelled responses so
            // the OpenAI wire protocol always stays valid.
            pausedBatch?.let { dangling ->
                for (callId in dangling.assistantCallIds) {
                    if (!dangling.resolvedToolMessages.containsKey(callId)) {
                        wireHistory += AiWireMessage(
                            role = "tool",
                            content = AiJson.stringify(
                                mapOf("status" to "cancelled_by_user", "message" to "用户发起了新对话，操作已跳过")
                            ),
                            toolCallId = callId
                        )
                    } else {
                        wireHistory += dangling.resolvedToolMessages.getValue(callId)
                    }
                }
                pausedBatch = null
            }
            trimHistoryLocked()
            wireHistory += AiWireMessage(role = "user", content = cleanInput)
            buildList {
                add(AiWireMessage(role = "system", content = buildSystemPrompt(config, isEnglish)))
                addAll(wireHistory)
            }
        }

        val traces = mutableListOf<ToolTraceItem>()
        val conversation = workingMessages.toMutableList()

        for (round in 1..MAX_READ_ROUNDS) {
            onProgress(
                if (round == 1) {
                    if (isEnglish) "Thinking…" else "正在思考…"
                } else {
                    if (isEnglish) "Analyzing workshop data…" else "正在整理分析数据…"
                }
            )
            val response = try {
                aiClient.complete(
                    baseUrl = config.baseUrl,
                    apiKey = apiKey,
                    model = config.model,
                    messages = conversation,
                    tools = AiToolRegistry.allTools
                )
            } catch (e: Exception) {
                val msg = e.message ?: if (isEnglish) "AI request failed." else "AI 请求失败，请稍后重试。"
                return AgentTurnResult(assistantText = msg, toolTraces = traces, isError = true)
            }

            if (response.toolCalls.isEmpty()) {
                val reply = response.content?.trim().orEmpty()
                    .ifEmpty { if (isEnglish) "(Empty response)" else "（模型未返回内容）" }
                val assistantMsg = AiWireMessage(role = "assistant", content = reply)
                synchronized(lock) {
                    wireHistory += assistantMsg
                    trimHistoryLocked()
                }
                return AgentTurnResult(assistantText = reply, toolTraces = traces)
            }

            val assistantToolMsg = AiWireMessage(
                role = "assistant",
                content = response.content,
                toolCalls = response.toolCalls
            )
            conversation += assistantToolMsg
            synchronized(lock) { wireHistory += assistantToolMsg }

            val readCalls = response.toolCalls.filter { !AiToolRegistry.isMutation(it.name) }
            val mutationCalls = response.toolCalls.filter { AiToolRegistry.isMutation(it.name) }

            val resolvedThisRound = LinkedHashMap<String, AiWireMessage>()

            // Execute read-only tools immediately
            for (call in readCalls) {
                onProgress(if (isEnglish) "Reading data (${call.name})…" else "正在查阅：${shortToolName(call.name)}…")
                val result = toolbox.executeReadTool(call)
                traces += result.trace
                val toolMsg = AiWireMessage(
                    role = "tool",
                    content = result.jsonPayload,
                    toolCallId = call.id,
                    toolName = call.name
                )
                conversation += toolMsg
                resolvedThisRound[call.id] = toolMsg
            }

            // Prepare write tools — NEVER execute them here!
            val readyActions = mutableListOf<PendingToolAction>()
            for (call in mutationCalls) {
                when (val prep = toolbox.prepareMutation(call)) {
                    is MutationPreparation.Ready -> readyActions += prep.action
                    is MutationPreparation.ValidationError -> {
                        val toolMsg = AiWireMessage(
                            role = "tool",
                            content = AiJson.stringify(
                                mapOf("status" to "validation_error", "message" to prep.message)
                            ),
                            toolCallId = call.id,
                            toolName = call.name
                        )
                        conversation += toolMsg
                        resolvedThisRound[call.id] = toolMsg
                    }
                }
            }

            if (readyActions.isNotEmpty()) {
                synchronized(lock) {
                    pausedBatch = PausedBatch(
                        assistantCallIds = response.toolCalls.map { it.id }.toSet(),
                        resolvedToolMessages = resolvedThisRound
                    )
                }
                val promptText = response.content?.trim().takeIf { !it.isNullOrEmpty() }
                    ?: if (isEnglish) {
                        "I've prepared the following change(s). Please review and confirm before I execute them:"
                    } else {
                        "已准备好以下仓库操作，请你核对无误后再确认执行："
                    }
                return AgentTurnResult(
                    assistantText = promptText,
                    toolTraces = traces,
                    pendingActions = readyActions
                )
            }

            // All calls in this round were either read-only or validation errors — commit tool messages and loop.
            synchronized(lock) {
                for (call in response.toolCalls) {
                    resolvedThisRound[call.id]?.let { wireHistory += it }
                }
            }
        }

        val fallback = if (isEnglish) {
            "Reached the maximum number of tool calls ($MAX_READ_ROUNDS). Please narrow down your question."
        } else {
            "本次连续查询次数已达上限（$MAX_READ_ROUNDS 轮），请尝试缩小问题范围后重试。"
        }
        return AgentTurnResult(assistantText = fallback, toolTraces = traces, isError = true)
    }

    suspend fun resolvePendingAction(
        action: PendingToolAction,
        approved: Boolean,
        config: AiConfig,
        apiKey: String,
        isEnglish: Boolean
    ): AgentResolutionResult {
        val execResult = if (approved) {
            toolbox.executeApprovedMutation(action)
        } else {
            MutationExecutionResult(
                success = false,
                displayMessage = if (isEnglish) "Cancelled by user" else "已取消，未修改仓库",
                jsonPayload = AiJson.stringify(
                    mapOf(
                        "status" to "cancelled_by_user",
                        "user_decision" to "rejected",
                        "message" to "用户已在确认卡片上点击了「取消」，未对数据库做任何修改。请简洁告知用户已取消，不要再要求用户去卡片确认。"
                    )
                )
            )
        }

        val followUpMessages: List<AiWireMessage>? = synchronized(lock) {
            val batch = pausedBatch ?: return@synchronized null
            batch.resolvedToolMessages[action.callId] = AiWireMessage(
                role = "tool",
                content = execResult.jsonPayload,
                toolCallId = action.callId,
                toolName = action.toolName
            )
            val allResolved = batch.assistantCallIds.all { batch.resolvedToolMessages.containsKey(it) }
            if (!allResolved) {
                null
            } else {
                for (callId in batch.assistantCallIds) {
                    batch.resolvedToolMessages[callId]?.let { wireHistory += it }
                }
                pausedBatch = null
                trimHistoryLocked()
                buildList {
                    add(AiWireMessage(role = "system", content = buildSystemPrompt(config, isEnglish)))
                    addAll(wireHistory)
                }
            }
        }

        if (followUpMessages == null) {
            return AgentResolutionResult(executionResult = execResult, batchCompleted = false)
        }

        // Follow-up natural language summary is best-effort: never fail a confirmed DB write if the network hiccups.
        val followUpText = runCatching {
            val resp = aiClient.complete(
                baseUrl = config.baseUrl,
                apiKey = apiKey,
                model = config.model,
                messages = followUpMessages,
                tools = emptyList()
            )
            val text = resp.content?.trim().orEmpty()
            if (text.isNotEmpty()) {
                synchronized(lock) {
                    wireHistory += AiWireMessage(role = "assistant", content = text)
                    trimHistoryLocked()
                }
            }
            text.takeIf { it.isNotEmpty() }
        }.getOrNull()

        return AgentResolutionResult(
            executionResult = execResult,
            followUpText = followUpText,
            batchCompleted = true
        )
    }

    private fun buildSystemPrompt(config: AiConfig, isEnglish: Boolean): String {
        val today = todayProvider().toString()
        val langRule = if (isEnglish) {
            "Always reply in concise, clear English."
        } else {
            "请默认使用简洁、清晰的中文回复。"
        }
        val base = """
            你是「材小管（MaterialMate）」的 3D 打印耗材仓库 AI 助手。
            今天的日期：$today。
            $langRule

            工作规则：
            1. 回答库存、消耗、价格、料盘、续航等任何数值问题前，必须先调用只读工具查阅真实数据，严禁臆测或编造数字、单号或价格。
            2. 当用户需要「未来备货购买建议」时，先调用 get_inventory_overview、get_consumption_summary（建议 30d，必要时对照 3m）、get_price_history，结合各颜色/规格日均消耗、当前余量与预计可用天数、近期单价走势给出可执行的补货优先级与建议卷数/预算估算。
            3. 写操作（添加消耗、删除消耗、入库、调整余量、改状态、删料卷、新增/删除料盘、管理字典）分两个阶段：
               - **调用写工具之前（准备阶段）**：先用只读工具查明准确单号（ticket_no）、流水 ID（log_id）、料盘编号（spool_number）和字典项，再调用写工具。此时系统会自动拦截并弹出人工确认卡片，绝不要声称操作已经完成——应简洁提醒用户在卡片上核对并确认。
               - **收到写工具结果之后（回执阶段）**：当你收到 role=tool 的返回且包含 `status: "ok"` / `user_decision: "approved_and_executed"` 时，表示用户**已经**点击确认并且操作**已经真正写入数据库**；包含 `status: "cancelled_by_user"` / `user_decision: "rejected"` 时，表示用户**已经**点击取消且未修改数据库；包含 `status: "error"` 时表示执行失败。此时请直接简洁汇报实际结果，**绝不要**再让用户去确认卡片！
            4. **批量操作**：当用户要求一次批量入库多组规格/颜色、批量登记多卷消耗、批量修改多卷状态/余量或批量删除时，先一次查清所需字典与料卷，然后在**同一轮回复**中并发调用多个写工具（入库按规格/颜色各调用一次 inbound_materials，卷级修改/消耗/删除按 ticket_no 各调用一次，且同一批次中不要重复指定同一个空闲 spool_number）。系统会自动展示「全部确认执行 / 全部取消」批量确认栏。
            5. 遇到同名候选多卷或缺少必要信息（如未拆封且无盘的料卷首次消耗需绑定料盘、废弃需理由）时，先列出候选或简洁询问用户。
            6. 输出使用清晰的短段落、要点列表和必要的加粗数字，避免冗余寒暄。
        """.trimIndent()
        val custom = config.customInstruction.trim()
        return if (custom.isNotEmpty()) "$base\n\n用户自定义偏好：\n$custom" else base
    }

    /**
     * Trims old history while keeping the leading message on a safe `user`
     * boundary so `assistant(tool_calls)` and its `tool` replies never split.
     */
    private fun trimHistoryLocked() {
        if (wireHistory.size <= MAX_WIRE_MESSAGES) return
        var dropCount = wireHistory.size - MAX_WIRE_MESSAGES
        while (dropCount < wireHistory.size && wireHistory[dropCount].role != "user") {
            dropCount++
        }
        if (dropCount in 1 until wireHistory.size) {
            repeat(dropCount) { wireHistory.removeAt(0) }
        }
    }

    private fun shortToolName(name: String): String = when (name) {
        AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW -> "库存总览"
        AiToolRegistry.TOOL_SEARCH_INVENTORY_ROLLS -> "料卷详情"
        AiToolRegistry.TOOL_GET_CONSUMPTION_SUMMARY -> "消耗统计"
        AiToolRegistry.TOOL_GET_RECENT_CONSUMPTIONS -> "消耗流水"
        AiToolRegistry.TOOL_GET_PRICE_HISTORY -> "采购价格"
        AiToolRegistry.TOOL_LIST_SPOOLS -> "料盘库存"
        AiToolRegistry.TOOL_LIST_DICTIONARIES -> "字典列表"
        else -> name
    }

    companion object {
        const val MAX_READ_ROUNDS = 6
        private const val MAX_WIRE_MESSAGES = 36
    }
}
