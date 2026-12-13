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
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorPick
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialRules
import com.materialmate.app.domain.PriceMath
import com.materialmate.app.domain.WeightInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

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
    val spoolAssignments: List<SpoolAssignment>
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
    val rollsInput: String = "1",
    val unitPriceInput: String = "",
    val totalPriceInput: String = "",
    val lastEditedPrice: PriceField? = null,
    val note: String = "",
    val message: String? = null,
    val confirmPayload: ConfirmPayload? = null,
    val isSaving: Boolean = false,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val spools: List<SpoolRecord> = emptyList(),
    val spoolAssignments: List<SpoolAssignment> = listOf(SpoolAssignment.None)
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

class InboundViewModel(
    private val inventoryRepository: InventoryRepository,
    private val dictionaryRepository: DictionaryRepository,
    spoolRepository: SpoolRepository
) : ViewModel() {

    private val _state = MutableStateFlow(InboundUiState())
    val state: StateFlow<InboundUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(spoolRepository.types, spoolRepository.spools) { types, spools -> types to spools }
                .catch {
                    postMessage("读取料盘失败：${it.message ?: "数据库异常"}")
                    emit(emptyList<SpoolTypeEntity>() to emptyList<SpoolRecord>())
                }
                .collect { (types, spools) ->
                    _state.update { it.copy(spoolTypes = types, spools = spools.filter { spool -> spool.isAvailable }) }
                }
        }
        viewModelScope.launch {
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

    fun onColorsChanged(picks: List<ColorPick>) = _state.update { state ->
        // 颜色之间没有顺序含义，统一按字典顺序落库：同一组颜色的名称、单号代号、分组才会稳定
        val dictionaryOrder = state.dictionaries.colors
            .mapIndexed { index, color -> color.name to index }
            .toMap()
        val sorted = picks.distinctBy { it.name }
            .sortedBy { dictionaryOrder[it.name] ?: Int.MAX_VALUE }
            .take(state.maxColors)
        state.copy(selectedColors = sorted)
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

    fun onSpoolAssignmentsChange(assignments: List<SpoolAssignment>) = _state.update { current ->
        if (assignments.size == current.effectiveRolls) current.copy(spoolAssignments = assignments) else current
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
        if (current.unitPriceError || current.totalPriceError) return
        if (current.spoolAssignments.any { assignment ->
                when (assignment) {
                    SpoolAssignment.None -> false
                    is SpoolAssignment.New -> current.spoolTypes.none { it.id == assignment.typeId }
                    is SpoolAssignment.Existing -> current.spools.none { it.spool.id == assignment.spoolId }
                }
            }
        ) return postMessage("部分料盘已不可用，请重新配置")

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
                    spoolAssignments = current.spoolAssignments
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
            inventoryRepository.addBatch(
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
            ).onSuccess { tickets ->
                _state.update {
                    it.cleared().copy(message = "入库成功，已生成 ${tickets.size} 条记录")
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(isSaving = false, confirmPayload = null, message = error.message ?: "入库失败，请重试")
                }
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
        spoolTypes = spoolTypes,
        spools = spools
    )

    private fun InboundUiState.resizeSpoolAssignments(): InboundUiState {
        if (rollsInput.isBlank() || rollsError != null || effectiveRolls == spoolAssignments.size) return this
        return copy(spoolAssignments = List(effectiveRolls) { spoolAssignments.getOrElse(it) { SpoolAssignment.None } })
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
                    spoolRepository = container.spoolRepository
                )
            }
        }
    }
}
