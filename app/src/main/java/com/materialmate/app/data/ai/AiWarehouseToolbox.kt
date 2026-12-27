package com.materialmate.app.data.ai

import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.InventoryQueryRules
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.OriginalSpoolType
import com.materialmate.app.domain.SpoolCriteria
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.ConsumptionKind
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class ReadToolResult(
    val trace: ToolTraceItem,
    val jsonPayload: String
)

sealed interface MutationPreparation {
    data class Ready(val action: PendingToolAction) : MutationPreparation
    data class ValidationError(val message: String) : MutationPreparation
}

data class MutationExecutionResult(
    val success: Boolean,
    val displayMessage: String,
    val jsonPayload: String
)

/** Abstraction so [AiAgentEngine] can be thoroughly unit-tested on the JVM. */
interface AiToolbox {
    suspend fun executeReadTool(call: AiToolCall): ReadToolResult
    suspend fun prepareMutation(call: AiToolCall): MutationPreparation
    suspend fun executeApprovedMutation(action: PendingToolAction): MutationExecutionResult
}

/**
 * Production toolbox backed directly by MaterialMate's existing Room DAOs and
 * repositories. Every write action validates arguments first, presents a
 * before/after preview card, and executes only after explicit human approval.
 */
class AiWarehouseToolbox(
    private val database: AppDatabase,
    private val inventoryRepository: InventoryRepository,
    private val spoolRepository: SpoolRepository,
    private val dictionaryRepository: DictionaryRepository,
    private val statsRepository: StatsRepository,
    private val consumeQueryRepository: ConsumeQueryRepository
) : AiToolbox {

    override suspend fun executeReadTool(call: AiToolCall): ReadToolResult {
        val args = parseArgs(call.argumentsJson)
        return try {
            when (call.name) {
                AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW -> readInventoryOverview(call.name)
                AiToolRegistry.TOOL_SEARCH_INVENTORY_ROLLS -> readSearchRolls(call.name, args)
                AiToolRegistry.TOOL_GET_CONSUMPTION_SUMMARY -> readConsumptionSummary(call.name, args)
                AiToolRegistry.TOOL_GET_RECENT_CONSUMPTIONS -> readRecentConsumptions(call.name, args)
                AiToolRegistry.TOOL_GET_PRICE_HISTORY -> readPriceHistory(call.name, args)
                AiToolRegistry.TOOL_LIST_SPOOLS -> readListSpools(call.name, args)
                AiToolRegistry.TOOL_LIST_DICTIONARIES -> readDictionaries(call.name)
                else -> ReadToolResult(
                    trace = ToolTraceItem(call.name, call.name, "Unsupported read tool"),
                    jsonPayload = AiJson.stringify(mapOf("error" to "Tool '${call.name}' is not a read-only tool"))
                )
            }
        } catch (e: Exception) {
            ReadToolResult(
                trace = ToolTraceItem(call.name, toolLabel(call.name), "读取失败"),
                jsonPayload = AiJson.stringify(mapOf("error" to (e.message ?: "读取数据失败")))
            )
        }
    }

    override suspend fun prepareMutation(call: AiToolCall): MutationPreparation {
        val args = try {
            AiJson.parseObject(call.argumentsJson.ifBlank { "{}" })
        } catch (e: Exception) {
            return MutationPreparation.ValidationError("参数 JSON 格式错误：${e.message}")
        }
        return try {
            when (call.name) {
                AiToolRegistry.TOOL_ADD_CONSUMPTION -> prepareAddConsumption(call, args)
                AiToolRegistry.TOOL_DELETE_CONSUMPTION -> prepareDeleteConsumption(call, args)
                AiToolRegistry.TOOL_INBOUND_MATERIALS -> prepareInbound(call, args)
                AiToolRegistry.TOOL_UPDATE_MATERIAL_STATUS -> prepareUpdateStatus(call, args)
                AiToolRegistry.TOOL_ADJUST_MATERIAL_REMAINING -> prepareAdjustRemaining(call, args)
                AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL -> prepareDeleteRoll(call, args)
                AiToolRegistry.TOOL_ADD_SPOOLS -> prepareAddSpools(call, args)
                AiToolRegistry.TOOL_DELETE_SPOOL -> prepareDeleteSpool(call, args)
                AiToolRegistry.TOOL_MANAGE_DICTIONARY -> prepareManageDictionary(call, args)
                else -> MutationPreparation.ValidationError("未知的写操作工具：${call.name}")
            }
        } catch (e: Exception) {
            MutationPreparation.ValidationError(e.message ?: "参数校验失败")
        }
    }

    override suspend fun executeApprovedMutation(action: PendingToolAction): MutationExecutionResult {
        val args = try {
            AiJson.parseObject(action.rawArgumentsJson.ifBlank { "{}" })
        } catch (e: Exception) {
            return errorResult("参数解析失败：${e.message}")
        }
        return try {
            when (action.toolName) {
                AiToolRegistry.TOOL_ADD_CONSUMPTION -> execAddConsumption(args)
                AiToolRegistry.TOOL_DELETE_CONSUMPTION -> execDeleteConsumption(args)
                AiToolRegistry.TOOL_INBOUND_MATERIALS -> execInbound(args)
                AiToolRegistry.TOOL_UPDATE_MATERIAL_STATUS -> execUpdateStatus(args)
                AiToolRegistry.TOOL_ADJUST_MATERIAL_REMAINING -> execAdjustRemaining(args)
                AiToolRegistry.TOOL_DELETE_MATERIAL_ROLL -> execDeleteRoll(args)
                AiToolRegistry.TOOL_ADD_SPOOLS -> execAddSpools(args)
                AiToolRegistry.TOOL_DELETE_SPOOL -> execDeleteSpool(args)
                AiToolRegistry.TOOL_MANAGE_DICTIONARY -> execManageDictionary(args)
                else -> errorResult("未知的写操作工具：${action.toolName}")
            }
        } catch (e: Exception) {
            errorResult(e.message ?: "执行失败")
        }
    }

    // ------------------------------------------------------------------
    // Read-only tools
    // ------------------------------------------------------------------

    private suspend fun readInventoryOverview(toolName: String): ReadToolResult {
        val stats = inventoryRepository.loadInventoryStats()
        val spoolPage = inventoryRepository.loadSpoolPage(SpoolCriteria(), afterId = null, limit = 1)
        val home = statsRepository.loadHome(StatsRange.LAST_30_DAYS, LocalDate.now())
        val valueCents = InventoryQueryRules.roundScaledToCents(stats.scaledValueCents)
        val colorStocks = home.trend.colorStocks.map { stock ->
            mapOf(
                "color" to stock.name,
                "rolls" to stock.rolls,
                "remaining_grams" to stock.remainingGrams,
                "remaining_kg" to Formatters.gramsToKg(stock.remainingGrams),
                "share_percent" to stock.sharePercent
            )
        }
        val payload = mapOf(
            "active_rolls" to stats.rollCount,
            "total_remaining_grams" to stats.remainingGrams,
            "total_remaining_kg" to Formatters.gramsToKg(stats.remainingGrams),
            "estimated_value_yuan" to Formatters.centsToYuan(valueCents),
            "distinct_specs" to stats.typeCount,
            "spools" to mapOf(
                "available" to spoolPage.totals.available,
                "bound" to spoolPage.totals.bound,
                "exhausted" to spoolPage.totals.exhausted
            ),
            "color_stocks_single_color_only" to colorStocks
        )
        val summary = "${stats.rollCount} 卷 · 余 ${Formatters.gramsToKg(stats.remainingGrams)} kg · 估值 ¥${Formatters.centsToYuan(valueCents)}"
        return ReadToolResult(ToolTraceItem(toolName, "库存总览", summary), AiJson.stringify(payload))
    }

    private suspend fun readSearchRolls(toolName: String, args: Map<String, Any?>): ReadToolResult {
        val rawStatus = args.str("status")?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "ALL" }
        val statusFilter = rawStatus?.takeIf { s -> MaterialStatus.entries.any { it.storageValue == s } }
        val query = args.str("query")?.trim()?.takeIf { it.isNotEmpty() }
        val pattern = query?.let(InventoryQueryRules::likePattern)
        val limit = (args.int("limit") ?: 25).coerceIn(1, 50)
        val rows = inventoryRepository.searchRollsForAi(statusFilter, pattern, limit)
        val items = rows.map { r ->
            mapOf(
                "ticket_no" to r.ticketNo,
                "brand" to r.brandName,
                "type" to r.typeName,
                "subtype" to r.subtypeName,
                "color" to r.colorName,
                "status" to r.status,
                "remaining_grams" to r.remainingGrams,
                "unit_weight_grams" to r.unitWeightGrams,
                "unit_price_yuan" to Formatters.centsToYuan(r.unitPriceCents.toLong()),
                "inbound_date" to r.inboundDate,
                "bound_spool_number" to r.boundSpoolNumber,
                "note" to r.note,
                "discard_reason" to r.discardReason
            )
        }
        val payload = mapOf("count" to items.size, "rolls" to items)
        val desc = if (query != null) "关键词「$query」命中 ${items.size} 卷" else "返回 ${items.size} 卷"
        return ReadToolResult(ToolTraceItem(toolName, "查询料卷", desc), AiJson.stringify(payload))
    }

    private suspend fun readConsumptionSummary(toolName: String, args: Map<String, Any?>): ReadToolResult {
        val rangeKey = args.str("range")?.trim()?.lowercase() ?: "30d"
        val range = when (rangeKey) {
            "7d" -> StatsRange.LAST_7_DAYS
            "30d" -> StatsRange.LAST_30_DAYS
            "3m" -> StatsRange.LAST_3_MONTHS
            "6m" -> StatsRange.LAST_6_MONTHS
            "1y" -> StatsRange.LAST_12_MONTHS
            else -> StatsRange.LAST_30_DAYS
        }
        val today = LocalDate.now()
        val home = statsRepository.loadHome(range, today)
        val trend = home.trend
        val windowStart = trend.buckets.first().start
        val windowEnd = trend.buckets.last().end
        val windowDays = (java.time.temporal.ChronoUnit.DAYS.between(windowStart, windowEnd) + 1).coerceAtLeast(1)

        // Aggregate per-color and per-spec usage in the window from real consumption_log rows
        val usageRows = database.statsDao().bucketUsageRows(windowStart.toString(), windowEnd.toString())
        val byColor = LinkedHashMap<String, Long>()
        val bySpec = LinkedHashMap<String, Long>()
        for (row in usageRows) {
            val used = (-row.gramsDelta).toLong()
            if (used <= 0) continue
            val colorKey = row.colorName.ifBlank { "未标注" }
            byColor[colorKey] = (byColor[colorKey] ?: 0L) + used
            val specKey = "${row.brandName} · ${row.typeName}" +
                if (row.subtypeName.isNotBlank()) " ${row.subtypeName}" else ""
            bySpec[specKey] = (bySpec[specKey] ?: 0L) + used
        }

        val colorStockMap = trend.colorStocks.associateBy { it.name }
        val colorRunway = byColor.entries
            .sortedByDescending { it.value }
            .take(15)
            .map { (color, usedGrams) ->
                val dailyAvg = usedGrams.toDouble() / windowDays
                val stock = colorStockMap[color]?.remainingGrams ?: 0L
                val daysLeft = if (dailyAvg > 0.0) (stock / dailyAvg).roundToInt() else null
                mapOf(
                    "color" to color,
                    "used_grams" to usedGrams,
                    "daily_avg_grams" to dailyAvg.roundToInt(),
                    "current_stock_grams" to stock,
                    "estimated_days_left" to daysLeft
                )
            }

        val topSpecs = bySpec.entries
            .sortedByDescending { it.value }
            .take(15)
            .map { (spec, usedGrams) ->
                mapOf(
                    "spec" to spec,
                    "used_grams" to usedGrams,
                    "daily_avg_grams" to (usedGrams.toDouble() / windowDays).roundToInt()
                )
            }

        val comp = trend.overview.comparison
        val payload = mapOf(
            "range" to rangeKey,
            "window_start" to windowStart.toString(),
            "window_end" to windowEnd.toString(),
            "window_days" to windowDays,
            "today_grams" to home.todayGrams,
            "today_cost_yuan" to Formatters.centsToYuan(home.todayCostCents),
            "total_grams" to trend.totalUsageGrams,
            "total_kg" to Formatters.gramsToKg(trend.totalUsageGrams),
            "total_cost_yuan" to Formatters.centsToYuan(trend.totalUsageCostCents),
            "avg_daily_grams" to trend.overview.averageDailyGrams,
            "avg_daily_cost_yuan" to Formatters.centsToYuan(trend.overview.averageDailyCostCents),
            "comparison_previous_grams" to comp?.previousGrams,
            "comparison_percent" to comp?.changePercent,
            "by_color_and_runway" to colorRunway,
            "by_spec" to topSpecs
        )
        val summary = "近 $windowDays 天消耗 ${Formatters.gramsToKg(trend.totalUsageGrams)} kg · 日均 ${trend.overview.averageDailyGrams} g"
        return ReadToolResult(ToolTraceItem(toolName, "消耗统计", summary), AiJson.stringify(payload))
    }

    private suspend fun readRecentConsumptions(toolName: String, args: Map<String, Any?>): ReadToolResult {
        val limit = (args.int("limit") ?: 20).coerceIn(1, 50)
        val rows = consumeQueryRepository.recentConsumptions(limit)
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
        val zone = ZoneId.systemDefault()
        val entries = rows.map { row ->
            val log = row.log
            val time = Instant.ofEpochMilli(log.occurredAt).atZone(zone).format(fmt)
            val grams = -log.gramsDelta
            val costCents = (grams.toDouble() * log.unitPriceCents / log.unitWeightGrams.coerceAtLeast(1)).roundToLong()
            mapOf(
                "log_id" to log.id,
                "occurred_at" to time,
                "ticket_no" to row.item?.ticketNo,
                "brand" to log.brandName,
                "type" to log.typeName,
                "subtype" to log.subtypeName,
                "color" to log.colorName,
                "grams" to grams,
                "cost_yuan" to Formatters.centsToYuan(costCents),
                "remaining_after_grams" to log.remainingAfter,
                "roll_exists" to (row.item != null),
                "spool_number" to row.spoolNumber
            )
        }
        val payload = mapOf("count" to entries.size, "records" to entries)
        return ReadToolResult(ToolTraceItem(toolName, "消耗流水", "读取最近 ${entries.size} 条"), AiJson.stringify(payload))
    }

    private suspend fun readPriceHistory(toolName: String, args: Map<String, Any?>): ReadToolResult {
        val query = args.str("query")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val limit = (args.int("limit") ?: 15).coerceIn(1, 30)
        val home = statsRepository.loadHome(StatsRange.LAST_30_DAYS, LocalDate.now())
        val specs = home.trend.priceSpecs
            .filter { spec -> query == null || spec.displayName.lowercase().contains(query) }
            .take(limit)
            .map { spec ->
                mapOf(
                    "spec" to spec.displayName,
                    "latest_yuan_per_kg" to Formatters.centsToYuan(spec.latestCentsPerKg),
                    "average_yuan_per_kg" to Formatters.centsToYuan(spec.averageCentsPerKg),
                    "change_percent" to spec.changePercent,
                    "purchase_count" to spec.purchases.size,
                    "recent_orders" to spec.purchases.take(5).map { rec ->
                        mapOf(
                            "date" to rec.date.toString(),
                            "rolls" to rec.rolls,
                            "yuan_per_kg" to Formatters.centsToYuan(rec.centsPerKg)
                        )
                    }
                )
            }
        val payload = mapOf("count" to specs.size, "specs" to specs)
        return ReadToolResult(ToolTraceItem(toolName, "采购价格", "读取 ${specs.size} 种规格"), AiJson.stringify(payload))
    }

    private suspend fun readListSpools(toolName: String, args: Map<String, Any?>): ReadToolResult {
        val rawStatus = args.str("status")?.trim()?.uppercase()
        val spoolStatus = when (rawStatus) {
            "AVAILABLE" -> com.materialmate.app.domain.SpoolStatusFilter.AVAILABLE
            "BOUND" -> com.materialmate.app.domain.SpoolStatusFilter.BOUND
            "EXHAUSTED" -> com.materialmate.app.domain.SpoolStatusFilter.EXHAUSTED
            else -> null
        }
        val typeName = args.str("type_name")?.trim()?.takeIf { it.isNotEmpty() }
        val query = args.str("query")?.trim()?.takeIf { it.isNotEmpty() }
        val limit = (args.int("limit") ?: 30).coerceIn(1, 50)
        val page = inventoryRepository.loadSpoolPage(
            criteria = SpoolCriteria(status = spoolStatus, typeName = typeName, query = query.orEmpty()),
            afterId = null,
            limit = limit
        )
        val items = page.spools.map { rec ->
            mapOf(
                "number" to rec.spool.number,
                "type_name" to rec.typeName,
                "detachable" to rec.spool.detachable,
                "status" to when {
                    rec.spool.exhausted -> "EXHAUSTED"
                    rec.spool.itemId != null -> "BOUND"
                    else -> "AVAILABLE"
                },
                "bound_ticket_no" to rec.materialTicketNo,
                "bound_material" to listOfNotNull(rec.materialBrandName, rec.materialTypeName, rec.materialColorName)
                    .joinToString(" ").takeIf { it.isNotBlank() },
                "bound_remaining_grams" to rec.materialRemainingGrams
            )
        }
        val payload = mapOf(
            "totals" to mapOf(
                "available" to page.totals.available,
                "bound" to page.totals.bound,
                "exhausted" to page.totals.exhausted
            ),
            "returned_count" to items.size,
            "total_matching" to page.totalMatching,
            "spools" to items
        )
        return ReadToolResult(ToolTraceItem(toolName, "料盘列表", "返回 ${items.size} / ${page.totalMatching} 个"), AiJson.stringify(payload))
    }

    private suspend fun readDictionaries(toolName: String): ReadToolResult {
        val brands = dictionaryRepository.brands.first()
        val types = dictionaryRepository.types.first()
        val subtypes = dictionaryRepository.subtypes.first()
        val colors = dictionaryRepository.colors.first()
        val weights = dictionaryRepository.weights.first()
        val spoolTypes = spoolRepository.getTypes()
        val payload = mapOf(
            "brands" to brands.map { mapOf("name" to it.name, "code" to it.code) },
            "types" to types.map { it.name },
            "subtypes" to subtypes.map { it.name },
            "colors" to colors.map { mapOf("name" to it.name, "code" to it.code, "hex" to it.hex) },
            "weight_presets_grams" to weights.map { it.grams },
            "spool_types" to spoolTypes.map {
                mapOf("name" to it.name, "code" to it.code, "detachable_by_default" to it.detachableByDefault)
            }
        )
        val summary = "${brands.size} 品牌 · ${colors.size} 颜色 · ${spoolTypes.size} 料盘种类"
        return ReadToolResult(ToolTraceItem(toolName, "字典配置", summary), AiJson.stringify(payload))
    }

    // ------------------------------------------------------------------
    // Write tools — prepare (validation + preview card)
    // ------------------------------------------------------------------

    private suspend fun prepareAddConsumption(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val ticketNo = args.str("ticket_no")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少单号 ticket_no")
        val grams = args.int("grams") ?: return MutationPreparation.ValidationError("缺少有效的消耗克数 grams")
        if (grams <= 0) return MutationPreparation.ValidationError("消耗克数必须大于 0 g")

        val item = inventoryRepository.findByTicket(ticketNo)
            ?: return MutationPreparation.ValidationError("未找到单号为「$ticketNo」的料卷")
        val status = MaterialStatus.fromStorage(item.status)
        if (status !in setOf(MaterialStatus.UNOPENED, MaterialStatus.IN_USE)) {
            return MutationPreparation.ValidationError("该卷当前状态为「${status.name}」，无法登记消耗")
        }
        if (grams > item.remainingGrams) {
            return MutationPreparation.ValidationError("消耗克数 ${grams} g 超过当前剩余 ${item.remainingGrams} g")
        }
        val boundSpool = inventoryRepository.loadSpoolsForItems(listOf(item.id)).firstOrNull()
        val spoolNote = resolveOptionalSpoolBinding(args, item.status, boundSpool != null)
            ?: return MutationPreparation.ValidationError(
                "该卷尚未绑定料盘且处于未拆封状态，首次使用需指定空闲料盘 spool_number 或新料盘种类 new_spool_type_name"
            )
        val after = item.remainingGrams - grams
        val details = buildList {
            add("单号" to item.ticketNo)
            add("耗材" to "${item.brandName} · ${item.typeName} ${item.subtypeName} · ${item.colorName}")
            add("本次消耗" to "$grams g")
            add("剩余变化" to "${item.remainingGrams} g → $after g")
            if (spoolNote.isNotEmpty()) add("绑定料盘" to spoolNote)
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "添加消耗记录",
                summary = "为 ${item.ticketNo} 登记消耗 $grams g",
                details = details,
                isDestructive = false,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareDeleteConsumption(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val logId = args.long("log_id") ?: return MutationPreparation.ValidationError("缺少有效的 log_id")
        val log = database.consumptionLogDao().findById(logId)
            ?: return MutationPreparation.ValidationError("未找到 ID 为 $logId 的消耗记录")
        if (ConsumptionKind.fromStorage(log.kind) != ConsumptionKind.CONSUME || log.gramsDelta >= 0) {
            return MutationPreparation.ValidationError("只能删除 CONSUME 类型的消耗记录")
        }
        val grams = -log.gramsDelta
        val item = inventoryRepository.loadItem(log.itemId)
        val terminal = item == null || MaterialStatus.fromStorage(item.status) in setOf(MaterialStatus.DISCARDED, MaterialStatus.LOOSE)
        val details = buildList {
            add("流水 ID" to "#$logId")
            add("耗材" to "${log.brandName} · ${log.typeName} ${log.subtypeName} · ${log.colorName}")
            add("消耗克数" to "$grams g")
            if (terminal) {
                add("库存变化" to "仅删除记录（料卷已删除/废弃/散盘）")
            } else {
                val restored = (item.remainingGrams + grams).coerceIn(0, item.unitWeightGrams)
                add("库存恢复" to "${item.remainingGrams} g → $restored g")
            }
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "删除消耗记录",
                summary = "删除 #$logId（$grams g），此操作不可撤销",
                details = details,
                isDestructive = true,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareInbound(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val brandName = args.str("brand_name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少品牌 brand_name")
        val typeName = args.str("type_name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少种类 type_name")
        val rawColors = args.arr("color_names")?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        if (rawColors.isEmpty()) return MutationPreparation.ValidationError("请至少提供 1 个颜色 color_names")
        if (rawColors.size > 3) return MutationPreparation.ValidationError("单卷最多支持 3 种颜色")

        val unitWeight = args.int("unit_weight_grams") ?: 1000
        if (unitWeight !in 50..20_000) return MutationPreparation.ValidationError("单卷重量需在 50–20000 g 之间")
        val rollCount = args.int("roll_count") ?: 1
        if (rollCount !in 1..99) return MutationPreparation.ValidationError("入库卷数需在 1–99 之间")

        val subtypeName = resolveSubtypeName(args.str("subtype_name"))
        val totalPriceCents = resolveTotalPriceCents(args, rollCount)
            ?: return MutationPreparation.ValidationError("价格必须为非负数值")
        val inboundDate = args.str("inbound_date")?.trim()?.takeIf { it.isNotEmpty() } ?: LocalDate.now().toString()
        runCatching { LocalDate.parse(inboundDate) }.getOrElse {
            return MutationPreparation.ValidationError("入库日期格式需为 yyyy-MM-dd")
        }
        val spoolMode = args.str("spool_mode")?.trim()?.uppercase() ?: "NONE"
        val spoolSummary = when (spoolMode) {
            "NEW_OEM" -> "为每卷新建原厂料盘"
            "EXISTING" -> {
                val nums = args.arr("existing_spool_numbers")?.mapNotNull { (it as? String)?.trim() }.orEmpty()
                if (nums.size != rollCount) {
                    return MutationPreparation.ValidationError("EXISTING 模式下 existing_spool_numbers 数量需与卷数 $rollCount 一致")
                }
                for (num in nums) {
                    val rec = spoolRepository.findSpoolByNumber(num)
                        ?: return MutationPreparation.ValidationError("未找到料盘「$num」")
                    if (rec.spool.itemId != null || rec.spool.exhausted) {
                        return MutationPreparation.ValidationError("料盘「$num」当前不可用（已绑定或已用尽）")
                    }
                }
                "绑定已有空盘：${nums.joinToString(", ")}"
            }
            else -> "不绑定料盘"
        }
        val note = args.str("note")?.trim().orEmpty().take(100)
        val details = buildList {
            add("品牌 / 种类" to "$brandName · $typeName" + if (subtypeName.isNotBlank()) " $subtypeName" else "")
            add("颜色" to rawColors.joinToString(" / "))
            add("规格与数量" to "${Formatters.gramsToKg(unitWeight)} kg × $rollCount 卷（共 ${Formatters.gramsToKg(unitWeight.toLong() * rollCount)} kg）")
            add("总价" to "¥${Formatters.centsToYuan(totalPriceCents)}")
            add("入库日期" to inboundDate)
            add("料盘" to spoolSummary)
            if (note.isNotEmpty()) add("备注" to note)
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "批量入库登记",
                summary = "入库 $brandName $typeName ${rawColors.joinToString("/")} 共 $rollCount 卷",
                details = details,
                isDestructive = false,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareUpdateStatus(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val ticketNo = args.str("ticket_no")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少单号 ticket_no")
        val rawStatus = args.str("status")?.trim()?.uppercase()
            ?: return MutationPreparation.ValidationError("缺少目标状态 status")
        val targetStatus = MaterialStatus.entries.firstOrNull { it.storageValue == rawStatus }
            ?: return MutationPreparation.ValidationError("不支持的状态：$rawStatus")
        val item = inventoryRepository.findByTicket(ticketNo)
            ?: return MutationPreparation.ValidationError("未找到单号为「$ticketNo」的料卷")
        val reason = args.str("reason")?.trim().orEmpty()
        val currentStatus = MaterialStatus.fromStorage(item.status)
        if (targetStatus == MaterialStatus.DISCARDED && reason.isEmpty()) {
            return MutationPreparation.ValidationError("将料卷设为已废弃时必须填写理由 reason")
        }
        if (targetStatus == MaterialStatus.LOOSE && currentStatus == MaterialStatus.IN_USE && reason.isEmpty()) {
            val hasSpool = inventoryRepository.loadSpoolsForItems(listOf(item.id)).isNotEmpty()
            if (hasSpool) return MutationPreparation.ValidationError("将已使用且绑盘的料卷转为散盘时必须填写理由 reason")
        }
        val isDestructive = targetStatus == MaterialStatus.DISCARDED || targetStatus == MaterialStatus.USED_UP
        val details = buildList {
            add("单号" to item.ticketNo)
            add("耗材" to "${item.brandName} · ${item.typeName} · ${item.colorName}")
            add("状态变更" to "${statusZh(currentStatus)} → ${statusZh(targetStatus)}")
            if (reason.isNotEmpty()) add("原因" to reason)
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "修改料卷状态",
                summary = "${item.ticketNo} 设为「${statusZh(targetStatus)}」",
                details = details,
                isDestructive = isDestructive,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareAdjustRemaining(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val ticketNo = args.str("ticket_no")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少单号 ticket_no")
        val newRemaining = args.int("remaining_grams")
            ?: return MutationPreparation.ValidationError("缺少 remaining_grams")
        val item = inventoryRepository.findByTicket(ticketNo)
            ?: return MutationPreparation.ValidationError("未找到单号为「$ticketNo」的料卷")
        if (MaterialStatus.fromStorage(item.status) == MaterialStatus.LOOSE) {
            return MutationPreparation.ValidationError("散盘耗材无法直接调整余量")
        }
        if (newRemaining !in 0..item.unitWeightGrams) {
            return MutationPreparation.ValidationError("剩余克数需在 0–${item.unitWeightGrams} g 之间")
        }
        val note = args.str("note")?.trim()
        val details = buildList {
            add("单号" to item.ticketNo)
            add("耗材" to "${item.brandName} · ${item.typeName} · ${item.colorName}")
            add("余量变化" to "${item.remainingGrams} g → $newRemaining g")
            if (note != null) add("备注" to note.ifEmpty { "（清空）" })
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "校准剩余重量",
                summary = "${item.ticketNo} 余量调整为 $newRemaining g",
                details = details,
                isDestructive = false,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareDeleteRoll(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val ticketNo = args.str("ticket_no")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少单号 ticket_no")
        val item = inventoryRepository.findByTicket(ticketNo)
            ?: return MutationPreparation.ValidationError("未找到单号为「$ticketNo」的料卷")
        val deleteSpool = args.bool("delete_bound_spool") ?: false
        val spool = inventoryRepository.loadSpoolsForItems(listOf(item.id)).firstOrNull()
        val details = buildList {
            add("单号" to item.ticketNo)
            add("耗材" to "${item.brandName} · ${item.typeName} ${item.subtypeName} · ${item.colorName}")
            add("当前剩余" to "${item.remainingGrams} g / ${item.unitWeightGrams} g")
            if (spool != null) {
                add("关联料盘" to "${spool.spool.number}（${if (deleteSpool) "一并删除" else "保留并退绑"}）")
            }
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "删除料卷",
                summary = "永久删除 ${item.ticketNo}，此操作不可撤销",
                details = details,
                isDestructive = true,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareAddSpools(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val typeName = args.str("spool_type_name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少料盘种类 spool_type_name")
        val spoolType = spoolRepository.getTypes().firstOrNull { it.name.equals(typeName, ignoreCase = true) }
            ?: return MutationPreparation.ValidationError("未找到料盘种类「$typeName」")
        val count = args.int("count") ?: 1
        if (count !in 1..20) return MutationPreparation.ValidationError("单次登记数量需在 1–20 之间")
        val detachable = args.bool("detachable") ?: spoolType.detachableByDefault
        val details = listOf(
            "料盘种类" to "${spoolType.name}（${spoolType.code}）",
            "数量" to "$count 个",
            "属性" to if (detachable) "可拆" else "不可拆"
        )
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "登记空料盘",
                summary = "新增 $count 个 ${spoolType.name} 空料盘",
                details = details,
                isDestructive = false,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareDeleteSpool(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val number = args.str("spool_number")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少料盘编号 spool_number")
        val rec = spoolRepository.findSpoolByNumber(number)
            ?: return MutationPreparation.ValidationError("未找到料盘「$number」")
        val deleteMaterial = args.bool("delete_bound_material") ?: false
        val details = buildList {
            add("料盘编号" to rec.spool.number)
            add("料盘种类" to rec.typeName)
            if (rec.materialTicketNo != null) {
                add("绑定耗材" to "${rec.materialTicketNo}（${if (deleteMaterial) "一并删除" else "保留"}）")
            } else {
                add("当前状态" to if (rec.spool.exhausted) "已用尽" else "空闲")
            }
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = "删除料盘",
                summary = "永久删除料盘 ${rec.spool.number}，此操作不可撤销",
                details = details,
                isDestructive = true,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    private suspend fun prepareManageDictionary(call: AiToolCall, args: Map<String, Any?>): MutationPreparation {
        val action = args.str("action")?.trim()?.lowercase()
            ?: return MutationPreparation.ValidationError("缺少 action")
        val name = args.str("name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return MutationPreparation.ValidationError("缺少 name")
        val code = args.str("code")?.trim()?.uppercase().orEmpty()
        val hex = args.str("hex")?.trim()?.uppercase().orEmpty()
        val isDestructive = action.startsWith("delete_")
        val actionLabel = when (action) {
            "add_brand" -> "新增品牌"
            "delete_brand" -> "删除品牌"
            "add_type" -> "新增耗材种类"
            "add_subtype" -> "新增耗材子项"
            "add_color" -> "新增颜色"
            "delete_spool_type" -> "删除料盘种类"
            else -> return MutationPreparation.ValidationError("不支持的字典操作：$action")
        }
        if ((action == "add_brand" || action == "add_color") && !Regex("^[A-Z]{1,3}$").matches(code)) {
            return MutationPreparation.ValidationError("代号 code 需为 1–3 个英文字母")
        }
        if (action == "add_color" && !Regex("^#([0-9A-F]{6}|[0-9A-F]{8})$").matches(hex)) {
            return MutationPreparation.ValidationError("颜色值 hex 格式需为 #RRGGBB")
        }
        if (action == "delete_brand") {
            dictionaryRepository.brands.first().firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: return MutationPreparation.ValidationError("未找到品牌「$name」")
        }
        if (action == "delete_spool_type") {
            val st = spoolRepository.getTypes().firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: return MutationPreparation.ValidationError("未找到料盘种类「$name」")
            if (spoolRepository.countByType(st.id) > 0) {
                return MutationPreparation.ValidationError("料盘种类「$name」仍有关联料盘，无法删除")
            }
        }
        val details = buildList {
            add("操作" to actionLabel)
            add("名称" to name)
            if (code.isNotEmpty()) add("代号" to code)
            if (hex.isNotEmpty()) add("色值" to hex)
        }
        return MutationPreparation.Ready(
            PendingToolAction(
                callId = call.id,
                toolName = call.name,
                title = actionLabel,
                summary = "$actionLabel：$name",
                details = details,
                isDestructive = isDestructive,
                rawArgumentsJson = call.argumentsJson
            )
        )
    }

    // ------------------------------------------------------------------
    // Write tools — execute after explicit human approval
    // ------------------------------------------------------------------

    private suspend fun execAddConsumption(args: Map<String, Any?>): MutationExecutionResult {
        val ticketNo = args.str("ticket_no")?.trim().orEmpty()
        val grams = args.int("grams") ?: return errorResult("无效的消耗克数")
        val item = inventoryRepository.findByTicket(ticketNo) ?: return errorResult("未找到单号 $ticketNo")
        val boundSpool = inventoryRepository.loadSpoolsForItems(listOf(item.id)).firstOrNull()
        val spoolAssignment = if (boundSpool == null && MaterialStatus.fromStorage(item.status) == MaterialStatus.UNOPENED) {
            buildSpoolAssignment(args) ?: return errorResult("未拆封且无盘的料卷需要先指定料盘")
        } else null
        val targetRemaining = (item.remainingGrams - grams).coerceIn(0, item.unitWeightGrams)
        val logId = inventoryRepository.updateRoll(
            id = item.id,
            remainingGrams = targetRemaining,
            note = item.note,
            spoolAssignment = spoolAssignment,
            logKind = ConsumptionKind.CONSUME,
            expectedVersion = item.version
        )
        val msg = "已登记消耗 $grams g（${item.ticketNo}，余 $targetRemaining g）"
        return okResult(msg, mapOf("log_id" to logId, "ticket_no" to item.ticketNo, "remaining_grams" to targetRemaining))
    }

    private suspend fun execDeleteConsumption(args: Map<String, Any?>): MutationExecutionResult {
        val logId = args.long("log_id") ?: return errorResult("无效的 log_id")
        val log = database.consumptionLogDao().findById(logId) ?: return errorResult("消耗记录 #$logId 已不存在")
        val item = inventoryRepository.loadItem(log.itemId)
        val deletion = inventoryRepository.deleteConsume(logId = logId, expectedVersion = item?.version)
        val msg = if (deletion.stockRestored) {
            "已删除消耗 #${deletion.logId}，恢复 ${deletion.restoredGrams} g（当前余 ${deletion.newRemaining} g）"
        } else {
            "已删除消耗记录 #${deletion.logId}（未改动库存）"
        }
        return okResult(msg, mapOf("deleted_log_id" to deletion.logId, "restored_grams" to deletion.restoredGrams))
    }

    private suspend fun execInbound(args: Map<String, Any?>): MutationExecutionResult {
        val brandName = args.str("brand_name")?.trim().orEmpty()
        val typeName = args.str("type_name")?.trim().orEmpty()
        val subtypeName = resolveSubtypeName(args.str("subtype_name"))
        val rawColors = args.arr("color_names")?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        val unitWeight = (args.int("unit_weight_grams") ?: 1000).coerceIn(50, 20_000)
        val rollCount = (args.int("roll_count") ?: 1).coerceIn(1, 99)
        val totalPriceCents = resolveTotalPriceCents(args, rollCount) ?: 0L
        val inboundDate = runCatching { LocalDate.parse(args.str("inbound_date")?.trim().orEmpty()) }
            .getOrElse { LocalDate.now() }
        val note = args.str("note")?.trim().orEmpty().take(100)

        val brands = dictionaryRepository.brands.first()
        val colors = dictionaryRepository.colors.first()
        val brandCode = brands.firstOrNull { it.name.equals(brandName, ignoreCase = true) }?.code
            ?: BrandCodes.of(brandName)
        val colorByLower = colors.associateBy { it.name.lowercase() }
        val colorHexes = rawColors.map { colorName ->
            colorByLower[colorName.lowercase()]?.hex ?: "#808080"
        }
        val colorSpec = ColorSpec(names = rawColors, hexes = colorHexes)
        val joinedColorName = colorSpec.displayName
        val joinedColorHexes = colorSpec.joinedHexes
        val colorCode = rawColors.joinToString("") { colorName ->
            colorByLower[colorName.lowercase()]?.code ?: ColorCodes.of(colorName)
        }

        val spoolMode = args.str("spool_mode")?.trim()?.uppercase() ?: "NONE"
        val assignments = when (spoolMode) {
            "NEW_OEM" -> {
                val spoolTypes = spoolRepository.getTypes()
                val oemName = OriginalSpoolType.defaultName(brandName)
                val targetType = spoolTypes.firstOrNull { it.name.equals(oemName, ignoreCase = true) }
                    ?: spoolTypes.firstOrNull { it.code.equals(brandCode, ignoreCase = true) }
                    ?: spoolTypes.firstOrNull()
                    ?: return errorResult("请先在设置中创建至少一种料盘种类")
                List(rollCount) { SpoolAssignment.New(targetType.id, targetType.detachableByDefault) }
            }
            "EXISTING" -> {
                val nums = args.arr("existing_spool_numbers")?.mapNotNull { (it as? String)?.trim() }.orEmpty()
                if (nums.size != rollCount) return errorResult("已有料盘数量与入库卷数不一致")
                nums.map { num ->
                    val rec = spoolRepository.findSpoolByNumber(num)
                        ?: return errorResult("未找到料盘 $num")
                    SpoolAssignment.Existing(rec.spool.id)
                }
            }
            else -> List(rollCount) { SpoolAssignment.None }
        }

        val result = inventoryRepository.addBatch(
            brandName = brandName,
            brandCode = brandCode,
            typeName = typeName,
            subtypeName = subtypeName,
            colorName = joinedColorName,
            colorCode = colorCode,
            colorHex = colorHexes.firstOrNull() ?: "#808080",
            colorHexes = joinedColorHexes,
            unitWeightGrams = unitWeight,
            rollCount = rollCount,
            totalPriceCents = totalPriceCents,
            inboundDate = inboundDate,
            note = note,
            spoolAssignments = assignments
        )
        return result.fold(
            onSuccess = { tickets ->
                val preview = tickets.take(3).joinToString("、") + if (tickets.size > 3) " 等 ${tickets.size} 卷" else ""
                okResult("入库成功：$preview", mapOf("tickets" to tickets, "count" to tickets.size))
            },
            onFailure = { err -> errorResult(err.message ?: "入库失败") }
        )
    }

    private suspend fun execUpdateStatus(args: Map<String, Any?>): MutationExecutionResult {
        val ticketNo = args.str("ticket_no")?.trim().orEmpty()
        val rawStatus = args.str("status")?.trim()?.uppercase().orEmpty()
        val targetStatus = MaterialStatus.entries.firstOrNull { it.storageValue == rawStatus }
            ?: return errorResult("不支持的状态：$rawStatus")
        val item = inventoryRepository.findByTicket(ticketNo) ?: return errorResult("未找到单号 $ticketNo")
        val reason = args.str("reason")?.trim().orEmpty()
        val spoolAssignment = if (targetStatus == MaterialStatus.IN_USE) buildSpoolAssignment(args) else null
        inventoryRepository.updateStatus(item.id, targetStatus, reason, spoolAssignment)
        return okResult(
            "已将 ${item.ticketNo} 状态更新为「${statusZh(targetStatus)}」",
            mapOf("ticket_no" to item.ticketNo, "status" to targetStatus.storageValue)
        )
    }

    private suspend fun execAdjustRemaining(args: Map<String, Any?>): MutationExecutionResult {
        val ticketNo = args.str("ticket_no")?.trim().orEmpty()
        val newRemaining = args.int("remaining_grams") ?: return errorResult("无效的 remaining_grams")
        val item = inventoryRepository.findByTicket(ticketNo) ?: return errorResult("未找到单号 $ticketNo")
        val note = args.str("note")?.trim() ?: item.note
        inventoryRepository.updateRoll(
            id = item.id,
            remainingGrams = newRemaining,
            note = note,
            logKind = ConsumptionKind.ADJUST,
            expectedVersion = item.version
        )
        return okResult(
            "已将 ${item.ticketNo} 余量校准为 $newRemaining g",
            mapOf("ticket_no" to item.ticketNo, "remaining_grams" to newRemaining)
        )
    }

    private suspend fun execDeleteRoll(args: Map<String, Any?>): MutationExecutionResult {
        val ticketNo = args.str("ticket_no")?.trim().orEmpty()
        val deleteSpool = args.bool("delete_bound_spool") ?: false
        val item = inventoryRepository.findByTicket(ticketNo) ?: return errorResult("未找到单号 $ticketNo")
        val boundSpoolIds = inventoryRepository.loadSpoolsForItems(listOf(item.id)).map { it.spool.id }.toSet()
        inventoryRepository.delete(item.id, expectedSpoolIds = boundSpoolIds, deleteSpools = deleteSpool)
        return okResult("已删除料卷 ${item.ticketNo}", mapOf("deleted_ticket_no" to item.ticketNo))
    }

    private suspend fun execAddSpools(args: Map<String, Any?>): MutationExecutionResult {
        val typeName = args.str("spool_type_name")?.trim().orEmpty()
        val spoolType = spoolRepository.getTypes().firstOrNull { it.name.equals(typeName, ignoreCase = true) }
            ?: return errorResult("未找到料盘种类「$typeName」")
        val count = (args.int("count") ?: 1).coerceIn(1, 20)
        val detachable = args.bool("detachable") ?: spoolType.detachableByDefault
        val numbers = spoolRepository.addSpools(spoolType.id, detachable, count)
        return okResult("已登记料盘：${numbers.joinToString("、")}", mapOf("spool_numbers" to numbers))
    }

    private suspend fun execDeleteSpool(args: Map<String, Any?>): MutationExecutionResult {
        val number = args.str("spool_number")?.trim().orEmpty()
        val deleteMaterial = args.bool("delete_bound_material") ?: false
        val rec = spoolRepository.findSpoolByNumber(number) ?: return errorResult("未找到料盘 $number")
        spoolRepository.deleteSpool(rec.spool.id, rec.spool.itemId, deleteMaterial)
        return okResult("已删除料盘 ${rec.spool.number}", mapOf("deleted_spool" to rec.spool.number))
    }

    private suspend fun execManageDictionary(args: Map<String, Any?>): MutationExecutionResult {
        val action = args.str("action")?.trim()?.lowercase().orEmpty()
        val name = args.str("name")?.trim().orEmpty()
        val code = args.str("code")?.trim()?.uppercase().orEmpty()
        val hex = args.str("hex")?.trim()?.uppercase().orEmpty()
        val createOem = args.bool("create_original_spool") ?: true
        return when (action) {
            "add_brand" -> {
                val res = if (createOem) {
                    dictionaryRepository.addBrandWithOriginalSpool(name, code)
                } else {
                    dictionaryRepository.addBrand(name, code)
                }
                res.fold(
                    onSuccess = { okResult("已新增品牌「$name」", mapOf("action" to action, "name" to name)) },
                    onFailure = { errorResult(it.message ?: "新增品牌失败") }
                )
            }
            "delete_brand" -> {
                val target = dictionaryRepository.brands.first().firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: return errorResult("未找到品牌「$name」")
                dictionaryRepository.deleteBrand(target.id)
                okResult("已删除品牌「${target.name}」", mapOf("action" to action, "name" to target.name))
            }
            "add_type" -> dictionaryRepository.addType(name).fold(
                onSuccess = { okResult("已新增耗材种类「$name」", mapOf("action" to action, "name" to name)) },
                onFailure = { errorResult(it.message ?: "新增种类失败") }
            )
            "add_subtype" -> dictionaryRepository.addSubtype(name).fold(
                onSuccess = { okResult("已新增耗材子项「$name」", mapOf("action" to action, "name" to name)) },
                onFailure = { errorResult(it.message ?: "新增子项失败") }
            )
            "add_color" -> dictionaryRepository.addColor(name, hex, code).fold(
                onSuccess = { okResult("已新增颜色「$name」", mapOf("action" to action, "name" to name)) },
                onFailure = { errorResult(it.message ?: "新增颜色失败") }
            )
            "delete_spool_type" -> {
                val target = spoolRepository.getTypes().firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?: return errorResult("未找到料盘种类「$name」")
                spoolRepository.deleteType(target.id)
                okResult("已删除料盘种类「${target.name}」", mapOf("action" to action, "name" to target.name))
            }
            else -> errorResult("不支持的字典操作：$action")
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private suspend fun resolveOptionalSpoolBinding(
        args: Map<String, Any?>,
        currentStatus: String,
        alreadyBound: Boolean
    ): String? {
        if (alreadyBound || MaterialStatus.fromStorage(currentStatus) != MaterialStatus.UNOPENED) {
            return ""
        }
        val spoolNumber = args.str("spool_number")?.trim()?.takeIf { it.isNotEmpty() }
        if (spoolNumber != null) {
            val rec = spoolRepository.findSpoolByNumber(spoolNumber)
                ?: throw IllegalArgumentException("未找到空闲料盘「$spoolNumber」")
            if (rec.spool.itemId != null || rec.spool.exhausted) {
                throw IllegalArgumentException("料盘「$spoolNumber」当前不可用")
            }
            return "绑定空闲盘 ${rec.spool.number}"
        }
        val newTypeName = args.str("new_spool_type_name")?.trim()?.takeIf { it.isNotEmpty() }
        if (newTypeName != null) {
            val st = spoolRepository.getTypes().firstOrNull { it.name.equals(newTypeName, ignoreCase = true) }
                ?: throw IllegalArgumentException("未找到料盘种类「$newTypeName」")
            return "新建并绑定 ${st.name}"
        }
        return null
    }

    private suspend fun buildSpoolAssignment(args: Map<String, Any?>): SpoolAssignment? {
        val spoolNumber = args.str("spool_number")?.trim()?.takeIf { it.isNotEmpty() }
        if (spoolNumber != null) {
            val rec = spoolRepository.findSpoolByNumber(spoolNumber) ?: return null
            if (rec.spool.itemId != null || rec.spool.exhausted) return null
            return SpoolAssignment.Existing(rec.spool.id)
        }
        val newTypeName = args.str("new_spool_type_name")?.trim()?.takeIf { it.isNotEmpty() }
        if (newTypeName != null) {
            val st = spoolRepository.getTypes().firstOrNull { it.name.equals(newTypeName, ignoreCase = true) } ?: return null
            return SpoolAssignment.New(st.id, st.detachableByDefault)
        }
        return null
    }

    private suspend fun resolveSubtypeName(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return trimmed
        val subtypes = dictionaryRepository.subtypes.first()
        return subtypes.firstOrNull { it.name.equals("Basic", ignoreCase = true) }?.name
            ?: subtypes.firstOrNull()?.name.orEmpty()
    }

    private fun resolveTotalPriceCents(args: Map<String, Any?>, rollCount: Int): Long? {
        args.double("total_price_yuan")?.let { total ->
            if (total < 0) return null
            return (total * 100.0).roundToLong()
        }
        args.double("unit_price_yuan")?.let { unit ->
            if (unit < 0) return null
            return (unit * 100.0).roundToLong() * rollCount
        }
        return 0L
    }

    private fun parseArgs(raw: String): Map<String, Any?> = runCatching {
        AiJson.parseObject(raw.ifBlank { "{}" })
    }.getOrDefault(emptyMap())

    private fun okResult(message: String, data: Map<String, Any?>): MutationExecutionResult =
        MutationExecutionResult(
            success = true,
            displayMessage = message,
            jsonPayload = AiJson.stringify(
                mapOf(
                    "status" to "ok",
                    "user_decision" to "approved_and_executed",
                    "message" to "$message（用户已确认并已完成写入，请直接汇报最终结果，不要再提醒确认卡片）"
                ) + data
            )
        )

    private fun errorResult(message: String): MutationExecutionResult =
        MutationExecutionResult(
            success = false,
            displayMessage = message,
            jsonPayload = AiJson.stringify(mapOf("status" to "error", "message" to message))
        )

    private fun statusZh(status: MaterialStatus): String = when (status) {
        MaterialStatus.UNOPENED -> "未拆封"
        MaterialStatus.IN_USE -> "已使用"
        MaterialStatus.USED_UP -> "已用尽"
        MaterialStatus.DISCARDED -> "已废弃"
        MaterialStatus.LOOSE -> "散盘"
    }

    private fun toolLabel(name: String): String = when (name) {
        AiToolRegistry.TOOL_GET_INVENTORY_OVERVIEW -> "库存总览"
        AiToolRegistry.TOOL_SEARCH_INVENTORY_ROLLS -> "查询料卷"
        AiToolRegistry.TOOL_GET_CONSUMPTION_SUMMARY -> "消耗统计"
        AiToolRegistry.TOOL_GET_RECENT_CONSUMPTIONS -> "消耗流水"
        AiToolRegistry.TOOL_GET_PRICE_HISTORY -> "采购价格"
        AiToolRegistry.TOOL_LIST_SPOOLS -> "料盘列表"
        AiToolRegistry.TOOL_LIST_DICTIONARIES -> "字典配置"
        else -> name
    }
}
