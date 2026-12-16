package com.materialmate.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Single roll of material (one physical spool).
 *
 * v5 clean schema notes:
 * - `version` is an optimistic locking token; every inventory mutation bumps it.
 * - `ticketNo` is unique.
 * - grouping / type / lookup columns are indexed so inventory pages never scan
 *   the whole table for a count, group deletion or lookup.
 *
 * Schema v15 stable dictionary identity:
 * - [brandId] / [typeId] / [subtypeId] reference the dictionary primary keys
 *   (`brand.id` / `material_type.id` / `material_subtype.id`) and are indexed
 *   for ID-based filtering / aggregation.
 * - All three are nullable: custom or unknown names written by older data or
 *   tests simply carry `null` (no invented dictionary row). The `brandName` /
 *   `typeName` / `subtypeName` columns stay as a synchronised display and
 *   history snapshot.
 * - Deleting a dictionary row clears only the reference (`ON DELETE SET NULL`);
 *   the snapshot name stays readable for history.
 */
@Entity(
    tableName = "inventory_item",
    foreignKeys = [
        ForeignKey(
            entity = BrandEntity::class,
            parentColumns = ["id"],
            childColumns = ["brandId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialTypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["typeId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialSubtypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["subtypeId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["createdAt"], name = "index_inventory_item_createdAt"),
        Index(
            value = ["brandName", "typeName", "subtypeName", "colorName", "unitWeightGrams"],
            name = "index_inventory_item_group"
        ),
        Index(value = ["typeName", "status"], name = "index_inventory_item_type_status"),
        Index(value = ["ticketNo"], unique = true, name = "index_inventory_item_ticketNo"),
        Index(value = ["brandId"], name = "index_inventory_item_brandId"),
        Index(value = ["typeId"], name = "index_inventory_item_typeId"),
        Index(value = ["subtypeId"], name = "index_inventory_item_subtypeId")
    ]
)
data class InventoryItemEntity(
    @PrimaryKey val id: String,
    val ticketNo: String,
    val brandName: String,
    val typeName: String,
    @ColumnInfo(defaultValue = "") val subtypeName: String,
    val colorName: String,
    val colorHex: String,
    // 多色（丝绸料）时 colorName 以 / 连接，colorHexes 以 | 连接，顺序一一对应
    @ColumnInfo(defaultValue = "") val colorHexes: String = "",
    val unitWeightGrams: Int,
    val remainingGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val note: String,
    @ColumnInfo(defaultValue = "IN_STOCK") val status: String = "IN_STOCK",
    @ColumnInfo(defaultValue = "") val discardReason: String = "",
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val spoolRegistered: Boolean = false,
    @ColumnInfo(defaultValue = "0") val version: Long = 0,
    @ColumnInfo(defaultValue = "NULL") val brandId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val typeId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val subtypeId: Long? = null
)

/**
 * Normalised colour components of one roll (schema v14).
 *
 * `inventory_item.colorName` / `colorHexes` / `colorHex` stay as a synchronised
 * display snapshot for legacy callers; this child table is the authority for
 * "which colours does this roll have" and "which dictionary colours does it
 * reference".
 *
 * - [position] is a 0-based ordinal matching the component order in
 *   `colorName` (`红/金` -> 红 at 0, 金 at 1).
 * - A single-colour roll has exactly one row; a multi-colour roll has one row
 *   per component. `StatsRepository` only counts rolls with exactly one row.
 * - [colorLabelId] is the dictionary colour matched by name (ASCII/Unicode
 *   case-insensitive) at write time, or null for a custom/unknown colour.
 * - Deleting its inventory roll cascades to these rows; deleting the
 *   dictionary colour only clears the reference while keeping the snapshot
 *   name/hex on the roll.
 */
@Entity(
    tableName = "roll_color",
    primaryKeys = ["itemId", "position"],
    foreignKeys = [
        ForeignKey(
            entity = InventoryItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ColorLabelEntity::class,
            parentColumns = ["id"],
            childColumns = ["colorLabelId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("itemId"), Index("colorLabelId")]
)
data class RollColorEntity(
    val itemId: String,
    val position: Int,
    val name: String,
    val hex: String,
    val colorLabelId: Long? = null
)

/**
 * Stock change ledger. This v5 release keeps the legacy row shape so existing
 * screens keep working, but writes are now guarded at repository level
 * (optimistic version + append/undo checks) and indexed for date-range queries.
 *
 * [businessDate] is the local calendar day frozen at write time
 * (`yyyy-MM-dd`), so moving time zones never rewrites history.
 */
@Entity(
    tableName = "consumption_log",
    foreignKeys = [
        ForeignKey(
            entity = BrandEntity::class,
            parentColumns = ["id"],
            childColumns = ["brandId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialTypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["typeId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialSubtypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["subtypeId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("itemId"),
        Index("occurredAt"),
        Index(
            value = ["itemId", "occurredAt", "id"],
            name = "index_consumption_log_item_time"
        ),
        Index(
            value = ["occurredAt", "id"],
            name = "index_consumption_log_time_id"
        ),
        Index(
            value = ["businessDate", "kind"],
            name = "index_consumption_log_day_kind"
        ),
        Index(
            value = ["kind", "occurredAt", "id"],
            name = "index_consumption_log_kind_time"
        ),
        Index(value = ["brandId"], name = "index_consumption_log_brandId"),
        Index(value = ["typeId"], name = "index_consumption_log_typeId"),
        Index(value = ["subtypeId"], name = "index_consumption_log_subtypeId")
    ]
)
data class ConsumptionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: String,
    /** 事件发生时间（毫秒，按写入时的本地时区归日） */
    val occurredAt: Long,
    /** CONSUME 消耗 / ADJUST 手动调整 / DISCARD 废弃 / REMOVE 删除 / RESTORE 恢复 */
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
    @ColumnInfo(defaultValue = "''") val detail: String = "",
    /** 写入时固化的本地业务日期，避免时区变化导致历史桶漂移 */
    @ColumnInfo(defaultValue = "''") val businessDate: String = "",
    /** 写入时解析的字典主键（schema v15）；未知 / 已删除字典时为 null，快照名称仍保留。 */
    @ColumnInfo(defaultValue = "NULL") val brandId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val typeId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val subtypeId: Long? = null
)

/** 采购批次快照独立于库存；删除或编辑单卷不改变已登记的支出。 */
@Entity(
    tableName = "purchase_record",
    foreignKeys = [
        ForeignKey(
            entity = BrandEntity::class,
            parentColumns = ["id"],
            childColumns = ["brandId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialTypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["typeId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialSubtypeEntity::class,
            parentColumns = ["id"],
            childColumns = ["subtypeId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["inboundDate", "recordedAt"], name = "index_purchase_record_date"),
        Index(
            value = ["brandName", "typeName", "subtypeName", "unitWeightGrams", "inboundDate"],
            name = "index_purchase_record_spec_date"
        ),
        Index(value = ["brandId"], name = "index_purchase_record_brandId"),
        Index(value = ["typeId"], name = "index_purchase_record_typeId"),
        Index(value = ["subtypeId"], name = "index_purchase_record_subtypeId")
    ]
)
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
    val imported: Boolean = false,
    /** 写入时解析的字典主键（schema v15）；未知 / 已删除字典时为 null。 */
    @ColumnInfo(defaultValue = "NULL") val brandId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val typeId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val subtypeId: Long? = null
)

@Entity(
    tableName = "brand",
    indices = [
        Index(value = ["name"], unique = true, name = "index_brand_name"),
        Index(value = ["code"], unique = true, name = "index_brand_code")
    ]
)
data class BrandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE, defaultValue = "") val code: String = "",
    val sortOrder: Int
)

@Entity(
    tableName = "material_type",
    indices = [Index(value = ["name"], unique = true, name = "index_material_type_name")]
)
data class MaterialTypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val sortOrder: Int
)

@Entity(
    tableName = "material_subtype",
    indices = [Index(value = ["name"], unique = true, name = "index_material_subtype_name")]
)
data class MaterialSubtypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val sortOrder: Int
)

@Entity(
    tableName = "color_label",
    indices = [
        Index(value = ["name"], unique = true, name = "index_color_label_name"),
        Index(value = ["code"], unique = true, name = "index_color_label_code")
    ]
)
data class ColorLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val hex: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE, defaultValue = "") val code: String = "",
    val sortOrder: Int
)

@Entity(
    tableName = "weight_preset",
    indices = [Index(value = ["grams"], unique = true, name = "index_weight_preset_grams")]
)
data class WeightPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val grams: Int,
    val sortOrder: Int
)

/**
 * Monotonic revision bumped by SQLite triggers on every inventory / ledger /
 * purchase write. Stats observes only this single row, never the raw tables.
 */
@Entity(tableName = "data_revision")
data class DataRevisionEntity(
    @PrimaryKey val id: Int = 1,
    val revision: Long = 0
)

/**
 * One SQL-maintained row per business day for real consumption. Kept in sync
 * by triggers on `consumption_log` inside the same write transaction, so a
 * year view reads at most 365 small rows instead of scanning the whole ledger.
 */
@Entity(tableName = "usage_daily")
data class DailyUsageEntity(
    @PrimaryKey val businessDate: String,
    val grams: Long = 0,
    val costCents: Long = 0
)
