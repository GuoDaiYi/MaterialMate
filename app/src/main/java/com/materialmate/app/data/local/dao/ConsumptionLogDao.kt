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

    @Query("SELECT * FROM consumption_log ORDER BY occurredAt ASC")
    suspend fun all(): List<ConsumptionLogEntity>

    @Insert
    suspend fun insert(log: ConsumptionLogEntity): Long

    @Insert
    suspend fun insertAll(logs: List<ConsumptionLogEntity>)

    @Query("DELETE FROM consumption_log WHERE id = :id AND itemId = :itemId")
    suspend fun deleteByIdForItem(id: Long, itemId: String): Int

    @Query("SELECT MIN(occurredAt) FROM consumption_log")
    suspend fun earliestOccurredAt(): Long?
}
