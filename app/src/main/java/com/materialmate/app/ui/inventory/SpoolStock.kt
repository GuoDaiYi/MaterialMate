package com.materialmate.app.ui.inventory

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.FilterMenuChip
import com.materialmate.app.ui.components.RequiredReasonField
import com.materialmate.app.ui.components.SpoolTypeFields
import com.materialmate.app.ui.components.detachabilityLabel
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.WorkshopSearchField
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.quickCrossfadeTransition
import com.materialmate.app.ui.theme.tnum

/**
 * 料盘库存标签页（清植手账新版）：
 * - 顶部 3 个可点击状态筛选 Bento 卡 + 实心「新增」按钮；
 * - 列表卡片左侧带状态色条，已绑定盘直接显示色标 + 品牌种类 + 短卷号 + 剩余克数；
 * - 点开详情为状态驱动底部抽屉，支持单页退绑/启用预览、空闲盘直接绑定耗材、双向跳转、批量登记。
 */
@Composable
fun SpoolStock(state: InventoryUiState, viewModel: InventoryViewModel) {
    val s = appStrings
    var adding by remember { mutableStateOf(false) }
    val tab = state.spoolTab
    LaunchedEffect(Unit) { viewModel.ensureSpoolTabLoaded() }
    val matches = tab.spools
    val available = tab.totals.available
    val bound = tab.totals.bound
    val exhausted = tab.totals.exhausted

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpoolQuickStatTile(
                        label = s.spoolIdle,
                        count = available,
                        selected = tab.statusFilter == SpoolStatusFilter.AVAILABLE,
                        activeBg = MaterialTheme.colorScheme.primaryContainer,
                        activeContent = MaterialTheme.colorScheme.primary,
                        onClick = {
                            viewModel.onSpoolStatusFilterChange(
                                if (tab.statusFilter == SpoolStatusFilter.AVAILABLE) null
                                else SpoolStatusFilter.AVAILABLE
                            )
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    SpoolQuickStatTile(
                        label = s.spoolBoundShort,
                        count = bound,
                        selected = tab.statusFilter == SpoolStatusFilter.BOUND,
                        activeBg = MaterialTheme.colorScheme.tertiaryContainer,
                        activeContent = MaterialTheme.colorScheme.tertiary,
                        onClick = {
                            viewModel.onSpoolStatusFilterChange(
                                if (tab.statusFilter == SpoolStatusFilter.BOUND) null
                                else SpoolStatusFilter.BOUND
                            )
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    SpoolQuickStatTile(
                        label = s.spoolUsedUp,
                        count = exhausted,
                        selected = tab.statusFilter == SpoolStatusFilter.EXHAUSTED,
                        activeBg = MaterialTheme.colorScheme.surfaceContainerHighest,
                        activeContent = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            viewModel.onSpoolStatusFilterChange(
                                if (tab.statusFilter == SpoolStatusFilter.EXHAUSTED) null
                                else SpoolStatusFilter.EXHAUSTED
                            )
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    Surface(
                        onClick = { adding = true },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxHeight()
                            .heightIn(min = 58.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = s.newSpoolBtn,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
                WorkshopSearchField(
                    value = tab.query,
                    onValueChange = viewModel::onSpoolQueryChange,
                    placeholder = s.searchSpoolInvPlaceholder
                )
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterMenuChip(
                    title = s.type,
                    selected = tab.typeFilter,
                    options = tab.typeOptions,
                    optionLabel = { it },
                    onSelect = viewModel::onSpoolTypeFilterChange
                )
                if (tab.statusFilter != null || tab.typeFilter != null) {
                    TextButton(onClick = viewModel::clearSpoolFilters) { Text(s.clearFilters) }
                }
            }
        }
        if (!tab.loaded && tab.loading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        } else if (matches.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = if (available + bound + exhausted == 0) s.noSpoolsTitle else s.noMatchSpoolsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (available + bound + exhausted == 0) s.noSpoolsDesc else s.noMatchSpoolsDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        items(matches, key = { it.spool.id }) { record ->
            SpoolListCard(
                record = record,
                onClick = { viewModel.openSpool(record.spool.id) }
            )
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
                    text = appStrings.spoolMatchSummary(tab.totalMatching, tab.spools.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
            }
        }
    }
    if (adding) {
        AddSpoolSheet(
            types = state.spoolTypes,
            onDismiss = { adding = false },
            onConfirm = { id, detachable, count ->
                viewModel.addSpools(id, detachable, count)
                adding = false
            }
        )
    }
    state.spoolDetail?.let {
        SpoolDetails(it, viewModel) { viewModel.closeSpool() }
    }
}

@Composable
private fun SpoolQuickStatTile(
    label: String,
    count: Int,
    selected: Boolean,
    activeBg: Color,
    activeContent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) activeBg else scheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) activeContent.copy(alpha = 0.6f) else scheme.outlineVariant
        ),
        modifier = modifier.semantics {
            contentDescription = "$label $count 个，点按筛选"
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.titleLarge.tnum(),
                fontWeight = FontWeight.Bold,
                color = if (selected) activeContent else scheme.onSurface,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) activeContent else scheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SpoolListCard(
    record: SpoolRecord,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val stripeColor = when {
        record.isAvailable -> scheme.primary
        record.spool.exhausted -> scheme.outlineVariant
        else -> scheme.tertiary
    }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(18.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(stripeColor)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 66.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = record.number,
                            style = MaterialTheme.typography.titleMedium.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${record.typeName} · ${appStrings.detachability(record.spool.detachable)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    if (record.materialTicketNo != null) {
                        val hexes = record.materialColorHexList
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hexes.isNotEmpty()) {
                                ColorDots(hexes = hexes, size = 12.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            val summary = buildString {
                                val brand = record.materialBrandName
                                val type = record.materialTypeName
                                if (!brand.isNullOrBlank() || !type.isNullOrBlank()) {
                                    append(listOfNotNull(brand, type).joinToString(" "))
                                    append(" ")
                                }
                                append(shortRollNumber(record.materialTicketNo))
                                record.materialRemainingGrams?.let { append(" · ${appStrings.remainingShort(it)}") }
                            }
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall.tnum(),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else if (record.isAvailable) {
                        Text(
                            text = appStrings.readyToBind,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                            maxLines = 1
                        )
                    } else {
                        Text(
                            text = appStrings.nonDetachableUsedUpHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                SpoolStatusPill(record)
            }
        }
    }
}

@Composable
private fun SpoolStatusPill(record: SpoolRecord) {
    val container = when {
        record.isAvailable -> MaterialTheme.colorScheme.primaryContainer
        record.spool.exhausted -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val content = when {
        record.isAvailable -> MaterialTheme.colorScheme.primary
        record.spool.exhausted -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
        contentColor = content
    ) {
        Text(
            text = when {
                record.isAvailable -> appStrings.spoolAvailable
                record.spool.exhausted -> appStrings.spoolExhausted
                else -> appStrings.spoolBound
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

/** 批量新增料盘抽屉（一次可登记 1–20 个同种类同属性空盘）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSpoolSheet(
    types: List<SpoolTypeEntity>,
    onDismiss: () -> Unit,
    onConfirm: (Long, Boolean, Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var typeId by remember { mutableStateOf(types.firstOrNull()?.id) }
    var detachable by remember { mutableStateOf(types.firstOrNull()?.detachableByDefault ?: true) }
    var count by remember { mutableIntStateOf(1) }
    val selected = types.firstOrNull { it.id == typeId }
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = appStrings.addSpoolTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            SpoolTypeFields(types, typeId, detachable) { id, canDetach ->
                typeId = id
                detachable = canDetach
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appStrings.registerCount,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (count == 1) "生成 1 个新盘号" else "按序自动生成 $count 个连续盘号",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { if (count > 1) count-- },
                    enabled = count > 1,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = scheme.surfaceContainer,
                        contentColor = scheme.primary
                    ),
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "减少数量", modifier = Modifier.size(18.dp))
                }
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.titleLarge.tnum(),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                IconButton(
                    onClick = { if (count < 20) count++ },
                    enabled = count < 20,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer
                    ),
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "增加数量", modifier = Modifier.size(18.dp))
                }
            }
            Button(
                onClick = { selected?.let { onConfirm(it.id, detachable, count) } },
                enabled = selected != null,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = appStrings.registerSpoolBtn(count),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Bounded available-spool picker for binding dialogs.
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
            Text("绑定料盘", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("确认绑定", fontWeight = FontWeight.Bold)
            }
        }
    }
}

private enum class BoundedBindMode { EXISTING, NEW }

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
                AnimatedContent(
                    targetState = createNew,
                    transitionSpec = { quickCrossfadeTransition() },
                    modifier = Modifier.fillMaxWidth(),
                    label = "spoolSourceChoice"
                ) { usingNew ->
                    if (usingNew) {
                        SpoolTypeFields(types, newSpool?.typeId, newSpool?.detachable) { id, detachable ->
                            newSpool = SpoolAssignment.New(id, detachable)
                        }
                    } else {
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

private enum class SpoolAction { RELEASE, REACTIVATE, BIND_MATERIAL, DELETE }

/**
 * 状态驱动的料盘详情底部抽屉：
 * 取代旧版 3 层嵌套 AlertDialog，直接展示绑定耗材卡片（可跳详情）、
 * 空闲盘可改可拆属性并直接反向绑定耗材、单页完成退绑/启用并实时预览结果。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpoolDetails(record: SpoolRecord, viewModel: InventoryViewModel, onDismiss: () -> Unit) {
    var pending by remember(record.spool.id) { mutableStateOf<SpoolAction?>(null) }

    when (pending) {
        SpoolAction.RELEASE -> {
            SpoolReleaseSheet(
                record = record,
                reactivating = false,
                onDismiss = { pending = null },
                onConfirm = { status, reason ->
                    viewModel.releaseSpool(record, status, reason)
                    onDismiss()
                }
            )
            return
        }
        SpoolAction.REACTIVATE -> {
            SpoolReleaseSheet(
                record = record,
                reactivating = true,
                onDismiss = { pending = null },
                onConfirm = { _, reason ->
                    viewModel.reactivateSpool(record, reason)
                    onDismiss()
                }
            )
            return
        }
        SpoolAction.BIND_MATERIAL -> {
            ReverseBindMaterialSheet(
                spool = record,
                loadItems = viewModel::loadBindableItems,
                onDismiss = { pending = null },
                onSelect = { item ->
                    viewModel.bindSpoolById(record, item.id, item.ticketNo)
                    onDismiss()
                }
            )
            return
        }
        SpoolAction.DELETE -> {
            LinkedDeletionDialog(
                title = "删除料盘",
                message = "确定删除 ${record.displayName} 吗？",
                keepLabel = record.materialTicketNo?.let { "仅删除料盘，保留耗材 $it" },
                deleteBothLabel = "同时删除绑定的耗材",
                keepExplanation = "耗材将显示为无料盘，原重量与状态保留。",
                onDismissRequest = { pending = null },
                onConfirm = {
                    viewModel.deleteSpool(record, it)
                    onDismiss()
                }
            )
            return
        }
        null -> Unit
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 顶部身份行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                record.isAvailable -> scheme.primaryContainer
                                record.spool.exhausted -> scheme.surfaceContainerHigh
                                else -> scheme.tertiaryContainer
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Album,
                        contentDescription = null,
                        tint = when {
                            record.isAvailable -> scheme.primary
                            record.spool.exhausted -> scheme.onSurfaceVariant
                            else -> scheme.tertiary
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.number,
                        style = MaterialTheme.typography.headlineSmall.tnum(),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${record.typeName} · ${detachabilityLabel(record.spool.detachable)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                SpoolStatusPill(record)
            }

            // 绑定耗材迷你卡（可点击直接跳转该卷详情）
            if (record.spool.itemId != null && record.materialTicketNo != null) {
                Surface(
                    onClick = { viewModel.openBoundMaterial(record.spool.itemId) },
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val hexes = record.materialColorHexList
                        if (hexes.isNotEmpty()) {
                            ColorDots(hexes = hexes, size = 20.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = listOfNotNull(
                                    record.materialBrandName,
                                    record.materialTypeName,
                                    shortRollNumber(record.materialTicketNo)
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val statusLabel = record.materialStatus?.let(MaterialStatus::fromStorage)?.label.orEmpty()
                            Text(
                                text = "$statusLabel · 剩余 ${record.materialRemainingGrams ?: 0} g · ${record.materialTicketNo}",
                                style = MaterialTheme.typography.labelSmall.tnum(),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = appStrings.boundDetails,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.primary
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 空闲料盘可直接修正可拆/不可拆属性
            if (record.isAvailable) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "料盘属性",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = record.spool.detachable,
                            onClick = {
                                if (!record.spool.detachable) viewModel.updateSpoolDetachable(record, true)
                            },
                            label = { Text("可拆（用尽回空闲）") }
                        )
                        FilterChip(
                            selected = !record.spool.detachable,
                            onClick = {
                                if (record.spool.detachable) viewModel.updateSpoolDetachable(record, false)
                            },
                            label = { Text("不可拆（用尽停用）") }
                        )
                    }
                }
            }

            // 状态驱动主操作按钮
            val canRelease = record.spool.detachable || record.materialStatus == MaterialStatus.IN_USE.storageValue
            when {
                record.isAvailable -> {
                    Button(
                        onClick = { pending = SpoolAction.BIND_MATERIAL },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(appStrings.bindMaterial, fontWeight = FontWeight.Bold)
                    }
                }
                canRelease && record.spool.itemId != null -> {
                    Button(
                        onClick = { pending = SpoolAction.RELEASE },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(appStrings.releaseSpool, fontWeight = FontWeight.Bold)
                    }
                }
                record.spool.exhausted -> {
                    Button(
                        onClick = { pending = SpoolAction.REACTIVATE },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(appStrings.reactivateSpool, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 次要操作：删除
            TextButton(
                onClick = { pending = SpoolAction.DELETE },
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text("删除此料盘")
            }
        }
    }
}

/**
 * 单页退绑 / 手动启用抽屉：取消旧版两步「下一步 → 确认」，实时预览操作后果。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpoolReleaseSheet(
    record: SpoolRecord,
    reactivating: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (MaterialStatus, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    val status = record.materialStatus?.let(MaterialStatus::fromStorage)
    val canMarkLoose = !reactivating && (status == MaterialStatus.USED_UP || status == MaterialStatus.IN_USE)
    val reasonRequired = reactivating || status == MaterialStatus.IN_USE || status == MaterialStatus.UNOPENED
    var target by remember { mutableStateOf(if (canMarkLoose) MaterialStatus.LOOSE else MaterialStatus.DISCARDED) }
    var reason by remember { mutableStateOf("") }
    val actionTitle = if (reactivating) "手动启用" else "退绑料盘"
    val effect = when {
        !reactivating -> "原耗材 → ${target.label}（保留 ${record.materialRemainingGrams ?: 0} g） · 料盘 → 空闲"
        status == MaterialStatus.DISCARDED -> "原耗材保持已废弃 · 料盘 → 空闲"
        record.spool.itemId != null -> "原耗材 → 散盘 · 料盘 → 空闲"
        else -> "料盘 → 空闲，可重新绑定"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "$actionTitle · ${record.number}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (canMarkLoose) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "退绑后原耗材转为",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = target == MaterialStatus.LOOSE,
                            onClick = { target = MaterialStatus.LOOSE },
                            label = { Text("散盘（保留余量）") }
                        )
                        FilterChip(
                            selected = target == MaterialStatus.DISCARDED,
                            onClick = { target = MaterialStatus.DISCARDED },
                            label = { Text("已废弃") }
                        )
                    }
                }
            }
            if (reasonRequired) {
                RequiredReasonField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = if (reactivating) "启用原因" else "退绑原因"
                )
            }
            // 实时结果预览条
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = scheme.primaryContainer.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = "操作后效果",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = effect,
                        style = MaterialTheme.typography.bodySmall.tnum(),
                        color = scheme.onPrimaryContainer
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) { Text("取消") }
                Button(
                    onClick = { onConfirm(target, reason) },
                    enabled = !reasonRequired || reason.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1.4f).height(48.dp)
                ) {
                    Text(
                        text = if (reactivating) "确认启用" else "确认退绑",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** 反向绑定抽屉：在「料盘」页直接为空闲料盘挑选可绑定的耗材卷。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReverseBindMaterialSheet(
    spool: SpoolRecord,
    loadItems: suspend (String) -> List<InventoryItemEntity>,
    onDismiss: () -> Unit,
    onSelect: (InventoryItemEntity) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<InventoryItemEntity>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(query) {
        loading = true
        items = loadItems(query)
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "为 ${spool.number} 绑定耗材",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            WorkshopSearchField(
                value = query,
                onValueChange = { query = it.take(40) },
                placeholder = "搜索品牌 / 种类 / 颜色 / 单号"
            )
            when {
                loading -> Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                items.isEmpty() -> Text(
                    text = if (query.isBlank()) "暂无可绑定的未装盘耗材" else "没有找到匹配的耗材",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
                else -> LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        val hexes = remember(item.colorHexes, item.colorHex) {
                            item.colorHexes.split("|").filter { it.isNotBlank() }
                                .ifEmpty { listOf(item.colorHex) }
                        }
                        Surface(
                            onClick = { onSelect(item) },
                            shape = RoundedCornerShape(14.dp),
                            color = scheme.surface,
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ColorDots(hexes = hexes, size = 18.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.brandName} · ${item.typeLabel} ${shortRollNumber(item.ticketNo)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.colorName} · ${MaterialStatus.fromStorage(item.status).label} · 余 ${item.remainingGrams} g",
                                        style = MaterialTheme.typography.labelSmall.tnum(),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "绑定",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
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
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
