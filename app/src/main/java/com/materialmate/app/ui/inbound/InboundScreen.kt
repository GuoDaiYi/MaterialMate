package com.materialmate.app.ui.inbound

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.OriginalSpoolType
import com.materialmate.app.domain.WeightInput
import com.materialmate.app.ui.components.ColorPickerSheet
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.SpoolPickerField
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboundScreen(
    viewModel: InboundViewModel,
    snackbarHostState: SnackbarHostState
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

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 2.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PreviewCard(
                brandName = state.selectedBrand?.name,
                typeName = state.typeLabel,
                colorSpec = state.colorSpec,
                unitWeightGrams = state.selectedWeightGrams
            )

            WorkshopCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PickerField(
                            label = "耗材品牌",
                            options = state.dictionaries.brands,
                            selectedText = state.selectedBrand?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onBrandSelected(it.id) },
                            modifier = Modifier.weight(1f)
                        )
                        ColorField(
                            spec = state.colorSpec,
                            onClick = { showColorPicker = true },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PickerField(
                            label = "耗材种类",
                            options = state.dictionaries.types,
                            selectedText = state.selectedType?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onTypeSelected(it.id) },
                            modifier = Modifier.weight(1f)
                        )
                        PickerField(
                            label = "耗材子项",
                            options = state.dictionaries.subtypes,
                            selectedText = state.selectedSubtype?.name,
                            optionText = { it.name },
                            onSelect = { viewModel.onSubtypeSelected(it.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            WorkshopCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WeightQuickSelector(
                        weights = state.dictionaries.weights,
                        selectedWeightId = state.selectedWeightId,
                        customWeightGrams = state.customWeightGrams,
                        onSelectPreset = { viewModel.onWeightSelected(it.id) },
                        onCustomClick = { showCustomWeight = true }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RollsField(
                            value = state.rollsInput,
                            rolls = state.effectiveRolls,
                            isError = state.rollsError != null,
                            onValueChange = viewModel::onRollsChange,
                            onDecrease = { viewModel.onRollsStep(-1) },
                            onIncrease = { viewModel.onRollsStep(1) },
                            modifier = Modifier.weight(1f)
                        )
                        val count = state.spoolAssignments.count { it != SpoolAssignment.None }
                        SpoolPickerField(
                            value = if (count == 0) "无料盘" else "已选 $count 个",
                            onClick = if (state.rollsError == null && state.rollsInput.isNotBlank()) {
                                {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    viewModel.onSpoolPickerOpened()
                                    showSpoolPicker = true
                                }
                            } else null,
                            modifier = Modifier.weight(1f),
                            label = "选择料盘"
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PriceField(
                            label = "单卷价",
                            value = state.unitPriceInput,
                            isError = state.unitPriceError,
                            onValueChange = viewModel::onUnitPriceChange,
                            modifier = Modifier.weight(1f)
                        )
                        PriceField(
                            label = "总价",
                            value = state.totalPriceInput,
                            isError = state.totalPriceError,
                            onValueChange = viewModel::onTotalPriceChange,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    CompactNoteField(
                        value = state.note,
                        onValueChange = viewModel::onNoteChange
                    )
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
            title = { Text("确认入库") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConfirmRow("耗材品牌", payload.brandName)
                    ConfirmRow("耗材种类", payload.typeName)
                    ConfirmRow("耗材子项", payload.subtypeName.ifBlank { "—" })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "耗材颜色",
                            modifier = Modifier.width(80.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ColorDots(
                            hexes = payload.colorHexes.split("|").filter { it.isNotBlank() }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(payload.colorName, style = MaterialTheme.typography.bodyMedium)
                    }
                    ConfirmRow("单卷重量", Formatters.gramsToKgWithUnit(payload.unitWeightGrams))
                    ConfirmRow("卷数", "${payload.rolls} 卷")
                    ConfirmRow("料盘", spoolAssignmentSummary(payload.spoolAssignments))
                    ConfirmRow(
                        "总重量",
                        Formatters.gramsToKgWithUnit(payload.unitWeightGrams * payload.rolls)
                    )
                    ConfirmRow(
                        if (payload.totalPriceCents % payload.rolls == 0L) "单卷价格" else "单卷均价",
                        Formatters.centsToYuanWithSymbol(payload.unitPriceCents)
                    )
                    ConfirmRow("总价", Formatters.centsToYuanWithSymbol(payload.totalPriceCents))
                    ConfirmRow("入库日期", payload.inboundDate)
                    ConfirmRow("备注", payload.note.ifBlank { "—" })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmInbound,
                    enabled = !state.isSaving
                ) {
                    Text(if (state.isSaving) "入库中…" else "确认入库")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissConfirm,
                    enabled = !state.isSaving
                ) {
                    Text("返回修改")
                }
            }
        )
    }
}

@Composable
private fun PreviewCard(
    brandName: String?,
    typeName: String?,
    colorSpec: ColorSpec?,
    unitWeightGrams: Int?
) {
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 18.dp) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainer),
                contentAlignment = Alignment.Center
            ) {
                SpoolGauge(
                    hexes = colorSpec?.hexes ?: emptyList(),
                    percent = 100,
                    size = 44.dp
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = listOfNotNull(brandName, typeName)
                        .joinToString(" · ")
                        .ifBlank { "待选择耗材品牌与种类" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (colorSpec != null) {
                        ColorDots(hexes = colorSpec.hexes, size = 11.dp)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = buildString {
                            append(colorSpec?.displayName ?: "未选颜色")
                            if (unitWeightGrams != null) {
                                append(" · 单卷 ")
                                append(Formatters.gramsToKg(unitWeightGrams))
                                append(" kg")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall.tnum(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "待入库",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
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
    onCustomClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "单卷",
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp)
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
                    "自定义…"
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
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) scheme.secondaryContainer else scheme.surfaceContainer,
        border = if (selected) BorderStroke(1.dp, scheme.primary.copy(alpha = 0.45f)) else null
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.tnum(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun CompactNoteField(
    value: String,
    onValueChange: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .height(42.dp),
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.EditNote,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "备注（可选，如采购批次或来源）",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun RollsField(
    value: String,
    rolls: Int,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("卷数") },
        singleLine = true,
        isError = isError,
        // 夹在加减按钮之间的卷数数字居中显示
        textStyle = LocalTextStyle.current.tnum().copy(textAlign = TextAlign.Center),
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        leadingIcon = {
            IconButton(
                onClick = onDecrease,
                enabled = value.isNotBlank() && rolls > 1,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Outlined.Remove, contentDescription = "减少卷数")
            }
        },
        trailingIcon = {
            IconButton(
                onClick = onIncrease,
                // 未输入时也要可点：点一次直接填入 1 卷
                enabled = rolls < 99,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "增加卷数")
            }
        },
        modifier = modifier
    )
}

@Composable
private fun PriceField(
    label: String,
    value: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // 标签固定单行，避免窄格内「单卷价」换行导致输入框被撑高、与同排其它字段错位
        label = { Text(label, maxLines = 1) },
        prefix = { Text("¥", style = MaterialTheme.typography.bodyMedium) },
        singleLine = true,
        isError = isError,
        shape = RoundedCornerShape(12.dp),
        textStyle = LocalTextStyle.current.tnum(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

@Composable
private fun InboundSummaryBar(
    rolls: Int,
    totalWeightGrams: Int,
    totalPriceCents: Long,
    onConfirm: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = scheme.outlineVariant.copy(alpha = 0.7f)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = Formatters.centsToYuanWithSymbol(totalPriceCents),
                            style = MaterialTheme.typography.titleLarge.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "预计总价",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    Text(
                        text = "共 $rolls 卷 · ${Formatters.gramsToKgWithUnit(totalWeightGrams)}",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = scheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = onConfirm,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(),
                    modifier = Modifier.height(46.dp)
                ) {
                    Text(
                        text = "确认入库",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> PickerField(
    label: String,
    options: List<T>,
    selectedText: String?,
    optionText: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    optionLeading: (@Composable (T) -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedText ?: "",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            leadingIcon = leading,
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            textStyle = LocalTextStyle.current.copy(
                textAlign = TextAlign.Start
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionText(option)) },
                    leadingIcon = optionLeading?.let { content -> { content(option) } },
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

/** 颜色格：只读输入框 + 透明点击层，点一下打开选色弹层。 */
@Composable
private fun ColorField(
    spec: ColorSpec?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        OutlinedTextField(
            value = spec?.displayName ?: "",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("耗材颜色", maxLines = 1) },
            leadingIcon = spec?.takeIf { it.hexes.isNotEmpty() }?.let { current ->
                { ColorDots(hexes = current.hexes, size = 16.dp) }
            },
            trailingIcon = {
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = "选择颜色")
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onClick)
        )
    }
}

@Composable
private fun ConfirmRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            modifier = Modifier.width(80.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
