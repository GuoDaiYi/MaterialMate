package com.materialmate.app.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.dao.InventoryGroupSummaryRow
import com.materialmate.app.data.local.dao.InventoryStatsRow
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
import com.materialmate.app.domain.InventoryCriteria
import com.materialmate.app.domain.InventoryGroupKey
import com.materialmate.app.domain.InventoryQueryRules
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.RollCursor
import com.materialmate.app.domain.SpoolCriteria
import com.materialmate.app.domain.SpoolStatusFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * One inventory group header.
 *
 * Since v5.1 this is a SQL summary, not an in-memory reduction of the group's
 * rolls: [rollCount] / [remainingGrams] count only the rolls matching the
 * current search + status predicate, straight from the aggregate query. The
 * [items] list is a bounded keyset page loaded on demand once the group is
 * expanded and never represents the whole group unless all pages are loaded.
 */
data class InventoryGroup(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorHex: String,
    val colorHexes: List<String> = emptyList(),
    val unitWeightGrams: Int,
    val rollCount: Int = 0,
    val remainingGrams: Int = 0,
    val items: List<InventoryItemEntity> = emptyList(),
    val hasMoreItems: Boolean = false
) {
    val key: InventoryGroupKey = InventoryGroupKey(
        brandName = brandName,
        typeName = typeName,
        subtypeName = subtypeName,
        colorName = colorName,
        unitWeightGrams = unitWeightGrams
    )
    val storageKey: String = key.storageKey
    val totalGrams: Int get() = unitWeightGrams * rollCount

    // 种类与子项合并展示，例如 PLA-Basic；历史库存没有子项时只显示种类
    val typeLabel: String
        get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"
}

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

/** 库存筛选：只保留状态维度，null 表示全部。 */
data class InventoryFilters(
    val status: MaterialStatus? = null
) {
    val isActive: Boolean get() = status != null
}

/** SQL-aggregated buckets of the spool tab header (all spools, not just the loaded page). */
data class SpoolTotals(
    val available: Int = 0,
    val bound: Int = 0,
    val exhausted: Int = 0
)

/**
 * Bounded state of the spool tab: only the loaded keyset pages plus counts.
 * Search, status and type filters are executed in SQL over the whole table.
 */
data class SpoolTabState(
    val spools: List<SpoolRecord> = emptyList(),
    val totals: SpoolTotals = SpoolTotals(),
    val totalMatching: Int = 0,
    val query: String = "",
    val statusFilter: SpoolStatusFilter? = null,
    val typeFilter: String? = null,
    val typeOptions: List<String> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false
) {
    val hasMore: Boolean get() = spools.size < totalMatching
}

/**
 * Bounded list of idle spools for the binding dialogs. It is loaded only when
 * a binding dialog needs it and released when the dialog closes.
 */
data class SpoolPickerState(
    val spools: List<SpoolRecord> = emptyList(),
    val query: String = "",
    val totalCount: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false
) {
    val hasMore: Boolean get() = spools.size < totalCount
}

/**
 * Fresh scope of a whole-group deletion. [totalRollCount] and [boundSpoolIds]
 * come from a full-group SQL query independent of the page's search/status
 * filter; [matchingRollCount] only drives the "hidden by filter" warning.
 */
data class GroupDeletionPlan(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int,
    val totalRollCount: Int,
    val matchingRollCount: Int,
    val boundSpoolIds: List<Long>
) {
    val typeLabel: String get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"
    val hiddenRollCount: Int get() = InventoryQueryRules.hiddenRollCount(totalRollCount, matchingRollCount)
    val boundSpoolCount: Int get() = boundSpoolIds.size
}

data class InventoryUiState(
    val groups: List<InventoryGroup> = emptyList(),
    /** SQL COUNT(DISTINCT group) for the active search + status predicate. */
    val totalGroups: Int = 0,
    /** SQL COUNT(rolls) for the active search + status predicate. */
    val totalRolls: Int = 0,
    val stats: InventoryStats = InventoryStats(),
    val query: String = "",
    val filters: InventoryFilters = InventoryFilters(),
    val isLoading: Boolean = true,
    val loadingMoreGroups: Boolean = false,
    val loadingItemKeys: Set<String> = emptySet(),
    val expandedGroupKeys: Set<String> = emptySet(),
    val message: String? = null,
    val dictionaries: InventoryDictionaries = InventoryDictionaries(),
    /** Only the spools bound to currently loaded rolls. */
    val spoolByItemId: Map<String, SpoolRecord> = emptyMap(),
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val spoolTab: SpoolTabState = SpoolTabState(),
    val spoolPicker: SpoolPickerState = SpoolPickerState(),
    /** The single spool shown in the details dialog, fetched by id on demand. */
    val spoolDetail: SpoolRecord? = null,
    /** Reverse-jump: material opened from spool details. */
    val jumpedMaterialDetail: InventoryItemEntity? = null
) {
    val isEmpty: Boolean get() = stats.rollCount == 0
    val hasMoreGroups: Boolean get() = groups.size < totalGroups
}

data class SpoolBindingPrompt(
    val ticketNo: String,
    val saving: Boolean = false,
    val error: String? = null
)

/**
 * v5.1 inventory read path.
 *
 * Nothing here observes all inventory items or all spools. The page is driven
 * by the single-row `data_revision` counter (bumped by triggers for inventory,
 * ledger, spool, spool type and spool sequence tables) plus the normalized
 * search/status criteria. Every emission reloads only:
 *  - global stats + match totals (aggregates),
 *  - the currently loaded prefix of group summaries (keyset from the start),
 *  - a bounded item page per expanded group (keyset inside the group),
 *  - the loaded prefix of the spool tab / available-spool picker if they were opened.
 * All loads and state mutations are serialized by one mutex so a slow stale
 * result can never overwrite a newer window; a criteria change resets the
 * window and discards in-flight results for the previous predicate.
 */
class InventoryViewModel(
    private val inventoryRepository: InventoryRepository,
    dictionaryRepository: DictionaryRepository,
    private val spoolRepository: SpoolRepository
) : ViewModel() {

    private val criteriaFlow = MutableStateFlow(InventoryCriteria(status = MaterialStatus.IN_USE))
    private val spoolCriteriaFlow = MutableStateFlow(SpoolCriteria())
    private val pickerQueryFlow = MutableStateFlow("")
    private val pickerEpoch = AtomicLong(0)
    private val detailEpoch = AtomicLong(0)

    private val _state = MutableStateFlow(
        InventoryUiState(isLoading = true, filters = InventoryFilters(status = MaterialStatus.IN_USE))
    )
    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt: StateFlow<SpoolBindingPrompt?> = _bindingPrompt.asStateFlow()
    private val _groupDeletion = MutableStateFlow<GroupDeletionPlan?>(null)
    val groupDeletion: StateFlow<GroupDeletionPlan?> = _groupDeletion.asStateFlow()
    private var pendingMaterialChange: (suspend (SpoolAssignment?) -> String)? = null

    private val readMutex = Mutex()
    // Guarded by readMutex: what the currently published windows were built for.
    private var loadedCriteria: InventoryCriteria? = null
    private var loadedSpoolCriteria: SpoolCriteria? = null
    private var loadedPickerQuery: String? = null
    private var loadedPickerEpoch: Long = -1L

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

    private val spoolTypeFlow = spoolRepository.types.catch {
        postMessage("读取料盘种类失败：${it.message ?: "数据库异常"}")
        emit(emptyList())
    }

    /**
     * Hot only while the page is subscribed (Compose lifecycle / WhileSubscribed):
     * leaving the inventory tab cancels the revision and criteria collectors, so
     * writes on other screens do not trigger inventory reloads in the background.
     */
    val state: StateFlow<InventoryUiState> = flow {
        coroutineScope {
            val jobs = startObserving()
            try {
                emitAll(_state)
            } finally {
                jobs.forEach { it.cancel() }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = _state.value
    )

    private fun CoroutineScope.startObserving(): List<Job> = listOf(
        launch(Dispatchers.Default) {
            // StateFlow is already conflated; collectLatest cancels an in-flight
            // search reload as soon as the next keystroke changes the criteria,
            // so stale queries never hold the read mutex ahead of the latest one.
            criteriaFlow.collectLatest { reloadMaterialForCriteria() }
        },
        launch(Dispatchers.Default) {
            inventoryRepository.observeRevision()
                .conflate()
                .catch { error -> postMessage("读取库存失败：${error.message ?: "数据库异常"}") }
                .collect { refreshFromDatabase() }
        },
        launch(Dispatchers.Default) {
            dictionaries.collect { dictionary -> _state.update { it.copy(dictionaries = dictionary) } }
        },
        launch(Dispatchers.Default) {
            spoolTypeFlow.collect { types -> _state.update { it.copy(spoolTypes = types) } }
        }
    )

    // ------------------------------------------------------------------
    // Material page: search / status / expansion / paging
    // ------------------------------------------------------------------

    fun onQueryChange(value: String) {
        val raw = value.take(InventoryQueryRules.QUERY_MAX_LENGTH)
        val next = criteriaFlow.value.copy(rawQuery = raw)
        if (next != criteriaFlow.value) criteriaFlow.value = next
    }

    fun onStatusFilterChange(value: MaterialStatus?) {
        val next = criteriaFlow.value.copy(status = value)
        if (next == criteriaFlow.value) return
        criteriaFlow.value = next
        // Move the filter chip immediately; the window follows from the reload.
        _state.update { it.copy(filters = InventoryFilters(status = value)) }
    }

    fun clearFilters() {
        onStatusFilterChange(null)
    }

    /** Expand/collapse one group. Searching keeps every visible group expanded. */
    fun toggleGroup(storageKey: String) {
        launchRead {
            val criteria = criteriaFlow.value
            val state = _state.value
            if (criteria.searching || loadedCriteria != criteria) return@launchRead
            val group = state.groups.firstOrNull { it.storageKey == storageKey } ?: return@launchRead
            if (storageKey in state.expandedGroupKeys) {
                // Collapse frees the loaded page; re-expanding fetches the first page again.
                val updatedGroups = state.groups.map {
                    if (it.storageKey == storageKey) it.copy(items = emptyList(), hasMoreItems = false) else it
                }
                val visibleIds = updatedGroups.flatMapTo(HashSet()) { current -> current.items.map { it.id } }
                _state.update {
                    it.copy(
                        groups = updatedGroups,
                        expandedGroupKeys = it.expandedGroupKeys - storageKey,
                        spoolByItemId = it.spoolByItemId.filterKeys { id -> id in visibleIds }
                    )
                }
            } else {
                val rows = inventoryRepository.loadGroupRolls(
                    group = group.key,
                    statusFilter = criteria.statusFilter,
                    pattern = criteria.searchPattern,
                    after = null,
                    limit = InventoryQueryRules.ROLL_PAGE_SIZE + 1
                )
                val page = rows.take(InventoryQueryRules.ROLL_PAGE_SIZE)
                val spools = inventoryRepository.loadSpoolsForItems(page.map { it.id })
                if (criteriaFlow.value != criteria || loadedCriteria != criteria) return@launchRead
                val spoolMap = spools.mapNotNull { record -> record.spool.itemId?.let { it to record } }.toMap()
                _state.update { current ->
                    if (current.groups.none { it.storageKey == storageKey }) current
                    else current.copy(
                        groups = current.groups.map {
                            if (it.storageKey == storageKey) {
                                it.copy(
                                    items = page,
                                    hasMoreItems = rows.size > InventoryQueryRules.ROLL_PAGE_SIZE
                                )
                            } else it
                        },
                        expandedGroupKeys = current.expandedGroupKeys + storageKey,
                        spoolByItemId = current.spoolByItemId + spoolMap
                    )
                }
            }
        }
    }

    /** Append the next keyset page of rolls to one expanded group. */
    fun loadMoreGroupItems(storageKey: String) {
        launchRead {
            val criteria = criteriaFlow.value
            val state = _state.value
            if (loadedCriteria != criteria) return@launchRead
            val group = state.groups.firstOrNull { it.storageKey == storageKey } ?: return@launchRead
            if (!group.hasMoreItems || storageKey in state.loadingItemKeys) return@launchRead
            val last = group.items.lastOrNull() ?: return@launchRead
            _state.update { it.copy(loadingItemKeys = it.loadingItemKeys + storageKey) }
            try {
                val rows = inventoryRepository.loadGroupRolls(
                    group = group.key,
                    statusFilter = criteria.statusFilter,
                    pattern = criteria.searchPattern,
                    after = RollCursor(last.createdAt, last.id),
                    limit = InventoryQueryRules.ROLL_PAGE_SIZE + 1
                )
                val page = rows.take(InventoryQueryRules.ROLL_PAGE_SIZE)
                val spools = inventoryRepository.loadSpoolsForItems(page.map { it.id })
                if (criteriaFlow.value != criteria || loadedCriteria != criteria) return@launchRead
                val spoolMap = spools.mapNotNull { record -> record.spool.itemId?.let { it to record } }.toMap()
                _state.update { current ->
                    val target = current.groups.firstOrNull { it.storageKey == storageKey }
                    if (target == null) current
                    else {
                        val knownIds = target.items.mapTo(HashSet()) { it.id }
                        val appended = page.filter { it.id !in knownIds }
                        current.copy(
                            groups = current.groups.map {
                                if (it.storageKey == storageKey) {
                                    it.copy(
                                        items = it.items + appended,
                                        hasMoreItems = rows.size > InventoryQueryRules.ROLL_PAGE_SIZE
                                    )
                                } else it
                            },
                            spoolByItemId = current.spoolByItemId + spoolMap
                        )
                    }
                }
            } finally {
                _state.update { it.copy(loadingItemKeys = it.loadingItemKeys - storageKey) }
            }
        }
    }

    /** Append the next keyset page of groups after the last loaded group header. */
    fun loadMoreGroups() {
        launchRead {
            val criteria = criteriaFlow.value
            val state = _state.value
            if (loadedCriteria != criteria) return@launchRead
            if (state.loadingMoreGroups || state.groups.size >= state.totalGroups) return@launchRead
            val lastKey = state.groups.lastOrNull()?.key ?: return@launchRead
            _state.update { it.copy(loadingMoreGroups = true) }
            try {
                val page = inventoryRepository.loadInventoryPage(
                    statusFilter = criteria.statusFilter,
                    pattern = criteria.searchPattern,
                    after = lastKey,
                    limit = InventoryQueryRules.GROUP_PAGE_SIZE
                )
                if (criteriaFlow.value != criteria || loadedCriteria != criteria) return@launchRead
                val knownKeys = state.groups.mapTo(HashSet()) { it.storageKey }
                val freshRows = page.groups.filter { it.key.storageKey !in knownKeys }
                val autoExpand = criteria.searching
                val drafts = if (autoExpand) {
                    coroutineScope {
                        val deferred = freshRows.map { row ->
                            async {
                                val rows = inventoryRepository.loadGroupRolls(
                                    group = row.key,
                                    statusFilter = criteria.statusFilter,
                                    pattern = criteria.searchPattern,
                                    after = null,
                                    limit = InventoryQueryRules.ROLL_PAGE_SIZE + 1
                                )
                                Triple(
                                    row,
                                    rows.take(InventoryQueryRules.ROLL_PAGE_SIZE),
                                    rows.size > InventoryQueryRules.ROLL_PAGE_SIZE
                                )
                            }
                        }
                        deferred.awaitAll()
                    }
                } else {
                    freshRows.map { row -> Triple(row, emptyList<InventoryItemEntity>(), false) }
                }
                val spoolMap = HashMap<String, SpoolRecord>()
                val itemIds = drafts.flatMap { (_, items, _) -> items.map { it.id } }
                if (itemIds.isNotEmpty()) {
                    inventoryRepository.loadSpoolsForItems(itemIds).forEach { record ->
                        record.spool.itemId?.let { spoolMap[it] = record }
                    }
                }
                val appendedGroups = drafts.map { (row, items, hasMoreItems) ->
                    row.toUiGroup(items = items, hasMoreItems = hasMoreItems)
                }
                if (criteriaFlow.value != criteria || loadedCriteria != criteria) return@launchRead
                _state.update { current ->
                    val currentKeys = current.groups.mapTo(HashSet()) { it.storageKey }
                    current.copy(
                        groups = current.groups + appendedGroups.filter { it.storageKey !in currentKeys },
                        totalGroups = page.totals.groupCount,
                        totalRolls = page.totals.rollCount,
                        stats = page.stats.toUiStats(),
                        spoolByItemId = current.spoolByItemId + spoolMap
                    )
                }
            } finally {
                _state.update { it.copy(loadingMoreGroups = false) }
            }
        }
    }

    // ------------------------------------------------------------------
    // Whole-group deletion scope (independent of the current filter)
    // ------------------------------------------------------------------

    /**
     * Fetch the fresh full-group scope for the delete dialog. The confirmation
     * then states the real total (every roll of the spec, including rolls hidden
     * by the current search/status filter) and every bound spool.
     */
    fun requestDeleteGroup(group: InventoryGroup) {
        launchRead {
            val criteria = criteriaFlow.value
            val key = group.key
            val snapshot = inventoryRepository.loadGroupDeletionSnapshot(
                group = key,
                statusFilter = criteria.statusFilter,
                pattern = criteria.searchPattern
            )
            _groupDeletion.value = GroupDeletionPlan(
                brandName = key.brandName,
                typeName = key.typeName,
                subtypeName = key.subtypeName,
                colorName = key.colorName,
                unitWeightGrams = key.unitWeightGrams,
                totalRollCount = snapshot.totalRollCount,
                matchingRollCount = snapshot.matchingRollCount,
                boundSpoolIds = snapshot.boundSpoolIds
            )
        }
    }

    fun dismissGroupDeletion() {
        _groupDeletion.value = null
    }

    fun confirmGroupDeletion(deleteSpools: Boolean) {
        val plan = _groupDeletion.value ?: return
        _groupDeletion.value = null
        write {
            val deleted = inventoryRepository.deleteGroup(
                brandName = plan.brandName,
                typeName = plan.typeName,
                subtypeName = plan.subtypeName,
                colorName = plan.colorName,
                unitWeightGrams = plan.unitWeightGrams,
                expectedRollCount = plan.totalRollCount,
                expectedSpoolIds = plan.boundSpoolIds.toSet(),
                deleteSpools = deleteSpools
            )
            "已删除 ${plan.brandName} · ${plan.typeLabel} · ${plan.colorName} 共 $deleted 卷"
        }
    }

    // ------------------------------------------------------------------
    // Spool tab (bounded, SQL-filtered, keyset "load more")
    // ------------------------------------------------------------------

    fun ensureSpoolTabLoaded() {
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    if (_state.value.spoolTab.loaded) return@withLock
                    reloadSpoolTabLocked(reset = true, force = true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(spoolTab = it.spoolTab.copy(loading = false)) }
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    fun onSpoolQueryChange(value: String) {
        val query = value.take(InventoryQueryRules.QUERY_MAX_LENGTH)
        spoolCriteriaFlow.update { it.copy(query = query) }
        _state.update { it.copy(spoolTab = it.spoolTab.copy(query = query)) }
        reloadSpoolTabAsync()
    }

    fun onSpoolStatusFilterChange(value: SpoolStatusFilter?) {
        spoolCriteriaFlow.update { it.copy(status = value) }
        _state.update { it.copy(spoolTab = it.spoolTab.copy(statusFilter = value)) }
        reloadSpoolTabAsync()
    }

    fun onSpoolTypeFilterChange(value: String?) {
        spoolCriteriaFlow.update { it.copy(typeName = value) }
        _state.update { it.copy(spoolTab = it.spoolTab.copy(typeFilter = value)) }
        reloadSpoolTabAsync()
    }

    fun clearSpoolFilters() {
        spoolCriteriaFlow.update { it.copy(status = null, typeName = null) }
        _state.update { it.copy(spoolTab = it.spoolTab.copy(statusFilter = null, typeFilter = null)) }
        reloadSpoolTabAsync()
    }

    private fun reloadSpoolTabAsync() {
        viewModelScope.launch {
            try {
                readMutex.withLock { reloadSpoolTabLocked(reset = true, force = true) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(spoolTab = it.spoolTab.copy(loading = false, loadingMore = false)) }
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    fun loadMoreSpools() {
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    val state = _state.value
                    val tab = state.spoolTab
                    val criteria = spoolCriteriaFlow.value
                    if (!tab.loaded || tab.loadingMore || tab.spools.size >= tab.totalMatching) return@withLock
                    if (loadedSpoolCriteria != criteria) return@withLock
                    val lastId = tab.spools.lastOrNull()?.spool?.id ?: return@withLock
                    _state.update { it.copy(spoolTab = it.spoolTab.copy(loadingMore = true)) }
                    try {
                        val snapshot = inventoryRepository.loadSpoolPage(
                            criteria = criteria,
                            afterId = lastId,
                            limit = InventoryQueryRules.SPOOL_PAGE_SIZE
                        )
                        if (spoolCriteriaFlow.value != criteria) return@withLock
                        _state.update { current ->
                            val knownIds = current.spoolTab.spools.mapTo(HashSet()) { it.spool.id }
                            current.copy(
                                spoolTab = current.spoolTab.copy(
                                    spools = current.spoolTab.spools + snapshot.spools.filter { it.spool.id !in knownIds },
                                    totals = SpoolTotals(
                                        snapshot.totals.available,
                                        snapshot.totals.bound,
                                        snapshot.totals.exhausted
                                    ),
                                    totalMatching = snapshot.totalMatching,
                                    typeOptions = snapshot.typeOptions,
                                    loadingMore = false
                                )
                            )
                        }
                    } finally {
                        _state.update { it.copy(spoolTab = it.spoolTab.copy(loadingMore = false)) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    /**
     * @param reset drop the loaded pages and fetch the first page again
     * @param force reload even if the criteria/picker query is unchanged (revision refresh)
     */
    private suspend fun reloadSpoolTabLocked(reset: Boolean, force: Boolean) {
        val criteria = spoolCriteriaFlow.value
        val tab = _state.value.spoolTab
        if (!force && !reset && tab.loaded && loadedSpoolCriteria == criteria) return
        if (!tab.loaded && !tab.loading) {
            _state.update { it.copy(spoolTab = it.spoolTab.copy(loading = true)) }
        }
        val requested = if (reset || !tab.loaded) InventoryQueryRules.SPOOL_PAGE_SIZE
        else maxOf(tab.spools.size, InventoryQueryRules.SPOOL_PAGE_SIZE)
        val snapshot = inventoryRepository.loadSpoolPage(
            criteria = criteria,
            afterId = null,
            limit = requested
        )
        if (spoolCriteriaFlow.value != criteria) return
        loadedSpoolCriteria = criteria
        _state.update { current ->
            current.copy(
                spoolTab = current.spoolTab.copy(
                    spools = snapshot.spools,
                    totals = SpoolTotals(snapshot.totals.available, snapshot.totals.bound, snapshot.totals.exhausted),
                    totalMatching = snapshot.totalMatching,
                    typeOptions = snapshot.typeOptions,
                    query = criteria.query,
                    statusFilter = criteria.status,
                    typeFilter = criteria.typeName,
                    loading = false,
                    loadingMore = false,
                    loaded = true
                )
            )
        }
    }

    // ------------------------------------------------------------------
    // Spool details dialog (fetched by id, so it survives page/filter changes)
    // ------------------------------------------------------------------

    fun openSpool(spoolId: Long) {
        val epoch = detailEpoch.incrementAndGet()
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    val record = inventoryRepository.loadSpoolDetail(spoolId)
                    if (detailEpoch.get() == epoch) {
                        _state.update { it.copy(spoolDetail = record) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    fun closeSpool() {
        detailEpoch.incrementAndGet()
        _state.update { it.copy(spoolDetail = null) }
    }

    // ------------------------------------------------------------------
    // Available-spool picker used by binding dialogs
    // ------------------------------------------------------------------

    fun openSpoolPicker() {
        pickerEpoch.incrementAndGet()
        pickerQueryFlow.value = ""
        _state.update { it.copy(spoolPicker = SpoolPickerState(loading = true)) }
        launchPickerReload(reset = true)
    }

    fun closeSpoolPicker() {
        pickerEpoch.incrementAndGet()
        pickerQueryFlow.value = ""
        _state.update { it.copy(spoolPicker = SpoolPickerState()) }
    }

    fun onSpoolPickerQueryChange(value: String) {
        val query = value.take(InventoryQueryRules.QUERY_MAX_LENGTH)
        pickerEpoch.incrementAndGet()
        pickerQueryFlow.value = query
        _state.update { it.copy(spoolPicker = it.spoolPicker.copy(query = query)) }
        launchPickerReload(reset = true)
    }

    private fun launchPickerReload(reset: Boolean) {
        viewModelScope.launch {
            try {
                readMutex.withLock { reloadSpoolPickerLocked(reset = reset, force = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(spoolPicker = it.spoolPicker.copy(loading = false, loadingMore = false)) }
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    private suspend fun reloadSpoolPickerLocked(reset: Boolean, force: Boolean) {
        val epoch = pickerEpoch.get()
        val query = pickerQueryFlow.value
        val picker = _state.value.spoolPicker
        if (!force && !reset && picker.loaded && loadedPickerQuery == query && loadedPickerEpoch == epoch) return
        if (!picker.loaded && !picker.loading) {
            _state.update { it.copy(spoolPicker = it.spoolPicker.copy(loading = true)) }
        }
        val pattern = InventoryQueryRules.normalizeSpoolSearchTerm(query)?.let(InventoryQueryRules::likePattern)
        val requested = if (reset || !picker.loaded) InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE
        else maxOf(picker.spools.size, InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE)
        val snapshot = inventoryRepository.loadAvailableSpools(pattern = pattern, afterId = null, limit = requested)
        if (pickerEpoch.get() != epoch) return
        loadedPickerQuery = query
        loadedPickerEpoch = epoch
        _state.update { current ->
            if (pickerEpoch.get() != epoch) current
            else current.copy(
                spoolPicker = current.spoolPicker.copy(
                    spools = snapshot.spools,
                    totalCount = snapshot.totalCount,
                    query = query,
                    loading = false,
                    loadingMore = false,
                    loaded = true
                )
            )
        }
    }

    fun loadMoreSpoolPicker() {
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    val epoch = pickerEpoch.get()
                    val query = pickerQueryFlow.value
                    val picker = _state.value.spoolPicker
                    if (!picker.loaded || picker.loadingMore || picker.spools.size >= picker.totalCount) return@withLock
                    if (loadedPickerEpoch != epoch || loadedPickerQuery != query) return@withLock
                    val lastId = picker.spools.lastOrNull()?.spool?.id ?: return@withLock
                    _state.update { it.copy(spoolPicker = it.spoolPicker.copy(loadingMore = true)) }
                    try {
                        val pattern = InventoryQueryRules.normalizeSpoolSearchTerm(query)?.let(InventoryQueryRules::likePattern)
                        val snapshot = inventoryRepository.loadAvailableSpools(
                            pattern = pattern,
                            afterId = lastId,
                            limit = InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE
                        )
                        if (pickerEpoch.get() != epoch) return@withLock
                        _state.update { current ->
                            val knownIds = current.spoolPicker.spools.mapTo(HashSet()) { it.spool.id }
                            current.copy(
                                spoolPicker = current.spoolPicker.copy(
                                    spools = current.spoolPicker.spools + snapshot.spools.filter { it.spool.id !in knownIds },
                                    totalCount = snapshot.totalCount,
                                    loadingMore = false
                                )
                            )
                        }
                    } finally {
                        _state.update { it.copy(spoolPicker = it.spoolPicker.copy(loadingMore = false)) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    // ------------------------------------------------------------------
    // Revision-driven refresh + criteria reload
    // ------------------------------------------------------------------

    private suspend fun reloadMaterialForCriteria() {
        readMutex.withLock {
            val criteria = criteriaFlow.value
            if (loadedCriteria == criteria) return@withLock
            try {
                loadMaterialWindowLocked(criteria, reset = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    /**
     * Revision bump: keep the user's search/status and reload the already
     * loaded window (same group prefix, same number of loaded roll pages per
     * expanded group) so scroll position and "load more" progress are kept.
     * Expanded keys whose group is no longer in the current page are dropped.
     */
    private suspend fun refreshFromDatabase() {
        readMutex.withLock {
            val criteria = criteriaFlow.value
            val reset = loadedCriteria != criteria
            try {
                loadMaterialWindowLocked(criteria, reset = reset)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            }
            val spoolTab = _state.value.spoolTab
            if (spoolTab.loaded) {
                try {
                    reloadSpoolTabLocked(reset = false, force = true)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
                }
            }
            if (_state.value.spoolPicker.loaded) {
                try {
                    reloadSpoolPickerLocked(reset = false, force = true)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
                }
            }
            val detailId = _state.value.spoolDetail?.spool?.id
            if (detailId != null) {
                try {
                    val record = inventoryRepository.loadSpoolDetail(detailId)
                    _state.update { current ->
                        if (current.spoolDetail?.spool?.id == detailId) current.copy(spoolDetail = record) else current
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
                }
            }
        }
    }

    /**
     * Load (or refresh) the material window for [criteria]. [reset] = new search/
     * filter: first page of groups + first page of rolls for every visible group
     * that is expanded (all of them while searching). Otherwise keep the loaded
     * prefix lengths and re-read them from the database.
     */
    private suspend fun loadMaterialWindowLocked(criteria: InventoryCriteria, reset: Boolean) {
        val previous = _state.value
        val requestedGroups = if (reset) InventoryQueryRules.GROUP_PAGE_SIZE
        else maxOf(previous.groups.size, InventoryQueryRules.GROUP_PAGE_SIZE)
        val page = inventoryRepository.loadInventoryPage(
            statusFilter = criteria.statusFilter,
            pattern = criteria.searchPattern,
            after = null,
            limit = requestedGroups
        )
        if (criteriaFlow.value != criteria) return
        val loadedKeys = page.groups.mapTo(LinkedHashSet()) { it.key.storageKey }
        val retainedExpanded = previous.expandedGroupKeys.intersect(loadedKeys)
        val autoExpand = criteria.searching
        val previousByKey = previous.groups.associateBy { it.storageKey }
        // Roll pages of different groups are independent read-only queries;
        // run them concurrently so search (which auto-expands every group)
        // does not serialize N group queries end-to-end.
        val drafts = coroutineScope {
            val deferred = page.groups.map { row ->
                async {
                    val storageKey = row.key.storageKey
                    val expanded = autoExpand || storageKey in retainedExpanded
                    val prior = previousByKey[storageKey]
                    val itemLimit = when {
                        !expanded -> 0
                        reset || prior == null -> InventoryQueryRules.ROLL_PAGE_SIZE
                        else -> maxOf(prior.items.size, InventoryQueryRules.ROLL_PAGE_SIZE)
                    }
                    var items: List<InventoryItemEntity> = emptyList()
                    var hasMoreItems = false
                    if (itemLimit > 0) {
                        val rows = inventoryRepository.loadGroupRolls(
                            group = row.key,
                            statusFilter = criteria.statusFilter,
                            pattern = criteria.searchPattern,
                            after = null,
                            limit = itemLimit + 1
                        )
                        items = rows.take(itemLimit)
                        hasMoreItems = rows.size > itemLimit
                    }
                    Triple(row, items, hasMoreItems)
                }
            }
            deferred.awaitAll()
        }
        if (criteriaFlow.value != criteria) return
        // Batch the spool lookup for every loaded roll page in one SQL round-trip
        // instead of one query per expanded group.
        val spoolByItem = HashMap<String, SpoolRecord>()
        val itemIds = drafts.flatMap { (_, items, _) -> items.map { it.id } }
        if (itemIds.isNotEmpty()) {
            inventoryRepository.loadSpoolsForItems(itemIds).forEach { record ->
                record.spool.itemId?.let { spoolByItem[it] = record }
            }
        }
        val groups = drafts.map { (row, items, hasMoreItems) ->
            row.toUiGroup(items = items, hasMoreItems = hasMoreItems)
        }
        // A newer search/filter arrived while the queries were running; its own
        // criteria emission reloads. Never publish a window for a stale predicate.
        if (criteriaFlow.value != criteria) return
        loadedCriteria = criteria
        _state.update { current ->
            current.copy(
                groups = groups,
                totalGroups = page.totals.groupCount,
                totalRolls = page.totals.rollCount,
                stats = page.stats.toUiStats(),
                query = criteria.rawQuery,
                filters = InventoryFilters(status = criteria.status),
                expandedGroupKeys = retainedExpanded,
                spoolByItemId = spoolByItem,
                isLoading = false,
                loadingMoreGroups = false,
                loadingItemKeys = emptySet()
            )
        }
    }

    // ------------------------------------------------------------------
    // Writes (unchanged semantics; revision triggers refresh the windows)
    // ------------------------------------------------------------------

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

    fun openBoundMaterial(itemId: String) {
        viewModelScope.launch {
            try {
                val item = inventoryRepository.loadItem(itemId)
                if (item == null) {
                    _state.update { it.copy(message = "该耗材已不存在") }
                } else {
                    _state.update { it.copy(spoolDetail = null, jumpedMaterialDetail = item) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update { it.copy(message = error.message ?: "读取耗材详情失败") }
            }
        }
    }

    fun closeJumpedMaterial() {
        _state.update { it.copy(jumpedMaterialDetail = null) }
    }

    suspend fun loadBindableItems(query: String): List<InventoryItemEntity> =
        runCatching { inventoryRepository.loadBindableUnboundItems(query) }
            .getOrDefault(emptyList())

    fun addSpool(typeId: Long, detachable: Boolean) = write {
        "已登记料盘 ${spoolRepository.addSpool(typeId, detachable)}"
    }

    fun addSpools(typeId: Long, detachable: Boolean, count: Int) = write {
        val numbers = spoolRepository.addSpools(typeId, detachable, count)
        if (numbers.size == 1) "已登记料盘 ${numbers.first()}"
        else "已批量登记 ${numbers.size} 个料盘（${numbers.first()} ～ ${numbers.last()}）"
    }

    fun updateSpoolDetachable(record: SpoolRecord, detachable: Boolean) = write {
        spoolRepository.updateDetachable(record.spool.id, detachable)
        "已将 ${record.number} 设为${if (detachable) "可拆" else "不可拆"}"
    }

    fun bindSpoolById(spool: SpoolRecord, itemId: String, ticketNo: String) = write {
        spoolRepository.bind(itemId, spool.spool.id)
        "已将 ${spool.number} 绑定到 $ticketNo"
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
        _state.update { it.copy(message = null) }
    }

    private fun postMessage(text: String) {
        _state.update { it.copy(message = text) }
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

    /** Run one serialized read, reporting database failures through the snackbar. */
    private fun launchRead(operation: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                readMutex.withLock { operation() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    private fun InventoryGroupSummaryRow.toUiGroup(
        items: List<InventoryItemEntity>,
        hasMoreItems: Boolean
    ): InventoryGroup = InventoryGroup(
        brandName = brandName,
        typeName = typeName,
        subtypeName = subtypeName,
        colorName = colorName,
        colorHex = colorHex,
        colorHexes = ColorSpec.fromItem(
            colorName = colorName,
            colorHexes = colorHexes,
            colorHex = colorHex
        ).hexes,
        unitWeightGrams = unitWeightGrams,
        rollCount = rollCount,
        remainingGrams = remainingGrams,
        items = items,
        hasMoreItems = hasMoreItems
    )

    private fun InventoryStatsRow.toUiStats(): InventoryStats = InventoryStats(
        rollCount = rollCount,
        remainingGrams = remainingGrams,
        estimatedValueCents = InventoryQueryRules.roundScaledToCents(scaledValueCents),
        typeCount = typeCount
    )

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
