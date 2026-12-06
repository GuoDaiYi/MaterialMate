package com.materialmate.app.ui.inventory

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.SpoolGauge

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InventoryScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: InventoryViewModel = viewModel(factory = InventoryViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var editingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
            item {
                StatsGrid(state.stats)
            }

            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    // 胶囊形输入框里长标签会被轮廓缺口挤压换行，标签只留「搜索」两字，
                    // 完整范围提示放到 placeholder（聚焦后才显示）
                    label = { Text("搜索") },
                    placeholder = {
                        Text(
                            text = "品牌 / 种类 / 颜色 / 单号 / 备注",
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

            if (state.groups.isEmpty()) {
                item {
                    EmptyState(isEmptyInventory = state.isEmpty)
                }
            }

        state.groups.forEach { group ->
            val groupKey = group.storageKey
            val expanded = state.query.isNotBlank() || expandedGroups[groupKey] == true
            // 分组标题吸顶：展开后滚动长列表时标题始终留在顶部，点「收起」只收起当前这一种耗材
            stickyHeader(key = "group:$groupKey") {
                InventoryGroupHeader(
                    group = group,
                    expanded = expanded,
                    onToggle = { expandedGroups[groupKey] = !expanded }
                )
            }
            if (expanded) {
                items(
                    items = group.items,
                    key = { it.id }
                ) { item ->
                    RollCard(
                        item = item,
                        onEdit = { editingItem = it },
                        onDelete = { deletingItem = it }
                    )
                }
            }
        }
    }

    editingItem?.let { item ->
        EditRollDialog(
            item = item,
            onDismiss = { editingItem = null },
            onConfirm = { remaining, note ->
                if (viewModel.updateRoll(item, remaining, note)) {
                    editingItem = null
                    true
                } else {
                    false
                }
            }
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("删除库存") },
            text = {
                Text("确定删除 ${item.ticketNo} 吗？删除后不可恢复。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(item)
                        deletingItem = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun StatsGrid(stats: InventoryStats) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(
                title = "在库卷数",
                value = "${stats.rollCount} 卷",
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "剩余合计",
                value = "${Formatters.gramsToKg(stats.remainingGrams)} kg",
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard(
                title = "估算价值",
                value = Formatters.centsToYuanWithSymbol(stats.estimatedValueCents),
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "选项字典",
                value = "${stats.dictionaryCount} 项",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val InventoryGroup.storageKey: String
    get() = "$brandName|$typeName|$colorName|$unitWeightGrams"

@Composable
private fun InventoryGroupHeader(
    group: InventoryGroup,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val percent = Formatters.remainingPercent(group.remainingGrams, group.totalGrams)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(20.dp),
        // 分组头是「块级」信息：灰底无描边，与下方白色单卷卡形成层级差
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpoolGauge(
                hex = group.colorHex,
                percent = percent,
                size = 56.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${group.brandName} · ${group.typeName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorSwatch(hex = group.colorHex, size = 12.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${group.colorName} · 单卷 " +
                            Formatters.gramsToKgWithUnit(group.unitWeightGrams),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.rollCount} 卷 · 剩余 " +
                        "${Formatters.gramsToKg(group.remainingGrams)} / " +
                        "${Formatters.gramsToKg(group.totalGrams)} kg · $percent%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            if (expanded) {
                // 展开时明确显示「收起」，标题吸顶后随时可点，只收起当前这一种耗材
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ExpandLess,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text("收起", style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "展开"
                )
            }
        }
    }
}

@Composable
private fun RollCard(
    item: InventoryItemEntity,
    onEdit: (InventoryItemEntity) -> Unit,
    onDelete: (InventoryItemEntity) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            RollRow(item = item, onEdit = onEdit, onDelete = onDelete)
        }
    }
}

@Composable
private fun RollRow(
    item: InventoryItemEntity,
    onEdit: (InventoryItemEntity) -> Unit,
    onDelete: (InventoryItemEntity) -> Unit
) {
    val percent = Formatters.remainingPercent(item.remainingGrams, item.unitWeightGrams)

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.ticketNo,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${Formatters.centsToYuanWithSymbol(item.unitPriceCents)}/卷",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "单卷 ${Formatters.gramsToKgWithUnit(item.unitWeightGrams)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = "入库 ${item.inboundDate}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            SpoolGauge(
                hex = item.colorHex,
                percent = percent,
                size = 40.dp
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "剩余 ${Formatters.gramsToKg(item.remainingGrams)} kg · $percent%",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.note.ifBlank { "无备注" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { onEdit(item) }) {
                Icon(Icons.Outlined.Edit, contentDescription = "修改")
            }
            IconButton(onClick = { onDelete(item) }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除")
            }
        }
    }
}

@Composable
private fun EmptyState(isEmptyInventory: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Inventory2,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp)
        )
        Text(
            text = if (isEmptyInventory) "暂无库存" else "没有找到匹配的库存",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = if (isEmptyInventory) "去「入库」登记第一份耗材吧" else "换个关键词试试",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EditRollDialog(
    item: InventoryItemEntity,
    onDismiss: () -> Unit,
    onConfirm: (remainingText: String, note: String) -> Boolean
) {
    var remaining by remember(item.id) {
        mutableStateOf(Formatters.gramsToKg(item.remainingGrams))
    }
    var note by remember(item.id) { mutableStateOf(item.note) }

    val error = if (remaining.isBlank()) {
        "请输入剩余重量"
    } else {
        val parsed = Formatters.parseKgToGrams(remaining)
        when {
            parsed == null -> "请输入正确的数字"
            parsed > item.unitWeightGrams -> "不能超过单卷重量"
            else -> null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改库存") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${item.brandName} · ${item.typeName} · ${item.colorName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "单卷重量 ${Formatters.gramsToKgWithUnit(item.unitWeightGrams)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = remaining,
                    onValueChange = { input ->
                        remaining = Formatters.sanitizeDecimalInput(
                            input = input,
                            maxDecimals = 3,
                            maxIntegerDigits = 4
                        )
                    },
                    label = { Text("剩余重量（kg）") },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(100) },
                    label = { Text("备注") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(remaining, note) },
                enabled = error == null
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
