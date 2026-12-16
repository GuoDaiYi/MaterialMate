package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConsumptionLogDao {
    @Query("SELECT * FROM purchase_record")
    fun observePurchases(): Flow<List<PurchaseRecordEntity>>

    @Insert
    suspend fun insertPurchase(record: PurchaseRecordEntity)

    @Query("SELECT * FROM consumption_log ORDER BY occurredAt ASC")
    fun observeAll(): Flow<List<ConsumptionLogEntity>>

    /**
     * Bounded newest-first feed for the consume page. The screen starts with a
     * few hundred rows and can request more; loading the page must never read
     * or retain the whole history again.
     */
    @Query(
        "SELECT * FROM consumption_log WHERE kind = 'CONSUME' AND gramsDelta < 0 " +
            "ORDER BY occurredAt DESC, id DESC LIMIT :limit"
    )
    fun observeRecentConsumes(limit: Int): Flow<List<ConsumptionLogEntity>>

    @Query("SELECT COUNT(*) FROM consumption_log WHERE kind = 'CONSUME' AND gramsDelta < 0")
    fun observeConsumeCount(): Flow<Int>

    @Query("SELECT * FROM consumption_log ORDER BY occurredAt ASC")
    suspend fun all(): List<ConsumptionLogEntity>

    @Insert
    suspend fun insert(log: ConsumptionLogEntity): Long

    @Insert
    suspend fun insertAll(logs: List<ConsumptionLogEntity>)

    @Query("DELETE FROM consumption_log WHERE id = :id AND itemId = :itemId")
    suspend fun deleteByIdForItem(id: Long, itemId: String): Int

    @Query("SELECT * FROM consumption_log WHERE id = :id")
    suspend fun findById(id: Long): ConsumptionLogEntity?

    @Query("SELECT id FROM consumption_log WHERE itemId = :itemId ORDER BY id DESC LIMIT 1")
    suspend fun latestLogId(itemId: String): Long?

    /**
     * 只改一条 CONSUME 流水的消耗克数与事件后剩余快照。
     * 库存余量由 InventoryRepository.adjustConsume 在同一事务里同步修改。
     */
    @Query(
        "UPDATE consumption_log SET gramsDelta = :gramsDelta, remainingAfter = :remainingAfter " +
            "WHERE id = :id AND itemId = :itemId AND kind = 'CONSUME' AND gramsDelta < 0"
    )
    suspend fun updateConsume(
        id: Long,
        itemId: String,
        gramsDelta: Int,
        remainingAfter: Int
    ): Int

    /** 改写较早一条流水的克数后，同卷之后所有流水的剩余量快照同步平移。 */
    @Query(
        "UPDATE consumption_log SET remainingAfter = remainingAfter + :delta " +
            "WHERE itemId = :itemId AND (occurredAt > :occurredAt OR (occurredAt = :occurredAt AND id > :id))"
    )
    suspend fun shiftRemainingAfter(
        itemId: String,
        occurredAt: Long,
        id: Long,
        delta: Int
    ): Int

    @Query("SELECT MIN(occurredAt) FROM consumption_log")
    suspend fun earliestOccurredAt(): Long?

    // ------------------------------------------------------------------
    // Schema v15 dictionary snapshot synchronisation, driven by primary key.
    // Ledger / purchase history keeps its frozen quantity & price snapshots;
    // only the display names of rows linked to the renamed dictionary row move.
    // Rows with a null id (custom names / legacy fixtures) keep their text.
    // ------------------------------------------------------------------

    @Query("UPDATE consumption_log SET brandName = :newName WHERE brandId = :brandId")
    suspend fun renameBrand(brandId: Long, newName: String)

    @Query("UPDATE consumption_log SET typeName = :newName WHERE typeId = :typeId")
    suspend fun renameType(typeId: Long, newName: String)

    @Query("UPDATE consumption_log SET subtypeName = :newName WHERE subtypeId = :subtypeId")
    suspend fun renameSubtype(subtypeId: Long, newName: String)

    @Query("UPDATE purchase_record SET brandName = :newName WHERE brandId = :brandId")
    suspend fun renamePurchaseBrand(brandId: Long, newName: String)

    @Query("UPDATE purchase_record SET typeName = :newName WHERE typeId = :typeId")
    suspend fun renamePurchaseType(typeId: Long, newName: String)

    @Query("UPDATE purchase_record SET subtypeName = :newName WHERE subtypeId = :subtypeId")
    suspend fun renamePurchaseSubtype(subtypeId: Long, newName: String)
}
