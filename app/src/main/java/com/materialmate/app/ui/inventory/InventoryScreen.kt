package com.materialmate.app.ui.inventory

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.SpoolAmountDialog
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.StatusDialog

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InventoryScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: InventoryViewModel = viewModel(factory = InventoryViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var adjustingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingGroup by remember { mutableStateOf<InventoryGroup?>(null) }
    var statusItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 0.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
            item {
                Box(
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp)
                ) {
                    StatsGrid(state.stats)
                }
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
                            text = "耗材品牌 / 耗材种类 / 耗材子项 / 耗材颜色 / 单号 / 备注",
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            if (state.groups.isEmpty()) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        EmptyState(isEmptyInventory = state.isEmpty)
                    }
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
                    onToggle = { expandedGroups[groupKey] = !expanded },
                    onDeleteGroup = { deletingGroup = it }
                )
            }
            if (expanded) {
                items(
                    items = group.items,
                    key = { it.id }
                ) { item ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        RollCard(
                            item = item,
                            onAdjust = { adjustingItem = it },
                            onChangeStatus = { statusItem = it },
                            onDelete = { deletingItem = it }
                        )
                    }
                }
            }
        }
    }

    adjustingItem?.let { item ->
        SpoolAmountDialog(
            brandLine = "${item.brandName} · ${item.typeLabel} · ${item.colorName}",
            colorHex = item.colorHex,
            unitWeightGrams = item.unitWeightGrams,
            initialGrams = item.remainingGrams,
            initialNote = item.note,
            onDismiss = { adjustingItem = null },
            onConfirm = { grams, note ->
                viewModel.updateRoll(item, grams, note)
                adjustingItem = null
            }
        )
    }

    statusItem?.let { item ->
        StatusDialog(
            ticketNo = item.ticketNo,
            initialStatus = MaterialStatus.fromStorage(item.status),
            initialReason = item.discardReason,
            onDismiss = { statusItem = null },
            onConfirm = { status, reason ->
                viewModel.updateStatus(item, status, reason)
                statusItem = null
            }
        )
    }

    deletingGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { deletingGroup = null },
            title = { Text("删除整组耗材") },
            text = {
                Text(
                    "确定删除 ${group.brandName} · ${group.typeLabel} · ${group.colorName} · " +
                        "单卷 ${group.unitWeightGrams} g 的全部 ${group.rollCount} 卷吗？删除后不可恢复。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGroup(group)
                        deletingGroup = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingGroup = null }) {
                    Text("取消")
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
                value = "${stats.remainingGrams} g",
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
                title = "耗材种类",
                value = "${stats.typeCount} 项",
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
    get() = "$brandName|$typeName|$subtypeName|$colorName|$unitWeightGrams"

private val InventoryItemEntity.typeLabel: String
    get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"

@Composable
private fun InventoryGroupHeader(
    group: InventoryGroup,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDeleteGroup: (InventoryGroup) -> Unit
) {
    val percent = Formatters.remainingPercent(group.remainingGrams, group.totalGrams)
    // 分组头改为通栏：左右顶到屏幕边缘，吸顶时顶部也贴边；底部保留 20dp 圆角
    val headerShape = RoundedCornerShape(
        topStart = 0.dp,
        topEnd = 0.dp,
        bottomStart = 20.dp,
        bottomEnd = 20.dp
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 18.dp,
                shape = headerShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.62f),
                spotColor = Color.Black.copy(alpha = 0.62f)
            )
            .clip(headerShape)
            .clickable(onClick = onToggle),
        shape = headerShape,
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
                    text = "${group.brandName} · ${group.typeLabel}",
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
                        text = "${group.colorName} · 单卷 ${group.unitWeightGrams} g",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.rollCount} 卷 · " +
                        "${group.remainingGrams}/${group.totalGrams} g · $percent%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            // 整组删除：品牌 + 种类 + 子项 + 颜色 + 单卷重量相同的一批耗材一次删掉
            IconButton(
                onClick = { onDeleteGroup(group) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除该组耗材",
                    tint = MaterialTheme.colorScheme.error
                )
            }
            // 展开与折叠共用同一个胶囊按钮，只切换图标方向与文字
            ExpandToggleChip(expanded = expanded)
        }
    }
}

@Composable
private fun ExpandToggleChip(expanded: Boolean) {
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
                imageVector = if (expanded) {
                    Icons.Outlined.ExpandLess
                } else {
                    Icons.Outlined.ExpandMore
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun RollCard(
    item: InventoryItemEntity,
    onAdjust: (InventoryItemEntity) -> Unit,
    onChangeStatus: (InventoryItemEntity) -> Unit,
    onDelete: (InventoryItemEntity) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            // 点击整张单卷卡即可打开剩余量调整窗口
            .clickable { onAdjust(item) },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            RollRow(
                item = item,
                onAdjust = onAdjust,
                onChangeStatus = onChangeStatus,
                onDelete = onDelete
            )
        }
    }
}

@Composable
private fun RollRow(
    item: InventoryItemEntity,
    onAdjust: (InventoryItemEntity) -> Unit,
    onChangeStatus: (InventoryItemEntity) -> Unit,
    onDelete: (InventoryItemEntity) -> Unit
) {
    val percent = Formatters.remainingPercent(item.remainingGrams, item.unitWeightGrams)
    val status = MaterialStatus.fromStorage(item.status)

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
            StatusChip(
                status = status,
                onClick = { onChangeStatus(item) }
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
                text = "单卷 ${item.unitWeightGrams} g",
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
                    text = "剩余 ${item.remainingGrams} g · $percent%",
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
                if (status == MaterialStatus.DISCARDED && item.discardReason.isNotBlank()) {
                    Text(
                        text = "废弃原因：${item.discardReason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = { onAdjust(item) }) {
                Icon(Icons.Outlined.Edit, contentDescription = "调整剩余量")
            }
            IconButton(onClick = { onDelete(item) }) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除")
            }
        }
    }
}

@Composable
private fun StatusChip(
    status: MaterialStatus,
    onClick: () -> Unit
) {
    val containerColor = when (status) {
        MaterialStatus.IN_STOCK -> MaterialTheme.colorScheme.secondaryContainer
        MaterialStatus.USED_UP -> MaterialTheme.colorScheme.surfaceVariant
        MaterialStatus.DISCARDED -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (status) {
        MaterialStatus.IN_STOCK -> MaterialTheme.colorScheme.onSecondaryContainer
        MaterialStatus.USED_UP -> MaterialTheme.colorScheme.onSurfaceVariant
        MaterialStatus.DISCARDED -> MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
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
