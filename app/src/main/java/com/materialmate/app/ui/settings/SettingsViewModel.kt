package com.materialmate.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.di.AppContainer
import kotlinx.coroutines.flow.Flow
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
    val items: List<InventoryItemEntity> = emptyList(),
    val message: String? = null
) {
    fun brandUsage(name: String): Int = items.count { it.brandName == name }

    fun typeUsage(name: String): Int = items.count { it.typeName == name }

    fun subtypeUsage(name: String): Int = items.count { it.subtypeName == name }

    fun colorUsage(name: String): Int = items.count { it.colorName == name }
}

private data class DictionarySnapshot(
    val brands: List<BrandEntity>,
    val types: List<MaterialTypeEntity>,
    val subtypes: List<MaterialSubtypeEntity>,
    val colors: List<ColorLabelEntity>
)

class SettingsViewModel(
    private val dictionaryRepository: DictionaryRepository,
    inventoryRepository: InventoryRepository
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    /**
     * 设置页同时订阅品牌 / 种类 / 子项 / 颜色 / 库存共 5 个数据库流，
     * 是全应用流图最复杂的一页。任何一条观察流抛出异常（例如 SQLite 异常），
     * 异常都会逃逸 stateIn(viewModelScope) 并杀掉整个进程，
     * 因此这里统一做上游异常兜底：降级为空数据并提示用户，而不是让应用崩溃。
     */
    private val dictionarySnapshot: Flow<DictionarySnapshot> = combine(
        dictionaryRepository.brands,
        dictionaryRepository.types,
        dictionaryRepository.subtypes,
        dictionaryRepository.colors
    ) { brands, types, subtypes, colors ->
        DictionarySnapshot(brands, types, subtypes, colors)
    }.catch { error ->
        postMessage("读取字典失败：${error.message ?: "数据库异常"}")
        emit(DictionarySnapshot(emptyList(), emptyList(), emptyList(), emptyList()))
    }

    private val inventoryItems: Flow<List<InventoryItemEntity>> = inventoryRepository.items
        .catch { error ->
            postMessage("读取库存失败：${error.message ?: "数据库异常"}")
            emit(emptyList())
        }

    val state: StateFlow<SettingsUiState> = combine(
        dictionarySnapshot,
        inventoryItems,
        message
    ) { dictionaries, items, currentMessage ->
        SettingsUiState(
            brands = dictionaries.brands,
            types = dictionaries.types,
            subtypes = dictionaries.subtypes,
            colors = dictionaries.colors,
            items = items,
            message = currentMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    fun addBrand(name: String, code: String) {
        viewModelScope.launch {
            dictionaryRepository.addBrand(name, code)
                .onSuccess { postMessage("品牌已添加") }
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

    fun deleteSubtype(subtype: MaterialSubtypeEntity) {
        viewModelScope.launch {
            dictionaryRepository.deleteSubtype(subtype.id)
            postMessage("已删除子项「${subtype.name}」")
        }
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
