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
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.StatsEngine
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.StatsTab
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
    val tab: StatsTab = StatsTab.CONSUMPTION,
    val range: StatsRange = StatsRange.LAST_30_DAYS,
    val category: String? = null,
    val stats: DataStats? = null,
    val message: String? = null
)

class StatsViewModel(
    private val inventoryRepository: InventoryRepository,
    private val consumptionRepository: ConsumptionRepository
) : ViewModel() {

    private val tab = MutableStateFlow(StatsTab.CONSUMPTION)
    private val range = MutableStateFlow(StatsRange.LAST_30_DAYS)
    private val category = MutableStateFlow<String?>(null)
    private val selectedSpec = MutableStateFlow<SpecKey?>(null)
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
        }
    ) { items, logs -> items to logs }

    private val filters = combine(tab, range, category) { currentTab, currentRange, currentCategory ->
        Triple(currentTab, currentRange, currentCategory)
    }

    val state: StateFlow<StatsUiState> = combine(
        data,
        filters,
        selectedSpec,
        date
    ) { (items, logs), (currentTab, currentRange, currentCategory), spec, today ->
        val stats = StatsEngine.analyze(
            items = items,
            logs = logs,
            today = today,
            range = currentRange,
            category = currentCategory,
            selectedSpecKey = spec
        )
        StatsUiState(
            tab = currentTab,
            range = currentRange,
            // 品类被改名 / 删除后引擎会回落到全部品类，界面以引擎结果为准
            category = stats.category,
            stats = stats
        )
    }
        .catch { error ->
            emit(StatsUiState(message = "统计数据计算失败：${error.message ?: "请重试"}"))
        }
        .combine(message) { snapshot, currentMessage -> snapshot.copy(message = currentMessage) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = StatsUiState()
        )

    fun onTabChange(value: StatsTab) {
        tab.value = value
    }

    fun onRangeChange(value: StatsRange) {
        range.value = value
    }

    /** [name] 为 null 表示全部品类。 */
    fun onCategoryChange(name: String?) {
        category.value = name
        selectedSpec.value = null
    }

    fun onSelectSpec(key: SpecKey) {
        selectedSpec.value = key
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
