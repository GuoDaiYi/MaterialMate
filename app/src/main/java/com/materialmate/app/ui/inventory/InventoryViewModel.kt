package com.materialmate.app.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

data class InventoryGroup(
    val brandName: String,
    val typeName: String,
    val colorName: String,
    val colorHex: String,
    val unitWeightGrams: Int,
    val items: List<InventoryItemEntity>
) {
    val rollCount: Int = items.size
    val remainingGrams: Int = items.sumOf { it.remainingGrams }
    val totalGrams: Int = unitWeightGrams * items.size
}

private data class InventoryGroupKey(
    val brandName: String,
    val typeName: String,
    val colorName: String,
    val unitWeightGrams: Int
)

data class InventoryStats(
    val rollCount: Int = 0,
    val remainingGrams: Int = 0,
    val estimatedValueCents: Long = 0,
    val dictionaryCount: Int = 0
)

data class InventoryUiState(
    val groups: List<InventoryGroup> = emptyList(),
    val stats: InventoryStats = InventoryStats(),
    val query: String = "",
    val message: String? = null
) {
    val isEmpty: Boolean get() = stats.rollCount == 0
}

class InventoryViewModel(
    private val inventoryRepository: InventoryRepository,
    dictionaryRepository: DictionaryRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    private val dictionaryCountFlow = combine(
        dictionaryRepository.brands,
        dictionaryRepository.types,
        dictionaryRepository.colors,
        dictionaryRepository.weights
    ) { brands, types, colors, weights ->
        brands.size + types.size + colors.size + weights.size
    }

    val state: StateFlow<InventoryUiState> = combine(
        inventoryRepository.items,
        query,
        dictionaryCountFlow,
        message
    ) { items, searchQuery, dictionaryCount, currentMessage ->
        val filtered = filterItems(items, searchQuery)
        InventoryUiState(
            groups = buildGroups(filtered),
            stats = InventoryStats(
                rollCount = items.size,
                remainingGrams = items.sumOf { it.remainingGrams },
                estimatedValueCents = estimateValueCents(items),
                dictionaryCount = dictionaryCount
            ),
            query = searchQuery,
            message = currentMessage
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = InventoryUiState()
        )

    fun onQueryChange(value: String) {
        query.value = value.take(50)
    }

    fun updateRoll(
        item: InventoryItemEntity,
        remainingText: String,
        note: String
    ): Boolean {
        val grams = Formatters.parseKgToGrams(remainingText)
        if (grams == null) {
            postMessage("请输入正确的剩余重量")
            return false
        }
        if (grams > item.unitWeightGrams) {
            postMessage("剩余重量不能超过单卷重量 ${Formatters.gramsToKgWithUnit(item.unitWeightGrams)}")
            return false
        }
        viewModelScope.launch {
            inventoryRepository.updateRoll(item.id, grams, note)
            postMessage("已更新 ${item.ticketNo}")
        }
        return true
    }

    fun delete(item: InventoryItemEntity) {
        viewModelScope.launch {
            inventoryRepository.delete(item.id)
            postMessage("已删除 ${item.ticketNo}")
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    private fun filterItems(
        items: List<InventoryItemEntity>,
        rawQuery: String
    ): List<InventoryItemEntity> {
        val text = rawQuery.trim()
        if (text.isEmpty()) return items
        return items.filter { item ->
            item.brandName.contains(text, ignoreCase = true) ||
                item.typeName.contains(text, ignoreCase = true) ||
                item.colorName.contains(text, ignoreCase = true) ||
                item.ticketNo.contains(text, ignoreCase = true) ||
                item.note.contains(text, ignoreCase = true)
        }
    }

    private fun buildGroups(items: List<InventoryItemEntity>): List<InventoryGroup> =
        items.groupBy {
            InventoryGroupKey(
                brandName = it.brandName,
                typeName = it.typeName,
                colorName = it.colorName,
                unitWeightGrams = it.unitWeightGrams
            )
        }
            .map { (key, groupItems) ->
                InventoryGroup(
                    brandName = key.brandName,
                    typeName = key.typeName,
                    colorName = key.colorName,
                    colorHex = groupItems.first().colorHex,
                    unitWeightGrams = key.unitWeightGrams,
                    items = groupItems.sortedBy { it.createdAt }
                )
            }
            .sortedWith(
                compareBy(
                    { it.brandName },
                    { it.typeName },
                    { it.colorName },
                    { it.unitWeightGrams }
                )
            )

    private fun estimateValueCents(items: List<InventoryItemEntity>): Long {
        val value = items.fold(BigDecimal.ZERO) { accumulator, item ->
            if (item.unitWeightGrams <= 0) {
                accumulator
            } else {
                accumulator.add(
                    BigDecimal(item.unitPriceCents)
                        .multiply(BigDecimal(item.remainingGrams))
                        .divide(BigDecimal(item.unitWeightGrams), 4, RoundingMode.HALF_UP)
                )
            }
        }
        return value.setScale(0, RoundingMode.HALF_UP).toLong()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                InventoryViewModel(
                    inventoryRepository = container.inventoryRepository,
                    dictionaryRepository = container.dictionaryRepository
                )
            }
        }
    }
}
