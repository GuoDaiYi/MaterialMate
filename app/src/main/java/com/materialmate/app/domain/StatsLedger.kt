package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class PurchaseEntry(val date: LocalDate, val record: PurchaseRecordEntity) {
    val spec = SpecKey(record.brandName, record.typeName, record.subtypeName, record.unitWeightGrams)
    val grams = record.unitWeightGrams.toLong() * record.rolls
    val centsPerRoll = (record.amountCents + record.rolls / 2) / record.rolls
    val centsPerKg = if (grams > 0) (record.amountCents * 1000 + grams / 2) / grams else null
}

data class LedgerEntry(
    val key: String,
    val date: LocalDate,
    val recordedAt: Long,
    val kind: ConsumptionKind?,
    val material: String,
    val detail: String,
    val gramsDelta: Long,
    val amountCents: Long? = null,
    val balanceGrams: Long? = null
)

data class StatsLedger(
    val expenses: List<LedgerEntry> = emptyList(),
    val stock: List<LedgerEntry> = emptyList(),
    val prices: Map<SpecKey, List<PurchaseEntry>> = emptyMap()
)

internal fun buildStatsLedger(
    purchases: List<PurchaseRecordEntity>,
    logs: List<ConsumptionLogEntity>,
    buckets: List<DataBucket>,
    today: LocalDate,
    currentStockGrams: Long,
    ledgerStart: LocalDate?
): StatsLedger {
    val purchaseEntries = purchases.mapNotNull { record ->
        val date = runCatching { LocalDate.parse(record.inboundDate) }.getOrNull()
            ?: return@mapNotNull null
        PurchaseEntry(date, record).takeIf { date <= today }
    }.sortedWith(compareBy({ it.date }, { it.record.recordedAt }, { it.record.id }))
    val purchaseRows = purchaseEntries.map { entry ->
        val record = entry.record
        LedgerEntry(
            key = "purchase-${record.id}",
            date = entry.date,
            recordedAt = record.recordedAt,
            kind = null,
            material = entry.spec.displayName,
            detail = "${record.colorName} · ${record.rolls} 卷" + if (record.imported) " · 旧库存导入" else "",
            gramsDelta = entry.grams,
            amountCents = record.amountCents
        )
    }
    val changeRows = logs.mapNotNull { log ->
        val date = Instant.ofEpochMilli(log.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()
        if (date > today) return@mapNotNull null
        val kind = ConsumptionKind.fromStorage(log.kind)
        val grams = log.gramsDelta.toLong()
        LedgerEntry(
            key = "change-${log.id}-${log.itemId}-${log.occurredAt}",
            date = date,
            recordedAt = log.occurredAt,
            kind = kind,
            material = SpecKey(log.brandName, log.typeName, log.subtypeName, log.unitWeightGrams).displayName,
            detail = listOf(log.colorName, log.detail).filter { it.isNotBlank() }.joinToString(" · "),
            gramsDelta = grams,
            amountCents = if (grams < 0 && (kind == ConsumptionKind.CONSUME || kind == ConsumptionKind.ADJUST)) {
                val weight = log.unitWeightGrams.coerceAtLeast(1)
                (-grams * log.unitPriceCents + weight / 2) / weight
            } else null
        )
    }
    val start = buckets.first().start
    val order = compareByDescending<LedgerEntry> { it.date }.thenByDescending { it.recordedAt }
    val stock = (purchaseRows + changeRows).sortedWith(order)
    // 同一天可能补登入库，无法保证与其他操作的实际先后；只展示日期结束时的余额。
    var balance = currentStockGrams
    val balances = stock.groupBy { it.date }.mapValues { (date, rows) ->
        val endOfDay = balance.takeIf { ledgerStart != null && date >= ledgerStart && it >= 0 }
        balance -= rows.sumOf { it.gramsDelta }
        endOfDay
    }
    return StatsLedger(
        expenses = (purchaseRows + changeRows.filter { it.amountCents != null })
            .filter { it.date >= start }.sortedWith(order),
        stock = stock.map { it.copy(balanceGrams = balances[it.date]) },
        prices = purchaseEntries.filter { it.date >= start }.groupBy { it.spec }
    )
}
