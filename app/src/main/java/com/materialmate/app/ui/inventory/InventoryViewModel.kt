package com.materialmate.app.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.MaterialInfo
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.MaterialStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InventoryGroup(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorHex: String,
    val unitWeightGrams: Int,
    val items: List<InventoryItemEntity>
) {
    val rollCount: Int = items.size
    val remainingGrams: Int = items.sumOf { it.remainingGrams }
    val totalGrams: Int = unitWeightGrams * items.size

    // 种类与子项合并展示，例如 PLA-Basic；历史库存没有子项时只显示种类
    val typeLabel: String
        get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"
}

private data class InventoryGroupKey(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int
)

data class InventoryStats(
    val rollCount: Int = 0,
    val remainingGrams: Int = 0,
    val estimatedValueCents: Long = 0,
    val typeCount: Int = 0
)

// 库存页编辑耗材信息时可选的全部字典项
data class InventoryDictionaries(
    val brands: List<BrandEntity> = emptyList(),
    val types: List<MaterialTypeEntity> = emptyList(),
    val subtypes: List<MaterialSubtypeEntity> = emptyList(),
    val colors: List<ColorLabelEntity> = emptyList(),
    val weights: List<WeightPresetEntity> = emptyList()
)

data class InventoryUiState(
    val groups: List<InventoryGroup> = emptyList(),
    val stats: InventoryStats = InventoryStats(),
    val query: String = "",
    val message: String? = null,
    val dictionaries: InventoryDictionaries = InventoryDictionaries()
) {
    val isEmpty: Boolean get() = stats.rollCount == 0
}

class InventoryViewModel(
    private val inventoryRepository: InventoryRepository,
    dictionaryRepository: DictionaryRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)

    // 字典观察流同样需要兜底，任一异常都不能逃逸到 viewModelScope
    private val dictionaries = combine(
        dictionaryRepository.brands,
        dictionaryRepository.types,
        dictionaryRepository.subtypes,
        dictionaryRepository.colors,
        dictionaryRepository.weights
    ) { brands, types, subtypes, colors, weights ->
        InventoryDictionaries(brands, types, subtypes, colors, weights)
    }.catch { emit(InventoryDictionaries()) }

    /**
     * 库存观察流异常（例如 SQLite 异常）不能逃逸 stateIn(viewModelScope) 杀掉整个进程，
     * 这里降级为空列表并提示用户。
     */
    val state: StateFlow<InventoryUiState> = combine(
        inventoryRepository.items.catch { error ->
            postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            emit(emptyList())
        },
        query,
        message,
        dictionaries
    ) { items, searchQuery, currentMessage, dictionary ->
        val filtered = filterItems(items, searchQuery)
        InventoryUiState(
            groups = buildGroups(filtered),
            stats = InventoryStats(
                rollCount = items.size,
                remainingGrams = items.sumOf { it.remainingGrams },
                estimatedValueCents = estimateValueCents(items),
                typeCount = countDistinctTypes(items)
            ),
            query = searchQuery,
            message = currentMessage,
            dictionaries = dictionary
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
        remainingGrams: Int,
        note: String
    ) {
        val safeGrams = remainingGrams.coerceIn(0, item.unitWeightGrams)
        // 废弃状态是带理由的人工终态，调整克数时保持不变；
        // 其余状态下让状态跟随剩余量：0 g 自动记为已用尽，整卷未动为未拆封，其余为已使用。
        val nextStatus = when {
            MaterialStatus.fromStorage(item.status) == MaterialStatus.DISCARDED ->
                MaterialStatus.DISCARDED
            safeGrams <= 0 -> MaterialStatus.USED_UP
            safeGrams >= item.unitWeightGrams -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }
        viewModelScope.launch {
            inventoryRepository.updateRoll(item.id, safeGrams, note, nextStatus)
            postMessage("已更新 ${item.ticketNo}")
        }
    }

    fun updateStatus(item: InventoryItemEntity, status: MaterialStatus, reason: String) {
        val trimmedReason = reason.trim()
        if (status == MaterialStatus.DISCARDED && trimmedReason.isEmpty()) {
            postMessage("请填写废弃理由")
            return
        }
        // 状态与克数必须保持一致：未拆封即整卷重量，已用尽即剩余 0 g；
        // 已使用与已废弃保留当前克数。
        val nextGrams = when (status) {
            MaterialStatus.UNOPENED -> item.unitWeightGrams
            MaterialStatus.USED_UP -> 0
            else -> item.remainingGrams
        }
        viewModelScope.launch {
            inventoryRepository.updateStatus(
                id = item.id,
                status = status,
                discardReason = if (status == MaterialStatus.DISCARDED) trimmedReason else "",
                remainingGrams = nextGrams
            )
            postMessage("已将 ${item.ticketNo} 标记为${status.label}")
        }
    }

    fun updateMaterial(item: InventoryItemEntity, info: MaterialInfo) {
        viewModelScope.launch {
            val ticketNo = inventoryRepository.updateMaterial(item, info)
            postMessage("已更新耗材信息：$ticketNo")
        }
    }

    fun delete(item: InventoryItemEntity) {
        viewModelScope.launch {
            inventoryRepository.delete(item.id)
            postMessage("已删除 ${item.ticketNo}")
        }
    }

    fun deleteGroup(group: InventoryGroup) {
        viewModelScope.launch {
            val deleted = inventoryRepository.deleteGroup(
                brandName = group.brandName,
                typeName = group.typeName,
                subtypeName = group.subtypeName,
                colorName = group.colorName,
                unitWeightGrams = group.unitWeightGrams
            )
            postMessage(
                "已删除 ${group.brandName} · ${group.typeLabel} · ${group.colorName} 共 $deleted 卷"
            )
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
                item.subtypeName.contains(text, ignoreCase = true) ||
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
                subtypeName = it.subtypeName,
                colorName = it.colorName,
                unitWeightGrams = it.unitWeightGrams
            )
        }
            .map { (key, groupItems) ->
                InventoryGroup(
                    brandName = key.brandName,
                    typeName = key.typeName,
                    subtypeName = key.subtypeName,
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
                    { it.subtypeName },
                    { it.colorName },
                    { it.unitWeightGrams }
                )
            )

    // 只有品牌、种类、子项、颜色、单卷重量全部相同，才算同一种耗材
    private fun countDistinctTypes(items: List<InventoryItemEntity>): Int =
        items.distinctBy {
            InventoryGroupKey(
                brandName = it.brandName,
                typeName = it.typeName,
                subtypeName = it.subtypeName,
                colorName = it.colorName,
                unitWeightGrams = it.unitWeightGrams
            )
        }.size

    /**
     * 估算价值（分）：单卷价值 = 单价 × 剩余克数 ÷ 单卷克数，按 4 位小数四舍五入后累加，最后取整。
     * 用整数运算替代 BigDecimal，去掉库存每次变更时为每卷分配的临时对象，结果与原实现逐分一致。
     */
    private fun estimateValueCents(items: List<InventoryItemEntity>): Long {
        var scaled = 0L // 单位：1/10000 分
        for (item in items) {
            if (item.unitWeightGrams <= 0) continue
            val numerator = item.unitPriceCents.toLong() * item.remainingGrams * 10_000L
            scaled += (numerator * 2 + item.unitWeightGrams) / (2L * item.unitWeightGrams)
        }
        return (scaled + 5_000) / 10_000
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
