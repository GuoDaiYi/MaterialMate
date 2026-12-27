package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.data.local.entity.SpoolSequenceEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.STOCK_EVENT_STATUS_DELETED
import com.materialmate.app.domain.StockEventType

sealed interface SpoolAssignment {
    data object None : SpoolAssignment
    data class New(val typeId: Long, val detachable: Boolean) : SpoolAssignment
    data class Existing(val spoolId: Long) : SpoolAssignment
}

class SpoolRequiredException : IllegalStateException("请先绑定料盘，再将耗材标记为已使用")

class SpoolRepository(private val database: AppDatabase) {
    private val dao = database.spoolDao()
    private val inventory = database.inventoryDao()
    /** Schema v15: ledger rows written by spool operations carry dictionary ids too. */
    private val identityResolver = DictionaryIdentityResolver(database.dictionaryDao())
    /** Schema v16: shared append-only stock ledger recorder (same transaction as the projection write). */
    private val stockEvents = StockEventRecorder(database)
    val spools = dao.observeSpools()
    val types = dao.observeTypes()

    suspend fun countByType(id: Long): Int = dao.countByType(id)

    suspend fun getTypes(): List<SpoolTypeEntity> = dao.getTypes()

    suspend fun findSpoolByNumber(number: String): com.materialmate.app.data.local.entity.SpoolRecord? {
        val spool = dao.findByNumber(number.trim()) ?: return null
        return inventory.findSpoolRecord(spool.id)
    }

    suspend fun saveType(id: Long?, rawName: String, rawCode: String, detachable: Boolean) =
        database.withTransaction {
            val name = rawName.trim()
            val code = rawCode.trim().uppercase()
            require(name.length in 1..30) { "料盘种类名称需为 1–30 个字符" }
            require(Regex("[A-Z]{1,3}").matches(code)) { "种类代号需为 1–3 个英文字母" }
            val key = id ?: 0
            require(!dao.typeNameExists(name, key)) { "料盘种类「$name」已存在" }
            require(!dao.typeCodeExists(code, key)) { "种类代号「$code」已被使用" }
            val type = SpoolTypeEntity(key, name, code, detachable)
            if (id == null) dao.insertType(type)
            else check(dao.updateType(type) > 0) { "该料盘种类已不存在" }
        }

    suspend fun deleteType(id: Long) = database.withTransaction {
        require(dao.countByType(id) == 0) { "该种类仍有料盘，无法删除" }
        dao.deleteType(id)
    }

    suspend fun addSpool(typeId: Long, detachable: Boolean): String = database.withTransaction {
        createSpool(SpoolAssignment.New(typeId, detachable), itemId = null)
    }

    /** 批量登记 1–20 个同种类同属性的空料盘，编号按序递增并在同一事务内写入。 */
    suspend fun addSpools(typeId: Long, detachable: Boolean, count: Int): List<String> = database.withTransaction {
        require(count in 1..20) { "单次登记数量需在 1–20 之间" }
        List(count) { createSpool(SpoolAssignment.New(typeId, detachable), itemId = null) }
    }

    /** 允许修正空闲料盘的可拆/不可拆属性，避免手滑选错只能删除重登。 */
    suspend fun updateDetachable(spoolId: Long, detachable: Boolean) = database.withTransaction {
        val spool = requireSpool(spoolId)
        require(spool.itemId == null && !spool.exhausted) { "仅空闲料盘可修改可拆属性" }
        if (spool.detachable != detachable) {
            dao.updateSpool(spool.copy(detachable = detachable))
        }
    }

    // 由耗材入库事务调用；任一盘失效时，整批耗材、料盘及流水号一并回滚。
    internal suspend fun assignInbound(item: InventoryItemEntity, assignment: SpoolAssignment) {
        when (assignment) {
            SpoolAssignment.None -> Unit
            is SpoolAssignment.New -> createSpool(assignment, item.id)
            is SpoolAssignment.Existing -> attachAvailable(assignment.spoolId, item.id)
        }
    }

    suspend fun bind(itemId: String, spoolId: Long): Unit = database.withTransaction {
        val item = requireBindableItem(itemId)
        attachAvailable(spoolId, itemId)
        inventory.markSpoolRegistered(item.id)
        // v16: binding changes the inventory row (spoolRegistered / version) with a
        // zero gram delta; it is audited as SPOOL_BIND. The item status/remaining are
        // unchanged by bind, the final row is re-read for the snapshot.
        val updated = requireNotNull(inventory.find(itemId)) { "该耗材已不存在" }
        stockEvents.appendEvent(
            item = updated,
            eventType = StockEventType.SPOOL_BIND,
            deltaGrams = updated.remainingGrams - item.remainingGrams,
            detail = "绑定料盘 ${dao.findSpool(spoolId)?.number.orEmpty()}"
        )
    }

    // 登记一个新盘并直接绑定到耗材；盘号生成、绑定和标记放在同一事务内
    suspend fun createAndBind(itemId: String, typeId: Long, detachable: Boolean): String =
        database.withTransaction {
            val item = requireBindableItem(itemId)
            val number = createSpool(SpoolAssignment.New(typeId, detachable), item.id)
            inventory.markSpoolRegistered(item.id)
            val updated = requireNotNull(inventory.find(itemId)) { "该耗材已不存在" }
            stockEvents.appendEvent(
                item = updated,
                eventType = StockEventType.SPOOL_BIND,
                deltaGrams = updated.remainingGrams - item.remainingGrams,
                detail = "绑定料盘 $number"
            )
            number
        }

    suspend fun release(spoolId: Long, expectedItemId: String?, target: MaterialStatus, reason: String): Unit =
        database.withTransaction {
            val spool = requireSpool(spoolId)
            require(spool.itemId == expectedItemId) { "绑定已变化，请重新确认退绑" }
            val item = requireNotNull(spool.itemId?.let { inventory.find(it) }) { "该料盘当前未绑定耗材" }
            val status = MaterialStatus.fromStorage(item.status)
            require(spool.detachable || status == MaterialStatus.IN_USE) {
                "不可拆料盘用尽后需手动启用"
            }
            require(target == MaterialStatus.DISCARDED || (
                target == MaterialStatus.LOOSE && status in setOf(MaterialStatus.USED_UP, MaterialStatus.IN_USE)
            )) {
                "请选择有效的退绑后耗材状态"
            }
            if (status == MaterialStatus.IN_USE || status == MaterialStatus.UNOPENED) validateReason(reason)
            val discardReason = if (target == MaterialStatus.DISCARDED) {
                item.discardReason.ifBlank { reason.trim().ifBlank { "耗材用尽后退绑料盘" } }
            } else {
                ""
            }
            inventory.updateStatus(item.id, target.storageValue, discardReason, item.remainingGrams)
            var referenceLogId: Long? = null
            if (target == MaterialStatus.DISCARDED && status != MaterialStatus.DISCARDED) {
                referenceLogId = database.consumptionLogDao().logChange(
                    item, ConsumptionKind.DISCARD, item.remainingGrams, -item.remainingGrams, discardReason,
                    resolver = identityResolver
                )
            }
            detach(spool)
            // v16: releasing a spool is a user-initiated inventory write. LOOSE keeps
            // the grams (delta 0) and is audited as SPOOL_UNBIND; DISCARDED keeps the
            // projection grams too, so its DISCARD event carries the real delta 0 and
            // statusAfter=DISCARDED (consumption_log keeps its virtual -remaining entry).
            val updated = requireNotNull(inventory.find(item.id)) { "该耗材已不存在" }
            stockEvents.appendEvent(
                item = updated,
                eventType = if (target == MaterialStatus.DISCARDED) StockEventType.DISCARD else StockEventType.SPOOL_UNBIND,
                deltaGrams = updated.remainingGrams - item.remainingGrams,
                referenceLogId = referenceLogId,
                detail = "退绑料盘 ${spool.number} → ${target.storageValue}" +
                    if (reason.isNotBlank()) "：${reason.trim()}" else ""
            )
        }

    suspend fun reactivate(spoolId: Long, expectedItemId: String?, reason: String) = database.withTransaction {
        val spool = requireSpool(spoolId)
        require(spool.itemId == expectedItemId) { "绑定已变化，请重新确认启用" }
        require(spool.exhausted && !spool.detachable) { "只有已用尽的不可拆料盘可以启用" }
        validateReason(reason)
        val item = spool.itemId?.let { inventory.find(it) }
        if (item != null && MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED) {
            require(item.remainingGrams == 0) { "原耗材尚未用尽" }
            inventory.updateStatus(item.id, MaterialStatus.LOOSE.storageValue, "", 0)
        }
        detach(spool)
        // v16: reactivation flips the roll to LOOSE (still 0 g) and is audited as a
        // zero-delta SPOOL_UNBIND; only when the inventory row was actually written.
        if (item != null && MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED) {
            val updated = requireNotNull(inventory.find(item.id)) { "该耗材已不存在" }
            stockEvents.appendEvent(
                item = updated,
                eventType = StockEventType.SPOOL_UNBIND,
                deltaGrams = updated.remainingGrams - item.remainingGrams,
                detail = "启用已用尽料盘 ${spool.number}，耗材转为散盘"
            )
        }
    }

    internal suspend fun markLoose(item: InventoryItemEntity, reason: String) {
        val spool = dao.findByItem(item.id)
        if (spool != null) {
            if (MaterialStatus.fromStorage(item.status) == MaterialStatus.IN_USE) validateReason(reason)
            detach(spool)
        }
        inventory.updateStatus(item.id, MaterialStatus.LOOSE.storageValue, "", item.remainingGrams)
        inventory.markSpoolRegistered(item.id)
    }

    suspend fun deleteSpool(spoolId: Long, expectedItemId: String?, deleteMaterial: Boolean): Unit =
        database.withTransaction {
            val spool = requireSpool(spoolId)
            require(spool.itemId == expectedItemId) { "绑定已变化，请重新确认删除" }
            dao.deleteSpool(spoolId)
            spool.itemId?.let { id ->
                if (deleteMaterial) {
                    val item = inventory.find(id)
                    var removeLogId: Long? = null
                    if (item != null && MaterialStatus.fromStorage(item.status) != MaterialStatus.DISCARDED) {
                        removeLogId = database.consumptionLogDao().logChange(
                            item, ConsumptionKind.REMOVE, remainingAfter = 0, resolver = identityResolver
                        )
                    }
                    inventory.deleteById(id)
                    // v16: deleting the material together with its spool is terminal:
                    // DELETE -remainingBefore closes the roll's ledger at 0.
                    if (item != null) {
                        val deletedSnapshot = item.copy(remainingGrams = 0, status = STOCK_EVENT_STATUS_DELETED)
                        stockEvents.appendEvent(
                            item = deletedSnapshot,
                            eventType = StockEventType.DELETE,
                            deltaGrams = -item.remainingGrams,
                            referenceLogId = removeLogId,
                            detail = "删除料盘 ${spool.number} 并删除耗材"
                        )
                    }
                } else {
                    inventory.markSpoolRegistered(id)
                    // v16: the roll survives; only its spool binding / version changed.
                    val item = inventory.find(id)
                    if (item != null) {
                        stockEvents.appendEvent(
                            item = item,
                            eventType = StockEventType.SPOOL_UNBIND,
                            deltaGrams = 0,
                            detail = "删除料盘 ${spool.number}，耗材保留"
                        )
                    }
                }
            }
        }

    internal suspend fun prepareMaterialDeletion(
        itemIds: List<String>,
        expectedSpoolIds: Set<Long>,
        deleteSpools: Boolean
    ) {
        val batches = itemIds.chunked(900)
        require(batches.flatMap { dao.boundSpoolIds(it) }.toSet() == expectedSpoolIds) {
            "料盘绑定已变化，请重新确认删除"
        }
        batches.forEach { ids ->
            if (deleteSpools) dao.deleteForItems(ids) else dao.releaseForDeletedItems(ids)
        }
    }

    internal suspend fun syncMaterialStatus(
        item: InventoryItemEntity,
        status: MaterialStatus,
        assignment: SpoolAssignment? = null
    ) {
        when (status) {
            MaterialStatus.USED_UP, MaterialStatus.DISCARDED -> dao.exhaustFixedSpool(item.id)
            MaterialStatus.UNOPENED, MaterialStatus.IN_USE -> {
                val spool = dao.findByItem(item.id)
                require(spool?.exhausted != true) { "请先在料盘库存手动启用已用尽的料盘" }
                val startsUse = status == MaterialStatus.IN_USE &&
                    MaterialStatus.fromStorage(item.status) in setOf(MaterialStatus.UNOPENED, MaterialStatus.LOOSE)
                if (startsUse && spool == null) {
                    if (assignment == null || assignment == SpoolAssignment.None) throw SpoolRequiredException()
                    assignInbound(item, assignment)
                    inventory.markSpoolRegistered(item.id)
                }
            }
            MaterialStatus.LOOSE -> Unit
        }
    }

    private suspend fun requireSpool(id: Long) =
        requireNotNull(dao.findSpool(id)) { "该料盘已不存在" }

    private suspend fun requireBindableItem(itemId: String): InventoryItemEntity {
        val item = requireNotNull(inventory.find(itemId)) { "该耗材已不存在" }
        require(
            item.remainingGrams > 0 &&
                MaterialStatus.fromStorage(item.status) in listOf(MaterialStatus.UNOPENED, MaterialStatus.IN_USE)
        ) { "只有尚有余量的耗材可以绑定料盘" }
        require(dao.findByItem(itemId) == null) { "该耗材已有料盘" }
        return item
    }

    private suspend fun createSpool(assignment: SpoolAssignment.New, itemId: String?): String {
        val type = requireNotNull(dao.findType(assignment.typeId)) { "选中的料盘种类已不存在" }
        val sequence = (dao.lastNumber(type.code) ?: 0) + 1
        val number = "${type.code}-${sequence.toString().padStart(3, '0')}"
        dao.insertSpool(SpoolEntity(number = number, typeId = type.id, detachable = assignment.detachable, itemId = itemId))
        dao.saveSequence(SpoolSequenceEntity(type.code, sequence))
        return number
    }

    private suspend fun attachAvailable(spoolId: Long, itemId: String) {
        val spool = requireSpool(spoolId)
        require(spool.itemId == null && !spool.exhausted) { "料盘 ${spool.number} 已不可用，请重新选择" }
        dao.updateSpool(spool.copy(itemId = itemId))
    }

    private fun validateReason(rawReason: String): String = rawReason.trim().also { reason ->
        require(reason.length in 1..100) { "请填写原因（1–100 字）" }
    }

    private suspend fun detach(spool: SpoolEntity) {
        dao.updateSpool(spool.copy(itemId = null, exhausted = false))
    }
}
