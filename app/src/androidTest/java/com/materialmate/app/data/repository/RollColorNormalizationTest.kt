package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.RollColorDao
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.RollColorEntity
import com.materialmate.app.domain.InventoryGroupKey
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Device-side checks for schema v14's normalised `roll_color` child table:
 * writes (single / multi / custom / dictionary case folding), material edits,
 * roll and group deletion + FK cascade, dictionary rename/hex/delete through
 * the label primary key, and Stats / Consume reads where `roll_color` is the
 * only authority (legacy snapshot columns may be stale and must be ignored).
 */
@RunWith(AndroidJUnit4::class)
class RollColorNormalizationTest {

    private lateinit var database: AppDatabase
    private lateinit var spools: SpoolRepository
    private lateinit var inventory: InventoryRepository
    private lateinit var dictionary: DictionaryRepository
    private lateinit var stats: StatsRepository
    private lateinit var consume: ConsumeQueryRepository
    private lateinit var rollColors: RollColorDao

    private val today: LocalDate = LocalDate.of(2026, 12, 16)

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        dictionary = DictionaryRepository(database.dictionaryDao(), database.inventoryDao(), database.spoolDao(), database)
        stats = StatsRepository(database.statsDao())
        consume = ConsumeQueryRepository(database)
        rollColors = database.rollColorDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRolls(
        colorName: String,
        colorHex: String,
        colorHexes: String = colorHex,
        count: Int = 1,
        brand: String = "拓竹",
        type: String = "PLA",
        subtype: String = "Basic",
        weight: Int = 1000,
        pricePerRoll: Int = 2500
    ): List<InventoryItemEntity> {
        val tickets = inventory.addBatch(
            brandName = brand,
            brandCode = "",
            typeName = type,
            subtypeName = subtype,
            colorName = colorName,
            colorCode = "",
            colorHex = colorHex,
            colorHexes = colorHexes,
            unitWeightGrams = weight,
            rollCount = count,
            totalPriceCents = pricePerRoll.toLong() * count,
            inboundDate = LocalDate.of(2026, 12, 15),
            note = ""
        ).getOrThrow()
        return tickets.map { database.inventoryDao().findByTicket(it)!! }
    }

    private suspend fun labelId(name: String): Long =
        database.dictionaryDao().getColors().single { it.name == name }.id

    private fun materialInfo(
        colorName: String,
        colorHex: String,
        colorHexes: String,
        note: String = ""
    ): MaterialInfo = MaterialInfo(
        brandName = "拓竹",
        brandCode = "BAM",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = colorName,
        colorCode = "",
        colorHex = colorHex,
        colorHexes = colorHexes,
        unitWeightGrams = 1000,
        unitPriceCents = 2500,
        inboundDate = "2026-12-15",
        note = note
    )

    private fun rawLong(sql: String, vararg args: String): Long =
        database.openHelper.readableDatabase.query(sql, args).use { cursor ->
            assertTrue("query returned no rows: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    // ------------------------------------------------------------------ A

    @Test
    fun addBatchWritesOneRowPerComponentWithZeroBasedPositionsAndResolvedLabels() = runBlocking {
        val redLabel = labelId("红")
        val goldLabel = labelId("金")
        val red = addRolls(colorName = "红", colorHex = "#E53935").single()
        val multi = addRolls(
            colorName = "红/金", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
            count = 2, subtype = "Silk", weight = 500, pricePerRoll = 1200
        )
        val custom = addRolls(colorName = "梦蓝", colorHex = "#123456").single()

        // Dictionary added after some rolls; matching is case-insensitive by name.
        dictionary.addColor("Gold", "#D4AF37", "GLD").getOrThrow()
        val englishGoldLabel = labelId("Gold")
        val lowerGold = addRolls(colorName = "gold", colorHex = "#D4AF37").single()

        // Legacy snapshot columns are canonical and agree with the component rows.
        assertEquals("红", red.colorName)
        assertEquals("#E53935", red.colorHex)
        assertEquals("#E53935", red.colorHexes)
        multi.forEach { item ->
            assertEquals("红/金", item.colorName)
            assertEquals("#E53935", item.colorHex)
            assertEquals("#E53935|#D4AF37", item.colorHexes)
        }
        assertEquals("梦蓝", custom.colorName)
        assertEquals("#123456", custom.colorHex)
        assertEquals("#123456", custom.colorHexes)

        assertEquals(
            listOf(RollColorEntity(itemId = red.id, position = 0, name = "红", hex = "#E53935", colorLabelId = redLabel)),
            rollColors.forItem(red.id)
        )
        multi.forEach { item ->
            assertEquals(
                listOf(
                    RollColorEntity(itemId = item.id, position = 0, name = "红", hex = "#E53935", colorLabelId = redLabel),
                    RollColorEntity(itemId = item.id, position = 1, name = "金", hex = "#D4AF37", colorLabelId = goldLabel)
                ),
                rollColors.forItem(item.id)
            )
        }
        assertEquals(
            listOf(RollColorEntity(itemId = custom.id, position = 0, name = "梦蓝", hex = "#123456", colorLabelId = null)),
            rollColors.forItem(custom.id)
        )
        assertEquals(
            "dictionary name match is case-insensitive while the snapshot preserves the picked spelling",
            listOf(RollColorEntity(itemId = lowerGold.id, position = 0, name = "gold", hex = "#D4AF37", colorLabelId = englishGoldLabel)),
            rollColors.forItem(lowerGold.id)
        )
        // 1 (红) + 2 rolls × 2 components (红/金) + 1 (梦蓝) + 1 (gold) = 7.
        assertEquals(7, rollColors.all().size)
    }

    @Test
    fun updateMaterialReplacesRollColorRowsAndKeepsSnapshotInSync() = runBlocking {
        val redLabel = labelId("红")
        val goldLabel = labelId("金")
        val whiteLabel = labelId("白")
        val item = addRolls(colorName = "红", colorHex = "#E53935").single()

        inventory.updateMaterial(item.id, materialInfo("红/金", "#E53935", "#E53935|#D4AF37"))
        var updated = database.inventoryDao().find(item.id)!!
        assertEquals("红/金", updated.colorName)
        assertEquals("#E53935", updated.colorHex)
        assertEquals("#E53935|#D4AF37", updated.colorHexes)
        assertEquals(listOf(0, 1), rollColors.forItem(item.id).map { it.position })
        assertEquals(listOf("红", "金"), rollColors.forItem(item.id).map { it.name })
        assertEquals(listOf("#E53935", "#D4AF37"), rollColors.forItem(item.id).map { it.hex })
        assertEquals(listOf(redLabel, goldLabel), rollColors.forItem(item.id).map { it.colorLabelId })

        // Switching to a custom multi-colour spec removes every previous row first.
        inventory.updateMaterial(item.id, materialInfo("梦蓝/月白", "#123456", "#123456|#654321"))
        updated = database.inventoryDao().find(item.id)!!
        assertEquals("梦蓝/月白", updated.colorName)
        assertEquals("#123456", updated.colorHex)
        assertEquals("#123456|#654321", updated.colorHexes)
        assertEquals(
            listOf(
                RollColorEntity(item.id, 0, "梦蓝", "#123456", null),
                RollColorEntity(item.id, 1, "月白", "#654321", null)
            ),
            rollColors.forItem(item.id)
        )
        assertEquals(2, rollColors.all().size)

        // And back to a dictionary single colour: no stale rows survive the replacement.
        inventory.updateMaterial(item.id, materialInfo("白", "#FFFFFF", "#FFFFFF"))
        updated = database.inventoryDao().find(item.id)!!
        assertEquals("白", updated.colorName)
        assertEquals("#FFFFFF", updated.colorHex)
        assertEquals("#FFFFFF", updated.colorHexes)
        assertEquals(
            listOf(RollColorEntity(item.id, 0, "白", "#FFFFFF", whiteLabel)),
            rollColors.forItem(item.id)
        )
        assertEquals(1, rollColors.all().size)
    }

    @Test
    fun deletingRollsAndGroupsRemovesRollColorRowsAndForeignKeyCascades() = runBlocking {
        val redGroup = addRolls(colorName = "红", colorHex = "#E53935", count = 2)
        val multi = addRolls(
            colorName = "红/金", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
            subtype = "Silk", weight = 500, pricePerRoll = 1200
        ).single()
        val custom = addRolls(colorName = "梦蓝", colorHex = "#123456").single()
        assertEquals(5, rollColors.all().size)

        // Single-roll deletion through the repository.
        inventory.delete(redGroup[0].id, expectedSpoolIds = emptySet(), deleteSpools = false)
        assertTrue(rollColors.forItem(redGroup[0].id).isEmpty())
        assertEquals(1, rollColors.forItem(redGroup[1].id).size)
        assertEquals(4, rollColors.all().size)

        // Whole-group deletion through the repository.
        val key = InventoryGroupKey("拓竹", "PLA", "Basic", "红", 1000)
        val scope = inventory.loadGroupDeletionSnapshot(key, statusFilter = null, pattern = null)
        assertEquals(1, scope.totalRollCount)
        val deleted = inventory.deleteGroup(
            key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams,
            expectedRollCount = scope.totalRollCount,
            expectedSpoolIds = scope.boundSpoolIds.toSet(),
            deleteSpools = false
        )
        assertEquals(1, deleted)
        assertTrue(rollColors.forItem(redGroup[1].id).isEmpty())
        assertEquals(3, rollColors.all().size)

        // Deleting the parent row directly relies on SQLite FK cascade; Room
        // enables foreign key enforcement on open.
        assertEquals(1L, rawLong("PRAGMA foreign_keys"))
        val writable = database.openHelper.writableDatabase
        database.runInTransaction(Runnable {
            writable.execSQL("DELETE FROM inventory_item WHERE id = ?", arrayOf<Any?>(custom.id))
        })
        assertTrue("roll_color rows cascade with their inventory_item parent", rollColors.forItem(custom.id).isEmpty())
        assertEquals(2, rollColors.all().size)
        assertEquals(listOf(multi.id, multi.id), rollColors.all().map { it.itemId })

        // No orphans remain in either direction.
        assertEquals(
            0L,
            rawLong("SELECT COUNT(*) FROM roll_color rc WHERE NOT EXISTS (SELECT 1 FROM inventory_item i WHERE i.id = rc.itemId)")
        )
        assertEquals(
            0L,
            rawLong("SELECT COUNT(*) FROM inventory_item i WHERE NOT EXISTS (SELECT 1 FROM roll_color rc WHERE rc.itemId = i.id)")
        )
    }

    // ------------------------------------------------------------------ B/C

    @Test
    fun dictionaryRenameHexChangeAndDeleteUpdateRollColorByLabelIdAndQueriesFollow() = runBlocking {
        val redLabel = labelId("红")
        val goldLabel = labelId("金")
        val single = addRolls(colorName = "红", colorHex = "#E53935").single()
        val multi = addRolls(
            colorName = "红/金", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
            subtype = "Silk", weight = 500, pricePerRoll = 1200
        ).single()
        val custom = addRolls(colorName = "梦蓝", colorHex = "#123456").single()

        // Rename + hex change of dictionary colour 红.
        dictionary.renameColor(redLabel, oldName = "红", rawName = "朱红", rawHex = "#FF1744", rawCode = "ZR").getOrThrow()
        val renamedLabel = database.dictionaryDao().getColors().single { it.id == redLabel }
        assertEquals("朱红", renamedLabel.name)
        assertEquals("#FF1744", renamedLabel.hex)

        assertEquals(
            listOf(RollColorEntity(single.id, 0, "朱红", "#FF1744", redLabel)),
            rollColors.forItem(single.id)
        )
        assertEquals(
            "only the component linked to 红 changes; 金 at position 1 is untouched",
            listOf(
                RollColorEntity(multi.id, 0, "朱红", "#FF1744", redLabel),
                RollColorEntity(multi.id, 1, "金", "#D4AF37", goldLabel)
            ),
            rollColors.forItem(multi.id)
        )
        assertEquals(
            listOf(RollColorEntity(custom.id, 0, "梦蓝", "#123456", null)),
            rollColors.forItem(custom.id)
        )

        // Legacy snapshots are rewritten from the component rows.
        val singleNow = database.inventoryDao().find(single.id)!!
        assertEquals("朱红", singleNow.colorName)
        assertEquals("#FF1744", singleNow.colorHex)
        assertEquals("#FF1744", singleNow.colorHexes)
        assertTrue("snapshot rewrite bumps the optimistic version", singleNow.version > single.version)
        val multiNow = database.inventoryDao().find(multi.id)!!
        assertEquals("朱红/金", multiNow.colorName)
        assertEquals("#FF1744", multiNow.colorHex)
        assertEquals("#FF1744|#D4AF37", multiNow.colorHexes)
        val customNow = database.inventoryDao().find(custom.id)!!
        assertEquals("梦蓝", customNow.colorName)
        assertEquals("#123456", customNow.colorHex)
        assertEquals("#123456", customNow.colorHexes)

        // Stats: multi-colour roll still excluded, renamed colour aggregates from roll_color.
        val home = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(setOf("朱红", "梦蓝"), home.trend.colorStocks.map { it.name }.toSet())
        val redStock = home.trend.colorStocks.single { it.name == "朱红" }
        assertEquals("#FF1744", redStock.hex)
        assertEquals(1, redStock.rolls)
        assertEquals(1000L, redStock.remainingGrams)
        assertNull(stats.loadColorDetail("红"))
        assertNull("multi-colour roll must not show under 金 stock", stats.loadColorDetail("金"))
        val redDetail = stats.loadColorDetail("朱红")
        assertEquals("#FF1744", redDetail!!.hex)
        assertEquals(listOf(single.id), redDetail.items.map { it.itemId })

        // Consume: options/filter/swatches all follow the new name and hex.
        val options = consume.colorOptions(ConsumeFilter())
        assertEquals(mapOf("朱红" to 1, "朱红/金" to 1, "梦蓝" to 1), options.associate { it.label to it.count })
        assertEquals(listOf("#FF1744"), options.single { it.label == "朱红" }.hexes)
        assertEquals(listOf("#FF1744", "#D4AF37"), options.single { it.label == "朱红/金" }.hexes)
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "红")))
        assertEquals(1, consume.countCandidates(ConsumeFilter(color = "朱红")))
        assertEquals(1, consume.countCandidates(ConsumeFilter(color = "朱红/金")))
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "红/金")))
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "金")))
        assertEquals(single.id, consume.candidateRolls(ConsumeFilter(color = "朱红"), 100).single().item.id)

        // Hex-only change keeps names but updates every linked row/query.
        dictionary.renameColor(redLabel, oldName = "朱红", rawName = "朱红", rawHex = "#00C853", rawCode = "ZR").getOrThrow()
        assertEquals(
            listOf(RollColorEntity(single.id, 0, "朱红", "#00C853", redLabel)),
            rollColors.forItem(single.id)
        )
        assertEquals(listOf("#00C853", "#D4AF37"), rollColors.forItem(multi.id).map { it.hex })
        val multiAfterHex = database.inventoryDao().find(multi.id)!!
        assertEquals("朱红/金", multiAfterHex.colorName)
        assertEquals("#00C853", multiAfterHex.colorHex)
        assertEquals("#00C853|#D4AF37", multiAfterHex.colorHexes)
        val homeAfterHex = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals("#00C853", homeAfterHex.trend.colorStocks.single { it.name == "朱红" }.hex)
        val optionsAfterHex = consume.colorOptions(ConsumeFilter())
        assertEquals(listOf("#00C853"), optionsAfterHex.single { it.label == "朱红" }.hexes)
        assertEquals(
            mapOf("朱红" to 1, "朱红/金" to 1, "梦蓝" to 1),
            optionsAfterHex.associate { it.label to it.count }
        )
        assertEquals(listOf("#00C853", "#D4AF37"), optionsAfterHex.single { it.label == "朱红/金" }.hexes)

        // Deleting the dictionary colour clears only the reference; snapshot
        // name/hex stay readable in roll_color and queries keep working.
        dictionary.deleteColor(redLabel)
        assertTrue(database.dictionaryDao().getColors().none { it.id == redLabel })
        assertEquals(
            listOf(RollColorEntity(single.id, 0, "朱红", "#00C853", null)),
            rollColors.forItem(single.id)
        )
        assertEquals(
            listOf(
                RollColorEntity(multi.id, 0, "朱红", "#00C853", null),
                RollColorEntity(multi.id, 1, "金", "#D4AF37", goldLabel)
            ),
            rollColors.forItem(multi.id)
        )
        val singleAfterDelete = database.inventoryDao().find(single.id)!!
        assertEquals("朱红", singleAfterDelete.colorName)
        assertEquals("#00C853", singleAfterDelete.colorHex)
        assertEquals("#00C853", singleAfterDelete.colorHexes)
        val multiAfterDelete = database.inventoryDao().find(multi.id)!!
        assertEquals("朱红/金", multiAfterDelete.colorName)
        assertEquals("#00C853", multiAfterDelete.colorHex)
        assertEquals("#00C853|#D4AF37", multiAfterDelete.colorHexes)

        val homeAfterDelete = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(setOf("朱红", "梦蓝"), homeAfterDelete.trend.colorStocks.map { it.name }.toSet())
        assertEquals("#00C853", homeAfterDelete.trend.colorStocks.single { it.name == "朱红" }.hex)
        val detailAfterDelete = stats.loadColorDetail("朱红")
        assertEquals("#00C853", detailAfterDelete!!.hex)
        assertEquals(1, detailAfterDelete.rolls)
        val optionsAfterDelete = consume.colorOptions(ConsumeFilter())
        assertEquals(
            mapOf("朱红" to 1, "朱红/金" to 1, "梦蓝" to 1),
            optionsAfterDelete.associate { it.label to it.count }
        )
        assertEquals(listOf("#00C853", "#D4AF37"), optionsAfterDelete.single { it.label == "朱红/金" }.hexes)
    }

    @Test
    fun statsAndConsumeUseRollColorEvenWhenTheLegacySnapshotIsStale() = runBlocking {
        val redA = addRolls(colorName = "红", colorHex = "#E53935").single()
        val redB = addRolls(
            brand = "三绿", type = "PETG", subtype = "Matte", colorName = "红", colorHex = "#E53935"
        ).single()
        val multi = addRolls(
            colorName = "红/金", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
            subtype = "Silk", weight = 500, pricePerRoll = 1200
        ).single()
        val custom = addRolls(colorName = "梦蓝", colorHex = "#123456").single()
        val white = addRolls(colorName = "白", colorHex = "#FFFFFF", colorHexes = "#FFFFFF").single()

        // Simulate stale/desynchronised legacy snapshot columns while roll_color
        // stays intact. Every colour read must ignore the snapshot text.
        val dao = database.inventoryDao()
        for ((id, name) in listOf(redA.id to "旧色", redB.id to "旧色", multi.id to "旧组合", custom.id to "旧自定义", white.id to "旧白")) {
            dao.updateColorFields(id, name, "#000000", "#000000|#111111")
        }
        assertEquals("旧色", dao.find(redA.id)!!.colorName)

        val home = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(setOf("红", "梦蓝", "白"), home.trend.colorStocks.map { it.name }.toSet())
        assertTrue(home.trend.colorStocks.none { it.name == "旧色" || it.name == "旧组合" || it.name == "旧自定义" || it.name == "旧白" || it.name == "金" })
        val redStock = home.trend.colorStocks.single { it.name == "红" }
        assertEquals("#E53935", redStock.hex)
        assertEquals(2, redStock.rolls)
        assertEquals(2000L, redStock.remainingGrams)
        assertEquals("#123456", home.trend.colorStocks.single { it.name == "梦蓝" }.hex)
        assertEquals("#FFFFFF", home.trend.colorStocks.single { it.name == "白" }.hex)

        // Colour detail selects by roll_color, not by snapshot colorName.
        val redDetail = stats.loadColorDetail("红")
        assertEquals("#E53935", redDetail!!.hex)
        assertEquals(2, redDetail.rolls)
        assertEquals(setOf(redA.id, redB.id), redDetail.items.map { it.itemId }.toSet())
        assertNull(stats.loadColorDetail("旧色"))
        assertNull(stats.loadColorDetail("旧组合"))
        assertNull("multi-colour roll is not part of 金 stock", stats.loadColorDetail("金"))
        val customDetail = stats.loadColorDetail("梦蓝")
        assertEquals("#123456", customDetail!!.hex)
        assertEquals(listOf(custom.id), customDetail.items.map { it.itemId })

        // Consume options aggregate by roll_color component groups and take
        // swatches from roll_color.
        val options = consume.colorOptions(ConsumeFilter())
        assertEquals(
            mapOf("红" to 2, "白" to 1, "红/金" to 1, "梦蓝" to 1),
            options.associate { it.label to it.count }
        )
        assertEquals(listOf("#E53935"), options.single { it.label == "红" }.hexes)
        assertEquals(listOf("#E53935", "#D4AF37"), options.single { it.label == "红/金" }.hexes)
        assertEquals(listOf("#123456"), options.single { it.label == "梦蓝" }.hexes)
        assertEquals(listOf("#FFFFFF"), options.single { it.label == "白" }.hexes)
        assertTrue(options.none { it.label.startsWith("旧") })

        // Filters and candidate rows use the normalised colour group.
        assertEquals(5, consume.consumableRollCount())
        assertEquals(2, consume.countCandidates(ConsumeFilter(color = "红")))
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "旧色")))
        assertEquals(1, consume.countCandidates(ConsumeFilter(color = "红/金")))
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "金")))
        assertEquals(1, consume.countCandidates(ConsumeFilter(color = "梦蓝")))
        assertEquals(
            setOf(redA.id, redB.id),
            consume.candidateRolls(ConsumeFilter(color = "红"), 100).map { it.item.id }.toSet()
        )
        assertEquals(multi.id, consume.candidateRolls(ConsumeFilter(color = "红/金"), 100).single().item.id)
        assertEquals(custom.id, consume.candidateRolls(ConsumeFilter(color = "梦蓝"), 100).single().item.id)
        // Another dimension's options also honour the roll_color colour filter.
        assertEquals(
            mapOf("拓竹" to 1, "三绿" to 1),
            consume.brandOptions(ConsumeFilter(color = "红")).associate { it.label to it.count }
        )
        assertEquals(
            listOf("PLA" to 1, "PETG" to 1).toMap(),
            consume.typeOptions(ConsumeFilter(color = "红")).associate { it.label to it.count }
        )
    }
}
