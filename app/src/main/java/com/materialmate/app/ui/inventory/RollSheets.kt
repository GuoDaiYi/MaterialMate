package com.materialmate.app.ui.inventory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.ui.components.AvailableSpoolPicker
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.SpoolTypeFields
import java.time.LocalDate

/** 列表里的短卷号：取完整单号最后一段，例如 261211-BAM-...-01 → #01。 */
internal fun shortRollNumber(ticketNo: String): String {
    val sequence = ticketNo.substringAfterLast('-').trim()
    return if (sequence.isBlank()) "#--" else "#$sequence"
}

/** 卡片只显示月/日，完整日期放在单卷详情里。 */
internal fun shortInboundDate(value: String): String {
    // 入库日期固定存为 yyyy-MM-dd；滚动时每张卡都会调用，优先走无分配的切片快路径，
    // 避免每次解析 LocalDate 与 String.format。
    if (value.length == 10 && value[4] == '-' && value[7] == '-') {
        val month = value.substring(5, 7)
        val day = value.substring(8, 10)
        if (month.all { it.isDigit() } && day.all { it.isDigit() }) {
            return "$month/$day"
        }
    }
    return runCatching {
        val date = LocalDate.parse(value)
        "%02d/%02d".format(date.monthValue, date.dayOfMonth)
    }.getOrDefault(value)
}

/** 单卷卡右侧的料盘胶囊：已绑定显示盘号，未绑定显示「绑定料盘」。 */
@Composable
internal fun SpoolChip(
    item: InventoryItemEntity,
    spool: SpoolRecord?,
    onClick: (() -> Unit)?
) {
    val label = when {
        spool != null -> spool.number
        onClick != null -> "绑定料盘"
        item.spoolRegistered -> "无料盘"
        else -> "未登记料盘"
    }
    val shape = RoundedCornerShape(999.dp)
    Surface(
        modifier = Modifier
            .clip(shape)
            .then(
                if (onClick == null) Modifier
                else Modifier
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (spool != null) "查看料盘详情" else "绑定料盘",
                        onClick = onClick
                    )
                    .semantics { contentDescription = "料盘：$label" }
            ),
        shape = shape,
        color = if (spool != null) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = if (spool != null) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (spool == null) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Album,
                contentDescription = null,
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 单卷详情：完整单号、价格、备注、料盘和所有维护入口都收在这里。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RollDetailsSheet(
    item: InventoryItemEntity,
    spool: SpoolRecord?,
    onDismiss: () -> Unit,
    onAdjust: (InventoryItemEntity) -> Unit,
    onEditInfo: (InventoryItemEntity) -> Unit,
    onChangeStatus: (InventoryItemEntity) -> Unit,
    onDelete: (InventoryItemEntity) -> Unit,
    onSpool: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var copied by remember(item.id) { mutableStateOf(false) }
    val status = MaterialStatus.fromStorage(item.status)
    val percent = Formatters.remainingPercent(item.remainingGrams, item.unitWeightGrams)
    val colorSpec = remember(item.id, item.colorName, item.colorHexes, item.colorHex) {
        ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
    }
    val spoolText = when {
        spool != null -> "${spool.number} · ${spool.typeName}"
        item.spoolRegistered -> "无料盘"
        else -> "未登记料盘"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = shortRollNumber(item.ticketNo),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${item.brandName} · ${item.typeLabel}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.colorName} · 单卷 ${Formatters.gramsToKg(item.unitWeightGrams)} kg",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusChip(status = status, onClick = { onChangeStatus(item) })
            }

            Spacer(Modifier.height(14.dp))

            // 嫩绿海报式余量预览块
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "当前余量 · ${percent}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${item.remainingGrams} g",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "单卷共 ${item.unitWeightGrams} g",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    SpoolGauge(
                        hexes = colorSpec.hexes,
                        percent = percent,
                        size = 68.dp,
                        paintSeed = item.id.hashCode()
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 瑞士细线属性表
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "完整入库单号",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = item.ticketNo,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(item.ticketNo))
                            copied = true
                        }) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (copied) "已复制" else "复制")
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                    DetailLine("单卷价", Formatters.centsToYuanWithSymbol(item.unitPriceCents))
                    DetailLine("入库日期", item.inboundDate)
                    DetailLine("备注", item.note.ifBlank { "—" })
                    DetailLine(
                        label = "料盘",
                        value = spoolText,
                        action = onSpool?.let { openSpool ->
                            {
                                onDismiss()
                                openSpool()
                            }
                        },
                        actionLabel = if (spool == null) "绑定" else "查看"
                    )
                    if (status == MaterialStatus.DISCARDED && item.discardReason.isNotBlank()) {
                        DetailLine("废弃原因", item.discardReason, valueColor = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (status == MaterialStatus.LOOSE) {
                    Button(
                        onClick = {
                            onDismiss()
                            onAdjust(item)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("恢复散盘", fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onEditInfo(item)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("编辑信息")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onChangeStatus(item)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("调整状态")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onDelete(item)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Text("删除")
                }
            }
        }
    }
}

@Composable
private fun DetailLine(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    action: (() -> Unit)? = null,
    actionLabel: String = "查看"
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.width(64.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (action != null) {
            TextButton(onClick = action) { Text(actionLabel) }
        }
    }
}

private enum class BindSpoolMode { EXISTING, NEW }

/** 绑定料盘抽屉：已有空盘与登记新盘放在同一个入口里，不再占用单卷卡一行。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BindSpoolSheet(
    item: InventoryItemEntity,
    types: List<SpoolTypeEntity>,
    available: List<SpoolRecord>,
    defaultNewType: SpoolTypeEntity?,
    onDismiss: () -> Unit,
    onBindExisting: (Long) -> Unit,
    onBindNew: (Long, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var mode by remember {
        mutableStateOf(if (available.isEmpty()) BindSpoolMode.NEW else BindSpoolMode.EXISTING)
    }
    var existingId by remember { mutableStateOf<Long?>(null) }
    var newTypeId by remember(defaultNewType) { mutableStateOf(defaultNewType?.id) }
    var detachable by remember(defaultNewType) {
        mutableStateOf(defaultNewType?.detachableByDefault ?: true)
    }
    val canConfirm = when (mode) {
        BindSpoolMode.EXISTING -> available.any { it.spool.id == existingId }
        BindSpoolMode.NEW -> types.any { it.id == newTypeId }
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
                    selected = mode == BindSpoolMode.EXISTING,
                    onClick = { mode = BindSpoolMode.EXISTING },
                    label = { Text("已有空盘") }
                )
                FilterChip(
                    selected = mode == BindSpoolMode.NEW,
                    onClick = { mode = BindSpoolMode.NEW },
                    label = { Text("登记新盘") }
                )
            }
            Spacer(Modifier.height(8.dp))
            when (mode) {
                BindSpoolMode.EXISTING -> {
                    if (available.isEmpty()) {
                        Column {
                            Text("暂无可绑定的空闲料盘", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { mode = BindSpoolMode.NEW }) { Text("登记一个新盘") }
                        }
                    } else {
                        AvailableSpoolPicker(available, existingId) { existingId = it }
                    }
                }
                BindSpoolMode.NEW -> SpoolTypeFields(types, newTypeId, detachable) { id, canDetach ->
                    newTypeId = id
                    detachable = canDetach
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    keyboard?.hide()
                    when (mode) {
                        BindSpoolMode.EXISTING -> existingId?.let(onBindExisting)
                        BindSpoolMode.NEW -> newTypeId?.let { onBindNew(it, detachable) }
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
