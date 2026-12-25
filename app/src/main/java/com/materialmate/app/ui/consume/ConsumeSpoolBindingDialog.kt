package com.materialmate.app.ui.consume

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.ui.components.AvailableSpoolPicker
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.inventory.SpoolBindingPrompt
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.quickCrossfadeTransition

/**
 * 消耗页的「先绑定料盘」弹窗。
 *
 * 视觉与交互保持库存页 `RequiredSpoolDialog` 的既有口径（已有空盘 / 登记新盘、
 * 搜索、错误文案与保存态），但空盘列表来自有界的分页查询，因此额外提供
 * 「加载更多空闲料盘」入口；库存页的同名弹窗不受影响。
 */
@Composable
internal fun ConsumeSpoolBindingDialog(
    prompt: SpoolBindingPrompt,
    types: List<SpoolTypeEntity>,
    available: List<SpoolRecord>,
    availableTotal: Int,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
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
                    transitionSpec = { quickCrossfadeTransition() },
                    modifier = Modifier.fillMaxWidth(),
                    label = "consumeSpoolSourceChoice"
                ) { usingNew ->
                    if (usingNew) {
                        SpoolTypeFields(types, newSpool?.typeId, newSpool?.detachable) { id, detachable ->
                            newSpool = SpoolAssignment.New(id, detachable)
                        }
                    } else {
                        // AvailableSpoolPicker 直接发射「搜索框 + 列表」多个同级节点，
                        // 这里用 Column 包起来，避免搜索框与列表重叠。
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AvailableSpoolPicker(available, existingId) { existingId = it }
                            if (availableTotal > available.size) {
                                Text(
                                    text = loadMoreSpoolsLabel(available.size, availableTotal),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = onLoadMore,
                                    enabled = !loadingMore && !prompt.saving,
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    if (loadingMore) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(if (loadingMore) "正在加载更多空闲料盘…" else "加载更多空闲料盘")
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = prompt.error != null,
                    enter = fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)),
                    exit = fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate))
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
