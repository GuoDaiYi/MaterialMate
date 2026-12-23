package com.materialmate.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.domain.ColorPick
import com.materialmate.app.domain.MaterialRules

/**
 * 选色弹层（入库页使用）。
 *
 * - 顶部是色卡网格，点一下选中、再点取消；最多选 [maxColors] 个（丝绸料 3 个，其余子项 1 个）。
 * - 长按任意色卡进入自定义取色：可自由配 2–3 个颜色，自定义色不会写入耗材颜色字典。
 * - 颜色之间没有主次与顺序之分；提交后按选择顺序保存，料盘上的圈层次序另行打散。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(
    options: List<ColorLabelEntity>,
    initial: List<ColorPick>,
    maxColors: Int,
    allowCustom: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<ColorPick>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        ColorPickerContent(
            options = options,
            initial = initial,
            maxColors = maxColors,
            allowCustom = allowCustom,
            onCancel = onDismiss,
            onConfirm = onConfirm,
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
        )
    }
}

/**
 * 选色界面本体，弹层与「编辑耗材信息」窗口共用。
 * 自己持有选中状态，确认时把结果回调出去。
 */
@Composable
fun ColorPickerContent(
    options: List<ColorLabelEntity>,
    initial: List<ColorPick>,
    maxColors: Int,
    allowCustom: Boolean,
    onCancel: () -> Unit,
    onConfirm: (List<ColorPick>) -> Unit,
    modifier: Modifier = Modifier
) {
    var selected by remember(initial) { mutableStateOf(initial) }
    var customMode by remember { mutableStateOf(false) }
    var customSlots by remember {
        mutableStateOf(initial.filter { it.name.startsWith("#") }.take(MaterialRules.MAX_COLORS))
    }

    if (customMode) {
        CustomColorPanel(
            initial = customSlots,
            maxColors = maxColors,
            onBack = { customMode = false },
            onConfirm = { picks ->
                customSlots = picks
                // 自定义色整体替换掉之前的自定义色，字典色继续保留
                selected = selected.filterNot { it.name.startsWith("#") } + picks
                customMode = false
            }
        )
        return
    }

    val customPicks = selected.filter { it.name.startsWith("#") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "选择耗材颜色",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "已选 ${selected.size} / $maxColors",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (customPicks.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "自定义",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                customPicks.forEach { pick ->
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "移除自定义颜色"
                            ) {
                                selected = selected.filterNot { it.name == pick.name }
                            }
                            .semantics { contentDescription = "移除自定义颜色 ${pick.name}" },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(parseHexColor(pick.hex))
                        )
                    }
                }
                Text(
                    text = "不入颜色字典",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        ColorGrid(
            options = options,
            selected = selected,
            onTap = { pick ->
                if (maxColors <= 1) {
                    onConfirm(listOf(pick))
                } else {
                    val exists = selected.any { it.name == pick.name }
                    selected = when {
                        exists -> selected.filterNot { it.name == pick.name }
                        selected.size >= maxColors -> selected
                        else -> selected + pick
                    }
                }
            },
            onLongPress = if (allowCustom) {
                { pick ->
                    customMode = true
                    if (customSlots.isEmpty()) customSlots = listOf(pick)
                }
            } else {
                null
            }
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = if (allowCustom) {
                "长按任意颜色可自定义取色；最多选 $maxColors 个颜色"
            } else {
                "选择一个颜色"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { onConfirm(selected) },
                enabled = selected.isNotEmpty(),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("确定", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ColorGrid(
    options: List<ColorLabelEntity>,
    selected: List<ColorPick>,
    onTap: (ColorPick) -> Unit,
    onLongPress: ((ColorPick) -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(GRID_COLUMNS).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                row.forEach { color ->
                    val pick = ColorPick(color.name, color.hex)
                    ColorCell(
                        pick = pick,
                        isSelected = selected.any { it.name == color.name },
                        onTap = { onTap(pick) },
                        onLongPress = onLongPress?.let { longPress -> { longPress(pick) } },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(GRID_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColorCell(
    pick: ColorPick,
    isSelected: Boolean,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (onLongPress != null) {
                    Modifier.combinedClickable(onClick = onTap, onLongClick = onLongPress)
                } else {
                    Modifier.clickable(onClick = onTap)
                }
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center) {
            ColorSwatch(hex = pick.hex, size = 30.dp)
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                )
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "已选",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = pick.name,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 自定义取色面板：2 个色槽起步，可加第 3 个；每个色槽独立调 HSV。
 * 颜色名称直接用 HEX，保证不进字典也能在库存里显示与搜索。
 */
@Composable
private fun CustomColorPanel(
    initial: List<ColorPick>,
    maxColors: Int,
    onBack: () -> Unit,
    onConfirm: (List<ColorPick>) -> Unit
) {
    val limit = maxColors.coerceIn(2, MaterialRules.MAX_COLORS)
    var slots by remember {
        mutableStateOf(
            buildList<String?> {
                addAll(initial.map { it.hex })
                while (size < 2) add(null)
            }
        )
    }
    var active by remember {
        mutableIntStateOf(slots.indexOfFirst { it == null }.takeIf { it >= 0 } ?: 0)
    }
    val activeHex = slots.getOrNull(active) ?: DEFAULT_CUSTOM_HEX

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ 色卡") }
            Text(
                text = "自定义颜色",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "不写入颜色列表",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            slots.forEachIndexed { index, hex ->
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (hex != null) parseHexColor(hex)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .border(
                            width = if (index == active) 2.dp else 1.dp,
                            color = if (index == active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { active = index },
                    contentAlignment = Alignment.Center
                ) {
                    if (hex == null) {
                        Text(
                            text = "＋",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (slots.size < limit) {
                TextButton(onClick = { slots = slots + DEFAULT_CUSTOM_HEX }) { Text("加一色") }
            }
            Spacer(Modifier.weight(1f))
            if (slots.size > 2) {
                TextButton(onClick = {
                    slots = slots.dropLast(1)
                    active = active.coerceAtMost(slots.lastIndex)
                }) { Text("减一色") }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "点色块切换要调整的颜色，拖动滑块调色",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        key(active) {
            HsvColorPicker(
                hex = normalizeHex(activeHex),
                onHexChange = { updated ->
                    slots = slots.toMutableList().also { it[active] = updated }
                }
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("取消") }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    val picks = slots.filterNotNull()
                        .map { ColorPick(name = normalizeHex(it), hex = normalizeHex(it)) }
                        .distinctBy { it.hex }
                    onConfirm(picks)
                },
                enabled = slots.any { it != null },
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("用这几个颜色", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private const val GRID_COLUMNS = 5
private const val DEFAULT_CUSTOM_HEX = "#E53935"

/** HsvColorPicker 输出 #AARRGGBB，这里统一成 #RRGGBB 方便存储与比较。 */
private fun normalizeHex(hex: String): String {
    val raw = hex.removePrefix("#").uppercase()
    return when (raw.length) {
        8 -> "#" + raw.takeLast(6)
        6 -> "#$raw"
        else -> hex.uppercase()
    }
}
