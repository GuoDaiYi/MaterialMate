package com.materialmate.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.repository.ConsumptionRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.StatsEngine
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class StatsUiState(
    val trendRange: StatsRange = StatsRange.LAST_7_DAYS,
    val todayGrams: Long = 0,
    val todayCostCents: Long = 0,
    val trend: DataStats? = null,
    val message: String? = null
)

class StatsViewModel(
    private val inventoryRepository: InventoryRepository,
    private val consumptionRepository: ConsumptionRepository
) : ViewModel() {

    private val trendRange = MutableStateFlow(StatsRange.LAST_7_DAYS)
    private val date = MutableStateFlow(LocalDate.now())
    private val message = MutableStateFlow<String?>(null)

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

    val state: StateFlow<StatsUiState> = combine(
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
        StatsUiState(
            trendRange = range,
            todayGrams = todayStats.totalUsageGrams,
            todayCostCents = todayStats.totalUsageCostCents,
            trend = trendStats
        )
    }
        .catch { error ->
            emit(StatsUiState(message = "统计数据计算失败：${error.message ?: "请重试"}"))
        }
        .combine(message) { snapshot, currentMessage -> snapshot.copy(message = currentMessage ?: snapshot.message) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = StatsUiState()
        )

    fun onTrendRangeChange(value: StatsRange) {
        trendRange.value = value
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
