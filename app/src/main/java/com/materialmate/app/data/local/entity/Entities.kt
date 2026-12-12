package com.materialmate.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "inventory_item")
data class InventoryItemEntity(
    @PrimaryKey val id: String,
    val ticketNo: String,
    val brandName: String,
    val typeName: String,
    @ColumnInfo(defaultValue = "") val subtypeName: String,
    val colorName: String,
    val colorHex: String,
    // 多色（丝绸料）时按 / 分隔的颜色名对应的 HEX 列表；单选颜色时与 colorHex 相同
    @ColumnInfo(defaultValue = "") val colorHexes: String = "",
    val unitWeightGrams: Int,
    val remainingGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val note: String,
    @ColumnInfo(defaultValue = "IN_STOCK") val status: String = "IN_STOCK",
    @ColumnInfo(defaultValue = "") val discardReason: String = "",
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val spoolRegistered: Boolean = false
)

/**
 * 库存变更流水：记录每一次扣减 / 调整 / 废弃 / 删除。
 *
 * 这是数据页「7 天 / 30 天真实消耗」与「库存走势」的数据底座：
 * 流水只从本表创建之后开始积累，历史月份仍由剩余量线性摊分估算。
 * 事件同时保存耗材身份快照，删除耗材、字典改名后历史统计仍然可读。
 */
@Entity(
    tableName = "consumption_log",
    indices = [Index("itemId"), Index("occurredAt")]
)
data class ConsumptionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: String,
    /** 事件发生时间（毫秒，本地时区归日） */
    val occurredAt: Long,
    /** CONSUME 消耗 / ADJUST 手动调整 / DISCARD 废弃 / REMOVE 删除 */
    val kind: String,
    /** 本次库存变化：消耗为负、补充为正；废弃 / 删除为负 */
    val gramsDelta: Int,
    /** 事件发生后的剩余克数 */
    val remainingAfter: Int,
    /** 事件时的单卷重量快照（克） */
    val unitWeightGrams: Int,
    /** 事件时的单卷价格快照（分） */
    val unitPriceCents: Int,
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    @ColumnInfo(defaultValue = "''") val detail: String = ""
)

/** 采购批次快照独立于库存；删除或编辑单卷不改变已登记的支出。 */
@Entity(tableName = "purchase_record")
data class PurchaseRecordEntity(
    @PrimaryKey val id: String,
    val inboundDate: String,
    val recordedAt: Long,
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int,
    val rolls: Int,
    val amountCents: Long,
    val imported: Boolean = false
)

@Entity(tableName = "brand")
data class BrandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "") val code: String = "",
    val sortOrder: Int
)

@Entity(tableName = "material_type")
data class MaterialTypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int
)

@Entity(tableName = "material_subtype")
data class MaterialSubtypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int
)

@Entity(tableName = "color_label")
data class ColorLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val hex: String,
    @ColumnInfo(defaultValue = "") val code: String = "",
    val sortOrder: Int
)

@Entity(tableName = "weight_preset")
data class WeightPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val grams: Int,
    val sortOrder: Int
)
