package com.materialmate.app.ui.inbound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import com.materialmate.app.ui.components.ColorSwatch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboundScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PickerField(
                label = "品牌",
                options = state.dictionaries.brands,
                selectedText = state.selectedBrand?.name,
                optionText = { it.name },
                onSelect = { viewModel.onBrandSelected(it.id) },
                modifier = Modifier.weight(1f)
            )
            PickerField(
                label = "种类",
                options = state.dictionaries.types,
                selectedText = state.selectedType?.name,
                optionText = { it.name },
                onSelect = { viewModel.onTypeSelected(it.id) },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PickerField(
                label = "颜色",
                options = state.dictionaries.colors,
                selectedText = state.selectedColor?.name,
                optionText = { it.name },
                onSelect = { viewModel.onColorSelected(it.id) },
                modifier = Modifier.weight(1f),
                leading = state.selectedColor?.let { color ->
                    { ColorSwatch(hex = color.hex, size = 18.dp) }
                },
                optionLeading = { color -> ColorSwatch(hex = color.hex, size = 18.dp) }
            )
            PickerField(
                label = "单卷重量",
                options = state.dictionaries.weights,
                selectedText = state.selectedWeight?.let {
                    "${Formatters.gramsToKg(it.grams)} kg"
                },
                optionText = { "${Formatters.gramsToKg(it.grams)} kg" },
                onSelect = { viewModel.onWeightSelected(it.id) },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = state.rollsInput,
                onValueChange = viewModel::onRollsChange,
                label = { Text("卷数") },
                singleLine = true,
                isError = state.rollsError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = state.unitPriceInput,
                onValueChange = viewModel::onUnitPriceChange,
                label = { Text("单卷价(元)") },
                singleLine = true,
                isError = state.unitPriceError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = state.totalPriceInput,
                onValueChange = viewModel::onTotalPriceChange,
                label = { Text("总价(元)") },
                singleLine = true,
                isError = state.totalPriceError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f)
            )
        }

        OutlinedTextField(
            value = state.note,
            onValueChange = viewModel::onNoteChange,
            label = { Text("备注（可选）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "总重量 ${Formatters.gramsToKgWithUnit(state.totalWeightGrams)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${state.effectiveRolls} 卷",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Button(
            onClick = viewModel::requestConfirm,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("确认入库")
        }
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
