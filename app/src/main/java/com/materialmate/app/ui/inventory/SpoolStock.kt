package com.materialmate.app.ui.inventory

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.SpoolStatusFilter
import com.materialmate.app.ui.components.AvailableSpoolPicker
import com.materialmate.app.ui.components.FilterMenuChip
import com.materialmate.app.ui.components.RequiredReasonField
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.components.detachabilityLabel
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.WorkshopInsetBlock
import com.materialmate.app.ui.theme.WorkshopSearchField
import com.materialmate.app.ui.theme.tnum

/**
 * Spool tab. v5.1: bounded state — only the loaded keyset pages are held in
 * memory; search, status and type filters are executed in SQL over all spools,
 * and the header buckets come from SQL aggregates. "加载更多料盘" uses the id
 * cursor, so pages never overlap or skip.
 */
@Composable
fun SpoolStock(state: InventoryUiState, viewModel: InventoryViewModel) {
    var adding by remember { mutableStateOf(false) }
    val tab = state.spoolTab
    LaunchedEffect(Unit) { viewModel.ensureSpoolTabLoaded() }
    val matches = tab.spools
    val available = tab.totals.available
    val bound = tab.totals.bound
    val exhausted = tab.totals.exhausted

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WorkshopInsetBlock(
                        cornerRadius = 14.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "空闲 $available",
                                style = MaterialTheme.typography.labelMedium.tnum(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "已绑定 $bound",
                                style = MaterialTheme.typography.labelMedium.tnum(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "已用尽 $exhausted",
                                style = MaterialTheme.typography.labelMedium.tnum(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { adding = true },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("新增料盘", style = MaterialTheme.typography.labelLarge)
                    }
                }
                WorkshopSearchField(
                    value = tab.query,
                    onValueChange = viewModel::onSpoolQueryChange,
                    placeholder = "搜索盘号 / 种类 / 状态 / 耗材单号"
                )
            }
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
                    title = "种类",
                    selected = tab.typeFilter,
                    options = tab.typeOptions,
                    optionLabel = { it },
                    onSelect = viewModel::onSpoolTypeFilterChange
                )
                FilterMenuChip(
                    title = "状态",
                    selected = tab.statusFilter,
                    options = SpoolStatusFilter.entries,
                    optionLabel = { it.label },
                    onSelect = viewModel::onSpoolStatusFilterChange
                )
                if (tab.statusFilter != null || tab.typeFilter != null) {
                    TextButton(onClick = viewModel::clearSpoolFilters) { Text("清除") }
                }
            }
        }
        if (!tab.loaded && tab.loading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        } else if (matches.isEmpty()) {
            item {
                Text(
                    if (available + bound + exhausted == 0) "暂无料盘" else "没有匹配的料盘",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        items(matches, key = { it.spool.id }) { record ->
            WorkshopCard(
                cornerRadius = 16.dp,
                onClick = { viewModel.openSpool(record.spool.id) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                record.number,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                record.typeName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = listOfNotNull(
                                detachabilityLabel(record.spool.detachable),
                                record.materialTicketNo?.let { "绑定 $it" }
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    SpoolStatusPill(record)
                }
            }
        }
        if (tab.hasMore) {
            item(key = "load-more-spools") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OutlinedButton(
                        onClick = viewModel::loadMoreSpools,
                        enabled = !tab.loadingMore
                    ) {
                        if (tab.loadingMore) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (tab.loadingMore) "正在加载料盘…"
                            else "加载更多料盘（已显示 ${tab.spools.size} / ${tab.totalMatching} 条）"
                        )
                    }
                }
            }
        }
        if (tab.loaded && tab.totalMatching > 0) {
            item(key = "spool-match-summary") {
                Text(
                    text = "匹配 ${tab.totalMatching} 条 · 已加载 ${tab.spools.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
            }
        }
    }
    if (adding) {
        AddSpoolDialog(
            types = state.spoolTypes,
            onDismiss = { adding = false },
            onConfirm = { id, detachable ->
                viewModel.addSpool(id, detachable)
                adding = false
            }
        )
    }
    state.spoolDetail?.let {
        SpoolDetails(it, viewModel) { viewModel.closeSpool() }
    }
}

@Composable
private fun SpoolStatusPill(record: SpoolRecord) {
    val container = when {
        record.isAvailable -> MaterialTheme.colorScheme.secondaryContainer
        record.spool.exhausted -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val content = when {
        record.isAvailable -> MaterialTheme.colorScheme.onSecondaryContainer
        record.spool.exhausted -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
        contentColor = content
    ) {
        Text(
            text = record.statusLabel,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun AddSpoolDialog(
    types: List<SpoolTypeEntity>,
    onDismiss: () -> Unit,
    onConfirm: (Long, Boolean) -> Unit
) {
    var typeId by remember { mutableStateOf<Long?>(null) }
    var detachable by remember { mutableStateOf(true) }
    val selected = types.firstOrNull { it.id == typeId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增料盘") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SpoolTypeFields(types, typeId, detachable) { id, canDetach ->
                    typeId = id
                    detachable = canDetach
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let { onConfirm(it.id, detachable) } },
                enabled = selected != null
            ) { Text("登记") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/**
 * Bounded available-spool picker for binding dialogs. The list is a SQL keyset
 * page (idle, non-exhausted spools only); the search field and "load more"
 * button query the database instead of filtering a fully loaded list in memory.
 */
@Composable
internal fun BoundedAvailableSpoolPicker(
    picker: SpoolPickerState,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    onQueryChange: (String) -> Unit,
    onLoadMore: () -> Unit
) {
    OutlinedTextField(
        value = picker.query,
        onValueChange = onQueryChange,
        label = { Text("搜索盘号或种类") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    when {
        picker.loading && !picker.loaded -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        picker.spools.isEmpty() -> {
            Text(
                if (picker.query.isBlank()) "暂无可绑定的空闲料盘" else "没有匹配的空闲料盘",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        else -> {
            LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                items(picker.spools, key = { it.spool.id }) { record ->
                    val selected = record.spool.id == selectedId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected, role = Role.RadioButton) { onSelect(record.spool.id) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Column {
                            Text(record.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                detachabilityLabel(record.spool.detachable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (picker.hasMore) {
                    item(key = "picker-load-more") {
                        TextButton(
                            onClick = onLoadMore,
                            enabled = !picker.loadingMore,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (picker.loadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                if (picker.loadingMore) "正在加载…"
                                else "加载更多空闲料盘（已显示 ${picker.spools.size} / ${picker.totalCount}）"
                            )
                        }
                    }
                }
            }
        }
    }
    if (picker.loaded && picker.totalCount > 0 && picker.spools.isNotEmpty()) {
        Text(
            text = "匹配 ${picker.totalCount} 个空闲料盘 · 已显示 ${picker.spools.size} 个",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Bounded replacement for the old full-list bind sheet (kept in RollSheets.kt
 * for reference). The idle-spool list, its search and "load more" all go
 * through [InventoryViewModel]'s SQL-backed picker state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoundedBindSpoolSheet(
    item: InventoryItemEntity,
    types: List<SpoolTypeEntity>,
    picker: SpoolPickerState,
    defaultNewType: SpoolTypeEntity?,
    onDismiss: () -> Unit,
    onQueryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onBindExisting: (Long) -> Unit,
    onBindNew: (Long, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var mode by remember { mutableStateOf(BoundedBindMode.EXISTING) }
    var existingId by remember { mutableStateOf<Long?>(null) }
    var newTypeId by remember(defaultNewType) { mutableStateOf(defaultNewType?.id) }
    var detachable by remember(defaultNewType) {
        mutableStateOf(defaultNewType?.detachableByDefault ?: true)
    }
    // Only when the database confirms there is no idle spool at all (not just
    // an empty search result) start on "登记新盘", like the old sheet did.
    LaunchedEffect(picker.loaded, picker.query, picker.totalCount) {
        if (picker.loaded && picker.query.isBlank() && picker.totalCount == 0) mode = BoundedBindMode.NEW
    }
    val canConfirm = when (mode) {
        BoundedBindMode.EXISTING -> picker.spools.any { it.spool.id == existingId }
        BoundedBindMode.NEW -> types.any { it.id == newTypeId }
    }
    val close = {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
        ) {
            Text("绑定料盘", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(
                text = "${item.brandName} · ${item.typeLabel} · ${item.colorName} · " +
                    "剩余 ${item.remainingGrams} g",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == BoundedBindMode.EXISTING,
                    onClick = { mode = BoundedBindMode.EXISTING },
                    label = { Text("已有空盘") }
                )
                FilterChip(
                    selected = mode == BoundedBindMode.NEW,
                    onClick = { mode = BoundedBindMode.NEW },
                    label = { Text("登记新盘") }
                )
            }
            Spacer(Modifier.height(8.dp))
            when (mode) {
                BoundedBindMode.EXISTING -> {
                    BoundedAvailableSpoolPicker(
                        picker = picker,
                        selectedId = existingId,
                        onSelect = { existingId = it },
                        onQueryChange = onQueryChange,
                        onLoadMore = onLoadMore
                    )
                    if (picker.loaded && picker.query.isBlank() && picker.totalCount == 0) {
                        TextButton(onClick = { mode = BoundedBindMode.NEW }) { Text("登记一个新盘") }
                    }
                }
                BoundedBindMode.NEW -> SpoolTypeFields(types, newTypeId, detachable) { id, canDetach ->
                    newTypeId = id
                    detachable = canDetach
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    keyboard?.hide()
                    when (mode) {
                        BoundedBindMode.EXISTING -> existingId?.let(onBindExisting)
                        BoundedBindMode.NEW -> newTypeId?.let { onBindNew(it, detachable) }
                    }
                },
                enabled = canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("确认绑定")
            }
        }
    }
}

private enum class BoundedBindMode { EXISTING, NEW }

/**
 * "先绑定料盘" dialog shared with the consume page. The consume page keeps
 * passing its own available list (default parameters); the inventory page
 * passes a bounded SQL picker slot so no full spool list is ever loaded here.
 */
@Composable
fun RequiredSpoolDialog(
    prompt: SpoolBindingPrompt,
    types: List<SpoolTypeEntity>,
    available: List<SpoolRecord>,
    onDismiss: () -> Unit,
    onConfirm: (SpoolAssignment) -> Unit,
    availableLoaded: Boolean = true,
    noAvailableSpools: Boolean = available.isEmpty(),
    picker: (@Composable (Long?, (Long) -> Unit) -> Unit)? = null
) {
    var createNew by remember { mutableStateOf(if (availableLoaded) available.isEmpty() else false) }
    LaunchedEffect(noAvailableSpools) {
        if (noAvailableSpools) createNew = true
    }
    var existingId by remember { mutableStateOf<Long?>(null) }
    var newSpool by remember { mutableStateOf<SpoolAssignment.New?>(null) }
    val assignment = if (createNew) {
        newSpool?.takeIf { draft -> types.any { it.id == draft.typeId } }
    } else {
        existingId?.takeIf { id -> available.any { it.spool.id == id } }?.let { SpoolAssignment.Existing(it) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("先绑定料盘") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("将耗材标为「已使用」前，请先绑定一个料盘。")
                Text(prompt.ticketNo, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !createNew,
                        onClick = { createNew = false },
                        enabled = !prompt.saving,
                        label = { Text("已有空盘") }
                    )
                    FilterChip(
                        selected = createNew,
                        onClick = { createNew = true },
                        enabled = !prompt.saving,
                        label = { Text("登记新盘") }
                    )
                }
                // 已有空盘 / 登记新盘之间用淡入淡出切换，避免内容突然跳动。
                AnimatedContent(
                    targetState = createNew,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = "spoolSourceChoice"
                ) { usingNew ->
                    if (usingNew) {
                        SpoolTypeFields(types, newSpool?.typeId, newSpool?.detachable) { id, detachable ->
                            newSpool = SpoolAssignment.New(id, detachable)
                        }
                    } else {
                        // AvailableSpoolPicker 直接发射「搜索框 + 列表」多个同级节点，
                        // AnimatedContent 的内容容器是 Box，必须用 Column 包起来，否则搜索框会压在列表上。
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (picker != null) {
                                picker(existingId) { existingId = it }
                            } else {
                                AvailableSpoolPicker(available, existingId) { existingId = it }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = prompt.error != null,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(100))
                ) {
                    Text(
                        text = prompt.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { assignment?.let(onConfirm) },
                enabled = assignment != null && !prompt.saving
            ) {
                if (prompt.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (prompt.saving) "绑定中…" else "绑定并保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !prompt.saving) { Text("取消") } }
    )
}

private enum class SpoolAction { RELEASE, REACTIVATE, DELETE }

@Composable
fun SpoolDetails(record: SpoolRecord, viewModel: InventoryViewModel, onDismiss: () -> Unit) {
    var pending by remember(record.spool.id) { mutableStateOf<Pair<SpoolRecord, SpoolAction>?>(null) }
    pending?.let { (target, action) ->
        val cancel = { pending = null }
        when (action) {
            SpoolAction.RELEASE -> SpoolReleaseDialog(
                record = target,
                onDismiss = cancel,
                onConfirm = { status, reason ->
                    viewModel.releaseSpool(target, status, reason)
                    onDismiss()
                }
            )
            SpoolAction.REACTIVATE -> SpoolReleaseDialog(
                record = target,
                reactivating = true,
                onDismiss = cancel,
                onConfirm = { _, reason ->
                    viewModel.reactivateSpool(target, reason)
                    onDismiss()
                }
            )
            SpoolAction.DELETE -> LinkedDeletionDialog(
                title = "删除料盘",
                message = "确定删除 ${target.displayName} 吗？",
                keepLabel = target.materialTicketNo?.let { "仅删除料盘，保留耗材 $it" },
                deleteBothLabel = "同时删除绑定的耗材",
                keepExplanation = "耗材将显示为无料盘，原重量与状态保留。",
                onDismissRequest = cancel,
                onConfirm = {
                    viewModel.deleteSpool(target, it)
                    onDismiss()
                }
            )
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(record.displayName) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("${detachabilityLabel(record.spool.detachable)} · ${record.statusLabel}")
                record.materialTicketNo?.let {
                    Text("绑定耗材：$it")
                    val label = record.materialStatus?.let(MaterialStatus::fromStorage)?.label
                    Text("$label · 剩余 ${record.materialRemainingGrams} g", style = MaterialTheme.typography.bodySmall)
                }
                val canRelease = record.spool.detachable || record.materialStatus == MaterialStatus.IN_USE.storageValue
                if (canRelease && record.spool.itemId != null) {
                    TextButton(onClick = { pending = record to SpoolAction.RELEASE }) { Text("退绑料盘") }
                } else if (record.spool.exhausted) {
                    TextButton(onClick = { pending = record to SpoolAction.REACTIVATE }) { Text("手动启用") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(
                onClick = { pending = record to SpoolAction.DELETE },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("删除料盘") }
        }
    )
}

@Composable
private fun SpoolReleaseDialog(
    record: SpoolRecord,
    reactivating: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (MaterialStatus, String) -> Unit
) {
    val status = record.materialStatus?.let(MaterialStatus::fromStorage)
    val canMarkLoose = !reactivating && (status == MaterialStatus.USED_UP || status == MaterialStatus.IN_USE)
    val reasonRequired = reactivating || status == MaterialStatus.IN_USE || status == MaterialStatus.UNOPENED
    var target by remember { mutableStateOf(if (canMarkLoose) MaterialStatus.LOOSE else MaterialStatus.DISCARDED) }
    var reason by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val action = if (reactivating) "手动启用" else "退绑料盘"
    val effect = when {
        !reactivating -> "原耗材标为「${target.label}」，料盘回到空闲。"
        status == MaterialStatus.DISCARDED -> "原耗材保持已废弃，料盘回到空闲。"
        record.spool.itemId != null -> "原耗材将标为散盘，料盘回到空闲。"
        else -> "料盘回到空闲，可绑定另一卷。"
    }
    AlertDialog(
        onDismissRequest = { if (confirming) confirming = false else onDismiss() },
        title = { Text(if (confirming) "确认$action" else action) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(record.displayName)
                if (!confirming) {
                    if (canMarkLoose) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = target == MaterialStatus.LOOSE, onClick = { target = MaterialStatus.LOOSE }, label = { Text("散盘") })
                            FilterChip(selected = target == MaterialStatus.DISCARDED, onClick = { target = MaterialStatus.DISCARDED }, label = { Text("已废弃") })
                        }
                    }
                    if (reasonRequired) {
                        RequiredReasonField(
                            value = reason,
                            onValueChange = { reason = it },
                            label = if (reactivating) "启用原因" else "退绑原因"
                        )
                    }
                } else {
                    record.materialTicketNo?.let { Text("原耗材：$it") }
                    if (reasonRequired) Text("原因：${reason.trim()}")
                }
                Text(effect, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !reasonRequired || reason.isNotBlank(),
                onClick = {
                    if (confirming) onConfirm(target, reason)
                    else confirming = true
                }
            ) { Text(if (confirming) "确认" else "下一步") }
        },
        dismissButton = {
            TextButton(onClick = { if (confirming) confirming = false else onDismiss() }) { Text("返回") }
        }
    )
}

@Composable
fun LinkedDeletionDialog(
    title: String,
    message: String,
    keepLabel: String?,
    deleteBothLabel: String,
    keepExplanation: String,
    onDismissRequest: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    var deleteBoth by remember(keepLabel) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(message)
                if (keepLabel != null) {
                    DeleteOption(keepLabel, !deleteBoth) { deleteBoth = false }
                    if (!deleteBoth) Text(keepExplanation, style = MaterialTheme.typography.bodySmall)
                    DeleteOption(deleteBothLabel, deleteBoth) { deleteBoth = true }
                }
                Text("删除后不可恢复。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(deleteBoth && keepLabel != null) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("确认删除") }
        },
        dismissButton = { TextButton(onClick = onDismissRequest) { Text("取消") } }
    )
}

@Composable
private fun DeleteOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
