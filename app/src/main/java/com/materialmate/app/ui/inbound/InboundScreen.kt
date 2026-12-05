package com.materialmate.app.ui.inbound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.ui.components.ColorDialog
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.NameDialog
import com.materialmate.app.ui.components.SectionHeader
import com.materialmate.app.ui.components.WeightDialog

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboundScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var showAddBrand by remember { mutableStateOf(false) }
    var showAddType by remember { mutableStateOf(false) }
    var showAddColor by remember { mutableStateOf(false) }
    var showAddWeight by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "品牌",
                trailing = { AddChip { showAddBrand = true } }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.dictionaries.brands.forEach { brand ->
                    FilterChip(
                        selected = state.selectedBrandId == brand.id,
                        onClick = { viewModel.onBrandSelected(brand.id) },
                        label = { Text(brand.name) }
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "种类",
                trailing = { AddChip { showAddType = true } }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.dictionaries.types.forEach { type ->
                    FilterChip(
                        selected = state.selectedTypeId == type.id,
                        onClick = { viewModel.onTypeSelected(type.id) },
                        label = { Text(type.name) }
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "颜色",
                trailing = { AddChip { showAddColor = true } }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.dictionaries.colors.forEach { color ->
                    FilterChip(
                        selected = state.selectedColorId == color.id,
                        onClick = { viewModel.onColorSelected(color.id) },
                        label = { Text(color.name) },
                        leadingIcon = {
                            ColorSwatch(hex = color.hex, size = 18.dp)
                        }
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "单卷重量",
                trailing = { AddChip { showAddWeight = true } }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.dictionaries.weights.forEach { weight ->
                    FilterChip(
                        selected = state.selectedWeightId == weight.id,
                        onClick = { viewModel.onWeightSelected(weight.id) },
                        label = { Text("${Formatters.gramsToKg(weight.grams)} kg") }
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.rollsInput,
                onValueChange = viewModel::onRollsChange,
                label = { Text("卷数（1–99）") },
                singleLine = true,
                isError = state.rollsError != null,
                supportingText = {
                    val error = state.rollsError
                    if (error != null) Text(error)
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = state.unitPriceInput,
                    onValueChange = viewModel::onUnitPriceChange,
                    label = { Text("单卷价格（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = state.totalPriceInput,
                    onValueChange = viewModel::onTotalPriceChange,
                    label = { Text("总价（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "单卷价格与总价只需填一项，另一项会自动计算",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            OutlinedTextField(
                value = state.note,
                onValueChange = viewModel::onNoteChange,
                label = { Text("备注（可选）") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            val hasWeight = state.selectedWeight != null
            val hasRolls = state.rollsInput.isNotBlank() && state.rollsError == null
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "总重量",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (hasWeight && hasRolls) {
                                Formatters.gramsToKgWithUnit(state.totalWeightGrams)
                            } else {
                                "—"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "卷数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (hasRolls) "${state.effectiveRolls} 卷" else "—",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = viewModel::requestConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("确认入库")
            }
        }
    }

    if (showAddBrand) {
        NameDialog(
            title = "新增品牌",
            label = "品牌名称",
            onDismiss = { showAddBrand = false },
            onConfirm = { name ->
                showAddBrand = false
                viewModel.addBrand(name)
            }
        )
    }

    if (showAddType) {
        NameDialog(
            title = "新增种类",
            label = "种类名称",
            onDismiss = { showAddType = false },
            onConfirm = { name ->
                showAddType = false
                viewModel.addType(name)
            }
        )
    }

    if (showAddColor) {
        ColorDialog(
            title = "新增颜色",
            onDismiss = { showAddColor = false },
            onConfirm = { name, hex ->
                showAddColor = false
                viewModel.addColor(name, hex)
            }
        )
    }

    if (showAddWeight) {
        WeightDialog(
            onDismiss = { showAddWeight = false },
            onConfirm = { kg ->
                showAddWeight = false
                viewModel.addWeight(kg)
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
                    ConfirmRow("品牌", payload.brandName)
                    ConfirmRow("种类", payload.typeName)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "颜色",
                            modifier = Modifier.width(80.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ColorSwatch(hex = payload.colorHex, size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(payload.colorName, style = MaterialTheme.typography.bodyMedium)
                    }
                    ConfirmRow("单卷重量", Formatters.gramsToKgWithUnit(payload.unitWeightGrams))
                    ConfirmRow("卷数", "${payload.rolls} 卷")
                    ConfirmRow(
                        "总重量",
                        Formatters.gramsToKgWithUnit(payload.unitWeightGrams * payload.rolls)
                    )
                    ConfirmRow("单卷价格", Formatters.centsToYuanWithSymbol(payload.unitPriceCents))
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
private fun AddChip(onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text("新增") },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    )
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
