package com.materialmate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity

@Database(
    entities = [
        InventoryItemEntity::class,
        BrandEntity::class,
        MaterialTypeEntity::class,
        ColorLabelEntity::class,
        WeightPresetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun inventoryDao(): InventoryDao

    abstract fun dictionaryDao(): DictionaryDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "materialmate.db")
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        SeedData.statements.forEach { db.execSQL(it) }
                    }
                })
                .build()
    }
}

internal object SeedData {

    val statements: List<String> = listOf(
        """
        INSERT INTO `brand` (`name`, `sortOrder`) VALUES
        ('拓竹', 0), ('三绿', 1), ('GEEK', 2), ('大简', 3), ('爱乐酷', 4)
        """.trimIndent(),
        """
        INSERT INTO `material_type` (`name`, `sortOrder`) VALUES
        ('PLA', 0), ('PETG', 1), ('ABS', 2), ('TPU', 3)
        """.trimIndent(),
        """
        INSERT INTO `color_label` (`name`, `hex`, `sortOrder`) VALUES
        ('白', '#FFFFFF', 0),
        ('黑', '#1E1E1E', 1),
        ('透明', '#00FFFFFF', 2),
        ('金', '#D4AF37', 3),
        ('银', '#B8C0C8', 4),
        ('蓝', '#2F6FED', 5),
        ('灰', '#9AA0A6', 6),
        ('红', '#E53935', 7),
        ('绿', '#43A047', 8),
        ('橙', '#FB8C00', 9),
        ('黄', '#FDD835', 10),
        ('紫', '#8E24AA', 11),
        ('粉', '#F06292', 12),
        ('青', '#26C6DA', 13),
        ('棕', '#8D6E63', 14)
        """.trimIndent(),
        """
        INSERT INTO `weight_preset` (`grams`, `sortOrder`) VALUES
        (1000, 0), (500, 1), (2000, 2)
        """.trimIndent()
    )
}
