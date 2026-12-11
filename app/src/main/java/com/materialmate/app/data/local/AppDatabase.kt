package com.materialmate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes

@Database(
    entities = [
        InventoryItemEntity::class,
        BrandEntity::class,
        MaterialTypeEntity::class,
        MaterialSubtypeEntity::class,
        ColorLabelEntity::class,
        WeightPresetEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun inventoryDao(): InventoryDao

    abstract fun dictionaryDao(): DictionaryDao

    companion object {

        // 库存新增耗材子项（Basic / Silk），历史库存的子项留空
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `inventory_item` ADD COLUMN `subtypeName` TEXT NOT NULL DEFAULT ''"
                )
                // 子项未选择时默认为 Basic，历史库存同样统一归入 Basic
                db.execSQL("UPDATE `inventory_item` SET `subtypeName` = 'Basic'")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `material_subtype` " +
                        "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `material_subtype` (`name`, `sortOrder`) " +
                        "VALUES ('Basic', 0), ('Silk', 1)"
                )
            }
        }

        // 颜色字典新增「字母标识」，用于入库单号；历史颜色按名称自动回填
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `color_label` ADD COLUMN `code` TEXT NOT NULL DEFAULT ''"
                )
                db.query("SELECT `id`, `name` FROM `color_label`").use { cursor ->
                    while (cursor.moveToNext()) {
                        db.execSQL(
                            "UPDATE `color_label` SET `code` = ? WHERE `id` = ?",
                            arrayOf(ColorCodes.of(cursor.getString(1)), cursor.getLong(0))
                        )
                    }
                }
            }
        }

        // 颜色代号由自定的三字母改为 IEC 60757 / GB/T 13534 两字母代号
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.query("SELECT `id`, `name` FROM `color_label`").use { cursor ->
                    while (cursor.moveToNext()) {
                        db.execSQL(
                            "UPDATE `color_label` SET `code` = ? WHERE `id` = ?",
                            arrayOf(ColorCodes.of(cursor.getString(1)), cursor.getLong(0))
                        )
                    }
                }
            }
        }

        // 品牌字典新增「字母标识」，用于入库单号；历史品牌按名称自动回填
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `brand` ADD COLUMN `code` TEXT NOT NULL DEFAULT ''"
                )
                db.query("SELECT `id`, `name` FROM `brand`").use { cursor ->
                    while (cursor.moveToNext()) {
                        db.execSQL(
                            "UPDATE `brand` SET `code` = ? WHERE `id` = ?",
                            arrayOf(BrandCodes.of(cursor.getString(1)), cursor.getLong(0))
                        )
                    }
                }
            }
        }

        // 库存新增耗材状态与废弃理由；历史库存默认已入库，剩余 0 g 的自动记为已用尽
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `inventory_item` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'IN_STOCK'"
                )
                db.execSQL(
                    "ALTER TABLE `inventory_item` ADD COLUMN `discardReason` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "UPDATE `inventory_item` SET `status` = 'USED_UP' WHERE `remainingGrams` = 0"
                )
            }
        }

        // 耗材状态由「已入库 / 已用尽 / 已废弃」改为「未拆封 / 已使用 / 已用尽 / 已废弃」：
        // 旧的 IN_STOCK 按克数细分，整卷未动的记为未拆封，其余记为已使用
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE `inventory_item` SET `status` = " +
                        "CASE WHEN `remainingGrams` >= `unitWeightGrams` " +
                        "THEN 'UNOPENED' ELSE 'IN_USE' END " +
                        "WHERE `status` = 'IN_STOCK'"
                )
            }
        }

        // 库存新增多色字段（丝绸料可存 1–3 个颜色），历史库存回填为单色
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `inventory_item` ADD COLUMN `colorHexes` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL("UPDATE `inventory_item` SET `colorHexes` = `colorHex`")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "materialmate.db")
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8
                )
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
        INSERT INTO `brand` (`name`, `code`, `sortOrder`) VALUES
        ('拓竹', 'BAM', 0), ('三绿', 'SUN', 1), ('GEEK', 'GEK', 2), ('爱乐酷', 'ELE', 3)
        """.trimIndent(),
        """
        INSERT INTO `material_type` (`name`, `sortOrder`) VALUES
        ('PLA', 0), ('PETG', 1), ('ABS', 2), ('TPU', 3)
        """.trimIndent(),
        """
        INSERT INTO `material_subtype` (`name`, `sortOrder`) VALUES
        ('Basic', 0), ('Silk', 1)
        """.trimIndent(),
        """
        INSERT INTO `color_label` (`name`, `hex`, `code`, `sortOrder`) VALUES
        ('白', '#FFFFFF', 'WH', 0),
        ('黑', '#1E1E1E', 'BK', 1),
        ('透明', '#00FFFFFF', 'CL', 2),
        ('金', '#D4AF37', 'GD', 3),
        ('银', '#B8C0C8', 'SR', 4),
        ('蓝', '#2F6FED', 'BU', 5),
        ('灰', '#9AA0A6', 'GY', 6),
        ('红', '#E53935', 'RD', 7),
        ('绿', '#43A047', 'GN', 8),
        ('橙', '#FB8C00', 'OG', 9),
        ('黄', '#FDD835', 'YE', 10),
        ('紫', '#8E24AA', 'VT', 11),
        ('粉', '#F06292', 'PK', 12),
        ('青', '#26C6DA', 'TQ', 13),
        ('棕', '#8D6E63', 'BN', 14)
        """.trimIndent(),
        """
        INSERT INTO `weight_preset` (`grams`, `sortOrder`) VALUES
        (1000, 0), (500, 1), (2000, 2)
        """.trimIndent()
    )
}
