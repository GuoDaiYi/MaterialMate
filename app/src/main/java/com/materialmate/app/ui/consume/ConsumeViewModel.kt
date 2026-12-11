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
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.inventory.SpoolBindingPrompt
import com.materialmate.app.ui.inventory.shortRollNumber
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
import kotlinx.coroutines.launch
import java.time.LocalDate

data class ConsumableRoll(
    val item: InventoryItemEntity,
    val spool: SpoolRecord?,
    val shortNumber: String
) {
    val remainingGrams: Int get() = item.remainingGrams
    val status: MaterialStatus get() = MaterialStatus.fromStorage(item.status)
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

data class ConsumeUiState(
    val rolls: List<ConsumableRoll> = emptyList(),
    val allCount: Int = 0,
    val query: String = "",
    val selected: ConsumableRoll? = null,
    val consumeInput: String = "",
    val saving: Boolean = false,
    val sort: ConsumeSort = ConsumeSort.STATUS_FIRST,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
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

private data class ConsumeData(
    val items: List<InventoryItemEntity>,
    val spools: List<SpoolRecord>,
    val spoolTypes: List<SpoolTypeEntity>
)

private data class ConsumeDraft(
    val query: String,
    val selectedId: String?,
    val consumeInput: String
)

class ConsumeViewModel(
    private val inventoryRepository: InventoryRepository,
    spoolRepository: SpoolRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedId = MutableStateFlow<String?>(null)
    private val consumeInput = MutableStateFlow("")
    private val saving = MutableStateFlow(false)
    private val sort = MutableStateFlow(ConsumeSort.STATUS_FIRST)
    private val message = MutableStateFlow<String?>(null)
    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt = _bindingPrompt.asStateFlow()
    private var pendingOperation: (suspend (SpoolAssignment?) -> String)? = null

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
    private val data = combine(inventory, spools, spoolTypes) { items, records, types ->
        ConsumeData(items, records, types)
    }
    private val draft = combine(query, selectedId, consumeInput) { text, id, input ->
        ConsumeDraft(text, id, input)
    }

    val state: StateFlow<ConsumeUiState> = combine(
        data,
        draft,
        saving,
        sort,
        message
    ) { data, currentDraft, isSaving, currentSort, currentMessage ->
        buildState(data, currentDraft, isSaving, currentSort, currentMessage)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = ConsumeUiState()
        )

    fun onQueryChange(value: String) {
        query.value = value.take(50)
    }

    fun onSortChange(value: ConsumeSort) {
        sort.value = value
    }

    fun select(roll: ConsumableRoll) {
        selectedId.value = roll.item.id
        consumeInput.value = minOf(50, roll.remainingGrams).toString()
    }

    fun clearSelection() {
        selectedId.value = null
        consumeInput.value = ""
    }

    fun onConsumeInputChange(value: String) {
        consumeInput.value = value.filter { it.isDigit() }.take(6)
    }

    fun setQuickAmount(grams: Int) {
        consumeInput.value = grams.coerceAtLeast(0).toString()
    }

    fun confirm() {
        val current = state.value.selected ?: return
        val amount = state.value.consumeGrams ?: return
        if (saving.value) return
        val remainingAfter = current.remainingGrams - amount
        // 消耗不改写单卷备注；库存页的编辑信息仍然负责备注维护
        val currentNote = current.item.note
        saving.value = true
        viewModelScope.launch {
            try {
                try {
                    inventoryRepository.updateRoll(
                        id = current.item.id,
                        remainingGrams = remainingAfter,
                        note = currentNote,
                        logKind = ConsumptionKind.CONSUME
                    )
                } catch (_: SpoolRequiredException) {
                    pendingOperation = { assignment ->
                        inventoryRepository.updateRoll(
                            id = current.item.id,
                            remainingGrams = remainingAfter,
                            note = currentNote,
                            spoolAssignment = assignment,
                            logKind = ConsumptionKind.CONSUME
                        )
                        "已登记消耗 ${amount} g"
                    }
                    _bindingPrompt.value = SpoolBindingPrompt(current.item.ticketNo)
                    return@launch
                }
                postMessage("已登记消耗 ${amount} g")
                consumeInput.value = ""
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("消耗失败：${error.message ?: "请重试"}")
            } finally {
                saving.value = false
            }
        }
    }

    fun dismissBindingPrompt() {
        if (_bindingPrompt.value?.saving == true) return
        pendingOperation = null
        _bindingPrompt.value = null
    }

    fun confirmBindingPrompt(assignment: SpoolAssignment) {
        val prompt = _bindingPrompt.value ?: return
        val operation = pendingOperation ?: return
        if (prompt.saving) return
        _bindingPrompt.value = prompt.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                postMessage(operation(assignment))
                pendingOperation = null
                _bindingPrompt.value = null
                consumeInput.value = ""
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _bindingPrompt.value = prompt.copy(error = error.message ?: "绑定失败，请重试")
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    private fun buildState(
        data: ConsumeData,
        draft: ConsumeDraft,
        saving: Boolean,
        sort: ConsumeSort,
        message: String?
    ): ConsumeUiState {
        val items = data.items
        val records = data.spools
        val types = data.spoolTypes
        val byItem = records.mapNotNull { record ->
            record.spool.itemId?.let { it to record }
        }.toMap()
        val all = items.asSequence()
            .filter { item ->
                item.remainingGrams > 0 && MaterialStatus.fromStorage(item.status) in setOf(
                    MaterialStatus.UNOPENED,
                    MaterialStatus.IN_USE
                )
            }
            .map { item ->
                ConsumableRoll(
                    item = item,
                    spool = byItem[item.id],
                    shortNumber = shortRollNumber(item.ticketNo)
                )
            }
            .toList()
        val filtered = filter(sortRolls(all, sort), draft.query)
        val selected = all.firstOrNull { it.item.id == draft.selectedId }
        return ConsumeUiState(
            rolls = filtered,
            allCount = all.size,
            query = draft.query,
            selected = selected,
            consumeInput = draft.consumeInput,
            saving = saving,
            sort = sort,
            spoolTypes = types,
            availableSpools = records.filter { it.isAvailable },
            message = message
        )
    }

    private fun sortRolls(rolls: List<ConsumableRoll>, sort: ConsumeSort): List<ConsumableRoll> {
        val statusTier: (ConsumableRoll) -> Int = { roll ->
            when (roll.status) {
                MaterialStatus.IN_USE -> 0
                MaterialStatus.UNOPENED -> 1
                else -> 2
            }
        }
        val comparator = when (sort) {
            ConsumeSort.STATUS_FIRST -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenByDescending { it.item.remainingGrams }
                .thenByDescending { it.item.createdAt }
            ConsumeSort.BRAND -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenBy { it.item.brandName }
                .thenBy { it.item.typeName }
                .thenBy { it.item.subtypeName }
                .thenBy { it.item.colorName }
            ConsumeSort.TYPE -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenBy { it.item.typeName }
                .thenBy { it.item.subtypeName }
                .thenBy { it.item.brandName }
                .thenBy { it.item.colorName }
            ConsumeSort.SUBTYPE -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenBy { it.item.subtypeName }
                .thenBy { it.item.typeName }
                .thenBy { it.item.brandName }
                .thenBy { it.item.colorName }
            ConsumeSort.COLOR -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenBy { it.item.colorName }
                .thenBy { it.item.brandName }
                .thenBy { it.item.typeName }
            ConsumeSort.REMAINING -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenByDescending { it.item.remainingGrams }
            ConsumeSort.INBOUND -> compareBy<ConsumableRoll> { statusTier(it) }
                .thenByDescending { it.item.inboundDate }
                .thenByDescending { it.item.createdAt }
        }
        return rolls.sortedWith(comparator)
    }

    private fun filter(rolls: List<ConsumableRoll>, rawQuery: String): List<ConsumableRoll> {
        val term = rawQuery.trim().removePrefix("#")
        if (term.isEmpty()) return rolls
        return rolls.filter { roll ->
            roll.item.brandName.contains(term, ignoreCase = true) ||
                roll.item.typeName.contains(term, ignoreCase = true) ||
                roll.item.subtypeName.contains(term, ignoreCase = true) ||
                roll.item.colorName.contains(term, ignoreCase = true) ||
                roll.item.ticketNo.contains(term, ignoreCase = true) ||
                roll.shortNumber.contains(term, ignoreCase = true) ||
                roll.spool?.let { spool ->
                    spool.displayName.contains(term, ignoreCase = true) ||
                        spool.typeCode.contains(term, ignoreCase = true)
                } == true
        }
    }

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
