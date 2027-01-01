@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.materialmate.app.ui.scale

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.scale.DiscoveredScale
import com.materialmate.app.data.scale.ScaleConnectionState
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ScaleSyncMode
import com.materialmate.app.domain.ScaleWeightMath
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.consume.ConsumableRoll
import com.materialmate.app.ui.consume.ConsumeSpoolBindingDialog
import com.materialmate.app.ui.consume.QuickOption
import com.materialmate.app.ui.inventory.typeLabel
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val FALLBACK_DOT = listOf("#8B93A3")

@Composable
fun ScaleSyncScreen(
    container: AppContainer,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val viewModel: ScaleSyncViewModel = viewModel(factory = ScaleSyncViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bindingPrompt by viewModel.bindingPrompt.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showGuide by remember { mutableStateOf(false) }

    BackHandler { onClose() }

    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allGranted = grants.values.all { it }
        if (allGranted) {
            viewModel.startScan()
        }
    }

    fun requestScanWithPermission() {
        val granted = requiredPermissions.all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            viewModel.startScan()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .filterNotNull()
            .collect { message ->
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(message)
            }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.live.statusError }
            .filterNotNull()
            .collect { error ->
                viewModel.clearScaleError()
                snackbarHostState.showSnackbar(error)
            }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.undoResult }
            .filterNotNull()
            .collect {
                val receipt = viewModel.takeUndoResult() ?: return@collect
                val outcome = snackbarHostState.showSnackbar(
                    message = "已称重同步消耗 ${receipt.grams} g · 剩余 ${receipt.remainingAfter} g",
                    actionLabel = s.undo,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long
                )
                if (outcome == SnackbarResult.ActionPerformed) {
                    viewModel.undoConsume(receipt)
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = s.back,
                        tint = scheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.scaleTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onBackground,
                        maxLines = 1
                    )
                    Text(
                        text = when (state.live.connection) {
                            ScaleConnectionState.DISCONNECTED -> s.scaleSubtitleDisconnected
                            ScaleConnectionState.SCANNING -> s.scaleSubtitleScanning
                            ScaleConnectionState.CONNECTING -> s.scaleSubtitleConnecting
                            ScaleConnectionState.CONNECTED -> state.live.deviceName ?: s.scaleSubtitleConnected
                            ScaleConnectionState.DEMO -> s.scaleSubtitleDemo
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.live.isConnectedOrDemo) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showGuide = true }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                        contentDescription = s.scaleGuideTitle,
                        tint = scheme.onSurfaceVariant
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero live gauge
                item(key = "hero-gauge") {
                    ScaleGaugeHeroCard(
                        state = state,
                        onTare = viewModel::sendTare,
                        onCalibrate = viewModel::openCalibrate,
                        onDisconnect = {
                            if (state.live.connection == ScaleConnectionState.DEMO) {
                                viewModel.stopDemoMode()
                            } else {
                                viewModel.disconnect()
                            }
                        }
                    )
                }

                // Connection / Demo panel
                if (!state.live.isConnectedOrDemo) {
                    item(key = "connect-panel") {
                        ScaleConnectionCard(
                            state = state,
                            onScan = { requestScanWithPermission() },
                            onStopScan = viewModel::stopScan,
                            onConnect = viewModel::connect,
                            onReconnectLast = viewModel::reconnectLast,
                            onToggleAll = viewModel::toggleIncludeAllDevices,
                            onStartDemo = viewModel::startDemoMode
                        )
                    }
                } else if (state.live.connection == ScaleConnectionState.DEMO) {
                    item(key = "demo-panel") {
                        ScaleDemoControlCard(
                            grossGrams = state.live.grossGrams ?: 0,
                            tareGrams = state.tareGrams,
                            selectedRollRemaining = state.selectedRoll?.remainingGrams,
                            onWeightChange = viewModel::setDemoGrossGrams,
                            onExitDemo = viewModel::stopDemoMode
                        )
                    }
                }

                // Selected roll & tare card
                item(key = "roll-card") {
                    ScaleRollCard(
                        roll = state.selectedRoll,
                        spoolNumber = state.selectedSpool?.number,
                        spoolTypeName = state.selectedSpool?.typeName,
                        initialGrossGrams = state.initialGrossGrams,
                        lockedTareGrams = if (state.hasDedicatedRollTare) state.tareGrams else null,
                        onOpenPicker = viewModel::openPicker
                    )
                }

                item(key = "tare-card") {
                    ScaleTareCard(
                        tareInput = state.tareInput,
                        tareGrams = state.tareGrams,
                        hasLiveReading = state.live.grossGrams != null,
                        hasDedicatedRollTare = state.hasDedicatedRollTare,
                        hasSpoolType = state.selectedSpool != null,
                        onTareInputChange = viewModel::onTareInputChange,
                        onSelectPreset = viewModel::selectTarePreset,
                        onUseCurrent = viewModel::applyCurrentWeightAsTare
                    )
                }

                // Diff preview
                if (state.selectedRoll != null && state.diff != null) {
                    item(key = "diff-card") {
                        ScaleDiffPreviewCard(state = state)
                    }
                }

                // Session logs
                if (state.sessionLogs.isNotEmpty()) {
                    item(key = "session-logs") {
                        ScaleSessionLogsCard(logs = state.sessionLogs)
                    }
                }
            }

            // Bottom sync action bar
            Surface(
                color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    val diff = state.diff
                    val ctaLabel = when {
                        !state.live.isConnectedOrDemo -> s.scaleSyncNeedDevice
                        state.selectedRoll == null -> s.scaleSyncNeedRoll
                        diff == null -> s.scaleSyncNeedDevice
                        diff.mode == ScaleSyncMode.NO_CHANGE -> s.scaleModeNoChange
                        diff.mode == ScaleSyncMode.MARK_EMPTY -> s.scaleSyncEmptyCta(diff.consumedGrams)
                        diff.mode == ScaleSyncMode.CONSUME -> s.scaleSyncConsumeCta(diff.consumedGrams)
                        diff.mode == ScaleSyncMode.CALIBRATE_UP -> s.scaleSyncCalibrateCta(diff.netGrams)
                        else -> s.scaleModeNoChange
                    }
                    Button(
                        onClick = viewModel::confirmSync,
                        enabled = state.canSync,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (diff?.mode == ScaleSyncMode.CALIBRATE_UP) scheme.tertiary else scheme.primary,
                            contentColor = if (diff?.mode == ScaleSyncMode.CALIBRATE_UP) scheme.onTertiary else scheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (state.saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = scheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = ctaLabel,
                            style = MaterialTheme.typography.titleSmall.tnum(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 78.dp, start = 16.dp, end = 16.dp)
        )
    }

    if (state.pickerOpen) {
        ScaleRollPickerSheet(
            state = state,
            onDismiss = viewModel::closePicker,
            onToggleColor = viewModel::toggleColor,
            onToggleBrand = viewModel::toggleBrand,
            onToggleType = viewModel::toggleType,
            onClearPick = viewModel::clearPick,
            onLoadMore = viewModel::loadMoreCandidates,
            onSelect = viewModel::selectRoll
        )
    }

    if (state.calibrateOpen) {
        ScaleCalibrateDialog(
            onDismiss = viewModel::closeCalibrate,
            onTare = viewModel::sendTare,
            onSaveCalibrate = viewModel::sendCalibrate,
            onResetCal = viewModel::resetCalibration
        )
    }

    if (showGuide) {
        AlertDialog(
            onDismissRequest = { showGuide = false },
            title = { Text(s.scaleGuideTitle) },
            text = {
                Text(
                    text = s.scaleGuideBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = { showGuide = false }) {
                    Text(s.ok)
                }
            }
        )
    }

    bindingPrompt?.let { prompt ->
        ConsumeSpoolBindingDialog(
            prompt = prompt,
            types = state.picker.spoolTypes,
            available = state.picker.availableSpools,
            availableTotal = state.picker.availableSpoolTotal,
            loadingMore = false,
            onLoadMore = viewModel::loadMoreAvailableSpools,
            onDismiss = viewModel::dismissBindingPrompt,
            onConfirm = viewModel::confirmBindingPrompt
        )
    }
}

/* ────────────────────────── Live Weight Gauge Hero ────────────────────────── */

@Composable
private fun ScaleGaugeHeroCard(
    state: ScaleSyncUiState,
    onTare: () -> Unit,
    onCalibrate: () -> Unit,
    onDisconnect: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val gross = state.live.grossGrams
    val net = state.netGramsPreview
    val sweepFraction by animateFloatAsState(
        targetValue = ((gross ?: 0).coerceIn(0, 3000) / 3000f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 240f),
        label = "scaleArcSweep"
    )
    val statusColor by animateColorAsState(
        targetValue = when {
            !state.live.isConnectedOrDemo -> scheme.onSurfaceVariant
            state.live.stable -> scheme.primary
            else -> scheme.tertiary
        },
        animationSpec = tween(220),
        label = "scaleStatusColor"
    )

    WorkshopCard(cornerRadius = 26.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(210.dp)
                    .drawWithCache {
                        val strokeW = 14.dp.toPx()
                        val pad = strokeW / 2f + 4.dp.toPx()
                        val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                        val arcTopLeft = Offset(pad, pad)
                        val trackStroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                        val activeStroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                        val trackColor = scheme.outlineVariant.copy(alpha = 0.55f)
                        onDrawBehind {
                            drawArc(
                                color = trackColor,
                                startAngle = 140f,
                                sweepAngle = 260f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = trackStroke
                            )
                            drawArc(
                                color = statusColor,
                                startAngle = 140f,
                                sweepAngle = 260f * sweepFraction,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = activeStroke
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = when {
                                !state.live.isConnectedOrDemo -> s.scaleStatusOffline
                                state.live.stable -> s.scaleStatusStable
                                else -> s.scaleStatusSettling
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = gross?.toString() ?: "—",
                            style = MaterialTheme.typography.displayMedium.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "g",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Text(
                        text = "${s.scaleGrossLabel} · ${s.scaleNetLabel} ${net?.let { "$it g" } ?: "—"}",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            if (state.live.isConnectedOrDemo) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onTare,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.Scale, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.scaleBtnTare, maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onCalibrate,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.scaleBtnCalibrate, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = if (state.live.connection == ScaleConnectionState.DEMO) s.scaleBtnExitDemo else s.scaleBtnDisconnect,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/* ────────────────────────── Connection & Scan Card ────────────────────────── */

@Composable
private fun ScaleConnectionCard(
    state: ScaleSyncUiState,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String, String) -> Unit,
    onReconnectLast: () -> Unit,
    onToggleAll: () -> Unit,
    onStartDemo: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val isScanning = state.live.connection == ScaleConnectionState.SCANNING

    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = if (isScanning) onStopScan else onScan,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = scheme.onPrimary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(s.scaleBtnStopScan)
                    } else {
                        Icon(Icons.AutoMirrored.Outlined.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.scaleBtnScan)
                    }
                }
                if (state.prefs.lastDeviceAddress != null && !isScanning) {
                    FilledTonalButton(
                        onClick = onReconnectLast,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(s.scaleBtnReconnect, maxLines = 1)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleAll)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = state.includeAllDevices,
                    onCheckedChange = { onToggleAll() }
                )
                Text(
                    text = s.scaleShowAllBle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            if (state.live.discoveredDevices.isNotEmpty()) {
                Text(
                    text = s.scaleDevicesHeader,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary
                )
                state.live.discoveredDevices.forEach { device ->
                    DiscoveredDeviceRow(device = device, onClick = { onConnect(device.address, device.name) })
                }
            } else {
                Text(
                    text = s.scaleNoDevicesYet,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.7f))

            OutlinedButton(
                onClick = onStartDemo,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.PlayCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.scaleBtnDemo, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DiscoveredDeviceRow(
    device: DiscoveredScale,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (device.isMaterialMateScale) scheme.primaryContainer.copy(alpha = 0.6f) else scheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (device.isMaterialMateScale) scheme.primary.copy(alpha = 0.35f) else scheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (device.isMaterialMateScale) Icons.Outlined.BluetoothConnected else Icons.Outlined.Bluetooth,
                contentDescription = null,
                tint = if (device.isMaterialMateScale) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${device.address} · ${device.rssi} dBm",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = scheme.onSurfaceVariant
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant)
        }
    }
}

/* ────────────────────────── Demo Simulator Controls ────────────────────────── */

@Composable
private fun ScaleDemoControlCard(
    grossGrams: Int,
    tareGrams: Int,
    selectedRollRemaining: Int?,
    onWeightChange: (Int) -> Unit,
    onExitDemo: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    var sliderValue by remember(grossGrams) { mutableFloatStateOf(grossGrams.toFloat().coerceIn(0f, 2500f)) }

    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s.scaleDemoPanelTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onExitDemo) {
                    Text(s.scaleBtnExitDemo)
                }
            }
            Text(
                text = s.scaleDemoPanelHint,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onWeightChange(sliderValue.roundToInt()) },
                valueRange = 0f..2500f
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    tareGrams to "空盘 ($tareGrams g)",
                    550 to "550 g",
                    940 to "940 g",
                    1250 to "1250 g"
                ).forEach { (g, label) ->
                    FilterChip(
                        selected = grossGrams == g,
                        onClick = {
                            sliderValue = g.toFloat()
                            onWeightChange(g)
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall.tnum()) }
                    )
                }
                if (selectedRollRemaining != null) {
                    val simMinus120 = (selectedRollRemaining - 120).coerceAtLeast(0) + tareGrams
                    FilterChip(
                        selected = grossGrams == simMinus120,
                        onClick = {
                            sliderValue = simMinus120.toFloat()
                            onWeightChange(simMinus120)
                        },
                        label = { Text("耗120g ($simMinus120 g)", style = MaterialTheme.typography.labelSmall.tnum()) }
                    )
                }
            }
        }
    }
}

/* ────────────────────────── Roll & Tare Cards ────────────────────────── */

@Composable
private fun ScaleRollCard(
    roll: ConsumableRoll?,
    spoolNumber: String?,
    spoolTypeName: String?,
    initialGrossGrams: Int?,
    lockedTareGrams: Int?,
    onOpenPicker: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 22.dp, onClick = onOpenPicker) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (roll == null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = scheme.primary)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.scalePickRollTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = s.scalePickRollHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant)
            } else {
                val pct = if (roll.item.unitWeightGrams > 0) {
                    (roll.remainingGrams * 100 / roll.item.unitWeightGrams).coerceIn(0, 100)
                } else 0
                SpoolGauge(
                    hexes = roll.colorSpec.hexes.ifEmpty { FALLBACK_DOT },
                    percent = pct,
                    size = 46.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${roll.item.brandName} · ${roll.item.typeLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            roll.shortNumber,
                            roll.item.colorName,
                            spoolNumber?.let { "$it${spoolTypeName?.let { t -> " ($t)" }.orEmpty()}" }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${s.scaleBookLabel}：${roll.remainingGrams} g / ${roll.item.unitWeightGrams} g",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary
                    )
                    if (initialGrossGrams != null && lockedTareGrams != null) {
                        Text(
                            text = s.scaleInboundGrossBadge(initialGrossGrams, lockedTareGrams),
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(onClick = onOpenPicker) {
                    Text(s.scaleChangeRoll)
                }
            }
        }
    }
}

@Composable
private fun ScaleTareCard(
    tareInput: String,
    tareGrams: Int,
    hasLiveReading: Boolean,
    hasDedicatedRollTare: Boolean,
    hasSpoolType: Boolean,
    onTareInputChange: (String) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onUseCurrent: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s.scaleTareCardTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (hasDedicatedRollTare || hasSpoolType) {
                    Text(
                        text = if (hasDedicatedRollTare) s.scaleRememberedFromInbound else s.scaleRememberedForSpool,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScaleWeightMath.DEFAULT_TARE_PRESETS.forEach { preset ->
                    val label = when (preset) {
                        0 -> s.scaleTarePresetZero
                        140 -> "140 g"
                        180 -> "180 g"
                        200 -> "200 g"
                        250 -> "250 g"
                        else -> "$preset g"
                    }
                    FilterChip(
                        selected = tareGrams == preset,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall.tnum()) }
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = tareInput,
                    onValueChange = onTareInputChange,
                    label = { Text(s.scaleTareInputLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = onUseCurrent,
                    enabled = hasLiveReading,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(s.scaleTareUseCurrent, maxLines = 1)
                }
            }
        }
    }
}

/* ────────────────────────── Diff Preview & History ────────────────────────── */

@Composable
private fun ScaleDiffPreviewCard(state: ScaleSyncUiState) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val diff = state.diff ?: return
    val deltaColor = when (diff.mode) {
        ScaleSyncMode.CONSUME, ScaleSyncMode.MARK_EMPTY -> scheme.primary
        ScaleSyncMode.CALIBRATE_UP -> scheme.tertiary
        ScaleSyncMode.NO_CHANGE -> scheme.onSurfaceVariant
    }
    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.initialGrossGrams?.let { initialGross ->
                Text(
                    text = s.scaleGrossDiffLine(diff.grossGrams, initialGross),
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(s.scaleBookLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(
                        "${diff.currentRemainingGrams} g",
                        style = MaterialTheme.typography.titleLarge.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = deltaColor)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = deltaColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = when {
                                diff.deltaFromBookGrams < 0 -> "${diff.deltaFromBookGrams} g"
                                diff.deltaFromBookGrams > 0 -> "+${diff.deltaFromBookGrams} g"
                                else -> "0 g"
                            },
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = deltaColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = deltaColor)
                Column(horizontalAlignment = Alignment.End) {
                    Text(s.scaleMeasuredNetLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(
                        "${diff.netGrams} g",
                        style = MaterialTheme.typography.titleLarge.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = deltaColor
                    )
                }
            }
            if (diff.clampedToUnitWeight) {
                Text(
                    text = s.scaleClampedWarning,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.error
                )
            }
        }
    }
}

@Composable
private fun ScaleSessionLogsCard(logs: List<ScaleSessionLog>) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = s.scaleSessionHistoryTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
            }
            logs.forEachIndexed { idx, entry ->
                if (idx > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.materialTitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${entry.ticketShort} · 余 ${entry.netAfterGrams} g",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (entry.deltaGrams <= 0) "${entry.deltaGrams} g" else "+${entry.deltaGrams} g",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = if (entry.deltaGrams <= 0) scheme.primary else scheme.tertiary
                    )
                }
            }
        }
    }
}

/* ────────────────────────── Roll Picker Bottom Sheet ────────────────────────── */

@Composable
private fun ScaleRollPickerSheet(
    state: ScaleSyncUiState,
    onDismiss: () -> Unit,
    onToggleColor: (String) -> Unit,
    onToggleBrand: (String) -> Unit,
    onToggleType: (String) -> Unit,
    onClearPick: () -> Unit,
    onLoadMore: () -> Unit,
    onSelect: (ConsumableRoll) -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s.scalePickRollTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (state.pick.isActive) {
                    TextButton(onClick = onClearPick) { Text(s.clearPick) }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = s.close)
                }
            }
            if (state.picker.colorOptions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.picker.colorOptions.take(10).forEach { opt ->
                        PickerChip(
                            option = opt,
                            selected = state.pick.color == opt.label,
                            showDot = true,
                            onClick = { onToggleColor(opt.label) }
                        )
                    }
                }
            }
            if (state.picker.brandOptions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.picker.brandOptions.take(8).forEach { opt ->
                        PickerChip(
                            option = opt,
                            selected = state.pick.brand == opt.label,
                            showDot = false,
                            onClick = { onToggleBrand(opt.label) }
                        )
                    }
                }
            }
            if (state.picker.typeOptions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.picker.typeOptions.take(8).forEach { opt ->
                        PickerChip(
                            option = opt,
                            selected = state.pick.typeName == opt.label,
                            showDot = false,
                            onClick = { onToggleType(opt.label) }
                        )
                    }
                }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            if (!state.pick.isActive) {
                Text(
                    text = if (state.picker.availableRollCount > 0) s.quickSelectHint else s.noConsumableRollsTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else if (state.picker.candidates.isEmpty()) {
                Text(
                    text = s.noMatchingRolls,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                LazyColumn(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.picker.candidates, key = { it.item.id }) { roll ->
                    Surface(
                        onClick = { onSelect(roll) },
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surface,
                        border = BorderStroke(1.dp, scheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ColorDots(hexes = roll.colorSpec.hexes.ifEmpty { FALLBACK_DOT }, size = 20.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${roll.item.brandName} · ${roll.item.typeLabel} · ${roll.item.colorName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(roll.shortNumber, roll.spoolNumber).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall.tnum(),
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "${roll.remainingGrams} g",
                                style = MaterialTheme.typography.labelLarge.tnum(),
                                fontWeight = FontWeight.Bold,
                                color = scheme.primary
                            )
                        }
                    }
                }
                if (state.picker.candidates.size < state.picker.candidateTotal) {
                    item(key = "load-more") {
                        TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                            Text(s.loadMoreRolls(state.picker.candidates.size, state.picker.candidateTotal))
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PickerChip(
    option: QuickOption,
    selected: Boolean,
    showDot: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = if (showDot && option.hexes.isNotEmpty()) {
            { ColorDots(hexes = option.hexes, size = 14.dp) }
        } else null,
        label = {
            Text(
                "${option.label} (${option.count})",
                style = MaterialTheme.typography.labelSmall.tnum()
            )
        }
    )
}

/* ────────────────────────── Calibration Dialog ────────────────────────── */

@Composable
private fun ScaleCalibrateDialog(
    onDismiss: () -> Unit,
    onTare: () -> Unit,
    onSaveCalibrate: (Int) -> Unit,
    onResetCal: () -> Unit
) {
    val s = appStrings
    var weightInput by remember { mutableStateOf("500") }
    val parsedWeight = weightInput.toIntOrNull()?.takeIf { it in 1..5000 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.scaleCalibrateTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(s.scaleCalibrateStep1, style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onClick = onTare, modifier = Modifier.fillMaxWidth()) {
                    Text(s.scaleBtnTare)
                }
                HorizontalDivider()
                Text(s.scaleCalibrateStep2, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = weightInput,
                    onValueChange = { weightInput = it.filter(Char::isDigit).take(4) },
                    label = { Text(s.scaleCalibrateWeightLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = onResetCal) {
                    Text(s.scaleCalibrateReset)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
        confirmButton = {
            Button(
                onClick = { parsedWeight?.let(onSaveCalibrate) },
                enabled = parsedWeight != null
            ) {
                Text(s.scaleCalibrateSave)
            }
        }
    )
}

/* ────────────────────────── Shared Entry Cards ────────────────────────── */

/**
 * Compact entry card placed in `ConsumeScreen` directly under the Today Bento Hero.
 * Preserves 100% of manual consumption workflows while offering one-tap BLE weighing.
 */
@Composable
fun ScaleSyncEntryCard(
    connection: ScaleConnectionState,
    grossGrams: Int?,
    stable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val isLive = connection == ScaleConnectionState.CONNECTED || connection == ScaleConnectionState.DEMO
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (isLive) scheme.primaryContainer.copy(alpha = 0.55f) else scheme.surface,
        border = BorderStroke(
            1.dp,
            if (isLive) scheme.primary.copy(alpha = 0.35f) else scheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isLive) scheme.primary else scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Scale,
                    contentDescription = null,
                    tint = if (isLive) scheme.onPrimary else scheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.scaleEntryTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                Text(
                    text = when {
                        connection == ScaleConnectionState.CONNECTED && grossGrams != null ->
                            "${grossGrams} g · ${if (stable) s.scaleStatusStable else s.scaleStatusSettling}"
                        connection == ScaleConnectionState.DEMO ->
                            s.scaleEntryDemo + (grossGrams?.let { " · $it g" }.orEmpty())
                        else -> s.scaleEntryDisconnected
                    },
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = if (isLive) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isLive) scheme.primary else scheme.surfaceContainerHigh
            ) {
                Text(
                    text = s.scaleEntryOpen,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isLive) scheme.onPrimary else scheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/**
 * Settings card mirroring `AiSettingsCard`, providing quick access to pairing & calibration.
 */
@Composable
fun ScaleSettingsCard(
    lastDeviceName: String?,
    connection: ScaleConnectionState,
    onOpenScale: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 20.dp, onClick = onOpenScale) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Scale,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.scaleSettingsTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Text(
                    text = when {
                        connection == ScaleConnectionState.CONNECTED -> s.scaleSubtitleConnected
                        connection == ScaleConnectionState.DEMO -> s.scaleSubtitleDemo
                        !lastDeviceName.isNullOrBlank() -> s.scaleSettingsLastPrefix + lastDeviceName
                        else -> s.scaleSettingsDesc
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant
            )
        }
    }
}
