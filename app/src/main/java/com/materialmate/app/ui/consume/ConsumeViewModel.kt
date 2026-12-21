@file:OptIn(ExperimentalCoroutinesApi::class)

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
import com.materialmate.app.data.repository.ConsumeFilter
import com.materialmate.app.data.repository.ConsumeDeletion
import com.materialmate.app.data.repository.ConsumeLogRow
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.ConsumeQuickOption
import com.materialmate.app.data.repository.ConsumeRollRow
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRequiredException
import com.materialmate.app.data.repository.StatsRepository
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 消耗页一级菜单直接展示全部消耗记录（不再只显示最近 3 条，也没有单独的只读「全部消耗」抽屉）。
 * 首次进入只加载最近 300 条；列表末尾可显式「加载更早的消耗」每次再取 300 条，避免默认读取全历史。
 */
const val CONSUME_PAGE_SIZE = 300
/** 快速选择候选首次只取 100 卷，用户可显式继续加载下一批。 */
const val CANDIDATE_PAGE_SIZE = 100
/** 绑定弹窗的已有空盘首次只取 20 个，用户可显式继续加载。 */
const val AVAILABLE_SPOOL_PAGE_SIZE = 20

/** 可登记消耗的一卷耗材（只取仍有剩余且未拆封 / 已使用的单卷）。 */
data class ConsumableRoll(
    val item: InventoryItemEntity,
    val spool: SpoolRecord? = null,
    val shortNumber: String = shortRollNumber(item.ticketNo),
    /**
     * 候选行由 SQL 一次 JOIN 得到的盘号；新读路径不再为候选构造完整料盘行。
     * [spool] 仅为兼容既有构造调用保留（生产查询不再填充它）。
     */
    val spoolNumber: String? = spool?.number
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
    val uneditableReason: String?,
    /** 列表滚动时直接读取预计算好的本地日期 / 时分 / 副标题，避免每行重组都做时区与字符串拼接。 */
    val displayDate: LocalDate = consumeRecordDay(log.occurredAt),
    val displayTime: String = formatConsumeHourMinute(log.occurredAt),
    val materialLine: String = listOfNotNull(
        shortNumber ?: "已删除",
        log.colorName.takeIf { it.isNotBlank() },
        spoolNumber
    ).joinToString(" · ")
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

/**
 * 确认删除一条消耗记录前的展示状态与库存影响预览（v5.2）。
 *
 * 删除口径：在用的卷（未拆封 / 已使用 / 已用尽，且未被废弃或散盘）会把这笔消耗的克数
 * 恢复到库存（整卷封顶，见 [remainingAfter]）；耗材已删除、已废弃或已散盘的记录只删除
 * 流水并更新统计，不改动库存。是否可调整与是否可恢复库存共用同一个判断（记录行可调整即
 * 表示该卷仍在用），避免两个入口给出相互矛盾的结果。
 */
data class DeleteConsumeUiState(
    val logId: Long,
    val itemId: String,
    val brandName: String,
    val typeName: String,
    val colorName: String,
    val hexes: List<String>,
    val shortNumber: String?,
    val spoolNumber: String?,
    val occurredAt: Long,
    val grams: Int,
    val currentRemaining: Int,
    val unitWeightGrams: Int,
    /** true：耗材仍存在且为在用状态，删除后会把克数恢复到该卷；false：只删除记录。 */
    val restoresStock: Boolean,
    /** 不恢复库存的原因（耗材已删除 / 耗材已废弃 / 耗材已散盘）；可恢复时为 null。 */
    val stockSkipReason: String?,
    val saving: Boolean = false
) {
    /** 删除后该卷的剩余克数（整卷封顶）；只删除记录时为 null。 */
    val remainingAfter: Int?
        get() = if (restoresStock) (currentRemaining + grams).coerceAtMost(unitWeightGrams) else null

    /** 实际能恢复到库存的克数（当前已是满卷时为 0）；只删除记录时为 null。 */
    val restoredGrams: Int?
        get() = remainingAfter?.let { (it - currentRemaining).coerceAtLeast(0) }

    val canConfirm: Boolean get() = !saving
}

data class ConsumeUiState(
    /** 一级菜单直接展示的全部消耗记录（有界分页：首次 300 条，可继续加载更早的）。 */
    val consumptions: List<ConsumptionRecord> = emptyList(),
    val totalConsumeCount: Int = 0,
    val addSheetOpen: Boolean = false,
    val pick: QuickPick = QuickPick(),
    val colorOptions: List<QuickOption> = emptyList(),
    val brandOptions: List<QuickOption> = emptyList(),
    val typeOptions: List<QuickOption> = emptyList(),
    val candidates: List<ConsumableRoll> = emptyList(),
    /** 当前条件命中的全部可消耗卷数（SQL COUNT，与已加载候选数独立）。 */
    val candidateTotal: Int = 0,
    val candidatesLoading: Boolean = false,
    val loadingMoreCandidates: Boolean = false,
    val addSelected: ConsumableRoll? = null,
    val addInput: String = "",
    val addSaving: Boolean = false,
    val adjust: AdjustConsumeUiState? = null,
    val delete: DeleteConsumeUiState? = null,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
    val availableSpoolTotal: Int = 0,
    val loadingMoreSpools: Boolean = false,
    val loadingMoreConsumptions: Boolean = false,
    val availableRollCount: Int = 0,
    /** 今天真实消耗克数与折合金额（usage_daily 当天聚合行；供顶部「今日消耗」看板使用）。 */
    val todayGrams: Long = 0,
    val todayCostCents: Long = 0,
    /** 首次有界快照尚未到达时为 false，用于区分加载中与真正空数据。 */
    val dataLoaded: Boolean = false,
    /** 添加抽屉打开后、针对抽屉的选项 / 候选快照已到达；抽屉关闭时为 false。 */
    val sheetDataLoaded: Boolean = false,
    val result: ConsumeResult? = null,
    val message: String? = null
) {
    val hasMoreConsumptions: Boolean get() = consumptions.size < totalConsumeCount
    val hasMoreCandidates: Boolean get() = candidates.size < candidateTotal
    val hasMoreAvailableSpools: Boolean get() = availableSpools.size < availableSpoolTotal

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

internal data class ConsumeDraft(
    val addSheetOpen: Boolean = false,
    val pick: QuickPick = QuickPick(),
    val addRollId: String? = null,
    /** 最近一次选中/自动命中的卷快照，用于在按 id 刷新的查询返回前立刻进入数量步骤。 */
    val pickedRoll: ConsumableRoll? = null,
    /** 仅由用户刚刚切换筛选条件置位；返回快速选择步骤不会再次自动命中。 */
    val pendingSingleMatch: Boolean = false,
    val addInput: String = "",
    val adjustLogId: Long? = null,
    val adjustInput: String = "",
    /** 非空表示正在确认删除这条消耗记录（底部确认弹窗由该值驱动）。 */
    val deleteLogId: Long? = null
)

internal data class ConsumeRuntime(
    val addSaving: Boolean = false,
    val adjustSaving: Boolean = false,
    val deleteSaving: Boolean = false,
    val result: ConsumeResult? = null,
    val resultSaving: Boolean = false,
    val message: String? = null
)

internal data class ConsumeLimits(
    val candidates: Int = CANDIDATE_PAGE_SIZE,
    val consumptions: Int = CONSUME_PAGE_SIZE,
    val spools: Int = AVAILABLE_SPOOL_PAGE_SIZE
)

internal data class ConsumeQueryKey(
    val pick: QuickPick,
    val addSheetOpen: Boolean,
    val addRollId: String?,
    val candidateLimit: Int,
    val logLimit: Int,
    val spoolLimit: Int
)

internal data class ConsumeSnapshot(
    val key: ConsumeQueryKey? = null,
    val loaded: Boolean = false,
    val availableRollCount: Int = 0,
    val colorOptions: List<QuickOption> = emptyList(),
    val brandOptions: List<QuickOption> = emptyList(),
    val typeOptions: List<QuickOption> = emptyList(),
    val candidateTotal: Int = 0,
    val candidates: List<ConsumableRoll> = emptyList(),
    val selectedRoll: ConsumableRoll? = null,
    val consumptions: List<ConsumptionRecord> = emptyList(),
    val totalConsumeCount: Int = 0,
    val todayGrams: Long = 0,
    val todayCostCents: Long = 0,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
    val availableSpoolTotal: Int = 0
)

private data class ConsumeAttempt(
    val roll: ConsumableRoll,
    val amount: Int
)

class ConsumeViewModel(
    private val inventoryRepository: InventoryRepository,
    private val queries: ConsumeQueryRepository,
    private val stats: StatsRepository
) : ViewModel() {

    private val draft = MutableStateFlow(ConsumeDraft())
    private val runtime = MutableStateFlow(ConsumeRuntime())
    private val limits = MutableStateFlow(ConsumeLimits())
    /** 顶部「今日消耗」看板的归属日期；跨天 / 返回前台时由 [refreshDate] 推进。 */
    private val today = MutableStateFlow(LocalDate.now())
    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt = _bindingPrompt.asStateFlow()
    private var pendingAttempt: ConsumeAttempt? = null

    /** 写成功后立即请求一次重读，作为触发器/失效跟踪之外的本地保险。 */
    private val localRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val queryKey: Flow<ConsumeQueryKey> = combine(draft, limits) { currentDraft, currentLimits ->
        ConsumeQueryKey(
            pick = currentDraft.pick,
            addSheetOpen = currentDraft.addSheetOpen,
            addRollId = currentDraft.addRollId,
            candidateLimit = currentLimits.candidates,
            logLimit = currentLimits.consumptions,
            spoolLimit = currentLimits.spools
        )
    }.distinctUntilChanged()

    /**
     * Revision triggers are the primary change signal. `localRefresh` covers
     * writes issued by this ViewModel; Room's spool-table invalidation (inside
     * [ConsumeQueryRepository.observeChanges]) covers spool-only writes.
     */
    private val refreshSignals: Flow<Unit> = merge(
        queries.observeChanges(),
        localRefresh
    ).onStart { emit(Unit) }

    // 只有 revision / 选择条件 / 分页上限变化才重新查询；State 只接收有界结果。
    private val snapshot: StateFlow<ConsumeSnapshot> = combine(refreshSignals, queryKey, today) { _, key, day -> key to day }
        .conflate()
        .mapLatest { (key, day) -> loadSnapshotOrFallback(key, day) }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ConsumeSnapshot()
        )

    val state: StateFlow<ConsumeUiState> = combine(snapshot, draft, runtime, limits) { currentSnapshot, currentDraft, currentRuntime, currentLimits ->
        buildConsumeUiState(currentSnapshot, currentDraft, currentRuntime, currentLimits)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ConsumeUiState()
    )

    // ---------- 添加消耗：颜色 / 品牌 / 种类快速选择 ----------

    fun openAdd() {
        draft.update {
            it.copy(
                addSheetOpen = true,
                pick = QuickPick(),
                addRollId = null,
                pickedRoll = null,
                pendingSingleMatch = false,
                addInput = ""
            )
        }
        limits.update { it.copy(candidates = CANDIDATE_PAGE_SIZE, spools = AVAILABLE_SPOOL_PAGE_SIZE) }
    }

    fun closeAdd() {
        if (runtime.value.addSaving) return
        draft.update {
            it.copy(
                addSheetOpen = false,
                pick = QuickPick(),
                addRollId = null,
                pickedRoll = null,
                pendingSingleMatch = false,
                addInput = ""
            )
        }
        limits.update { it.copy(candidates = CANDIDATE_PAGE_SIZE, spools = AVAILABLE_SPOOL_PAGE_SIZE) }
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
            it.copy(
                pick = QuickPick(),
                addRollId = null,
                pickedRoll = null,
                pendingSingleMatch = false,
                addInput = ""
            )
        }
        limits.update { it.copy(candidates = CANDIDATE_PAGE_SIZE) }
    }

    /**
     * 切换条件：始终回到第一页候选，并由 [loadSnapshot] 用 SQL COUNT 判断
     * 是否唯一命中。唯一命中时在同一次状态更新里写入所选卷与默认克数，
     * UI 仍然只播放一次 Pick → Amount 的 280ms 转场。
     */
    private fun applyPick(transform: (QuickPick) -> QuickPick) {
        val current = draft.value
        val newPick = transform(current.pick)
        draft.update {
            it.copy(
                pick = newPick,
                addRollId = null,
                pickedRoll = null,
                pendingSingleMatch = newPick.isActive,
                addInput = ""
            )
        }
        limits.update { it.copy(candidates = CANDIDATE_PAGE_SIZE) }
    }

    /** 条件命中多卷时，用户从当前已加载的候选里点选具体一卷。 */
    fun selectCandidate(roll: ConsumableRoll) {
        val current = snapshot.value.candidates.firstOrNull { it.item.id == roll.item.id } ?: return
        draft.update {
            it.copy(
                addRollId = current.item.id,
                pickedRoll = current,
                pendingSingleMatch = false,
                addInput = minOf(50, current.remainingGrams).toString()
            )
        }
    }

    /** 从数量步骤回到快速选择（保留已选条件；不会再次自动命中同一唯一卷）。 */
    fun clearPickedRoll() {
        draft.update { it.copy(addRollId = null, pickedRoll = null, pendingSingleMatch = false, addInput = "") }
    }

    fun loadMoreCandidates() {
        val current = draft.value
        if (!current.addSheetOpen || current.addRollId != null || !current.pick.isActive) return
        val latest = snapshot.value
        if (latest.loaded && latest.key != null && latest.key.pick == current.pick &&
            latest.key.addSheetOpen && latest.candidates.size >= latest.candidateTotal
        ) return
        limits.update { it.copy(candidates = it.candidates + CANDIDATE_PAGE_SIZE) }
    }

    fun loadMoreAvailableSpools() {
        val latest = snapshot.value
        if (latest.loaded && latest.availableSpools.size >= latest.availableSpoolTotal) return
        limits.update { it.copy(spools = it.spools + AVAILABLE_SPOOL_PAGE_SIZE) }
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
        val current = selectedRollForWrite() ?: return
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
                        logKind = ConsumptionKind.CONSUME,
                        expectedVersion = current.item.version
                    )
                    finishConsume(attempt, logId)
                    notifyChanged()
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
                    logKind = ConsumptionKind.CONSUME,
                    expectedVersion = attempt.roll.item.version
                )
                pendingAttempt = null
                _bindingPrompt.value = null
                finishConsume(attempt, logId)
                notifyChanged()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _bindingPrompt.value = prompt.copy(error = error.message ?: "绑定失败，请重试")
            }
        }
    }

    // ---------- 一级菜单的全部消耗记录 ----------

    /** Explicitly request one more page; the default page only loads the newest [CONSUME_PAGE_SIZE] rows. */
    fun loadMoreConsumptions() {
        val latest = snapshot.value
        if (latest.loaded && latest.consumptions.size >= latest.totalConsumeCount) return
        limits.update { it.copy(consumptions = it.consumptions + CONSUME_PAGE_SIZE) }
    }

    /** 刷新「今日消耗」的归属日期；跨天后会触发一次快照重读。 */
    fun refreshDate() {
        val now = LocalDate.now()
        if (today.value != now) today.value = now
    }

    // ---------- 调整消耗记录的数量 ----------

    fun openAdjust(logId: Long) {
        val record = snapshot.value.consumptions.firstOrNull { it.log.id == logId } ?: return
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
        val record = snapshot.value.consumptions.firstOrNull { it.log.id == logId } ?: return
        val item = record.item ?: return
        if (!record.editable || runtime.value.adjustSaving) return
        val bounds = consumeAdjustmentBounds(record.grams, item.remainingGrams, item.unitWeightGrams)
        val newGrams = currentDraft.adjustInput.toIntOrNull()?.takeIf { it in bounds.minGrams..bounds.maxGrams } ?: return
        if (newGrams == record.grams) return
        runtime.update { it.copy(adjustSaving = true) }
        viewModelScope.launch {
            try {
                val result = inventoryRepository.adjustConsume(
                    logId = logId,
                    newGrams = newGrams,
                    expectedVersion = item.version
                )
                draft.update { it.copy(adjustLogId = null, adjustInput = "") }
                notifyChanged()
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

    // ---------- 删除消耗记录（v5.2） ----------

    /** 打开删除确认弹窗；只接受当前列表中真实存在的记录。 */
    fun openDelete(logId: Long) {
        if (runtime.value.deleteSaving) return
        val record = snapshot.value.consumptions.firstOrNull { it.log.id == logId } ?: return
        draft.update { it.copy(deleteLogId = record.id) }
    }

    /** 保存中不允许关闭弹窗，避免写事务还在进行时目标被清空。 */
    fun closeDelete() {
        if (runtime.value.deleteSaving) return
        draft.update { if (it.deleteLogId == null) it else it.copy(deleteLogId = null) }
    }

    /**
     * 确认删除：仓库在同一事务里删流水、按需恢复库存并追加库存事件；成功后关闭弹窗、
     * 触发重读（今日消耗 / 列表 / 数据统计都会随 revision 刷新）并提示结果。
     */
    fun confirmDelete() {
        val logId = draft.value.deleteLogId ?: return
        val record = snapshot.value.consumptions.firstOrNull { it.log.id == logId } ?: return
        if (runtime.value.deleteSaving) return
        runtime.update { it.copy(deleteSaving = true) }
        viewModelScope.launch {
            try {
                val result = inventoryRepository.deleteConsume(
                    logId = logId,
                    expectedVersion = record.item?.version
                )
                draft.update { if (it.deleteLogId == logId) it.copy(deleteLogId = null) else it }
                notifyChanged()
                postMessage(consumeDeletionMessage(result))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("删除失败：${error.message ?: "请重试"}")
            } finally {
                runtime.update { it.copy(deleteSaving = false) }
            }
        }
    }

    // ---------- 撤回与提示 ----------

    /** 撤回刚刚的消耗：删除对应流水、恢复克数和状态。 */
    fun undoLastConsume(current: ConsumeResult? = runtime.value.result) {
        if (current == null) return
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
                notifyChanged()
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

    /**
     * Moves the one-shot "undo" receipt out of long-lived state before the
     * Snackbar is shown. Leaving the screen therefore cannot replay an old
     * undo action when the user comes back.
     */
    fun takeResultForDisplay(): ConsumeResult? {
        val current = runtime.value.result ?: return null
        runtime.update { it.copy(result = null) }
        return current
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
                pickedRoll = null,
                pendingSingleMatch = false,
                addInput = ""
            )
        }
        limits.update { it.copy(candidates = CANDIDATE_PAGE_SIZE, spools = AVAILABLE_SPOOL_PAGE_SIZE) }
    }

    private fun postMessage(text: String) {
        runtime.update { it.copy(message = text) }
    }

    private fun notifyChanged() {
        localRefresh.tryEmit(Unit)
    }

    /**
     * 写操作使用的当前卷：优先采用按 id 重新查询到的新快照（版本/余量最新），
     * 在它返回之前才退回用户刚点选时的快照，保持交互即时。
     */
    private fun selectedRollForWrite(): ConsumableRoll? {
        val current = draft.value
        val id = current.addRollId ?: return null
        val latest = snapshot.value
        return if (latest.key?.addRollId == id) latest.selectedRoll
        else current.pickedRoll?.takeIf { it.item.id == id }
    }

    private suspend fun loadSnapshotOrFallback(key: ConsumeQueryKey, day: LocalDate): ConsumeSnapshot = try {
        loadSnapshot(key, day)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        postMessage("读取消耗数据失败：${error.message ?: "数据库异常"}")
        ConsumeSnapshot(key = key, loaded = true)
    }

    private suspend fun loadSnapshot(key: ConsumeQueryKey, day: LocalDate): ConsumeSnapshot {
        val filter = key.pick.toFilter()
        val sheetOpen = key.addSheetOpen
        val pickStep = sheetOpen && key.addRollId == null
        val bindingPromptOpen = _bindingPrompt.value != null
        return coroutineScope {
            // 一级菜单的主数据始终需要，先并行发起；添加抽屉打开时才加载
            // 快速选择选项 / 候选 / 料盘字典，抽屉关闭时避免每次刷新都白跑
            // 这些聚合与列表查询。
            val countDeferred = async { queries.consumeLogCount() }
            val logsDeferred = async {
                queries.recentConsumptions(key.logLimit).map { it.toConsumptionRecord() }
            }
            // 今日消耗与数据页的消耗趋势共用 usage_daily 的当天聚合行（不是按列表里已加载的页求和）。
            val todayDeferred = async { stats.loadTodayUsage(day) }
            val selectedDeferred = key.addRollId?.let { id ->
                async { queries.findConsumableRoll(id)?.toConsumableRoll() }
            }
            val sheetDeferred = if (sheetOpen || bindingPromptOpen) async {
                coroutineScope {
                    val availableRollCountD = async { queries.consumableRollCount() }
                    val colorOptionsD = async { queries.colorOptions(filter).map { it.toUiOption() } }
                    val brandOptionsD = async { queries.brandOptions(filter).map { it.toUiOption() } }
                    val typeOptionsD = async { queries.typeOptions(filter).map { it.toUiOption() } }
                    val candidateActive = pickStep && filter.isActive
                    val candidateTotalD = if (candidateActive) {
                        async { queries.countCandidates(filter) }
                    } else null
                    val candidatesD = if (candidateActive) {
                        async {
                            val total = candidateTotalD!!.await()
                            if (total > 0) {
                                queries.candidateRolls(filter, key.candidateLimit).map { it.toConsumableRoll() }
                            } else {
                                emptyList()
                            }
                        }
                    } else null
                    val spoolTypesD = async { queries.spoolTypes() }
                    val availableSpoolTotalD = async { queries.availableSpoolCount() }
                    val availableSpoolsD = async {
                        val total = availableSpoolTotalD.await()
                        if (total > 0) queries.availableSpools(key.spoolLimit) else emptyList()
                    }
                    SheetSnapshot(
                        availableRollCount = availableRollCountD.await(),
                        colorOptions = colorOptionsD.await(),
                        brandOptions = brandOptionsD.await(),
                        typeOptions = typeOptionsD.await(),
                        candidateTotal = candidateTotalD?.await() ?: 0,
                        candidates = candidatesD?.await().orEmpty(),
                        spoolTypes = spoolTypesD.await(),
                        availableSpools = availableSpoolsD.await(),
                        availableSpoolTotal = availableSpoolTotalD.await()
                    )
                }
            } else null

            val totalConsumeCount = countDeferred.await()
            val consumptions = logsDeferred.await()
            val todayUsage = todayDeferred.await()
            val selected = selectedDeferred?.await()
            val sheet = sheetDeferred?.await()
            val availableRollCount = sheet?.availableRollCount ?: 0
            val colorOptions = sheet?.colorOptions.orEmpty()
            val brandOptions = sheet?.brandOptions.orEmpty()
            val typeOptions = sheet?.typeOptions.orEmpty()
            val candidateTotal = sheet?.candidateTotal ?: 0
            val candidates = sheet?.candidates.orEmpty()
            val spoolTypes = sheet?.spoolTypes.orEmpty()
            val availableSpools = sheet?.availableSpools.orEmpty()
            val availableSpoolTotal = sheet?.availableSpoolTotal ?: 0
            val loaded = ConsumeSnapshot(
                key = key,
                loaded = true,
                availableRollCount = availableRollCount,
                colorOptions = colorOptions,
                brandOptions = brandOptions,
                typeOptions = typeOptions,
                candidateTotal = candidateTotal,
                candidates = candidates,
                selectedRoll = selected,
                consumptions = consumptions,
                totalConsumeCount = totalConsumeCount,
                todayGrams = todayUsage.grams,
                todayCostCents = todayUsage.costCents,
                spoolTypes = spoolTypes,
                availableSpools = availableSpools,
                availableSpoolTotal = availableSpoolTotal
            )
            if (key.addSheetOpen) {
                if (key.addRollId == null && filter.isActive) {
                    // 唯一命中只由 SQL COUNT 决定；在草稿仍处于同一筛选时原子写入所选卷。
                    draft.update { it.afterCandidateLoad(key, candidateTotal, candidates) }
                }
                if (key.addRollId != null && selected == null) {
                    // 所选卷已被消耗/删除/不再可消耗：退回快速选择，不保留失效选择。
                    draft.update { current ->
                        if (current.addRollId == key.addRollId) {
                            current.copy(addRollId = null, pickedRoll = null, pendingSingleMatch = false, addInput = "")
                        } else current
                    }
                }
            }
            loaded
        }
    }

    private data class SheetSnapshot(
        val availableRollCount: Int,
        val colorOptions: List<QuickOption>,
        val brandOptions: List<QuickOption>,
        val typeOptions: List<QuickOption>,
        val candidateTotal: Int,
        val candidates: List<ConsumableRoll>,
        val spoolTypes: List<SpoolTypeEntity>,
        val availableSpools: List<SpoolRecord>,
        val availableSpoolTotal: Int
    )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ConsumeViewModel(
                    inventoryRepository = container.inventoryRepository,
                    queries = container.consumeQueryRepository,
                    stats = container.statsRepository
                )
            }
        }
    }
}

/**
 * Pure single-match decision after a candidate page for [key] was loaded.
 * Only a filter toggle arms [ConsumeDraft.pendingSingleMatch]; returning from
 * the amount step deliberately leaves it disarmed so 「更换耗材」 can keep the
 * conditions without bouncing straight back to the amount step.
 */
internal fun ConsumeDraft.afterCandidateLoad(
    key: ConsumeQueryKey,
    candidateTotal: Int,
    candidates: List<ConsumableRoll>
): ConsumeDraft {
    if (!addSheetOpen || addRollId != null || key.addRollId != null || pick != key.pick) return this
    if (!pendingSingleMatch) return this
    if (candidateTotal == 1 && candidates.size == 1) {
        val single = candidates.first()
        return copy(
            addRollId = single.item.id,
            pickedRoll = single,
            pendingSingleMatch = false,
            addInput = minOf(50, single.remainingGrams).toString()
        )
    }
    return copy(pendingSingleMatch = false)
}

internal fun buildConsumeUiState(
    snapshot: ConsumeSnapshot,
    draft: ConsumeDraft,
    runtime: ConsumeRuntime,
    limits: ConsumeLimits
): ConsumeUiState {
    val pick = draft.pick
    val key = snapshot.key
    // 快速选项与候选只在「快速选择」步骤展示：数量步骤、关闭抽屉后都不重复暴露。
    val onPickStep = draft.addSheetOpen && draft.addRollId == null
    val pickDataReady = snapshot.loaded && key != null && key.addSheetOpen &&
        key.addRollId == null && key.pick == pick
    val adjustRecord = draft.adjustLogId?.let { id -> snapshot.consumptions.firstOrNull { it.log.id == id } }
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
    val selected = when {
        draft.addRollId == null -> null
        key?.addRollId == draft.addRollId -> snapshot.selectedRoll
        else -> draft.pickedRoll?.takeIf { it.item.id == draft.addRollId }
    }
    val deleteRecord = draft.deleteLogId?.let { id -> snapshot.consumptions.firstOrNull { it.log.id == id } }
    val delete = deleteRecord?.let { record ->
        val item = record.item
        DeleteConsumeUiState(
            logId = record.id,
            itemId = record.log.itemId,
            brandName = record.brandName,
            typeName = record.typeName,
            colorName = record.colorName,
            hexes = record.hexes,
            shortNumber = record.shortNumber,
            spoolNumber = record.spoolNumber,
            occurredAt = record.occurredAt,
            grams = record.grams,
            currentRemaining = item?.remainingGrams ?: 0,
            unitWeightGrams = item?.unitWeightGrams ?: 0,
            restoresStock = record.editable,
            stockSkipReason = if (record.editable) null else record.uneditableReason ?: "耗材已不可恢复库存",
            saving = runtime.deleteSaving
        )
    }
    val candidates = if (onPickStep && pickDataReady) snapshot.candidates else emptyList()
    val candidateTotal = if (onPickStep && pickDataReady) snapshot.candidateTotal else 0
    return ConsumeUiState(
        consumptions = snapshot.consumptions,
        totalConsumeCount = snapshot.totalConsumeCount,
        addSheetOpen = draft.addSheetOpen,
        pick = pick,
        // 选项在切换筛选后、快照返回前短暂保留上一帧以避免面板闪空；候选则严格按当前条件对齐。
        colorOptions = if (onPickStep && snapshot.loaded) snapshot.colorOptions else emptyList(),
        brandOptions = if (onPickStep && snapshot.loaded) snapshot.brandOptions else emptyList(),
        typeOptions = if (onPickStep && snapshot.loaded) snapshot.typeOptions else emptyList(),
        candidates = candidates,
        candidateTotal = candidateTotal,
        candidatesLoading = onPickStep && pick.isActive && !pickDataReady,
        loadingMoreCandidates = onPickStep && pick.isActive && pickDataReady &&
            key.candidateLimit < limits.candidates,
        addSelected = selected,
        addInput = draft.addInput,
        addSaving = runtime.addSaving,
        adjust = adjust,
        delete = delete,
        spoolTypes = snapshot.spoolTypes,
        availableSpools = snapshot.availableSpools,
        availableSpoolTotal = snapshot.availableSpoolTotal,
        loadingMoreSpools = snapshot.loaded && key != null && key.spoolLimit < limits.spools,
        loadingMoreConsumptions = snapshot.loaded && key != null && key.logLimit < limits.consumptions,
        availableRollCount = snapshot.availableRollCount,
        todayGrams = snapshot.todayGrams,
        todayCostCents = snapshot.todayCostCents,
        dataLoaded = snapshot.loaded,
        sheetDataLoaded = snapshot.loaded && key != null && key.addSheetOpen,
        result = runtime.result,
        message = runtime.message
    )
}

/** 删除成功后的 Snackbar 文案：区分真正恢复了库存、满卷无变化与仅删记录三种情况。 */
internal fun consumeDeletionMessage(deletion: ConsumeDeletion): String = when {
    deletion.stockRestored && deletion.restoredGrams > 0 ->
        "已删除消耗记录 · 恢复 ${deletion.restoredGrams} g，剩余 ${deletion.newRemaining} g"
    deletion.stockRestored -> "已删除消耗记录 · 该卷已是满卷，库存未变化"
    else -> "已删除消耗记录 · 未改动库存"
}

private fun QuickPick.toFilter(): ConsumeFilter = ConsumeFilter(color = color, brand = brand, typeName = typeName)

private fun ConsumeQuickOption.toUiOption(): QuickOption = QuickOption(label = label, count = count, hexes = hexes)

private fun ConsumeRollRow.toConsumableRoll(): ConsumableRoll = ConsumableRoll(
    item = item,
    spool = null,
    shortNumber = shortRollNumber(item.ticketNo),
    spoolNumber = spoolNumber
)

private fun ConsumeLogRow.toConsumptionRecord(): ConsumptionRecord {
    val item = item
    val status = item?.let { MaterialStatus.fromStorage(it.status) }
    val hexes = item?.let { ColorSpec.fromItem(it.colorName, it.colorHexes, it.colorHex).hexes }.orEmpty()
    return ConsumptionRecord(
        log = log,
        item = item,
        spoolNumber = if (item != null) spoolNumber else null,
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
