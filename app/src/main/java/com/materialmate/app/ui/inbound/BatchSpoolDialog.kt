package com.materialmate.app.ui.inbound

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.ui.components.AvailableSpoolPicker
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.components.detachabilityLabel

private enum class SpoolMode(val label: String) {
    NONE("无料盘"),
    NEW("新料盘"),
    EXISTING("已有空盘")
}

@Composable
fun BatchSpoolDialog(
    initial: List<SpoolAssignment>,
    types: List<SpoolTypeEntity>,
    available: List<SpoolRecord>,
    defaultNewType: SpoolTypeEntity? = null,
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
            available = available.filterNot { it.spool.id in usedByOtherRolls },
            defaultNewType = defaultNewType,
            allowExisting = index >= 0,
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
            Column {
                Text("每卷可选择无料盘、登记新料盘，或绑定一个已有空盘。")
                if (draft.size > 1) {
                    TextButton(onClick = { editingIndex = -1 }) { Text("应用到全部") }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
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
                                    is SpoolAssignment.Existing -> available.firstOrNull { it.spool.id == assignment.spoolId }
                                        ?.displayName ?: "所选料盘已不可用"
                                },
                                style = MaterialTheme.typography.bodySmall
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
    available: List<SpoolRecord>,
    defaultNewType: SpoolTypeEntity?,
    allowExisting: Boolean,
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
    val result = when (mode) {
        SpoolMode.NONE -> SpoolAssignment.None
        SpoolMode.NEW -> newSpool?.takeIf { draft -> types.any { it.id == draft.typeId } }
        SpoolMode.EXISTING -> existingId?.takeIf { id -> available.any { it.spool.id == id } }
            ?.let { SpoolAssignment.Existing(it) }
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
                    SpoolMode.EXISTING -> AvailableSpoolPicker(available, existingId) { existingId = it }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { result?.let(onConfirm) }, enabled = result != null) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("返回") } }
    )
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
