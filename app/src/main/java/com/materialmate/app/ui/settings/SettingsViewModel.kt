package com.materialmate.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val brands: List<BrandEntity> = emptyList(),
    val types: List<MaterialTypeEntity> = emptyList(),
    val colors: List<ColorLabelEntity> = emptyList(),
    val items: List<InventoryItemEntity> = emptyList(),
    val message: String? = null
) {
    fun brandUsage(name: String): Int = items.count { it.brandName == name }

    fun typeUsage(name: String): Int = items.count { it.typeName == name }

    fun colorUsage(name: String): Int = items.count { it.colorName == name }
}

class SettingsViewModel(
    private val dictionaryRepository: DictionaryRepository,
    inventoryRepository: InventoryRepository
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<SettingsUiState> = combine(
        dictionaryRepository.brands,
        dictionaryRepository.types,
        dictionaryRepository.colors,
        inventoryRepository.items,
        message
    ) { brands, types, colors, items, currentMessage ->
        SettingsUiState(
            brands = brands,
            types = types,
            colors = colors,
            items = items,
            message = currentMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    fun addBrand(name: String) {
        viewModelScope.launch {
            dictionaryRepository.addBrand(name)
                .onSuccess { postMessage("品牌已添加") }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameBrand(brand: BrandEntity, newName: String) {
        viewModelScope.launch {
            dictionaryRepository.renameBrand(brand.id, brand.name, newName)
                .onSuccess { postMessage("品牌已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteBrand(brand: BrandEntity) {
        viewModelScope.launch {
            dictionaryRepository.deleteBrand(brand.id)
            postMessage("已删除品牌「${brand.name}」")
        }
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

    fun deleteType(type: MaterialTypeEntity) {
        viewModelScope.launch {
            dictionaryRepository.deleteType(type.id)
            postMessage("已删除种类「${type.name}」")
        }
    }

    fun addColor(name: String, hex: String) {
        viewModelScope.launch {
            dictionaryRepository.addColor(name, hex)
                .onSuccess { postMessage("颜色已添加") }
                .onFailure { postMessage(it.message ?: "添加失败") }
        }
    }

    fun renameColor(color: ColorLabelEntity, name: String, hex: String) {
        viewModelScope.launch {
            dictionaryRepository.renameColor(color.id, color.name, name, hex)
                .onSuccess { postMessage("颜色已更新") }
                .onFailure { postMessage(it.message ?: "更新失败") }
        }
    }

    fun deleteColor(color: ColorLabelEntity) {
        viewModelScope.launch {
            dictionaryRepository.deleteColor(color.id)
            postMessage("已删除颜色「${color.name}」")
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
                SettingsViewModel(
                    dictionaryRepository = container.dictionaryRepository,
                    inventoryRepository = container.inventoryRepository
                )
            }
        }
    }
}
