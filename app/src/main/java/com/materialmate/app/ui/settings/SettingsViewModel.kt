package com.materialmate.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.materialmate.app.data.backup.BackupException
import com.materialmate.app.data.backup.BackupManager
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.di.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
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
    private val spoolRepository: SpoolRepository,
    /** Optional only for callers/tests that predate the backup feature; [factory] always injects it. */
    private val backupManager: BackupManager? = null
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)

    private val _backupBusy = MutableStateFlow(false)

    /** True while an export or import is running; the UI disables both backup actions. */
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    /**
     * One-shot user messages for the Snackbar. Collected directly from the
     * underlying [message] StateFlow: `snapshotFlow { state.value.message }`
     * would never re-emit because reading a StateFlow's `value` is not a
     * Compose snapshot read.
     */
    val messages: Flow<String> = message.filterNotNull()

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
        // Stop observing Room when Settings is off-screen and restart on return;
        // keep a short grace period so configuration changes do not re-query.
        started = SharingStarted.WhileSubscribed(5_000),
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

    /**
     * Encrypts a snapshot of the current database into the SAF document [uri].
     *
     * The passphrase only lives in this call and in the manager's temporary
     * CharArray, which is zeroed in `finally`; it is never stored or logged.
     * `backupBusy` is set synchronously before launching so repeated clicks are
     * ignored, and reset in `finally` on success, failure or cancellation.
     */
    fun exportBackup(uri: Uri, password: String) {
        if (!beginBackup()) return
        viewModelScope.launch {
            try {
                val manager = backupManager
                if (manager == null) {
                    postMessage("导出失败：当前版本未启用备份功能")
                    return@launch
                }
                val chars = password.toCharArray()
                val result = try {
                    manager.exportTo(uri, chars)
                } finally {
                    chars.fill('\u0000')
                }
                result
                    .onSuccess { summary ->
                        postMessage("加密备份已导出：${summary.describeContent()}。请妥善保管备份文件和口令，忘记口令将无法恢复。")
                    }
                    .onFailure { error -> postMessage(error.backupMessage("导出失败")) }
            } finally {
                _backupBusy.value = false
            }
        }
    }

    /**
     * Authenticates the backup in [uri] and, only if every check passes,
     * replaces the current data in a single transaction (rolling back on any
     * failure). Room's invalidation refreshes the dictionary/stats flows.
     */
    fun importBackup(uri: Uri, password: String) {
        if (!beginBackup()) return
        viewModelScope.launch {
            try {
                val manager = backupManager
                if (manager == null) {
                    postMessage("导入失败：当前版本未启用备份功能")
                    return@launch
                }
                val chars = password.toCharArray()
                val result = try {
                    manager.importFrom(uri, chars)
                } finally {
                    chars.fill('\u0000')
                }
                result
                    .onSuccess { summary ->
                        postMessage("备份已恢复：${summary.describeContent()}。统计数据已重新生成。")
                    }
                    .onFailure { error -> postMessage(error.backupMessage("导入失败")) }
            } finally {
                _backupBusy.value = false
            }
        }
    }

    private fun beginBackup(): Boolean {
        if (_backupBusy.value) return false
        _backupBusy.value = true
        return true
    }

    private fun Throwable.backupMessage(fallback: String): String =
        (this as? BackupException)?.message ?: "$fallback：${message ?: "未知错误"}"

    private fun postMessage(text: String) {
        message.value = text
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    container.dictionaryRepository,
                    container.spoolRepository,
                    container.backupManager
                )
            }
        }
    }
}
