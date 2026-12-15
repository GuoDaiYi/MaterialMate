package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.ConsumptionLogDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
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

class InventoryRepository(
    private val inventoryDao: InventoryDao,
    private val consumptionLogDao: ConsumptionLogDao,
    private val database: AppDatabase,
    private val spoolRepository: SpoolRepository
) {

    val items: Flow<List<InventoryItemEntity>> = inventoryDao.observeAll()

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
    ): Result<List<String>> = try {
        require(rollCount in 1..99) { "卷数需在 1–99 之间" }
        require(totalPriceCents in 0..(Int.MAX_VALUE.toLong() * rollCount)) { "价格超出范围" }
        require(spoolAssignments.size == rollCount) { "料盘配置与卷数不一致" }
        val existingSpools = spoolAssignments.filterIsInstance<SpoolAssignment.Existing>().map { it.spoolId }
        require(existingSpools.size == existingSpools.toSet().size) { "同一个料盘不能绑定多卷耗材" }

        val datePrefix = TicketNumbers.datePrefix(inboundDate)
        val ticketPrefix = TicketNumbers.prefix(
            datePrefix = datePrefix,
            brandCode = brandCode.ifBlank { BrandCodes.of(brandName) },
            colorCode = colorCode.ifBlank { ColorCodes.of(colorName) },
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
            val newItems = (1..rollCount).map { roll ->
                InventoryItemEntity(
                    id = UUID.randomUUID().toString(),
                    ticketNo = TicketNumbers.build(ticketPrefix, firstSequence + roll - 1),
                    brandName = brandName,
                    typeName = typeName,
                    subtypeName = subtypeName,
                    colorName = colorName,
                    colorHex = colorHex,
                    colorHexes = colorHexes,
                    unitWeightGrams = unitWeightGrams,
                    remainingGrams = unitWeightGrams,
                    unitPriceCents = (unitPrice + if (roll <= extraCents) 1 else 0).toInt(),
                    inboundDate = displayDate,
                    note = trimmedNote,
                    status = MaterialStatus.UNOPENED.storageValue,
                    createdAt = timestamp + roll,
                    spoolRegistered = true
                )
            }
            inventoryDao.insertAll(newItems)
            consumptionLogDao.insertPurchase(
                PurchaseRecordEntity(
                    id = newItems.first().id,
                    inboundDate = displayDate,
                    recordedAt = timestamp,
                    brandName = brandName,
                    typeName = typeName,
                    subtypeName = subtypeName,
                    colorName = colorName,
                    unitWeightGrams = unitWeightGrams,
                    rolls = rollCount,
                    amountCents = totalPriceCents
                )
            )
            newItems.zip(spoolAssignments).forEach { (item, assignment) ->
                spoolRepository.assignInbound(item, assignment)
            }
            newItems.map { it.ticketNo }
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
        logKind: ConsumptionKind = ConsumptionKind.ADJUST
    ): Long? = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        require(MaterialStatus.fromStorage(item.status) != MaterialStatus.LOOSE) { "请先恢复散盘" }
        val remaining = remainingGrams.coerceIn(0, item.unitWeightGrams)
        val status = statusFromWeight(item, remaining, item.unitWeightGrams)
        spoolRepository.syncMaterialStatus(item, status, spoolAssignment)
        inventoryDao.updateRoll(id, remaining, note.trim(), status.storageValue)
        logChange(item, logKind, remaining)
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
        val deleted = consumptionLogDao.deleteByIdForItem(logId, itemId)
        require(deleted > 0) { "这条消耗记录已变化，无法撤回" }
        val remaining = previousRemainingGrams.coerceIn(0, item.unitWeightGrams)
        val status = when {
            previousStatus == MaterialStatus.DISCARDED || previousStatus == MaterialStatus.LOOSE -> previousStatus
            remaining <= 0 -> MaterialStatus.USED_UP
            remaining >= item.unitWeightGrams -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }
        inventoryDao.restoreRoll(itemId, remaining, status.storageValue)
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
    suspend fun adjustConsume(logId: Long, newGrams: Int): ConsumeAdjustment = database.withTransaction {
        require(newGrams > 0) { "消耗量需大于 0" }
        val log = requireNotNull(consumptionLogDao.findById(logId)) { "这条消耗记录已不存在" }
        val kind = ConsumptionKind.fromStorage(log.kind)
        require(kind == ConsumptionKind.CONSUME && log.gramsDelta < 0) { "只能调整消耗记录" }
        val oldGrams = -log.gramsDelta
        val item = requireNotNull(inventoryDao.find(log.itemId)) { "该耗材已删除，无法调整消耗" }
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

    suspend fun updateStatus(
        id: String,
        status: MaterialStatus,
        reason: String,
        spoolAssignment: SpoolAssignment? = null
    ) = database.withTransaction {
        val item = requireNotNull(inventoryDao.find(id)) { "该耗材已不存在" }
        if (status == MaterialStatus.LOOSE) {
            spoolRepository.markLoose(item, reason)
            if (MaterialStatus.fromStorage(item.status) == MaterialStatus.DISCARDED) {
                consumptionLogDao.logChange(item, ConsumptionKind.RESTORE, item.remainingGrams, item.remainingGrams, reason.trim())
            }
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
            if (MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED &&
                item.remainingGrams > 0
            ) {
                consumptionLogDao.logChange(
                    item = item,
                    kind = ConsumptionKind.DISCARD,
                    remainingAfter = item.remainingGrams,
                    deltaOverride = -item.remainingGrams,
                    detail = reason.trim()
                )
            }
        } else if (MaterialStatus.fromStorage(item.status) == MaterialStatus.DISCARDED) {
            consumptionLogDao.logChange(item, ConsumptionKind.RESTORE, remaining, remaining, reason.trim())
        } else {
            logChange(item = item, kind = ConsumptionKind.ADJUST, remainingAfter = remaining)
        }
    }

    suspend fun delete(id: String, expectedSpoolIds: Set<Long>, deleteSpools: Boolean) = database.withTransaction {
        val item = inventoryDao.find(id)
        spoolRepository.prepareMaterialDeletion(listOf(id), expectedSpoolIds, deleteSpools)
        if (item != null && item.remainingGrams > 0 &&
            MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED
        ) {
            consumptionLogDao.logChange(item, ConsumptionKind.REMOVE, remainingAfter = 0)
        }
        inventoryDao.deleteById(id)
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
        val newDate = runCatching { LocalDate.parse(info.inboundDate.trim()) }
            .getOrElse { LocalDate.parse(item.inboundDate) }
        val inboundDate = newDate.toString()

        val identityChanged = info.brandName != item.brandName ||
            info.typeName != item.typeName ||
            info.subtypeName != item.subtypeName ||
            info.colorName != item.colorName ||
            inboundDate != item.inboundDate

        val ticketNo = if (identityChanged) {
            val prefix = TicketNumbers.prefix(
                datePrefix = TicketNumbers.datePrefix(newDate),
                brandCode = info.brandCode.ifBlank { BrandCodes.of(info.brandName) },
                colorCode = info.colorCode.ifBlank { ColorCodes.of(info.colorName) },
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
            colorName = info.colorName,
            colorHex = info.colorHex,
            colorHexes = info.colorHexes,
            unitWeightGrams = info.unitWeightGrams,
            remainingGrams = remaining,
            unitPriceCents = info.unitPriceCents,
            inboundDate = inboundDate,
            note = info.note.trim(),
            status = status.storageValue
        )
        if (status != MaterialStatus.DISCARDED) logChange(item, ConsumptionKind.ADJUST, remaining)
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
        val items = ids.mapNotNull { inventoryDao.find(it) }
        spoolRepository.prepareMaterialDeletion(ids, expectedSpoolIds, deleteSpools)
        items.forEach { item ->
            if (item.remainingGrams > 0 &&
                MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED
            ) {
                consumptionLogDao.logChange(item, ConsumptionKind.REMOVE, remainingAfter = 0)
            }
        }
        inventoryDao.deleteGroup(brandName, typeName, subtypeName, colorName, unitWeightGrams)
    }

    /** 把一次库存变化写进流水；克数不变（例如只改备注 / 日期）时不产生流水。 */
    private suspend fun logChange(
        item: InventoryItemEntity,
        kind: ConsumptionKind,
        remainingAfter: Int
    ): Long? = consumptionLogDao.logChange(item, kind, remainingAfter)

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
    detail: String = ""
): Long? {
    val delta = deltaOverride ?: (remainingAfter - item.remainingGrams)
    if (delta == 0) return null
    return insert(
        ConsumptionLogEntity(
            itemId = item.id,
            occurredAt = System.currentTimeMillis(),
            kind = kind.storageValue,
            gramsDelta = delta,
            remainingAfter = remainingAfter,
            unitWeightGrams = item.unitWeightGrams,
            unitPriceCents = item.unitPriceCents,
            brandName = item.brandName,
            typeName = item.typeName,
            subtypeName = item.subtypeName,
            colorName = item.colorName,
            detail = detail
        )
    )
}
