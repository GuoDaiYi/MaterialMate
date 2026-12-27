package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolSequenceEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpoolDao {
    @Query(
        "SELECT s.*, t.name AS typeName, t.code AS typeCode, i.ticketNo AS materialTicketNo, " +
            "i.status AS materialStatus, i.remainingGrams AS materialRemainingGrams, " +
            "i.brandName AS materialBrandName, i.typeName AS materialTypeName, " +
            "i.colorName AS materialColorName, i.colorHexes AS materialColorHexes, " +
            "i.colorHex AS materialColorHex FROM spool s " +
            "JOIN spool_type t ON t.id = s.typeId LEFT JOIN inventory_item i ON i.id = s.itemId " +
            "ORDER BY s.id DESC"
    )
    fun observeSpools(): Flow<List<SpoolRecord>>

    @Query("SELECT * FROM spool_type ORDER BY id")
    fun observeTypes(): Flow<List<SpoolTypeEntity>>

    @Query("SELECT * FROM spool_type ORDER BY id")
    suspend fun getTypes(): List<SpoolTypeEntity>

    @Query("SELECT * FROM spool_type WHERE id = :id")
    suspend fun findType(id: Long): SpoolTypeEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM spool_type WHERE name = :name AND id != :exceptId)")
    suspend fun typeNameExists(name: String, exceptId: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM spool_type WHERE code = :code AND id != :exceptId)")
    suspend fun typeCodeExists(code: String, exceptId: Long): Boolean

    @Insert
    suspend fun insertType(type: SpoolTypeEntity)

    @Update
    suspend fun updateType(type: SpoolTypeEntity): Int

    @Query("SELECT COUNT(*) FROM spool WHERE typeId = :id")
    suspend fun countByType(id: Long): Int

    @Query("DELETE FROM spool_type WHERE id = :id")
    suspend fun deleteType(id: Long)

    @Query("SELECT lastNumber FROM spool_sequence WHERE code = :code")
    suspend fun lastNumber(code: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSequence(sequence: SpoolSequenceEntity)

    @Insert
    suspend fun insertSpool(spool: SpoolEntity)

    @Update
    suspend fun updateSpool(spool: SpoolEntity)

    @Query("SELECT * FROM spool WHERE id = :id")
    suspend fun findSpool(id: Long): SpoolEntity?

    @Query("SELECT * FROM spool WHERE number = :number COLLATE NOCASE LIMIT 1")
    suspend fun findByNumber(number: String): SpoolEntity?

    @Query("SELECT * FROM spool WHERE itemId = :itemId")
    suspend fun findByItem(itemId: String): SpoolEntity?

    @Query("UPDATE spool SET exhausted = 1 WHERE itemId = :itemId AND detachable = 0")
    suspend fun exhaustFixedSpool(itemId: String)

    @Query("DELETE FROM spool WHERE id = :id")
    suspend fun deleteSpool(id: Long)

    @Query("SELECT id FROM spool WHERE itemId IN (:ids)")
    suspend fun boundSpoolIds(ids: List<String>): List<Long>

    @Query("UPDATE spool SET exhausted = CASE WHEN detachable = 0 THEN 1 ELSE 0 END, itemId = NULL WHERE itemId IN (:ids)")
    suspend fun releaseForDeletedItems(ids: List<String>)

    @Query("DELETE FROM spool WHERE itemId IN (:ids)")
    suspend fun deleteForItems(ids: List<String>)

}
