package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes
import com.materialmate.app.domain.MaterialStatus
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
        brandCode: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorCode: String,
        colorHex: String,
        unitWeightGrams: Int,
        rollCount: Int,
        unitPriceCents: Int,
        inboundDate: LocalDate,
        note: String
    ): Result<List<String>> = runCatching {
        require(rollCount in 1..99) { "卷数需在 1–99 之间" }

        val datePrefix = TicketNumbers.datePrefix(inboundDate)
        val ticketPrefix = TicketNumbers.prefix(
            datePrefix = datePrefix,
            brandCode = brandCode.ifBlank { BrandCodes.of(brandName) },
            colorCode = colorCode.ifBlank { ColorCodes.of(colorName) },
            typeName = typeName,
            subtypeName = subtypeName
        )
        val existing = inventoryDao.ticketNumbersWithPrefix(ticketPrefix)
        val firstSequence = TicketNumbers.nextSequence(existing, ticketPrefix)
        val timestamp = System.currentTimeMillis()
        val displayDate = inboundDate.toString()

        val newItems = (1..rollCount).map { roll ->
            InventoryItemEntity(
                id = UUID.randomUUID().toString(),
                ticketNo = TicketNumbers.build(ticketPrefix, firstSequence + roll - 1),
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
                status = MaterialStatus.IN_STOCK.storageValue,
                discardReason = "",
                createdAt = timestamp + roll
            )
        }

        database.withTransaction {
            inventoryDao.insertAll(newItems)
        }
        newItems.map { it.ticketNo }
    }

    suspend fun updateRoll(
        id: String,
        remainingGrams: Int,
        note: String,
        status: MaterialStatus
    ) {
        inventoryDao.updateRoll(id, remainingGrams, note.trim(), status.storageValue)
    }

    suspend fun updateStatus(
        id: String,
        status: MaterialStatus,
        discardReason: String,
        remainingGrams: Int
    ) {
        inventoryDao.updateStatus(
            id = id,
            status = status.storageValue,
            discardReason = discardReason.trim(),
            remainingGrams = remainingGrams
        )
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
