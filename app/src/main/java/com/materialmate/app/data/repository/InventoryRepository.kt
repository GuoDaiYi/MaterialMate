package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.TicketNumbers
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

class InventoryRepository(
    private val inventoryDao: InventoryDao,
    private val database: AppDatabase
) {

    val items: Flow<List<InventoryItemEntity>> = inventoryDao.observeAll()

    suspend fun addBatch(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorHex: String,
        unitWeightGrams: Int,
        rollCount: Int,
        unitPriceCents: Int,
        inboundDate: LocalDate,
        note: String
    ): Result<List<String>> = runCatching {
        require(rollCount in 1..99) { "卷数需在 1–99 之间" }

        val datePrefix = TicketNumbers.datePrefix(inboundDate)
        val existing = inventoryDao.ticketNumbersWithPrefix("RK-$datePrefix-")
        val sequence = TicketNumbers.nextSequence(existing, datePrefix)
        val timestamp = System.currentTimeMillis()
        val displayDate = inboundDate.toString()

        val newItems = (1..rollCount).map { roll ->
            InventoryItemEntity(
                id = UUID.randomUUID().toString(),
                ticketNo = TicketNumbers.build(datePrefix, sequence, roll),
                brandName = brandName,
                typeName = typeName,
                subtypeName = subtypeName,
                colorName = colorName,
                colorHex = colorHex,
                unitWeightGrams = unitWeightGrams,
                remainingGrams = unitWeightGrams,
                unitPriceCents = unitPriceCents,
                inboundDate = displayDate,
                note = note.trim(),
                createdAt = timestamp + roll
            )
        }

        database.withTransaction {
            inventoryDao.insertAll(newItems)
        }
        newItems.map { it.ticketNo }
    }

    suspend fun updateRoll(id: String, remainingGrams: Int, note: String) {
        inventoryDao.updateRoll(id, remainingGrams, note.trim())
    }

    suspend fun delete(id: String) {
        inventoryDao.deleteById(id)
    }

    suspend fun deleteGroup(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): Int = inventoryDao.deleteGroup(
        brandName = brandName,
        typeName = typeName,
        subtypeName = subtypeName,
        colorName = colorName,
        unitWeightGrams = unitWeightGrams
    )
}
