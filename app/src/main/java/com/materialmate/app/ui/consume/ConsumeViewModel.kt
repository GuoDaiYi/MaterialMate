package com.materialmate.app.ui.consume

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.SpoolRequiredException
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.inventory.SpoolBindingPrompt
import com.materialmate.app.ui.inventory.shortRollNumber
import com.materialmate.app.ui.inventory.typeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConsumableRoll(
    val item: InventoryItemEntity,
    val spool: SpoolRecord?,
    val shortNumber: String
) {
    val remainingGrams: Int get() = item.remainingGrams
    val status: MaterialStatus = MaterialStatus.fromStorage(item.status)
    val colorSpec: ColorSpec = ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
}

/** 消耗页排序：默认把「已使用」的卷排在前面，其余按所选标签排序。 */
enum class ConsumeSort(val label: String) {
    STATUS_FIRST("状态优先"),
    BRAND("品牌"),
    TYPE("种类"),
    SUBTYPE("子项"),
    COLOR("颜色"),
    REMAINING("剩余量"),
    INBOUND("入库时间")
}

/** 消耗页筛选：品牌 / 种类 / 状态，null 表示全部。 */
data class ConsumeFilters(
    val brand: String? = null,
    val type: String? = null,
    val status: MaterialStatus? = null
) {
    val isActive: Boolean get() = brand != null || type != null || status != null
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

data class ConsumeUiState(
    val rolls: List<ConsumableRoll> = emptyList(),
    val allCount: Int = 0,
    val query: String = "",
    val filters: ConsumeFilters = ConsumeFilters(),
    val brandOptions: List<String> = emptyList(),
    val typeOptions: List<String> = emptyList(),
    val selected: ConsumableRoll? = null,
    val consumeInput: String = "",
    val saving: Boolean = false,
    val sort: ConsumeSort = ConsumeSort.STATUS_FIRST,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
    val result: ConsumeResult? = null,
    val message: String? = null
) {
    val requestedGrams: Int? get() = consumeInput.toIntOrNull()

    val consumeGrams: Int?
        get() {
            val remaining = selected?.remainingGrams ?: return null
            return requestedGrams?.takeIf { it in 1..remaining }
        }

    val inputError: String?
        get() {
            if (consumeInput.isBlank()) return null
            val requested = requestedGrams ?: return "请输入整数克数"
            if (requested <= 0) return "消耗量需大于 0"
            val remaining = selected?.remainingGrams ?: return null
            return if (requested > remaining) "最多 ${remaining} g" else null
        }

    val remainingAfter: Int?
        get() {
            val selected = selected ?: return null
            val used = consumeGrams ?: return selected.remainingGrams
            return (selected.remainingGrams - used).coerceAtLeast(0)
        }

    val statusAfter: MaterialStatus?
        get() {
            val selected = selected ?: return null
            val after = remainingAfter ?: return selected.status
            return when {
                after <= 0 -> MaterialStatus.USED_UP
                selected.status == MaterialStatus.UNOPENED &&
                    after < selected.item.unitWeightGrams -> MaterialStatus.IN_USE
                else -> selected.status
            }
        }

    val canConfirm: Boolean
        get() = selected != null && consumeGrams != null && !saving
}

private data class ConsumeBase(
    val rolls: List<ConsumableRoll> = emptyList(),
    val rollsById: Map<String, ConsumableRoll> = emptyMap(),
    val brandOptions: List<String> = emptyList(),
    val typeOptions: List<String> = emptyList(),
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList()
)

private data class ConsumeDraft(
    val query: String = "",
    val selectedId: String? = null,
    val consumeInput: String = "",
    val filters: ConsumeFilters = ConsumeFilters()
)

private data class ConsumeRuntime(
    val sort: ConsumeSort = ConsumeSort.STATUS_FIRST,
    val saving: Boolean = false,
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
    spoolRepository: SpoolRepository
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

    // 重量级聚合只在库存 / 料盘数据变化时计算一次，输入与筛选变化不再重复构建和排序。
    private val base: StateFlow<ConsumeBase> = combine(inventory, spools, spoolTypes) { items, records, types ->
        buildBase(items, records, types)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = ConsumeBase()
        )

    private val sortedRolls: Flow<List<ConsumableRoll>> = combine(
        base,
        runtime.map { it.sort }.distinctUntilChanged()
    ) { currentBase, currentSort ->
        sortRolls(currentBase.rolls, currentSort)
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<ConsumeUiState> = combine(
        base,
        sortedRolls,
        draft,
        runtime
    ) { currentBase, rolls, currentDraft, currentRuntime ->
        buildState(currentBase, rolls, currentDraft, currentRuntime)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Lazily,
        initialValue = ConsumeUiState()
    )

    fun onQueryChange(value: String) {
        val text = value.take(MAX_SEARCH_LENGTH)
        draft.update { if (it.query == text) it else it.copy(query = text) }
    }

    fun onSortChange(value: ConsumeSort) {
        runtime.update { if (it.sort == value) it else it.copy(sort = value) }
    }

    fun onBrandFilterChange(value: String?) {
        draft.update { if (it.filters.brand == value) it else it.copy(filters = it.filters.copy(brand = value)) }
    }

    fun onTypeFilterChange(value: String?) {
        draft.update { if (it.filters.type == value) it else it.copy(filters = it.filters.copy(type = value)) }
    }

    fun onStatusFilterChange(value: MaterialStatus?) {
        draft.update { if (it.filters.status == value) it else it.copy(filters = it.filters.copy(status = value)) }
    }

    fun clearFilters() {
        draft.update { if (!it.filters.isActive) it else it.copy(filters = ConsumeFilters()) }
    }

    fun select(roll: ConsumableRoll) {
        draft.update {
            it.copy(
                selectedId = roll.item.id,
                consumeInput = minOf(50, roll.remainingGrams).toString()
            )
        }
    }

    fun clearSelection() {
        draft.update { it.copy(selectedId = null, consumeInput = "") }
    }

    fun onConsumeInputChange(value: String) {
        val digits = sanitizeConsumeInput(value)
        draft.update { if (it.consumeInput == digits) it else it.copy(consumeInput = digits) }
    }

    fun setQuickAmount(grams: Int) {
        val text = grams.coerceAtLeast(0).toString()
        draft.update { if (it.consumeInput == text) it else it.copy(consumeInput = text) }
    }

    fun confirm() {
        val currentDraft = draft.value
        val current = currentDraft.selectedId?.let(base.value.rollsById::get) ?: return
        val amount = currentDraft.consumeInput.toIntOrNull()
            ?.takeIf { it in 1..current.remainingGrams }
            ?: return
        if (runtime.value.saving) return
        val attempt = ConsumeAttempt(current, amount)
        val remainingAfter = current.remainingGrams - amount
        // 消耗不改写单卷备注；库存页的编辑信息仍然负责备注维护
        val currentNote = current.item.note
        runtime.update { it.copy(saving = true) }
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
                runtime.update { it.copy(saving = false) }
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
                draft.update { it.copy(selectedId = null, consumeInput = "") }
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
        draft.update { it.copy(selectedId = null, consumeInput = "") }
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
        // 成功提示由页面底部 Snackbar 承担，关闭登记抽屉并清空本次输入
        runtime.update { it.copy(result = result) }
        draft.update { it.copy(selectedId = null, consumeInput = "") }
    }

    private fun postMessage(text: String) {
        runtime.update { it.copy(message = text) }
    }

    private fun buildState(
        base: ConsumeBase,
        sortedRolls: List<ConsumableRoll>,
        draft: ConsumeDraft,
        runtime: ConsumeRuntime
    ): ConsumeUiState = ConsumeUiState(
        rolls = filterRolls(sortedRolls, draft.query, draft.filters),
        allCount = base.rolls.size,
        query = draft.query,
        filters = draft.filters,
        brandOptions = base.brandOptions,
        typeOptions = base.typeOptions,
        selected = draft.selectedId?.let(base.rollsById::get),
        consumeInput = draft.consumeInput,
        saving = runtime.saving,
        sort = runtime.sort,
        spoolTypes = base.spoolTypes,
        availableSpools = base.availableSpools,
        result = runtime.result,
        message = runtime.message
    )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ConsumeViewModel(
                    inventoryRepository = container.inventoryRepository,
                    spoolRepository = container.spoolRepository
                )
            }
        }
    }
}

private fun buildBase(
    items: List<InventoryItemEntity>,
    records: List<SpoolRecord>,
    types: List<SpoolTypeEntity>
): ConsumeBase {
    val spoolByItem = HashMap<String, SpoolRecord>(records.size)
    records.forEach { record ->
        record.spool.itemId?.let { spoolByItem[it] = record }
    }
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
    return ConsumeBase(
        rolls = rolls,
        rollsById = rolls.associateBy { it.item.id },
        brandOptions = rolls.map { it.item.brandName }.distinct().sorted(),
        typeOptions = rolls.map { it.item.typeName }.distinct().sorted(),
        spoolTypes = types,
        availableSpools = records.filter { it.isAvailable }
    )
}

private fun statusTier(status: MaterialStatus): Int = when (status) {
    MaterialStatus.IN_USE -> 0
    MaterialStatus.UNOPENED -> 1
    MaterialStatus.USED_UP, MaterialStatus.DISCARDED, MaterialStatus.LOOSE -> 2
}

private fun sortRolls(rolls: List<ConsumableRoll>, sort: ConsumeSort): List<ConsumableRoll> {
    val comparator = when (sort) {
        ConsumeSort.STATUS_FIRST -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenByDescending { it.item.remainingGrams }
            .thenByDescending { it.item.createdAt }
        ConsumeSort.BRAND -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenBy { it.item.brandName }
            .thenBy { it.item.typeName }
            .thenBy { it.item.subtypeName }
            .thenBy { it.item.colorName }
        ConsumeSort.TYPE -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenBy { it.item.typeName }
            .thenBy { it.item.subtypeName }
            .thenBy { it.item.brandName }
            .thenBy { it.item.colorName }
        ConsumeSort.SUBTYPE -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenBy { it.item.subtypeName }
            .thenBy { it.item.typeName }
            .thenBy { it.item.brandName }
            .thenBy { it.item.colorName }
        ConsumeSort.COLOR -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenBy { it.item.colorName }
            .thenBy { it.item.brandName }
            .thenBy { it.item.typeName }
        ConsumeSort.REMAINING -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenByDescending { it.item.remainingGrams }
        ConsumeSort.INBOUND -> compareBy<ConsumableRoll> { statusTier(it.status) }
            .thenByDescending { it.item.inboundDate }
            .thenByDescending { it.item.createdAt }
    }
    return rolls.sortedWith(comparator)
}

private fun filterRolls(
    rolls: List<ConsumableRoll>,
    rawQuery: String,
    filters: ConsumeFilters
): List<ConsumableRoll> {
    val term = rawQuery.trim().removePrefix("#")
    val brand = filters.brand
    val type = filters.type
    val status = filters.status
    if (brand == null && type == null && status == null && term.isEmpty()) return rolls
    return rolls.filter { roll ->
        val item = roll.item
        (brand == null || item.brandName == brand) &&
            (type == null || item.typeName == type) &&
            (status == null || roll.status == status) &&
            (term.isEmpty() || matchesQuery(roll, term))
    }
}

private fun matchesQuery(roll: ConsumableRoll, term: String): Boolean {
    val item = roll.item
    if (
        item.brandName.contains(term, ignoreCase = true) ||
        item.typeName.contains(term, ignoreCase = true) ||
        item.subtypeName.contains(term, ignoreCase = true) ||
        item.colorName.contains(term, ignoreCase = true) ||
        item.ticketNo.contains(term, ignoreCase = true) ||
        roll.shortNumber.contains(term, ignoreCase = true)
    ) return true
    val spool = roll.spool ?: return false
    return spool.displayName.contains(term, ignoreCase = true) ||
        spool.typeCode.contains(term, ignoreCase = true)
}
