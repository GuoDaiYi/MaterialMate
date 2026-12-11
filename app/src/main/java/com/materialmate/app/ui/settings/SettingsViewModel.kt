package com.materialmate.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.di.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val brands: List<BrandEntity> = emptyList(),
    val types: List<MaterialTypeEntity> = emptyList(),
    val subtypes: List<MaterialSubtypeEntity> = emptyList(),
    val colors: List<ColorLabelEntity> = emptyList(),
    val spoolTypes: List<SpoolTypeEntity> = emptyList(),
    val message: String? = null
)

class SettingsViewModel(
    private val dictionaryRepository: DictionaryRepository,
    private val spoolRepository: SpoolRepository
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<SettingsUiState> = combine(
        dictionaryRepository.brands,
        dictionaryRepository.types,
        dictionaryRepository.subtypes,
        dictionaryRepository.colors,
        spoolRepository.types
    ) { brands, types, subtypes, colors, spoolTypes ->
        SettingsUiState(brands, types, subtypes, colors, spoolTypes)
    }.catch { error ->
        postMessage("读取字典失败：${error.message ?: "数据库异常"}")
        emit(SettingsUiState())
    }.combine(message) { snapshot, currentMessage ->
        snapshot.copy(message = currentMessage)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Lazily,
        initialValue = SettingsUiState()
    )

    suspend fun brandUsage(name: String): Int = dictionaryRepository.countByBrand(name)
    suspend fun typeUsage(name: String): Int = dictionaryRepository.countByType(name)
    suspend fun subtypeUsage(name: String): Int = dictionaryRepository.countBySubtype(name)
    suspend fun colorUsage(name: String): Int = dictionaryRepository.countByColor(name)
    suspend fun spoolTypeUsage(id: Long): Int = spoolRepository.countByType(id)

    fun saveSpoolType(type: SpoolTypeEntity?, name: String, code: String, detachable: Boolean) {
        viewModelScope.launch {
            try {
                spoolRepository.saveType(type?.id, name, code, detachable)
                postMessage(if (type == null) "料盘种类已添加" else "料盘种类已更新")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage(error.message ?: "保存料盘种类失败")
            }
        }
    }

    fun deleteSpoolType(type: SpoolTypeEntity) = delete("料盘种类", type.name) {
        spoolRepository.deleteType(type.id)
    }

    fun addBrand(name: String, code: String, createOriginalSpool: Boolean = false) {
        viewModelScope.launch {
            val result = if (createOriginalSpool) {
                dictionaryRepository.addBrandWithOriginalSpool(name, code)
            } else {
                dictionaryRepository.addBrand(name, code)
            }
            result
                .onSuccess {
                    postMessage(if (createOriginalSpool) "品牌与原厂料盘种类已添加" else "品牌已添加")
                }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameBrand(brand: BrandEntity, newName: String, code: String) {
        viewModelScope.launch {
            dictionaryRepository.renameBrand(brand.id, brand.name, newName, code)
                .onSuccess { postMessage("品牌已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteBrand(brand: BrandEntity) = delete("品牌", brand.name) {
        dictionaryRepository.deleteBrand(brand.id)
    }

    fun addType(name: String) {
        viewModelScope.launch {
            dictionaryRepository.addType(name)
                .onSuccess { postMessage("种类已添加") }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameType(type: MaterialTypeEntity, newName: String) {
        viewModelScope.launch {
            dictionaryRepository.renameType(type.id, type.name, newName)
                .onSuccess { postMessage("种类已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteType(type: MaterialTypeEntity) = delete("种类", type.name) {
        dictionaryRepository.deleteType(type.id)
    }

    fun addSubtype(name: String) {
        viewModelScope.launch {
            dictionaryRepository.addSubtype(name)
                .onSuccess { postMessage("子项已添加") }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameSubtype(subtype: MaterialSubtypeEntity, newName: String) {
        viewModelScope.launch {
            dictionaryRepository.renameSubtype(subtype.id, subtype.name, newName)
                .onSuccess { postMessage("子项已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteSubtype(subtype: MaterialSubtypeEntity) = delete("子项", subtype.name) {
        dictionaryRepository.deleteSubtype(subtype.id)
    }

    fun addColor(name: String, hex: String, code: String) {
        viewModelScope.launch {
            dictionaryRepository.addColor(name, hex, code)
                .onSuccess { postMessage("颜色已添加") }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameColor(color: ColorLabelEntity, name: String, hex: String, code: String) {
        viewModelScope.launch {
            dictionaryRepository.renameColor(color.id, color.name, name, hex, code)
                .onSuccess { postMessage("颜色已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteColor(color: ColorLabelEntity) = delete("颜色", color.name) {
        dictionaryRepository.deleteColor(color.id)
    }

    private fun delete(label: String, name: String, operation: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                operation()
                postMessage("已删除$label「$name」")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                postMessage("删除失败：${error.message ?: "请重试"}")
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun postMessage(text: String) {
        message.value = text
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(container.dictionaryRepository, container.spoolRepository)
            }
        }
    }
}
