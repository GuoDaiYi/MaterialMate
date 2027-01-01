@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.materialmate.app.ui.consume

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.components.TodayConsumptionCard
import com.materialmate.app.ui.inventory.typeLabel
import com.materialmate.app.ui.scale.ScaleSyncEntryCard
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val CONSUME_PRESETS = listOf(50, 100, 200)
private val FALLBACK_DOT = listOf("#8B93A3")

/**
 * 快速选择步骤的展示快照。
 *
 * 转场退场期间旧页面必须仍用旧快照渲染：若直接读最新 state，唯一命中后选项 / 候选被清空，
 * 退场页面会瞬间变矮（抽屉先塌再弹回），并闪出「没有符合条件的耗材」。
 */
private data class PickStepView(
    val pick: QuickPick,
    val colorOptions: List<QuickOption>,
    val brandOptions: List<QuickOption>,
    val typeOptions: List<QuickOption>,
    val candidates: List<ConsumableRoll>,
    val candidateTotal: Int,
    val candidatesLoading: Boolean,
    val loadingMoreCandidates: Boolean,
    val availableRollCount: Int,
    val dataLoaded: Boolean
)

/** 数量步骤的展示快照；保证「更换耗材」退场期间预览数字与按钮状态不闪动。 */
private data class AmountStepView(
    val addInput: String,
    val addSaving: Boolean,
    val inputError: String?,
    val consumeGrams: Int?,
    val remainingAfter: Int?,
    val canConfirm: Boolean
)

/** 添加消耗抽屉的两步内容；AnimatedContent 的目标态携带耗材与展示快照，退场内容稳定不闪回。 */
private sealed interface AddStep {
    val key: String
    data class Pick(val view: PickStepView) : AddStep {
        override val key: String get() = "pick"
    }
    data class Amount(val roll: ConsumableRoll, val view: AmountStepView) : AddStep {
        override val key: String get() = "amount"
    }
}

private fun ConsumeUiState.toAddStep(): AddStep {
    val roll = addSelected ?: return AddStep.Pick(
        PickStepView(
            pick = pick,
            colorOptions = colorOptions,
            brandOptions = brandOptions,
            typeOptions = typeOptions,
            candidates = candidates,
            candidateTotal = candidateTotal,
            candidatesLoading = candidatesLoading,
            loadingMoreCandidates = loadingMoreCandidates,
            availableRollCount = availableRollCount,
            dataLoaded = sheetDataLoaded
        )
    )
    return AddStep.Amount(
        roll = roll,
        view = AmountStepView(
            addInput = addInput,
            addSaving = addSaving,
            inputError = inputError,
            consumeGrams = consumeGrams,
            remainingAfter = remainingAfter,
            canConfirm = canConfirm
        )
    )
}

@Composable
fun ConsumeScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState,
    onOpenScale: () -> Unit = {}
) {
    val s = appStrings
    val viewModel: ConsumeViewModel = viewModel(factory = ConsumeViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    val scaleLive by container.scaleClient.state.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .filterNotNull()
            .collect { message ->
                // Consume before showing: a cancelled screen never replays old toasts.
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(message)
            }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.result }
            .filterNotNull()
            .collect { result ->
                // Move the one-shot receipt out of state before waiting on the
                // Snackbar, so tab switches / recomposition cannot replay undo.
                val receipt = viewModel.takeResultForDisplay() ?: return@collect
                val outcome = snackbarHostState.showSnackbar(
                    message = "已登记消耗 ${receipt.grams} g · 剩余 ${receipt.remainingAfter} g",
                    actionLabel = "撤回",
                    withDismissAction = true,
                    duration = SnackbarDuration.Long
                )
                if (outcome == SnackbarResult.ActionPerformed) {
                    viewModel.undoLastConsume(receipt)
                }
            }
    }

    // 「今日消耗」看板按 usage_daily 的当天聚合行显示；进入页面 / 回到前台时刷新归属日期，
    // 跨天后会触发一次快照重读，避免一直显示昨天的数字。
    LaunchedEffect(Unit) { viewModel.refreshDate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }

    // 添加抽屉的收起动画：关闭后保留最后一帧内容与组件，等 hide() 播完再移出组合。
    var keepAddSheet by remember { mutableStateOf(false) }
    var lastOpenState by remember { mutableStateOf<ConsumeUiState?>(null) }
    SideEffect {
        if (state.addSheetOpen) {
            lastOpenState = state
            keepAddSheet = true
        }
    }
    val shownAddState = if (state.addSheetOpen) state else lastOpenState ?: state

    val today = remember(state.consumptions) { LocalDate.now() }
    val todayRecordCount = remember(state.consumptions, state.dataLoaded, today) {
        if (!state.dataLoaded) null
        else state.consumptions.count { it.displayDate == today }
    }
    val groupedConsumptions = remember(state.consumptions) {
        state.consumptions.groupBy { it.displayDate }
    }
    val listState = rememberLazyListState()
    val showScrollFab by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 2 }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                top = 4.dp,
                end = 20.dp,
                bottom = if (showScrollFab) 84.dp else 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            item(key = "today-bento") {
                ConsumeBentoHero(
                    grams = state.todayGrams.takeIf { state.dataLoaded },
                    costCents = state.todayCostCents.takeIf { state.dataLoaded },
                    todayCount = todayRecordCount,
                    onAddClick = viewModel::openAdd,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            item(key = "scale-sync-entry") {
                ScaleSyncEntryCard(
                    connection = scaleLive.connection,
                    grossGrams = scaleLive.grossGrams,
                    stable = scaleLive.stable,
                    onClick = onOpenScale,
                    modifier = Modifier.padding(bottom = 18.dp)
                )
            }

            item(key = "records-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.allRecords,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    if (state.dataLoaded) {
                        Text(
                            text = s.totalRecordsCount(state.totalConsumeCount),
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (!state.dataLoaded) {
                item(key = "loading-records") {
                    LoadingConsumeState(text = s.loadingRecords)
                }
            } else if (state.consumptions.isEmpty()) {
                item(key = "empty-records") {
                    EmptyConsumeState(
                        title = s.emptyConsumeTitle,
                        description = s.emptyConsumeDesc
                    )
                }
            } else {
                groupedConsumptions.forEach { (day, records) ->
                    item(key = "day-$day") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatConsumeDayHeader(day, today, s.today, s.yesterday),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(Modifier.width(8.dp))
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = s.countRecords(records.size),
                                style = MaterialTheme.typography.labelSmall.tnum(),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    itemsIndexed(records, key = { _, it -> it.id }) { index, record ->
                        ConsumptionRow(
                            record = record,
                            isFirst = index == 0,
                            isLast = index == records.lastIndex,
                            onAdjust = { viewModel.openAdjust(record.id) },
                            onDelete = { viewModel.openDelete(record.id) }
                        )
                    }
                }
                item(key = "records-footer") {
                    if (state.hasMoreConsumptions) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TextButton(
                                onClick = viewModel::loadMoreConsumptions,
                                enabled = !state.loadingMoreConsumptions
                            ) {
                                if (state.loadingMoreConsumptions) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = LocalContentColor.current
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    if (state.loadingMoreConsumptions) {
                                        "正在加载更早的消耗…"
                                    } else {
                                        "加载更早的消耗（已显示 ${state.consumptions.size} / 共 ${state.totalConsumeCount} 条）"
                                    }
                                )
                            }
                        }
                    } else {
                        Text(
                            text = appStrings.allConsumesShown(state.totalConsumeCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                        )
                    }
                }
            }
        }

        // Google Android 导航与操作模式（layout-and-nav-patterns）：
        // 向下滚动超过内联按钮后悬浮显示扩展型 FAB，确保核心「添加消耗」操作随时触手可及。
        AnimatedVisibility(
            visible = showScrollFab,
            enter = fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)) +
                scaleIn(tween(MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate), initialScale = 0.88f),
            exit = fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate)) +
                scaleOut(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedAccelerate), targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = viewModel::openAdd,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(s.addConsume, fontWeight = FontWeight.SemiBold) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }

    if (state.addSheetOpen || keepAddSheet) {
        AddConsumeSheet(
            state = shownAddState,
            open = state.addSheetOpen,
            onHidden = { keepAddSheet = false },
            onDismiss = viewModel::closeAdd,
            onToggleColor = viewModel::toggleColor,
            onToggleBrand = viewModel::toggleBrand,
            onToggleType = viewModel::toggleType,
            onClearPick = viewModel::clearPick,
            onLoadMoreCandidates = viewModel::loadMoreCandidates,
            onSelectCandidate = viewModel::selectCandidate,
            onClearPickedRoll = viewModel::clearPickedRoll,
            onAddInputChange = viewModel::onAddInputChange,
            onAddQuickAmount = viewModel::setAddQuickAmount,
            onConfirmAdd = viewModel::confirm
        )
    }

    state.adjust?.let { adjust ->
        AdjustConsumeSheet(
            adjust = adjust,
            onDismiss = viewModel::closeAdjust,
            onInputChange = viewModel::onAdjustInputChange,
            onQuickAmount = viewModel::setAdjustQuickAmount,
            onConfirm = viewModel::confirmAdjust
        )
    }

    state.delete?.let { delete ->
        DeleteConsumptionDialog(
            delete = delete,
            onDismiss = viewModel::closeDelete,
            onConfirm = viewModel::confirmDelete
        )
    }

    bindingPrompt?.let { prompt ->
        ConsumeSpoolBindingDialog(
            prompt = prompt,
            types = state.spoolTypes,
            available = state.availableSpools,
            availableTotal = state.availableSpoolTotal,
            loadingMore = state.loadingMoreSpools,
            onLoadMore = viewModel::loadMoreAvailableSpools,
            onDismiss = viewModel::dismissBindingPrompt,
            onConfirm = viewModel::confirmBindingPrompt
        )
    }

}

/**
 * 不对称 Bento Hero：左侧大块鲜嫩浅绿今日克数卡，右侧上下叠放「折合花费」白卡与「+ 添加消耗」实心行动块。
 */
@Composable
private fun ConsumeBentoHero(
    grams: Long?,
    costCents: Long?,
    todayCount: Int?,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val gramsValue = grams?.toString() ?: "—"
    val costText = costCents?.let { Formatters.centsToYuanWithSymbol(it) } ?: "—"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight()
                .semantics(mergeDescendants = true) {},
            shape = RoundedCornerShape(24.dp),
            color = scheme.primaryContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.todayUsage,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (todayCount != null) {
                        Text(
                            text = if (todayCount == 0) s.noRecordsYet else s.countRecords(todayCount),
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.surface.copy(alpha = 0.65f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = gramsValue,
                        style = MaterialTheme.typography.displaySmall.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimaryContainer,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "g",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                shape = RoundedCornerShape(18.dp),
                color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = s.estCost,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = costText,
                        style = MaterialTheme.typography.titleLarge.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        maxLines = 1
                    )
                }
            }
            Surface(
                onClick = onAddClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
                shape = RoundedCornerShape(18.dp),
                color = scheme.primary
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = s.addConsume,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 开放式手账流水行：直接排布在宣纸白背景上，零卡片套框，右侧以浅绿数值徽标凸显消耗克数。
 */
@Composable
private fun ConsumptionRow(
    record: ConsumptionRecord,
    isFirst: Boolean,
    isLast: Boolean,
    onAdjust: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (record.editable) Modifier.clickable(onClick = onAdjust) else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorDots(hexes = record.hexes.ifEmpty { FALLBACK_DOT }, size = 22.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${record.brandName} · ${record.typeName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${record.materialLine} · ${record.displayTime} · ${appStrings.remainingShort(record.remainingAfter)}",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "-${record.grams} g",
                    style = MaterialTheme.typography.labelLarge.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.primaryContainer.copy(alpha = 0.72f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                if (!record.editable) {
                    Text(
                        text = record.uneditableReason ?: "不可调整",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "更多操作",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (record.editable) {
                        DropdownMenuItem(
                            text = { Text(appStrings.adjustAmount) },
                            leadingIcon = {
                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onAdjust()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(appStrings.deleteRecord, color = scheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = scheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
        if (!isLast) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 34.dp),
                thickness = 1.dp,
                color = scheme.outlineVariant.copy(alpha = 0.65f)
            )
        }
    }
}

private val CONSUME_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
private val CONSUME_FULL_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

private fun formatConsumeDayHeader(
    day: LocalDate,
    today: LocalDate,
    todayLabel: String = "今天",
    yesterdayLabel: String = "昨天"
): String = when (day) {
    today -> todayLabel
    today.minusDays(1) -> yesterdayLabel
    else -> if (day.year == today.year) day.format(CONSUME_DAY_FORMATTER) else day.format(CONSUME_FULL_DAY_FORMATTER)
}

/**
 * 删除消耗记录的二次确认弹窗（v5.2 新增）。
 *
 * 弹窗不复述说明性口径，只回答一件事：删掉这笔记录后，该卷剩余会从多少变成多少；
 * 耗材已删除 / 已废弃 / 已散盘时明确告知不恢复库存、只删记录并更新统计。
 */
@Composable
private fun DeleteConsumptionDialog(
    delete: DeleteConsumeUiState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除消耗记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDots(hexes = delete.hexes.ifEmpty { FALLBACK_DOT }, size = 22.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${delete.brandName} · ${delete.typeName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOfNotNull(
                                delete.shortNumber ?: "已删除",
                                delete.colorName.takeIf { it.isNotBlank() },
                                delete.spoolNumber
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = "${formatConsumeTime(delete.occurredAt)} · 本次消耗 ${delete.grams} g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = when {
                        !delete.restoresStock ->
                            "${delete.stockSkipReason ?: "该卷不可恢复库存"}，仅删除这条记录并更新数据统计，不恢复库存。"
                        (delete.restoredGrams ?: 0) > 0 ->
                            "删除后，该卷剩余将从 ${delete.currentRemaining} g 恢复到 ${delete.remainingAfter} g，" +
                                "今日消耗与数据统计同步更新。"
                        else -> "该卷已是满卷，删除后库存不变，今日消耗与数据统计同步更新。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "此操作不可撤销。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = delete.canConfirm) {
                if (delete.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = if (delete.saving) "删除中…" else "删除",
                    color = if (delete.saving) LocalContentColor.current else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !delete.saving) { Text("取消") }
        }
    )
}

/* ────────────────────────── 添加消耗：两步抽屉 ────────────────────────── */

/**
 * 添加消耗底部抽屉（v4.4 动画打磨）：
 * - 打开 → 快速选择；唯一命中先在候选区停留一拍，再整页横向滑入数量步骤；
 * - 「更换耗材」反向滑回快速选择并保留条件；候选结果随条件淡入淡出；
 * - 数量步骤的料盘预览、消耗后余量、快捷值与按钮颜色都有过渡动画；
 * - 成功 / 关闭按钮 / 返回手势都会先播放收起动画，再移出组合并弹出 Snackbar。
 */
@Composable
private fun AddConsumeSheet(
    state: ConsumeUiState,
    open: Boolean,
    onHidden: () -> Unit,
    onDismiss: () -> Unit,
    onToggleColor: (String) -> Unit,
    onToggleBrand: (String) -> Unit,
    onToggleType: (String) -> Unit,
    onClearPick: () -> Unit,
    onLoadMoreCandidates: () -> Unit,
    onSelectCandidate: (ConsumableRoll) -> Unit,
    onClearPickedRoll: () -> Unit,
    onAddInputChange: (String) -> Unit,
    onAddQuickAmount: (Int) -> Unit,
    onConfirmAdd: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val keyboard = LocalSoftwareKeyboardController.current

    // 收起：先整段 hide() 动画，再通知父级移除本组件；成功扣减导致的数据变化由父级快照冻结。
    LaunchedEffect(open) {
        if (!open) {
            keyboard?.hide()
            try {
                sheetState.hide()
            } finally {
                onHidden()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.32f)
    ) {
        val step: AddStep = state.toAddStep()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            AnimatedContent(
                targetState = step,
                transitionSpec = { addStepTransition() },
                // 同一步骤内数据刷新（剩余克数、输入等）只更新内容，不重播步骤切换动画
                contentKey = { it.key },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                label = "addStep"
            ) { target ->
                when (target) {
                    is AddStep.Pick -> PickStepContent(
                        view = target.view,
                        onDismiss = onDismiss,
                        onToggleColor = onToggleColor,
                        onToggleBrand = onToggleBrand,
                        onToggleType = onToggleType,
                        onClearPick = onClearPick,
                        onLoadMoreCandidates = onLoadMoreCandidates,
                        onSelectCandidate = onSelectCandidate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    )
                    is AddStep.Amount -> AddAmountContent(
                        view = target.view,
                        selected = target.roll,
                        onDismiss = onDismiss,
                        onChangeMaterial = onClearPickedRoll,
                        onInputChange = onAddInputChange,
                        onQuickAmount = onAddQuickAmount,
                        onConfirmAdd = onConfirmAdd,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}

/**
 * 步骤切换：进入数量步骤从右侧推入，返回快速选择从左侧推回；退场内容只轻微位移并淡出。
 * 抽屉高度变化与横向位移共用 280ms + FastOutSlowInEasing，避免"先变高再跳页"的割裂感。
 */
private fun AnimatedContentTransitionScope<AddStep>.addStepTransition(): ContentTransform {
    val toAmount = targetState is AddStep.Amount && initialState is AddStep.Pick
    val toPick = targetState is AddStep.Pick && initialState is AddStep.Amount
    val slideIn = tween<IntOffset>(durationMillis = MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate)
    val slideOut = tween<IntOffset>(durationMillis = MotionDurations.Quick, easing = MotionCurves.EmphasizedAccelerate)
    val fadeEnter = tween<Float>(durationMillis = MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)
    val fadeExit = tween<Float>(durationMillis = MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate)
    val transition = when {
        toAmount ->
            (slideInHorizontally(animationSpec = slideIn) { width -> width / 3 } + fadeIn(fadeEnter)) togetherWith
                (slideOutHorizontally(animationSpec = slideOut) { width -> -width / 10 } + fadeOut(fadeExit))
        toPick ->
            (slideInHorizontally(animationSpec = slideIn) { width -> -width / 10 } + fadeIn(fadeEnter)) togetherWith
                (slideOutHorizontally(animationSpec = slideOut) { width -> width / 3 } + fadeOut(fadeExit))
        else -> fadeIn(fadeEnter) togetherWith fadeOut(fadeExit)
    }
    return transition.using(
        SizeTransform(clip = true) { _, _ ->
            tween(durationMillis = MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate)
        }
    )
}

/* ────────────────────────── 添加消耗 · 第一步：快速选择 ────────────────────────── */

@Composable
private fun PickStepContent(
    view: PickStepView,
    onDismiss: () -> Unit,
    onToggleColor: (String) -> Unit,
    onToggleBrand: (String) -> Unit,
    onToggleType: (String) -> Unit,
    onClearPick: () -> Unit,
    onLoadMoreCandidates: () -> Unit,
    onSelectCandidate: (ConsumableRoll) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appStrings.addConsume,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = appStrings.quickSelectSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = appStrings.close)
            }
        }
        Spacer(Modifier.height(6.dp))
        if (!view.dataLoaded) {
            LoadingConsumeState(text = appStrings.loading)
            return@Column
        }
        if (view.availableRollCount == 0) {
            EmptyConsumeState(
                title = appStrings.noConsumableRollsTitle,
                description = appStrings.noConsumableRollsDesc
            )
            return@Column
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = appStrings.quickSelect,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            // 条件已选时「清除条件」淡入；取消后淡出，不突然顶动标题。
            AnimatedVisibility(
                visible = view.pick.isActive,
                enter = fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)) +
                    slideInHorizontally(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)) { it / 4 },
                exit = fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate))
            ) {
                TextButton(onClick = onClearPick) { Text(appStrings.clearPick) }
            }
        }
        QuickOptionGroup(
            title = QuickDimension.COLOR.label,
            options = view.colorOptions,
            selected = view.pick.color,
            showDots = true,
            onToggle = onToggleColor
        )
        QuickOptionGroup(
            title = QuickDimension.BRAND.label,
            options = view.brandOptions,
            selected = view.pick.brand,
            showDots = false,
            onToggle = onToggleBrand
        )
        QuickOptionGroup(
            title = QuickDimension.TYPE.label,
            options = view.typeOptions,
            selected = view.pick.typeName,
            showDots = false,
            onToggle = onToggleType
        )
        Spacer(Modifier.height(8.dp))
        // 移除内层嵌套 animateContentSize，避免与外层 SizeTransform 抢占同一帧布局测量。
        AnimatedContent(
            targetState = view.pick.isActive,
            transitionSpec = {
                fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)) togetherWith
                    fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate))
            },
            modifier = Modifier.fillMaxWidth(),
            label = "pickResults"
        ) { active ->
            if (!active) {
                Text(
                    text = appStrings.quickSelectHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (view.candidatesLoading) {
                        Text(
                            text = appStrings.filtering,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = appStrings.queryingRolls,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = candidateHeadline(view.candidateTotal, view.candidates.size),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        if (view.candidateTotal == 0) {
                            Text(
                                text = "请调整或清除筛选条件后重试",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            AnimatedContent(
                                targetState = view.candidates,
                                contentKey = { rolls ->
                                    if (rolls.isEmpty()) 0 else 31 * rolls.size + rolls.first().item.id.hashCode() + rolls.last().item.id.hashCode()
                                },
                                transitionSpec = {
                                    fadeIn(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedDecelerate)) togetherWith
                                        fadeOut(tween(90, easing = MotionCurves.EmphasizedAccelerate))
                                },
                                label = "candidates"
                            ) { rolls ->
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rolls.forEach { roll ->
                                        CandidateRollRow(roll = roll, onClick = { onSelectCandidate(roll) })
                                    }
                                }
                            }
                            if (view.candidateTotal > view.candidates.size) {
                                Spacer(Modifier.height(2.dp))
                                TextButton(
                                    onClick = onLoadMoreCandidates,
                                    enabled = !view.loadingMoreCandidates,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (view.loadingMoreCandidates) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = LocalContentColor.current
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = if (view.loadingMoreCandidates) {
                                            "正在加载更多候选…"
                                        } else {
                                            loadMoreCandidatesLabel(view.candidates.size, view.candidateTotal)
                                        },
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickOptionGroup(
    title: String,
    options: List<QuickOption>,
    selected: String?,
    showDots: Boolean,
    onToggle: (String) -> Unit
) {
    if (options.isEmpty()) return
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selected == option.label,
                onClick = { onToggle(option.label) },
                label = { Text("${option.label} ${option.count}") },
                leadingIcon = if (showDots) {
                    { ColorDots(hexes = option.hexes, size = 14.dp) }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun CandidateRollRow(
    roll: ConsumableRoll,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val percent = Formatters.remainingPercent(roll.remainingGrams, roll.item.unitWeightGrams)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpoolGauge(
                hexes = roll.colorSpec.hexes,
                percent = percent,
                size = 40.dp,
                paintSeed = roll.item.id.hashCode()
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${roll.shortNumber} · ${roll.item.colorName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${roll.item.brandName} · ${roll.item.typeLabel} · " +
                        (roll.spoolNumber ?: "无料盘"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${roll.remainingGrams} g",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/* ────────────────────────── 添加消耗 · 第二步：登记数量 ────────────────────────── */

@Composable
private fun AddAmountContent(
    view: AmountStepView,
    selected: ConsumableRoll,
    onDismiss: () -> Unit,
    onChangeMaterial: () -> Unit,
    onInputChange: (String) -> Unit,
    onQuickAmount: (Int) -> Unit,
    onConfirmAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorSpec = selected.colorSpec
    val percent = Formatters.remainingPercent(selected.remainingGrams, selected.item.unitWeightGrams)
    val after = view.remainingAfter ?: selected.remainingGrams
    val afterPercent = Formatters.remainingPercent(after, selected.item.unitWeightGrams)
    // 零分配料盘百分比动画：延迟到 draw 阶段读取，避免每帧重建 drawWithCache 路径缓存。
    val animatedPercentState = animateFloatAsState(
        targetValue = afterPercent.toFloat(),
        animationSpec = tween(durationMillis = MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate),
        label = "consumeAfterPercent"
    )
    var amountField by rememberSaveable(selected.item.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(view.addInput, TextRange(view.addInput.length)))
    }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "添加消耗",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${selected.shortNumber} · ${selected.item.brandName} · " +
                        selected.item.typeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onChangeMaterial, enabled = !view.addSaving) {
                Text(appStrings.changeMaterial)
            }
            IconButton(onClick = onDismiss, enabled = !view.addSaving) {
                Icon(Icons.Outlined.Close, contentDescription = appStrings.close)
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpoolGauge(
                hexes = colorSpec.hexes,
                percentProvider = { animatedPercentState.value.toInt() },
                size = 58.dp,
                paintSeed = selected.item.id.hashCode()
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appStrings.remainingGramsTitle(selected.remainingGrams),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${selected.item.colorName} · $percent%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = appStrings.afterConsume,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 消耗后余量数字上下滚动切换
                AnimatedContent(
                    targetState = after,
                    transitionSpec = {
                        val slideIn = tween<IntOffset>(durationMillis = MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)
                        val slideOut = tween<IntOffset>(durationMillis = MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate)
                        val fadeInSpec = tween<Float>(durationMillis = MotionDurations.Micro, easing = MotionCurves.EmphasizedDecelerate)
                        val fadeOutSpec = tween<Float>(durationMillis = 90, easing = MotionCurves.EmphasizedAccelerate)
                        (slideInVertically(animationSpec = slideIn) { height -> height / 2 } + fadeIn(fadeInSpec)) togetherWith
                            (slideOutVertically(animationSpec = slideOut) { height -> -height / 2 } + fadeOut(fadeOutSpec))
                    },
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier.clipToBounds(),
                    label = "consumeAfterPreview"
                ) { value ->
                    Text(
                        text = "$value g",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CONSUME_PRESETS.forEach { amount ->
                AmountChip(
                    label = "$amount g",
                    selected = view.consumeGrams == amount,
                    enabled = !view.addSaving && amount < selected.remainingGrams,
                    onClick = {
                        val text = amount.toString()
                        amountField = TextFieldValue(text, TextRange(text.length))
                        onQuickAmount(amount)
                    }
                )
            }
            AmountChip(
                label = appStrings.usedUpPreset,
                selected = view.consumeGrams == selected.remainingGrams,
                enabled = !view.addSaving,
                onClick = {
                    val text = selected.remainingGrams.toString()
                    amountField = TextFieldValue(text, TextRange(text.length))
                    onQuickAmount(selected.remainingGrams)
                }
            )
        }

        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = amountField,
            onValueChange = { raw ->
                val sanitized = sanitizeConsumeField(raw)
                amountField = sanitized
                onInputChange(sanitized.text)
            },
            label = { Text(appStrings.consumeInputLabel) },
            suffix = { Text("g") },
            singleLine = true,
            enabled = !view.addSaving,
            isError = view.inputError != null,
            supportingText = view.inputError?.let { error -> { Text(error) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onConfirmAdd,
            enabled = view.canConfirm,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (view.addSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                when {
                    view.addSaving -> appStrings.savingConsume
                    else -> appStrings.confirmConsume(view.consumeGrams)
                },
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/* ────────────────────────── 调整消耗数量抽屉（保持原逻辑） ────────────────────────── */

@Composable
private fun AdjustConsumeSheet(
    adjust: AdjustConsumeUiState,
    onDismiss: () -> Unit,
    onInputChange: (String) -> Unit,
    onQuickAmount: (Int) -> Unit,
    onConfirm: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var amountField by rememberSaveable(adjust.logId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(adjust.input, TextRange(adjust.input.length)))
    }
    val helperText: String? = adjust.inputError
        ?: if (adjust.unchanged && adjust.newGrams != null) "数量未变化" else null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.32f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "调整消耗数量",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${adjust.shortNumber ?: "耗材"} · ${adjust.brandName} · ${adjust.typeName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭调整消耗数量")
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDots(hexes = adjust.hexes.ifEmpty { FALLBACK_DOT }, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = adjust.colorName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "已登记 ${adjust.oldGrams} g · 当前剩余 ${adjust.currentRemaining} g",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "调整后剩余",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = adjust.remainingAfter?.let { "$it g" } ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "可调整范围 ${adjust.minGrams}–${adjust.maxGrams} g",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CONSUME_PRESETS.forEach { amount ->
                    AmountChip(
                        label = "$amount g",
                        selected = adjust.newGrams == amount,
                        enabled = amount in adjust.minGrams..adjust.maxGrams,
                        onClick = {
                            val text = amount.toString()
                            amountField = TextFieldValue(text, TextRange(text.length))
                            onQuickAmount(amount)
                        }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = amountField,
                onValueChange = { raw ->
                    val sanitized = sanitizeConsumeField(raw)
                    amountField = sanitized
                    onInputChange(sanitized.text)
                },
                label = { Text("调整后本次消耗") },
                suffix = { Text("g") },
                singleLine = true,
                isError = adjust.inputError != null,
                supportingText = helperText?.let { text -> { Text(text) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onConfirm,
                enabled = adjust.canConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (adjust.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    when {
                        adjust.saving -> "保存中…"
                        adjust.newGrams != null -> "确认调整为 ${adjust.newGrams} g"
                        else -> "确认调整"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "调整会同步更新该卷剩余量与数据统计",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        }
    }
}

/* ────────────────────────── 快捷克数胶囊（颜色过渡） ────────────────────────── */

@Composable
private fun AmountChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    val scheme = MaterialTheme.colorScheme
    val background by animateColorAsState(
        targetValue = if (selected) scheme.secondaryContainer else scheme.surfaceContainer,
        animationSpec = tween(MotionDurations.Micro, easing = MotionCurves.Standard),
        label = "amountChipBackground"
    )
    val content by animateColorAsState(
        targetValue = when {
            !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.38f)
            selected -> scheme.primary
            else -> scheme.onSurfaceVariant
        },
        animationSpec = tween(MotionDurations.Micro, easing = MotionCurves.Standard),
        label = "amountChipContent"
    )
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.tnum(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content,
            maxLines = 1
        )
    }
}

@Composable
private fun LoadingConsumeState(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmptyConsumeState(
    title: String,
    description: String
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 40.dp, bottom = 28.dp),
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
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}
