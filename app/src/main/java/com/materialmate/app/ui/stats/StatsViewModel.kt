@file:OptIn(ExperimentalCoroutinesApi::class)

package com.materialmate.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.repository.StatsHome
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.BucketUsageDetail
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 「消耗总览」柱状图的显示口径（v5.2 方案 B）：用量（克）或折合金额（分）。 */
enum class TrendMetric(val label: String) {
    USAGE("用量"),
    COST("金额")
}

data class StatsUiState(
    val trendRange: StatsRange = StatsRange.LAST_30_DAYS,
    val trendMetric: TrendMetric = TrendMetric.USAGE,
    val trend: DataStats? = null,
    val message: String? = null,
    /** Non-null means the last load failed; the screen can show a retry state. */
    val error: String? = null,
    /** 当前打开的价格规格详情（二级入口）；null 表示停留在数据页主界面。 */
    val priceDetailKey: SpecKey? = null,
    /** 当前打开的颜色库存详情（二级入口）。 */
    val colorDetailName: String? = null,
    /** 按需加载的颜色详情，不随首页每次刷新重建。 */
    val colorDetail: ColorStockDetail? = null,
    /** 当前选中的消耗趋势桶下标（与 trend.buckets 对应）。 */
    val selectedBucketIndex: Int? = null,
    /** 按需加载的桶明细，只在打开抽屉后存在。 */
    val bucketDetail: BucketUsageDetail? = null,
    val bucketSheetOpen: Boolean = false
) {
    val detailOpen: Boolean get() = priceDetailKey != null || colorDetailName != null

    val priceDetail: SpecPrice?
        get() = priceDetailKey?.let { key -> trend?.priceSpecs?.firstOrNull { it.key == key } }
}

/** Data page internal navigation plus lazily loaded details. */
private data class StatsSelection(
    val priceDetailKey: SpecKey? = null,
    val colorDetailName: String? = null,
    val colorDetail: ColorStockDetail? = null,
    val bucketIndex: Int? = null,
    val bucketDetail: BucketUsageDetail? = null,
    val bucketSheetOpen: Boolean = false,
    val metric: TrendMetric = TrendMetric.USAGE
)

private sealed interface StatsLoad {
    data class Ready(val home: StatsHome) : StatsLoad
    data class Failed(val message: String) : StatsLoad
}

class StatsViewModel(
    private val statsRepository: StatsRepository
) : ViewModel() {

    private val trendRange = MutableStateFlow(StatsRange.LAST_30_DAYS)
    private val date = MutableStateFlow(LocalDate.now())
    private val reloadToken = MutableStateFlow(0)
    private val message = MutableStateFlow<String?>(null)
    private val selection = MutableStateFlow(StatsSelection())
    private var colorRequest = 0
    private var bucketRequest = 0

    /**
     * Only a single revision row and the selected range/date are observed.
     * Stats are computed from SQL aggregates; raw inventory/log/purchase lists
     * never enter this ViewModel.
     */
    private val statsHome: Flow<StatsLoad> = combine(
        statsRepository.observeRevision(),
        trendRange,
        date,
        reloadToken
    ) { _, range, today, _ -> range to today }
        .mapLatest { (range, today) ->
            try {
                StatsLoad.Ready(statsRepository.loadHome(range, today))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                StatsLoad.Failed(error.message ?: "统计数据计算失败，请重试")
            }
        }
        .flowOn(Dispatchers.Default)

    val state: StateFlow<StatsUiState> = combine(
        statsHome,
        trendRange,
        selection,
        message
    ) { load, requestedRange, selected, currentMessage ->
        when (load) {
            is StatsLoad.Failed -> StatsUiState(
                trendRange = requestedRange,
                trendMetric = selected.metric,
                message = currentMessage,
                error = load.message
            )
            is StatsLoad.Ready -> {
                val snapshot = load.home
                val trend = snapshot.trend
                val bucketIndex = selected.bucketIndex?.takeIf { index ->
                    index in trend.buckets.indices
                }
                StatsUiState(
                    trendRange = trend.range,
                    trendMetric = selected.metric,
                    trend = trend,
                    message = currentMessage,
                    priceDetailKey = selected.priceDetailKey,
                    colorDetailName = selected.colorDetailName,
                    colorDetail = selected.colorDetail,
                    selectedBucketIndex = bucketIndex,
                    bucketDetail = selected.bucketDetail.takeIf {
                        selected.bucketSheetOpen && bucketIndex != null
                    },
                    bucketSheetOpen = selected.bucketSheetOpen && bucketIndex != null &&
                        selected.bucketDetail != null
                )
            }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            // Stop all SQL/stats work five seconds after the data page leaves
            // composition instead of keeping Activity-scoped ViewModels hot.
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = StatsUiState()
        )

    fun onTrendRangeChange(value: StatsRange) {
        if (trendRange.value == value) return
        trendRange.value = value
        bucketRequest++
        selection.update {
            it.copy(bucketIndex = null, bucketDetail = null, bucketSheetOpen = false)
        }
    }

    /** 只切换柱状图的用量 / 金额口径；不重新加载统计，也不清除当前柱条选中。 */
    fun onTrendMetricChange(value: TrendMetric) {
        if (selection.value.metric == value) return
        selection.update { it.copy(metric = value) }
    }

    // ---------- 数据页二级入口 ----------

    fun openPriceDetail(key: SpecKey) {
        colorRequest++
        selection.update {
            it.copy(
                priceDetailKey = key,
                colorDetailName = null,
                colorDetail = null
            )
        }
    }

    fun openColorDetail(name: String) {
        val request = ++colorRequest
        selection.update {
            it.copy(priceDetailKey = null, colorDetailName = null, colorDetail = null)
        }
        viewModelScope.launch {
            try {
                val detail = statsRepository.loadColorDetail(name)
                if (request != colorRequest) return@launch
                selection.update { it.copy(colorDetailName = name, colorDetail = detail) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (request == colorRequest) postMessage("读取颜色详情失败：${error.message ?: "请重试"}")
            }
        }
    }

    fun closeDetail() {
        colorRequest++
        selection.update {
            it.copy(priceDetailKey = null, colorDetailName = null, colorDetail = null)
        }
    }

    // ---------- 消耗趋势桶明细 ----------

    fun openBucketDetail(index: Int) {
        val trend = state.value.trend ?: return
        val bucket = trend.buckets.getOrNull(index) ?: return
        val rangeAtRequest = trendRange.value
        val request = ++bucketRequest
        viewModelScope.launch {
            try {
                val detail = statsRepository.loadBucketUsage(bucket)
                if (request != bucketRequest || rangeAtRequest != trendRange.value) return@launch
                selection.update {
                    it.copy(
                        bucketIndex = index,
                        bucketDetail = detail,
                        bucketSheetOpen = true
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (request == bucketRequest) postMessage("读取消耗明细失败：${error.message ?: "请重试"}")
            }
        }
    }

    fun closeBucketDetail() {
        bucketRequest++
        selection.update {
            it.copy(bucketIndex = null, bucketDetail = null, bucketSheetOpen = false)
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    fun retry() {
        reloadToken.update { it + 1 }
    }

    fun refreshDate() {
        val now = LocalDate.now()
        if (date.value != now) date.value = now
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                StatsViewModel(statsRepository = container.statsRepository)
            }
        }
    }
}
