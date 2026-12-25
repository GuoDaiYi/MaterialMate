package com.materialmate.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "spool_type",
    indices = [Index(value = ["name"], unique = true), Index(value = ["code"], unique = true)]
)
data class SpoolTypeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val code: String,
    val detachableByDefault: Boolean
)

@Entity(
    tableName = "spool",
    foreignKeys = [
        ForeignKey(entity = SpoolTypeEntity::class, parentColumns = ["id"], childColumns = ["typeId"]),
        ForeignKey(
            entity = InventoryItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("typeId"), Index(value = ["number"], unique = true), Index(value = ["itemId"], unique = true)]
)
data class SpoolEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val number: String,
    val typeId: Long,
    val detachable: Boolean,
    val itemId: String? = null,
    val exhausted: Boolean = false
)

@Entity(tableName = "spool_sequence")
data class SpoolSequenceEntity(@PrimaryKey val code: String, val lastNumber: Long)

data class SpoolRecord(
    @Embedded val spool: SpoolEntity,
    val typeName: String,
    val typeCode: String,
    val materialTicketNo: String?,
    val materialStatus: String?,
    val materialRemainingGrams: Int?,
    val materialBrandName: String? = null,
    val materialTypeName: String? = null,
    val materialColorName: String? = null,
    val materialColorHexes: String? = null,
    val materialColorHex: String? = null
) {
    val number: String get() = spool.number
    val isAvailable: Boolean get() = spool.itemId == null && !spool.exhausted
    val statusLabel: String get() = when {
        spool.exhausted -> "已用尽"
        spool.itemId != null -> "已绑定"
        else -> "空闲"
    }
    val displayName: String get() = "$number · $typeName"
    val materialColorHexList: List<String>
        get() = materialColorHexes
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(materialColorHex?.takeIf { it.isNotBlank() })
}
