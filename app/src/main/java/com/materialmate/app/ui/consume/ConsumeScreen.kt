package com.materialmate.app.ui.consume

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.FilterMenuChip
import com.materialmate.app.ui.components.SortMenuChip
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.inventory.RequiredSpoolDialog
import com.materialmate.app.ui.inventory.typeLabel

private val CONSUME_PRESETS = listOf(50, 100, 200)

@Composable
fun ConsumeScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: ConsumeViewModel = viewModel(factory = ConsumeViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var queryField by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.query, TextRange(state.query.length)))
    }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = queryField,
                    onValueChange = { raw ->
                        val limited = limitSearchField(raw)
                        queryField = limited
                        viewModel.onQueryChange(limited.text)
                    },
                    label = { Text("搜索") },
                    placeholder = {
                        Text(
                            text = "品牌 / 颜色 / 单号 / 料盘",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (queryField.text.isNotEmpty()) {
                            IconButton(onClick = {
                                queryField = TextFieldValue("")
                                viewModel.onQueryChange("")
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterMenuChip(
                        title = "品牌",
                        selected = state.filters.brand,
                        options = state.brandOptions,
                        optionLabel = { it },
                        onSelect = viewModel::onBrandFilterChange
                    )
                    FilterMenuChip(
                        title = "种类",
                        selected = state.filters.type,
                        options = state.typeOptions,
                        optionLabel = { it },
                        onSelect = viewModel::onTypeFilterChange
                    )
                    FilterMenuChip(
                        title = "状态",
                        selected = state.filters.status,
                        options = listOf(MaterialStatus.IN_USE, MaterialStatus.UNOPENED),
                        optionLabel = { it.label },
                        onSelect = viewModel::onStatusFilterChange
                    )
                    if (state.filters.isActive) {
                        TextButton(onClick = viewModel::clearFilters) { Text("清除") }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "可消耗耗材",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${state.rolls.size} 卷",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    SortMenuChip(
                        options = ConsumeSort.entries,
                        selected = state.sort,
                        label = { it.label },
                        onSelect = viewModel::onSortChange
                    )
                }
            }

            if (state.rolls.isEmpty()) {
                item {
                    EmptyConsumeState(
                        hasAny = state.allCount > 0,
                        hasQuery = state.query.isNotBlank() || state.filters.isActive
                    )
                }
            }

            items(state.rolls, key = { it.item.id }) { roll ->
                ConsumableRow(
                    roll = roll,
                    selected = state.selected?.item?.id == roll.item.id,
                    onClick = { viewModel.select(roll) }
                )
            }
        }
    }

    state.selected?.let { selected ->
        ConsumeSheet(
            state = state,
            selected = selected,
            onInputChange = viewModel::onConsumeInputChange,
            onQuickAmount = viewModel::setQuickAmount,
            onClear = viewModel::clearSelection,
            onConfirm = viewModel::confirm
        )
    }

    bindingPrompt?.let { prompt ->
        RequiredSpoolDialog(
            prompt = prompt,
            types = state.spoolTypes,
            available = state.availableSpools,
            onDismiss = viewModel::dismissBindingPrompt,
            onConfirm = viewModel::confirmBindingPrompt
        )
    }

    state.result?.let { result ->
        LaunchedEffect(result) {
            val outcome = snackbarHostState.showSnackbar(
                message = "已登记消耗 ${result.grams} g · 剩余 ${result.remainingAfter} g",
                actionLabel = "撤回",
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (outcome == SnackbarResult.ActionPerformed) {
                viewModel.undoLastConsume()
            } else {
                viewModel.dismissResult()
            }
        }
    }
}

@Composable
private fun ConsumableRow(
    roll: ConsumableRoll,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorSpec = roll.colorSpec
    val percent = Formatters.remainingPercent(roll.remainingGrams, roll.item.unitWeightGrams)
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpoolGauge(
                hexes = colorSpec.hexes,
                percent = percent,
                size = 42.dp,
                paintSeed = roll.item.id.hashCode()
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(hexes = colorSpec.hexes, size = 10.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${roll.item.brandName} · ${roll.item.typeLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${roll.shortNumber} · ${roll.item.colorName} · " +
                        (roll.spool?.number ?: "无料盘"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${roll.remainingGrams} g",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ConsumeSheet(
    state: ConsumeUiState,
    selected: ConsumableRoll,
    onInputChange: (String) -> Unit,
    onQuickAmount: (Int) -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colorSpec = selected.colorSpec
    val percent = Formatters.remainingPercent(selected.remainingGrams, selected.item.unitWeightGrams)
    val after = state.remainingAfter ?: selected.remainingGrams
    var amountField by rememberSaveable(selected.item.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(state.consumeInput, TextRange(state.consumeInput.length)))
    }

    ModalBottomSheet(
        onDismissRequest = onClear,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.32f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "登记消耗",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${selected.shortNumber} · ${selected.item.brandName} · " +
                            selected.item.typeLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.Close, contentDescription = "取消选择")
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpoolGauge(
                    hexes = colorSpec.hexes,
                    percent = percent,
                    size = 58.dp,
                    paintSeed = selected.item.id.hashCode()
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "剩余 ${selected.remainingGrams} g",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${selected.item.colorName} · $percent%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "消耗后",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$after g",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CONSUME_PRESETS.forEach { amount ->
                    AmountChip(
                        label = "$amount g",
                        selected = state.consumeGrams == amount,
                        enabled = amount < selected.remainingGrams,
                        onClick = {
                            val text = amount.toString()
                            amountField = TextFieldValue(text, TextRange(text.length))
                            onQuickAmount(amount)
                        }
                    )
                }
                AmountChip(
                    label = "用尽",
                    selected = state.consumeGrams == selected.remainingGrams,
                    enabled = true,
                    onClick = {
                        val text = selected.remainingGrams.toString()
                        amountField = TextFieldValue(text, TextRange(text.length))
                        onQuickAmount(selected.remainingGrams)
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = amountField,
                onValueChange = { raw ->
                    val sanitized = sanitizeConsumeField(raw)
                    amountField = sanitized
                    onInputChange(sanitized.text)
                },
                label = { Text("本次消耗") },
                suffix = { Text("g") },
                singleLine = true,
                isError = state.inputError != null,
                supportingText = state.inputError?.let { error -> { Text(error) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onConfirm,
                enabled = state.canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    when {
                        state.saving -> "登记中…"
                        state.consumeGrams != null -> "确认消耗 ${state.consumeGrams} g"
                        else -> "确认消耗"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AmountChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surface
        },
        contentColor = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun EmptyConsumeState(hasAny: Boolean, hasQuery: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 36.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.WaterDrop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = when {
                hasQuery -> "没有匹配的耗材"
                hasAny -> "当前没有可消耗的耗材"
                else -> "暂无可消耗耗材"
            },
            style = MaterialTheme.typography.titleMedium
        )
    }
}
