package com.materialmate.app.data.repository

import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.AiRollLookupRow
import com.materialmate.app.data.local.dao.ConsumptionLogDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.dao.InventoryGroupSummaryRow
import com.materialmate.app.data.local.dao.InventoryMatchTotalsRow
import com.materialmate.app.data.local.dao.InventoryStatsRow
import com.materialmate.app.data.local.dao.SpoolTotalsRow
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.ColorCodes
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.InventoryGroupKey
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.RollCursor
import com.materialmate.app.domain.SpoolCriteria
import com.materialmate.app.domain.STOCK_EVENT_STATUS_DELETED
import com.materialmate.app.domain.StockEventType
import com.materialmate.app.domain.TicketNumbers
import com.materialmate.app.domain.consumeAdjustmentBounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

// 库存页「编辑耗材信息」提交的全部可编辑字段
data class MaterialInfo(
    val brandName: String,
    val brandCode: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorCode: String,
    val colorHex: String,
    val colorHexes: String,
    val unitWeightGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val note: String
)

/** 一次消耗数量调整的结果，供界面提示「由旧值改为新值 · 当前剩余」。 */
data class ConsumeAdjustment(
    val logId: Long,
    val itemId: String,
    val previousGrams: Int,
    val newGrams: Int,
    val currentRemainingBefore: Int,
    val currentRemainingAfter: Int,
    val previousStatus: MaterialStatus,
    val newStatus: MaterialStatus
)

/**
 * 删除一条消耗记录的结果。
 *
 * [grams] 是这条流水原本登记的消耗量；[stockRestored] 表示是否把克数恢复回了库存
 * （耗材仍存在且为在用状态）。[restoredGrams] 是实际恢复进投影的克数：正常情况下等于
 * [grams]，当前已是满卷时被整卷封顶为 0。[previousRemaining] / [newRemaining] 只在
 * [stockRestored] 为 true 时有意义。
 */
data class ConsumeDeletion(
    val logId: Long,
    val itemId: String,
    val grams: Int,
    val stockRestored: Boolean,
    val restoredGrams: Int,
    val previousRemaining: Int,
    val newRemaining: Int,
    val previousStatus: MaterialStatus?,
    val newStatus: MaterialStatus?
)

/** The optimistic write hit a newer row version; refresh before retrying. */
class InventoryChangedException : IllegalStateException("数据已变化，请刷新后重试")

/** One consistent read snapshot of the active inventory page (groups + totals + global stats). */
data class InventoryPageSnapshot(
    val groups: List<InventoryGroupSummaryRow>,
    val totals: InventoryMatchTotalsRow,
    val stats: InventoryStatsRow
)

/** One keyset page of the spool tab with its matching count, global buckets and type options. */
data class SpoolPageSnapshot(
    val spools: List<SpoolRecord>,
    val totalMatching: Int,
    val totals: SpoolTotalsRow,
    val typeOptions: List<String>
)

data class AvailableSpoolSnapshot(
    val spools: List<SpoolRecord>,
    val totalCount: Int
)

/**
 * Fresh, filter-independent scope of a whole-group deletion:
 * - [totalRollCount] every roll of the specification, whatever its status or search visibility;
 * - [matchingRollCount] how many of them the current page predicate shows;
 * - [boundSpoolIds] every spool bound to any roll of the group.
 */
data class GroupDeletionSnapshot(
    val totalRollCount: Int,
    val matchingRollCount: Int,
    val boundSpoolIds: List<Long>
)

data class CreatedRollRef(
    val itemId: String,
    val ticketNo: String,
    val spoolTypeId: Long?
)

class InventoryRepository(
    private val inventoryDao: InventoryDao,
    private val consumptionLogDao: ConsumptionLogDao,
    private val database: AppDatabase,
    private val spoolRepository: SpoolRepository
) {

    @VisibleForTesting
    internal val items: Flow<List<InventoryItemEntity>> = inventoryDao.observeAll()

    /** Schema v15: resolves brand / type / subtype names to dictionary ids inside write transactions. */
    private val identityResolver = DictionaryIdentityResolver(database.dictionaryDao())

    /**
     * Schema v16: the single low-level recorder for the append-only `stock_event`
     * ledger. Every public write method below funnels its event through the
     * private [appendEvent] helper (and [appendDeletionEvent] for terminal
     * deletes) inside the SAME `database.withTransaction` block that performed
     * the projection write, after the final projection state is known. Any
     * failure — validation, optimistic version, constraint, or the event insert
     * itself — rolls the projection and its event(s) back together.
     */
    private val stockEvents = StockEventRecorder(database)

    // Range-independent aggregates keyed by the same data_revision counter the
    // pages observe. Typing a search re-runs the filtered group/roll queries but
    // no longer rescans the whole inventory for the header stats or the whole
    // spool table for its unfiltered totals on every keystroke.
    private val revisionCacheLock = Any()
    @Volatile
    private var cachedInventoryStats: Pair<Long, InventoryStatsRow>? = null
    @Volatile
    private var cachedSpoolTotals: Pair<Long, SpoolTotalsRow>? = null
    @Volatile
    private var cachedSpoolTypeNames: Pair<Long, List<String>>? = null

    private suspend fun loadRevision(): Long? = database.statsDao().currentRevision()

    private suspend fun loadInventoryStatsCached(): InventoryStatsRow {
        val revision = loadRevision() ?: return inventoryDao.inventoryStats()
        synchronized(revisionCacheLock) {
            cachedInventoryStats?.takeIf { it.first == revision }?.let { return it.second }
        }
        val fresh = inventoryDao.inventoryStats()
        synchronized(revisionCacheLock) { cachedInventoryStats = revision to fresh }
        return fresh
    }

    private suspend fun loadSpoolTotalsCached(): SpoolTotalsRow {
        val revision = loadRevision() ?: return inventoryDao.spoolTotals()
        synchronized(revisionCacheLock) {
            cachedSpoolTotals?.takeIf { it.first == revision }?.let { return it.second }
        }
        val fresh = inventoryDao.spoolTotals()
        synchronized(revisionCacheLock) { cachedSpoolTotals = revision to fresh }
        return fresh
    }

    private suspend fun loadSpoolTypeNamesCached(): List<String> {
        val revision = loadRevision() ?: return inventoryDao.spoolTypeNames().sorted()
        synchronized(revisionCacheLock) {
            cachedSpoolTypeNames?.takeIf { it.first == revision }?.let { return it.second }
        }
        val fresh = inventoryDao.spoolTypeNames().sorted()
        synchronized(revisionCacheLock) { cachedSpoolTypeNames = revision to fresh }
        return fresh
    }

    // ------------------------------------------------------------------
    // v5.1 bounded read path. These methods never materialise the whole
    // inventory/spool tables; every list is a keyset page or an aggregate.
    // ------------------------------------------------------------------

    /** Single-row revision counter bumped by triggers on inventory/ledger/spool tables. */
    fun observeRevision(): Flow<Long> = inventoryDao.observeRevision()

    /**
     * Consistent snapshot for a first page / refresh: group summary rows
     * (keyset after [after], limit rows), match totals and global stats.
     */
    suspend fun loadInventoryPage(
        statusFilter: String?,
        pattern: String?,
        after: InventoryGroupKey?,
        limit: Int
    ): InventoryPageSnapshot = database.withTransaction {
        InventoryPageSnapshot(
            groups = inventoryDao.groupSummaries(
                statusFilter = statusFilter,
                pattern = pattern,
                hasCursor = if (after != null) 1 else 0,
                afterBrand = after?.brandName.orEmpty(),
                afterType = after?.typeName.orEmpty(),
                afterSubtype = after?.subtypeName.orEmpty(),
                afterColor = after?.colorName.orEmpty(),
                afterWeight = after?.unitWeightGrams ?: Int.MIN_VALUE,
                limit = limit
            ),
            totals = inventoryDao.matchTotals(statusFilter, pattern),
            stats = loadInventoryStatsCached()
        )
    }

    suspend fun loadInventoryStats(): InventoryStatsRow = loadInventoryStatsCached()

    /** One bounded, keyset-paginated page of rolls inside a single expanded group. */
    suspend fun loadGroupRolls(
        group: InventoryGroupKey,
        statusFilter: String?,
        pattern: String?,
        after: RollCursor?,
        limit: Int
    ): List<InventoryItemEntity> = inventoryDao.groupRolls(
        brandName = group.brandName,
        typeName = group.typeName,
        subtypeName = group.subtypeName,
        colorName = group.colorName,
        unitWeightGrams = group.unitWeightGrams,
        statusFilter = statusFilter,
        pattern = pattern,
        hasCursor = if (after != null) 1 else 0,
        afterCreatedAt = after?.createdAt ?: 0L,
        afterId = after?.id.orEmpty(),
        limit = limit
    )

    /** Spool records bound to just the given (already loaded) rolls. */
    suspend fun loadSpoolsForItems(itemIds: Collection<String>): List<SpoolRecord> =
        if (itemIds.isEmpty()) emptyList()
        else itemIds.toList().chunked(900).flatMap { inventoryDao.spoolsForItems(it) }

    /** Fresh, filter-independent deletion scope for one group key. */
    suspend fun loadGroupDeletionSnapshot(
        group: InventoryGroupKey,
        statusFilter: String?,
        pattern: String?
    ): GroupDeletionSnapshot = database.withTransaction {
        GroupDeletionSnapshot(
            totalRollCount = inventoryDao.groupRollCount(
                group.brandName, group.typeName, group.subtypeName, group.colorName, group.unitWeightGrams
            ),
            matchingRollCount = inventoryDao.groupRollCountMatching(
                group.brandName, group.typeName, group.subtypeName, group.colorName, group.unitWeightGrams,
                statusFilter, pattern
            ),
            boundSpoolIds = inventoryDao.boundSpoolIdsForGroup(
                group.brandName, group.typeName, group.subtypeName, group.colorName, group.unitWeightGrams
            )
        )
    }

    /** Keyset page of the spool tab (newest id first) with totals and type options. */
    suspend fun loadSpoolPage(
        criteria: SpoolCriteria,
        afterId: Long?,
        limit: Int
    ): SpoolPageSnapshot {
        val status = criteria.status?.storageKey
        val typeName = criteria.typeName
        val pattern = criteria.searchPattern
        return database.withTransaction {
            SpoolPageSnapshot(
                spools = inventoryDao.spoolPage(
                    spoolStatus = status,
                    typeName = typeName,
                    pattern = pattern,
                    hasCursor = if (afterId != null) 1 else 0,
                    afterId = afterId ?: 0L,
                    limit = limit
                ),
                totalMatching = inventoryDao.spoolMatchCount(status, typeName, pattern),
                totals = loadSpoolTotalsCached(),
                typeOptions = loadSpoolTypeNamesCached()
            )
        }
    }

    /** Keyset page of available (idle, non-exhausted) spools for binding dialogs. */
    suspend fun loadAvailableSpools(
        pattern: String?,
        afterId: Long?,
        limit: Int
    ): AvailableSpoolSnapshot = database.withTransaction {
        AvailableSpoolSnapshot(
            spools = inventoryDao.availableSpools(
                pattern = pattern,
                hasCursor = if (afterId != null) 1 else 0,
                afterId = afterId ?: 0L,
                limit = limit
            ),
            totalCount = inventoryDao.availableSpoolCount(pattern)
        )
    }

    suspend fun loadSpoolDetail(spoolId: Long): SpoolRecord? = inventoryDao.findSpoolRecord(spoolId)

    suspend fun loadItem(itemId: String): InventoryItemEntity? = inventoryDao.find(itemId)

    suspend fun findByTicket(ticketNo: String): InventoryItemEntity? =
        inventoryDao.findByTicketOrNull(ticketNo.trim())

    suspend fun searchRollsForAi(
        statusFilter: String?,
        pattern: String?,
        limit: Int
    ): List<AiRollLookupRow> = inventoryDao.searchRollsForAi(statusFilter, pattern, limit.coerceIn(1, 50))

    suspend fun loadBindableUnboundItems(query: String, limit: Int = 40): List<InventoryItemEntity> {
        val pattern = query.trim().takeIf { it.isNotEmpty() }?.let {
            com.materialmate.app.domain.InventoryQueryRules.likePattern(it)
        }
        return inventoryDao.bindableUnboundItems(pattern, limit)
    }

    suspend fun addBatch(
        brandName: String,
        brandCode: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorCode: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        rollCount: Int,
        totalPriceCents: Long,
        inboundDate: LocalDate,
        note: String,
        spoolAssignments: List<SpoolAssignment> = List(rollCount.coerceIn(0, 99)) { SpoolAssignment.None }
    ): Result<List<String>> = addBatchWithRefs(
        brandName = brandName,
        brandCode = brandCode,
        typeName = typeName,
        subtypeName = subtypeName,
        colorName = colorName,
        colorCode = colorCode,
        colorHex = colorHex,
        colorHexes = colorHexes,
        unitWeightGrams = unitWeightGrams,
        rollCount = rollCount,
        totalPriceCents = totalPriceCents,
        inboundDate = inboundDate,
        note = note,
        spoolAssignments = spoolAssignments
    ).map { refs -> refs.map { it.ticketNo } }

    suspend fun addBatchWithRefs(
        brandName: String,
        brandCode: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorCode: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        rollCount: Int,
        totalPriceCents: Long,
        inboundDate: LocalDate,
        note: String,
        spoolAssignments: List<SpoolAssignment> = List(rollCount.coerceIn(0, 99)) { SpoolAssignment.None }
    ): Result<List<CreatedRollRef>> = try {
        require(rollCount in 1..99) { "卷数需在 1–99 之间" }
        require(totalPriceCents in 0..(Int.MAX_VALUE.toLong() * rollCount)) { "价格超出范围" }
        require(spoolAssignments.size == rollCount) { "料盘配置与卷数不一致" }
        val existingSpools = spoolAssignments.filterIsInstance<SpoolAssignment.Existing>().map { it.spoolId }
        require(existingSpools.size == existingSpools.toSet().size) { "同一个料盘不能绑定多卷耗材" }

        // Single source for the legacy snapshot columns and the normalised
        // roll_color rows: both are derived from the same ColorSpec parse.
        val canonicalColor = RollColorRows.canonical(colorName, colorHexes, colorHex)
        val storedColorName = canonicalColor.name
        val storedColorHex = canonicalColor.hex
        val storedColorHexes = canonicalColor.hexes

        val datePrefix = TicketNumbers.datePrefix(inboundDate)
        val ticketPrefix = TicketNumbers.prefix(
            datePrefix = datePrefix,
            brandCode = brandCode.ifBlank { BrandCodes.of(brandName) },
            colorCode = colorCode.ifBlank { ColorCodes.of(storedColorName) },
            typeName = typeName,
            subtypeName = subtypeName
        )
        val tickets = database.withTransaction {
            val existing = inventoryDao.ticketNumbersWithPrefix(ticketPrefix)
            val firstSequence = TicketNumbers.nextSequence(existing, ticketPrefix)
            val timestamp = System.currentTimeMillis()
            val displayDate = inboundDate.toString()
            val trimmedNote = note.trim()
            val unitPrice = totalPriceCents / rollCount
            val extraCents = totalPriceCents % rollCount
            val colorLabelIds = RollColorRows.labelIdsByLowerName(database.dictionaryDao().getColors())
            // Stable dictionary ids for this batch: resolved once inside the
            // same transaction as the inventory + purchase inserts. Unknown /
            // custom names simply stay null and keep their snapshot text.
            val identity = identityResolver.resolve(brandName, typeName, subtypeName)
            val newItems = (1..rollCount).map { roll ->
                InventoryItemEntity(
                    id = UUID.randomUUID().toString(),
                    ticketNo = TicketNumbers.build(ticketPrefix, firstSequence + roll - 1),
                    brandName = brandName,
                    typeName = typeName,
                    subtypeName = subtypeName,
                    colorName = storedColorName,
                    colorHex = storedColorHex,
                    colorHexes = storedColorHexes,
                    unitWeightGrams = unitWeightGrams,
                    remainingGrams = unitWeightGrams,
                    unitPriceCents = (unitPrice + if (roll <= extraCents) 1 else 0).toInt(),
                    inboundDate = displayDate,
                    note = trimmedNote,
                    status = MaterialStatus.UNOPENED.storageValue,
                    createdAt = timestamp + roll,
                    spoolRegistered = true,
                    brandId = identity.brandId,
                    typeId = identity.typeId,
                    subtypeId = identity.subtypeId
                )
            }
            inventoryDao.insertAll(newItems)
            // Every roll in the batch shares the same canonical colours; parse
            // once and only clone the itemId instead of re-parsing per roll.
            val colorTemplate = RollColorRows.build(
                itemId = newItems.first().id,
                colorName = storedColorName,
                colorHexes = storedColorHexes,
                colorHex = storedColorHex,
                labelIds = colorLabelIds
            )
            val rollColors = if (colorTemplate.isEmpty()) emptyList() else newItems.flatMap { item ->
                colorTemplate.map { color -> color.copy(itemId = item.id) }
            }
            if (rollColors.isNotEmpty()) database.rollColorDao().insertAll(rollColors)
            consumptionLogDao.insertPurchase(
                PurchaseRecordEntity(
                    id = newItems.first().id,
                    inboundDate = displayDate,
                    recordedAt = timestamp,
                    brandName = brandName,
                    typeName = typeName,
                    subtypeName = subtypeName,
                    colorName = storedColorName,
                    unitWeightGrams = unitWeightGrams,
                    rolls = rollCount,
                    amountCents = totalPriceCents,
                    brandId = identity.brandId,
                    typeId = identity.typeId,
                    subtypeId = identity.subtypeId
                )
            )
            if (spoolAssignments.any { it != SpoolAssignment.None }) {
                newItems.zip(spoolAssignments).forEach { (item, assignment) ->
                    spoolRepository.assignInbound(item, assignment)
                }
            }
            // v16: each roll's opening balance is an explicit INBOUND fact, in
            // stable roll / ticket order. delta = +unitWeightGrams, remainingAfter
            // = the full opening roll, statusAfter = its initial status (UNOPENED).
            // One batched insert for the whole batch (up to 99 rows) instead of
            // one round-trip per roll.
            val eventAt = System.currentTimeMillis()
            val businessDate = BusinessDates.dayStringOf(eventAt)
            stockEvents.appendEvents(
                newItems.map { item ->
                    stockEvents.event(
                        item = item,
                        eventType = StockEventType.INBOUND,
                        deltaGrams = item.unitWeightGrams,
                        detail = "入库",
                        occurredAt = eventAt,
                        businessDate = businessDate
                    )
                }
            )
            newItems.map { item ->
                val boundSpool = database.spoolDao().findByItem(item.id)
                CreatedRollRef(
                    itemId = item.id,
                    ticketNo = item.ticketNo,
                    spoolTypeId = boundSpool?.typeId
                )
            }
        }
        Result.success(tickets)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    /**
     * 更新单卷剩余量。默认把手动调整记成 ADJUST；消耗页传入 [ConsumptionKind.CONSUME]，
     * 流水与克数在同一个事务里写入，数据页可以直接按天还原真实消耗。
     * 返回本次写入的流水 id，供消耗页「撤回」使用。
     */
    suspend fun updateRoll(
        id: String,
        remainingGrams: Int,
        note: String,
        spoolAssignment: SpoolAssignment? = null,
        logKind: ConsumptionKind = ConsumptionKind.ADJUST,
        expectedVersion: Long? = null
    ): Long? = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        expectedVersion?.let { expected ->
            if (item.version != expected) throw InventoryChangedException()
        }
        require(MaterialStatus.fromStorage(item.status) != MaterialStatus.LOOSE) { "请先恢复散盘" }
        val hadSpool = database.spoolDao().findByItem(id) != null
        val remaining = remainingGrams.coerceIn(0, item.unitWeightGrams)
        val status = statusFromWeight(item, remaining, item.unitWeightGrams)
        // May bind a fresh spool for the first use; throws SpoolRequiredException
        // before any projection write when the business rule is not met.
        spoolRepository.syncMaterialStatus(item, status, spoolAssignment)
        inventoryDao.updateRoll(id, remaining, note.trim(), status.storageValue)
        // consumption_log keeps its existing semantics (only a real delta logs;
        // id is null for a zero-delta note / no-op write).
        val logId = logChange(item, logKind, remaining, resolver = identityResolver)
        // v16: re-read the FINAL projection, then append exactly one audit event
        // in this same transaction. delta is the real change, never a request value.
        val updated = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        val delta = updated.remainingGrams - item.remainingGrams
        val boundNewSpool = !hadSpool && database.spoolDao().findByItem(id) != null
        val eventType = when {
            // Real consumption is the only negative delta recorded with kind CONSUME;
            // a consume-shaped write that moves grams the other way is a manual ADJUST.
            delta < 0 && logKind == ConsumptionKind.CONSUME -> StockEventType.CONSUME
            delta != 0 -> StockEventType.ADJUST
            // Zero-delta writes are audited but never pretend that grams moved.
            boundNewSpool -> StockEventType.SPOOL_BIND
            updated.status != item.status -> StockEventType.STATUS_CHANGE
            else -> StockEventType.NOTE
        }
        appendEvent(
            item = updated,
            eventType = eventType,
            deltaGrams = delta,
            referenceLogId = logId,
            detail = when {
                eventType == StockEventType.SPOOL_BIND ->
                    database.spoolDao().findByItem(id)?.let { "绑定料盘 ${it.number}" }.orEmpty()
                eventType == StockEventType.ADJUST -> "手动调整"
                eventType == StockEventType.STATUS_CHANGE -> "状态更新"
                eventType == StockEventType.NOTE && updated.note != item.note -> "备注更新"
                eventType == StockEventType.NOTE -> "无余量变化"
                else -> ""
            }
        )
        logId
    }

    /**
     * 撤回刚刚登记的一次消耗：删除对应流水并恢复克数 / 状态。
     * 只允许撤回本卷自己的流水，记录已变化时拒绝，避免误删其他事件。
     */
    suspend fun undoConsume(
        itemId: String,
        logId: Long,
        previousRemainingGrams: Int,
        previousStatus: MaterialStatus
    ) = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(itemId)) { "该耗材已不存在" }
        val log = requireNotNull(consumptionLogDao.findById(logId)) { "这条消耗记录不存在" }
        require(log.itemId == itemId && ConsumptionKind.fromStorage(log.kind) == ConsumptionKind.CONSUME && log.gramsDelta < 0) {
            "只能撤回消耗记录"
        }
        // Only a consume that is still the roll's latest ledger row and has not
        // been invalidated by a status/weight change may be undone. Corrections
        // are applied against the live row, never against a stale UI snapshot.
        require(consumptionLogDao.latestLogId(itemId) == logId) {
            "只能撤回该卷最近一条消耗记录"
        }
        val currentStatus = MaterialStatus.fromStorage(item.status)
        require(currentStatus != MaterialStatus.DISCARDED && currentStatus != MaterialStatus.LOOSE) {
            "耗材状态已变化，无法撤回"
        }
        val target = (item.remainingGrams + (-log.gramsDelta)).coerceIn(0, item.unitWeightGrams)
        require(target == previousRemainingGrams) { "消耗记录已变化，无法撤回" }
        val remaining = target
        val status = when (previousStatus) {
            MaterialStatus.UNOPENED, MaterialStatus.IN_USE -> previousStatus
            else -> when {
                remaining <= 0 -> MaterialStatus.USED_UP
                remaining >= item.unitWeightGrams -> MaterialStatus.UNOPENED
                else -> MaterialStatus.IN_USE
            }
        }
        val deleted = consumptionLogDao.deleteByIdForItem(logId, itemId)
        require(deleted > 0) { "这条消耗记录已变化，无法撤回" }
        inventoryDao.restoreRoll(itemId, remaining, status.storageValue)
        // v16: the restored grams are an explicit UNDO_CONSUME fact that still
        // references the consumption_log row that was just removed.
        val updated = requireNotNull(inventoryDao.find(itemId)) { "该耗材已不存在" }
        appendEvent(
            item = updated,
            eventType = StockEventType.UNDO_CONSUME,
            deltaGrams = updated.remainingGrams - item.remainingGrams,
            referenceLogId = logId,
            detail = "撤回消耗 ${-log.gramsDelta} g"
        )
        Unit
    }

    /**
     * 调整一条已登记的 CONSUME 流水数量：流水克数、同卷后续余量快照、
     * 库存剩余克数与状态在同一个事务里一起更新。
     *
     * - 只能改 CONSUME 且克数为负的流水；已删除 / 已废弃 / 散盘的耗材不允许调整。
     * - 新数量必须落在 [consumeAdjustmentBounds] 内（1 g 起，调大不能超过现有剩余，调小不能超过整卷重量）。
     * - 状态按调整后的余量重算；调至用尽时同步不可拆料盘为已用尽，调回有余量时不强行启用已用尽料盘（与撤回口径一致）。
     * - 较早流水的消耗量变化后，同卷之后流水的 remainingAfter 快照同步平移，保持数据页回溯口径不变。
     */
    suspend fun adjustConsume(
        logId: Long,
        newGrams: Int,
        expectedVersion: Long? = null
    ): ConsumeAdjustment = database.withTransaction {
        require(newGrams > 0) { "消耗量需大于 0" }
        val log = requireNotNull(consumptionLogDao.findById(logId)) { "这条消耗记录已不存在" }
        val kind = ConsumptionKind.fromStorage(log.kind)
        require(kind == ConsumptionKind.CONSUME && log.gramsDelta < 0) { "只能调整消耗记录" }
        val oldGrams = -log.gramsDelta
        val item = requireNotNull(inventoryDao.find(log.itemId)) { "该耗材已删除，无法调整消耗" }
        expectedVersion?.let { expected ->
            if (item.version != expected) throw InventoryChangedException()
        }
        val previousStatus = MaterialStatus.fromStorage(item.status)
        require(previousStatus != MaterialStatus.DISCARDED) { "已废弃的耗材无法调整消耗" }
        require(previousStatus != MaterialStatus.LOOSE) { "散盘耗材无法调整消耗" }
        val bounds = consumeAdjustmentBounds(oldGrams, item.remainingGrams, item.unitWeightGrams)
        require(newGrams in bounds.minGrams..bounds.maxGrams) {
            if (newGrams > bounds.maxGrams) "最多可调整为 ${bounds.maxGrams} g"
            else "最少可调整为 ${bounds.minGrams} g"
        }
        if (newGrams == oldGrams) {
            return@withTransaction ConsumeAdjustment(
                logId = log.id,
                itemId = item.id,
                previousGrams = oldGrams,
                newGrams = newGrams,
                currentRemainingBefore = item.remainingGrams,
                currentRemainingAfter = item.remainingGrams,
                previousStatus = previousStatus,
                newStatus = previousStatus
            )
        }
        val delta = oldGrams - newGrams
        val newRemaining = item.remainingGrams + delta
        val newStatus = when {
            newRemaining <= 0 -> MaterialStatus.USED_UP
            newRemaining >= item.unitWeightGrams -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }
        if (newStatus == MaterialStatus.USED_UP) {
            spoolRepository.syncMaterialStatus(item, newStatus)
        }
        inventoryDao.updateRoll(item.id, newRemaining, item.note, newStatus.storageValue)
        val newRemainingAfter = (log.remainingAfter + delta)
            .coerceIn(0, log.unitWeightGrams.coerceAtLeast(1))
        val updated = consumptionLogDao.updateConsume(log.id, item.id, -newGrams, newRemainingAfter)
        require(updated == 1) { "这条消耗记录已变化，请重试" }
        consumptionLogDao.shiftRemainingAfter(item.id, log.occurredAt, log.id, delta)
        // v16: correcting a consume is an ADJUST event (not a second CONSUME) whose
        // delta is the real projection change and whose reference points at the
        // corrected consumption_log row. A no-op call returned above and writes nothing.
        val finalItem = requireNotNull(inventoryDao.find(item.id)) { "该耗材已不存在" }
        appendEvent(
            item = finalItem,
            eventType = StockEventType.ADJUST,
            deltaGrams = finalItem.remainingGrams - item.remainingGrams,
            referenceLogId = log.id,
            detail = "调整消耗 ${oldGrams}g → ${newGrams}g"
        )
        ConsumeAdjustment(
            logId = log.id,
            itemId = item.id,
            previousGrams = oldGrams,
            newGrams = newGrams,
            currentRemainingBefore = item.remainingGrams,
            currentRemainingAfter = newRemaining,
            previousStatus = previousStatus,
            newStatus = newStatus
        )
    }

    /**
     * 删除一条已登记的消耗记录（v5.2）。
     *
     * 与 [undoConsume]（只撤回某卷最近一条流水）不同，任意一条 CONSUME 流水都可以删除：
     * - 耗材仍存在且未废弃 / 未散盘：删除流水、把这笔消耗的克数恢复回该卷（整卷封顶）、
     *   按余量重算状态、平移同卷后续流水的 remainingAfter 快照，并追加一条 UNDO_CONSUME 库存事件；
     * - 耗材已删除 / 已废弃 / 已散盘：只删除流水并更新统计，不改动库存，也不追加库存事件
     *   （已删除的卷其 DELETE 事件必须仍是该卷最后一条事件）。
     *
     * `usage_daily` 与 `data_revision` 由 `consumption_log` 上的 SQLite 触发器在同一事务内维护。
     * 调回有余量时不自动启用已用尽的不可拆料盘（与撤回 / 调整口径一致）。
     */
    suspend fun deleteConsume(logId: Long, expectedVersion: Long? = null): ConsumeDeletion = database.withTransaction {
        val log = requireNotNull(consumptionLogDao.findById(logId)) { "这条消耗记录已不存在" }
        require(ConsumptionKind.fromStorage(log.kind) == ConsumptionKind.CONSUME && log.gramsDelta < 0) {
            "只能删除消耗记录"
        }
        val grams = -log.gramsDelta
        val item = inventoryDao.find(log.itemId)
        if (item != null) {
            expectedVersion?.let { expected ->
                if (item.version != expected) throw InventoryChangedException()
            }
        }
        val previousStatus = item?.let { MaterialStatus.fromStorage(it.status) }
        val terminalStatus = previousStatus == MaterialStatus.DISCARDED || previousStatus == MaterialStatus.LOOSE
        if (item == null || terminalStatus) {
            val deleted = consumptionLogDao.deleteByIdForItem(logId, log.itemId)
            require(deleted > 0) { "这条消耗记录已变化，请重试" }
            return@withTransaction ConsumeDeletion(
                logId = logId,
                itemId = log.itemId,
                grams = grams,
                stockRestored = false,
                restoredGrams = 0,
                previousRemaining = 0,
                newRemaining = 0,
                previousStatus = previousStatus,
                newStatus = null
            )
        }
        val previousRemaining = item.remainingGrams
        // 与 undoConsume 一致：恢复量按整卷封顶。当前已是满卷（例如之后手动改回未拆封）时
        // 不重复加克数，只删流水；投影始终落在 0..unitWeightGrams。
        val newRemaining = (previousRemaining + grams).coerceIn(0, item.unitWeightGrams)
        val restored = newRemaining - previousRemaining
        val newStatus = when {
            newRemaining <= 0 -> MaterialStatus.USED_UP
            newRemaining >= item.unitWeightGrams -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }
        val deleted = consumptionLogDao.deleteByIdForItem(logId, log.itemId)
        require(deleted > 0) { "这条消耗记录已变化，请重试" }
        inventoryDao.restoreRoll(item.id, newRemaining, newStatus.storageValue)
        if (restored != 0) consumptionLogDao.shiftRemainingAfter(item.id, log.occurredAt, log.id, restored)
        val updated = requireNotNull(inventoryDao.find(item.id)) { "该耗材已不存在" }
        appendEvent(
            item = updated,
            eventType = StockEventType.UNDO_CONSUME,
            deltaGrams = updated.remainingGrams - previousRemaining,
            referenceLogId = log.id,
            detail = "删除消耗记录 ${grams} g"
        )
        ConsumeDeletion(
            logId = logId,
            itemId = log.itemId,
            grams = grams,
            stockRestored = true,
            restoredGrams = restored,
            previousRemaining = previousRemaining,
            newRemaining = newRemaining,
            previousStatus = previousStatus,
            newStatus = newStatus
        )
    }

    suspend fun updateStatus(
        id: String,
        status: MaterialStatus,
        reason: String,
        spoolAssignment: SpoolAssignment? = null
    ): Unit = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        val before = MaterialStatus.fromStorage(item.status)
        var referenceLogId: Long? = null
        if (status == MaterialStatus.LOOSE) {
            // markLoose keeps the grams and detaches the spool; the status event is
            // appended once below (markLoose itself never writes stock_event).
            spoolRepository.markLoose(item, reason)
            if (before == MaterialStatus.DISCARDED) {
                referenceLogId = consumptionLogDao.logChange(
                    item, ConsumptionKind.RESTORE, item.remainingGrams, item.remainingGrams, reason.trim(),
                    resolver = identityResolver
                )
            }
            val updated = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
            appendEvent(
                item = updated,
                eventType = if (before == MaterialStatus.DISCARDED) StockEventType.RESTORE else StockEventType.STATUS_CHANGE,
                deltaGrams = updated.remainingGrams - item.remainingGrams,
                referenceLogId = referenceLogId,
                detail = if (reason.isNotBlank()) reason.trim() else "转为散盘"
            )
            return@withTransaction
        }
        require(status != MaterialStatus.DISCARDED || reason.isNotBlank()) { "请填写废弃理由" }
        val remaining = when (status) {
            MaterialStatus.UNOPENED -> item.unitWeightGrams
            MaterialStatus.USED_UP, MaterialStatus.LOOSE -> 0
            MaterialStatus.IN_USE, MaterialStatus.DISCARDED -> item.remainingGrams
        }
        spoolRepository.syncMaterialStatus(item, status, spoolAssignment)
        inventoryDao.updateStatus(
            id = id,
            status = status.storageValue,
            discardReason = if (status == MaterialStatus.DISCARDED) reason.trim() else "",
            remainingGrams = remaining
        )
        if (status == MaterialStatus.DISCARDED) {
            // 废弃不改变数据库里的剩余克数，但库存从此不可用：流水中记一条 −剩余 的虚拟变化
            if (before != MaterialStatus.DISCARDED && item.remainingGrams > 0) {
                referenceLogId = consumptionLogDao.logChange(
                    item = item,
                    kind = ConsumptionKind.DISCARD,
                    remainingAfter = item.remainingGrams,
                    deltaOverride = -item.remainingGrams,
                    detail = reason.trim(),
                    resolver = identityResolver
                )
            }
        } else if (before == MaterialStatus.DISCARDED) {
            referenceLogId = consumptionLogDao.logChange(
                item, ConsumptionKind.RESTORE, remaining, remaining, reason.trim(),
                resolver = identityResolver
            )
        } else {
            referenceLogId = logChange(item = item, kind = ConsumptionKind.ADJUST, remainingAfter = remaining, resolver = identityResolver)
        }
        // v16: the stock event's delta is the REAL projection change. In particular
        // DISCARD keeps inventory_item.remainingGrams (still an active row), so its
        // event delta is 0 and its statusAfter is DISCARDED; RESTORE to UNOPENED
        // refills the projection and records that positive delta. consumption_log's
        // legacy virtual DISCARD amount is intentionally not copied here.
        val updated = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        val eventType = when {
            status == MaterialStatus.DISCARDED -> StockEventType.DISCARD
            before == MaterialStatus.DISCARDED -> StockEventType.RESTORE
            else -> StockEventType.STATUS_CHANGE
        }
        appendEvent(
            item = updated,
            eventType = eventType,
            deltaGrams = updated.remainingGrams - item.remainingGrams,
            referenceLogId = referenceLogId,
            detail = when {
                reason.isNotBlank() -> reason.trim()
                eventType == StockEventType.DISCARD -> "废弃"
                eventType == StockEventType.RESTORE -> "恢复"
                else -> "状态 ${before.storageValue} → ${updated.status}"
            }
        )
    }

    suspend fun delete(id: String, expectedSpoolIds: Set<Long>, deleteSpools: Boolean) = database.withTransaction {
        val item = inventoryDao.find(id)
        spoolRepository.prepareMaterialDeletion(listOf(id), expectedSpoolIds, deleteSpools)
        val removeLogId = if (item != null && item.remainingGrams > 0 &&
            MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED
        ) {
            consumptionLogDao.logChange(item, ConsumptionKind.REMOVE, remainingAfter = 0, resolver = identityResolver)
        } else null
        // The schema FK cascades too; delete explicitly inside this same
        // transaction so correctness does not depend on PRAGMA foreign_keys.
        database.rollColorDao().deleteForItem(id)
        inventoryDao.deleteById(id)
        // v16: the terminal DELETE closes the roll's ledger at remainingAfter=0
        // (including discarded rolls, whose remaining is still non-zero in the
        // projection). Written after the row is gone, in the same transaction.
        if (item != null) appendDeletionEvent(item, referenceLogId = removeLogId, detail = "删除耗材")
    }

    /**
     * 编辑单卷耗材的全部信息。品牌 / 种类 / 子项 / 颜色 / 日期发生变化时，
     * 按新组合重新生成入库单号（同一前缀内继续递增），其余情况保留原单号。
     */
    suspend fun updateMaterial(
        id: String,
        info: MaterialInfo,
        spoolAssignment: SpoolAssignment? = null
    ): String = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        // Canonical snapshot + normalised rows are derived from the same parse;
        // a stale or non-canonical client payload can never desynchronise them.
        val newColor = RollColorRows.canonical(info.colorName, info.colorHexes, info.colorHex)
        val newColorName = newColor.name
        val newColorHex = newColor.hex
        val newColorHexes = newColor.hexes
        val newDate = runCatching { LocalDate.parse(info.inboundDate.trim()) }
            .getOrElse { LocalDate.parse(item.inboundDate) }
        val inboundDate = newDate.toString()
        // Brand / type / subtype may all change in one edit: resolve the new
        // dictionary ids from the submitted names inside this transaction.
        // Unknown names yield null (snapshot still stores the submitted text).
        val identity = identityResolver.resolve(info.brandName, info.typeName, info.subtypeName)

        val identityChanged = info.brandName != item.brandName ||
            info.typeName != item.typeName ||
            info.subtypeName != item.subtypeName ||
            newColorName != item.colorName ||
            inboundDate != item.inboundDate

        val ticketNo = if (identityChanged) {
            val prefix = TicketNumbers.prefix(
                datePrefix = TicketNumbers.datePrefix(newDate),
                brandCode = info.brandCode.ifBlank { BrandCodes.of(info.brandName) },
                colorCode = info.colorCode.ifBlank { ColorCodes.of(newColorName) },
                typeName = info.typeName,
                subtypeName = info.subtypeName
            )
            val existing = inventoryDao.ticketNumbersWithPrefix(prefix)
                .filter { it != item.ticketNo }
            TicketNumbers.build(prefix, TicketNumbers.nextSequence(existing, prefix))
        } else {
            item.ticketNo
        }

        // 单卷重量改小后剩余量不能超过整卷；状态跟随克数保持不变的人工终态除外
        val remaining = item.remainingGrams.coerceIn(0, info.unitWeightGrams)
        val status = statusFromWeight(item, remaining, info.unitWeightGrams)
        spoolRepository.syncMaterialStatus(item, status, spoolAssignment)

        inventoryDao.updateMaterial(
            id = item.id,
            ticketNo = ticketNo,
            brandName = info.brandName,
            typeName = info.typeName,
            subtypeName = info.subtypeName,
            colorName = newColorName,
            colorHex = newColorHex,
            colorHexes = newColorHexes,
            unitWeightGrams = info.unitWeightGrams,
            remainingGrams = remaining,
            unitPriceCents = info.unitPriceCents,
            inboundDate = inboundDate,
            note = info.note.trim(),
            status = status.storageValue,
            brandId = identity.brandId,
            typeId = identity.typeId,
            subtypeId = identity.subtypeId
        )
        val colorLabelIds = RollColorRows.labelIdsByLowerName(database.dictionaryDao().getColors())
        val newRollColors = RollColorRows.build(
            itemId = item.id,
            colorName = newColorName,
            colorHexes = newColorHexes,
            colorHex = newColorHex,
            labelIds = colorLabelIds
        )
        val rollColorDao = database.rollColorDao()
        rollColorDao.deleteForItem(item.id)
        if (newRollColors.isNotEmpty()) rollColorDao.insertAll(newRollColors)
        val adjustLogId = if (status != MaterialStatus.DISCARDED) {
            // The edit's ADJUST entry describes the material after the edit:
            // new brand / type / subtype names together with their fresh ids.
            val editedSnapshot = item.copy(
                brandName = info.brandName,
                typeName = info.typeName,
                subtypeName = info.subtypeName,
                colorName = newColorName,
                brandId = identity.brandId,
                typeId = identity.typeId,
                subtypeId = identity.subtypeId
            )
            logChange(editedSnapshot, ConsumptionKind.ADJUST, remaining, resolver = identityResolver)
        } else null
        // v16: the edit is always audited (EDIT_SPEC) with the final spec snapshot
        // and the real remaining delta (0 for a pure note / price / colour edit,
        // negative when a lower roll weight clamps the projection).
        val updated = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        appendEvent(
            item = updated,
            eventType = StockEventType.EDIT_SPEC,
            deltaGrams = updated.remainingGrams - item.remainingGrams,
            referenceLogId = adjustLogId,
            detail = "编辑规格"
        )
        ticketNo
    }

    suspend fun deleteGroup(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int,
        expectedRollCount: Int,
        expectedSpoolIds: Set<Long>,
        deleteSpools: Boolean
    ): Int = database.withTransaction {
        val ids = inventoryDao.groupIds(brandName, typeName, subtypeName, colorName, unitWeightGrams)
        require(ids.size == expectedRollCount) { "分组卷数已变化，请重新确认删除" }
        // Stable order (oldest roll first, id tie-breaker) for both the REMOVE logs
        // and the v16 DELETE events of this batch.
        val items = ids.mapNotNull { inventoryDao.find(it) }.sortedWith(compareBy({ it.createdAt }, { it.id }))
        spoolRepository.prepareMaterialDeletion(ids, expectedSpoolIds, deleteSpools)
        val removeLogIds = HashMap<String, Long>()
        items.forEach { item ->
            if (item.remainingGrams > 0 &&
                MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED
            ) {
                consumptionLogDao.logChange(
                    item, ConsumptionKind.REMOVE, remainingAfter = 0, resolver = identityResolver
                )?.let { removeLogIds[item.id] = it }
            }
        }
        if (items.isNotEmpty()) {
            database.rollColorDao().deleteForItems(ids)
        }
        val deleted = inventoryDao.deleteGroup(brandName, typeName, subtypeName, colorName, unitWeightGrams)
        // v16: one terminal DELETE per roll in the group, in the stable order above,
        // written as one batched insert.
        val eventAt = System.currentTimeMillis()
        val businessDate = BusinessDates.dayStringOf(eventAt)
        stockEvents.appendEvents(
            items.map { item ->
                stockEvents.event(
                    item = item.copy(remainingGrams = 0, status = STOCK_EVENT_STATUS_DELETED),
                    eventType = StockEventType.DELETE,
                    deltaGrams = -item.remainingGrams,
                    referenceLogId = removeLogIds[item.id],
                    detail = "整组删除",
                    occurredAt = eventAt,
                    businessDate = businessDate
                )
            }
        )
        deleted
    }

    /**
     * v16 single funnel for every `stock_event` row written by this repository.
     *
     * MUST only be called inside the `database.withTransaction` block that has
     * already written (or, for DELETE, removed) the inventory projection, with
     * [item] being the FINAL projection snapshot for that transaction:
     * - `remainingAfter` = `item.remainingGrams` (0 for a DELETE final snapshot),
     * - `statusAfter` = `item.status` (`DELETED` for a DELETE final snapshot),
     * - `deltaGrams` = real signed change `finalRemaining - previousRemaining`
     *   (callers compute it from the before-row and the re-read final row).
     *
     * The insert joins the existing Room transaction; any failure throws and
     * rolls the projection write back with it. No caller opens a second
     * transaction and no event is written before validation succeeds.
     */
    private suspend fun appendEvent(
        item: InventoryItemEntity,
        eventType: StockEventType,
        deltaGrams: Int,
        referenceLogId: Long? = null,
        detail: String = ""
    ): Long = stockEvents.appendEvent(
        item = item,
        eventType = eventType,
        deltaGrams = deltaGrams,
        remainingAfter = item.remainingGrams,
        statusAfter = item.status,
        referenceLogId = referenceLogId,
        detail = detail
    )

    /**
     * Terminal DELETE event for one roll that has just been removed inside the
     * current transaction. Uses the pre-delete row for its frozen audit snapshot
     * (ticket / spec / note ...) and a final snapshot of `remainingAfter = 0`,
     * `statusAfter = DELETED`; `deltaGrams = -remainingBefore` so the roll's
     * ledger sum closes at exactly zero for active, discarded and empty rolls.
     */
    private suspend fun appendDeletionEvent(
        item: InventoryItemEntity,
        referenceLogId: Long? = null,
        detail: String = ""
    ) {
        val deletedSnapshot = item.copy(remainingGrams = 0, status = STOCK_EVENT_STATUS_DELETED)
        appendEvent(
            item = deletedSnapshot,
            eventType = StockEventType.DELETE,
            deltaGrams = -item.remainingGrams,
            referenceLogId = referenceLogId,
            detail = detail
        )
    }

    /** 把一次库存变化写进流水；克数不变（例如只改备注 / 日期）时不产生流水。 */
    private suspend fun logChange(
        item: InventoryItemEntity,
        kind: ConsumptionKind,
        remainingAfter: Int,
        resolver: DictionaryIdentityResolver
    ): Long? = consumptionLogDao.logChange(item, kind, remainingAfter, resolver = resolver)

    private fun statusFromWeight(item: InventoryItemEntity, remaining: Int, weight: Int): MaterialStatus {
        val current = MaterialStatus.fromStorage(item.status)
        return when {
            current == MaterialStatus.DISCARDED || current == MaterialStatus.LOOSE -> current
            remaining <= 0 -> MaterialStatus.USED_UP
            remaining >= weight -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }
    }
}

internal suspend fun ConsumptionLogDao.logChange(
    item: InventoryItemEntity,
    kind: ConsumptionKind,
    remainingAfter: Int,
    deltaOverride: Int? = null,
    detail: String = "",
    resolver: DictionaryIdentityResolver
): Long? {
    val delta = deltaOverride ?: (remainingAfter - item.remainingGrams)
    if (delta == 0) return null
    val now = System.currentTimeMillis()
    // Ledger rows carry the dictionary ids in force at write time. Items that
    // already hold ids keep them; legacy / direct-SQL rows with null ids are
    // resolved from their snapshot names now (unknown names stay null).
    val identity = resolver.resolveForItem(item)
    return insert(
        ConsumptionLogEntity(
            itemId = item.id,
            occurredAt = now,
            businessDate = BusinessDates.dayStringOf(now),
            kind = kind.storageValue,
            gramsDelta = delta,
            remainingAfter = remainingAfter,
            unitWeightGrams = item.unitWeightGrams,
            unitPriceCents = item.unitPriceCents,
            brandName = item.brandName,
            typeName = item.typeName,
            subtypeName = item.subtypeName,
            colorName = item.colorName,
            detail = detail,
            brandId = identity.brandId,
            typeId = identity.typeId,
            subtypeId = identity.subtypeId
        )
    )
}
