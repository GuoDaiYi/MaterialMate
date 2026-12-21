package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.materialmate.app.data.local.entity.StockEventEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO for the schema v16 append-only `stock_event` ledger.
 *
 * Deliberately INSERT/query only: there is no @Update, @Delete or
 * `DELETE FROM stock_event` query anywhere in production code. SQLite itself
 * rejects UPDATE/DELETE through the `StockEventSchema` BEFORE triggers. The
 * only DELETE statements that ever run against this table are inside
 * `LogicalBackup.restore`, after temporarily dropping the guards in the same
 * transaction (they are recreated before commit).
 */
@Dao
interface StockEventDao {

    /** Appends one event and returns its autoincrement id. Fails loudly on any constraint violation. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: StockEventEntity): Long

    /** Appends a batch of events in one prepared statement / round-trip, preserving list order. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(events: List<StockEventEntity>): List<Long>

    /** Live per-roll history, oldest first (id is the insertion order). */
    @Query("SELECT * FROM stock_event WHERE itemId = :itemId ORDER BY id ASC")
    fun observeForItem(itemId: String): Flow<List<StockEventEntity>>

    @Query("SELECT * FROM stock_event WHERE itemId = :itemId ORDER BY id ASC")
    suspend fun forItem(itemId: String): List<StockEventEntity>

    /** Signed sum of every delta ever written for the roll (including its terminal DELETE). */
    @Query("SELECT COALESCE(SUM(deltaGrams), 0) FROM stock_event WHERE itemId = :itemId")
    suspend fun sumDelta(itemId: String): Long

    /** Most recently appended event of the roll, or null when it has no history yet. */
    @Query("SELECT * FROM stock_event WHERE itemId = :itemId ORDER BY id DESC LIMIT 1")
    suspend fun latestForItem(itemId: String): StockEventEntity?

    /** Every ledger row in insertion order (explicit reconciliation / tests only). */
    @Query("SELECT * FROM stock_event ORDER BY id ASC")
    suspend fun all(): List<StockEventEntity>

    @Query("SELECT COUNT(*) FROM stock_event")
    suspend fun count(): Int
}
