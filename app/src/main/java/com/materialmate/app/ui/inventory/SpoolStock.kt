package com.materialmate.app.ui.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.components.AvailableSpoolPicker
import com.materialmate.app.ui.components.RequiredReasonField
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.components.detachabilityLabel

@Composable
fun SpoolStock(state: InventoryUiState, viewModel: InventoryViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val available = state.spools.count { it.isAvailable }
    val exhausted = state.spools.count { it.spool.exhausted }
    val matches = remember(state.spools, query) {
        val term = query.trim()
        state.spools.filter {
            it.displayName.contains(term, ignoreCase = true) ||
                it.typeCode.contains(term, ignoreCase = true) ||
                it.statusLabel.contains(term) ||
                it.materialTicketNo?.contains(term, ignoreCase = true) == true
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("料盘库存", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { adding = true }) { Text("新增料盘") }
            }
            Text(
                "空闲 $available · 已绑定 ${state.spools.size - available - exhausted} · 已用尽 $exhausted",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(50) },
                label = { Text("搜索料盘") },
                placeholder = { Text("盘号 / 种类 / 状态 / 耗材单号") },
                singleLine = true,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (matches.isEmpty()) {
            item {
                Text(
                    if (state.spools.isEmpty()) "暂无料盘，可单独登记一个料盘。" else "没有匹配的料盘。",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
        items(matches, key = { it.spool.id }) { record ->
            Surface(
                onClick = { selectedId = record.spool.id },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(record.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${detachabilityLabel(record.spool.detachable)} · ${record.statusLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    record.materialTicketNo?.let {
                        Text("绑定耗材：$it", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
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
    state.spools.firstOrNull { it.spool.id == selectedId }?.let {
        SpoolDetails(it, viewModel) { selectedId = null }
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
                Text("系统将自动分配盘号，新增后可在耗材入库或库存中绑定。")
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

@Composable
fun BindSpoolDialog(
    ticketNo: String,
    available: List<SpoolRecord>,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var selectedId by remember { mutableStateOf<Long?>(null) }
    val selected = available.firstOrNull { it.spool.id == selectedId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("绑定料盘") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(ticketNo)
                AvailableSpoolPicker(available, selectedId) { selectedId = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { selected?.let { onConfirm(it.spool.id) } }, enabled = selected != null) {
                Text("确认绑定")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
fun RequiredSpoolDialog(
    prompt: SpoolBindingPrompt,
    types: List<SpoolTypeEntity>,
    available: List<SpoolRecord>,
    onDismiss: () -> Unit,
    onConfirm: (SpoolAssignment) -> Unit
) {
    var createNew by remember { mutableStateOf(available.isEmpty()) }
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
                        label = { Text("已有空盘") }
                    )
                    FilterChip(
                        selected = createNew,
                        onClick = { createNew = true },
                        label = { Text("登记新盘") }
                    )
                }
                if (createNew) {
                    SpoolTypeFields(types, newSpool?.typeId, newSpool?.detachable) { id, detachable ->
                        newSpool = SpoolAssignment.New(id, detachable)
                    }
                } else {
                    AvailableSpoolPicker(available, existingId) { existingId = it }
                }
                prompt.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { assignment?.let(onConfirm) },
                enabled = assignment != null && !prompt.saving
            ) { Text("绑定并保存") }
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
