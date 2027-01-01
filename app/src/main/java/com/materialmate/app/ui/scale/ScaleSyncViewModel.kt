@file:OptIn(ExperimentalCoroutinesApi::class)

package com.materialmate.app.ui.scale

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.ConsumeFilter
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.ConsumeQuickOption
import com.materialmate.app.data.repository.ConsumeRollRow
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRequiredException
import com.materialmate.app.data.scale.ScaleClient
import com.materialmate.app.data.scale.ScaleLiveState
import com.materialmate.app.data.scale.ScalePreferences
import com.materialmate.app.data.scale.ScalePreferencesRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.ScaleSyncMode
import com.materialmate.app.domain.ScaleWeighDiff
import com.materialmate.app.domain.ScaleWeightMath
import com.materialmate.app.ui.consume.AVAILABLE_SPOOL_PAGE_SIZE
import com.materialmate.app.ui.consume.CANDIDATE_PAGE_SIZE
import com.materialmate.app.ui.consume.ConsumableRoll
import com.materialmate.app.ui.consume.ConsumeResult
import com.materialmate.app.ui.consume.QuickOption
import com.materialmate.app.ui.consume.QuickPick
import com.materialmate.app.ui.inventory.SpoolBindingPrompt
import com.materialmate.app.ui.inventory.typeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScaleSessionLog(
    val id: Long,
    val ticketShort: String,
    val materialTitle: String,
    val mode: ScaleSyncMode,
    val deltaGrams: Int,
    val netAfterGrams: Int,
    val timestampMs: Long
)

data class ScalePickerSnapshot(
    val colorOptions: List<QuickOption> = emptyList(),
    val brandOptions: List<QuickOption> = emptyList(),
    val typeOptions: List<QuickOption> = emptyList(),
    val candidates: List<ConsumableRoll> = emptyList(),
    val candidateTotal: Int = 0,
    val availableRollCount: Int = 0,
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val availableSpools: List<SpoolRecord> = emptyList(),
    val availableSpoolTotal: Int = 0,
    val loaded: Boolean = false
)

data class ScaleSyncUiState(
    val live: ScaleLiveState = ScaleLiveState(),
    val prefs: ScalePreferences = ScalePreferences(),
    val selectedRoll: ConsumableRoll? = null,
    val selectedSpool: SpoolRecord? = null,
    val tareInput: String = ScaleWeightMath.DEFAULT_TARE_GRAMS.toString(),
    val pick: QuickPick = QuickPick(),
    val picker: ScalePickerSnapshot = ScalePickerSnapshot(),
    val pickerOpen: Boolean = false,
    val calibrateOpen: Boolean = false,
    val includeAllDevices: Boolean = false,
    val saving: Boolean = false,
    val sessionLogs: List<ScaleSessionLog> = emptyList(),
    val undoResult: ConsumeResult? = null,
    val message: String? = null
) {
    val tareGrams: Int
        get() = tareInput.toIntOrNull()?.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS) ?: prefs.defaultTareGrams

    val initialGrossGrams: Int?
        get() = prefs.initialGrossForRoll(selectedRoll?.item?.id)

    val hasDedicatedRollTare: Boolean
        get() = prefs.hasDedicatedRollTare(selectedRoll?.item?.id)

    val netGramsPreview: Int?
        get() = live.grossGrams?.let { (it - tareGrams).coerceAtLeast(0) }

    val diff: ScaleWeighDiff?
        get() {
            val roll = selectedRoll ?: return null
            val gross = live.grossGrams ?: return null
            return ScaleWeightMath.computeWeighDiff(
                grossGrams = gross,
                tareGrams = tareGrams,
                currentRemainingGrams = roll.remainingGrams,
                unitWeightGrams = roll.item.unitWeightGrams
            )
        }

    val canSync: Boolean
        get() {
            val currentDiff = diff ?: return false
            return live.isConnectedOrDemo && !saving && currentDiff.mode != ScaleSyncMode.NO_CHANGE
        }
}

private data class ScaleDraft(
    val selectedRollId: String? = null,
    val selectedRoll: ConsumableRoll? = null,
    val selectedSpool: SpoolRecord? = null,
    val tareInput: String = ScaleWeightMath.DEFAULT_TARE_GRAMS.toString(),
    val tareEditedManually: Boolean = false,
    val pick: QuickPick = QuickPick(),
    val pickerOpen: Boolean = false,
    val calibrateOpen: Boolean = false,
    val includeAllDevices: Boolean = false,
    val saving: Boolean = false,
    val sessionLogs: List<ScaleSessionLog> = emptyList(),
    val undoResult: ConsumeResult? = null,
    val message: String? = null
)

private data class ScalePickerKey(
    val pick: QuickPick,
    val pickerOpen: Boolean,
    val selectedRollId: String?,
    val candidateLimit: Int,
    val spoolLimit: Int
)

class ScaleSyncViewModel(
    private val scaleClient: ScaleClient,
    private val scalePreferences: ScalePreferencesRepository,
    private val inventoryRepository: InventoryRepository,
    private val consumeQueries: ConsumeQueryRepository
) : ViewModel() {

    private val draft = MutableStateFlow(ScaleDraft())
    private val candidateLimit = MutableStateFlow(CANDIDATE_PAGE_SIZE)
    private val spoolLimit = MutableStateFlow(AVAILABLE_SPOOL_PAGE_SIZE)
    private val localRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var lastSavedAddress: String? = null
    private var nextLogId = 1L

    private val _bindingPrompt = MutableStateFlow<SpoolBindingPrompt?>(null)
    val bindingPrompt = _bindingPrompt.asStateFlow()
    private var pendingDiff: Pair<ConsumableRoll, ScaleWeighDiff>? = null

    private val pickerKey: Flow<ScalePickerKey> = combine(draft, candidateLimit, spoolLimit) { d, cLim, sLim ->
        ScalePickerKey(
            pick = d.pick,
            pickerOpen = d.pickerOpen,
            selectedRollId = d.selectedRollId,
            candidateLimit = cLim,
            spoolLimit = sLim
        )
    }.distinctUntilChanged()

    private val refreshSignals: Flow<Unit> = merge(
        consumeQueries.observeChanges(),
        localRefresh
    ).onStart { emit(Unit) }

    private val safePrefs: Flow<ScalePreferences> = scalePreferences.preferences
        .catch { emit(ScalePreferences()) }

    private val pickerSnapshot: Flow<ScalePickerSnapshot> = combine(refreshSignals, pickerKey) { _, key -> key }
        .conflate()
        .mapLatest { key -> loadPickerSnapshot(key) }
        .catch { emit(ScalePickerSnapshot(loaded = true)) }
        .flowOn(Dispatchers.IO)

    val state: StateFlow<ScaleSyncUiState> = combine(
        scaleClient.state,
        safePrefs,
        draft,
        pickerSnapshot
    ) { live, prefs, d, picker ->
        if (live.connection == com.materialmate.app.data.scale.ScaleConnectionState.CONNECTED) {
            val addr = live.deviceAddress
            val name = live.deviceName
            if (!addr.isNullOrBlank() && !name.isNullOrBlank() && addr != lastSavedAddress) {
                lastSavedAddress = addr
                viewModelScope.launch {
                    try {
                        scalePreferences.saveLastDevice(addr, name)
                    } catch (_: Exception) {
                        // Non-fatal persistence miss
                    }
                }
            }
        }
        ScaleSyncUiState(
            live = live,
            prefs = prefs,
            selectedRoll = d.selectedRoll,
            selectedSpool = d.selectedSpool,
            tareInput = d.tareInput,
            pick = d.pick,
            picker = picker,
            pickerOpen = d.pickerOpen,
            calibrateOpen = d.calibrateOpen,
            includeAllDevices = d.includeAllDevices,
            saving = d.saving,
            sessionLogs = d.sessionLogs,
            undoResult = d.undoResult,
            message = d.message
        )
    }.catch { error ->
        emit(ScaleSyncUiState(message = error.message ?: "称重状态读取异常"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ScaleSyncUiState()
    )

    init {
        viewModelScope.launch {
            safePrefs.collect { prefs ->
                draft.update { current ->
                    if (current.tareEditedManually || current.selectedSpool != null) current
                    else current.copy(tareInput = prefs.defaultTareGrams.toString())
                }
            }
        }
    }

    // ---------- 连接与扫描 ----------

    fun toggleIncludeAllDevices() {
        draft.update { it.copy(includeAllDevices = !it.includeAllDevices) }
    }

    fun startScan() {
        scaleClient.startScan(includeAllDevices = draft.value.includeAllDevices)
    }

    fun stopScan() {
        scaleClient.stopScan()
    }

    fun connect(address: String, name: String) {
        scaleClient.connect(address, name)
    }

    fun reconnectLast() {
        val prefs = state.value.prefs
        val addr = prefs.lastDeviceAddress ?: return
        val name = prefs.lastDeviceName ?: "MM-Scale"
        scaleClient.connect(addr, name)
    }

    fun disconnect() {
        scaleClient.disconnect()
    }

    fun startDemoMode() {
        val initial = state.value.selectedRoll?.let { roll ->
            val targetNet = (roll.remainingGrams - 120).coerceAtLeast(0)
            targetNet + state.value.tareGrams
        } ?: 940
        scaleClient.startDemoMode(initial)
    }

    fun setDemoGrossGrams(grams: Int) {
        scaleClient.setDemoGrossGrams(grams)
    }

    fun stopDemoMode() {
        scaleClient.stopDemoMode()
    }

    fun clearScaleError() {
        scaleClient.clearError()
    }

    // ---------- 去皮与校准 ----------

    fun sendTare() {
        val ok = scaleClient.sendTare()
        postMessage(if (ok) "已发送去皮指令" else "请先连接蓝牙称")
    }

    fun openCalibrate() {
        draft.update { it.copy(calibrateOpen = true) }
    }

    fun closeCalibrate() {
        draft.update { it.copy(calibrateOpen = false) }
    }

    fun sendCalibrate(knownGrams: Int) {
        if (knownGrams !in 1..5000) {
            postMessage("校准砝码需在 1–5000 g 之间")
            return
        }
        val ok = scaleClient.sendCalibrate(knownGrams)
        if (ok) {
            draft.update { it.copy(calibrateOpen = false) }
            postMessage("已发送校准指令（${knownGrams} g）")
        } else {
            postMessage("校准失败：请确认蓝牙称已连接")
        }
    }

    fun resetCalibration() {
        val ok = scaleClient.sendResetCalibration()
        postMessage(if (ok) "已恢复默认校准系数并清零" else "发送重置指令失败")
    }

    // ---------- 料卷选择与皮重 ----------

    fun openPicker() {
        draft.update { it.copy(pickerOpen = true, pick = QuickPick()) }
        candidateLimit.value = CANDIDATE_PAGE_SIZE
    }

    fun closePicker() {
        draft.update { it.copy(pickerOpen = false) }
    }

    fun toggleColor(value: String) {
        draft.update { it.copy(pick = it.pick.copy(color = if (it.pick.color == value) null else value)) }
        candidateLimit.value = CANDIDATE_PAGE_SIZE
    }

    fun toggleBrand(value: String) {
        draft.update { it.copy(pick = it.pick.copy(brand = if (it.pick.brand == value) null else value)) }
        candidateLimit.value = CANDIDATE_PAGE_SIZE
    }

    fun toggleType(value: String) {
        draft.update { it.copy(pick = it.pick.copy(typeName = if (it.pick.typeName == value) null else value)) }
        candidateLimit.value = CANDIDATE_PAGE_SIZE
    }

    fun clearPick() {
        draft.update { it.copy(pick = QuickPick()) }
        candidateLimit.value = CANDIDATE_PAGE_SIZE
    }

    fun loadMoreCandidates() {
        candidateLimit.update { it + CANDIDATE_PAGE_SIZE }
    }

    fun loadMoreAvailableSpools() {
        spoolLimit.update { it + AVAILABLE_SPOOL_PAGE_SIZE }
    }

    fun selectRoll(roll: ConsumableRoll) {
        draft.update {
            it.copy(
                selectedRollId = roll.item.id,
                selectedRoll = roll,
                pickerOpen = false,
                tareEditedManually = false
            )
        }
        viewModelScope.launch {
            try {
                val spool = inventoryRepository.loadSpoolsForItems(listOf(roll.item.id)).firstOrNull()
                val remembered = state.value.prefs.tareForRoll(roll.item.id, spool?.spool?.typeId)
                draft.update { current ->
                    if (current.selectedRollId != roll.item.id) current
                    else current.copy(
                        selectedSpool = spool,
                        tareInput = if (current.tareEditedManually) current.tareInput else remembered.toString()
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep default tare if spool lookup fails
            }
        }
    }

    fun clearSelectedRoll() {
        draft.update {
            it.copy(
                selectedRollId = null,
                selectedRoll = null,
                selectedSpool = null,
                tareEditedManually = false
            )
        }
    }

    fun onTareInputChange(raw: String) {
        val digits = raw.filter(Char::isDigit).take(4)
        draft.update { it.copy(tareInput = digits, tareEditedManually = true) }
    }

    fun selectTarePreset(grams: Int) {
        val safe = grams.coerceIn(0, 2000)
        draft.update { it.copy(tareInput = safe.toString(), tareEditedManually = true) }
        persistCurrentTare(safe)
    }

    fun applyCurrentWeightAsTare() {
        val gross = state.value.live.grossGrams ?: return
        if (gross < 0) {
            postMessage("当前读数为负数，请先去皮")
            return
        }
        val safe = gross.coerceIn(0, 2000)
        draft.update { it.copy(tareInput = safe.toString(), tareEditedManually = true) }
        persistCurrentTare(safe)
        postMessage("已将当前读数 $safe g 设为料盘皮重")
    }

    private fun persistCurrentTare(grams: Int) {
        val rollId = draft.value.selectedRollId
        val typeId = draft.value.selectedSpool?.spool?.typeId
        viewModelScope.launch {
            try {
                if (!rollId.isNullOrBlank()) {
                    scalePreferences.setRollTare(rollId, grams)
                }
                if (typeId != null) {
                    scalePreferences.setSpoolTypeTare(typeId, grams)
                } else if (rollId.isNullOrBlank()) {
                    scalePreferences.setDefaultTare(grams)
                }
            } catch (_: Exception) {
                // Ignore non-fatal DataStore write errors
            }
        }
    }

    // ---------- 同步写入 ----------

    fun confirmSync() {
        val current = state.value
        val roll = current.selectedRoll ?: return
        val diff = current.diff ?: return
        if (!current.live.isConnectedOrDemo || current.saving) return
        if (diff.mode == ScaleSyncMode.NO_CHANGE) {
            postMessage("实测净重与账面一致，无需同步")
            return
        }
        persistCurrentTare(current.tareGrams)
        val kind = when (diff.mode) {
            ScaleSyncMode.CALIBRATE_UP -> ConsumptionKind.ADJUST
            ScaleSyncMode.CONSUME, ScaleSyncMode.MARK_EMPTY -> ConsumptionKind.CONSUME
            ScaleSyncMode.NO_CHANGE -> return
        }
        draft.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                try {
                    val logId = inventoryRepository.updateRoll(
                        id = roll.item.id,
                        remainingGrams = diff.netGrams,
                        note = roll.item.note,
                        logKind = kind,
                        expectedVersion = roll.item.version
                    )
                    finishSync(roll, diff, logId)
                } catch (_: SpoolRequiredException) {
                    pendingDiff = roll to diff
                    _bindingPrompt.value = SpoolBindingPrompt(roll.item.ticketNo)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("同步失败：${error.message ?: "请重试"}")
            } finally {
                draft.update { it.copy(saving = false) }
            }
        }
    }

    fun dismissBindingPrompt() {
        if (_bindingPrompt.value?.saving == true) return
        pendingDiff = null
        _bindingPrompt.value = null
    }

    fun confirmBindingPrompt(assignment: SpoolAssignment) {
        val prompt = _bindingPrompt.value ?: return
        val (roll, diff) = pendingDiff ?: return
        if (prompt.saving) return
        _bindingPrompt.value = prompt.copy(saving = true, error = null)
        val kind = if (diff.mode == ScaleSyncMode.CALIBRATE_UP) ConsumptionKind.ADJUST else ConsumptionKind.CONSUME
        viewModelScope.launch {
            try {
                val logId = inventoryRepository.updateRoll(
                    id = roll.item.id,
                    remainingGrams = diff.netGrams,
                    note = roll.item.note,
                    spoolAssignment = assignment,
                    logKind = kind,
                    expectedVersion = roll.item.version
                )
                pendingDiff = null
                _bindingPrompt.value = null
                finishSync(roll, diff, logId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _bindingPrompt.value = prompt.copy(error = error.message ?: "绑定失败，请重试")
            }
        }
    }

    private suspend fun finishSync(roll: ConsumableRoll, diff: ScaleWeighDiff, logId: Long?) {
        val refreshedItem = inventoryRepository.loadItem(roll.item.id)
        val refreshedSpool = inventoryRepository.loadSpoolsForItems(listOf(roll.item.id)).firstOrNull()
        val refreshedRoll = refreshedItem?.let {
            ConsumableRoll(item = it, spool = refreshedSpool)
        }
        val entry = ScaleSessionLog(
            id = nextLogId++,
            ticketShort = roll.shortNumber,
            materialTitle = "${roll.item.brandName} · ${roll.item.typeLabel} · ${roll.item.colorName}",
            mode = diff.mode,
            deltaGrams = diff.deltaFromBookGrams,
            netAfterGrams = diff.netGrams,
            timestampMs = System.currentTimeMillis()
        )
        val undo = if (diff.mode == ScaleSyncMode.CONSUME || diff.mode == ScaleSyncMode.MARK_EMPTY) {
            ConsumeResult(
                itemId = roll.item.id,
                ticketNo = roll.item.ticketNo,
                shortNumber = roll.shortNumber,
                material = entry.materialTitle,
                grams = diff.consumedGrams,
                previousRemaining = roll.remainingGrams,
                remainingAfter = diff.netGrams,
                previousStatus = roll.status,
                logId = logId
            )
        } else null

        draft.update {
            it.copy(
                selectedRoll = refreshedRoll,
                selectedSpool = refreshedSpool,
                sessionLogs = listOf(entry) + it.sessionLogs.take(19),
                undoResult = undo,
                message = if (undo == null) "已校准余量至 ${diff.netGrams} g" else null
            )
        }
        localRefresh.tryEmit(Unit)
    }

    fun takeUndoResult(): ConsumeResult? {
        val current = draft.value.undoResult ?: return null
        draft.update { it.copy(undoResult = null) }
        return current
    }

    fun undoConsume(receipt: ConsumeResult) {
        val logId = receipt.logId ?: return
        viewModelScope.launch {
            try {
                inventoryRepository.undoConsume(
                    itemId = receipt.itemId,
                    logId = logId,
                    previousRemainingGrams = receipt.previousRemaining,
                    previousStatus = receipt.previousStatus
                )
                val refreshed = inventoryRepository.loadItem(receipt.itemId)
                val spool = inventoryRepository.loadSpoolsForItems(listOf(receipt.itemId)).firstOrNull()
                draft.update { current ->
                    val updatedRoll = if (current.selectedRollId == receipt.itemId && refreshed != null) {
                        ConsumableRoll(item = refreshed, spool = spool)
                    } else {
                        current.selectedRoll
                    }
                    current.copy(
                        selectedRoll = updatedRoll,
                        selectedSpool = if (current.selectedRollId == receipt.itemId) spool else current.selectedSpool,
                        message = "已撤回本次称重同步"
                    )
                }
                localRefresh.tryEmit(Unit)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("撤回失败：${error.message ?: "请重试"}")
            }
        }
    }

    fun consumeMessage() {
        draft.update { if (it.message == null) it else it.copy(message = null) }
    }

    private fun postMessage(text: String) {
        draft.update { it.copy(message = text) }
    }

    private suspend fun loadPickerSnapshot(key: ScalePickerKey): ScalePickerSnapshot {
        val filter = ConsumeFilter(
            color = key.pick.color,
            brand = key.pick.brand,
            typeName = key.pick.typeName
        )
        val totalRolls = consumeQueries.consumableRollCount()
        val colors = if (key.pickerOpen) consumeQueries.colorOptions(filter).map(::toOption) else emptyList()
        val brands = if (key.pickerOpen) consumeQueries.brandOptions(filter).map(::toOption) else emptyList()
        val types = if (key.pickerOpen) consumeQueries.typeOptions(filter).map(::toOption) else emptyList()
        val candidateTotal = if (key.pickerOpen && filter.isActive) consumeQueries.countCandidates(filter) else 0
        val candidates = if (key.pickerOpen && filter.isActive) {
            consumeQueries.candidateRolls(filter, key.candidateLimit).map(::toRoll)
        } else {
            emptyList()
        }
        val spoolTypes = consumeQueries.spoolTypes()
        val spoolTotal = consumeQueries.availableSpoolCount()
        val spools = consumeQueries.availableSpools(key.spoolLimit)
        return ScalePickerSnapshot(
            colorOptions = colors,
            brandOptions = brands,
            typeOptions = types,
            candidates = candidates,
            candidateTotal = candidateTotal,
            availableRollCount = totalRolls,
            spoolTypes = spoolTypes,
            availableSpools = spools,
            availableSpoolTotal = spoolTotal,
            loaded = true
        )
    }

    private fun toOption(row: ConsumeQuickOption): QuickOption = QuickOption(
        label = row.label,
        count = row.count,
        hexes = row.hexes
    )

    private fun toRoll(row: ConsumeRollRow): ConsumableRoll = ConsumableRoll(
        item = row.item,
        spool = null,
        spoolNumber = row.spoolNumber
    )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ScaleSyncViewModel(
                    scaleClient = container.scaleClient,
                    scalePreferences = container.scalePreferencesRepository,
                    inventoryRepository = container.inventoryRepository,
                    consumeQueries = container.consumeQueryRepository
                )
            }
        }
    }
}
