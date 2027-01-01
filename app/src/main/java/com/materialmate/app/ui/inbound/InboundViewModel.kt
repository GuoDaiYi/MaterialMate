package com.materialmate.app.ui.inbound

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.AvailableSpool
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InboundQueryRepository
import com.materialmate.app.data.repository.InboundSpoolRules
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.scale.ScaleClient
import com.materialmate.app.data.scale.ScaleLiveState
import com.materialmate.app.data.scale.ScalePreferencesRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorPick
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.InboundGrossWeighResult
import com.materialmate.app.domain.MaterialRules
import com.materialmate.app.domain.PriceMath
import com.materialmate.app.domain.ScaleWeightMath
import com.materialmate.app.domain.WeightInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

data class Dictionaries(
    val brands: List<BrandEntity> = emptyList(),
    val types: List<MaterialTypeEntity> = emptyList(),
    val subtypes: List<MaterialSubtypeEntity> = emptyList(),
    val colors: List<ColorLabelEntity> = emptyList(),
    val weights: List<WeightPresetEntity> = emptyList()
)

enum class PriceField { UNIT, TOTAL }

data class ConfirmPayload(
    val brandName: String,
    val brandCode: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorCode: String,
    val colorHex: String,
    val colorHexes: String,
    val unitWeightGrams: Int,
    val rolls: Int,
    val unitPriceCents: Int,
    val totalPriceCents: Long,
    val inboundDate: String,
    val note: String,
    val spoolAssignments: List<SpoolAssignment>,
    val inboundGrossGrams: Int? = null,
    val derivedTareGrams: Int? = null
)

data class InboundUiState(
    val dictionaries: Dictionaries = Dictionaries(),
    val selectedBrandId: Long? = null,
    val selectedTypeId: Long? = null,
    val selectedSubtypeId: Long? = null,
    val selectedColors: List<ColorPick> = emptyList(),
    val selectedWeightId: Long? = null,
    /** 入库时自定义的单卷重量（克）；非空时覆盖字典选中的重量，且不写入字典。 */
    val customWeightGrams: Int? = null,
    /** 入库整盘毛重（耗材 + 料盘，克）；选填，可直接从蓝牙称采纳并自动推算空盘皮重。 */
    val inboundGrossInput: String = "",
    /** 当前蓝牙智能称实时状态（用于入库页一键采纳整盘毛重）。 */
    val scaleLive: ScaleLiveState = ScaleLiveState(),
    val rollsInput: String = "1",
    val unitPriceInput: String = "",
    val totalPriceInput: String = "",
    val lastEditedPrice: PriceField? = null,
    val note: String = "",
    val message: String? = null,
    val confirmPayload: ConfirmPayload? = null,
    val isSaving: Boolean = false,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val spoolAssignments: List<SpoolAssignment> = listOf(SpoolAssignment.None),
    /** Only the loaded keyset pages of idle, non-exhausted spools for the picker. */
    val available: InboundAvailableSpools = InboundAvailableSpools(),
    /** Fresh lightweight rows of the existing spools already assigned to this draft. */
    val assignedSpools: Map<Long, AvailableSpool> = emptyMap(),
    /** Existing spool highlighted in the currently open assignment dialog. */
    val pickerSelectedSpool: AvailableSpool? = null
) {
    val selectedBrand: BrandEntity?
        get() = dictionaries.brands.firstOrNull { it.id == selectedBrandId }

    val selectedType: MaterialTypeEntity?
        get() = dictionaries.types.firstOrNull { it.id == selectedTypeId }

    val selectedSubtype: MaterialSubtypeEntity?
        get() = dictionaries.subtypes.firstOrNull { it.id == selectedSubtypeId }

    // 摘要卡与库存标题沿用「种类-子项」的组合展示，例如 PLA-Silk
    val typeLabel: String?
        get() = selectedType?.let { type ->
            selectedSubtype?.let { "${type.name}-${it.name}" } ?: type.name
        }

    // 只有丝绸料（Silk）支持 1–3 个颜色，其余子项仍是单选
    val allowsMultipleColors: Boolean
        get() = selectedSubtype?.let { MaterialRules.allowsMultipleColors(it.name) } == true

    val maxColors: Int
        get() = selectedSubtype?.let { MaterialRules.maxColors(it.name) } ?: 1

    val colorSpec: ColorSpec?
        get() = selectedColors.takeIf { it.isNotEmpty() }?.let { ColorSpec.ofPicks(it) }

    val selectedWeight: WeightPresetEntity?
        get() = dictionaries.weights.firstOrNull { it.id == selectedWeightId }

    /** 当前生效的单卷重量：自定义重量优先，其次才是字典预设。 */
    val selectedWeightGrams: Int?
        get() = customWeightGrams ?: selectedWeight?.grams

    /** 入库整盘毛重与自动推算皮重结果；未填写时为 null（按纯手动入库处理）。 */
    val inboundGrossResult: InboundGrossWeighResult?
        get() {
            val gross = inboundGrossInput.trim().toIntOrNull() ?: return null
            val net = selectedWeightGrams ?: return null
            return ScaleWeightMath.computeInboundGross(grossGrams = gross, nominalNetGrams = net)
        }

    val inboundGrossError: Boolean
        get() = inboundGrossInput.isNotBlank() && inboundGrossResult?.valid != true

    val effectiveRolls: Int
        get() {
            val value = parsedRolls ?: return 1
            return value.coerceIn(BigDecimal.ONE, BigDecimal.valueOf(99))
                .setScale(0, RoundingMode.HALF_UP).toInt()
        }

    private val parsedRolls: BigDecimal?
        get() = rollsInput.trim().takeIf { text -> text.all { it.isDigit() || it == '.' } }
            ?.toBigDecimalOrNull()

    val rollsError: String?
        get() {
            val text = rollsInput.trim()
            if (text.isEmpty()) return null
            val value = parsedRolls ?: return "请输入正确的卷数"
            if (value.stripTrailingZeros().scale() > 0) return "卷数必须为整数"
            return if (value in BigDecimal.ONE..BigDecimal.valueOf(99)) null else "卷数需在 1–99 之间"
        }

    val unitPriceError: Boolean
        get() = lastEditedPrice == PriceField.UNIT && PriceMath.parseInputToCents(unitPriceInput) == null

    val totalPriceError: Boolean
        get() = lastEditedPrice == PriceField.TOTAL && parsedTotalPrice == null

    internal val parsedTotalPrice: Long?
        get() = PriceMath.parseTotalInputToCents(totalPriceInput)
            ?.takeIf { it <= PriceMath.totalFromUnit(Int.MAX_VALUE, effectiveRolls) }

    val totalWeightGrams: Int
        get() = (selectedWeightGrams ?: 0) * effectiveRolls

    val totalPriceCents: Long
        get() = when (lastEditedPrice) {
            PriceField.UNIT -> PriceMath.totalFromUnit(
                PriceMath.parseInputToCents(unitPriceInput) ?: 0, effectiveRolls
            )
            PriceField.TOTAL -> parsedTotalPrice ?: 0L
            null -> 0L
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class InboundViewModel(
    private val inventoryRepository: InventoryRepository,
    private val dictionaryRepository: DictionaryRepository,
    private val spoolRepository: SpoolRepository,
    private val queries: InboundQueryRepository,
    private val scaleClient: ScaleClient? = null,
    private val scalePreferences: ScalePreferencesRepository? = null
) : ViewModel() {

    private val _state = MutableStateFlow(InboundUiState())
    val state: StateFlow<InboundUiState> = _state.asStateFlow()
    // Inbound is kept alive by the Activity; only observe dictionaries and
    // spools while the inbound screen actually has a subscriber.
    private val active = _state.subscriptionCount.map { it > 0 }.distinctUntilChanged()
    // Serialises every available-spool query/refresh so a slow page can never
    // overwrite a newer search or an older refresh can revive a bound spool.
    private val readMutex = Mutex()
    // Incremented whenever the picker query is reset or edited; stale loads drop.
    private val spoolEpoch = AtomicLong(0)
    // Local kick after writes, as a prompt supplement to the SQLite triggers.
    private val localRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    init {
        // Observe live BLE scale state while the inbound screen is active so users can
        // weigh full spools (filament + spool) at check-in with one tap.
        if (scaleClient != null) {
            viewModelScope.launch {
                active.flatMapLatest { activeNow ->
                    if (!activeNow) emptyFlow() else scaleClient.state
                }.collect { live ->
                    _state.update { it.copy(scaleLive = live) }
                }
            }
        }
        // Available spools: data_revision-driven keyset pages only. The whole
        // spool table is never observed or filtered in memory.
        viewModelScope.launch {
            active.flatMapLatest { activeNow ->
                if (!activeNow) {
                    emptyFlow()
                } else {
                    merge(queries.observeChanges(), localRefresh).onStart { emit(Unit) }
                }
            }
                .conflate()
                .collect { refreshAvailableSpools() }
        }
        // The spool-type dictionary is small and stays observed as before.
        viewModelScope.launch {
            active.flatMapLatest { activeNow ->
                if (!activeNow) {
                    emptyFlow()
                } else {
                    spoolRepository.types.catch {
                        postMessage("读取料盘种类失败：${it.message ?: "数据库异常"}")
                        emit(emptyList())
                    }
                }
            }
                .collect { types ->
                    _state.update { it.copy(spoolTypes = types) }
                }
        }
        viewModelScope.launch {
            active.flatMapLatest { activeNow ->
                if (!activeNow) {
                    emptyFlow()
                } else {
                    combine(
                        dictionaryRepository.brands,
                        dictionaryRepository.types,
                        dictionaryRepository.subtypes,
                        dictionaryRepository.colors,
                        dictionaryRepository.weights
                    ) { brands, types, subtypes, colors, weights ->
                        Dictionaries(brands, types, subtypes, colors, weights)
                    }
                        // 字典观察流异常不能杀掉整个进程，降级为空字典并提示用户
                        .catch { error ->
                            postMessage("读取字典失败：${error.message ?: "数据库异常"}")
                            emit(Dictionaries())
                        }
                }
            }
                .collect { dictionaries ->
                _state.update { current ->
                    // 自定义重量生效时不要再回落到字典默认值，否则切换标签 / 字典刷新会丢掉草稿
                    val resolvedWeightId = if (current.customWeightGrams != null) {
                        null
                    } else {
                        current.selectedWeightId
                            ?.takeIf { id -> dictionaries.weights.any { it.id == id } }
                            ?: defaultWeightId(dictionaries)
                    }
                    current.copy(
                        dictionaries = dictionaries,
                        selectedSubtypeId = current.selectedSubtypeId
                            ?.takeIf { id -> dictionaries.subtypes.any { it.id == id } }
                            ?: defaultSubtypeId(dictionaries),
                        selectedWeightId = resolvedWeightId
                    )
                }
            }
        }
    }

    fun onBrandSelected(id: Long) = _state.update { it.copy(selectedBrandId = id) }

    fun onTypeSelected(id: Long) = _state.update { it.copy(selectedTypeId = id) }

    fun onSubtypeSelected(id: Long) = _state.update { state ->
        val next = state.copy(selectedSubtypeId = id)
        // 从 Silk 切到其它子项时多选不再合法，只保留第一个颜色
        if (next.allowsMultipleColors) next else next.copy(selectedColors = next.selectedColors.take(1))
    }

    fun onColorsChanged(picks: List<ColorPick>) {
        val distinct = picks.distinctBy { it.name }
        val limit = _state.value.maxColors
        if (distinct.size > limit) {
            postMessage("当前耗材最多选择 $limit 个颜色，已保留前 $limit 个")
        }
        _state.update { state ->
        // 颜色之间没有顺序含义，统一按字典顺序落库：同一组颜色的名称、单号代号、分组才会稳定
        val dictionaryOrder = state.dictionaries.colors
            .mapIndexed { index, color -> color.name to index }
            .toMap()
        val sorted = distinct
            .sortedBy { dictionaryOrder[it.name] ?: Int.MAX_VALUE }
            .take(state.maxColors)
        state.copy(selectedColors = sorted)
        }
    }

    fun onWeightSelected(id: Long) =
        _state.update { it.copy(selectedWeightId = id, customWeightGrams = null) }

    /**
     * 应用入库时自定义的单卷重量。与字典预设克数相同时直接选中该预设，
     * 否则只在当前草稿内生效（不写库，下次进入入库页回到默认 1 kg）。
     */
    fun onCustomWeightSelected(grams: Int) = _state.update { state ->
        if (!WeightInput.isAllowed(grams)) {
            return@update state.copy(message = "自定义单卷重量需在 ${WeightInput.RANGE_HINT} kg 之间")
        }
        val preset = state.dictionaries.weights.firstOrNull { it.grams == grams }
        if (preset != null) {
            state.copy(selectedWeightId = preset.id, customWeightGrams = null)
        } else {
            state.copy(selectedWeightId = null, customWeightGrams = grams)
        }
    }

    fun onRollsChange(input: String) {
        _state.update { state ->
            state.copy(rollsInput = input.take(32)).recalculated().resizeSpoolAssignments()
        }
    }

    fun onRollsStep(delta: Int) {
        _state.update { state ->
            val next = if (state.rollsInput.isBlank()) {
                // 尚未输入时：加号直接落到最小合法值 1（而不是按默认值 1 再加到 2）；
                // 减号没有可减的量，保持为空
                if (delta > 0) 1 else null
            } else {
                (state.effectiveRolls + delta).coerceIn(1, 99)
            }
            if (next == null) state else state.copy(rollsInput = next.toString()).recalculated().resizeSpoolAssignments()
        }
    }

    fun onUnitPriceChange(input: String) {
        _state.update {
            it.copy(
                unitPriceInput = input.take(32),
                lastEditedPrice = PriceField.UNIT
            ).recalculated()
        }
    }

    fun onTotalPriceChange(input: String) {
        _state.update {
            it.copy(
                totalPriceInput = input.take(32),
                lastEditedPrice = PriceField.TOTAL
            ).recalculated()
        }
    }

    fun onNoteChange(value: String) = _state.update { it.copy(note = value.take(100)) }

    fun onInboundGrossChange(raw: String) {
        val digits = raw.filter(Char::isDigit).take(5)
        _state.update { it.copy(inboundGrossInput = digits) }
    }

    fun applyLiveScaleGross() {
        val gross = _state.value.scaleLive.grossGrams ?: return
        if (gross <= 0) {
            postMessage("请先将完整耗材（含料盘）放到蓝牙称上")
            return
        }
        _state.update { it.copy(inboundGrossInput = gross.toString()) }
    }

    fun onSpoolAssignmentsChange(assignments: List<SpoolAssignment>) = _state.update { current ->
        if (assignments.size != current.effectiveRolls) {
            current
        } else {
            val needed = assignments.filterIsInstance<SpoolAssignment.Existing>().mapTo(HashSet()) { it.spoolId }
            val known = buildMap {
                current.assignedSpools.forEach { (id, spool) -> if (id in needed) put(id, spool) }
                current.available.spools.forEach { if (it.id in needed) put(it.id, it) }
                current.pickerSelectedSpool?.takeIf { it.id in needed }?.let { put(it.id, it) }
            }
            current.copy(
                spoolAssignments = assignments,
                assignedSpools = known,
                pickerSelectedSpool = null
            )
        }
    }

    // ------------------------------------------------------------------
    // Available-spool picker: bounded SQL pages, literal search, load more
    // ------------------------------------------------------------------

    /** The "配置料盘" dialog opened: start from an unfiltered first page. */
    fun onSpoolPickerOpened() {
        val current = _state.value.available
        if (current.loaded && current.query.isEmpty()) {
            // Reuse the already loaded rows and refresh them quietly in the background.
            launchSpoolRefresh()
            return
        }
        spoolEpoch.incrementAndGet()
        _state.update { it.copy(available = it.available.startQuery("")) }
        launchSpoolQuery("", spoolEpoch.get())
    }

    /** The "配置料盘" dialog closed: the transient picker highlight is no longer needed. */
    fun onSpoolPickerDismissed() = _state.update { it.copy(pickerSelectedSpool = null) }

    /** Search text in the picker changed: restart the SQL query from page one. */
    fun onAvailableSpoolQueryChange(value: String) {
        val query = value.take(InboundSpoolRules.QUERY_MAX_LENGTH)
        if (query == _state.value.available.query) return
        spoolEpoch.incrementAndGet()
        _state.update { it.copy(available = it.available.startQuery(query)) }
        launchSpoolQuery(query, spoolEpoch.get())
    }

    /** "加载更多可用料盘": fetch the next keyset page strictly after the last loaded id. */
    fun loadMoreAvailableSpools() {
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    val current = _state.value.available
                    if (!InboundSpoolRules.canLoadMore(
                            loaded = current.loaded,
                            loading = current.loading,
                            loadingMore = current.loadingMore,
                            loadedCount = current.spools.size,
                            total = current.total
                        )
                    ) return@withLock
                    val lastId = current.spools.lastOrNull()?.id ?: return@withLock
                    val query = current.query
                    val epoch = spoolEpoch.get()
                    _state.update { it.copy(available = it.available.copy(loadingMore = true)) }
                    try {
                        val page = queries.availableSpoolPage(
                            query = query,
                            afterId = lastId,
                            limit = InboundSpoolRules.PAGE_SIZE
                        )
                        _state.update { state ->
                            val latest = state.available
                            if (spoolEpoch.get() != epoch || latest.query != query) state
                            else state.copy(available = latest.moreLoaded(page))
                        }
                    } finally {
                        _state.update { state ->
                            if (state.available.loadingMore) {
                                state.copy(available = state.available.copy(loadingMore = false))
                            } else state
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    /** Retry the first page after an initial picker load failed. */
    fun retryAvailableSpools() {
        _state.update { it.copy(available = it.available.copy(failed = false, loading = true)) }
        launchSpoolRefresh()
    }

    /** The assignment dialog highlighted or cleared one existing spool. */
    fun onPickerSpoolSelected(spool: AvailableSpool?) {
        _state.update { it.copy(pickerSelectedSpool = spool) }
    }

    private fun launchSpoolQuery(query: String, epoch: Long) {
        viewModelScope.launch {
            try {
                readMutex.withLock {
                    if (spoolEpoch.get() != epoch) return@withLock
                    val page = queries.availableSpoolPage(
                        query = query,
                        afterId = null,
                        limit = InboundSpoolRules.PAGE_SIZE
                    )
                    if (spoolEpoch.get() != epoch) return@withLock
                    _state.update { state ->
                        if (state.available.query != query) state
                        else state.copy(available = state.available.firstPageLoaded(page, query))
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (spoolEpoch.get() == epoch) {
                    _state.update { it.copy(available = it.available.failed()) }
                    postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
                }
            }
        }
    }

    private fun launchSpoolRefresh() {
        viewModelScope.launch { refreshAvailableSpools() }
    }

    /**
     * Reloads the already-loaded prefix for the active query (at least one
     * page) and re-validates every existing spool referenced by the draft.
     * Rows that are bound, exhausted or deleted are dropped from both maps so
     * the form can reject them with "部分料盘已不可用，请重新配置".
     */
    private suspend fun refreshAvailableSpools() {
        readMutex.withLock {
            val current = _state.value.available
            val query = current.query
            val limit = InboundSpoolRules.refreshLimit(if (current.loaded) current.spools.size else 0)
            if (!current.loaded) {
                _state.update { it.copy(available = it.available.copy(loading = true, failed = false)) }
            }
            try {
                val page = queries.availableSpoolPage(query = query, afterId = null, limit = limit)
                val snapshot = _state.value
                val referenced = buildSet {
                    snapshot.spoolAssignments.forEach { assignment ->
                        if (assignment is SpoolAssignment.Existing) add(assignment.spoolId)
                    }
                    snapshot.pickerSelectedSpool?.let { add(it.id) }
                }
                val fresh = if (referenced.isEmpty()) emptyMap()
                else queries.availableSpoolsByIds(referenced).associateBy { it.id }
                _state.update { state ->
                    val assigned = buildMap {
                        state.spoolAssignments.forEach { assignment ->
                            if (assignment is SpoolAssignment.Existing) {
                                val id = assignment.spoolId
                                // Selections added while this refresh was in flight were not
                                // part of `referenced`; keep their already validated row.
                                val record = if (id in referenced) fresh[id] else state.assignedSpools[id]
                                if (record != null) put(id, record)
                            }
                        }
                    }
                    val pick = state.pickerSelectedSpool?.let { selected ->
                        if (selected.id in referenced) fresh[selected.id] else selected
                    }
                    if (state.available.query != query) {
                        // A newer search reset the list while this refresh was running;
                        // its own first-page load owns the list, but the draft validation
                        // maps above are still fresh and must be kept.
                        state.copy(assignedSpools = assigned, pickerSelectedSpool = pick)
                    } else {
                        state.copy(
                            available = state.available.refreshed(page),
                            assignedSpools = assigned,
                            pickerSelectedSpool = pick
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(available = it.available.failed()) }
                postMessage("读取料盘失败：${error.message ?: "数据库异常"}")
            }
        }
    }

    fun requestConfirm() {
        val current = _state.value
        val brand = current.selectedBrand ?: return postMessage("请先选择品牌")
        val type = current.selectedType ?: return postMessage("请先选择种类")
        val subtype = current.selectedSubtype ?: return postMessage("请先选择子项")
        val colorSpec = current.colorSpec ?: return postMessage("请先选择颜色")
        val weightGrams = current.selectedWeightGrams ?: return postMessage("请先选择单卷重量")

        if (current.rollsInput.isBlank()) return postMessage("请填写卷数")
        current.rollsError?.let { return postMessage(it) }
        if (current.unitPriceError || current.totalPriceError) {
            return postMessage("请检查价格输入，金额需为有效数字")
        }
        if (current.totalPriceCents <= 0L) {
            return postMessage("请输入大于 0 的单卷价或总价")
        }
        if (current.spoolAssignments.any { assignment ->
                when (assignment) {
                    SpoolAssignment.None -> false
                    is SpoolAssignment.New -> current.spoolTypes.none { it.id == assignment.typeId }
                    // assignedSpools only carries rows still idle and non-exhausted per the
                    // latest refresh; addBatch re-checks them atomically inside its transaction.
                    is SpoolAssignment.Existing -> current.assignedSpools[assignment.spoolId] == null
                }
            }
        ) return postMessage("部分料盘已不可用，请重新配置")

        if (current.inboundGrossError) {
            return postMessage("入库毛重需大于或等于单卷净重（${weightGrams} g），且皮重不超过 ${ScaleWeightMath.MAX_TARE_GRAMS} g")
        }
        val grossResult = current.inboundGrossResult?.takeIf { it.valid }

        _state.update {
            it.copy(
                confirmPayload = ConfirmPayload(
                    brandName = brand.name,
                    brandCode = brand.code,
                    typeName = type.name,
                    subtypeName = subtype.name,
                    colorName = colorSpec.displayName,
                    colorCode = colorSpec.joinedCodes,
                    colorHex = colorSpec.primaryHex,
                    colorHexes = colorSpec.joinedHexes,
                    unitWeightGrams = weightGrams,
                    rolls = current.effectiveRolls,
                    unitPriceCents = PriceMath.parseInputToCents(current.unitPriceInput) ?: 0,
                    totalPriceCents = current.totalPriceCents,
                    inboundDate = LocalDate.now().toString(),
                    note = it.note.trim(),
                    spoolAssignments = current.spoolAssignments,
                    inboundGrossGrams = grossResult?.grossGrams,
                    derivedTareGrams = grossResult?.derivedTareGrams
                )
            )
        }
    }

    fun dismissConfirm() = _state.update { if (it.isSaving) it else it.copy(confirmPayload = null) }

    fun confirmInbound() {
        val payload = _state.value.confirmPayload ?: return
        if (_state.value.isSaving) return

        _state.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            inventoryRepository.addBatchWithRefs(
                brandName = payload.brandName,
                brandCode = payload.brandCode,
                typeName = payload.typeName,
                subtypeName = payload.subtypeName,
                colorName = payload.colorName,
                colorCode = payload.colorCode,
                colorHex = payload.colorHex,
                colorHexes = payload.colorHexes,
                unitWeightGrams = payload.unitWeightGrams,
                rollCount = payload.rolls,
                totalPriceCents = payload.totalPriceCents,
                inboundDate = LocalDate.parse(payload.inboundDate),
                note = payload.note,
                spoolAssignments = payload.spoolAssignments
            ).onSuccess { refs ->
                val gross = payload.inboundGrossGrams
                val tare = payload.derivedTareGrams
                if (gross != null && tare != null && scalePreferences != null) {
                    try {
                        scalePreferences.recordInboundGrossForRolls(
                            itemIds = refs.map { it.itemId },
                            grossGrams = gross,
                            derivedTareGrams = tare,
                            spoolTypeIds = refs.mapNotNull { it.spoolTypeId }.toSet()
                        )
                    } catch (_: Exception) {
                        // Non-fatal DataStore persistence miss
                    }
                }
                val suffix = if (gross != null && tare != null) "（已锁定毛重 $gross g · 皮重 $tare g）" else ""
                _state.update {
                    it.cleared().copy(message = "入库成功，已生成 ${refs.size} 条记录$suffix")
                }
                localRefresh.tryEmit(Unit)
            }.onFailure { error ->
                _state.update {
                    it.copy(isSaving = false, confirmPayload = null, message = error.message ?: "入库失败，请重试")
                }
                // The failed transaction may have rolled back a stale assignment; revalidate.
                localRefresh.tryEmit(Unit)
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun postMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    private fun defaultWeightId(dictionaries: Dictionaries): Long? =
        dictionaries.weights.firstOrNull { it.grams == 1000 }?.id
            ?: dictionaries.weights.firstOrNull()?.id

    // 子项未主动选择时默认落到 Basic；若 Basic 被删除则使用第一个子项
    private fun defaultSubtypeId(dictionaries: Dictionaries): Long? =
        dictionaries.subtypes.firstOrNull { it.name.equals("Basic", ignoreCase = true) }?.id
            ?: dictionaries.subtypes.firstOrNull()?.id

    private fun InboundUiState.cleared() = InboundUiState(
        dictionaries = dictionaries,
        selectedSubtypeId = defaultSubtypeId(dictionaries),
        selectedWeightId = defaultWeightId(dictionaries),
        customWeightGrams = null,
        inboundGrossInput = "",
        scaleLive = scaleLive,
        spoolTypes = spoolTypes,
        available = available
    )

    private fun InboundUiState.resizeSpoolAssignments(): InboundUiState {
        if (rollsInput.isBlank() || rollsError != null || effectiveRolls == spoolAssignments.size) return this
        val next = List(effectiveRolls) { spoolAssignments.getOrElse(it) { SpoolAssignment.None } }
        val kept = next.filterIsInstance<SpoolAssignment.Existing>().mapTo(HashSet()) { it.spoolId }
        return copy(
            spoolAssignments = next,
            assignedSpools = assignedSpools.filterKeys { it in kept }
        )
    }
    private fun InboundUiState.recalculated(): InboundUiState = when (lastEditedPrice) {
        PriceField.UNIT -> {
            val total = PriceMath.parseInputToCents(unitPriceInput)?.let {
                Formatters.centsToYuan(PriceMath.totalFromUnit(it, effectiveRolls))
            }
            copy(
                totalPriceInput = total.orEmpty(),
                lastEditedPrice = PriceField.UNIT.takeIf { unitPriceInput.isNotBlank() }
            )
        }
        PriceField.TOTAL -> {
            val unit = parsedTotalPrice?.let {
                Formatters.centsToYuan(PriceMath.unitFromTotal(it, effectiveRolls))
            }
            copy(
                unitPriceInput = unit.orEmpty(),
                lastEditedPrice = PriceField.TOTAL.takeIf { totalPriceInput.isNotBlank() }
            )
        }
        null -> this
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                InboundViewModel(
                    inventoryRepository = container.inventoryRepository,
                    dictionaryRepository = container.dictionaryRepository,
                    spoolRepository = container.spoolRepository,
                    queries = container.inboundQueryRepository,
                    scaleClient = container.scaleClient,
                    scalePreferences = container.scalePreferencesRepository
                )
            }
        }
    }
}
