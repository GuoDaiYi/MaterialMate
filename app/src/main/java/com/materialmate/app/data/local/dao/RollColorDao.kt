package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.materialmate.app.data.local.entity.RollColorEntity

/**
 * Access to the normalised per-roll colour components (`roll_color`, schema v14).
 *
 * Rows are always replaced for a whole roll, never patched per component, so
 * `(itemId, position)` stays dense and ordered from 0. Deletion of an
 * `inventory_item` row cascades through the declared foreign key; repositories
 * also clear the child rows explicitly inside the same transaction.
 */
@Dao
interface RollColorDao {

    @Query("SELECT * FROM roll_color WHERE itemId = :itemId ORDER BY position ASC")
    suspend fun forItem(itemId: String): List<RollColorEntity>

    @Query("SELECT * FROM roll_color WHERE itemId IN (:itemIds) ORDER BY itemId ASC, position ASC")
    suspend fun forItems(itemIds: List<String>): List<RollColorEntity>

    @Query("SELECT * FROM roll_color ORDER BY itemId ASC, position ASC")
    suspend fun all(): List<RollColorEntity>

    @Query("SELECT DISTINCT itemId FROM roll_color WHERE colorLabelId = :colorLabelId ORDER BY itemId ASC")
    suspend fun itemIdsForLabel(colorLabelId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(rows: List<RollColorEntity>)

    @Query("DELETE FROM roll_color WHERE itemId = :itemId")
    suspend fun deleteForItem(itemId: String)

    @Query("DELETE FROM roll_color WHERE itemId IN (:itemIds)")
    suspend fun deleteForItems(itemIds: List<String>)

    /** Dictionary rename / hex change: update only rows that actually reference this label id. */
    @Query("UPDATE roll_color SET name = :newName, hex = :newHex WHERE colorLabelId = :colorLabelId")
    suspend fun updateLinkedColor(colorLabelId: Long, newName: String, newHex: String): Int

    /** Dictionary colour deletion: keep the roll's name/hex snapshot, drop the dangling reference. */
    @Query("UPDATE roll_color SET colorLabelId = NULL WHERE colorLabelId = :colorLabelId")
    suspend fun clearColorLabel(colorLabelId: Long): Int
}
