package com.materialmate.app.ui.inbound

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.AvailableSpool
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.components.detachabilityLabel

private enum class SpoolMode(val label: String) {
    NONE("无料盘"),
    NEW("新料盘"),
    EXISTING("已有空盘")
}

/**
 * Batch spool assignment dialog.
 *
 * v5.3: `available` is no longer a full list of every idle spool. It is the
 * bounded [InboundAvailableSpools] page state queried in SQL (25 rows by
 * default, literal search by spool number / type name / type code, and an
 * explicit "加载更多可用料盘" keyset page). Spools already assigned to rolls in
 * this draft are looked up in [knownSpools], a lightweight id -> row map that
 * survives page and search changes and is refreshed from the database.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchSpoolDialog(
    initial: List<SpoolAssignment>,
    types: List<SpoolTypeEntity>,
    available: InboundAvailableSpools,
    knownSpools: Map<Long, AvailableSpool>,
    defaultNewType: SpoolTypeEntity? = null,
    onQueryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onExistingSelected: (AvailableSpool?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (List<SpoolAssignment>) -> Unit
) {
    HideKeyboardOnDispose()
    var draft by remember(initial) { mutableStateOf(initial) }
    // null 表示列表；-1 表示把同一方案应用到全部卷。
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val index = editingIndex
    if (index != null) {
        val usedByOtherRolls = draft.mapIndexedNotNull { roll, assignment ->
            (assignment as? SpoolAssignment.Existing)?.spoolId?.takeIf { roll != index }
        }.toSet()
        SpoolAssignmentDialog(
            title = if (index < 0) "为全部卷配置料盘" else "第 ${index + 1} 卷料盘",
            initial = draft.getOrElse(index) { SpoolAssignment.None },
            types = types,
            available = available,
            knownSpools = knownSpools,
            usedByOtherRolls = usedByOtherRolls,
            defaultNewType = defaultNewType,
            allowExisting = index >= 0,
            onQueryChange = onQueryChange,
            onLoadMore = onLoadMore,
            onRetry = onRetry,
            onExistingSelected = onExistingSelected,
            onDismiss = { editingIndex = null },
            onConfirm = { assignment ->
                draft = draft.mapIndexed { roll, previous ->
                    if (index < 0 || roll == index) assignment else previous
                }
                editingIndex = null
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("配置料盘") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "每卷可单独设置，或使用快捷预设一键配置：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 快捷预设胶囊：解决多卷入库逐卷点击的繁琐问题
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = draft.all { it == SpoolAssignment.None },
                        onClick = { draft = List(draft.size) { SpoolAssignment.None } },
                        label = { Text("全部无料盘", maxLines = 1) }
                    )
                    if (defaultNewType != null) {
                        FilterChip(
                            selected = draft.all {
                                it is SpoolAssignment.New && it.typeId == defaultNewType.id
                            },
                            onClick = {
                                draft = List(draft.size) {
                                    SpoolAssignment.New(defaultNewType.id, defaultNewType.detachableByDefault)
                                }
                            },
                            label = { Text("全用新原厂盘", maxLines = 1) }
                        )
                    }
                    if (available.spools.isNotEmpty()) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                val pool = available.spools
                                pool.take(draft.size).forEach { onExistingSelected(it) }
                                draft = List(draft.size) { idx ->
                                    pool.getOrNull(idx)?.let { SpoolAssignment.Existing(it.id) }
                                        ?: SpoolAssignment.None
                                }
                            },
                            label = { Text("自动选空盘", maxLines = 1) }
                        )
                    }
                    if (draft.size > 1) {
                        FilterChip(
                            selected = false,
                            onClick = { editingIndex = -1 },
                            label = { Text("统一新盘…", maxLines = 1) }
                        )
                    }
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    itemsIndexed(draft) { roll, assignment ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clickable { editingIndex = roll }
                                .padding(vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("第 ${roll + 1} 卷", modifier = Modifier.weight(1f))
                                Text("修改", color = MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                text = when (assignment) {
                                    SpoolAssignment.None -> "无料盘"
                                    is SpoolAssignment.New -> types.firstOrNull { it.id == assignment.typeId }
                                        ?.let { "新建 ${it.name} · ${detachabilityLabel(assignment.detachable)}" }
                                        ?: "所选种类已不可用"
                                    is SpoolAssignment.Existing -> knownSpools[assignment.spoolId]?.displayName
                                        ?: available.spools.firstOrNull { it.id == assignment.spoolId }?.displayName
                                        ?: "所选料盘已不可用"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(draft) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpoolAssignmentDialog(
    title: String,
    initial: SpoolAssignment,
    types: List<SpoolTypeEntity>,
    available: InboundAvailableSpools,
    knownSpools: Map<Long, AvailableSpool>,
    usedByOtherRolls: Set<Long>,
    defaultNewType: SpoolTypeEntity?,
    allowExisting: Boolean,
    onQueryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onExistingSelected: (AvailableSpool?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (SpoolAssignment) -> Unit
) {
    HideKeyboardOnDispose()
    var mode by remember {
        mutableStateOf(
            when (initial) {
                SpoolAssignment.None -> SpoolMode.NONE
                is SpoolAssignment.New -> SpoolMode.NEW
                is SpoolAssignment.Existing -> SpoolMode.EXISTING
            }
        )
    }
    // 新料盘默认选中当前品牌的原厂料盘种类；已经选过其它种类时保留用户的选择
    val initialNew = (initial as? SpoolAssignment.New)
        ?.takeIf { draft -> types.any { it.id == draft.typeId } }
    val defaultNew = defaultNewType
        ?.takeIf { type -> types.any { it.id == type.id } }
        ?.let { SpoolAssignment.New(it.id, it.detachableByDefault) }
    var newSpool by remember(initial, defaultNewType) { mutableStateOf(initialNew ?: defaultNew) }
    var existingId by remember { mutableStateOf((initial as? SpoolAssignment.Existing)?.spoolId) }

    // The highlighted existing spool is valid when it is on the currently loaded
    // page or when the draft already references it (knownSpools, refreshed from
    // SQL on every revision). A spool that became bound/exhausted is in neither.
    val selectedExisting: AvailableSpool? = existingId?.let { id ->
        if (id in usedByOtherRolls) {
            null
        } else {
            available.spools.firstOrNull { it.id == id } ?: knownSpools[id]
        }
    }
    val result = when (mode) {
        SpoolMode.NONE -> SpoolAssignment.None
        SpoolMode.NEW -> newSpool?.takeIf { draft -> types.any { it.id == draft.typeId } }
        SpoolMode.EXISTING -> selectedExisting?.let { SpoolAssignment.Existing(it.id) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SpoolMode.entries.filter { allowExisting || it != SpoolMode.EXISTING }.forEach { option ->
                        FilterChip(
                            selected = mode == option,
                            onClick = { mode = option },
                            label = { Text(option.label, maxLines = 1) }
                        )
                    }
                }
                when (mode) {
                    SpoolMode.NONE -> Unit
                    SpoolMode.NEW -> SpoolTypeFields(types, newSpool?.typeId, newSpool?.detachable) { id, detachable ->
                        newSpool = SpoolAssignment.New(id, detachable)
                    }
                    SpoolMode.EXISTING -> InboundAvailableSpoolPicker(
                        state = available,
                        spools = available.spools.filterNot { it.id in usedByOtherRolls },
                        selected = selectedExisting,
                        onSelect = { record ->
                            existingId = record.id
                            onExistingSelected(record)
                        },
                        onQueryChange = onQueryChange,
                        onLoadMore = onLoadMore,
                        onRetry = onRetry
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { result?.let(onConfirm) }, enabled = result != null) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回") } }
    )
}

/**
 * Bounded "已有空盘" picker: one SQL keyset page at a time. The search field
 * queries the database (number, type name, type code, with `%`/`_` matched
 * literally); "加载更多可用料盘" appends the next page without duplicates. The
 * footer always shows how many of the total available spools are loaded.
 */
@Composable
private fun InboundAvailableSpoolPicker(
    state: InboundAvailableSpools,
    spools: List<AvailableSpool>,
    selected: AvailableSpool?,
    onSelect: (AvailableSpool) -> Unit,
    onQueryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit
) {
    OutlinedTextField(
        value = state.query,
        onValueChange = onQueryChange,
        label = { Text("搜索盘号、类型或代号") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    when {
        !state.loaded && state.failed -> {
            Column {
                Text("读取可用料盘失败", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onRetry) { Text("重试") }
            }
        }
        !state.loaded -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        else -> {
            Text(
                text = state.summary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // A spool chosen earlier may not be on the current page/search result;
            // keep it visibly selected so "确定" still applies to the right spool.
            if (selected != null && spools.none { it.id == selected.id }) {
                Text(
                    text = "已选：${selected.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                if (spools.isEmpty()) {
                    item(key = "inbound-spool-empty") {
                        Text(
                            text = when {
                                state.spools.isEmpty() && state.query.isBlank() -> "暂无可绑定的空闲料盘"
                                state.spools.isEmpty() -> "没有匹配的空闲料盘"
                                else -> "当前页没有可选的空闲料盘，可继续加载更多"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                } else {
                    items(spools, key = { it.id }) { record ->
                        val isSelected = record.id == selected?.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(isSelected, role = Role.RadioButton) { onSelect(record) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Column {
                                Text(record.displayName, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    detachabilityLabel(record.detachable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (state.hasMore) {
                    item(key = "inbound-spool-load-more") {
                        TextButton(
                            onClick = onLoadMore,
                            enabled = !state.loadingMore,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.loadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (state.loadingMore) "正在加载…" else "加载更多可用料盘")
                        }
                    }
                }
            }
        }
    }
}

// 退到上一层或关闭弹窗时收起键盘，避免搜索框销毁后输入法仍停留 / 重新弹出
@Composable
private fun HideKeyboardOnDispose() {
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(Unit) {
        onDispose { keyboard?.hide() }
    }
}

internal fun spoolAssignmentSummary(assignments: List<SpoolAssignment>): String {
    val newCount = assignments.count { it is SpoolAssignment.New }
    val existingCount = assignments.count { it is SpoolAssignment.Existing }
    val none = assignments.size - newCount - existingCount
    return "无盘 $none · 新盘 $newCount · 已有盘 $existingCount"
}
