package com.materialmate.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageStats
import com.materialmate.app.domain.UsageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth

data class StatsUiState(
    val range: StatsRange = StatsRange.LAST_6,
    val category: String? = null,
    val categories: List<String> = emptyList(),
    val summary: UsageSummary = UsageSummary(),
    /** 「上月」的完整文案，例如 2026 年 11 月 */
    val lastMonthLabel: String = "",
    val message: String? = null
)

class StatsViewModel(
    private val inventoryRepository: InventoryRepository
) : ViewModel() {

    private val range = MutableStateFlow(StatsRange.LAST_6)
    private val category = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)

    /**
     * 统计结果全部由库存记录实时推导，库存变化会自动触发重算。
     * 观察流同样需要兜底：异常不能逃逸 stateIn(viewModelScope) 杀掉整个进程。
     */
    val state: StateFlow<StatsUiState> = combine(
        inventoryRepository.items.catch { error ->
            postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            emit(emptyList())
        },
        range,
        category,
        message
    ) { items, currentRange, currentCategory, currentMessage ->
        val today = LocalDate.now()
        val categories = UsageStats.categoryOptions(items)
        // 品类被删除或改名后，原来的筛选值不再有效，自动回落到「全部品类」
        val safeCategory = currentCategory?.takeIf { it in categories }
        StatsUiState(
            range = currentRange,
            category = safeCategory,
            categories = categories,
            summary = UsageStats.analyze(items, today, currentRange, safeCategory),
            lastMonthLabel = monthLabel(YearMonth.from(today).minusMonths(1)),
            message = currentMessage
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = StatsUiState(
                lastMonthLabel = monthLabel(YearMonth.now().minusMonths(1))
            )
        )

    fun onRangeChange(value: StatsRange) {
        range.value = value
    }

    /** [name] 为 null 表示不限品类。 */
    fun onCategoryChange(name: String?) {
        category.value = name
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    private fun monthLabel(month: YearMonth): String =
        "${month.year} 年 ${month.monthValue} 月"

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                StatsViewModel(inventoryRepository = container.inventoryRepository)
            }
        }
    }
}
