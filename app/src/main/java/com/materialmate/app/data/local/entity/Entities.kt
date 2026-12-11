package com.materialmate.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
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
