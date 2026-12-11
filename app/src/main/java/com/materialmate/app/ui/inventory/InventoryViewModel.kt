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
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.MaterialInfo
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.SpoolRequiredException
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.MaterialStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InventoryGroup(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorHex: String,
    val colorHexes: List<String> = emptyList(),
    val unitWeightGrams: Int,
    val items: List<InventoryItemEntity>,
    val totalRollCount: Int = items.size,
    val boundSpools: List<SpoolRecord> = emptyList()
) {
    val storageKey: String = buildString {
        listOf(brandName, typeName, subtypeName, colorName).forEach { name ->
            append(name.length).append(':').append(name)
        }
        append(unitWeightGrams)
    }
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

/** 库存排序：默认把包含「已使用」单卷的分组排在前面，其余按所选标签排序。 */
enum class InventorySort(val label: String) {
    STATUS_FIRST("状态优先"),
    BRAND("品牌"),
    TYPE("种类"),
    SUBTYPE("子项"),
    COLOR("颜色"),
    REMAINING("剩余量"),
    INBOUND("入库时间")
}

data class InventoryUiState(
    val groups: List<InventoryGroup> = emptyList(),
    val stats: InventoryStats = InventoryStats(),
    val query: String = "",
    val sort: InventorySort = InventorySort.STATUS_FIRST,
    val isLoading: Boolean = true,
    val message: String? = null,
    val dictionaries: InventoryDictionaries = InventoryDictionaries(),
    val spools: List<SpoolRecord> = emptyList(),
    val spoolByItemId: Map<String, SpoolRecord> = emptyMap(),
    val spoolTypes: List<SpoolTypeEntity> = emptyList()
) {
    val isEmpty: Boolean get() = stats.rollCount == 0
}

data class SpoolBindingPrompt(
    val ticketNo: String,
    val saving: Boolean = false,
    val error: String? = null
)

class InventoryViewModel(
    private val inventoryRepository: InventoryRepository,
    dictionaryRepository: DictionaryRepository,
    private val spoolRepository: SpoolRepository
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(InventorySort.STATUS_FIRST)
    private val message = MutableStateFlow<String?>(null)
    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt = _bindingPrompt.asStateFlow()
    private var pendingMaterialChange: (suspend (SpoolAssignment?) -> String)? = null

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

    private val inventory = inventoryRepository.items
        .catch { error ->
            postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            emit(emptyList())
        }
        .map { items ->
            val groups = buildGroups(items)
            InventoryUiState(
                groups = groups,
                stats = InventoryStats(
                    rollCount = items.count { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED },
                    remainingGrams = items
                        .filter { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
                        .sumOf { it.remainingGrams },
                    estimatedValueCents = estimateValueCents(
                        items.filter { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
                    ),
                    typeCount = groups.count { group ->
                        group.items.any { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
                    }
                ),
                isLoading = false
            )
        }

    private val spools = spoolRepository.spools.catch {
        postMessage("读取料盘失败：${it.message ?: "数据库异常"}")
        emit(emptyList())
    }

    private val spoolTypes = spoolRepository.types.catch {
        postMessage("读取料盘种类失败：${it.message ?: "数据库异常"}")
        emit(emptyList())
    }

    val state: StateFlow<InventoryUiState> = combine(inventory, spools) { snapshot, records ->
        val byItem = records.mapNotNull { spool -> spool.spool.itemId?.let { it to spool } }.toMap()
        snapshot.copy(
            spools = records,
            spoolByItemId = byItem,
            groups = snapshot.groups.map { group ->
                group.copy(boundSpools = group.items.mapNotNull { byItem[it.id] })
            }
        )
    }.combine(query) { snapshot, searchQuery ->
        snapshot.copy(
            groups = filterGroups(snapshot.groups, searchQuery.trim(), snapshot.spoolByItemId),
            query = searchQuery
        )
    }.combine(sort) { snapshot, currentSort ->
        snapshot.copy(
            groups = sortGroups(snapshot.groups, currentSort),
            sort = currentSort
        )
    }
        .flowOn(Dispatchers.Default)
        .combine(dictionaries) { snapshot, dictionary -> snapshot.copy(dictionaries = dictionary) }
        .combine(spoolTypes) { snapshot, types -> snapshot.copy(spoolTypes = types) }
        .combine(message) { snapshot, currentMessage -> snapshot.copy(message = currentMessage) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = InventoryUiState()
        )

    fun onQueryChange(value: String) {
        query.value = value.take(50)
    }

    fun onSortChange(value: InventorySort) {
        sort.value = value
    }

    fun updateStatus(item: InventoryItemEntity, status: MaterialStatus, reason: String) {
        val trimmedReason = reason.trim()
        if (status == MaterialStatus.DISCARDED && trimmedReason.isEmpty()) {
            postMessage("请填写废弃理由")
            return
        }
        writeMaterial(item) { assignment ->
            inventoryRepository.updateStatus(
                id = item.id,
                status = status,
                reason = trimmedReason,
                spoolAssignment = assignment
            )
            "已将 ${item.ticketNo} 标记为${status.label}"
        }
    }

    fun updateMaterial(item: InventoryItemEntity, info: MaterialInfo) {
        writeMaterial(item) { assignment ->
            val ticketNo = inventoryRepository.updateMaterial(item.id, info, assignment)
            "已更新耗材信息：$ticketNo"
        }
    }

    fun delete(item: InventoryItemEntity, spool: SpoolRecord?, deleteSpool: Boolean) {
        write {
            inventoryRepository.delete(item.id, setOfNotNull(spool?.spool?.id), deleteSpool)
            "已删除 ${item.ticketNo}"
        }
    }

    fun deleteGroup(group: InventoryGroup, deleteSpools: Boolean) {
        write {
            val deleted = inventoryRepository.deleteGroup(
                brandName = group.brandName,
                typeName = group.typeName,
                subtypeName = group.subtypeName,
                colorName = group.colorName,
                unitWeightGrams = group.unitWeightGrams,
                expectedRollCount = group.totalRollCount,
                expectedSpoolIds = group.boundSpools.map { it.spool.id }.toSet(),
                deleteSpools = deleteSpools
            )
            "已删除 ${group.brandName} · ${group.typeLabel} · ${group.colorName} 共 $deleted 卷"
        }
    }

    fun addSpool(typeId: Long, detachable: Boolean) = write {
        "已登记料盘 ${spoolRepository.addSpool(typeId, detachable)}"
    }

    fun bindSpool(item: InventoryItemEntity, spoolId: Long) = write {
        spoolRepository.bind(item.id, spoolId)
        "已为 ${item.ticketNo} 绑定料盘"
    }

    fun bindNewSpool(item: InventoryItemEntity, typeId: Long, detachable: Boolean) = write {
        val number = spoolRepository.createAndBind(item.id, typeId, detachable)
        "已为 ${item.ticketNo} 登记并绑定料盘 $number"
    }

    fun releaseSpool(record: SpoolRecord, target: MaterialStatus, reason: String) = write {
        spoolRepository.release(record.spool.id, record.spool.itemId, target, reason)
        "料盘 ${record.number} 已退绑"
    }

    fun reactivateSpool(record: SpoolRecord, reason: String) = write {
        spoolRepository.reactivate(record.spool.id, record.spool.itemId, reason)
        "料盘 ${record.number} 已启用"
    }

    fun restoreLooseMaterial(item: InventoryItemEntity) {
        val status = if (item.remainingGrams == 0) MaterialStatus.USED_UP else MaterialStatus.IN_USE
        updateStatus(item, status, "")
    }

    fun deleteSpool(record: SpoolRecord, deleteMaterial: Boolean) = write {
        spoolRepository.deleteSpool(record.spool.id, record.spool.itemId, deleteMaterial)
        "已删除料盘 ${record.number}"
    }

    fun dismissBindingPrompt() {
        if (_bindingPrompt.value?.saving == true) return
        pendingMaterialChange = null
        _bindingPrompt.value = null
    }

    fun confirmBindingPrompt(assignment: SpoolAssignment) {
        val prompt = _bindingPrompt.value ?: return
        val operation = pendingMaterialChange ?: return
        if (prompt.saving) return
        _bindingPrompt.value = prompt.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                postMessage(operation(assignment))
                pendingMaterialChange = null
                _bindingPrompt.value = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _bindingPrompt.value = prompt.copy(error = error.message ?: "绑定失败，请重试")
            }
        }
    }

    private fun writeMaterial(
        item: InventoryItemEntity,
        operation: suspend (SpoolAssignment?) -> String
    ) = write {
        try {
            operation(null)
        } catch (_: SpoolRequiredException) {
            pendingMaterialChange = operation
            _bindingPrompt.value = SpoolBindingPrompt(item.ticketNo)
            null
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    private fun write(operation: suspend () -> String?) {
        viewModelScope.launch {
            try {
                operation()?.let(::postMessage)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("操作失败：${error.message ?: "请重试"}")
            }
        }
    }

    private fun filterGroups(
        groups: List<InventoryGroup>,
        text: String,
        spoolByItem: Map<String, SpoolRecord>
    ): List<InventoryGroup> {
        val term = text.removePrefix("#")
        if (term.isEmpty()) return groups
        return groups.mapNotNull { group ->
            if (group.brandName.contains(term, ignoreCase = true) ||
                group.typeName.contains(term, ignoreCase = true) ||
                group.subtypeName.contains(term, ignoreCase = true) ||
                group.colorName.contains(term, ignoreCase = true)
            ) return@mapNotNull group

            val matches = group.items.filter {
                it.ticketNo.contains(term, ignoreCase = true) || it.note.contains(term, ignoreCase = true) ||
                    spoolByItem[it.id]?.let { spool ->
                        spool.displayName.contains(term, ignoreCase = true) || spool.typeCode.contains(term, ignoreCase = true)
                    } == true
            }
            if (matches.isEmpty()) null else group.copy(items = matches)
        }
    }

    private fun sortGroups(groups: List<InventoryGroup>, sort: InventorySort): List<InventoryGroup> {
        val groupComparator = when (sort) {
            InventorySort.STATUS_FIRST -> compareBy<InventoryGroup> { groupStatusTier(it) }
                .thenByDescending { it.remainingGrams }
                .thenBy { it.brandName }
            InventorySort.BRAND -> compareBy({ it.brandName }, { it.typeName }, { it.subtypeName }, { it.colorName })
            InventorySort.TYPE -> compareBy({ it.typeName }, { it.subtypeName }, { it.brandName }, { it.colorName })
            InventorySort.SUBTYPE -> compareBy({ it.subtypeName }, { it.typeName }, { it.brandName }, { it.colorName })
            InventorySort.COLOR -> compareBy({ it.colorName }, { it.brandName }, { it.typeName })
            InventorySort.REMAINING -> compareByDescending { it.remainingGrams }
            InventorySort.INBOUND -> compareByDescending { group ->
                group.items.maxOfOrNull { it.createdAt } ?: 0L
            }
        }
        return groups.sortedWith(groupComparator).map { group ->
            group.copy(items = sortItems(group.items, sort))
        }
    }

    private fun groupStatusTier(group: InventoryGroup): Int = when {
        group.items.any { MaterialStatus.fromStorage(it.status) == MaterialStatus.IN_USE } -> 0
        group.items.any { MaterialStatus.fromStorage(it.status) == MaterialStatus.UNOPENED } -> 1
        else -> 2
    }

    private fun itemStatusTier(item: InventoryItemEntity): Int =
        when (MaterialStatus.fromStorage(item.status)) {
            MaterialStatus.IN_USE -> 0
            MaterialStatus.UNOPENED -> 1
            else -> 2
        }

    private fun sortItems(items: List<InventoryItemEntity>, sort: InventorySort): List<InventoryItemEntity> {
        val comparator = when (sort) {
            InventorySort.STATUS_FIRST -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenByDescending { it.remainingGrams }
                .thenByDescending { it.createdAt }
            InventorySort.BRAND -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenBy { it.brandName }.thenBy { it.typeName }.thenBy { it.colorName }
            InventorySort.TYPE -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenBy { it.typeName }.thenBy { it.subtypeName }.thenBy { it.brandName }
            InventorySort.SUBTYPE -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenBy { it.subtypeName }.thenBy { it.typeName }.thenBy { it.brandName }
            InventorySort.COLOR -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenBy { it.colorName }.thenBy { it.brandName }.thenBy { it.typeName }
            InventorySort.REMAINING -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenByDescending { it.remainingGrams }
            InventorySort.INBOUND -> compareBy<InventoryItemEntity> { itemStatusTier(it) }
                .thenByDescending { it.inboundDate }.thenByDescending { it.createdAt }
        }
        return items.sortedWith(comparator)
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
                    colorHexes = ColorSpec.fromItem(
                        colorName = groupItems.first().colorName,
                        colorHexes = groupItems.first().colorHexes,
                        colorHex = groupItems.first().colorHex
                    ).hexes,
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
                    dictionaryRepository = container.dictionaryRepository,
                    spoolRepository = container.spoolRepository
                )
            }
        }
    }
}
