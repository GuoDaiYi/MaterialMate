package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.materialmate.app.data.local.entity.InventoryItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InventoryDao {

    @Query("SELECT * FROM inventory_item ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<InventoryItemEntity>>

    @Query("SELECT * FROM inventory_item WHERE id = :id")
    suspend fun find(id: String): InventoryItemEntity?

    @Query("UPDATE inventory_item SET spoolRegistered = 1 WHERE id = :id")
    suspend fun markSpoolRegistered(id: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(items: List<InventoryItemEntity>)

    @Query(
        "UPDATE inventory_item SET remainingGrams = :remainingGrams, note = :note, " +
            "status = :status WHERE id = :id"
    )
    suspend fun updateRoll(id: String, remainingGrams: Int, note: String, status: String)

    // 撤回消耗：只恢复克数与状态，不改备注
    @Query("UPDATE inventory_item SET remainingGrams = :remainingGrams, status = :status WHERE id = :id")
    suspend fun restoreRoll(id: String, remainingGrams: Int, status: String)

    @Query(
        "UPDATE inventory_item SET status = :status, discardReason = :discardReason, " +
            "remainingGrams = :remainingGrams WHERE id = :id"
    )
    suspend fun updateStatus(
        id: String,
        status: String,
        discardReason: String,
        remainingGrams: Int
    )

    @Query("DELETE FROM inventory_item WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "UPDATE inventory_item SET ticketNo = :ticketNo, brandName = :brandName, " +
            "typeName = :typeName, subtypeName = :subtypeName, colorName = :colorName, " +
            "colorHex = :colorHex, colorHexes = :colorHexes, unitWeightGrams = :unitWeightGrams, " +
            "remainingGrams = :remainingGrams, unitPriceCents = :unitPriceCents, " +
            "inboundDate = :inboundDate, note = :note, status = :status WHERE id = :id"
    )
    suspend fun updateMaterial(
        id: String,
        ticketNo: String,
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        remainingGrams: Int,
        unitPriceCents: Int,
        inboundDate: String,
        note: String,
        status: String
    )

    @Query(
        "DELETE FROM inventory_item WHERE brandName = :brandName " +
            "AND typeName = :typeName AND subtypeName = :subtypeName " +
            "AND colorName = :colorName AND unitWeightGrams = :unitWeightGrams"
    )
    suspend fun deleteGroup(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): Int

    @Query(
        "SELECT id FROM inventory_item WHERE brandName = :brandName " +
            "AND typeName = :typeName AND subtypeName = :subtypeName " +
            "AND colorName = :colorName AND unitWeightGrams = :unitWeightGrams"
    )
    suspend fun groupIds(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): List<String>

    @Query("SELECT ticketNo FROM inventory_item WHERE ticketNo LIKE :prefix || '%'")
    suspend fun ticketNumbersWithPrefix(prefix: String): List<String>

    @Query("SELECT COUNT(*) FROM inventory_item WHERE brandName = :name")
    suspend fun countByBrand(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE typeName = :name")
    suspend fun countByType(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE subtypeName = :name")
    suspend fun countBySubtype(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE colorName = :name")
    suspend fun countByColor(name: String): Int

    @Query("UPDATE inventory_item SET brandName = :newName WHERE brandName = :oldName")
    suspend fun renameBrand(oldName: String, newName: String)

    @Query("UPDATE inventory_item SET typeName = :newName WHERE typeName = :oldName")
    suspend fun renameType(oldName: String, newName: String)

    @Query("UPDATE inventory_item SET subtypeName = :newName WHERE subtypeName = :oldName")
    suspend fun renameSubtype(oldName: String, newName: String)

    @Query("UPDATE inventory_item SET colorName = :newName, colorHex = :newHex WHERE colorName = :oldName")
    suspend fun renameColor(oldName: String, newName: String, newHex: String)

    // 多色库存的颜色名是「红/金」这类组合串，改名要按颜色逐个替换，不能整串匹配
    @Query("SELECT * FROM inventory_item WHERE colorName LIKE '%' || :name || '%'")
    suspend fun itemsContainingColor(name: String): List<InventoryItemEntity>

    @Query(
        "UPDATE inventory_item SET colorName = :colorName, colorHex = :colorHex, " +
            "colorHexes = :colorHexes WHERE id = :id"
    )
    suspend fun updateColorFields(id: String, colorName: String, colorHex: String, colorHexes: String)
}
