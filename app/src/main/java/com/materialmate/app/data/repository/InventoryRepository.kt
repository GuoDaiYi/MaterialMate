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

// 库存页「编辑耗材信息」提交的全部可编辑字段
data class MaterialInfo(
    val brandName: String,
    val brandCode: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val colorCode: String,
    val colorHex: String,
    val colorHexes: String,
    val unitWeightGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val note: String
)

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
        colorHexes: String,
        unitWeightGrams: Int,
        rollCount: Int,
        totalPriceCents: Long,
        inboundDate: LocalDate,
        note: String
    ): Result<List<String>> = runCatching {
        require(rollCount in 1..99) { "卷数需在 1–99 之间" }
        require(totalPriceCents in 0..(Int.MAX_VALUE.toLong() * rollCount)) { "价格超出范围" }

        val datePrefix = TicketNumbers.datePrefix(inboundDate)
        val ticketPrefix = TicketNumbers.prefix(
            datePrefix = datePrefix,
            brandCode = brandCode.ifBlank { BrandCodes.of(brandName) },
            colorCode = colorCode.ifBlank { ColorCodes.of(colorName) },
            typeName = typeName,
            subtypeName = subtypeName
        )
        database.withTransaction {
            val existing = inventoryDao.ticketNumbersWithPrefix(ticketPrefix)
            val firstSequence = TicketNumbers.nextSequence(existing, ticketPrefix)
            val timestamp = System.currentTimeMillis()
            val displayDate = inboundDate.toString()
            val trimmedNote = note.trim()
            val unitPrice = totalPriceCents / rollCount
            val extraCents = totalPriceCents % rollCount
            val newItems = (1..rollCount).map { roll ->
                InventoryItemEntity(
                    id = UUID.randomUUID().toString(),
                    ticketNo = TicketNumbers.build(ticketPrefix, firstSequence + roll - 1),
                    brandName = brandName,
                    typeName = typeName,
                    subtypeName = subtypeName,
                    colorName = colorName,
                    colorHex = colorHex,
                    colorHexes = colorHexes,
                    unitWeightGrams = unitWeightGrams,
                    remainingGrams = unitWeightGrams,
                    unitPriceCents = (unitPrice + if (roll <= extraCents) 1 else 0).toInt(),
                    inboundDate = displayDate,
                    note = trimmedNote,
                    status = MaterialStatus.UNOPENED.storageValue,
                    createdAt = timestamp + roll
                )
            }
            inventoryDao.insertAll(newItems)
            newItems.map { it.ticketNo }
        }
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

    /**
     * 编辑单卷耗材的全部信息。品牌 / 种类 / 子项 / 颜色 / 日期发生变化时，
     * 按新组合重新生成入库单号（同一前缀内继续递增），其余情况保留原单号。
     */
    suspend fun updateMaterial(item: InventoryItemEntity, info: MaterialInfo): String = database.withTransaction {
        val newDate = runCatching { LocalDate.parse(info.inboundDate.trim()) }
            .getOrElse { LocalDate.parse(item.inboundDate) }
        val inboundDate = newDate.toString()

        val identityChanged = info.brandName != item.brandName ||
            info.typeName != item.typeName ||
            info.subtypeName != item.subtypeName ||
            info.colorName != item.colorName ||
            inboundDate != item.inboundDate

        val ticketNo = if (identityChanged) {
            val prefix = TicketNumbers.prefix(
                datePrefix = TicketNumbers.datePrefix(newDate),
                brandCode = info.brandCode.ifBlank { BrandCodes.of(info.brandName) },
                colorCode = info.colorCode.ifBlank { ColorCodes.of(info.colorName) },
                typeName = info.typeName,
                subtypeName = info.subtypeName
            )
            val existing = inventoryDao.ticketNumbersWithPrefix(prefix)
                .filter { it != item.ticketNo }
            TicketNumbers.build(prefix, TicketNumbers.nextSequence(existing, prefix))
        } else {
            item.ticketNo
        }

        // 单卷重量改小后剩余量不能超过整卷；状态跟随克数保持不变的人工终态除外
        val remaining = item.remainingGrams.coerceIn(0, info.unitWeightGrams)
        val status = when {
            MaterialStatus.fromStorage(item.status) == MaterialStatus.DISCARDED ->
                MaterialStatus.DISCARDED
            remaining <= 0 -> MaterialStatus.USED_UP
            remaining >= info.unitWeightGrams -> MaterialStatus.UNOPENED
            else -> MaterialStatus.IN_USE
        }

        inventoryDao.updateMaterial(
            id = item.id,
            ticketNo = ticketNo,
            brandName = info.brandName,
            typeName = info.typeName,
            subtypeName = info.subtypeName,
            colorName = info.colorName,
            colorHex = info.colorHex,
            colorHexes = info.colorHexes,
            unitWeightGrams = info.unitWeightGrams,
            remainingGrams = remaining,
            unitPriceCents = info.unitPriceCents,
            inboundDate = inboundDate,
            note = info.note.trim(),
            status = status.storageValue
        )
        ticketNo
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
