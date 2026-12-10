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
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.PriceMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val unitWeightGrams: Int,
    val rolls: Int,
    val unitPriceCents: Int,
    val totalPriceCents: Int,
    val inboundDate: String,
    val note: String
)

data class InboundUiState(
    val dictionaries: Dictionaries = Dictionaries(),
    val selectedBrandId: Long? = null,
    val selectedTypeId: Long? = null,
    val selectedSubtypeId: Long? = null,
    val selectedColorId: Long? = null,
    val selectedWeightId: Long? = null,
    val rollsInput: String = "1",
    val unitPriceInput: String = "",
    val totalPriceInput: String = "",
    val lastEditedPrice: PriceField? = null,
    val note: String = "",
    val message: String? = null,
    val confirmPayload: ConfirmPayload? = null,
    val isSaving: Boolean = false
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

    val selectedColor: ColorLabelEntity?
        get() = dictionaries.colors.firstOrNull { it.id == selectedColorId }

    val selectedWeight: WeightPresetEntity?
        get() = dictionaries.weights.firstOrNull { it.id == selectedWeightId }

    val effectiveRolls: Int
        get() {
            val value = rollsInput.trim().toBigDecimalOrNull() ?: return 1
            return value.setScale(0, RoundingMode.HALF_UP).toInt().coerceIn(1, 99)
        }

    val rollsError: String?
        get() {
            val text = rollsInput.trim()
            if (text.isEmpty()) return null
            val value = text.toBigDecimalOrNull() ?: return "请输入正确的卷数"
            if (value.stripTrailingZeros().scale() > 0) return "卷数必须为整数"
            return if (value.toInt() in 1..99) null else "卷数需在 1–99 之间"
        }

    val unitPriceError: Boolean
        get() = unitPriceInput.isNotBlank() && PriceMath.parseInputToCents(unitPriceInput) == null

    val totalPriceError: Boolean
        get() = totalPriceInput.isNotBlank() && PriceMath.parseInputToCents(totalPriceInput) == null

    val totalWeightGrams: Int
        get() = (selectedWeight?.grams ?: 0) * effectiveRolls

    val totalPriceCents: Int
        get() {
            val unit = PriceMath.parseInputToCents(unitPriceInput)
            if (unit != null) {
                return PriceMath.totalFromUnit(unit, effectiveRolls)
            }
            return PriceMath.parseInputToCents(totalPriceInput) ?: 0
        }
}

class InboundViewModel(
    private val inventoryRepository: InventoryRepository,
    private val dictionaryRepository: DictionaryRepository
) : ViewModel() {

    private val _state = MutableStateFlow(InboundUiState())
    val state: StateFlow<InboundUiState> = _state.asStateFlow()

    init {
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
                    current.copy(
                        dictionaries = dictionaries,
                        selectedSubtypeId = current.selectedSubtypeId
                            ?.takeIf { id -> dictionaries.subtypes.any { it.id == id } }
                            ?: defaultSubtypeId(dictionaries),
                        selectedWeightId = current.selectedWeightId
                            ?: defaultWeightId(dictionaries)
                    )
                }
            }
        }
    }

    fun onBrandSelected(id: Long) = _state.update { it.copy(selectedBrandId = id) }

    fun onTypeSelected(id: Long) = _state.update { it.copy(selectedTypeId = id) }

    fun onSubtypeSelected(id: Long) = _state.update { it.copy(selectedSubtypeId = id) }

    fun onColorSelected(id: Long) = _state.update { it.copy(selectedColorId = id) }

    fun onWeightSelected(id: Long) = _state.update { it.copy(selectedWeightId = id) }

    fun onRollsChange(input: String) {
        val sanitized = Formatters.sanitizeDecimalInput(input, maxDecimals = 2, maxIntegerDigits = 3)
        _state.update { state ->
            state.copy(rollsInput = sanitized).recalculated()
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
            if (next == null) state else state.copy(rollsInput = next.toString()).recalculated()
        }
    }

    fun onUnitPriceChange(input: String) {
        val sanitized = Formatters.sanitizeDecimalInput(input, maxDecimals = 2)
        _state.update { state ->
            val unitCents = PriceMath.parseInputToCents(sanitized)
            val totalInput = if (unitCents == null) {
                ""
            } else {
                PriceMath.centsToInput(PriceMath.totalFromUnit(unitCents, state.effectiveRolls))
            }
            state.copy(
                unitPriceInput = sanitized,
                totalPriceInput = totalInput,
                lastEditedPrice = if (sanitized.isBlank()) null else PriceField.UNIT
            )
        }
    }

    fun onTotalPriceChange(input: String) {
        val sanitized = Formatters.sanitizeDecimalInput(input, maxDecimals = 2)
        _state.update { state ->
            val totalCents = PriceMath.parseInputToCents(sanitized)
            val unitInput = if (totalCents == null) {
                ""
            } else {
                PriceMath.centsToInput(PriceMath.unitFromTotal(totalCents, state.effectiveRolls))
            }
            state.copy(
                totalPriceInput = sanitized,
                unitPriceInput = unitInput,
                lastEditedPrice = if (sanitized.isBlank()) null else PriceField.TOTAL
            )
        }
    }

    fun onNoteChange(value: String) = _state.update { it.copy(note = value.take(100)) }

    fun requestConfirm() {
        val current = _state.value
        val brand = current.selectedBrand ?: return postMessage("请先选择品牌")
        val type = current.selectedType ?: return postMessage("请先选择种类")
        val color = current.selectedColor ?: return postMessage("请先选择颜色")
        val weight = current.selectedWeight ?: return postMessage("请先选择单卷重量")

        val rollsText = current.rollsInput.trim()
        if (rollsText.isEmpty()) return postMessage("请填写卷数")
        val rollsDecimal = rollsText.toBigDecimalOrNull()
            ?: return postMessage("请输入正确的卷数")
        if (rollsDecimal.stripTrailingZeros().scale() > 0) {
            return postMessage("卷数必须是整数，请修改后再入库")
        }
        val rolls = rollsDecimal.toInt()
        if (rolls !in 1..99) return postMessage("卷数需在 1–99 之间")

        val unitCents = PriceMath.parseInputToCents(current.unitPriceInput) ?: 0
        val totalCents = PriceMath.parseInputToCents(current.totalPriceInput)
            ?: PriceMath.totalFromUnit(unitCents, rolls)

        _state.update {
            it.copy(
                confirmPayload = ConfirmPayload(
                    brandName = brand.name,
                    brandCode = brand.code,
                    typeName = type.name,
                    subtypeName = current.selectedSubtype?.name.orEmpty(),
                    colorName = color.name,
                    colorCode = color.code,
                    colorHex = color.hex,
                    unitWeightGrams = weight.grams,
                    rolls = rolls,
                    unitPriceCents = unitCents,
                    totalPriceCents = totalCents,
                    inboundDate = LocalDate.now().toString(),
                    note = it.note.trim()
                )
            )
        }
    }

    fun dismissConfirm() = _state.update { it.copy(confirmPayload = null) }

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
                unitWeightGrams = payload.unitWeightGrams,
                rollCount = payload.rolls,
                unitPriceCents = payload.unitPriceCents,
                inboundDate = LocalDate.parse(payload.inboundDate),
                note = payload.note
            ).onSuccess { tickets ->
                _state.update {
                    InboundUiState(
                        dictionaries = it.dictionaries,
                        selectedSubtypeId = defaultSubtypeId(it.dictionaries),
                        selectedWeightId = defaultWeightId(it.dictionaries),
                        message = "入库成功，已生成 ${tickets.size} 条记录"
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(isSaving = false, message = error.message ?: "入库失败，请重试")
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

    private fun InboundUiState.recalculated(): InboundUiState {
        if (rollsInput.trim().toBigDecimalOrNull() == null) return this
        val rolls = effectiveRolls
        return when (lastEditedPrice) {
            PriceField.UNIT -> {
                val unitCents = PriceMath.parseInputToCents(unitPriceInput)
                if (unitCents == null) {
                    copy(totalPriceInput = "")
                } else {
                    copy(totalPriceInput = PriceMath.centsToInput(
                        PriceMath.totalFromUnit(unitCents, rolls)
                    ))
                }
            }

            PriceField.TOTAL -> {
                val totalCents = PriceMath.parseInputToCents(totalPriceInput)
                if (totalCents == null) {
                    copy(unitPriceInput = "")
                } else {
                    copy(unitPriceInput = PriceMath.centsToInput(
                        PriceMath.unitFromTotal(totalCents, rolls)
                    ))
                }
            }

            null -> this
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                InboundViewModel(
                    inventoryRepository = container.inventoryRepository,
                    dictionaryRepository = container.dictionaryRepository
                )
            }
        }
    }
}
