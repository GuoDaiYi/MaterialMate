package com.materialmate.app.ui.consume

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.ConsumptionRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.SpoolRequiredException
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.consumeAdjustmentBounds
import com.materialmate.app.ui.inventory.SpoolBindingPrompt
import com.materialmate.app.ui.inventory.shortRollNumber
import com.materialmate.app.ui.inventory.typeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 消耗页主页固定展示最近 N 条消耗，「更多」查看全部。 */
const val RECENT_CONSUME_LIMIT = 3

/** 可登记消耗的一卷耗材（只取仍有剩余且未拆封 / 已使用的单卷）。 */
data class ConsumableRoll(
    val item: InventoryItemEntity,
    val spool: SpoolRecord?,
    val shortNumber: String
) {
    val remainingGrams: Int get() = item.remainingGrams
    val status: MaterialStatus = MaterialStatus.fromStorage(item.status)
    val colorSpec: ColorSpec = ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
}

/**
 * 消耗历史里的一条 CONSUME 流水及其当前可调整性。
 * 文案字段取流水快照（字典改名 / 耗材删除后历史仍可读），色点与短卷号取当前库存（存在时）。
 */
data class ConsumptionRecord(
    val log: ConsumptionLogEntity,
    val item: InventoryItemEntity?,
    val spoolNumber: String?,
    val shortNumber: String?,
    val hexes: List<String>,
    val grams: Int,
    val editable: Boolean,
    val uneditableReason: String?
) {
    val id: Long get() = log.id
    val occurredAt: Long get() = log.occurredAt
    val brandName: String get() = log.brandName
    val typeName: String get() = log.typeName
    val subtypeName: String get() = log.subtypeName
    val colorName: String get() = log.colorName
    val remainingAfter: Int get() = log.remainingAfter
}

/** 一次消耗成功后的回执，用于展示明确提示并提供撤回。 */
data class ConsumeResult(
    val itemId: String,
    val ticketNo: String,
    val shortNumber: String,
    val material: String,
    val grams: Int,
    val previousRemaining: Int,
    val remainingAfter: Int,
    val previousStatus: MaterialStatus,
    val logId: Long?
)

/** 调整一条已登记消耗数量的编辑状态（带上下界与实时校验）。 */
data class AdjustConsumeUiState(
    val logId: Long,
    val itemId: String,
    val brandName: String,
    val typeName: String,
    val colorName: String,
    val hexes: List<String>,
    val shortNumber: String?,
    val spoolNumber: String?,
    val oldGrams: Int,
    val currentRemaining: Int,
    val unitWeightGrams: Int,
    val minGrams: Int,
    val maxGrams: Int,
    val input: String,
    val saving: Boolean = false
) {
    val requestedGrams: Int? get() = input.toIntOrNull()

    val newGrams: Int? get() = requestedGrams?.takeIf { it in minGrams..maxGrams }

    val inputError: String?
        get() {
            if (input.isBlank()) return null
            val requested = requestedGrams ?: return "请输入整数克数"
            if (requested <= 0) return "消耗量需大于 0"
            if (requested < minGrams) return "最少可调整为 $minGrams g"
            if (requested > maxGrams) return "最多可调整为 $maxGrams g"
            return null
        }

    /** 调整后该卷的剩余克数（不是流水当时的剩余）。 */
    val remainingAfter: Int?
        get() = newGrams?.let { (currentRemaining + oldGrams - it).coerceAtLeast(0) }

    val unchanged: Boolean get() = newGrams == oldGrams

    val canConfirm: Boolean get() = newGrams != null && !unchanged && !saving
}

data class ConsumeUiState(
    val recent: List<ConsumptionRecord> = emptyList(),
    val allConsumptions: List<ConsumptionRecord> = emptyList(),
    val addSheetOpen: Boolean = false,
    val allSheetOpen: Boolean = false,
    val pick: QuickPick = QuickPick(),
    val colorOptions: List<QuickOption> = emptyList(),
    val brandOptions: List<QuickOption> = emptyList(),
    val typeOptions: List<QuickOption> = emptyList(),
    val candidates: List<ConsumableRoll> = emptyList(),
    val addSelected: ConsumableRoll? = null,
    /** 快速选择恰好命中 1 卷、等待短暂停留后自动进入数量步骤的候选（v4.4）。 */
    val autoMatched: ConsumableRoll? = null,
    val addInput: String = "",
    val addSaving: Boolean = false,
    val adjust: AdjustConsumeUiState? = null,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
    val availableRollCount: Int = 0,
    val result: ConsumeResult? = null,
    val message: String? = null
) {
    val consumeTotal: Int get() = allConsumptions.size

    val requestedGrams: Int? get() = addInput.toIntOrNull()

    val consumeGrams: Int?
        get() {
            val remaining = addSelected?.remainingGrams ?: return null
            return requestedGrams?.takeIf { it in 1..remaining }
        }

    val inputError: String?
        get() {
            if (addInput.isBlank()) return null
            val requested = requestedGrams ?: return "请输入整数克数"
            if (requested <= 0) return "消耗量需大于 0"
            val remaining = addSelected?.remainingGrams ?: return null
            return if (requested > remaining) "最多 $remaining g" else null
        }

    val remainingAfter: Int?
        get() {
            val selected = addSelected ?: return null
            val used = consumeGrams ?: return selected.remainingGrams
            return (selected.remainingGrams - used).coerceAtLeast(0)
        }

    val statusAfter: MaterialStatus?
        get() {
            val selected = addSelected ?: return null
            val after = remainingAfter ?: return selected.status
            return when {
                after <= 0 -> MaterialStatus.USED_UP
                selected.status == MaterialStatus.UNOPENED &&
                    after < selected.item.unitWeightGrams -> MaterialStatus.IN_USE
                else -> selected.status
            }
        }

    val canConfirm: Boolean
        get() = addSelected != null && consumeGrams != null && !addSaving
}

private data class ConsumeBase(
    val rolls: List<ConsumableRoll> = emptyList(),
    val rollsById: Map<String, ConsumableRoll> = emptyMap(),
    val consumptions: List<ConsumptionRecord> = emptyList(),
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList()
)

private data class ConsumeDraft(
    val addSheetOpen: Boolean = false,
    val allSheetOpen: Boolean = false,
    val pick: QuickPick = QuickPick(),
    val addRollId: String? = null,
    val addInput: String = "",
    /** 唯一命中后先在候选区停留一拍（动画），再由 [acceptAutoMatch] 进入数量步骤。 */
    val autoAdvance: Boolean = false,
    val adjustLogId: Long? = null,
    val adjustInput: String = ""
)

private data class ConsumeRuntime(
    val addSaving: Boolean = false,
    val adjustSaving: Boolean = false,
    val result: ConsumeResult? = null,
    val resultSaving: Boolean = false,
    val message: String? = null
)

private data class ConsumeAttempt(
    val roll: ConsumableRoll,
    val amount: Int
)

class ConsumeViewModel(
    private val inventoryRepository: InventoryRepository,
    private val consumptionRepository: ConsumptionRepository,
    private val spoolRepository: SpoolRepository
) : ViewModel() {

    private val draft = MutableStateFlow(ConsumeDraft())
    private val runtime = MutableStateFlow(ConsumeRuntime())
    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt = _bindingPrompt.asStateFlow()
    private var pendingAttempt: ConsumeAttempt? = null

    private val inventory = inventoryRepository.items.catch { error ->
        postMessage("读取库存失败：${error.message ?: "数据库异常"}")
        emit(emptyList())
    }
    private val spools = spoolRepository.spools.catch { error ->
        postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
        emit(emptyList())
    }
    private val spoolTypes = spoolRepository.types.catch { error ->
        postMessage("读取料盘种类失败：${error.message ?: "数据库异常"}")
        emit(emptyList())
    }
    private val logs = consumptionRepository.logs.catch { error ->
        postMessage("读取消耗记录失败：${error.message ?: "数据库异常"}")
        emit(emptyList())
    }

    // 聚合只在库存 / 料盘 / 流水变化时重算；输入、选择条件与弹窗开关走轻量状态。
    private val base: StateFlow<ConsumeBase> = combine(
        inventory,
        spools,
        logs,
        spoolTypes
    ) { items, records, logRows, types ->
        buildBase(items, records, logRows, types)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = ConsumeBase()
        )

    val state: StateFlow<ConsumeUiState> = combine(base, draft, runtime) { currentBase, currentDraft, currentRuntime ->
        buildState(currentBase, currentDraft, currentRuntime)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Lazily,
        initialValue = ConsumeUiState()
    )

    // ---------- 添加消耗：颜色 / 品牌 / 种类快速选择 ----------

    fun openAdd() {
        draft.update {
            it.copy(
                addSheetOpen = true,
                pick = QuickPick(),
                addRollId = null,
                addInput = "",
                autoAdvance = false
            )
        }
    }

    fun closeAdd() {
        if (runtime.value.addSaving) return
        draft.update {
            it.copy(
                addSheetOpen = false,
                pick = QuickPick(),
                addRollId = null,
                addInput = "",
                autoAdvance = false
            )
        }
    }

    fun toggleColor(value: String) = applyPick { pick ->
        pick.copy(color = if (pick.color == value) null else value)
    }

    fun toggleBrand(value: String) = applyPick { pick ->
        pick.copy(brand = if (pick.brand == value) null else value)
    }

    fun toggleType(value: String) = applyPick { pick ->
        pick.copy(typeName = if (pick.typeName == value) null else value)
    }

    fun clearPick() {
        draft.update {
            it.copy(pick = QuickPick(), addRollId = null, addInput = "", autoAdvance = false)
        }
    }

    private fun applyPick(transform: (QuickPick) -> QuickPick) {
        val newPick = transform(draft.value.pick)
        val auto = newPick.singleMatch(base.value.rolls)
        draft.update {
            it.copy(
                pick = newPick,
                // 唯一命中不再瞬间切页：先清空已选卷，由 autoAdvance 触发候选区停留与入场动画
                addRollId = null,
                addInput = "",
                autoAdvance = auto != null
            )
        }
    }

    /** 唯一命中后在候选区停留结束，正式进入数量步骤（默认 min(50, 剩余)）。 */
    fun acceptAutoMatch() {
        val current = draft.value
        if (!current.autoAdvance) return
        val auto = current.pick.singleMatch(base.value.rolls) ?: return
        draft.update {
            if (!it.autoAdvance || it.pick != current.pick) return@update it
            it.copy(
                addRollId = auto.item.id,
                addInput = minOf(50, auto.remainingGrams).toString(),
                autoAdvance = false
            )
        }
    }

    /** 条件命中多卷时，用户从匹配候选里点选具体一卷。 */
    fun selectCandidate(roll: ConsumableRoll) {
        val current = base.value.rollsById[roll.item.id] ?: return
        draft.update {
            it.copy(
                addRollId = current.item.id,
                addInput = minOf(50, current.remainingGrams).toString(),
                autoAdvance = false
            )
        }
    }

    /** 从数量步骤回到快速选择（保留已选条件与匹配结果）。 */
    fun clearPickedRoll() {
        draft.update { it.copy(addRollId = null, addInput = "", autoAdvance = false) }
    }

    fun onAddInputChange(value: String) {
        val digits = sanitizeConsumeInput(value)
        draft.update { if (it.addInput == digits) it else it.copy(addInput = digits) }
    }

    fun setAddQuickAmount(grams: Int) {
        val text = grams.coerceAtLeast(0).toString()
        draft.update { if (it.addInput == text) it else it.copy(addInput = text) }
    }

    fun confirm() {
        val currentDraft = draft.value
        val current = currentDraft.addRollId?.let(base.value.rollsById::get) ?: return
        val amount = currentDraft.addInput.toIntOrNull()
            ?.takeIf { it in 1..current.remainingGrams }
            ?: return
        if (runtime.value.addSaving) return
        val attempt = ConsumeAttempt(current, amount)
        val remainingAfter = current.remainingGrams - amount
        // 消耗不改写单卷备注；库存页的编辑信息仍然负责备注维护
        val currentNote = current.item.note
        runtime.update { it.copy(addSaving = true) }
        viewModelScope.launch {
            try {
                try {
                    val logId = inventoryRepository.updateRoll(
                        id = current.item.id,
                        remainingGrams = remainingAfter,
                        note = currentNote,
                        logKind = ConsumptionKind.CONSUME
                    )
                    finishConsume(attempt, logId)
                } catch (_: SpoolRequiredException) {
                    pendingAttempt = attempt
                    _bindingPrompt.value = SpoolBindingPrompt(current.item.ticketNo)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("消耗失败：${error.message ?: "请重试"}")
            } finally {
                runtime.update { it.copy(addSaving = false) }
            }
        }
    }

    fun dismissBindingPrompt() {
        if (_bindingPrompt.value?.saving == true) return
        pendingAttempt = null
        _bindingPrompt.value = null
    }

    fun confirmBindingPrompt(assignment: SpoolAssignment) {
        val prompt = _bindingPrompt.value ?: return
        val attempt = pendingAttempt ?: return
        if (prompt.saving) return
        _bindingPrompt.value = prompt.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val logId = inventoryRepository.updateRoll(
                    id = attempt.roll.item.id,
                    remainingGrams = attempt.roll.remainingGrams - attempt.amount,
                    note = attempt.roll.item.note,
                    spoolAssignment = assignment,
                    logKind = ConsumptionKind.CONSUME
                )
                pendingAttempt = null
                _bindingPrompt.value = null
                finishConsume(attempt, logId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _bindingPrompt.value = prompt.copy(error = error.message ?: "绑定失败，请重试")
            }
        }
    }

    // ---------- 最近消耗与全部消耗 ----------

    fun openAll() {
        draft.update { it.copy(allSheetOpen = true) }
    }

    fun closeAll() {
        draft.update { it.copy(allSheetOpen = false) }
    }

    // ---------- 调整最近消耗的数量 ----------

    fun openAdjust(logId: Long) {
        val record = base.value.consumptions.firstOrNull { it.log.id == logId } ?: return
        if (!record.editable) {
            postMessage("该消耗记录不可调整：${record.uneditableReason ?: "耗材不可用"}")
            return
        }
        draft.update { it.copy(adjustLogId = logId, adjustInput = record.grams.toString()) }
    }

    fun closeAdjust() {
        if (runtime.value.adjustSaving) return
        draft.update { it.copy(adjustLogId = null, adjustInput = "") }
    }

    fun onAdjustInputChange(value: String) {
        val digits = sanitizeConsumeInput(value)
        draft.update { if (it.adjustInput == digits) it else it.copy(adjustInput = digits) }
    }

    fun setAdjustQuickAmount(grams: Int) {
        val text = grams.coerceAtLeast(0).toString()
        draft.update { if (it.adjustInput == text) it else it.copy(adjustInput = text) }
    }

    fun confirmAdjust() {
        val currentDraft = draft.value
        val logId = currentDraft.adjustLogId ?: return
        val record = base.value.consumptions.firstOrNull { it.log.id == logId } ?: return
        val item = record.item ?: return
        if (!record.editable || runtime.value.adjustSaving) return
        val bounds = consumeAdjustmentBounds(record.grams, item.remainingGrams, item.unitWeightGrams)
        val newGrams = currentDraft.adjustInput.toIntOrNull()?.takeIf { it in bounds.minGrams..bounds.maxGrams } ?: return
        if (newGrams == record.grams) return
        runtime.update { it.copy(adjustSaving = true) }
        viewModelScope.launch {
            try {
                val result = inventoryRepository.adjustConsume(logId = logId, newGrams = newGrams)
                draft.update { it.copy(adjustLogId = null, adjustInput = "") }
                postMessage(
                    "已将消耗量由 ${result.previousGrams} g 调整为 ${result.newGrams} g" +
                        " · 剩余 ${result.currentRemainingAfter} g"
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("调整失败：${error.message ?: "请重试"}")
            } finally {
                runtime.update { it.copy(adjustSaving = false) }
            }
        }
    }

    // ---------- 撤回与提示 ----------

    /** 撤回刚刚的消耗：删除对应流水、恢复克数和状态。 */
    fun undoLastConsume() {
        val current = runtime.value.result ?: return
        val logId = current.logId ?: return
        if (runtime.value.resultSaving) return
        runtime.update { it.copy(resultSaving = true) }
        viewModelScope.launch {
            try {
                inventoryRepository.undoConsume(
                    itemId = current.itemId,
                    logId = logId,
                    previousRemainingGrams = current.previousRemaining,
                    previousStatus = current.previousStatus
                )
                runtime.update { it.copy(result = null) }
                postMessage("已撤回本次消耗")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("撤回失败：${error.message ?: "请重试"}")
            } finally {
                runtime.update { it.copy(resultSaving = false) }
            }
        }
    }

    fun dismissResult() {
        runtime.update { it.copy(result = null) }
    }

    fun consumeMessage() {
        runtime.update { if (it.message == null) it else it.copy(message = null) }
    }

    private fun finishConsume(attempt: ConsumeAttempt, logId: Long?) {
        val result = ConsumeResult(
            itemId = attempt.roll.item.id,
            ticketNo = attempt.roll.item.ticketNo,
            shortNumber = attempt.roll.shortNumber,
            material = "${attempt.roll.item.brandName} · ${attempt.roll.item.typeLabel} · " +
                attempt.roll.item.colorName,
            grams = attempt.amount,
            previousRemaining = attempt.roll.remainingGrams,
            remainingAfter = (attempt.roll.remainingGrams - attempt.amount).coerceAtLeast(0),
            previousStatus = attempt.roll.status,
            logId = logId
        )
        // 成功提示由页面底部 Snackbar 承担；关闭登记抽屉并清空本次草稿
        runtime.update { it.copy(result = result) }
        draft.update {
            it.copy(
                addSheetOpen = false,
                pick = QuickPick(),
                addRollId = null,
                addInput = "",
                autoAdvance = false
            )
        }
    }

    private fun postMessage(text: String) {
        runtime.update { it.copy(message = text) }
    }

    private fun buildState(
        base: ConsumeBase,
        draft: ConsumeDraft,
        runtime: ConsumeRuntime
    ): ConsumeUiState {
        val pick = draft.pick
        val adjustRecord = draft.adjustLogId?.let { id -> base.consumptions.firstOrNull { it.log.id == id } }
        val adjust = adjustRecord?.let { record ->
            val item = record.item
            if (item != null && record.editable) {
                val bounds = consumeAdjustmentBounds(record.grams, item.remainingGrams, item.unitWeightGrams)
                AdjustConsumeUiState(
                    logId = record.id,
                    itemId = item.id,
                    brandName = record.brandName,
                    typeName = record.typeName,
                    colorName = record.colorName,
                    hexes = record.hexes,
                    shortNumber = record.shortNumber,
                    spoolNumber = record.spoolNumber,
                    oldGrams = record.grams,
                    currentRemaining = item.remainingGrams,
                    unitWeightGrams = item.unitWeightGrams,
                    minGrams = bounds.minGrams,
                    maxGrams = bounds.maxGrams,
                    input = draft.adjustInput,
                    saving = runtime.adjustSaving
                )
            } else {
                null
            }
        }
        // 快速选项与候选只在「快速选择」步骤展示：数量步骤里键入克数、关闭抽屉后都不再重复分组排序。
        val onPickStep = draft.addSheetOpen && draft.addRollId == null
        return ConsumeUiState(
            recent = base.consumptions.take(RECENT_CONSUME_LIMIT),
            allConsumptions = base.consumptions,
            addSheetOpen = draft.addSheetOpen,
            allSheetOpen = draft.allSheetOpen,
            pick = pick,
            colorOptions = if (onPickStep) quickOptions(base.rolls, QuickDimension.COLOR, pick) else emptyList(),
            brandOptions = if (onPickStep) quickOptions(base.rolls, QuickDimension.BRAND, pick) else emptyList(),
            typeOptions = if (onPickStep) quickOptions(base.rolls, QuickDimension.TYPE, pick) else emptyList(),
            candidates = if (onPickStep && pick.isActive) base.rolls.filter(pick::matches) else emptyList(),
            addSelected = draft.addRollId?.let(base.rollsById::get),
            autoMatched = if (onPickStep && draft.autoAdvance) pick.singleMatch(base.rolls) else null,
            addInput = draft.addInput,
            addSaving = runtime.addSaving,
            adjust = adjust,
            spoolTypes = base.spoolTypes,
            availableSpools = base.availableSpools,
            availableRollCount = base.rolls.size,
            result = runtime.result,
            message = runtime.message
        )
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ConsumeViewModel(
                    inventoryRepository = container.inventoryRepository,
                    consumptionRepository = container.consumptionRepository,
                    spoolRepository = container.spoolRepository
                )
            }
        }
    }
}

private fun buildBase(
    items: List<InventoryItemEntity>,
    records: List<SpoolRecord>,
    logs: List<ConsumptionLogEntity>,
    types: List<SpoolTypeEntity>
): ConsumeBase {
    val spoolByItem = HashMap<String, SpoolRecord>(records.size)
    records.forEach { record ->
        record.spool.itemId?.let { spoolByItem[it] = record }
    }
    val itemById = items.associateBy { it.id }
    val rolls = ArrayList<ConsumableRoll>()
    items.forEach { item ->
        val status = MaterialStatus.fromStorage(item.status)
        val consumable = when (status) {
            MaterialStatus.UNOPENED, MaterialStatus.IN_USE -> true
            MaterialStatus.USED_UP, MaterialStatus.DISCARDED, MaterialStatus.LOOSE -> false
        }
        if (item.remainingGrams > 0 && consumable) {
            rolls += ConsumableRoll(
                item = item,
                spool = spoolByItem[item.id],
                shortNumber = shortRollNumber(item.ticketNo)
            )
        }
    }
    val consumptions = logs.asSequence()
        .filter { ConsumptionKind.fromStorage(it.kind) == ConsumptionKind.CONSUME && it.gramsDelta < 0 }
        .sortedWith(compareByDescending<ConsumptionLogEntity> { it.occurredAt }.thenByDescending { it.id })
        .map { log ->
            val item = itemById[log.itemId]
            val status = item?.let { MaterialStatus.fromStorage(it.status) }
            val hexes = item?.let { ColorSpec.fromItem(it.colorName, it.colorHexes, it.colorHex).hexes }.orEmpty()
            ConsumptionRecord(
                log = log,
                item = item,
                spoolNumber = item?.let { spoolByItem[it.id]?.number },
                shortNumber = item?.let { shortRollNumber(it.ticketNo) },
                hexes = hexes,
                grams = -log.gramsDelta,
                editable = item != null && status != MaterialStatus.DISCARDED && status != MaterialStatus.LOOSE,
                uneditableReason = when {
                    item == null -> "耗材已删除"
                    status == MaterialStatus.DISCARDED -> "耗材已废弃"
                    status == MaterialStatus.LOOSE -> "耗材已散盘"
                    else -> null
                }
            )
        }
        .toList()
    return ConsumeBase(
        rolls = rolls.sortedWith(rollOrder),
        rollsById = rolls.associateBy { it.item.id },
        consumptions = consumptions,
        spoolTypes = types,
        availableSpools = records.filter { it.isAvailable }
    )
}

private fun statusTier(status: MaterialStatus): Int = when (status) {
    MaterialStatus.IN_USE -> 0
    MaterialStatus.UNOPENED -> 1
    MaterialStatus.USED_UP, MaterialStatus.DISCARDED, MaterialStatus.LOOSE -> 2
}

private val rollOrder: Comparator<ConsumableRoll> =
    compareBy<ConsumableRoll> { statusTier(it.status) }
        .thenBy { it.item.brandName }
        .thenBy { it.item.typeName }
        .thenBy { it.item.subtypeName }
        .thenBy { it.item.colorName }
        .thenBy { it.item.remainingGrams }
        .thenBy { it.item.ticketNo }
