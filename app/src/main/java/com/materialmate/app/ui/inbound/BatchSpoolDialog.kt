package com.materialmate.app.ui.inbound

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NewLabel
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.AvailableSpool
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.MotionSprings
import com.materialmate.app.ui.theme.WorkshopSearchField
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.drillInTransition
import com.materialmate.app.ui.theme.quickCrossfadeTransition
import com.materialmate.app.ui.theme.tnum

private enum class SpoolMode { NONE, NEW, EXISTING }

/**
 * 入库批量料盘配置抽屉（清植手账 Leaf & Paper 全新设计）：
 * - 单层流畅 `ModalBottomSheet`：不再弹出嵌套 AlertDialog，总览与单卷编辑在抽屉内无缝横移切换；
 * - 快捷预设网格：一键「全部无盘 / 全用原厂盘 / 自动选空盘 / 统一新盘」；
 * - 分卷卡片：左侧语义色条区分无盘 / 新盘 / 已有盘，编号徽标清爽直观；
 * - GPU 滑动三段模式器 + 卡片化可拆/不可拆选择 + 统一 `WorkshopSearchField` 空盘检索。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(initial) { mutableStateOf(initial) }
    // null = overview; -1 = apply new spool to all rolls; >= 0 = single roll index
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        AnimatedContent(
            targetState = editingIndex,
            transitionSpec = {
                val opening = targetState != null && initialState == null
                drillInTransition(opening = opening)
            },
            contentKey = { it ?: -99 },
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
            label = "batchSpoolStep"
        ) { currentIndex ->
            if (currentIndex == null) {
                SpoolOverviewStep(
                    draft = draft,
                    types = types,
                    available = available,
                    knownSpools = knownSpools,
                    defaultNewType = defaultNewType,
                    onUpdateDraft = { draft = it },
                    onExistingSelected = onExistingSelected,
                    onEditRoll = { editingIndex = it },
                    onDismiss = onDismiss,
                    onConfirm = { onConfirm(draft) }
                )
            } else {
                val usedByOtherRolls = draft.mapIndexedNotNull { roll, assignment ->
                    (assignment as? SpoolAssignment.Existing)?.spoolId?.takeIf { roll != currentIndex }
                }.toSet()
                SpoolEditorStep(
                    index = currentIndex,
                    initial = draft.getOrElse(currentIndex) { SpoolAssignment.None },
                    types = types,
                    available = available,
                    knownSpools = knownSpools,
                    usedByOtherRolls = usedByOtherRolls,
                    defaultNewType = defaultNewType,
                    allowExisting = currentIndex >= 0,
                    onQueryChange = onQueryChange,
                    onLoadMore = onLoadMore,
                    onRetry = onRetry,
                    onExistingSelected = onExistingSelected,
                    onBack = { editingIndex = null },
                    onClose = onDismiss,
                    onSave = { assignment ->
                        draft = draft.mapIndexed { roll, previous ->
                            if (currentIndex < 0 || roll == currentIndex) assignment else previous
                        }
                        editingIndex = null
                    }
                )
            }
        }
    }
}

@Composable
private fun SpoolOverviewStep(
    draft: List<SpoolAssignment>,
    types: List<SpoolTypeEntity>,
    available: InboundAvailableSpools,
    knownSpools: Map<Long, AvailableSpool>,
    defaultNewType: SpoolTypeEntity?,
    onUpdateDraft: (List<SpoolAssignment>) -> Unit,
    onExistingSelected: (AvailableSpool?) -> Unit,
    onEditRoll: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val newCount = draft.count { it is SpoolAssignment.New }
    val existingCount = draft.count { it is SpoolAssignment.Existing }
    val noneCount = draft.size - newCount - existingCount

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部标题与汇总胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.configureSpoolsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s.configureSpoolsSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = s.close, tint = scheme.onSurfaceVariant)
            }
        }

        // 实时状态概览条
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = scheme.primaryContainer.copy(alpha = 0.72f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Album,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.spoolSummaryLine(noneCount, newCount, existingCount),
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 快捷预设 2×2 卡片网格
        val presets = buildList<PresetTileData> {
            add(
                PresetTileData(
                    label = s.presetAllNone,
                    icon = Icons.Outlined.DoNotDisturbOn,
                    active = draft.all { it == SpoolAssignment.None },
                    onClick = { onUpdateDraft(List(draft.size) { SpoolAssignment.None }) }
                )
            )
            if (defaultNewType != null) {
                add(
                    PresetTileData(
                        label = s.presetAllNewOem,
                        icon = Icons.Outlined.NewLabel,
                        active = draft.all { it is SpoolAssignment.New && it.typeId == defaultNewType.id },
                        onClick = {
                            onUpdateDraft(
                                List(draft.size) {
                                    SpoolAssignment.New(defaultNewType.id, defaultNewType.detachableByDefault)
                                }
                            )
                        }
                    )
                )
            }
            if (available.spools.isNotEmpty()) {
                add(
                    PresetTileData(
                        label = s.presetAutoIdle,
                        icon = Icons.Outlined.AutoFixHigh,
                        active = false,
                        onClick = {
                            val pool = available.spools
                            pool.take(draft.size).forEach { onExistingSelected(it) }
                            onUpdateDraft(
                                List(draft.size) { idx ->
                                    pool.getOrNull(idx)?.let { SpoolAssignment.Existing(it.id) }
                                        ?: SpoolAssignment.None
                                }
                            )
                        }
                    )
                )
            }
            if (draft.size > 1) {
                add(
                    PresetTileData(
                        label = s.presetBatchNew,
                        icon = Icons.Outlined.Layers,
                        active = false,
                        onClick = { onEditRoll(-1) }
                    )
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { preset ->
                        PresetTile(
                            data = preset,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                preset.onClick()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        // 逐卷配置卡片列表
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(draft) { roll, assignment ->
                val accentColor = when (assignment) {
                    SpoolAssignment.None -> scheme.outlineVariant
                    is SpoolAssignment.New -> scheme.primary
                    is SpoolAssignment.Existing -> scheme.tertiary
                }
                val badgeBg = when (assignment) {
                    SpoolAssignment.None -> scheme.surfaceContainer
                    is SpoolAssignment.New -> scheme.primaryContainer
                    is SpoolAssignment.Existing -> scheme.tertiaryContainer
                }
                val badgeFg = when (assignment) {
                    SpoolAssignment.None -> scheme.onSurfaceVariant
                    is SpoolAssignment.New -> scheme.primary
                    is SpoolAssignment.Existing -> scheme.tertiary
                }
                val detailText = when (assignment) {
                    SpoolAssignment.None -> s.noSpool
                    is SpoolAssignment.New -> types.firstOrNull { it.id == assignment.typeId }
                        ?.let { s.spoolNewSummary(it.name, assignment.detachable) }
                        ?: s.spoolTypeUnavailable
                    is SpoolAssignment.Existing -> knownSpools[assignment.spoolId]?.displayName
                        ?: available.spools.firstOrNull { it.id == assignment.spoolId }?.displayName
                        ?: s.spoolUnavailable
                }
                Surface(
                    onClick = { onEditRoll(roll) },
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .fillMaxHeight()
                                .background(accentColor)
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(badgeBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#${(roll + 1).toString().padStart(2, '0')}",
                                    style = MaterialTheme.typography.labelSmall.tnum(),
                                    fontWeight = FontWeight.Bold,
                                    color = badgeFg
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = s.rollItemTitle(roll),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = s.edit,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // 底部主操作栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text(s.cancel, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1.6f)
                    .height(50.dp)
            ) {
                Text(s.applyConfig, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

private data class PresetTileData(
    val label: String,
    val icon: ImageVector,
    val active: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun PresetTile(
    data: PresetTileData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (data.active) scheme.primaryContainer else scheme.surface,
        border = BorderStroke(
            width = if (data.active) 1.5.dp else 1.dp,
            color = if (data.active) scheme.primary else scheme.outlineVariant
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = data.icon,
                contentDescription = null,
                tint = if (data.active) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = data.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (data.active) FontWeight.Bold else FontWeight.SemiBold,
                color = if (data.active) scheme.onPrimaryContainer else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpoolEditorStep(
    index: Int,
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
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSave: (SpoolAssignment) -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val modes = remember(allowExisting) {
        SpoolMode.entries.filter { allowExisting || it != SpoolMode.EXISTING }
    }
    var mode by remember(initial, allowExisting) {
        mutableStateOf(
            when (initial) {
                SpoolAssignment.None -> SpoolMode.NONE
                is SpoolAssignment.New -> SpoolMode.NEW
                is SpoolAssignment.Existing -> if (allowExisting) SpoolMode.EXISTING else SpoolMode.NEW
            }
        )
    }
    val initialNew = (initial as? SpoolAssignment.New)
        ?.takeIf { draft -> types.any { it.id == draft.typeId } }
    val defaultNew = defaultNewType
        ?.takeIf { type -> types.any { it.id == type.id } }
        ?.let { SpoolAssignment.New(it.id, it.detachableByDefault) }
    var newSpool by remember(initial, defaultNewType) { mutableStateOf(initialNew ?: defaultNew) }
    var existingId by remember(initial) { mutableStateOf((initial as? SpoolAssignment.Existing)?.spoolId) }

    val selectedExisting: AvailableSpool? = existingId?.let { id ->
        if (id in usedByOtherRolls) null
        else available.spools.firstOrNull { it.id == id } ?: knownSpools[id]
    }
    val result = when (mode) {
        SpoolMode.NONE -> SpoolAssignment.None
        SpoolMode.NEW -> newSpool?.takeIf { draft -> types.any { it.id == draft.typeId } }
        SpoolMode.EXISTING -> selectedExisting?.let { SpoolAssignment.Existing(it.id) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶部返回 + 标题
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = s.back,
                        tint = scheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (index < 0) s.batchNewTitle else s.editRollSpoolTitle(index),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = s.close, tint = scheme.onSurfaceVariant)
            }
        }

        // GPU 滑动模式选择器
        SpoolModeSegmentedBar(
            modes = modes,
            selected = mode,
            onSelect = { mode = it }
        )

        // 模式内容区
        AnimatedContent(
            targetState = mode,
            transitionSpec = { quickCrossfadeTransition() },
            label = "spoolModeContent"
        ) { currentMode ->
            when (currentMode) {
                SpoolMode.NONE -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = scheme.surface,
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(scheme.surfaceContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Inventory2,
                                    contentDescription = null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = s.spoolNoneHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                SpoolMode.NEW -> {
                    NewSpoolEditorSection(
                        types = types,
                        selectedTypeId = newSpool?.typeId,
                        detachable = newSpool?.detachable ?: true,
                        onSpecChange = { id, canDetach ->
                            newSpool = SpoolAssignment.New(id, canDetach)
                        }
                    )
                }

                SpoolMode.EXISTING -> {
                    InboundAvailableSpoolPicker(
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
        }

        Button(
            onClick = { result?.let(onSave) },
            enabled = result != null,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(s.applyRollConfig, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun SpoolModeSegmentedBar(
    modes: List<SpoolMode>,
    selected: SpoolMode,
    onSelect: (SpoolMode) -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val selectedIdx = modes.indexOf(selected).coerceAtLeast(0)
    val animIdx = animateFloatAsState(
        targetValue = selectedIdx.toFloat(),
        animationSpec = MotionSprings.SlidingPill,
        label = "spoolModeIdx"
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainer)
            .padding(3.dp)
    ) {
        val segWidth = maxWidth / modes.size
        Box(
            modifier = Modifier
                .width(segWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = size.width * animIdx.value }
                .clip(RoundedCornerShape(11.dp))
                .background(scheme.primary)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            modes.forEach { option ->
                val isSelected = option == selected
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                    animationSpec = tween(MotionDurations.Micro, easing = MotionCurves.Standard),
                    label = "spoolModeText"
                )
                val label = when (option) {
                    SpoolMode.NONE -> s.spoolModeNone
                    SpoolMode.NEW -> s.spoolModeNew
                    SpoolMode.EXISTING -> s.spoolModeExisting
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (!isSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelect(option)
                            }
                        )
                        .semantics {
                            this.selected = isSelected
                            role = Role.Tab
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewSpoolEditorSection(
    types: List<SpoolTypeEntity>,
    selectedTypeId: Long?,
    detachable: Boolean,
    onSpecChange: (Long, Boolean) -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val current = types.firstOrNull { it.id == selectedTypeId }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (types.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = s.addSpoolTypeFirst,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
            return
        }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = current?.let { "${it.name} · ${it.code}" }.orEmpty(),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text(s.spoolTypeLabel) },
                supportingText = { Text(s.spoolTypeHint) },
                shape = RoundedCornerShape(14.dp),
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                types.forEach { type ->
                    DropdownMenuItem(
                        text = { Text("${type.name} · ${type.code}") },
                        onClick = {
                            onSpecChange(type.id, type.detachableByDefault)
                            expanded = false
                        }
                    )
                }
            }
        }

        if (current != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetachabilityOptionCard(
                    title = s.detachable,
                    subtitle = s.detachableDesc,
                    selected = detachable,
                    onClick = { onSpecChange(current.id, true) },
                    modifier = Modifier.weight(1f)
                )
                DetachabilityOptionCard(
                    title = s.nonDetachable,
                    subtitle = s.nonDetachableDesc,
                    selected = !detachable,
                    onClick = { onSpecChange(current.id, false) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DetachabilityOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) scheme.primaryContainer else scheme.surface,
        border = BorderStroke(
            width = if (selected) 1.8.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                Icon(
                    imageVector = if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) scheme.primary else scheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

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
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkshopSearchField(
            value = state.query,
            onValueChange = onQueryChange,
            placeholder = s.searchSpoolPlaceholder
        )
        when {
            !state.loaded && state.failed -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.loadIdleFailed,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetry) { Text(s.retry) }
                    }
                }
            }
            !state.loaded -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.loadedSpoolSummary(state.spools.size, state.total),
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected != null && spools.none { it.id == selected.id }) {
                        Text(
                            text = s.selectedPrefix(selected.displayName),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (spools.isEmpty()) {
                        item(key = "inbound-spool-empty") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.surface,
                                border = BorderStroke(1.dp, scheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        state.spools.isEmpty() && state.query.isBlank() -> s.noIdleSpools
                                        state.spools.isEmpty() -> s.noMatchingIdleSpools
                                        else -> s.noIdleSpoolsOnPage
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(spools, key = { it.id }) { record ->
                            val isSelected = record.id == selected?.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) scheme.primaryContainer else scheme.surface,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) scheme.primary else scheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .selectable(isSelected, role = Role.RadioButton) { onSelect(record) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) scheme.primary else scheme.outlineVariant)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = record.displayName,
                                            style = MaterialTheme.typography.titleSmall.tnum(),
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = s.detachability(record.detachable),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (isSelected) scheme.primary else scheme.outline,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (state.hasMore) {
                        item(key = "inbound-spool-load-more") {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !state.loadingMore,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (state.loadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (state.loadingMore) s.loadingMore else s.loadMoreIdleSpools)
                            }
                        }
                    }
                }
            }
        }
    }
}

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
