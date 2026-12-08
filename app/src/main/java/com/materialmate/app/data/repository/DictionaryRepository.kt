package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.domain.Formatters
import kotlinx.coroutines.flow.Flow

class DictionaryRepository(
    private val dictionaryDao: DictionaryDao,
    private val inventoryDao: InventoryDao,
    private val database: AppDatabase
) {

    val brands: Flow<List<BrandEntity>> = dictionaryDao.observeBrands()
    val types: Flow<List<MaterialTypeEntity>> = dictionaryDao.observeTypes()
    val subtypes: Flow<List<MaterialSubtypeEntity>> = dictionaryDao.observeSubtypes()
    val colors: Flow<List<ColorLabelEntity>> = dictionaryDao.observeColors()
    val weights: Flow<List<WeightPresetEntity>> = dictionaryDao.observeWeights()

    suspend fun addBrand(rawName: String, rawCode: String): Result<Unit> = runCatching {
        val name = validateName(rawName, "品牌")
        val code = normalizeBrandCode(rawCode)
        require(!dictionaryDao.brandExists(name)) { "品牌「$name」已存在" }
        require(!dictionaryDao.brandCodeExists(code)) { "品牌标识「$code」已被使用" }
        dictionaryDao.insertBrand(
            BrandEntity(
                name = name,
                code = code,
                sortOrder = dictionaryDao.nextBrandSortOrder()
            )
        )
        Unit
    }

    suspend fun renameBrand(
        id: Long,
        oldName: String,
        rawName: String,
        rawCode: String
    ): Result<Unit> = runCatching {
        val name = validateName(rawName, "品牌")
        val code = normalizeBrandCode(rawCode)
        require(!dictionaryDao.brandExistsExcept(name, id)) { "品牌「$name」已存在" }
        require(!dictionaryDao.brandCodeExistsExcept(code, id)) { "品牌标识「$code」已被使用" }
        database.withTransaction {
            dictionaryDao.updateBrand(id, name, code)
            if (name != oldName) {
                inventoryDao.renameBrand(oldName, name)
            }
        }
    }

    suspend fun deleteBrand(id: Long) {
        dictionaryDao.deleteBrand(id)
    }

    suspend fun addType(rawName: String): Result<Unit> = runCatching {
        val name = normalizeTypeName(rawName)
        require(name.isNotEmpty()) { "请输入种类名称" }
        require(name.length <= 30) { "名称不能超过 30 个字符" }
        require(!dictionaryDao.typeExists(name)) { "种类「$name」已存在" }
        dictionaryDao.insertType(MaterialTypeEntity(name = name, sortOrder = dictionaryDao.nextTypeSortOrder()))
        Unit
    }

    suspend fun renameType(id: Long, oldName: String, rawName: String): Result<Unit> = runCatching {
        val name = normalizeTypeName(rawName)
        require(name.isNotEmpty()) { "请输入种类名称" }
        require(name.length <= 30) { "名称不能超过 30 个字符" }
        require(!dictionaryDao.typeExistsExcept(name, id)) { "种类「$name」已存在" }
        database.withTransaction {
            dictionaryDao.updateTypeName(id, name)
            if (name != oldName) {
                inventoryDao.renameType(oldName, name)
            }
        }
    }

    suspend fun deleteType(id: Long) {
        dictionaryDao.deleteType(id)
    }

    suspend fun addSubtype(rawName: String): Result<Unit> = runCatching {
        val name = validateName(rawName, "子项")
        require(!dictionaryDao.subtypeExists(name)) { "子项「$name」已存在" }
        dictionaryDao.insertSubtype(
            MaterialSubtypeEntity(name = name, sortOrder = dictionaryDao.nextSubtypeSortOrder())
        )
        Unit
    }

    suspend fun renameSubtype(id: Long, oldName: String, rawName: String): Result<Unit> = runCatching {
        val name = validateName(rawName, "子项")
        require(!dictionaryDao.subtypeExistsExcept(name, id)) { "子项「$name」已存在" }
        database.withTransaction {
            dictionaryDao.updateSubtypeName(id, name)
            if (name != oldName) {
                inventoryDao.renameSubtype(oldName, name)
            }
        }
    }

    suspend fun deleteSubtype(id: Long) {
        dictionaryDao.deleteSubtype(id)
    }

    suspend fun addColor(rawName: String, rawHex: String, rawCode: String): Result<Unit> = runCatching {
        val name = validateName(rawName, "颜色")
        val hex = normalizeHex(rawHex)
        val code = normalizeColorCode(rawCode)
        require(!dictionaryDao.colorExists(name)) { "颜色「$name」已存在" }
        require(!dictionaryDao.colorCodeExists(code)) { "颜色标识「$code」已被使用" }
        dictionaryDao.insertColor(
            ColorLabelEntity(
                name = name,
                hex = hex,
                code = code,
                sortOrder = dictionaryDao.nextColorSortOrder()
            )
        )
        Unit
    }

    suspend fun renameColor(
        id: Long,
        oldName: String,
        rawName: String,
        rawHex: String,
        rawCode: String
    ): Result<Unit> = runCatching {
        val name = validateName(rawName, "颜色")
        val hex = normalizeHex(rawHex)
        val code = normalizeColorCode(rawCode)
        require(!dictionaryDao.colorExistsExcept(name, id)) { "颜色「$name」已存在" }
        require(!dictionaryDao.colorCodeExistsExcept(code, id)) { "颜色标识「$code」已被使用" }
        database.withTransaction {
            dictionaryDao.updateColor(id, name, hex, code)
            inventoryDao.renameColor(oldName, name, hex)
        }
    }

    suspend fun deleteColor(id: Long) {
        dictionaryDao.deleteColor(id)
    }

    suspend fun addWeight(rawKg: String): Result<Unit> = runCatching {
        val grams = Formatters.parseKgToGrams(rawKg)
            ?: throw IllegalArgumentException("请输入正确的重量")
        require(grams > 0) { "重量必须大于 0" }
        require(!dictionaryDao.weightExists(grams)) {
            "重量 ${Formatters.gramsToKgWithUnit(grams)} 已存在"
        }
        dictionaryDao.insertWeight(
            WeightPresetEntity(grams = grams, sortOrder = dictionaryDao.nextWeightSortOrder())
        )
        Unit
    }

    private fun validateName(rawName: String, label: String): String {
        val name = rawName.trim()
        require(name.isNotEmpty()) { "请输入${label}名称" }
        require(name.length <= 30) { "名称不能超过 30 个字符" }
        return name
    }

    private fun normalizeTypeName(rawName: String): String =
        rawName.trim().removeSuffix("线材").trim()

    private fun normalizeHex(rawHex: String): String {
        val hex = rawHex.trim().uppercase()
        require(Regex("^#([0-9A-F]{6}|[0-9A-F]{8})$").matches(hex)) { "颜色值格式不正确" }
        return hex
    }

    // 品牌标识用于入库单号，必填且限定 1–3 个英文字母
    private fun normalizeBrandCode(rawCode: String): String {
        val code = rawCode.trim()
        require(code.isNotEmpty()) { "请输入品牌标识" }
        require(Regex("^[A-Za-z]{1,3}$").matches(code)) { "品牌标识需为 1–3 个英文字母" }
        return code
    }

    // 颜色标识用于入库单号，必填且限定 1–3 个英文字母
    private fun normalizeColorCode(rawCode: String): String {
        val code = rawCode.trim()
        require(code.isNotEmpty()) { "请输入颜色标识" }
        require(Regex("^[A-Za-z]{1,3}$").matches(code)) { "颜色标识需为 1–3 个英文字母" }
        return code
    }
}
