package com.materialmate.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.repository.ConsumptionRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.BucketUsageDetail
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsEngine
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate

data class StatsUiState(
    val trendRange: StatsRange = StatsRange.LAST_7_DAYS,
    val todayGrams: Long = 0,
    val todayCostCents: Long = 0,
    val trend: DataStats? = null,
    val message: String? = null,
    /** 当前打开的价格规格详情（二级入口）；null 表示停留在数据页主界面。 */
    val priceDetailKey: SpecKey? = null,
    /** 当前打开的颜色库存详情（二级入口）；null 表示未打开。 */
    val colorDetailName: String? = null,
    /** 当前选中的消耗趋势桶下标（与 trend.usageDetails 对应）。 */
    val selectedBucketIndex: Int? = null,
    /** 消耗趋势桶明细底部抽屉是否打开。 */
    val bucketSheetOpen: Boolean = false
) {
    val detailOpen: Boolean get() = priceDetailKey != null || colorDetailName != null

    val priceDetail: SpecPrice?
        get() = priceDetailKey?.let { key -> trend?.priceSpecs?.firstOrNull { it.key == key } }

    val colorDetail: ColorStockDetail?
        get() = colorDetailName?.let { name -> trend?.colorDetails?.firstOrNull { it.name == name } }

    val bucketDetail: BucketUsageDetail?
        get() = if (bucketSheetOpen) selectedBucketIndex?.let { trend?.usageDetails?.getOrNull(it) } else null
}

/** 数据页内部的导航选择：详情入口与趋势桶选中项。页面开关不改变顶部时间窗口。 */
private data class StatsSelection(
    val priceDetailKey: SpecKey? = null,
    val colorDetailName: String? = null,
    val bucketIndex: Int? = null,
    val bucketSheetOpen: Boolean = false
)

/** 只随「数据 / 时间窗口 / 日期」重算的统计快照；打开二级入口、点柱条不会触发重新统计。 */
private data class StatsSnapshot(
    val range: StatsRange,
    val todayGrams: Long,
    val todayCostCents: Long,
    val trend: DataStats
)

class StatsViewModel(
    private val inventoryRepository: InventoryRepository,
    private val consumptionRepository: ConsumptionRepository
) : ViewModel() {

    private val trendRange = MutableStateFlow(StatsRange.LAST_7_DAYS)
    private val date = MutableStateFlow(LocalDate.now())
    private val message = MutableStateFlow<String?>(null)
    private val selection = MutableStateFlow(StatsSelection())

    /** 库存与流水都实时订阅；任一观察流异常都只降级为空数据，不能杀掉进程。 */
    private val data = combine(
        inventoryRepository.items.catch { error ->
            message.value = "读取库存失败：${error.message ?: "数据库异常"}"
            emit(emptyList())
        },
        consumptionRepository.logs.catch { error ->
            message.value = "读取消耗流水失败：${error.message ?: "数据库异常"}"
            emit(emptyList())
        },
        consumptionRepository.purchases.catch { error ->
            message.value = "读取采购流水失败：${error.message ?: "数据库异常"}"
            emit(emptyList())
        }
    ) { items, logs, purchases -> Triple(items, logs, purchases) }

    private val statsSnapshot: Flow<StatsSnapshot?> = combine(
        data,
        trendRange,
        date
    ) { (items, logs, purchases), range, today ->
        val todayStats = StatsEngine.analyze(
            items = items,
            logs = logs,
            today = today,
            range = StatsRange.TODAY,
            category = null,
            purchases = purchases
        )
        val trendStats = if (range == StatsRange.TODAY) {
            todayStats
        } else {
            StatsEngine.analyze(
                items = items,
                logs = logs,
                today = today,
                range = range,
                category = null,
                purchases = purchases
            )
        }
        StatsSnapshot(
            range = range,
            todayGrams = todayStats.totalUsageGrams,
            todayCostCents = todayStats.totalUsageCostCents,
            trend = trendStats
        ) as StatsSnapshot?
    }
        .catch { error ->
            message.value = "统计数据计算失败：${error.message ?: "请重试"}"
            emit(null)
        }
        .flowOn(Dispatchers.Default)

    // 导航 / 选中态变化只做轻量状态映射，不重新执行 StatsEngine.analyze。
    val state: StateFlow<StatsUiState> = combine(
        statsSnapshot,
        selection,
        message
    ) { snapshot, selected, currentMessage ->
        if (snapshot == null) {
            StatsUiState(message = currentMessage)
        } else {
            // 桶下标对应旧窗口时（例如日期跨天导致桶数量变化）自动忽略，避免显示错误时段的明细。
            val bucketIndex = selected.bucketIndex?.takeIf { index ->
                index in snapshot.trend.usageDetails.indices
            }
            StatsUiState(
                trendRange = snapshot.range,
                todayGrams = snapshot.todayGrams,
                todayCostCents = snapshot.todayCostCents,
                trend = snapshot.trend,
                message = currentMessage,
                priceDetailKey = selected.priceDetailKey,
                colorDetailName = selected.colorDetailName,
                selectedBucketIndex = bucketIndex,
                bucketSheetOpen = selected.bucketSheetOpen && bucketIndex != null
            )
        }
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = StatsUiState()
        )

    fun onTrendRangeChange(value: StatsRange) {
        if (trendRange.value == value) return
        trendRange.value = value
        // 换窗口后桶的含义已变化，收起旧的趋势桶明细与选中态。
        selection.update { it.copy(bucketIndex = null, bucketSheetOpen = false) }
    }

    // ---------- 数据页二级入口 ----------

    fun openPriceDetail(key: SpecKey) {
        selection.update {
            it.copy(priceDetailKey = key, colorDetailName = null)
        }
    }

    fun openColorDetail(name: String) {
        selection.update {
            it.copy(colorDetailName = name, priceDetailKey = null)
        }
    }

    fun closeDetail() {
        selection.update { it.copy(priceDetailKey = null, colorDetailName = null) }
    }

    // ---------- 消耗趋势桶明细 ----------

    fun openBucketDetail(index: Int) {
        val size = state.value.trend?.usageDetails?.size ?: return
        if (index !in 0 until size) return
        selection.update { it.copy(bucketIndex = index, bucketSheetOpen = true) }
    }

    fun closeBucketDetail() {
        selection.update { it.copy(bucketIndex = null, bucketSheetOpen = false) }
    }

    fun consumeMessage() {
        message.value = null
    }

    fun refreshDate() {
        date.value = LocalDate.now()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                StatsViewModel(
                    inventoryRepository = container.inventoryRepository,
                    consumptionRepository = container.consumptionRepository
                )
            }
        }
    }
}
