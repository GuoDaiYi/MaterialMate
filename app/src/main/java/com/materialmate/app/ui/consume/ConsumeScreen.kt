package com.materialmate.app.ui.consume

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.inventory.RequiredSpoolDialog
import com.materialmate.app.ui.inventory.typeLabel
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsumeScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: ConsumeViewModel = viewModel(factory = ConsumeViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    // 选中一卷后把登记面板顶到下方，同时把该卷滚到列表可见区域，避免被面板挡住
    LaunchedEffect(state.selected?.item?.id) {
        val id = state.selected?.item?.id ?: return@LaunchedEffect
        val index = state.rolls.indexOfFirst { it.item.id == id }
        if (index >= 0) {
            // 等登记面板完成一次布局、列表视口缩小时再滚动，否则选中项会被面板盖住
            delay(120)
            listState.animateScrollToItem(index + 3)
        }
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { ConsumeSummaryCard(state) }

            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    label = { Text("搜索") },
                    placeholder = {
                        Text(
                            text = "品牌 / 颜色 / 短号 / 单号 / 料盘",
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
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier.padding(horizontal = 2.dp),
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
                }
            }

            if (state.rolls.isEmpty()) {
                item {
                    EmptyConsumeState(
                        hasAny = state.allCount > 0,
                        hasQuery = state.query.isNotBlank()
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

            if (state.allCount > 0) {
                item {
                    Text(
                        text = "散盘、已废弃和已用尽的耗材不在此页登记消耗。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                    )
                }
            }
        }

        state.selected?.let { selected ->
            ConsumePanel(
                state = state,
                selected = selected,
                onInputChange = viewModel::onConsumeInputChange,
                onQuickAmount = viewModel::setQuickAmount,
                onClear = viewModel::clearSelection,
                onConfirm = viewModel::confirm
            )
        }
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
}

@Composable
private fun ConsumeSummaryCard(state: ConsumeUiState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "本月估算消耗",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = Formatters.gramsToKgWithUnit(state.monthUsageGrams),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = "折合 ${Formatters.centsToYuanWithSymbol(state.monthUsageCostCents)} · 按剩余量摊分",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            state.monthUsageTrendPercent?.let { trend ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (trend > 0) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (trend > 0) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                ) {
                    Text(
                        text = if (trend > 0) "↑ $trend% 较上月" else "↓ ${-trend}% 较上月",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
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
    val colorSpec = remember(roll.item.id, roll.item.colorName, roll.item.colorHexes, roll.item.colorHex) {
        ColorSpec.fromItem(roll.item.colorName, roll.item.colorHexes, roll.item.colorHex)
    }
    val shape = RoundedCornerShape(18.dp)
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorDots(hexes = colorSpec.hexes, size = 24.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${roll.item.brandName} · ${roll.item.typeLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
                    text = roll.status.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsumePanel(
    state: ConsumeUiState,
    selected: ConsumableRoll,
    onInputChange: (String) -> Unit,
    onQuickAmount: (Int) -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit
) {
    val colorSpec = remember(selected.item.id, selected.item.colorName, selected.item.colorHexes, selected.item.colorHex) {
        ColorSpec.fromItem(selected.item.colorName, selected.item.colorHexes, selected.item.colorHex)
    }
    val percent = Formatters.remainingPercent(selected.remainingGrams, selected.item.unitWeightGrams)
    val quickAmounts = listOf(10, 20, 50, 100)
        .filter { it < selected.remainingGrams }
        .toMutableList()
        .apply { add(selected.remainingGrams) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "登记消耗",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${selected.shortNumber} · ${selected.item.brandName} · " +
                            "${selected.item.typeLabel} · ${selected.item.colorName}",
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

            Row(verticalAlignment = Alignment.CenterVertically) {
                SpoolGauge(
                    hexes = colorSpec.hexes,
                    percent = percent,
                    size = 56.dp,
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
                        text = "单卷 ${Formatters.gramsToKg(selected.item.unitWeightGrams)} kg · $percent%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "消耗后",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${state.remainingAfter ?: selected.remainingGrams} g",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = (state.statusAfter ?: selected.status).label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickAmounts.forEach { amount ->
                    val isLast = amount == selected.remainingGrams
                    AmountChip(
                        label = if (isLast) "用完" else "$amount g",
                        selected = state.consumeGrams == amount,
                        onClick = { onQuickAmount(amount) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.consumeInput,
                onValueChange = onInputChange,
                label = { Text("本次消耗") },
                suffix = { Text("g") },
                singleLine = true,
                isError = state.inputError != null,
                supportingText = {
                    Text(state.inputError ?: "输入本次消耗克数")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onConfirm,
                enabled = state.canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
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
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
        Text(
            text = if (hasAny) "换个关键词试试，或先到库存页处理散盘 / 已用尽耗材" else "先去「入库」登记第一份耗材吧",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
