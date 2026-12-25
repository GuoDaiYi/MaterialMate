package com.materialmate.app.ui.inventory

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.materialmate.app.data.local.entity.WeightPresetEntity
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
import com.materialmate.app.ui.components.FilterMenuChip
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.SpoolPickerField
import com.materialmate.app.ui.components.StatusDialog
import com.materialmate.app.ui.components.filamentDisplayColor
import com.materialmate.app.ui.theme.EditorialUnderlineTabs
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.WorkshopInsetBlock
import com.materialmate.app.ui.theme.WorkshopSearchField
import com.materialmate.app.ui.theme.WorkshopSegmentedControl
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.subTabSlideTransition
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** 编辑窗口里「当前重量不在单卷重量字典中」时使用的占位 id（真实字典 id 均为正数）。 */
private const val NON_DICTIONARY_WEIGHT_ID = -1L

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

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .collect { message ->
                val text = message ?: return@collect
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(text)
            }
    }

    val s = appStrings
    Column(Modifier.fillMaxSize()) {
        EditorialUnderlineTabs(
            options = listOf(false, true),
            selected = showSpools,
            label = { if (it) s.subTabSpools else s.subTabMaterials },
            onSelect = { showSpools = it },
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        AnimatedContent(
            targetState = showSpools,
            transitionSpec = { subTabSlideTransition(forward = targetState && !initialState) },
            contentKey = { it },
            label = "inventorySubTab"
        ) { spoolsSelected ->
            tabs.SaveableStateProvider(spoolsSelected) {
                if (spoolsSelected) SpoolStock(state, viewModel)
                else MaterialStock(state, viewModel)
            }
        }
    }

    // 反向跳转：从「料盘详情」点按绑定耗材卡直接打开该卷详情，并完整支持维护操作。
    var jumpedEditing by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var jumpedStatus by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var jumpedDeleting by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var jumpedRestoring by remember { mutableStateOf<InventoryItemEntity?>(null) }
    state.jumpedMaterialDetail?.let { item ->
        val spool = state.spoolByItemId[item.id]
            ?: state.spoolTab.spools.firstOrNull { it.spool.itemId == item.id }
        RollDetailsSheet(
            item = item,
            spool = spool,
            onDismiss = viewModel::closeJumpedMaterial,
            onAdjust = {
                viewModel.closeJumpedMaterial()
                jumpedRestoring = it
            },
            onEditInfo = {
                viewModel.closeJumpedMaterial()
                jumpedEditing = it
            },
            onChangeStatus = {
                viewModel.closeJumpedMaterial()
                jumpedStatus = it
            },
            onDelete = {
                viewModel.closeJumpedMaterial()
                jumpedDeleting = it
            },
            onSpool = spool?.let { s -> { viewModel.openSpool(s.spool.id) } }
        )
    }
    jumpedRestoring?.let { item ->
        AlertDialog(
            onDismissRequest = { jumpedRestoring = null },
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
                    jumpedRestoring = null
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { jumpedRestoring = null }) { Text("取消") } }
        )
    }
    jumpedEditing?.let { item ->
        MaterialInfoDialog(
            item = item,
            dictionaries = state.dictionaries,
            spoolText = materialSpoolText(item, state.spoolByItemId[item.id] ?: state.spoolTab.spools.firstOrNull { it.spool.itemId == item.id }),
            onDismiss = { jumpedEditing = null },
            onConfirm = { info ->
                viewModel.updateMaterial(item, info)
                jumpedEditing = null
            }
        )
    }
    jumpedStatus?.let { item ->
        val spool = state.spoolByItemId[item.id] ?: state.spoolTab.spools.firstOrNull { it.spool.itemId == item.id }
        StatusDialog(
            ticketNo = item.ticketNo,
            initialStatus = MaterialStatus.fromStorage(item.status),
            initialReason = item.discardReason,
            spoolNumber = spool?.number,
            onDismiss = { jumpedStatus = null },
            onConfirm = { status, reason ->
                viewModel.updateStatus(item, status, reason)
                jumpedStatus = null
            }
        )
    }
    jumpedDeleting?.let { item ->
        val spool = state.spoolByItemId[item.id] ?: state.spoolTab.spools.firstOrNull { it.spool.itemId == item.id }
        LinkedDeletionDialog(
            title = "删除耗材",
            message = "确定删除 ${item.ticketNo} 吗？",
            keepLabel = spool?.let { "仅删除耗材，保留料盘 ${it.number}" },
            deleteBothLabel = "同时删除关联料盘",
            keepExplanation = spool?.let {
                if (it.spool.detachable) "料盘将回到空闲。" else "料盘将变为已用尽。"
            }.orEmpty(),
            onDismissRequest = { jumpedDeleting = null },
            onConfirm = { deleteSpool ->
                viewModel.delete(item, spool, deleteSpool)
                jumpedDeleting = null
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MaterialStock(state: InventoryUiState, viewModel: InventoryViewModel) {
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    val groupDeletion by viewModel.groupDeletion.collectAsStateWithLifecycle()
    var detailsItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var editingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var deletingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var statusItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var bindingItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var restoringItem by remember { mutableStateOf<InventoryItemEntity?>(null) }
    var searchInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.onQueryChange(searchInput) }
    // Expansion state lives in the ViewModel so a revision refresh can drop
    // groups that no longer exist in the loaded page (and collapse them).
    // Binding dialogs need the bounded idle-spool list, loaded only while open.
    LaunchedEffect(bindingPrompt != null) {
        if (bindingPrompt != null) viewModel.openSpoolPicker() else viewModel.closeSpoolPicker()
    }
    if (state.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val s = appStrings
    val searching = state.query.isNotBlank()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
            item {
                Box(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    InventoryStatsBar(state.stats)
                }
            }

            item {
                WorkshopSearchField(
                    value = searchInput,
                    onValueChange = {
                        searchInput = it.take(50)
                        viewModel.onQueryChange(searchInput)
                    },
                    placeholder = s.searchInventoryPlaceholder,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.groupsAndRolls(state.totalGroups, state.totalRolls) +
                            if (state.groups.size < state.totalGroups) s.shownGroups(state.groups.size) else "",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    FilterMenuChip(
                        title = s.statusFilter,
                        selected = state.filters.status,
                        options = MaterialStatus.entries.toList(),
                        optionLabel = { s.materialStatusLabel(it) },
                        onSelect = viewModel::onStatusFilterChange
                    )
                    if (state.filters.isActive) {
                        TextButton(onClick = viewModel::clearFilters) { Text(s.clear) }
                    }
                }
            }

            if (state.groups.isEmpty()) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        EmptyState(
                            isEmptyInventory = state.isEmpty,
                            hasFilter = state.query.isNotBlank() || state.filters.isActive
                        )
                    }
                }
            }

        state.groups.forEach { group ->
            val groupKey = group.storageKey
            val expanded = searching || groupKey in state.expandedGroupKeys
            // 分组标题吸顶：展开后滚动长列表时标题始终留在顶部，点「收起」只收起当前这一种耗材
            stickyHeader(key = "group:$groupKey") {
                InventoryGroupHeader(
                    group = group,
                    expanded = expanded,
                    onToggle = if (searching) null else ({ viewModel.toggleGroup(groupKey) }),
                    onDeleteGroup = { viewModel.requestDeleteGroup(it) }
                )
            }
            if (expanded) {
                items(
                    items = group.items,
                    key = { it.id }
                ) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                            .padding(horizontal = 20.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(start = 14.dp, end = 12.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            val spool = state.spoolByItemId[item.id]
                            RollCard(
                                item = item,
                                spool = spool,
                                onOpenDetails = { detailsItem = it },
                                onChangeStatus = { statusItem = it },
                                onSpool = when {
                                    spool != null -> { { viewModel.openSpool(spool.spool.id) } }
                                    canBindSpool(item) -> { {
                                        bindingItem = item
                                        viewModel.openSpoolPicker()
                                    } }
                                    else -> null
                                }
                            )
                        }
                    }
                }
                if (group.hasMoreItems) {
                    item(key = "more-items:$groupKey") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val loadingItems = groupKey in state.loadingItemKeys
                            OutlinedButton(
                                onClick = { viewModel.loadMoreGroupItems(groupKey) },
                                enabled = !loadingItems
                            ) {
                                if (loadingItems) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    if (loadingItems) "正在加载单卷…"
                                    else "加载更多单卷（已显示 ${group.items.size} / ${group.rollCount} 卷）"
                                )
                            }
                        }
                    }
                }
            }
        }
        if (state.hasMoreGroups) {
            item(key = "load-more-groups") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = viewModel::loadMoreGroups,
                        enabled = !state.loadingMoreGroups
                    ) {
                        if (state.loadingMoreGroups) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (state.loadingMoreGroups) "正在加载分组…"
                            else "加载更多分组（已显示 ${state.groups.size} / ${state.totalGroups} 组）"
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
            available = state.spoolPicker.spools,
            onDismiss = viewModel::dismissBindingPrompt,
            onConfirm = viewModel::confirmBindingPrompt,
            availableLoaded = state.spoolPicker.loaded && state.spoolPicker.query.isBlank(),
            noAvailableSpools = state.spoolPicker.loaded &&
                state.spoolPicker.query.isBlank() && state.spoolPicker.totalCount == 0,
            picker = { selectedId, onSelect ->
                BoundedAvailableSpoolPicker(
                    picker = state.spoolPicker,
                    selectedId = selectedId,
                    onSelect = onSelect,
                    onQueryChange = viewModel::onSpoolPickerQueryChange,
                    onLoadMore = viewModel::loadMoreSpoolPicker
                )
            }
        )
    }
    bindingItem?.let { item ->
        val brand = state.dictionaries.brands.firstOrNull { it.name == item.brandName }
        BoundedBindSpoolSheet(
            item = item,
            types = state.spoolTypes,
            picker = state.spoolPicker,
            defaultNewType = brand?.let { OriginalSpoolType.find(it, state.spoolTypes) },
            onDismiss = {
                bindingItem = null
                viewModel.closeSpoolPicker()
            },
            onQueryChange = viewModel::onSpoolPickerQueryChange,
            onLoadMore = viewModel::loadMoreSpoolPicker,
            onBindExisting = {
                viewModel.bindSpool(item, it)
                bindingItem = null
                viewModel.closeSpoolPicker()
            },
            onBindNew = { typeId, detachable ->
                viewModel.bindNewSpool(item, typeId, detachable)
                bindingItem = null
                viewModel.closeSpoolPicker()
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
                spool != null -> { { viewModel.openSpool(spool.spool.id) } }
                canBindSpool(item) -> { {
                    bindingItem = item
                    viewModel.openSpoolPicker()
                } }
                else -> null
            }
        )
    }
    state.spoolDetail?.let {
        SpoolDetails(it, viewModel) { viewModel.closeSpool() }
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

    groupDeletion?.let { plan ->
        val message = buildString {
            append("确定删除 ${plan.brandName} · ${plan.typeLabel} · ${plan.colorName} · ")
            append("单卷 ${Formatters.gramsToKg(plan.unitWeightGrams)} kg 的全部 ${plan.totalRollCount} 卷吗？")
            if (plan.hiddenRollCount > 0) {
                append("\n\n注意：将删除该规格的全部 ${plan.totalRollCount} 卷，其中 ${plan.hiddenRollCount} 卷")
                append("因当前搜索或状态筛选未显示。")
            }
        }
        LinkedDeletionDialog(
            title = "删除整组耗材",
            message = message,
            keepLabel = if (plan.boundSpoolCount > 0) "仅删除耗材，保留 ${plan.boundSpoolCount} 个料盘" else null,
            deleteBothLabel = "同时删除 ${plan.boundSpoolCount} 个关联料盘",
            keepExplanation = "可拆盘回到空闲，不可拆盘变为已用尽。",
            onDismissRequest = viewModel::dismissGroupDeletion,
            onConfirm = { deleteSpools -> viewModel.confirmGroupDeletion(deleteSpools) }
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
private fun InventoryStatsBar(stats: InventoryStats) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1.35f)
                .fillMaxHeight()
                .semantics(mergeDescendants = true) {},
            shape = RoundedCornerShape(22.dp),
            color = scheme.primaryContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = appStrings.remainingTotal,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Formatters.gramsToKgWithUnit(stats.remainingGrams.toLong()),
                    style = MaterialTheme.typography.headlineSmall.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = appStrings.rollsAndTypes(stats.rollCount, stats.typeCount),
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = scheme.onPrimaryContainer.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics(mergeDescendants = true) {},
            shape = RoundedCornerShape(22.dp),
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = appStrings.estValue,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurfaceVariant
                )
                Text(
                    text = Formatters.centsToYuanWithSymbol(stats.estimatedValueCents),
                    style = MaterialTheme.typography.titleLarge.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val isDark = scheme.surface.luminance() < 0.5f
    var menuExpanded by remember { mutableStateOf(false) }
    val handleToggle: (() -> Unit)? = onToggle?.let { toggle ->
        {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            toggle()
        }
    }

    // 折叠态为扁平圆角白卡；展开吸顶时采用微色差底色 + 底部细边线承托滚动单卷，零阴影开销。
    val headerShape = if (expanded) {
        RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(20.dp)
    }
    val containerColor = if (expanded) {
        if (isDark) scheme.surfaceContainerHigh else scheme.surfaceContainerLow
    } else {
        scheme.surface
    }
    val borderColor = scheme.outlineVariant.copy(
        alpha = if (isDark) 0.65f else 0.45f
    )

    val accentColor = remember(group.colorHexes, isDark, scheme.onSurface, scheme.onSurfaceVariant, scheme.primary) {
        val hex = group.colorHexes.firstOrNull()
        if (hex.isNullOrBlank()) scheme.primary
        else filamentDisplayColor(
            hex = hex,
            isDark = isDark,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (expanded) Modifier else Modifier.padding(horizontal = 20.dp))
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(headerShape)
                .then(
                    if (handleToggle == null) Modifier
                    else Modifier
                        .clickable(
                            onClickLabel = if (expanded) "收起分组" else "展开分组",
                            onClick = handleToggle
                        )
                        .semantics {
                            stateDescription = if (expanded) "已展开，${group.rollCount} 卷" else "已收起，${group.rollCount} 卷"
                        }
                ),
            shape = headerShape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧色标条：一眼按真实线材色扫视货架
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .fillMaxHeight()
                        .background(accentColor)
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                SpoolGauge(
                    hexes = group.colorHexes,
                    percent = percent,
                    size = 44.dp,
                    paintSeed = group.storageKey.hashCode()
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (group.colorHexes.size > 1) {
                            ColorDots(hexes = group.colorHexes, size = 11.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = "${group.brandName} · ${group.typeName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                        Text(
                            text = listOfNotNull(
                                group.colorName,
                                group.subtypeName.ifBlank { null },
                                if (appStrings.isEnglish) "${Formatters.gramsToKg(group.unitWeightGrams)} kg/roll"
                                else "单卷 ${Formatters.gramsToKg(group.unitWeightGrams)} kg"
                            ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${group.remainingGrams} g",
                        style = MaterialTheme.typography.titleSmall.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        maxLines = 1
                    )
                    Text(
                        text = if (appStrings.isEnglish) {
                            "${group.rollCount} roll${if (group.rollCount == 1) "" else "s"} · $percent%"
                        } else "${group.rollCount} 卷 · $percent%",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (handleToggle != null) {
                    Spacer(Modifier.width(4.dp))
                    val chevronRotation = animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = tween(MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate),
                        label = "groupChevronRotation"
                    )
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotation.value },
                        tint = scheme.onSurfaceVariant
                    )
                }
                // 整组删除收进更多菜单，避免与展开手势紧邻误触
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = "分组更多操作",
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(appStrings.deleteGroup, color = scheme.error) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = scheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteGroup(group)
                            }
                        )
                    }
                }
                }
            }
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
    WorkshopCard(
        cornerRadius = 15.dp,
        onClick = { onOpenDetails(item) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Text(
                    text = shortRollNumber(item.ticketNo),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.titleSmall.tnum(),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(status = status, onClick = { onChangeStatus(item) })
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${item.remainingGrams} g",
                        style = MaterialTheme.typography.bodySmall.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = shortInboundDate(item.inboundDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(percent / 100f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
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
            .clickable(
                role = Role.Button,
                onClickLabel = "调整状态",
                onClick = onClick
            )
            .semantics { contentDescription = "状态：${status.label}，点按调整" },
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = appStrings.materialStatusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun EmptyState(isEmptyInventory: Boolean, hasFilter: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 44.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.primaryContainer.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Inventory2,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            text = if (isEmptyInventory) appStrings.emptyInventoryTitle else appStrings.noMatchInventoryTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface
        )
        Text(
            text = when {
                isEmptyInventory -> appStrings.emptyInventoryDesc
                hasFilter -> appStrings.noMatchInventoryDesc
                else -> appStrings.noMatchInventoryDesc
            },
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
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
    // 入库时自定义的重量不在字典里（自定义重量只对入库草稿生效），
    // 这里把当前重量补成一个选项，避免打开编辑窗口就被静默改成字典第一个预设。
    val weightOptions = remember(item.id, item.unitWeightGrams, dictionaries.weights) {
        if (dictionaries.weights.any { it.grams == item.unitWeightGrams }) {
            dictionaries.weights
        } else {
            listOf(
                WeightPresetEntity(
                    id = NON_DICTIONARY_WEIGHT_ID,
                    grams = item.unitWeightGrams,
                    sortOrder = Int.MIN_VALUE
                )
            ) + dictionaries.weights
        }
    }
    var weight by remember(item.id, weightOptions) {
        mutableStateOf(
            weightOptions.firstOrNull { it.grams == item.unitWeightGrams }
                ?: weightOptions.firstOrNull()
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
                    options = weightOptions,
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
