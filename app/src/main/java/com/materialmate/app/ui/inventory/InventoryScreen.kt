package com.materialmate.app.ui.inventory

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.repository.MaterialInfo
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorPick
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialRules
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.OriginalSpoolType
import com.materialmate.app.domain.PriceMath
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.ColorPickerContent
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.SortMenuChip
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.SpoolPickerField
import com.materialmate.app.ui.components.StatusDialog
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InventoryScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: InventoryViewModel = viewModel(factory = InventoryViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showSpools by rememberSaveable { mutableStateOf(false) }
    val tabs = rememberSaveableStateHolder()

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = !showSpools, onClick = { showSpools = false }, label = { Text("耗材") })
            FilterChip(selected = showSpools, onClick = { showSpools = true }, label = { Text("料盘") })
        }
        tabs.SaveableStateProvider(showSpools) {
            if (showSpools) SpoolStock(state, viewModel)
            else MaterialStock(state, viewModel)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MaterialStock(state: InventoryUiState, viewModel: InventoryViewModel) {
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    var detailsItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var editingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingGroup by remember { mutableStateOf<InventoryGroup?>(null) }
    var statusItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var bindingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var restoringItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var openSpoolId by remember { mutableStateOf<Long?>(null) }
    var searchInput by rememberSaveable { mutableStateOf("") }
    var expandedGroups by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })
    ) { mutableStateOf(emptySet()) }

    LaunchedEffect(Unit) { viewModel.onQueryChange(searchInput) }
    if (state.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val searching = state.query.isNotBlank()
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
                    value = searchInput,
                    onValueChange = {
                        searchInput = it.take(50)
                        viewModel.onQueryChange(searchInput)
                    },
                    // 胶囊形输入框里长标签会被轮廓缺口挤压换行，标签只留「搜索」两字，
                    // 完整范围提示放到 placeholder（聚焦后才显示）
                    label = { Text("搜索") },
                    placeholder = {
                        Text(
                            text = "品牌 / 颜色 / 短号 / 全单号 / 料盘 / 备注",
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
                        if (searchInput.isNotEmpty()) {
                            IconButton(onClick = {
                                searchInput = ""
                                viewModel.onQueryChange(searchInput)
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.groups.count { group -> group.items.any { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED } }} 组 · ${state.groups.sumOf { group -> group.items.count { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED } }} 卷可用",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    SortMenuChip(
                        options = InventorySort.entries,
                        selected = state.sort,
                        label = { it.label },
                        onSelect = viewModel::onSortChange
                    )
                }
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
            val expanded = searching || groupKey in expandedGroups
            // 分组标题吸顶：展开后滚动长列表时标题始终留在顶部，点「收起」只收起当前这一种耗材
            stickyHeader(key = "group:$groupKey") {
                InventoryGroupHeader(
                    group = group,
                    expanded = expanded,
                    onToggle = {
                        expandedGroups = if (expanded) expandedGroups - groupKey else expandedGroups + groupKey
                    }.takeUnless { searching },
                    onDeleteGroup = { deletingGroup = it }
                )
            }
            if (expanded) {
                items(
                    items = group.items,
                    key = { it.id }
                ) { item ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        val spool = state.spoolByItemId[item.id]
                        val loose = MaterialStatus.fromStorage(item.status) == MaterialStatus.LOOSE
                        RollCard(
                            item = item,
                            spool = spool,
                            onOpenDetails = { detailsItem = it },
                            onChangeStatus = { statusItem = it },
                            onSpool = when {
                                spool != null -> { { openSpoolId = spool.spool.id } }
                                canBindSpool(item) -> { { bindingItem = item } }
                                else -> null
                            }
                        )
                    }
                }
            }
        }
    }

    bindingPrompt?.let { prompt ->
        RequiredSpoolDialog(
            prompt = prompt,
            types = state.spoolTypes,
            available = state.spools.filter { it.isAvailable },
            onDismiss = viewModel::dismissBindingPrompt,
            onConfirm = viewModel::confirmBindingPrompt
        )
    }
    bindingItem?.let { item ->
        val brand = state.dictionaries.brands.firstOrNull { it.name == item.brandName }
        BindSpoolSheet(
            item = item,
            types = state.spoolTypes,
            available = state.spools.filter { it.isAvailable },
            defaultNewType = brand?.let { OriginalSpoolType.find(it, state.spoolTypes) },
            onDismiss = { bindingItem = null },
            onBindExisting = {
                viewModel.bindSpool(item, it)
                bindingItem = null
            },
            onBindNew = { typeId, detachable ->
                viewModel.bindNewSpool(item, typeId, detachable)
                bindingItem = null
            }
        )
    }
    detailsItem?.let { item ->
        val spool = state.spoolByItemId[item.id]
        RollDetailsSheet(
            item = item,
            spool = spool,
            onDismiss = { detailsItem = null },
            onAdjust = {
                detailsItem = null
                restoringItem = it
            },
            onEditInfo = {
                detailsItem = null
                editingItem = it
            },
            onChangeStatus = {
                detailsItem = null
                statusItem = it
            },
            onDelete = {
                detailsItem = null
                deletingItem = it
            },
            onSpool = when {
                spool != null -> { { openSpoolId = spool.spool.id } }
                canBindSpool(item) -> { { bindingItem = item } }
                else -> null
            }
        )
    }
    state.spools.firstOrNull { it.spool.id == openSpoolId }?.let {
        SpoolDetails(it, viewModel) { openSpoolId = null }
    }
    restoringItem?.let { item ->
        AlertDialog(
            onDismissRequest = { restoringItem = null },
            title = { Text("恢复散盘") },
            text = {
                Text(
                    if (item.remainingGrams == 0) "将 ${item.ticketNo} 恢复为「已用尽」并保留 0 g。"
                    else "将 ${item.ticketNo} 恢复为「已使用」并保留 ${item.remainingGrams} g，需要绑定一个料盘。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.restoreLooseMaterial(item)
                    restoringItem = null
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { restoringItem = null }) { Text("取消") } }
        )
    }

    editingItem?.let { item ->
        MaterialInfoDialog(
            item = item,
            dictionaries = state.dictionaries,
            spoolText = materialSpoolText(item, state.spoolByItemId[item.id]),
            onDismiss = { editingItem = null },
            onConfirm = { info ->
                viewModel.updateMaterial(item, info)
                editingItem = null
            }
        )
    }

    statusItem?.let { item ->
        StatusDialog(
            ticketNo = item.ticketNo,
            initialStatus = MaterialStatus.fromStorage(item.status),
            initialReason = item.discardReason,
            spoolNumber = state.spoolByItemId[item.id]?.number,
            onDismiss = { statusItem = null },
            onConfirm = { status, reason ->
                viewModel.updateStatus(item, status, reason)
                statusItem = null
            }
        )
    }

    deletingGroup?.let { group ->
        LinkedDeletionDialog(
            title = "删除整组耗材",
            message = "确定删除 ${group.brandName} · ${group.typeLabel} · ${group.colorName} · " +
                "单卷 ${Formatters.gramsToKg(group.unitWeightGrams)} kg 的全部 ${group.totalRollCount} 卷吗？",
            keepLabel = if (group.boundSpools.isNotEmpty()) "仅删除耗材，保留 ${group.boundSpools.size} 个料盘" else null,
            deleteBothLabel = "同时删除 ${group.boundSpools.size} 个关联料盘",
            keepExplanation = "可拆盘回到空闲，不可拆盘变为已用尽。",
            onDismissRequest = { deletingGroup = null },
            onConfirm = { deleteSpools ->
                viewModel.deleteGroup(group, deleteSpools)
                deletingGroup = null
            }
        )
    }

    deletingItem?.let { item ->
        val spool = state.spoolByItemId[item.id]
        LinkedDeletionDialog(
            title = "删除耗材",
            message = "确定删除 ${item.ticketNo} 吗？",
            keepLabel = spool?.let { "仅删除耗材，保留料盘 ${it.number}" },
            deleteBothLabel = "同时删除关联料盘",
            keepExplanation = spool?.let {
                if (it.spool.detachable) "料盘将回到空闲。" else "料盘将变为已用尽。"
            }.orEmpty(),
            onDismissRequest = { deletingItem = null },
            onConfirm = { deleteSpool ->
                viewModel.delete(item, spool, deleteSpool)
                deletingItem = null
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

internal val InventoryItemEntity.typeLabel: String
    get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"

@Composable
private fun InventoryGroupHeader(
    group: InventoryGroup,
    expanded: Boolean,
    onToggle: (() -> Unit)?,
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
            .then(if (onToggle == null) Modifier else Modifier.clickable(onClick = onToggle)),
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
                hexes = group.colorHexes,
                percent = percent,
                size = 56.dp,
                // 同一组色的卷在料盘上的圈层次序可以不同，用分组键做稳定种子
                paintSeed = group.storageKey.hashCode()
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    // 大标题只保留品牌与种类，子项移到副标题，避免组合名过长
                    text = "${group.brandName} · ${group.typeName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(hexes = group.colorHexes, size = 12.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = listOfNotNull(
                            group.colorName,
                            group.subtypeName.ifBlank { null },
                            "单卷 ${Formatters.gramsToKg(group.unitWeightGrams)} kg"
                        ).joinToString(" • "),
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
            if (onToggle != null) ExpandToggleChip(expanded = expanded)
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
    spool: SpoolRecord?,
    onOpenDetails: (InventoryItemEntity) -> Unit,
    onChangeStatus: (InventoryItemEntity) -> Unit,
    onSpool: (() -> Unit)?
) {
    val percent = Formatters.remainingPercent(item.remainingGrams, item.unitWeightGrams)
    val status = MaterialStatus.fromStorage(item.status)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            // 点击整张单卷卡打开详情：完整单号与各项维护操作都在抽屉里
            .clickable { onOpenDetails(item) },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(
                    text = shortRollNumber(item.ticketNo),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(status = status, onClick = { onChangeStatus(item) })
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = shortInboundDate(item.inboundDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(percent / 100f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "剩余 ${item.remainingGrams} g / ${item.unitWeightGrams} g · $percent%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    SpoolChip(item = item, spool = spool, onClick = onSpool)
                }
                if (status == MaterialStatus.DISCARDED && item.discardReason.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "废弃原因：${item.discardReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun materialSpoolText(item: InventoryItemEntity, spool: SpoolRecord?): String = when {
    spool != null -> spool.displayName
    item.spoolRegistered -> "无料盘"
    else -> "未登记料盘"
}

private fun canBindSpool(item: InventoryItemEntity): Boolean =
    item.remainingGrams > 0 && when (MaterialStatus.fromStorage(item.status)) {
        MaterialStatus.UNOPENED, MaterialStatus.IN_USE -> true
        MaterialStatus.USED_UP, MaterialStatus.DISCARDED, MaterialStatus.LOOSE -> false
    }

@Composable
internal fun StatusChip(
    status: MaterialStatus,
    onClick: () -> Unit
) {
    val containerColor = when (status) {
        MaterialStatus.UNOPENED -> MaterialTheme.colorScheme.secondaryContainer
        MaterialStatus.IN_USE -> MaterialTheme.colorScheme.tertiaryContainer
        MaterialStatus.USED_UP, MaterialStatus.LOOSE -> MaterialTheme.colorScheme.surfaceVariant
        MaterialStatus.DISCARDED -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (status) {
        MaterialStatus.UNOPENED -> MaterialTheme.colorScheme.onSecondaryContainer
        MaterialStatus.IN_USE -> MaterialTheme.colorScheme.onTertiaryContainer
        MaterialStatus.USED_UP, MaterialStatus.LOOSE -> MaterialTheme.colorScheme.onSurfaceVariant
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

/**
 * 编辑单卷耗材的全部信息：品牌 / 种类 / 子项 / 颜色 / 单卷重量 / 单卷价 / 入库日期 / 备注。
 * 品牌、种类、子项、颜色、日期变化时会按新组合重新生成入库单号。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaterialInfoDialog(
    item: InventoryItemEntity,
    dictionaries: InventoryDictionaries,
    spoolText: String,
    onDismiss: () -> Unit,
    onConfirm: (MaterialInfo) -> Unit
) {
    var brand by remember(item.id, dictionaries.brands) {
        mutableStateOf(dictionaries.brands.firstOrNull { it.name == item.brandName })
    }
    var type by remember(item.id, dictionaries.types) {
        mutableStateOf(dictionaries.types.firstOrNull { it.name == item.typeName })
    }
    var subtype by remember(item.id, dictionaries.subtypes) {
        mutableStateOf(
            dictionaries.subtypes.firstOrNull { it.name == item.subtypeName }
                ?: dictionaries.subtypes.firstOrNull()
        )
    }
    // 颜色改成多选：从库存记录里还原（自定义色用 HEX 作名称，字典里查不到也不影响保存）
    var colors by remember(item.id, item.colorName, item.colorHexes, item.colorHex) {
        mutableStateOf(
            ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
                .let { spec -> spec.names.indices.map { ColorPick(spec.names[it], spec.hexes[it]) } }
        )
    }
    var showColorPicker by remember { mutableStateOf(false) }
    var weight by remember(item.id, dictionaries.weights) {
        mutableStateOf(
            dictionaries.weights.firstOrNull { it.grams == item.unitWeightGrams }
                ?: dictionaries.weights.firstOrNull()
        )
    }
    var priceText by remember(item.id) {
        mutableStateOf(Formatters.centsToYuan(item.unitPriceCents))
    }
    var dateText by remember(item.id) { mutableStateOf(item.inboundDate) }
    var note by remember(item.id) { mutableStateOf(item.note) }

    val priceCents = PriceMath.parseInputToCents(priceText)
    val dateValid = runCatching { LocalDate.parse(dateText.trim()) }.isSuccess
    val canSave = brand != null && type != null && colors.isNotEmpty() && weight != null &&
        priceCents != null && dateValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑耗材信息") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "当前单号：${item.ticketNo}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                DialogPicker(
                    label = "耗材品牌",
                    options = dictionaries.brands,
                    selected = brand,
                    optionText = { it.name },
                    onSelect = { brand = it }
                )
                DialogPicker(
                    label = "耗材种类",
                    options = dictionaries.types,
                    selected = type,
                    optionText = { it.name },
                    onSelect = { type = it }
                )
                DialogPicker(
                    label = "耗材子项",
                    options = dictionaries.subtypes,
                    selected = subtype,
                    optionText = { it.name },
                    onSelect = { subtype = it }
                )
                DialogColorField(
                    picks = colors,
                    onClick = { showColorPicker = true }
                )
                DialogPicker(
                    label = "单卷重量",
                    options = dictionaries.weights,
                    selected = weight,
                    optionText = { "${Formatters.gramsToKg(it.grams)} kg" },
                    onSelect = { weight = it }
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it.take(32) },
                    label = { Text("单卷价") },
                    prefix = { Text("¥") },
                    singleLine = true,
                    isError = priceCents == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it.take(10) },
                    label = { Text("入库日期") },
                    placeholder = { Text("yyyy-MM-dd") },
                    singleLine = true,
                    isError = !dateValid,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpoolPickerField(value = spoolText, onClick = null, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(100) },
                        label = { Text("备注") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val selectedBrand = brand ?: return@TextButton
                    val selectedType = type ?: return@TextButton
                    if (colors.isEmpty()) return@TextButton
                    val colorSpec = ColorSpec.ofPicks(colors)
                    val selectedWeight = weight ?: return@TextButton
                    onConfirm(
                        MaterialInfo(
                            brandName = selectedBrand.name,
                            brandCode = selectedBrand.code,
                            typeName = selectedType.name,
                            subtypeName = subtype?.name.orEmpty(),
                            colorName = colorSpec.displayName,
                            colorCode = colorSpec.joinedCodes,
                            colorHex = colorSpec.primaryHex,
                            colorHexes = colorSpec.joinedHexes,
                            unitWeightGrams = selectedWeight.grams,
                            unitPriceCents = priceCents ?: return@TextButton,
                            inboundDate = dateText.trim(),
                            note = note
                        )
                    )
                },
                enabled = canSave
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

    // 选色单独一层窗口：色卡网格 + 长按自定义，确认后回到本窗口
    if (showColorPicker) {
        val subtypeName = subtype?.name.orEmpty()
        Dialog(
            onDismissRequest = { showColorPicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                // 高度跟着内容走，最多占屏幕八成多，避免固定高度留出大片空白
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .heightIn(max = 560.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                ColorPickerContent(
                    options = dictionaries.colors,
                    initial = colors,
                    maxColors = MaterialRules.maxColors(subtypeName),
                    allowCustom = MaterialRules.allowsMultipleColors(subtypeName),
                    onCancel = { showColorPicker = false },
                    onConfirm = { picks ->
                        // 与入库页一致：按字典顺序归一，避免同一组颜色因选取顺序不同而裂成两组
                        val order = dictionaries.colors
                            .mapIndexed { index, color -> color.name to index }
                            .toMap()
                        colors = picks.distinctBy { it.name }
                            .sortedBy { order[it.name] ?: Int.MAX_VALUE }
                        showColorPicker = false
                    }
                )
            }
        }
    }
}

/** 编辑窗口里的颜色字段：点开选色，展示最多三个色标。 */
@Composable
private fun DialogColorField(
    picks: List<ColorPick>,
    onClick: () -> Unit
) {
    Box {
        OutlinedTextField(
            value = picks.joinToString("/") { it.name },
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("耗材颜色") },
            leadingIcon = picks.takeIf { it.isNotEmpty() }?.let { current ->
                { ColorDots(hexes = current.map { it.hex }, size = 16.dp) }
            },
            trailingIcon = {
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = "选择颜色")
            },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DialogPicker(
    label: String,
    options: List<T>,
    selected: T?,
    optionText: (T) -> String,
    onSelect: (T) -> Unit,
    leading: (@Composable () -> Unit)? = null,
    optionLeading: (@Composable (T) -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = selected?.let(optionText) ?: "",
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
