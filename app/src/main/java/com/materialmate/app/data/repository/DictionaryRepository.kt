package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.dao.SpoolDao
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.domain.OriginalSpoolType
import kotlinx.coroutines.flow.Flow

class DictionaryRepository(
    private val dictionaryDao: DictionaryDao,
    private val inventoryDao: InventoryDao,
    private val spoolDao: SpoolDao,
    private val database: AppDatabase
) {

    val brands: Flow<List<BrandEntity>> = dictionaryDao.observeBrands()
    val types: Flow<List<MaterialTypeEntity>> = dictionaryDao.observeTypes()
    val subtypes: Flow<List<MaterialSubtypeEntity>> = dictionaryDao.observeSubtypes()
    val colors: Flow<List<ColorLabelEntity>> = dictionaryDao.observeColors()
    val weights: Flow<List<WeightPresetEntity>> = dictionaryDao.observeWeights()

    suspend fun countByBrand(name: String): Int = inventoryDao.countByBrand(name)
    suspend fun countByType(name: String): Int = inventoryDao.countByType(name)
    suspend fun countBySubtype(name: String): Int = inventoryDao.countBySubtype(name)
    suspend fun countByColor(name: String): Int = inventoryDao.countByColor(name)

    /** Usage counts by stable dictionary primary key (unaffected by any snapshot drift). */
    suspend fun countByBrandId(id: Long): Int = inventoryDao.countByBrandId(id)
    suspend fun countByTypeId(id: Long): Int = inventoryDao.countByTypeId(id)
    suspend fun countBySubtypeId(id: Long): Int = inventoryDao.countBySubtypeId(id)

    suspend fun addBrand(rawName: String, rawCode: String): Result<Unit> =
        saveBrand(rawName, rawCode, createOriginalSpool = false)

    // 新增品牌时顺带登记该品牌的原厂料盘种类，两步写入放在同一事务里，避免只成功一半
    suspend fun addBrandWithOriginalSpool(rawName: String, rawCode: String): Result<Unit> =
        saveBrand(rawName, rawCode, createOriginalSpool = true)

    private suspend fun saveBrand(
        rawName: String,
        rawCode: String,
        createOriginalSpool: Boolean
    ): Result<Unit> = runCatching {
        val name = validateName(rawName, "品牌")
        val code = normalizeBrandCode(rawCode)
        require(!dictionaryDao.brandExists(name)) { "品牌「$name」已存在" }
        require(!dictionaryDao.brandCodeExists(code)) { "品牌标识「$code」已被使用" }
        if (createOriginalSpool) {
            val spoolName = OriginalSpoolType.defaultName(name)
            val spoolCode = code.uppercase()
            require(!spoolDao.typeNameExists(spoolName, 0)) { "料盘种类「$spoolName」已存在" }
            require(!spoolDao.typeCodeExists(spoolCode, 0)) { "料盘种类代号「$spoolCode」已被使用" }
        }
        database.withTransaction {
            dictionaryDao.insertBrand(
                BrandEntity(
                    name = name,
                    code = code,
                    sortOrder = dictionaryDao.nextBrandSortOrder()
                )
            )
            if (createOriginalSpool) {
                spoolDao.insertType(
                    SpoolTypeEntity(
                        name = OriginalSpoolType.defaultName(name),
                        code = code.uppercase(),
                        detachableByDefault = true
                    )
                )
            }
        }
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
            syncBrandSnapshots(id, name)
        }
    }

    /**
     * Schema v15: the dictionary row is updated first, then every snapshot
     * linked by primary key follows (inventory + ledger + purchase). Records
     * without an id (custom names / legacy fixtures) are deliberately left as
     * they are; there is no fallback to matching [oldName].
     *
     * Schema v16: this bulk display-name backfill is NOT a stock transaction and
     * deliberately appends no `stock_event` rows for the touched rolls. The
     * append-only stock ledger records quantity / status / spec facts; a
     * dictionary rename only rewrites display snapshots (and bumps versions),
     * so forging one event per roll here would pollute the audit trail. Event
     * rows already written keep their frozen historical names.
     */
    private suspend fun syncBrandSnapshots(brandId: Long, newName: String) {
        inventoryDao.renameBrand(brandId, newName)
        val logDao = database.consumptionLogDao()
        logDao.renameBrand(brandId, newName)
        logDao.renamePurchaseBrand(brandId, newName)
    }

    private suspend fun syncTypeSnapshots(typeId: Long, newName: String) {
        inventoryDao.renameType(typeId, newName)
        val logDao = database.consumptionLogDao()
        logDao.renameType(typeId, newName)
        logDao.renamePurchaseType(typeId, newName)
    }

    private suspend fun syncSubtypeSnapshots(subtypeId: Long, newName: String) {
        inventoryDao.renameSubtype(subtypeId, newName)
        val logDao = database.consumptionLogDao()
        logDao.renameSubtype(subtypeId, newName)
        logDao.renamePurchaseSubtype(subtypeId, newName)
    }

    /**
     * Deletes the dictionary row. The schema's `ON DELETE SET NULL` foreign keys
     * (enabled by Room on every open) clear `brandId` on inventory, ledger and
     * purchase rows while their snapshot names stay readable. Deleting a brand
     * that is still referenced remains allowed, exactly like before v15.
     */
    suspend fun deleteBrand(id: Long) {
        database.withTransaction { dictionaryDao.deleteBrand(id) }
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
            syncTypeSnapshots(id, name)
        }
    }

    /** Deletes a type row; `typeId` references are cleared by the SET NULL FK. */
    suspend fun deleteType(id: Long) {
        database.withTransaction { dictionaryDao.deleteType(id) }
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
            syncSubtypeSnapshots(id, name)
        }
    }

    /** Deletes a subtype row; `subtypeId` references are cleared by the SET NULL FK. */
    suspend fun deleteSubtype(id: Long) {
        database.withTransaction { dictionaryDao.deleteSubtype(id) }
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
            renameColorReferences(id, name, hex)
        }
    }

    /**
     * 颜色改名 / 改色值同步规范化的 `roll_color` 引用与库存旧快照列。
     *
     * 关联以 `colorLabelId`（字典主键）为准，而不是按旧的名称字符串匹配：
     * - 只更新确实引用该字典颜色的组件行（多色卷只改对应位置，不动其它颜色/自定义色）；
     * - 随后按 `position` 顺序用组件行重写受影响卷的 `colorName/colorHex/colorHexes`，
     *   保证旧快照与规范表保持一致。
     *
     * Schema v16: like the brand / type / subtype backfill above, this is a
     * dictionary-driven display-snapshot rewrite, not a user stock edit, and
     * intentionally appends no `stock_event` rows (existing events keep their
     * frozen colour snapshot). A user editing a roll's colours goes through
     * `InventoryRepository.updateMaterial`, which does append EDIT_SPEC.
     */
    private suspend fun renameColorReferences(colorLabelId: Long, newName: String, newHex: String) {
        val rollColorDao = database.rollColorDao()
        val affectedItemIds = rollColorDao.itemIdsForLabel(colorLabelId)
        if (affectedItemIds.isEmpty()) return
        rollColorDao.updateLinkedColor(colorLabelId, newName, newHex)
        for (itemId in affectedItemIds) {
            val rows = rollColorDao.forItem(itemId)
            if (rows.isEmpty()) continue
            val snapshot = RollColorRows.snapshotOf(rows)
            inventoryDao.updateColorFields(
                id = itemId,
                colorName = snapshot.name,
                colorHex = snapshot.hex,
                colorHexes = snapshot.hexes
            )
        }
    }

    /**
     * 删除字典颜色只解除引用：`roll_color` 保留当时的 name/hex 快照并将
     * `colorLabelId` 置空（schema 的 SET NULL 外键是第二道保障）。
     */
    suspend fun deleteColor(id: Long) {
        database.withTransaction {
            database.rollColorDao().clearColorLabel(id)
            dictionaryDao.deleteColor(id)
        }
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
