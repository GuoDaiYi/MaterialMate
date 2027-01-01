package com.materialmate.app.ui.inbound

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.scale.ScaleLiveState
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.InboundGrossWeighResult
import com.materialmate.app.domain.OriginalSpoolType
import com.materialmate.app.domain.WeightInput
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.ColorPickerSheet
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.flow.map
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboundScreen(
    viewModel: InboundViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenScale: () -> Unit = {}
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showColorPicker by remember { mutableStateOf(false) }
    var showSpoolPicker by remember { mutableStateOf(false) }
    var showCustomWeight by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val defaultNewSpoolType = state.selectedBrand?.let { brand ->
        OriginalSpoolType.find(brand, state.spoolTypes)
    }
    val closeSpoolPicker: () -> Unit = {
        showSpoolPicker = false
        // 退出配置料盘后部分设备会把焦点还给备注框并重新唤起键盘，这里主动清理焦点并收起键盘
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    LaunchedEffect(showSpoolPicker) {
        if (!showSpoolPicker) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .collect { message ->
                val text = message ?: return@collect
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(text)
            }
    }

    val s = appStrings
    val density = LocalDensity.current
    // 先按内容自然高度排版；只有存在富余高度时，才把它均摊到卡片内边距与行距，
    // 让最下面的表单卡片填满至结算条上方。底部固定留 8dp 呼吸间距（计入自然高度），
    // 卡片会相应略缩、不触碰分隔线；大字体内容超出视口时额外空间为 0，继续保留纵向滚动。
    var appliedExtraPx by remember { mutableIntStateOf(0) }
    val extraAllocation = allocateInboundExtra(appliedExtraPx)
    // 表单卡片把约 40% 额外高度化为上下留白、60% 化为字段行距：全部先按整数像素拆分，
    // 再转回 Dp 并记录真实施加的像素和 actualAppliedPx，避免多次 Dp → px 取整误差累计导致布局振荡。
    val previewPadPx = extraAllocation.previewPx / 2
    val infoPadPx = (extraAllocation.infoPx * 40 / 100) / 2
    val infoGapPx = (extraAllocation.infoPx - infoPadPx * 2).coerceAtLeast(0)
    val pricePadPx = (extraAllocation.pricePx * 40 / 100) / 2
    val priceGapPx = ((extraAllocation.pricePx - pricePadPx * 2) / 3).coerceAtLeast(0)
    val actualAppliedPx = previewPadPx * 2 + infoPadPx * 2 + infoGapPx + pricePadPx * 2 + priceGapPx * 3

    val previewExtra = with(density) { (previewPadPx * 2).toDp() }
    val infoPadding = with(density) { infoPadPx.toDp() }
    val infoRowGap = with(density) { infoGapPx.toDp() }
    val pricePadding = with(density) { pricePadPx.toDp() }
    val priceRowGap = with(density) { priceGapPx.toDp() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val viewportHeightPx = constraints.maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .onSizeChanged { coordinates ->
                        val naturalHeightPx = (coordinates.height - actualAppliedPx).coerceAtLeast(0)
                        val desiredExtraPx = (viewportHeightPx - naturalHeightPx).coerceAtLeast(0)
                        // 6px 容差吸收整数均分余数与局部取整，确保单次收敛、零空闲重绘。
                        if (abs(desiredExtraPx - appliedExtraPx) > 6) {
                            appliedExtraPx = desiredExtraPx
                        }
                    }
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                PreviewCard(
                    brandName = state.selectedBrand?.name,
                    typeName = state.typeLabel,
                    colorSpec = state.colorSpec,
                    unitWeightGrams = state.selectedWeightGrams,
                    derivedTareGrams = state.inboundGrossResult?.takeIf { it.valid }?.derivedTareGrams,
                    extraHeight = previewExtra
                )

                Spacer(Modifier.height(8.dp))

                // 开放式瑞士细线规格表（直接排在宣纸白底上，无卡片套框）
                Column(modifier = Modifier.fillMaxWidth()) {
                    LedgerRule()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                    ) {
                        LedgerPickerCell(
                            label = s.brand,
                            options = state.dictionaries.brands,
                            selectedText = state.selectedBrand?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onBrandSelected(it.id) },
                            isEndColumn = false,
                            extraPad = infoPadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        LedgerVerticalRule()
                        LedgerColorCell(
                            spec = state.colorSpec,
                            onClick = { showColorPicker = true },
                            extraPad = infoPadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    LedgerRule()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                    ) {
                        LedgerPickerCell(
                            label = s.type,
                            options = state.dictionaries.types,
                            selectedText = state.selectedType?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onTypeSelected(it.id) },
                            isEndColumn = false,
                            extraPad = infoPadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        LedgerVerticalRule()
                        LedgerPickerCell(
                            label = s.subtype,
                            options = state.dictionaries.subtypes,
                            selectedText = state.selectedSubtype?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onSubtypeSelected(it.id) },
                            isEndColumn = true,
                            extraPad = infoPadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    LedgerRule()
                    WeightQuickSelector(
                        weights = state.dictionaries.weights,
                        selectedWeightId = state.selectedWeightId,
                        customWeightGrams = state.customWeightGrams,
                        onSelectPreset = { viewModel.onWeightSelected(it.id) },
                        onCustomClick = { showCustomWeight = true },
                        extraPad = (infoRowGap + priceRowGap) / 2
                    )
                    LedgerRule()
                    LedgerInboundGrossRow(
                        value = state.inboundGrossInput,
                        result = state.inboundGrossResult,
                        isError = state.inboundGrossError,
                        minGrams = state.selectedWeightGrams ?: 1000,
                        scaleLive = state.scaleLive,
                        onValueChange = viewModel::onInboundGrossChange,
                        onUseLiveScale = viewModel::applyLiveScaleGross,
                        onOpenScale = onOpenScale,
                        extraPad = priceRowGap / 2
                    )
                    LedgerRule()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                    ) {
                        LedgerRollsCell(
                            value = state.rollsInput,
                            rolls = state.effectiveRolls,
                            isError = state.rollsError != null,
                            onValueChange = viewModel::onRollsChange,
                            onDecrease = { viewModel.onRollsStep(-1) },
                            onIncrease = { viewModel.onRollsStep(1) },
                            extraPad = pricePadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        LedgerVerticalRule()
                        val count = state.spoolAssignments.count { it != SpoolAssignment.None }
                        LedgerSpoolCell(
                            label = s.spool,
                            value = if (count == 0) s.noSpool else s.selectedSpoolsCount(count),
                            onClick = if (state.rollsError == null && state.rollsInput.isNotBlank()) {
                                {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    viewModel.onSpoolPickerOpened()
                                    showSpoolPicker = true
                                }
                            } else null,
                            extraPad = pricePadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    LedgerRule()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                    ) {
                        LedgerPriceCell(
                            label = s.unitPrice,
                            value = state.unitPriceInput,
                            isError = state.unitPriceError,
                            onValueChange = viewModel::onUnitPriceChange,
                            isEndColumn = false,
                            extraPad = pricePadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        LedgerVerticalRule()
                        LedgerPriceCell(
                            label = s.totalPrice,
                            value = state.totalPriceInput,
                            isError = state.totalPriceError,
                            onValueChange = viewModel::onTotalPriceChange,
                            isEndColumn = true,
                            extraPad = pricePadding / 2,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    LedgerRule()
                    CompactNoteField(
                        value = state.note,
                        onValueChange = viewModel::onNoteChange,
                        extraPad = priceRowGap / 2
                    )
                    LedgerRule()
                }
            }
        }

        InboundSummaryBar(
            rolls = state.effectiveRolls,
            totalWeightGrams = state.totalWeightGrams,
            totalPriceCents = state.totalPriceCents,
            onConfirm = viewModel::requestConfirm
        )
    }

    if (showSpoolPicker) {
        val knownSpools = remember(state.assignedSpools, state.pickerSelectedSpool) {
            state.assignedSpools + listOfNotNull(state.pickerSelectedSpool).associateBy { it.id }
        }
        BatchSpoolDialog(
            initial = state.spoolAssignments,
            types = state.spoolTypes,
            available = state.available,
            knownSpools = knownSpools,
            defaultNewType = defaultNewSpoolType,
            onQueryChange = viewModel::onAvailableSpoolQueryChange,
            onLoadMore = viewModel::loadMoreAvailableSpools,
            onRetry = viewModel::retryAvailableSpools,
            onExistingSelected = viewModel::onPickerSpoolSelected,
            onDismiss = {
                viewModel.onSpoolPickerDismissed()
                closeSpoolPicker()
            },
            onConfirm = {
                viewModel.onSpoolAssignmentsChange(it)
                viewModel.onSpoolPickerDismissed()
                closeSpoolPicker()
            }
        )
    }

    if (showColorPicker) {
        ColorPickerSheet(
            options = state.dictionaries.colors,
            initial = state.selectedColors,
            maxColors = state.maxColors,
            allowCustom = state.allowsMultipleColors,
            onDismiss = { showColorPicker = false },
            onConfirm = { picks ->
                viewModel.onColorsChanged(picks)
                showColorPicker = false
            }
        )
    }

    if (showCustomWeight) {
        CustomWeightDialog(
            initialGrams = state.customWeightGrams,
            onDismiss = { showCustomWeight = false },
            onConfirm = { grams ->
                viewModel.onCustomWeightSelected(grams)
                showCustomWeight = false
            }
        )
    }

    state.confirmPayload?.let { payload ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConfirm,
            title = { Text(s.confirmInboundTitle) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConfirmRow(s.labelBrand, payload.brandName)
                    ConfirmRow(s.labelType, payload.typeName)
                    ConfirmRow(s.labelSubtype, payload.subtypeName.ifBlank { "—" })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = s.labelColor,
                            modifier = Modifier.width(88.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ColorDots(
                            hexes = payload.colorHexes.split("|").filter { it.isNotBlank() }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(payload.colorName, style = MaterialTheme.typography.bodyMedium)
                    }
                    ConfirmRow(s.labelUnitWeight, Formatters.gramsToKgWithUnit(payload.unitWeightGrams))
                    if (payload.inboundGrossGrams != null && payload.derivedTareGrams != null) {
                        ConfirmRow(
                            s.labelInboundGross,
                            "${payload.inboundGrossGrams} g（皮重 ${payload.derivedTareGrams} g）"
                        )
                    }
                    ConfirmRow(s.labelRolls, "${payload.rolls}")
                    ConfirmRow(s.spool, spoolAssignmentSummary(payload.spoolAssignments))
                    ConfirmRow(
                        s.labelTotalWeight,
                        Formatters.gramsToKgWithUnit(payload.unitWeightGrams * payload.rolls)
                    )
                    ConfirmRow(
                        if (payload.totalPriceCents % payload.rolls == 0L) s.labelUnitPrice else s.labelAvgUnitPrice,
                        Formatters.centsToYuanWithSymbol(payload.unitPriceCents)
                    )
                    ConfirmRow(s.totalPrice, Formatters.centsToYuanWithSymbol(payload.totalPriceCents))
                    ConfirmRow(s.labelInboundDate, payload.inboundDate)
                    ConfirmRow(s.labelNote, payload.note.ifBlank { "—" })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmInbound,
                    enabled = !state.isSaving
                ) {
                    Text(if (state.isSaving) s.savingInbound else s.confirmInbound)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissConfirm,
                    enabled = !state.isSaving
                ) {
                    Text(s.returnToEdit)
                }
            }
        )
    }
}

@Composable
private fun LedgerRule() {
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
    )
}

@Composable
private fun LedgerVerticalRule() {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f))
    )
}

@Composable
private fun PreviewCard(
    brandName: String?,
    typeName: String?,
    colorSpec: ColorSpec?,
    unitWeightGrams: Int?,
    derivedTareGrams: Int? = null,
    extraHeight: Dp = 0.dp
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(22.dp),
        color = scheme.primaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp + extraHeight / 2),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = buildString {
                            append(appStrings.pendingInbound)
                            if (unitWeightGrams != null) {
                                append(" · ")
                                append(Formatters.gramsToKg(unitWeightGrams))
                                append(" kg")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        maxLines = 1
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(scheme.surface.copy(alpha = 0.78f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (colorSpec != null) {
                            ColorDots(hexes = colorSpec.hexes, size = 10.dp)
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = colorSpec?.displayName ?: appStrings.noColorSelected,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (derivedTareGrams != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = appStrings.inboundTareShortChip(derivedTareGrams),
                                style = MaterialTheme.typography.labelSmall.tnum(),
                                fontWeight = FontWeight.Bold,
                                color = scheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(brandName, typeName)
                        .joinToString(" · ")
                        .ifBlank { appStrings.selectSpec },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            SpoolGauge(
                hexes = colorSpec?.hexes ?: emptyList(),
                percent = 100,
                size = 52.dp
            )
        }
    }
}

/** 入库页三张卡片各自分得的富余高度（px）；三份之和严格等于总富余高度。 */
internal data class InboundExtraAllocation(
    val previewPx: Int,
    val infoPx: Int,
    val pricePx: Int
) {
    val totalPx: Int get() = previewPx + infoPx + pricePx
}

/**
 * 把视口富余高度按 14% / 34% / 52% 分给「待入库摘要卡 / 耗材信息卡 / 重量价格卡」。
 * 纯整数运算并让最后一份吃余数，确保三份相加不回丢像素；无富余或内容超屏时返回全 0。
 */
internal fun allocateInboundExtra(totalPx: Int): InboundExtraAllocation {
    if (totalPx <= 0) return InboundExtraAllocation(0, 0, 0)
    val preview = totalPx * 14 / 100
    val info = totalPx * 34 / 100
    return InboundExtraAllocation(
        previewPx = preview,
        infoPx = info,
        pricePx = totalPx - preview - info
    )
}

/**
 * 单卷重量快捷胶囊：与标签同行排布，动态遍历重量字典 + 「自定义」胶囊，一键点选免开下拉。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeightQuickSelector(
    weights: List<WeightPresetEntity>,
    selectedWeightId: Long?,
    customWeightGrams: Int?,
    onSelectPreset: (WeightPresetEntity) -> Unit,
    onCustomClick: () -> Unit,
    extraPad: Dp = 0.dp
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp + extraPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = s.perRollWeight,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp)
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            weights.forEach { preset ->
                val isSelected = customWeightGrams == null && preset.id == selectedWeightId
                WeightPill(
                    label = Formatters.gramsToKgWithUnit(preset.grams),
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) }
                )
            }
            val customSelected = customWeightGrams != null
            WeightPill(
                label = if (customSelected) {
                    Formatters.gramsToKgWithUnit(customWeightGrams!!)
                } else {
                    s.customWeight
                },
                selected = customSelected,
                onClick = onCustomClick
            )
        }
    }
}

@Composable
private fun WeightPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = {
            if (!selected) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        },
        shape = RoundedCornerShape(10.dp),
        color = if (selected) scheme.primary else Color.Transparent,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier
            .heightIn(min = 32.dp)
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.tnum(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun LedgerInboundGrossRow(
    value: String,
    result: InboundGrossWeighResult?,
    isError: Boolean,
    minGrams: Int,
    scaleLive: ScaleLiveState,
    onValueChange: (String) -> Unit,
    onUseLiveScale: () -> Unit,
    onOpenScale: () -> Unit,
    extraPad: Dp = 0.dp
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val liveGross = scaleLive.grossGrams?.takeIf { scaleLive.isConnectedOrDemo && it > 0 }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(if (isError) scheme.errorContainer.copy(alpha = 0.22f) else Color.Transparent)
            .padding(vertical = 6.dp + extraPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Scale,
            contentDescription = null,
            tint = if (isError) scheme.error else scheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f, fill = value.isEmpty()),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = s.inboundGrossInlinePlaceholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.tnum().copy(
                        color = if (isError) scheme.error else scheme.onSurface,
                        fontWeight = FontWeight.Bold
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .then(if (value.isEmpty()) Modifier.fillMaxWidth() else Modifier)
                        .semantics { contentDescription = s.inboundGrossLabel }
                )
            }
            if (value.isNotEmpty()) {
                Text(
                    text = "g",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 3.dp, end = 6.dp)
                )
                val valid = result != null && result.valid
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (valid) scheme.primaryContainer else scheme.errorContainer
                ) {
                    Text(
                        text = if (valid) {
                            s.inboundTareShortChip(result!!.derivedTareGrams)
                        } else {
                            s.inboundGrossMinChip(minGrams)
                        },
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = if (valid) scheme.primary else scheme.error,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Surface(
            onClick = { if (liveGross != null) onUseLiveScale() else onOpenScale() },
            shape = RoundedCornerShape(999.dp),
            color = if (liveGross != null) scheme.primary else scheme.primaryContainer,
            border = if (liveGross != null) null else BorderStroke(1.dp, scheme.primary.copy(alpha = 0.25f)),
            modifier = Modifier.heightIn(min = 32.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Scale,
                    contentDescription = null,
                    tint = if (liveGross != null) scheme.onPrimary else scheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (liveGross != null) s.inboundScaleUseLive(liveGross) else s.inboundScaleConnect,
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = if (liveGross != null) scheme.onPrimary else scheme.onPrimaryContainer,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CompactNoteField(
    value: String,
    onValueChange: (String) -> Unit,
    extraPad: Dp = 0.dp
) {
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .padding(vertical = 6.dp + extraPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.EditNote,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = appStrings.notePlaceholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                ),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "备注" }
            )
        }
    }
}

@Composable
private fun LedgerRollsCell(
    value: String,
    rolls: Int,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    extraPad: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .background(if (isError) scheme.errorContainer.copy(alpha = 0.25f) else Color.Transparent)
            .padding(end = 14.dp, top = 6.dp + extraPad, bottom = 6.dp + extraPad),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = appStrings.rolls,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isError) scheme.error else scheme.onSurfaceVariant,
            maxLines = 1
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDecrease()
                },
                enabled = value.isNotBlank() && rolls > 1,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = scheme.surfaceContainer,
                    contentColor = scheme.primary,
                    disabledContainerColor = scheme.surfaceContainer.copy(alpha = 0.6f),
                    disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.Outlined.Remove, contentDescription = "减少卷数", modifier = Modifier.size(18.dp))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.tnum().copy(
                    color = if (isError) scheme.error else scheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "卷数" }
            )
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onIncrease()
                },
                enabled = rolls < 99,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                    disabledContainerColor = scheme.surfaceContainer.copy(alpha = 0.6f),
                    disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "增加卷数", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun LedgerPriceCell(
    label: String,
    value: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    isEndColumn: Boolean,
    extraPad: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .background(if (isError) scheme.errorContainer.copy(alpha = 0.25f) else Color.Transparent)
            .padding(
                start = if (isEndColumn) 14.dp else 0.dp,
                end = if (isEndColumn) 0.dp else 14.dp,
                top = 7.dp + extraPad,
                bottom = 7.dp + extraPad
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isError) scheme.error else scheme.onSurfaceVariant,
            maxLines = 1
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "¥",
                style = MaterialTheme.typography.titleMedium.tnum(),
                fontWeight = FontWeight.Bold,
                color = if (isError) scheme.error else scheme.primary
            )
            Spacer(Modifier.width(4.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = "0.00",
                        style = MaterialTheme.typography.titleLarge.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.42f)
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge.tnum().copy(
                        color = if (isError) scheme.error else scheme.onSurface,
                        fontWeight = FontWeight.Bold
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label }
                )
            }
        }
    }
}

@Composable
private fun LedgerSpoolCell(
    label: String,
    value: String,
    onClick: (() -> Unit)?,
    extraPad: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clickable(enabled = onClick != null, onClick = { onClick?.invoke() })
            .semantics { contentDescription = "$label，$value" }
            .padding(start = 14.dp, top = 7.dp + extraPad, bottom = 7.dp + extraPad),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.tnum(),
                fontWeight = FontWeight.Bold,
                color = if (onClick != null) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun InboundSummaryBar(
    rolls: Int,
    totalWeightGrams: Int,
    totalPriceCents: Long,
    onConfirm: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {}
        ) {
            Text(
                text = Formatters.centsToYuanWithSymbol(totalPriceCents),
                style = MaterialTheme.typography.headlineSmall.tnum(),
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground
            )
            Text(
                text = appStrings.summaryRollsWeight(rolls, Formatters.gramsToKg(totalWeightGrams)),
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(14.dp))
        Button(
            onClick = onConfirm,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = scheme.primary,
                contentColor = scheme.onPrimary
            ),
            modifier = Modifier.height(50.dp)
        ) {
            Text(
                text = appStrings.confirmInbound,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

@Composable
private fun <T> LedgerPickerCell(
    label: String,
    options: List<T>,
    selectedText: String?,
    optionText: (T) -> String,
    onSelect: (T) -> Unit,
    isEndColumn: Boolean,
    extraPad: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val startPad = if (isEndColumn) 14.dp else 0.dp
    val endPad = if (isEndColumn) 0.dp else 14.dp

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = options.isNotEmpty()) { expanded = true }
                .padding(start = startPad, end = endPad, top = 7.dp + extraPad, bottom = 7.dp + extraPad),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedText?.ifBlank { s.selectPlaceholder } ?: s.selectPlaceholder,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selectedText.isNullOrBlank()) FontWeight.Normal else FontWeight.Bold,
                    color = if (selectedText.isNullOrBlank()) {
                        scheme.onSurfaceVariant.copy(alpha = 0.65f)
                    } else {
                        scheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionText(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

/** 自定义单卷重量窗口：千克输入，最多 3 位小数，范围 0.05–20 kg。 */
@Composable
private fun CustomWeightDialog(
    initialGrams: Int?,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember(initialGrams) {
        mutableStateOf(initialGrams?.let { Formatters.gramsToKg(it) } ?: "")
    }
    val grams = WeightInput.parseGrams(text)
    val isError = text.isNotBlank() && grams == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义单卷重量") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(8) },
                label = { Text("单卷重量") },
                suffix = { Text("kg") },
                placeholder = { Text(WeightInput.RANGE_HINT) },
                singleLine = true,
                isError = isError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { grams?.let(onConfirm) },
                enabled = grams != null
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

/** 颜色格：开放式瑞士细线规格格，点一下打开选色弹层。 */
@Composable
private fun LedgerColorCell(
    spec: ColorSpec?,
    onClick: () -> Unit,
    extraPad: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .semantics { contentDescription = "耗材颜色，${spec?.displayName ?: "未选"}" }
            .padding(start = 14.dp, top = 7.dp + extraPad, bottom = 7.dp + extraPad),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = appStrings.color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (spec != null && spec.hexes.isNotEmpty()) {
                ColorDots(hexes = spec.hexes, size = 15.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = spec?.displayName ?: appStrings.selectPlaceholder,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (spec == null) FontWeight.Normal else FontWeight.Bold,
                color = if (spec == null) {
                    scheme.onSurfaceVariant.copy(alpha = 0.65f)
                } else {
                    scheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Outlined.ArrowDropDown,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ConfirmRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            modifier = Modifier.width(88.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
