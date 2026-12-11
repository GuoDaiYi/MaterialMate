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
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageStats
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
import java.time.YearMonth
import kotlin.math.roundToInt

data class ConsumableRoll(
    val item: InventoryItemEntity,
    val spool: SpoolRecord?,
    val shortNumber: String
) {
    val remainingGrams: Int get() = item.remainingGrams
    val status: MaterialStatus get() = MaterialStatus.fromStorage(item.status)
}

data class ConsumeUiState(
    val rolls: List<ConsumableRoll> = emptyList(),
    val allCount: Int = 0,
    val query: String = "",
    val selected: ConsumableRoll? = null,
    val consumeInput: String = "",
    val saving: Boolean = false,
    val monthUsageGrams: Long = 0,
    val monthUsageCostCents: Long = 0,
    val monthUsageTrendPercent: Int? = null,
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
        Triple(items, records, types)
    }
    private val draft = combine(query, selectedId, consumeInput) { text, id, input ->
        ConsumeDraft(text, id, input)
    }

    val state: StateFlow<ConsumeUiState> = combine(
        data,
        draft,
        saving,
        message
    ) { (items, records, types), currentDraft, isSaving, currentMessage ->
        buildState(items, records, types, currentDraft, isSaving, currentMessage)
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
                    inventoryRepository.updateRoll(current.item.id, remainingAfter, currentNote)
                } catch (_: SpoolRequiredException) {
                    pendingOperation = { assignment ->
                        inventoryRepository.updateRoll(
                            id = current.item.id,
                            remainingGrams = remainingAfter,
                            note = currentNote,
                            spoolAssignment = assignment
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
        items: List<InventoryItemEntity>,
        records: List<SpoolRecord>,
        types: List<SpoolTypeEntity>,
        draft: ConsumeDraft,
        saving: Boolean,
        message: String?
    ): ConsumeUiState {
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
            .sortedWith(
                compareByDescending<ConsumableRoll> { it.item.remainingGrams }
                    .thenByDescending { it.item.createdAt }
            )
            .toList()
        val filtered = filter(all, draft.query)
        val selected = all.firstOrNull { it.item.id == draft.selectedId }
        val month = YearMonth.now()
        val summary = UsageStats.analyze(items, LocalDate.now(), StatsRange.LAST_3, null)
        val currentMonth = summary.months.firstOrNull { it.month == month }
        val previousMonth = summary.months.firstOrNull { it.month == month.minusMonths(1) }
        val currentGrams = currentMonth?.usageGrams ?: 0L
        val previousGrams = previousMonth?.usageGrams ?: 0L
        return ConsumeUiState(
            rolls = filtered,
            allCount = all.size,
            query = draft.query,
            selected = selected,
            consumeInput = draft.consumeInput,
            saving = saving,
            monthUsageGrams = currentGrams,
            monthUsageCostCents = currentMonth?.usageCostCents ?: 0L,
            monthUsageTrendPercent = if (previousGrams > 0) {
                ((currentGrams - previousGrams) * 100.0 / previousGrams).roundToInt()
            } else {
                null
            },
            spoolTypes = types,
            availableSpools = records.filter { it.isAvailable },
            message = message
        )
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
